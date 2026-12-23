package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.AccountIdentity
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.RetrofitClient
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionStatus
import io.opacly.app.ui.SessionTokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withTimeout
import okhttp3.FormBody
import okhttp3.HttpUrl.Companion.toHttpUrl
import okhttp3.MediaType.Companion.toMediaType
import okhttp3.OkHttpClient
import okhttp3.Protocol
import okhttp3.Request
import okhttp3.Response
import okhttp3.ResponseBody.Companion.toResponseBody
import okio.Buffer
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.io.IOException
import java.net.SocketTimeoutException
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executors

// Restore fixtures explicitly supply a server identity. A local profile alone cannot unlock a session.
internal fun verifiedCustomer(email: String) =
    retrofit2.Response.success(AuthMeResponse(true, AccountIdentity(1, email, "customer", true)))

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class SignInAndRecoveryTest {
    private companion object {
        const val ORIGIN = "https://auth.example.test/"
        const val TOKEN = "/api/v1/auth/token"
        const val ME = "/api/v1/auth/me"
        const val RESET = "/api/v1/auth/password-reset-request"
        const val EMAIL = "customer@demo.io"
        const val PASSWORD = " input + & = "
        const val BEARER = "test-candidate"
        const val ISSUED = """{"success":true,"data":{"access_token":"$BEARER","token_type":"bearer"}}"""
        const val ACTIVE = """{"success":true,"data":{"id":42,"email":"$EMAIL","full_name":"Alex","is_active":true,"role":"customer"}}"""
        const val ACK = """{"success":true,"data":{"message":"Reset email sent to $EMAIL"}}"""
    }

    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val session get() = app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE)
    private lateinit var db: AppDatabase
    private lateinit var vm: ParkingViewModel
    private val tokens = object : SessionTokens {
        @Volatile var stored: String? = null
        var writes = 0
        override fun get() = stored
        override fun save(token: String) {
            writes++
            stored = token
        }
        override fun clear() { stored = null }
    }

    private data class Reply(val code: Int, val json: String = "", val failure: IOException? = null)
    private data class Call(val request: Request, val storedAtRequest: String?)
    private val calls = CopyOnWriteArrayList<Call>()
    private val paths get() = calls.map { it.request.url.encodedPath }
    private var token = Reply(200, ISSUED)
    private var identity = Reply(200, ACTIVE)
    private var reset = Reply(200, ACK)

    // Exercise the production request interceptor and Moshi adapters without opening a socket.
    private val client by lazy {
        RetrofitClient.configureRequests(OkHttpClient.Builder(), ORIGIN.toHttpUrl(), tokens::get)
            .addInterceptor { chain ->
                val request = chain.request()
                val path = request.url.encodedPath
                if (path.startsWith("/api/v1/auth/")) calls += Call(request, tokens.stored)
                val reply = when (path) {
                    TOKEN -> token
                    ME -> identity
                    RESET -> reset
                    "/api/v1/feature-flags" -> Reply(200, "[]")
                    else -> Reply(404)
                }
                reply.failure?.let { throw it }
                Response.Builder().request(request).protocol(Protocol.HTTP_1_1)
                    .code(reply.code).message("Test")
                    .body(reply.json.toResponseBody("application/json".toMediaType())).build()
            }.build()
    }

    private suspend fun start(configured: Boolean = true) {
        vm = ParkingViewModel(
            application = app, database = db, tokens = tokens,
            apiFactory = { RetrofitClient.createService(ORIGIN, client) },
            platformApiFactory = if (configured) ({ RetrofitClient.createPlatformService(ORIGIN, client) }) else null,
            chat = { _, _, _ -> "" }
        )
        vm.sessionStatus.first { it != SessionStatus.Restoring }
    }

    private suspend fun restart() {
        vm.viewModelScope.coroutineContext.job.cancelAndJoin()
        calls.clear()
        start()
    }

    private fun scenario(configured: Boolean = true, check: suspend () -> Unit) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    session.edit().clear().commit()
                    db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    try {
                        withTimeout(20_000) {
                            start(configured)
                            check()
                        }
                    } finally {
                        if (this@SignInAndRecoveryTest::vm.isInitialized) vm.viewModelScope.coroutineContext.job.cancelAndJoin()
                        db.close()
                        client.dispatcher.executorService.shutdown()
                    }
                }
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    private suspend fun signIn(): UserProfile? {
        val result = CompletableDeferred<UserProfile?>()
        vm.loginUser(EMAIL, PASSWORD) { result.complete(it) }
        return result.await()
    }

    private suspend fun recover(email: String = EMAIL): Pair<Boolean, String> {
        val result = CompletableDeferred<Pair<Boolean, String>>()
        vm.requestPasswordReset(email) { ok, message -> result.complete(ok to message) }
        return result.await()
    }

    private suspend fun assertNoSession() {
        assertEquals(SessionStatus.SignedOut, vm.sessionStatus.value)
        assertFalse(vm.isAuthLoading.value)
        assertFalse(vm.isUsingMockBackend.value)
        assertNull(vm.userProfile.value)
        assertNull(db.userProfileDao().getProfile(EMAIL))
        assertNull(tokens.stored)
        assertEquals(0, tokens.writes)
        assertTrue(session.all.isEmpty())
    }

    private suspend fun rejectLogin(vararg expectedPaths: String): String {
        calls.clear()
        assertNull(signIn())
        assertEquals(expectedPaths.toList(), paths)
        assertNoSession()
        val error = requireNotNull(vm.authError.value)
        assertTrue(error.isNotBlank())
        assertFalse(error.contains(EMAIL) || error.contains(PASSWORD) || error.contains(BEARER))
        return error
    }

    @Test
    fun formLoginVerifiesTransientBearerBeforeSavingTheServerProfile() = scenario {
        val user = requireNotNull(signIn())
        assertEquals(listOf(TOKEN, ME), paths)
        val post = calls.first().request
        assertEquals("POST", post.method)
        assertNull(post.header("Authorization"))
        assertNull(post.tag(retrofit2.Invocation::class.java))
        val form = post.body as FormBody
        assertEquals(mapOf("username" to EMAIL, "password" to PASSWORD),
            (0 until form.size).associate { form.name(it) to form.value(it) })
        assertEquals("GET", calls.last().request.method)
        assertEquals("Bearer $BEARER", calls.last().request.header("Authorization"))
        assertNull(calls.last().storedAtRequest)
        assertEquals(1, tokens.writes)
        assertEquals(BEARER, tokens.stored)
        assertEquals(EMAIL, user.email)
        assertEquals("Alex", user.name)
        assertEquals("DRIVER", user.role)
        assertEquals(user, db.userProfileDao().getProfile(EMAIL))
        assertEquals(user, (vm.sessionStatus.value as SessionStatus.Verified).profile)
        assertTrue(session.all.values.none { it.toString().contains(PASSWORD) })
    }

    @Test
    fun seedEmailNeverFallsBackOnRejectionOrTransportFailure() = scenario {
        for (code in listOf(400, 401, 403, 404, 422, 429, 500)) {
            token = Reply(code, """{"detail":"$EMAIL $PASSWORD $BEARER"}""")
            val message = rejectLogin(TOKEN)
            if (code == 401) assertEquals("Invalid email or password.", message)
            if (code == 429) assertTrue(message.contains("Too many"))
        }
        token = Reply(0, failure = IOException(EMAIL))
        assertTrue(rejectLogin(TOKEN).contains("connection"))
        token = Reply(0, failure = SocketTimeoutException(PASSWORD))
        assertTrue(rejectLogin(TOKEN).contains("timed out"))
    }

    @Test
    fun emptyMalformedAndSimulatedTokensNeverReachIdentityVerification() = scenario {
        for (body in listOf(
            "", "{", "{}", ISSUED.replace("true", "false"), ISSUED.replace("bearer", "basic"),
            ISSUED.replace(BEARER, " "), ISSUED.replace(BEARER, "mock_demo"),
            ISSUED.replace(BEARER, "session_42"), ISSUED.replace(BEARER, "two words"),
            """{"access_token":"$BEARER","token_type":"bearer","email":"$EMAIL","name":"Alex","role":"DRIVER"}"""
        )) {
            token = Reply(200, body)
            rejectLogin(TOKEN)
        }
        token = Reply(204)
        rejectLogin(TOKEN)
    }

    @Test
    fun issuedTokenCannotCommitWithoutMatchingActiveServerIdentity() = scenario {
        for (body in listOf(
            "{}", ACTIVE.replaceFirst("true", "false"), ACTIVE.replace("42", "0"),
            ACTIVE.replace(EMAIL, "other@example.test"), ACTIVE.replace("customer\"", "unknown\""),
            ACTIVE.replace("\"is_active\":true", "\"is_active\":false"),
            ACTIVE.replace("\"is_active\":true,", ""), ACTIVE.replace("\"id\":42,", "")
        )) {
            identity = Reply(200, body)
            rejectLogin(TOKEN, ME)
        }
        assertNull(db.userProfileDao().getProfile("other@example.test"))
        for (reply in listOf(Reply(401), Reply(403), Reply(500), Reply(0, failure = IOException(BEARER)))) {
            identity = reply
            rejectLogin(TOKEN, ME)
        }
    }

    @Test
    fun invalidOrMismatchedIdentityOnRestoreNeverPublishesCachedUser() = scenario {
        requireNotNull(signIn())
        for (reply in listOf(
            Reply(500), Reply(204), Reply(200, "{}"),
            Reply(200, ACTIVE.replace(EMAIL, "other@example.test")),
            Reply(200, ACTIVE.replace("\"is_active\":true", "\"is_active\":false"))
        )) {
            identity = reply
            restart()
            assertEquals(listOf(ME), paths)
            assertEquals(SessionStatus.SignedOut, vm.sessionStatus.value)
            assertNull(vm.userProfile.value)
            assertTrue(vm.allowedRoles.value.isEmpty())
            assertTrue(!vm.authError.value.isNullOrBlank())
        }
    }

    @Test
    fun offlineStartupKeepsCachedProfileInaccessibleUntilServerRetrySucceeds() = scenario {
        requireNotNull(signIn())
        identity = Reply(0, failure = IOException(EMAIL))
        restart()
        assertEquals(listOf(ME), paths)
        assertEquals(SessionStatus.SignedOut, vm.sessionStatus.value)
        assertNull(vm.userProfile.value)
        assertTrue(vm.allowedRoles.value.isEmpty())
        assertTrue(!vm.authError.value.isNullOrBlank())
        assertTrue(vm.canRetrySession.value)
        assertEquals(BEARER, tokens.stored)
        identity = Reply(200, ACTIVE.replace("Alex", "Taylor"))
        vm.retrySession()
        val verified = vm.sessionStatus.first { it is SessionStatus.Verified } as SessionStatus.Verified
        assertEquals("Taylor", verified.profile.name)
        assertFalse(vm.canRetrySession.value)
        assertEquals(listOf(ME, ME), paths)
        assertTrue(calls.all { it.request.header("Authorization") == "Bearer $BEARER" })
    }

    @Test
    fun rejectedSavedSessionIsInvalidatedAndCannotBeRetriedFromCache() = scenario {
        requireNotNull(signIn())
        identity = Reply(403)
        restart()
        assertEquals(listOf(ME), paths)
        assertEquals(SessionStatus.SignedOut, vm.sessionStatus.value)
        assertNull(vm.userProfile.value)
        assertNull(tokens.stored)
        assertFalse(vm.canRetrySession.value)
        assertTrue(session.all.isEmpty())
        restart()
        assertTrue(calls.isEmpty())
        assertNull(vm.userProfile.value)
    }

    @Test
    fun legacySimulatedCredentialsAreDiscardedEvenWithABoundCachedProfile() = scenario {
        requireNotNull(signIn())
        for (legacy in listOf("mock_demo", "session_42")) {
            val key = android.util.Base64.encodeToString(
                java.security.MessageDigest.getInstance("SHA-256").digest(legacy.toByteArray()),
                android.util.Base64.NO_WRAP
            )
            session.edit().clear().putString(key, EMAIL).commit()
            tokens.stored = legacy
            restart()
            assertTrue(calls.isEmpty())
            assertEquals(SessionStatus.SignedOut, vm.sessionStatus.value)
            assertNull(vm.userProfile.value)
            assertNull(tokens.stored)
            assertTrue(session.all.isEmpty())
        }
    }

    @Test
    fun pendingSignInAndResetExcludeOverlappingRequests() = scenario {
        val denied = CompletableDeferred<UserProfile?>()
        token = Reply(401)
        vm.loginUser(EMAIL, PASSWORD) { denied.complete(it) }
        assertTrue(vm.isAuthLoading.value)
        vm.loginUser(EMAIL, PASSWORD) { error("Duplicate login") }
        vm.requestPasswordReset(EMAIL) { _, _ -> error("Overlapping reset") }
        assertNull(denied.await())
        val accepted = CompletableDeferred<Boolean>()
        vm.requestPasswordReset(EMAIL) { ok, _ -> accepted.complete(ok) }
        assertTrue(vm.isAuthLoading.value)
        vm.requestPasswordReset(EMAIL) { _, _ -> error("Duplicate reset") }
        vm.loginUser(EMAIL, PASSWORD) { error("Overlapping login") }
        assertTrue(accepted.await())
        assertEquals(listOf(TOKEN, RESET), paths)
        assertNoSession()
    }

    @Test
    fun resetAcknowledgesOnlyRequestAcceptanceAndNeverEchoesServerDeliveryClaims() = scenario {
        val (ok, message) = recover("  Customer@Demo.io  ")
        assertTrue(ok)
        assertEquals("Reset request accepted. Email delivery is not confirmed.", message)
        assertEquals(listOf(RESET), paths)
        val post = calls.single().request
        assertEquals("POST", post.method)
        assertNull(post.header("Authorization"))
        val body = Buffer()
        requireNotNull(post.body).writeTo(body)
        assertEquals("""{"email":"$EMAIL"}""", body.readUtf8())
        assertNoSession()
    }

    @Test
    fun unsupportedRejectedMalformedAndOfflineResetNeverClaimDelivery() = scenario {
        for (reply in listOf(
            Reply(204), Reply(200, "{"), Reply(200, """{"success":true}"""),
            Reply(200, ACK.replace("true", "false")), Reply(200, """{"success":true,"data":{"message":" "}}"""),
            Reply(400, ACK), Reply(404, ACK), Reply(405, ACK), Reply(422), Reply(429), Reply(500), Reply(501),
            Reply(0, failure = IOException(EMAIL)), Reply(0, failure = SocketTimeoutException(EMAIL))
        )) {
            reset = reply
            calls.clear()
            val (ok, message) = recover()
            assertFalse(ok)
            assertTrue(message.isNotBlank())
            assertFalse(message.contains("sent", true) || message.contains(EMAIL))
            if (reply.code == 429) assertTrue(message.contains("Too many"))
            assertEquals(listOf(RESET), paths)
            assertNoSession()
        }
    }

    @Test
    fun unconfiguredRecoveryCannotClaimSuccess() = scenario(configured = false) {
        val (ok, message) = recover()
        assertFalse(ok)
        assertTrue(message.isNotBlank())
        assertFalse(message.contains("sent", true))
        assertTrue(calls.isEmpty())
        assertNoSession()
    }

    @Test
    fun invalidEmailDoesNotReachTheConfiguredResetEndpoint() = scenario {
        for (input in listOf("", "not-an-email")) {
            val (ok, message) = recover(input)
            assertFalse(ok)
            assertTrue(message.isNotBlank())
            assertFalse(message.contains("sent", true))
        }
        assertTrue(calls.isEmpty())
        assertNoSession()
    }
}

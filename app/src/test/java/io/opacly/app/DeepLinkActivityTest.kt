package io.opacly.app

import android.app.Application
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Looper
import android.util.Base64
import androidx.lifecycle.ViewModel
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionStatus
import io.opacly.app.ui.SessionTokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.delay
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withTimeout
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.Robolectric
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.android.controller.ActivityController
import org.robolectric.annotation.Config
import retrofit2.Response
import java.security.MessageDigest
import java.util.concurrent.atomic.AtomicInteger

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class DeepLinkActivityTest {
    private val email = "driver@example.test"
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val checks = AtomicInteger()
    private val logins = AtomicInteger()
    private val directoryReads = AtomicInteger()
    @Volatile private var reply = CompletableDeferred<Response<AuthMeResponse>>()
    private val tokens = object : SessionTokens {
        @Volatile var stored: String? = null
        override fun get() = stored
        override fun save(token: String) { stored = token }
        override fun clear() { stored = null }
    }
    private val api = object : OpaclyApi {
        override suspend fun login(email: String, password: String): Nothing {
            logins.incrementAndGet()
            error("A link cannot submit a login")
        }
        override suspend fun getUsers(): Response<List<AdminUserItem>> {
            directoryReads.incrementAndGet()
            return Response.success(emptyList())
        }
        override suspend fun register(request: RegisterRequest) = error("Unexpected registration")
        override suspend fun getFeatureFlags() = Response.success(emptyList<FeatureFlag>())
        override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest) =
            error("Unexpected flag mutation")
        override suspend fun deleteUser(email: String) = error("Unexpected user deletion")
    }

    private fun link(role: String) =
        Intent(Intent.ACTION_VIEW, Uri.parse("opacly://login?email=other%40example.test&role=$role"))

    private fun awaitMain(condition: () -> Boolean) = runBlocking {
        withTimeout(15_000) {
            val main = shadowOf(Looper.getMainLooper())
            while (true) {
                main.idle()
                if (condition()) break
                delay(1)
            }
        }
    }

    private fun launch(
        saved: Boolean,
        locked: Boolean = false,
        test: (ActivityController<MainActivity>, ParkingViewModel) -> Unit
    ) {
        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val session = app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE)
        session.edit().clear().commit()
        if (saved) {
            val token = "saved-activity-session"
            val hash = MessageDigest.getInstance("SHA-256").digest(token.toByteArray())
            val key = Base64.encodeToString(hash, Base64.NO_WRAP)
            session.edit().putString(key, email).commit()
            tokens.save(token)
            runBlocking {
                db.userProfileDao().saveProfile(
                    UserProfile(email, "Cached", "ADMIN", 0.0, isBiometricEnabled = locked)
                )
            }
        }
        val vm = ParkingViewModel(app, db, { api }, tokens, verifySession = {
            checks.incrementAndGet()
            reply.await()
        }) { _, _, _ -> "" }
        val job = vm.viewModelScope.coroutineContext.job
        try {
            val controller = Robolectric.buildActivity(MainActivity::class.java, link("ADMIN"))
            // Install the real model before onCreate. No network client or device token store is used.
            ViewModelProvider(controller.get(), object : ViewModelProvider.Factory {
                override fun <T : ViewModel> create(modelClass: Class<T>): T = requireNotNull(modelClass.cast(vm))
            })[ParkingViewModel::class.java]
            controller.create().start()
            // Deliver to a locked activity before RESUMED can launch a real biometric prompt.
            if (!locked) controller.resume()
            try {
                assertNull(controller.get().intent?.data)
                test(controller, vm)
                assertEquals(0, logins.get())
                assertEquals(0, directoryReads.get())
            } finally {
                if (!locked) controller.pause()
                controller.stop().destroy()
            }
        } finally {
            job.cancel()
            awaitMain { job.isCompleted }
            db.close()
            session.edit().clear().commit()
        }
    }

    @Test
    fun onlyCanonicalViewLinksAreRecognized() {
        assertTrue(link("UNKNOWN").isLoginLink())
        assertTrue(Intent(Intent.ACTION_VIEW, Uri.parse("opacly://login/")).isLoginLink())
        assertFalse(Intent(Intent.ACTION_MAIN, Uri.parse("opacly://login")).isLoginLink())
        assertFalse(Intent(Intent.ACTION_VIEW).isLoginLink())
        for (uri in listOf(
            "https://login", "opacly:login", "opacly:///login", "opacly://portal", "opacly://login.example",
            "opacly://user@login", "opacly://login:80", "opacly://login/admin", "opacly://login#fragment"
        )) {
            assertFalse(uri, Intent(Intent.ACTION_VIEW, Uri.parse(uri)).isLoginLink())
        }
    }

    @Test
    fun coldAndWarmLinksCannotEstablishASession() = launch(saved = false) { controller, vm ->
        awaitMain { vm.sessionStatus.value == SessionStatus.SignedOut }
        for (role in listOf("OWNER", "ADMIN", "DRIVER", "UNKNOWN")) {
            controller.newIntent(link(role))
            assertNull(controller.get().intent?.data)
            assertEquals(SessionStatus.SignedOut, vm.sessionStatus.value)
            assertTrue(vm.allowedRoles.value.isEmpty())
            assertNull(vm.userProfile.value)
            assertNull(tokens.get())
        }
        assertEquals(0, checks.get())
    }

    @Test
    fun eachLinkVerifiesOnlyTheSavedAccountOnce() = launch(saved = true) { controller, vm ->
        fun verifyDriver(expected: Int) {
            awaitMain { checks.get() == expected }
            assertFalse(vm.canAccessPortal("ADMIN"))
            assertFalse(vm.canAccessPortal("DRIVER"))
            reply.complete(verifiedCustomer(email))
            awaitMain { vm.canAccessPortal("DRIVER") }
            assertEquals(email, vm.userProfile.value?.email)
            assertEquals(setOf("DRIVER"), vm.allowedRoles.value)
            assertEquals(expected, checks.get())
        }
        verifyDriver(1)
        controller.newIntent(Intent(Intent.ACTION_VIEW, Uri.parse("opacly://login/admin?role=ADMIN")))
        assertNull(controller.get().intent?.data)
        assertTrue(vm.canAccessPortal("DRIVER"))
        assertEquals(1, checks.get())
        for ((index, role) in listOf("OWNER", "ADMIN", "DRIVER", "UNKNOWN").withIndex()) {
            reply = CompletableDeferred()
            controller.newIntent(link(role))
            assertNull(controller.get().intent?.data)
            assertFalse(vm.canAccessPortal("DRIVER"))
            verifyDriver(index + 2)
        }
    }

    @Test
    fun foregroundReturnRechecksAccessBeforeShowingThePortal() = launch(saved = true) { controller, vm ->
        reply.complete(verifiedCustomer(email))
        awaitMain { vm.canAccessPortal("DRIVER") }
        controller.pause().stop()
        reply = CompletableDeferred()
        controller.restart().start().resume()
        assertFalse(vm.canAccessPortal("DRIVER"))
        awaitMain { checks.get() == 2 }
        reply.complete(Response.error(403, "{}".toResponseBody()))
        awaitMain { vm.sessionStatus.value == SessionStatus.SignedOut }
        assertNull(tokens.get())
    }

    @Test
    fun incomingLinkCannotSatisfyBiometricLock() = launch(saved = true, locked = true) { controller, vm ->
        reply.complete(verifiedCustomer(email))
        awaitMain { vm.sessionStatus.value == SessionStatus.Locked }
        assertFalse(vm.canAccessPortal("DRIVER"))
        reply = CompletableDeferred()
        controller.newIntent(link("ADMIN"))
        awaitMain { checks.get() == 2 }
        assertFalse(vm.canAccessPortal("ADMIN"))
        assertFalse(vm.canAccessPortal("DRIVER"))
        reply.complete(verifiedCustomer(email))
        awaitMain { vm.sessionStatus.value == SessionStatus.Locked }
        assertTrue(vm.biometricState.value.locked)
        assertFalse(vm.canAccessPortal("ADMIN"))
        assertFalse(vm.canAccessPortal("DRIVER"))
    }

    @Test
    fun revokedSessionCannotBeReopenedByAnotherWarmIntent() = launch(saved = true) { controller, vm ->
        reply.complete(verifiedCustomer(email))
        awaitMain { vm.canAccessPortal("DRIVER") }
        reply = CompletableDeferred()
        controller.newIntent(link("ADMIN"))
        awaitMain { checks.get() == 2 }
        reply.complete(Response.error(401, "{}".toResponseBody()))
        awaitMain { vm.sessionStatus.value == SessionStatus.SignedOut }
        controller.newIntent(link("OWNER"))
        assertNull(tokens.get())
        assertNull(vm.userProfile.value)
        assertEquals(SessionStatus.SignedOut, vm.sessionStatus.value)
        assertEquals(2, checks.get())
    }
}

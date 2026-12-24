package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import io.opacly.app.data.Vehicle
import io.opacly.app.data.network.AccountIdentity
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.data.security.StorageException
import io.opacly.app.data.security.StorageFailure
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionFailure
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
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class SecurityInitFailureTest {
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val session get() = app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE)
    private val driver = "driver@example.test"
    private val admin = "admin@example.test"
    private lateinit var database: AppDatabase
    private lateinit var model: ParkingViewModel
    private var apiUnavailable = false
    private var protectedFailure: StorageFailure? = null

    private val tokens = object : SessionTokens {
        var value: String? = null
        var saveFailure: StorageFailure? = null
        var readFailure: StorageFailure? = null
        var mismatch = false
        var invalidations = 0
        var saveThread: Thread? = null

        override fun get(): String? {
            readFailure?.let { throw StorageException(it) }
            return value
        }

        override fun save(token: String) {
            saveThread = Thread.currentThread()
            // A failed preferences commit can still update the in-memory value.
            if (saveFailure == StorageFailure.PERSISTENCE) value = token
            saveFailure?.let { throw StorageException(it) }
            value = if (mismatch) "different" else token
        }

        override fun clear() { value = null }
        override fun invalidate() {
            invalidations++
            clear()
        }
    }

    private val api = object : OpaclyApi {
        override suspend fun login(email: String, password: String): Response<TokenResponse> {
            val role = if (email == admin) "ADMIN" else "DRIVER"
            return Response.success(TokenResponse("session-$email", "bearer", email, email, role))
        }

        override suspend fun getFeatureFlags() = Response.success(listOf(FeatureFlag("loaded", true)))
        override suspend fun getUsers(): Response<List<AdminUserItem>> {
            protectedFailure?.let { throw StorageException(it) }
            return Response.success(listOf(AdminUserItem(admin, "Directory", "ADMIN")))
        }

        override suspend fun register(request: RegisterRequest): Nothing = error("Unexpected registration")
        override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest): Nothing =
            error("Unexpected flag change")
        override suspend fun deleteUser(email: String): Nothing = error("Unexpected deletion")
    }

    private fun start() {
        model = ParkingViewModel(app, database, {
            if (apiUnavailable) throw IllegalArgumentException("private configuration details")
            api
        }, tokens, verifySession = {
            val email = requireNotNull(tokens.get()).removePrefix("session-")
            val role = if (email == admin) "admin" else "customer"
            Response.success(AuthMeResponse(true, AccountIdentity(1, email, role, true)))
        }) { _, _, _ -> "" }
    }

    private suspend fun restart() {
        model.viewModelScope.coroutineContext.job.cancelAndJoin()
        start()
    }

    private fun scenario(test: suspend () -> Unit) {
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    start()
                    try {
                        withTimeout(20_000) {
                            model.featureFlags.first { flags -> flags.any { it.name == "loaded" } }
                            assertNull(model.sessionFailure.value)
                            assertNull(model.userProfile.value)
                            test()
                        }
                    } finally {
                        model.viewModelScope.coroutineContext.job.cancelAndJoin()
                        database.close()
                    }
                }
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    private suspend fun login(email: String = driver): UserProfile? {
        val result = CompletableDeferred<UserProfile?>()
        model.loginUser(email, "fixture") { result.complete(it) }
        return result.await()
    }

    private suspend fun signIn(email: String = driver) {
        assertEquals(email, login(email)?.email)
        assertEquals(email, model.userProfile.value?.email)
        assertNull(model.sessionFailure.value)
        assertNotSame(Thread.currentThread(), tokens.saveThread)
    }

    private suspend fun assertBlocked(failure: SessionFailure) {
        assertEquals(failure, model.sessionFailure.first { it != null })
        assertNull(model.userProfile.value)
        assertFalse(model.isUsingMockBackend.value)
        assertTrue(model.adminUsersList.value.isEmpty())
    }

    private fun assertCleared() {
        assertNull(tokens.value)
        assertTrue(session.all.isEmpty())
    }

    @Test
    fun failedKeyCreationEncryptionOrCommitCannotOpenOrPersistTheNextAccount() = scenario {
        signIn(admin)
        model.adminUsersList.first { it.isNotEmpty() }
        for (reason in listOf(StorageFailure.KEYSTORE, StorageFailure.ENCRYPTION, StorageFailure.PERSISTENCE)) {
            tokens.saveFailure = reason
            assertNull(login())
            assertBlocked(SessionFailure.Storage(reason))
            assertCleared()
            assertNull(database.userProfileDao().getProfile(driver))
        }
        tokens.saveFailure = null
        signIn()
    }

    @Test
    fun incorrectReadBackPreventsActivationUntilTheTokenCanBeVerified() = scenario {
        tokens.mismatch = true
        assertNull(login())
        assertBlocked(SessionFailure.Storage(StorageFailure.DECRYPTION))
        assertCleared()
        tokens.mismatch = false
        signIn()
    }

    @Test
    fun unreadableOrInvalidatedCredentialsRequireFreshLogin() = scenario {
        for (reason in listOf(StorageFailure.DECRYPTION, StorageFailure.INVALIDATED)) {
            signIn()
            tokens.readFailure = reason
            restart()
            assertBlocked(SessionFailure.Storage(reason))
            assertCleared()
            tokens.readFailure = null
            model.retrySession()
            model.featureFlags.first { flags -> flags.any { it.name == "loaded" } }
            assertNull(model.sessionFailure.value)
            assertNull(model.userProfile.value)
        }
        assertEquals(1, tokens.invalidations)
        signIn()
    }

    @Test
    fun transientKeyStoreFailureCanRetryTheExistingSessionWithoutExposingItEarly() = scenario {
        signIn()
        tokens.readFailure = StorageFailure.KEYSTORE
        restart()
        assertBlocked(SessionFailure.Storage(StorageFailure.KEYSTORE))
        tokens.readFailure = null
        model.retrySession()
        assertEquals(driver, model.userProfile.first { it != null }?.email)
        assertNull(model.sessionFailure.value)
    }

    @Test
    fun restoredProfileIsPublishedOnlyAfterItsAccountSnapshotsAreReady() = scenario {
        signIn()
        ParkingRepository(database, driver).replaceVehicles(listOf(Vehicle("TEST01", "Car", driver)))
        model.vehicles.first { it.isNotEmpty() }
        restart()
        assertEquals(driver, model.userProfile.first { it != null }?.email)
        assertEquals("TEST01", model.vehicles.value.single().licensePlate)
        assertNull(model.vehicleState.value.selected)
    }

    @Test
    fun failedClientInitializationBlocksRestoreAndCanBeRetried() = scenario {
        signIn()
        apiUnavailable = true
        restart()
        assertBlocked(SessionFailure.ApiInitialization)
        apiUnavailable = false
        model.retrySession()
        assertEquals(driver, model.userProfile.first { it != null }?.email)
        assertNull(model.sessionFailure.value)
    }

    @Test
    fun failedClientInitializationBlocksLoginAndDoesNotPoisonTheNextAttempt() = scenario {
        apiUnavailable = true
        restart()
        assertBlocked(SessionFailure.ApiInitialization)
        assertNull(login())
        assertBlocked(SessionFailure.ApiInitialization)
        assertCleared()
        apiUnavailable = false
        signIn()
    }

    @Test
    fun invalidationDuringProtectedRequestClearsProfileAndPrivateDirectory() = scenario {
        signIn(admin)
        model.adminUsersList.first { it.isNotEmpty() }
        protectedFailure = StorageFailure.INVALIDATED
        model.fetchAdminUsers()
        assertBlocked(SessionFailure.Storage(StorageFailure.INVALIDATED))
        assertCleared()
        assertEquals(1, tokens.invalidations)
    }
}

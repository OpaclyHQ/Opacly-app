package io.opacly.app

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.network.AccountIdentity
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.ui.AppNavigation
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionStatus
import io.opacly.app.ui.SessionTokens
import io.opacly.app.ui.admin.AdminPortal
import io.opacly.app.ui.driver.DriverPortal
import io.opacly.app.ui.owner.OwnerPortal
import io.opacly.app.ui.theme.OpaclyAppTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.After
import org.junit.Assert.assertFalse
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class PortalAuthorizationComposeTest {
    @get:Rule val compose = createComposeRule()

    private val account = "portal@example.test"
    private lateinit var database: AppDatabase
    private lateinit var model: ParkingViewModel
    private var grant = "DRIVER"
    private val checking = CompletableDeferred<Unit>()
    private val reply = CompletableDeferred<Response<AuthMeResponse>>()

    @Before
    fun setUp() {
        val app = ApplicationProvider.getApplicationContext<Application>()
        app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE).edit().clear().commit()
        database = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val tokens = object : SessionTokens {
            var token: String? = null
            override fun get() = token
            override fun save(token: String) { this.token = token }
            override fun clear() { token = null }
        }
        val api = object : OpaclyApi {
            override suspend fun login(email: String, password: String) =
                Response.success(TokenResponse("portal-fixture", "bearer", email, "Verified", grant))
            override suspend fun getFeatureFlags() = Response.success(emptyList<FeatureFlag>())
            override suspend fun getUsers() = Response.success(emptyList<AdminUserItem>())
            override suspend fun register(request: RegisterRequest) = error("Unexpected registration")
            override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest) =
                error("Unexpected update")
            override suspend fun deleteUser(email: String) = error("Unexpected deletion")
        }
        model = ParkingViewModel(app, database, { api }, tokens, verifySession = {
            checking.complete(Unit)
            reply.await()
        }) { _, _, _ -> "" }
        await { model.sessionStatus.value == SessionStatus.SignedOut }
    }

    @After
    fun close() {
        val job = model.viewModelScope.coroutineContext.job
        job.cancel()
        await { job.isCompleted }
        database.close()
    }

    private fun await(condition: () -> Boolean) {
        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
    }

    private fun signIn(role: String) {
        grant = role
        model.loginUser(account, "fixture") {}
        await { model.canAccessPortal(role) && !model.isAuthLoading.value }
    }

    private fun showNavigation() {
        compose.setContent { OpaclyAppTheme(darkTheme = false) { AppNavigation(model) } }
    }

    private fun assertNoPortal() {
        compose.onNodeWithTag("driver_nav_bar").assertDoesNotExist()
        compose.onNodeWithContentDescription("Add Parking Lot").assertDoesNotExist()
        compose.onNodeWithText("FACILITIES").assertDoesNotExist()
    }

    @Test
    fun signedOutDirectComposableCallsCannotRenderAnyPortal() {
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                DriverPortal(model, onLogOut = {}, onBookListing = {}, onScanEntry = {}, onScanExit = {})
                OwnerPortal(model, onLogOut = {})
                AdminPortal(model, onLogOut = {})
            }
        }
        assertNoPortal()
    }

    @Test
    fun driverRemainsInDriverNavigationAcrossDeniedSwitchesAndRoomUpdates() {
        signIn("DRIVER")
        showNavigation()
        compose.onNodeWithTag("driver_nav_bar").assertExists()
        for (attempt in listOf("ADMIN", "OWNER")) {
            compose.runOnIdle { assertFalse(model.switchRole(attempt)) }
            val profile = requireNotNull(model.userProfile.value)
            runBlocking { database.userProfileDao().saveProfile(profile.copy(name = attempt, role = attempt)) }
            await { model.userProfile.value?.name == attempt }
            compose.onNodeWithTag("driver_nav_bar").assertExists()
            compose.onNodeWithContentDescription("Add Parking Lot").assertDoesNotExist()
            compose.onNodeWithText("FACILITIES").assertDoesNotExist()
        }
    }

    @Test
    fun ownerCannotOpenAdminOrSwitchToDriver() {
        signIn("OWNER")
        showNavigation()
        compose.runOnIdle {
            assertFalse(model.switchRole("ADMIN"))
            assertFalse(model.switchRole("CUSTOMER"))
        }
        compose.onNodeWithContentDescription("Add Parking Lot").assertExists()
        compose.onNodeWithText("Switch to Driver").assertDoesNotExist()
        compose.onNodeWithTag("driver_nav_bar").assertDoesNotExist()
        compose.onNodeWithText("FACILITIES").assertDoesNotExist()
    }

    @Test
    fun administratorIsHiddenWhileRecheckingAndOnlyTheDowngradedPortalReopens() {
        signIn("ADMIN")
        await { model.adminState.value.authorized }
        showNavigation()
        compose.onNodeWithText("FACILITIES").assertExists()
        compose.onNodeWithText("Switch to Driver").assertDoesNotExist()
        compose.runOnIdle { model.retrySession() }
        await { checking.isCompleted }
        assertNoPortal()
        reply.complete(Response.success(AuthMeResponse(true, AccountIdentity(1, account, "customer", true))))
        await { model.canAccessPortal("DRIVER") }
        compose.onNodeWithTag("driver_nav_bar").assertExists()
        compose.onNodeWithText("FACILITIES").assertDoesNotExist()
    }

    @Test
    fun revokedCredentialsCannotReopenTheCachedOwnerPortal() {
        signIn("OWNER")
        showNavigation()
        compose.onNodeWithContentDescription("Add Parking Lot").assertExists()
        compose.runOnIdle { model.retrySession() }
        await { checking.isCompleted }
        assertNoPortal()
        reply.complete(Response.error(403, "{}".toResponseBody()))
        await { model.sessionStatus.value == SessionStatus.SignedOut }
        compose.onNodeWithTag("email_input").assertExists()
        assertNoPortal()
    }
}

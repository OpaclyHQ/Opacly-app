package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.height
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.Booking
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionTokens
import io.opacly.app.ui.auth.WelcomeContent
import io.opacly.app.ui.driver.BookingCard
import io.opacly.app.ui.driver.DriverProfileScreen
import io.opacly.app.ui.driver.DriverWalletScreen
import io.opacly.app.ui.theme.OpaclyAppTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class PortalNavigationAndUiTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()

    private fun setupDriverViewModel(
        biometricsEnabled: Boolean = false
    ): Pair<AppDatabase, ParkingViewModel> {
        app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE).edit().clear().commit()
        val tokens = object : SessionTokens {
            var value: String? = null
            override fun get() = value
            override fun save(token: String) { value = token }
            override fun clear() { value = null }
        }
        val api = object : OpaclyApi {
            override suspend fun login(email: String, password: String) =
                Response.success(TokenResponse("tok-driver", "bearer", email, "Driver", "DRIVER", 500.0))
            override suspend fun register(request: RegisterRequest) = error("unused")
            override suspend fun getFeatureFlags() = Response.success(
                listOf(FeatureFlag("biometrics_enabled", biometricsEnabled, "Biometric flag"))
            )
            override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest) = error("unused")
            override suspend fun getUsers() = Response.success(emptyList<AdminUserItem>())
            override suspend fun deleteUser(email: String) = error("unused")
        }

        val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        val vm = ParkingViewModel(app, db, api, tokens) { _, _, _ -> "" }
        runBlocking(Dispatchers.Main.immediate) {
            val signedIn = CompletableDeferred<UserProfile?>()
            vm.loginUser("driver@example.test", "Pass123!") { signedIn.complete(it) }
            signedIn.await()
            vm.featureFlags.first { list -> list.any { it.name == "biometrics_enabled" } }
        }
        return db to vm
    }

    @Test
    fun welcomeScreenStartsWithBlankCredentialsAndEcosystemCopy() {
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                WelcomeContent(
                    isDarkMode = false,
                    onToggleTheme = {},
                    quickFillEnabled = false,
                    onRegister = { _, _ -> },
                    onLogin = { _, _, complete -> complete(null) },
                    onLoginSuccess = { _, _ -> }
                )
            }
        }

        compose.onNodeWithText("SMART PARKING ECOSYSTEM").assertIsDisplayed()
        compose.onNodeWithText("customer@demo.io").assertDoesNotExist()
        compose.onNodeWithText("••••••••").assertDoesNotExist()
    }

    @Test
    fun driverProfileHidesUnauthorizedRoleSwitchAndRespectsBiometricFlag() {
        val (db, vm) = setupDriverViewModel(biometricsEnabled = false)
        try {
            compose.setContent {
                OpaclyAppTheme(darkTheme = false) {
                    DriverProfileScreen(viewModel = vm, onLogOut = {})
                }
            }
            compose.onNodeWithText("Switch to Operator Portal").assertDoesNotExist()
            compose.onNodeWithTag("biometric_lock_switch").assertIsNotEnabled()
        } finally {
            runBlocking {
                vm.viewModelScope.coroutineContext.job.cancelAndJoin()
                db.close()
            }
        }
    }

    @Test
    fun bookingCardAndWalletEnforceEscrowLabels() {
        val (db, vm) = setupDriverViewModel(biometricsEnabled = true)
        try {
            runBlocking(Dispatchers.Main.immediate) {
                val repo = ParkingRepository(db, "driver@example.test")
                repo.addListing(ParkingListing("lot-ui", "Metro Lot", "Delhi", 28.6, 77.2, 50.0, 2, 2))
                val bId = repo.createBooking("lot-ui", "DL01AB1234", "Now", "+1h", 50.0, isEscrow = true).getOrThrow()
                val booking = requireNotNull(db.bookingDao().getById(bId, "driver@example.test"))
                repo.checkIn(bId, booking.entryOtp)
                repo.checkOut(bId, booking.exitOtp)
            }

            compose.setContent {
                OpaclyAppTheme(darkTheme = false) {
                    val completedBooking = Booking(
                        id = 10L,
                        accountId = "driver@example.test",
                        parkingId = "lot-ui",
                        vehicleNo = "DL01AB1234",
                        fromTime = "Now",
                        toTime = "+1h",
                        amount = 50.0,
                        status = "COMPLETED",
                        isEscrow = true,
                        entryOtp = "1111",
                        exitOtp = "2222"
                    )
                    Column {
                        BookingCard(
                            booking = completedBooking,
                            listingName = "Metro Lot",
                            viewModel = vm,
                            onScanEntry = {},
                            onScanExit = {}
                        )
                        Spacer(modifier = Modifier.height(8.dp))
                        DriverWalletScreen(viewModel = vm)
                    }
                }
            }

            compose.onNodeWithText("ESCROW SETTLED").assertIsDisplayed()
            compose.onNodeWithText("SETTLED ₹50.00").assertExists()
        } finally {
            runBlocking {
                vm.viewModelScope.coroutineContext.job.cancelAndJoin()
                db.close()
            }
        }
    }
}

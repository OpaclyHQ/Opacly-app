package io.opacly.app

import android.app.Application
import android.content.Context
import android.os.Looper
import androidx.activity.ComponentDialog
import androidx.activity.OnBackPressedDispatcher
import androidx.activity.compose.BackHandler
import androidx.activity.compose.LocalOnBackPressedDispatcherOwner
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.StateRestorationTester
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.BookingSync
import io.opacly.app.data.ParkingListing
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.RegisteredVehicle
import io.opacly.app.data.UserProfile
import io.opacly.app.data.Vehicle
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.ui.AppNavigation
import io.opacly.app.ui.DriverRoute
import io.opacly.app.ui.FacilityState
import io.opacly.app.ui.FeaturePolicy
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionStatus
import io.opacly.app.ui.SessionTokens
import io.opacly.app.ui.components.OPACLY_LEGAL_DOCS
import io.opacly.app.ui.driver.DriverNavigation
import io.opacly.app.ui.driver.ExploreContent
import io.opacly.app.ui.driver.LocalDriverNavigation
import io.opacly.app.ui.driver.rememberDriverNavigation
import io.opacly.app.ui.theme.OpaclyAppTheme
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.shadows.ShadowDialog
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class, qualifiers = "w440dp-h960dp")
class DriverNavigationRestorationTest {
    @get:Rule val compose = createComposeRule()
    private val app get() = ApplicationProvider.getApplicationContext<Application>()
    private val email = "first@example.test"
    private val lot = ParkingListing("7", "Metro Lot", "Delhi", 28.6, 77.2, 50.0, 2, 2)
    private lateinit var db: AppDatabase
    private lateinit var vm: ParkingViewModel
    private lateinit var dispatcher: OnBackPressedDispatcher
    private lateinit var navigation: DriverNavigation
    private var rootBacks = 0

    private val tokens = object : SessionTokens {
        private var value: String? = null
        override fun get() = value
        override fun save(token: String) { value = token }
        override fun clear() { value = null }
    }

    private val api = object : OpaclyApi {
        override suspend fun login(email: String, password: String) =
            Response.success(TokenResponse("test-session", "bearer", email, "Driver", "DRIVER", 500.0))
        override suspend fun register(request: RegisterRequest) = error("Unexpected registration")
        override suspend fun getFeatureFlags() = Response.success(listOf(FeatureFlag("maintenance_mode", false)))
        override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest) = error("Unexpected update")
        override suspend fun getUsers() = Response.success(emptyList<AdminUserItem>())
        override suspend fun deleteUser(email: String) = error("Unexpected deletion")
    }

    private fun model() = ParkingViewModel(
        app, db, { api }, tokens, removeBiometricKey = {}, verifySession = { verifiedCustomer(email) }
    )

    private fun await(condition: () -> Boolean) {
        compose.waitUntil(15_000) {
            shadowOf(Looper.getMainLooper()).idle()
            condition()
        }
    }

    @Before fun start() {
        app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE).edit().clear().commit()
        app.getSharedPreferences("opacly_ui_prefs", Context.MODE_PRIVATE).edit().clear().commit()
        db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).allowMainThreadQueries().build()
        vm = model()
        await { vm.sessionStatus.value == SessionStatus.SignedOut }
    }

    private fun signIn(account: String = email) {
        val result = CompletableDeferred<UserProfile?>()
        vm.loginUser(account, "Pass123!") { result.complete(it) }
        await { result.isCompleted }
        assertEquals(account, vm.userProfile.value?.email)
    }

    private fun stopModel() {
        val job = vm.viewModelScope.coroutineContext.job
        job.cancel()
        await { job.isCompleted }
    }

    @After fun finish() {
        stopModel()
        db.close()
    }

    private fun show(driverOnly: Boolean = false): StateRestorationTester {
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            BackHandler { rootBacks++ }
            OpaclyAppTheme(darkTheme = vm.isDarkMode.collectAsState().value) {
                if (driverOnly) {
                    navigation = rememberDriverNavigation(vm.sessionStatus.collectAsState().value, vm.driverNavigationScope)
                    DriverRoute(vm, navigation, vm.gateTarget.collectAsState().value)
                } else {
                    AppNavigation(vm)
                }
            }
        }
        compose.waitForIdle()
        return restoration
    }

    private fun back() {
        compose.runOnIdle { dispatcher.onBackPressed() }
        compose.waitForIdle()
    }

    private fun tab(name: String) = compose.onNodeWithTag("tab_$name")
    private fun search() = compose.onNodeWithTag("map_search_field")

    @Test fun eachTabRestoresAndBackReturnsToExploreBeforeTheActivity() {
        signIn()
        val restoration = show()
        search().performTextReplacement("Me")
        for (name in listOf("bookings", "wallet", "ai", "profile")) {
            tab(name).performClick()
            restoration.emulateSavedInstanceStateRestore()
            tab(name).assertIsSelected()
            back()
            tab("explore").assertIsSelected()
            search().assertTextContains("Me")
        }
        assertEquals(0, rootBacks)
        back()
        assertEquals(1, rootBacks)
    }

    @Test fun freshModelRestoresVerifiedScopeAndThemeWithoutRestoringGate() {
        signIn()
        assertFalse(vm.isDarkMode.value)
        vm.setDarkMode(true)
        seedBooking()
        val restoration = show()
        tab("bookings").performClick()
        openScanner()
        stopModel()
        vm = model()
        await { vm.canAccessPortal("DRIVER") }
        restoration.emulateSavedInstanceStateRestore()
        assertTrue(vm.isDarkMode.value)
        assertNull(vm.gateTarget.value)
        tab("bookings").assertIsSelected()
    }

    private fun seedBooking() {
        runBlocking {
            val repo = ParkingRepository(db, email)
            repo.addListing(lot)
            val vehicle = Vehicle("DL01AB1234", "Car", email)
            repo.replaceVehicles(listOf(vehicle))
            BookingSync(repo, FixtureBookingApi(hourlyRate = 50.0, capacity = 2))
                .create("7", RegisteredVehicle("42", 17, vehicle), 1, 50.0, true)
        }
        await { vm.bookings.value.singleOrNull()?.paymentStatus == "paid" }
    }

    private fun openScanner() {
        await { !vm.bookingsRefreshing.value }
        compose.onNodeWithText("Scan Entry QR").performClick()
        compose.onNodeWithTag("driver_nav_bar").assertDoesNotExist()
        assertNotNull(vm.gateTarget.value)
    }

    @Test fun scannerCancellationReturnsToBookingsThenExploreWithoutVerifying() {
        signIn()
        seedBooking()
        show()
        tab("bookings").performClick()
        openScanner()
        back()
        assertNull(vm.gateTarget.value)
        assertEquals("PENDING", vm.bookings.value.single().status)
        tab("bookings").assertIsSelected()
        back()
        tab("explore").assertIsSelected()
        assertEquals(0, rootBacks)
    }

    @Test fun setupRestoresOnlyIdAndHoursAndBothBackPathsPreserveSearch() {
        signIn()
        val repo = ParkingRepository(db, email)
        runBlocking { repo.addListing(lot) }
        await { vm.parkingListings.value.any { it.id == lot.id } }
        val restoration = show(driverOnly = true)
        search().performTextReplacement("Me")
        compose.runOnIdle { navigation.startSetup(lot.id, lot.ratePerHour) }
        compose.onNodeWithText("4h").performScrollTo().performClick()
        restoration.emulateSavedInstanceStateRestore()
        assertEquals(4, navigation.hours)
        assertNull(navigation.initialRate)
        compose.onNodeWithText("Review the current total before continuing.").assertExists()
        compose.onNodeWithContentDescription("Back").performClick()
        search().assertTextContains("Me")
        compose.runOnIdle { navigation.startSetup(lot.id, lot.ratePerHour) }
        compose.onNodeWithText("Confirm Reservation").assertExists()
        back()
        search().assertTextContains("Me")
        assertNull(navigation.setupId)
        assertEquals(0, rootBacks)
    }

    @Test fun missingSetupEntityShowsDismissibleDialogInsteadOfStaleListing() {
        signIn()
        val restoration = show(driverOnly = true)
        compose.runOnIdle { navigation.startSetup("removed", 20.0) }
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithText("Parking space unavailable").assertIsDisplayed()
        compose.onNodeWithText("Back to Explore").performClick()
        tab("explore").assertIsSelected()
        assertNull(navigation.setupId)
    }

    @Test fun facilityDetailsRestoreByIdAndConsumeBackBeforeTheParent() {
        signIn()
        val rows = mutableStateOf(listOf(lot))
        val restoration = StateRestorationTester(compose)
        restoration.setContent {
            dispatcher = checkNotNull(LocalOnBackPressedDispatcherOwner.current).onBackPressedDispatcher
            BackHandler { rootBacks++ }
            navigation = rememberDriverNavigation(vm.sessionStatus.collectAsState().value, vm.driverNavigationScope)
            OpaclyAppTheme(darkTheme = false) {
                CompositionLocalProvider(LocalDriverNavigation provides navigation) {
                    ExploreContent(
                        listings = rows.value,
                        facilities = FacilityState(confirmed = true, available = setOf(lot.id)),
                        policy = FeaturePolicy(maintenance = false),
                        searchQuery = navigation.search,
                        geocodeResults = emptyList(),
                        geocodeFailed = false,
                        configured = false,
                        onQuery = { navigation.search = it },
                        onRefresh = {},
                        onBookListing = { navigation.startSetup(it.id, it.ratePerHour) },
                        locationControl = {}
                    )
                }
            }
        }
        compose.onNodeWithTag("facility_7").performClick()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("listing_detail_panel").assertExists()
        back()
        compose.onNodeWithTag("listing_detail_panel").assertDoesNotExist()
        assertEquals(0, rootBacks)
        compose.onNodeWithTag("facility_7").performClick()
        compose.runOnIdle { rows.value = emptyList() }
        compose.waitForIdle()
        assertNull(navigation.selectedId)
    }

    @Test fun profileLegalDialogDismissesBeforeProfileAndExternalLinkRemainsAvailable() {
        signIn()
        show()
        tab("profile").performClick()
        compose.onNodeWithTag("linkedin_button_profile").performScrollTo().assertIsDisplayed()
        compose.onNodeWithText(OPACLY_LEGAL_DOCS.first().title).performScrollTo().performClick()
        compose.onNode(isDialog()).assertExists()
        compose.runOnIdle {
            val dialog = ShadowDialog.getLatestDialog() as ComponentDialog
            dialog.onBackPressedDispatcher.onBackPressed()
        }
        compose.onNode(isDialog()).assertDoesNotExist()
        tab("profile").assertIsSelected()
        back()
        tab("explore").assertIsSelected()
    }

    @Test fun revalidationPreservesTabButLogoutAndSameAccountLoginStartFresh() {
        signIn()
        show()
        search().performTextReplacement("Me")
        tab("wallet").performClick()
        compose.runOnIdle { vm.revalidateSession() }
        await { vm.canAccessPortal("DRIVER") }
        tab("wallet").assertIsSelected()
        val finished = CompletableDeferred<Unit>()
        compose.runOnIdle { vm.logOut { finished.complete(Unit) } }
        await { finished.isCompleted }
        compose.onNodeWithTag("driver_nav_bar").assertDoesNotExist()
        back()
        assertFalse(vm.canAccessPortal("DRIVER"))
        signIn()
        tab("explore").assertIsSelected()
        assertEquals("", search().fetchSemanticsNode().config[SemanticsProperties.EditableText].text)
    }

    @Test fun switchingAccountsClearsSetupSelectionAndSearchEvenWithTheSameTestToken() {
        signIn()
        val restoration = show(driverOnly = true)
        compose.runOnIdle {
            navigation.search = "Me"
            navigation.selectedId = lot.id
            navigation.startSetup(lot.id, 50.0)
        }
        compose.onNodeWithText("Parking space unavailable").assertExists()
        signIn("second@example.test")
        restoration.emulateSavedInstanceStateRestore()
        tab("explore").assertIsSelected()
        assertNull(navigation.setupId)
        assertNull(navigation.selectedId)
        assertEquals("", navigation.search)
        compose.onNode(isDialog()).assertDoesNotExist()
    }

    @Test fun lockedSessionCannotRevealAnyTabOnBackOrRestoration() {
        runBlocking {
            db.userProfileDao().saveProfile(UserProfile(email, "Driver", "DRIVER", isBiometricEnabled = true))
        }
        signIn()
        val restoration = show()
        compose.onNodeWithTag("biometric_lock_gate").assertExists()
        back()
        restoration.emulateSavedInstanceStateRestore()
        compose.onNodeWithTag("biometric_lock_gate").assertExists()
        compose.onNodeWithTag("driver_nav_bar").assertDoesNotExist()
        assertFalse(vm.canAccessPortal("DRIVER"))
    }
}

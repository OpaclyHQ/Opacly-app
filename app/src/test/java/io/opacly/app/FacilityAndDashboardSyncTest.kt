package io.opacly.app

import android.app.Application
import android.content.Context
import androidx.lifecycle.viewModelScope
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.FacilityTotals
import io.opacly.app.data.PricingSuggestion
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.AccountIdentity
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.ui.FacilityState
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionTokens
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.Job
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.asCoroutineDispatcher
import kotlinx.coroutines.cancelAndJoin
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.job
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.test.resetMain
import kotlinx.coroutines.test.setMain
import kotlinx.coroutines.withContext
import kotlinx.coroutines.withTimeout
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.io.IOException
import java.util.concurrent.Executors

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
@OptIn(ExperimentalCoroutinesApi::class)
class FacilityAndDashboardSyncTest {
    private val api = FixtureFacilityApi()
    private lateinit var model: ParkingViewModel
    private var flags = listOf(FeatureFlag("ai_pricing_enabled", true), FeatureFlag("copilot_enabled", true))
    private var now = AI_NOW
    private var price: suspend () -> PricingSuggestion = { fixturePrice() }
    private var chat: suspend (String) -> String = { error("Unexpected chat") }

    private fun scenario(role: String, test: suspend () -> Unit) {
        val email = "${role.lowercase()}@example.test"
        val tokens = object : SessionTokens {
            private var value: String? = null
            override fun get() = value
            override fun save(token: String) { value = token }
            override fun clear() { value = null }
        }
        val auth = object : OpaclyApi {
            override suspend fun login(email: String, password: String) =
                Response.success(TokenResponse("session-$email", "bearer", email, email, role))
            override suspend fun getFeatureFlags() = Response.success(flags)
            override suspend fun getUsers() = Response.success(emptyList<AdminUserItem>())
            override suspend fun register(request: RegisterRequest): Nothing = error("Unexpected registration")
            override suspend fun updateFeatureFlag(name: String, request: FeatureFlagUpdateRequest): Nothing =
                error("Unexpected flag update")
            override suspend fun deleteUser(email: String): Nothing = error("Unexpected user deletion")
        }
        Executors.newSingleThreadExecutor().asCoroutineDispatcher().use { main ->
            Dispatchers.setMain(main)
            try {
                runBlocking(main) {
                    val app = ApplicationProvider.getApplicationContext<Application>()
                    app.getSharedPreferences("opacly_session", Context.MODE_PRIVATE).edit().clear().commit()
                    val db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
                    model = ParkingViewModel(
                        app, db, { auth }, tokens, facilityApiFactory = { api },
                        verifySession = { Response.success(AuthMeResponse(true, AccountIdentity(10, email, role, true))) },
                        nowMillis = { now },
                        requestPricing = { _, _ -> price() }
                    ) { prompt, _, _ -> chat(prompt) }
                    try {
                        withTimeout(20_000) {
                            model.featureFlags.first { it == flags }
                            val signedIn = CompletableDeferred<UserProfile?>()
                            model.loginUser(email, "fixture") { signedIn.complete(it) }
                            assertEquals(email, signedIn.await()?.email)
                            model.parkingListings.first { it.isNotEmpty() }
                            model.facilities.first { !it.loading }
                            model.featureFlags.first { it == flags }
                            test()
                        }
                    } finally {
                        model.viewModelScope.coroutineContext.job.cancelAndJoin()
                        db.close()
                    }
                }
            } finally {
                Dispatchers.resetMain()
            }
        }
    }

    private fun submit(start: ((Boolean, String?) -> Unit) -> Unit) =
        CompletableDeferred<Pair<Boolean, String?>>().also { result ->
            start { ok, message -> result.complete(ok to message) }
        }

    private fun create() = submit { model.addListing("Station", "Market Road", 30.0, 5, 28.6, 77.2, it) }
    private fun update() = submit { model.setHourlyRate("1", 31.0, it) }

    private suspend fun rejected(result: CompletableDeferred<Pair<Boolean, String?>>) {
        val (ok, reason) = result.await()
        assertFalse(ok)
        assertFalse(reason.isNullOrBlank())
    }

    private suspend fun logout() {
        val done = CompletableDeferred<Unit>()
        model.logOut { done.complete(Unit) }
        done.await()
    }

    // Hold the actual request so duplicate and cancellation assertions never depend on sleeps.
    private class Barrier {
        val started = CompletableDeferred<Job>()
        val release = CompletableDeferred<Unit>()
        suspend fun pause() {
            started.complete(currentCoroutineContext().job)
            release.await()
        }
    }

    @Test fun invalidFacilityAndPriceInputsCannotReachTheServer() = scenario("OWNER") {
        val before = model.parkingListings.value
        for (rate in listOf(0.0, -1.0, Double.NaN, Double.POSITIVE_INFINITY, 10000.01)) {
            rejected(submit { model.addListing("Lot", "Road", rate, 4, 28.0, 77.0, it) })
            rejected(submit { model.setHourlyRate("1", rate, it) })
        }
        rejected(submit { model.addListing(" ", "Road", 10.0, 4, 28.0, 77.0, it) })
        rejected(submit { model.addListing("Lot", "", 10.0, 4, 28.0, 77.0, it) })
        rejected(submit { model.addListing("Lot", "Road", 10.0, 0, 28.0, 77.0, it) })
        rejected(submit { model.addListing("Lot", "Road", 10.0, 5001, 28.0, 77.0, it) })
        rejected(submit { model.addListing("Lot", "Road", 10.0, 4, Double.NaN, 77.0, it) })
        rejected(submit { model.addListing("Lot", "Road", 10.0, 4, 28.0, 181.0, it) })
        assertEquals(0, api.createCalls)
        assertEquals(0, api.updateCalls)
        assertEquals(before, model.parkingListings.value)
    }

    @Test fun ownerCreationWaitsForServerAndRejectsDuplicateSubmission() = scenario("OWNER") {
        val barrier = Barrier()
        api.beforeCreate = { barrier.pause() }
        val result = create()
        try {
            barrier.started.await()
            assertTrue(model.facilities.value.creating)
            rejected(create())
            assertEquals(1, api.createCalls)
            assertFalse(result.isCompleted)
            assertEquals(listOf("1"), model.parkingListings.value.map { it.id })
        } finally {
            barrier.release.complete(Unit)
        }
        assertTrue(result.await().first)
        val saved = model.parkingListings.first { it.size == 2 }.single { it.name == "Station" }
        assertEquals(api.spots.single { it.name == "Station" }.id.toString(), saved.id)
        assertEquals(30.0, saved.ratePerHour, 0.0)
        assertFalse(model.facilities.value.creating)
        assertEquals(1, api.createCalls)
    }

    @Test fun ownerEditsWaitForConfirmationAndBlockConcurrentWritesToSameSpot() = scenario("OWNER") {
        val barrier = Barrier()
        api.beforeUpdate = { barrier.pause() }
        val result = update()
        try {
            barrier.started.await()
            assertEquals(setOf("1"), model.facilities.value.pending)
            rejected(update())
            rejected(submit { model.setFacilityAvailability("1", false, it) })
            assertEquals(1, api.updateCalls)
            assertFalse(result.isCompleted)
            assertEquals(20.0, model.parkingListings.value.single().ratePerHour, 0.0)
            assertTrue("1" in model.facilities.value.available)
        } finally {
            barrier.release.complete(Unit)
        }
        assertTrue(result.await().first)
        model.parkingListings.first { it.singleOrNull()?.ratePerHour == 31.0 }
        assertTrue(model.facilities.value.pending.isEmpty())
        assertEquals(1, api.updateCalls)
    }

    @Test fun failedCreateAndEditsLeaveConfirmedCatalogIntactAndReleasePendingGuards() = scenario("OWNER") {
        val original = model.parkingListings.value
        api.beforeCreate = { throw IOException() }
        api.beforeUpdate = { throw IOException() }
        rejected(create())
        assertFalse(model.facilities.value.creating)
        rejected(update())
        rejected(submit { model.setFacilityAvailability("1", false, it) })
        assertEquals(1, api.createCalls)
        assertEquals(2, api.updateCalls)
        assertTrue(model.facilities.value.pending.isEmpty())
        assertTrue("1" in model.facilities.value.available)
        assertEquals(original, model.parkingListings.value)
    }

    @Test fun driverCannotPublishChangeRatesToggleAvailabilityOrDelete() = scenario("DRIVER") {
        val original = model.parkingListings.value
        rejected(create())
        rejected(update())
        rejected(submit { model.saveDynamicPricing("1", "rec-1", it) })
        rejected(submit { model.setFacilityAvailability("1", false, it) })
        rejected(submit { model.deleteListing("1", it) })
        assertEquals(0, api.createCalls)
        assertEquals(0, api.updateCalls)
        assertEquals(original, model.parkingListings.value)
    }

    @Test fun unsupportedAdminDeletionLeavesConfirmedListingVisible() = scenario("ADMIN") {
        val original = model.parkingListings.value
        rejected(submit { model.deleteListing("1", it) })
        assertEquals(original, model.parkingListings.value)
        assertTrue(model.facilities.value.pending.isEmpty())
        assertEquals(0, api.updateCalls)
    }

    private fun recommend() = CompletableDeferred<PricingSuggestion>().also { result ->
        model.getAiPricingRecommendation("1") { result.complete(it) }
    }

    private fun approve(id: String = "rec-1") = submit { model.saveDynamicPricing("1", id, it) }

    @Test fun dismissedUnrequestedAndSubstitutedRecommendationsNeverWrite() = scenario("OWNER") {
        rejected(approve())
        assertTrue(recommend().await().success)
        rejected(approve("different"))
        rejected(submit { model.saveDynamicPricing("2", "rec-1", it) })
        model.dismissPricing("1", "rec-1")
        rejected(approve())
        assertTrue(model.pricingReviews.value.isEmpty())
        assertEquals(0, api.updateCalls)
    }

    @Test fun duplicateAndReplayedApprovalsHaveExactlyOneConditionalWrite() = scenario("OWNER") {
        val saving = Barrier()
        api.beforeUpdate = { saving.pause() }
        assertTrue(recommend().await().success)
        val first = approve()
        saving.started.await()
        assertTrue("1" in model.facilities.value.pending)
        rejected(approve())
        assertFalse(model.parkingListings.value.single().isAiPricingEnabled)
        saving.release.complete(Unit)
        assertTrue(first.await().first)
        rejected(approve())
        model.parkingListings.first { it.single().isAiPricingEnabled }
        assertEquals(1, api.updateCalls)
        assertEquals("rec-1", api.lastKey)
        assertEquals("\"v1\"", api.lastMatch)
    }

    @Test fun verifiedAdminUsesTheSameVersionAndConfirmationChecks() = scenario("ADMIN") {
        assertTrue(recommend().await().success)
        assertEquals(0, api.updateCalls)
        assertTrue(approve().await().first)
        assertEquals("rec-1", api.lastKey)
        model.parkingListings.first { it.single().ratePerHour == 25.0 }
        Unit
    }

    @Test fun rejectsExpiredWrongVersionAndUnavailablePricingBeforeReviewAndAfterDelay() = scenario("OWNER") {
        price = { fixturePrice(expires = now) }
        assertFalse(recommend().await().success)
        price = { fixturePrice(version = "v2") }
        assertFalse(recommend().await().success)
        price = { throw IOException("internal-diagnostic") }
        val failure = recommend().await()
        assertFalse(failure.success)
        assertFalse(failure.error.orEmpty().contains("internal-diagnostic"))
        assertTrue(model.pricingReviews.value.isEmpty())
        price = { fixturePrice() }
        assertTrue(recommend().await().success)
        now += 300_000
        rejected(approve())
        assertEquals(0, api.updateCalls)
    }

    @Test fun expiryDuringServerRevalidationBlocksPut() = scenario("OWNER") {
        assertTrue(recommend().await().success)
        api.beforeDetail = { now += 300_000 }
        rejected(approve())
        assertEquals(0, api.updateCalls)
    }

    @Test fun transferredOwnershipOrUpdatedServerVersionInvalidatesTheReview() = scenario("OWNER") {
        assertTrue(recommend().await().success)
        val original = api.spots.single()
        api.spots = listOf(original.copy(owner_id = 11))
        rejected(approve())
        assertFalse(recommend().await().success)
        api.spots = listOf(original)
        price = { fixturePrice(id = "rec-2") }
        assertTrue(recommend().await().success)
        api.version = "\"v2\""
        rejected(approve("rec-2"))
        assertEquals(0, api.updateCalls)
        assertFalse(model.parkingListings.value.single().isAiPricingEnabled)
    }

    @Test fun rejectedAndUncertainWritesLeaveConfirmedPricesUntouchedAndRequireRegeneration() = scenario("OWNER") {
        val original = model.parkingListings.value
        for (code in listOf(401, 403, 409, 412, 429, 500, 0)) {
            val id = "rec-$code"
            price = { fixturePrice(id = id) }
            api.updateStatus = code
            api.beforeUpdate = { if (code == 0) throw IOException() }
            assertTrue(recommend().await().success)
            rejected(approve(id))
            assertEquals(id, api.lastKey)
            rejected(approve(id))
            assertFalse(recommend().await().success)
            assertEquals(original, model.parkingListings.value)
            assertTrue(model.pricingReviews.value.isEmpty())
            assertTrue(model.facilities.value.pending.isEmpty())
        }
        assertEquals(7, api.updateCalls)
    }

    @Test fun clearCancelsOnlyChatAndLateReplyCannotUnlockAnotherSendOrOverwritePricing() = scenario("OWNER") {
        val pending = Barrier()
        val first = Barrier()
        val second = Barrier()
        price = { pending.pause(); fixturePrice() }
        chat = {
            if (it == "one") {
                first.started.complete(currentCoroutineContext().job)
                withContext(NonCancellable) { first.release.await() }
                "stale reply"
            } else {
                second.pause()
                "confirmed reply"
            }
        }
        val priceResult = recommend()
        pending.started.await()
        assertFalse(recommend().await().success)
        assertTrue(model.askGemini("one"))
        first.started.await()
        assertFalse(model.askGemini("duplicate"))
        model.clearChat()
        assertTrue(model.askGemini("two"))
        second.started.await()
        first.release.complete(Unit)
        first.started.await().join()
        assertTrue(model.isChatLoading.value)
        assertTrue(model.chatMessages.value.none { it.text == "one" || it.text == "stale reply" })
        assertTrue("1" in model.pricingLoadingIds.value)
        pending.release.complete(Unit)
        assertTrue(priceResult.await().success)
        second.release.complete(Unit)
        model.isChatLoading.first { !it }
        assertEquals("confirmed reply", model.chatMessages.value.last().text)
        logout()
        assertTrue(model.pricingReviews.value.isEmpty())
        assertTrue(model.chatMessages.value.none { it.isUser || it.text == "confirmed reply" })
    }

    @Test fun failedChatAndDisabledPolicyDoNotFabricateRepliesOrSendPrompts() = scenario("DRIVER") {
        var calls = 0
        chat = { calls++; throw IOException("private") }
        assertFalse(model.askGemini("  "))
        assertFalse(model.askGemini("x".repeat(2001)))
        assertFalse(model.askGemini("places", "maps"))
        assertTrue(model.askGemini("parking"))
        model.isChatLoading.first { !it }
        assertFalse(model.chatError.value.isNullOrBlank())
        assertFalse(model.chatError.value.orEmpty().contains("private"))
        assertTrue(model.chatMessages.value.last().isUser)
        flags = listOf(FeatureFlag("copilot_enabled", false))
        model.fetchFeatureFlags()
        model.featurePolicy.first { !it.copilot }
        assertFalse(model.askGemini("blocked"))
        assertEquals(1, calls)
        logout()
        assertNull(model.chatError.value)
    }

    @Test fun logoutCancelsPendingRecommendationsAndIgnoresLateResponses() = scenario("OWNER") {
        val pending = Barrier()
        price = {
            pending.started.complete(currentCoroutineContext().job)
            withContext(NonCancellable) { pending.release.await() }
            fixturePrice()
        }
        val response = recommend()
        pending.started.await()
        try {
            logout()
            assertTrue(pending.started.await().isCancelled)
        } finally {
            pending.release.complete(Unit)
        }
        pending.started.await().join()
        assertFalse(response.isCompleted)
        assertTrue(model.pricingLoadingIds.value.isEmpty())
        assertTrue(model.pricingReviews.value.isEmpty())
        rejected(approve())
        assertEquals(0, api.updateCalls)
    }

    @Test fun dynamicPricingAndAvailabilityFollowAcknowledgedVersions() = scenario("OWNER") {
        model.featurePolicy.first { it.pricing }
        assertTrue(recommend().await().success)
        assertTrue(approve().await().first)
        val dynamic = model.parkingListings.first { it.single().isAiPricingEnabled }.single()
        assertEquals(25.0, dynamic.ratePerHour, 0.0)
        assertEquals(20.0, dynamic.originalRate, 0.0)
        assertTrue(submit { model.disableDynamicPricing("1", it) }.await().first)
        val reset = model.parkingListings.first { !it.single().isAiPricingEnabled }.single()
        assertEquals(20.0, reset.ratePerHour, 0.0)
        assertTrue(submit { model.setFacilityAvailability("1", false, it) }.await().first)
        model.facilities.first { "1" !in it.available }
        assertEquals(3, api.updateCalls)
        assertFalse(api.spots.single().is_available)
    }

    @Test fun concurrentRemoteRateChangeRefreshesConfirmedRateWithoutSendingStaleEdit() = scenario("OWNER") {
        api.spots = listOf(api.spots.single().copy(base_price = 27.0))
        rejected(update())
        assertFalse(model.facilities.value.error.isNullOrBlank())
        assertEquals(0, api.updateCalls)
        model.parkingListings.first { it.singleOrNull()?.ratePerHour == 27.0 }
        assertTrue(model.facilities.value.pending.isEmpty())
    }

    @Test fun partialOwnerInventoryCannotBeUsedForDashboardTotalsOrForeignEdits() = scenario("OWNER") {
        val spot = api.spots.single()
        api.spots = listOf(spot, spot.copy(id = 2, owner_id = 11), spot.copy(id = 3, owner_id = null))
        model.refreshFacilities()
        val state = model.facilities.first { !it.loading }
        assertNull(state.error)
        assertFalse(state.confirmed)
        assertEquals(FacilityTotals(), state.totals)
        assertEquals(listOf("1"), model.parkingListings.value.map { it.id })
        rejected(submit { model.setHourlyRate("2", 35.0, it) })
        rejected(submit { model.setHourlyRate("3", 35.0, it) })
        assertEquals(0, api.updateCalls)
    }

    @Test fun discoveryKeepsLastConfirmedDataOnFailureAndAcceptsEmptyServerResultOnRetry() = scenario("DRIVER") {
        val original = model.parkingListings.value
        val totals = FacilityTotals(facilityCount = 1)
        assertEquals(totals, model.facilities.value.totals)
        api.beforeCatalog = { throw IOException() }
        model.refreshFacilities()
        val failure = model.facilities.first { !it.loading }
        assertFalse(failure.error.isNullOrBlank())
        assertEquals(totals, failure.totals)
        assertEquals(original, model.parkingListings.value)
        api.beforeCatalog = {}
        api.spots = emptyList()
        model.refreshFacilities()
        val refreshed = model.facilities.first { !it.loading }
        assertTrue(refreshed.confirmed)
        assertNull(refreshed.error)
        assertEquals(FacilityTotals(facilityCount = 0), refreshed.totals)
        model.parkingListings.first { it.isEmpty() }
    }

    @Test fun adminSummaryRequiresCompleteServerDataAndClearsAtLogout() = scenario("ADMIN") {
        val totals = FacilityTotals(
            facilityCount = 1, completed = 6, revenue = 75.0, occupancyPercent = 25.0, activeUsers = 8
        )
        assertEquals(totals, model.facilities.value.totals)
        val original = model.parkingListings.value
        api.spots = emptyList()
        api.beforeStats = { throw IOException() }
        model.refreshFacilities()
        val failure = model.facilities.first { !it.loading }
        assertFalse(failure.error.isNullOrBlank())
        assertEquals(totals, failure.totals)
        assertEquals(original, model.parkingListings.value)
        api.beforeStats = {}
        api.stats = api.stats.copy(total_revenue = 96.0)
        model.refreshFacilities()
        val refreshed = model.facilities.first { !it.loading }
        assertNull(refreshed.error)
        assertEquals(totals.copy(facilityCount = 0, revenue = 96.0), refreshed.totals)
        logout()
        assertEquals(FacilityState(), model.facilities.value)
        assertTrue(model.parkingListings.value.isEmpty())
    }

    @Test fun lateDashboardReplyCannotRestorePrivilegesOrTotalsAfterLogout() = scenario("ADMIN") {
        val started = CompletableDeferred<Job>()
        val release = CompletableDeferred<Unit>()
        api.stats = api.stats.copy(total_active_users = 25)
        api.beforeStats = {
            started.complete(currentCoroutineContext().job)
            withContext(NonCancellable) { release.await() }
        }
        model.refreshFacilities()
        try {
            started.await()
            assertTrue(model.facilities.value.loading)
            logout()
        } finally {
            release.complete(Unit)
        }
        started.await().join()
        assertEquals(FacilityState(), model.facilities.value)
        assertTrue(model.parkingListings.value.isEmpty())
        assertNull(model.userProfile.value)
    }
}

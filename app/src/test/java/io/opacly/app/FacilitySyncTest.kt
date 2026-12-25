package io.opacly.app

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.FacilityFailure
import io.opacly.app.data.FacilitySync
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.asListing
import io.opacly.app.data.network.AccountIdentity
import io.opacly.app.data.network.AdminStats
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.BookingSpot
import io.opacly.app.data.network.BookingSpotResponse
import io.opacly.app.data.network.ChangeFacility
import io.opacly.app.data.network.CreateFacility
import io.opacly.app.data.network.FacilityApi
import io.opacly.app.data.network.FacilityCatalogResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.Headers
import okhttp3.ResponseBody.Companion.toResponseBody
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

internal class FixtureFacilityApi : FacilityApi {
    var spots = listOf(
        BookingSpot(1, "Central", 20.0, 4, true, available_slots = 3,
            latitude = 28.63, longitude = 77.21, owner_id = 10)
    )
    var stats = AdminStats(8, 6, 75.0, 25.0)
    var beforeUpdate: suspend () -> Unit = {}
    var beforeDetail: suspend () -> Unit = {}
    var beforeCreate: suspend () -> Unit = {}
    var beforeCatalog: suspend () -> Unit = {}
    var beforeStats: suspend () -> Unit = {}
    var updateCalls = 0
    var createCalls = 0
    var createStatus = 200
    var updateStatus = 200
    var version: String? = "\"v1\""
    var lastMatch: String? = null
    var lastKey: String? = null
    var exposeOwner = true
    var reply: (BookingSpot) -> BookingSpot = { it }

    private fun BookingSpot.wire() = if (exposeOwner) this else copy(owner_id = null)

    override suspend fun catalog(): Response<FacilityCatalogResponse> {
        beforeCatalog()
        return Response.success(FacilityCatalogResponse(true, spots.filter { it.is_available }.map { it.wire() }))
    }

    private fun envelope(spot: BookingSpot): Response<BookingSpotResponse> {
        val headers = Headers.Builder()
        version?.let { headers.add("ETag", it) }
        return Response.success(BookingSpotResponse(true, spot.wire()), headers.build())
    }

    override suspend fun detail(id: Long): Response<BookingSpotResponse> {
        beforeDetail()
        return spots.singleOrNull { it.id == id }?.let { envelope(it) }
            ?: Response.error(404, "{}".toResponseBody())
    }

    override suspend fun create(request: CreateFacility): Response<BookingSpot> {
        createCalls++
        beforeCreate()
        if (createStatus != 200) return Response.error(createStatus, "{}".toResponseBody())
        val spot = BookingSpot(
            (spots.maxOfOrNull { it.id } ?: 0L) + 1, request.name, request.base_price,
            request.total_capacity, request.is_available, request.dynamic_multiplier,
            latitude = request.latitude, longitude = request.longitude, owner_id = 10
        )
        spots = spots + spot
        return Response.success(reply(spot.wire()))
    }

    override suspend fun update(
        id: Long, etag: String, request: ChangeFacility, key: String?
    ): Response<BookingSpotResponse> {
        updateCalls++
        lastKey = key
        lastMatch = etag
        beforeUpdate()
        if (updateStatus != 200) return Response.error(updateStatus, "{}".toResponseBody())
        if (etag != version) return Response.error(412, "{}".toResponseBody())
        val old = spots.single { it.id == id }
        val updated = old.copy(
            base_price = request.base_price ?: old.base_price,
            dynamic_multiplier = request.dynamic_multiplier ?: old.dynamic_multiplier,
            is_available = request.is_available ?: old.is_available
        )
        spots = spots.map { if (it.id == id) updated else it }
        version = "\"v${updateCalls + 1}\""
        return envelope(reply(updated))
    }

    override suspend fun adminStats(): Response<AdminStats> {
        beforeStats()
        return Response.success(stats)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class FacilitySyncTest {
    private val api = FixtureFacilityApi()
    private val create = CreateFacility("West", 12.91, 77.63, 23.75, 5)
    private val change = ChangeFacility(base_price = 35.0)
    private lateinit var db: AppDatabase
    private lateinit var owner: ParkingRepository
    private lateinit var driver: ParkingRepository

    private fun scenario(test: suspend () -> Unit) {
        runBlocking(Dispatchers.IO) {
            val app = ApplicationProvider.getApplicationContext<Application>()
            db = Room.inMemoryDatabaseBuilder(app, AppDatabase::class.java).build()
            try {
                owner = ParkingRepository(db, "owner@example.test")
                driver = ParkingRepository(db, "driver@example.test")
                test()
            } finally {
                db.close()
            }
        }
    }

    private fun sync(repo: ParkingRepository = owner, role: String = "OWNER", id: Long = 10) =
        FacilitySync(repo, role, api, {
            Response.success(AuthMeResponse(true, AccountIdentity(id, repo.accountId, role, true)))
        }) { true }

    private suspend fun rows() = owner.facilityCatalog("OWNER").first()

    private suspend fun rejected(action: suspend () -> Unit) {
        val failure = runCatching { action() }.exceptionOrNull()
        assertTrue("Expected a facility rejection, got $failure", failure is FacilityFailure || failure is IOException)
    }

    @Test fun rawMultipliersAndForgedApprovalIdsCannotBypassPricingReview() = scenario {
        val service = sync()
        service.refresh()
        val original = rows().single()
        rejected { service.create(create.copy(dynamic_multiplier = 1.5), "West Road") }
        rejected { service.update(original, ChangeFacility(dynamic_multiplier = 1.5)) }
        val forged = ChangeFacility(dynamic_multiplier = 1.5, recommendation_id = "rec-1")
        rejected { service.update(original, forged) }
        rejected { service.update(original, forged, fixturePrice()) { AI_NOW } }
        api.exposeOwner = false
        rejected { service.pricingTarget(original) }
        assertEquals(0, api.createCalls)
        assertEquals(0, api.updateCalls)
        assertEquals(original, rows().single())
    }

    @Test fun discoveryHoldsTheBookingLockFromRequestThroughSnapshotPublication() = scenario {
        api.beforeCatalog = {
            assertTrue(db.bookingSyncLock.isLocked)
            assertFalse(db.inTransaction())
        }
        sync(driver, "DRIVER").refresh()
        assertFalse(db.bookingSyncLock.isLocked)
        assertEquals(3, driver.facilityCatalog("DRIVER").first().single().availableSlots)
    }

    @Test fun activeDiscoveryReconcilesCreatesCoordinatesRateChangesPausesAndEmptyResults() = scenario {
        api.spots = emptyList()
        api.exposeOwner = false
        val discovery = sync(driver, "DRIVER")
        val listings = driver.facilityCatalog("DRIVER")
        assertEquals(0, discovery.refresh().facilityCount)
        sync().create(create, "West Road")
        assertEquals(1, discovery.refresh().facilityCount)
        val row = listings.first().single()
        assertEquals(create.latitude, row.latitude, 0.0)
        assertEquals(create.longitude, row.longitude, 0.0)
        assertEquals(create.base_price, row.basePrice, 0.0)
        assertEquals(5, row.capacity)
        assertNull(row.availableSlots)
        assertEquals(-1, row.asListing().availableSlots)
        assertEquals("", row.address)
        val paused = api.spots.single().copy(is_available = false)
        api.spots = listOf(paused, paused.copy(id = 2, is_available = true, name = "East"))
        discovery.refresh()
        assertEquals(2L, listings.first().single().serverId)
        sync().refresh()
        assertFalse(rows().single().available)
        assertEquals("West Road", rows().single().address)
        api.spots = listOf(paused.copy(id = 2, is_available = true, name = "Edited", base_price = 39.0))
        discovery.refresh()
        assertEquals("Edited", listings.first().single().name)
        assertEquals(39.0, listings.first().single().basePrice, 0.0)
        api.spots = emptyList()
        assertEquals(0, discovery.refresh().facilityCount)
        assertTrue(listings.first().isEmpty())
    }

    @Test fun publicSpotsNeverEstablishOwnershipWithoutEvidenceEvenAfterRestart() = scenario {
        api.exposeOwner = false
        val other = ParkingRepository(db, "other@example.test")
        val second = sync(other, id = 11)
        sync().refresh()
        assertTrue(rows().isEmpty())
        sync().create(create, "West Road")
        val created = rows().single()
        sync().refresh()
        assertEquals(created.serverId, rows().single().serverId)
        second.refresh()
        assertTrue(other.facilityCatalog("OWNER").first().isEmpty())
        rejected { second.update(created, change) }
        assertEquals(0, api.updateCalls)
        sync(id = 12).refresh()
        assertTrue(rows().isEmpty())
    }

    @Test fun ownerRefreshFiltersByVerifiedSubjectAndRemovesTransferredFacilities() = scenario {
        val other = ParkingRepository(db, "other@example.test")
        val second = sync(other, id = 11)
        val first = api.spots.single()
        api.spots = listOf(first, first.copy(id = 2, owner_id = 11))
        second.refresh()
        sync().refresh()
        assertEquals(listOf(1L), rows().map { it.serverId })
        assertEquals(listOf(2L), other.facilityCatalog("OWNER").first().map { it.serverId })
        api.spots = api.spots.map { it.copy(owner_id = 11, base_price = 32.0) }
        rejected { sync().update(rows().single(), change) }
        assertEquals(0, api.updateCalls)
        sync().refresh()
        second.refresh()
        assertTrue(rows().isEmpty())
        assertEquals(listOf(32.0, 32.0), other.facilityCatalog("OWNER").first().map { it.basePrice })
    }

    @Test fun weakOrAbsentVersionsBlockWritesAndDoNotChangeConfirmedDetails() = scenario {
        sync().refresh()
        val before = rows().single()
        for (invalid in listOf(null, "W/\"weak\"", "*", "unquoted", "\"\"")) {
            api.version = invalid
            rejected { sync().update(before, change) }
            assertEquals(before, rows().single())
        }
        assertEquals(0, api.updateCalls)
    }

    @Test fun conflictRefreshesWinnersRateAndVersionWithoutRetryingOverwrite() = scenario {
        sync().refresh()
        for (status in listOf(409, 412)) {
            val before = rows().single()
            val winner = before.basePrice + 1.0
            api.beforeUpdate = {
                api.version = "\"winner-$status\""
                api.spots = listOf(api.spots.single().copy(base_price = winner))
            }
            api.updateStatus = status
            rejected { sync().update(before, change) }
            assertEquals(before.version, api.lastMatch)
            assertEquals(api.version, rows().single().version)
            assertEquals(winner, rows().single().basePrice, 0.0)
        }
        assertEquals(2, api.updateCalls)
    }

    @Test fun rejectedCreateAndEditCannotChangeOwnerRowsOrEmitSuccessNotifications() = scenario {
        sync().refresh()
        val before = rows().single()
        for (status in listOf(401, 403, 404, 422, 500, 503)) {
            api.createStatus = status
            api.updateStatus = status
            rejected { sync().create(create, "West Road") }
            rejected { sync().update(before, change) }
            assertEquals(before, rows().single())
        }
        assertTrue(owner.notifications.first().isEmpty())
    }

    @Test fun mismatchedSuccessPayloadsAndMalformedCatalogCannotReplaceConfirmedState() = scenario {
        sync().refresh()
        val before = rows().single()
        api.reply = { it.copy(latitude = null, id = 99) }
        rejected { sync().create(create, "West Road") }
        rejected { sync().update(before, change) }
        assertEquals(before, rows().single())
        val discovery = sync(driver, "DRIVER")
        discovery.refresh()
        val snapshot = driver.facilityCatalog("DRIVER").first()
        val spot = api.spots.first()
        for (invalid in listOf(spot.copy(latitude = null), spot.copy(base_price = Double.NaN),
            spot.copy(total_capacity = 0), spot.copy(available_slots = 9), spot.copy(longitude = 200.0))) {
            api.spots = listOf(invalid)
            rejected { discovery.refresh() }
        }
        api.spots = listOf(spot, spot)
        rejected { discovery.refresh() }
        assertEquals(snapshot, driver.facilityCatalog("DRIVER").first())
    }

    @Test fun disappearingDetailIsNotAConfirmedDeleteOrPermissionToPublishPartialSnapshot() = scenario {
        sync().refresh()
        val original = rows()
        api.spots = emptyList()
        rejected { sync().refresh() }
        assertEquals(original, rows())
    }
}

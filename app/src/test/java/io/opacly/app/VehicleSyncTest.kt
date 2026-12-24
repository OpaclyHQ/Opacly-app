package io.opacly.app

import android.app.Application
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import io.opacly.app.data.AppDatabase
import io.opacly.app.data.Booking
import io.opacly.app.data.ParkingRepository
import io.opacly.app.data.Vehicle
import io.opacly.app.data.VehicleFailure
import io.opacly.app.data.VehicleSync
import io.opacly.app.data.network.AccountIdentity
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.CreateVehicleRequest
import io.opacly.app.data.network.VehicleApi
import io.opacly.app.data.network.VehicleDto
import io.opacly.app.data.network.VehiclesResponse
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response
import java.net.SocketTimeoutException

internal class FixtureVehicleApi(var rows: List<VehicleDto> = emptyList()) : VehicleApi {
    var beforeList: suspend () -> Unit = {}
    var beforeAdd: suspend () -> Unit = {}
    var beforeDelete: suspend () -> Unit = {}
    var listStatus = 200
    var addStatus = 200
    var deleteStatus = 204
    var binding = true
    var userId = 17L
    var listCalls = 0
    var addCalls = 0
    var deleteCalls = 0
    val deletedIds = mutableListOf<String>()
    val keys = mutableListOf<String>()
    var reply: (VehicleDto) -> VehicleDto = { it }
    private var nextId = 1000L

    override suspend fun getVehicles(): Response<VehiclesResponse> {
        listCalls++
        beforeList()
        if (listStatus != 200) return Response.error(listStatus, "{}".toResponseBody())
        return Response.success(VehiclesResponse(true, rows, binding))
    }

    override suspend fun addVehicle(request: CreateVehicleRequest): Response<VehicleDto> {
        val account = userId
        addCalls++
        keys.add(request.idempotencyKey)
        beforeAdd()
        if (addStatus !in 200..299) return Response.error(addStatus, "{}".toResponseBody())
        while (rows.any { it.id == nextId.toString() }) nextId++
        val row = VehicleDto((nextId++).toString(), request.license_plate, request.type, account, true)
        if (userId == account) rows = rows + row
        return Response.success(addStatus, reply(row))
    }

    override suspend fun deleteVehicle(id: String): Response<Unit> {
        deleteCalls++
        deletedIds.add(id)
        beforeDelete()
        if (deleteStatus !in 200..299) return Response.error(deleteStatus, "{}".toResponseBody())
        if (deleteStatus == 204) rows = rows.filterNot { it.id == id }
        return Response.success<Unit>(deleteStatus, null)
    }
}

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class VehicleSyncTest {
    private val email = "driver@example.test"
    private val first = VehicleDto("11", "DL01AB1234", "Car", 17, true)
    private val second = VehicleDto("12", "MH02CD5678", "SUV", 17, true)
    private val registration = CreateVehicleRequest(second.license_plate, second.type, "key-1")
    private val api = FixtureVehicleApi(listOf(first))
    private lateinit var db: AppDatabase
    private lateinit var repository: ParkingRepository

    private fun database() = Room.inMemoryDatabaseBuilder(
        ApplicationProvider.getApplicationContext<Application>(), AppDatabase::class.java
    ).build()

    private fun scenario(test: suspend () -> Unit) {
        runBlocking(Dispatchers.IO) {
            db = database()
            try {
                repository = ParkingRepository(db, email)
                test()
            } finally {
                db.close()
            }
        }
    }

    private fun client(repo: ParkingRepository = repository, service: VehicleApi = api) =
        VehicleSync(repo, service, {
            Response.success(AuthMeResponse(true, AccountIdentity(17, email, "DRIVER", true)))
        }) { true }

    private suspend fun rejected(action: suspend () -> Unit) {
        val original = repository.vehicles.first()
        assertTrue("Unexpected success", runCatching { action() }.isFailure)
        assertEquals(original, repository.vehicles.first())
    }

    @Test fun canonicalPlateAndTypeAreValidatedBeforeRegistration() = scenario {
        val sync = client()
        sync.refresh()
        for (plate in listOf(" ", "A1", "ABCD", "1111", "AB.123", "AB--123", "A123456789012345", " dl-01 ab 1234 ")) {
            rejected { sync.register(registration.copy(license_plate = plate)) }
        }
        rejected { sync.register(registration.copy(type = "Van")) }
        assertEquals(0, api.addCalls)
        api.addStatus = 201
        sync.register(registration.copy(license_plate = " mh-02 cd 5678 ", type = "Bike"))
        assertEquals(1, api.addCalls)
        assertEquals(second.license_plate, api.rows.last().license_plate)
        assertEquals("Bike", api.rows.last().type)
    }

    @Test fun bookingRequiresTheSameActiveIdentityAndExplicitServerSupport() = scenario {
        val sync = client()
        val selected = sync.refresh().items.single()
        var calls = 0
        api.binding = false
        rejected { sync.withSelection(selected, {}) { calls++ } }
        api.binding = true
        sync.withSelection(selected, {}) { calls++ }
        for (row in listOf(first.copy(id = "21"), first.copy(type = "SUV"), first.copy(is_active = false))) {
            api.rows = listOf(row)
            var published = false
            val error = runCatching {
                sync.withSelection(selected, { published = selected !in it.items }) { calls++ }
            }.exceptionOrNull()
            assertTrue(error is VehicleFailure)
            assertTrue(published)
        }
        assertEquals(1, calls)
        assertTrue(repository.vehicles.first().isEmpty())
    }

    @Test fun refreshReplacesOnlyThisAccountAndOmitsInactiveVehicles() = scenario {
        val other = ParkingRepository(db, "other@example.test")
        other.addVehicle(Vehicle(first.license_plate, "Bike"))
        val sync = client()
        api.binding = false
        val original = sync.refresh()
        assertFalse(original.bookingSupported)
        assertEquals("11", original.items.single().id)
        api.rows = listOf(first.copy(is_active = false), second)
        api.binding = true
        val updated = sync.refresh()
        assertTrue(updated.bookingSupported)
        assertEquals("12", updated.items.single().id)
        assertEquals(Vehicle(second.license_plate, second.type, email), repository.vehicles.first().single())
        api.rows = emptyList()
        assertTrue(sync.refresh().items.isEmpty())
        assertTrue(repository.vehicles.first().isEmpty())
        assertEquals("Bike", other.vehicles.first().single().type)
    }

    @Test fun registrationEditAndRemovalConvergeAcrossTwoDeviceCaches() = scenario {
        val sync = client()
        val remoteDb = database()
        try {
            val other = client(ParkingRepository(remoteDb, email))
            other.refresh()
            val added = sync.register(registration).items.single { it.vehicle.licensePlate == second.license_plate }
            assertEquals(listOf("key-1"), api.keys)
            assertEquals(added, other.refresh().items.single { it.id == added.id })
            api.rows = api.rows.map { if (it.id == added.id) it.copy(type = "Bike") else it }
            val edited = other.refresh().items.single { it.id == added.id }
            assertEquals("Bike", edited.vehicle.type)
            other.delete(edited)
            assertEquals(listOf(added.id), api.deletedIds)
            assertEquals(first.id, sync.refresh().items.single().id)
            assertEquals(first.license_plate, repository.vehicles.first().single().licensePlate)
        } finally {
            remoteDb.close()
        }
    }

    @Test fun ambiguousForeignAndMalformedSnapshotsCannotPartiallyReplaceTheCache() = scenario {
        val sync = client()
        sync.refresh()
        for (bad in listOf(
            first.copy(user_id = 19), first.copy(id = ""), first.copy(id = second.id),
            first.copy(license_plate = " mh02cd5678 "), first.copy(license_plate = "--"),
            first.copy(type = "unknown")
        )) {
            api.rows = listOf(second, bad)
            rejected { sync.refresh() }
        }
        for (body in listOf(VehiclesResponse(true), VehiclesResponse(false, emptyList()))) {
            val missing = object : VehicleApi by api {
                override suspend fun getVehicles() = Response.success(body)
            }
            rejected { client(service = missing).refresh() }
        }
    }

    @Test fun failedSnapshotInsertRollsBackEvenAfterDeletingExistingRows() = scenario {
        val sync = client()
        sync.refresh()
        db.openHelper.writableDatabase.execSQL("""CREATE TRIGGER abort_vehicle BEFORE INSERT ON vehicles
            WHEN NEW.licensePlate = 'MH02CD5678' BEGIN SELECT RAISE(ABORT, 'test rollback'); END""")
        api.rows = listOf(first.copy(type = "Bike"), second)
        rejected { sync.refresh() }
        assertEquals("Car", repository.vehicles.first().single().type)
    }

    @Test fun unsupportedForbiddenConflictAndServerErrorsPreserveConfirmedInventory() = scenario {
        val sync = client()
        val target = sync.refresh().items.single()
        for (code in listOf(401, 403, 404, 409, 422, 503)) {
            api.listStatus = code
            rejected { sync.refresh() }
            api.listStatus = 200
            api.addStatus = code
            rejected { sync.register(registration) }
            api.deleteStatus = code
            rejected { sync.delete(target) }
        }
        api.deleteStatus = 200
        rejected { sync.delete(target) }
        assertEquals(listOf(first), api.rows)
    }

    @Test fun timeoutsAndMismatchedCreateRepliesLeaveRoomUntouched() = scenario {
        val sync = client()
        val target = sync.refresh().items.single()
        api.beforeAdd = { throw SocketTimeoutException() }
        api.beforeDelete = { throw SocketTimeoutException() }
        rejected { sync.register(registration) }
        rejected { sync.delete(target) }
        api.beforeAdd = {}
        api.reply = { it.copy(user_id = 21) }
        rejected { sync.register(registration) }
    }

    @Test fun activeAndPendingBookingsBlockDeleteAndCompletedHistorySurvivesRemoval() = scenario {
        val sync = client()
        val target = sync.refresh().items.single()
        val booking = Booking(
            id = 7, parkingId = "1", parkingName = "Lot", vehicleNo = first.license_plate,
            fromTime = "10:00", toTime = "11:00", amount = 20.0, status = "PENDING",
            dateStr = "2026-01-01", accountId = email, serverId = 31, serverUserId = 17
        )
        db.bookingDao().insert(booking)
        rejected { sync.delete(target) }
        db.bookingDao().update(booking.copy(status = "ACTIVE"))
        rejected { sync.delete(target) }
        assertEquals(0, api.deleteCalls)
        val completed = booking.copy(status = "COMPLETED")
        db.bookingDao().update(completed)
        assertTrue(sync.delete(target).items.isEmpty())
        assertEquals(completed, db.bookingDao().confirmed(email, 31))
    }
}

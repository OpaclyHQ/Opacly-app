package io.opacly.app.data

import com.squareup.moshi.JsonClass
import com.squareup.moshi.Moshi
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.CreateVehicleRequest
import io.opacly.app.data.network.VehicleApi
import io.opacly.app.data.network.VehicleDto
import io.opacly.app.data.network.verifiedIdentity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import java.util.Locale

internal val vehicleTypes = listOf("Car", "SUV", "Bike")

// No server plate policy is published yet. Accept ASCII groups, normalize common
// separators and reject punctuation, all-letter and all-number registrations.
internal fun normalizedPlate(input: String): String? {
    val raw = input.trim().filterNot { it == ' ' || it == '\t' }
    if (!raw.matches(Regex("[A-Za-z0-9]+(-[A-Za-z0-9]+)*"))) return null
    return raw.replace("-", "").uppercase(Locale.ROOT).takeIf {
        it.length in 4..15 && it.any(Char::isDigit) && it.any(Char::isLetter)
    }
}

internal data class RegisteredVehicle(val id: String, val userId: Long, val vehicle: Vehicle)
internal data class VehicleSnapshot(val items: List<RegisteredVehicle>, val bookingSupported: Boolean)

// Room v6 already has a nullable TEXT vehicle payload on each pending request.
// A retry must bind the original registration even if its plate was reassigned.
@JsonClass(generateAdapter = true)
internal data class BookingVehicle(val plate: String, val id: String?, val userId: Long?) {
    fun encode(): String = adapter.toJson(this)

    companion object {
        private val adapter by lazy { Moshi.Builder().build().adapter(BookingVehicle::class.java) }

        fun decode(value: String): BookingVehicle =
            if (value.startsWith("{")) requireNotNull(adapter.fromJson(value))
            else BookingVehicle(value, null, null) // Legacy attempts can be reconciled, never resubmitted.
    }
}

internal val BookingAttempt.registration: BookingVehicle?
    get() = vehicle?.let { BookingVehicle.decode(it) }

internal class VehicleFailure(message: String) : Exception(message)
internal class VehicleSessionChanged : Exception()

private fun invalid(): Nothing = throw VehicleFailure("Vehicle details could not be verified. Refresh and retry.")

private fun Response<*>.requireStatus(vararg expected: Int) {
    if (code() in expected) return
    throw VehicleFailure(when (code()) {
        401, 403 -> "Vehicle access denied. Sign in again."
        404, 405, 501 -> "Vehicle service unavailable on the server. Refresh before retrying."
        409 -> "Vehicle conflict. Check for a duplicate registration or an active booking."
        422 -> "Check the registration number and vehicle type."
        else -> "Vehicle request failed (HTTP ${code()}). Refresh and retry."
    })
}

internal class VehicleSync(
    private val repository: ParkingRepository,
    private val api: VehicleApi,
    private val verifySession: suspend () -> Response<AuthMeResponse>?,
    private val authorized: () -> Boolean
) {
    private val db = repository.database
    private val account = repository.accountId

    private suspend fun checkAccess() {
        currentCoroutineContext().ensureActive()
        if (!authorized()) throw VehicleFailure("Unlock your driver account and retry.")
    }

    private suspend fun driverId(): Long {
        checkAccess()
        val response = verifySession() ?: invalid()
        if (response.code() in setOf(401, 403)) throw VehicleSessionChanged()
        response.requireStatus(200)
        val principal = response.body()?.verifiedIdentity(account)
        if (principal == null || principal.role != "DRIVER") throw VehicleSessionChanged()
        checkAccess()
        return principal.id
    }

    private fun VehicleDto.checked(driver: Long): RegisteredVehicle {
        val plate = normalizedPlate(license_plate) ?: invalid()
        if (user_id != driver || !id.matches(Regex("[A-Za-z0-9_-]{1,128}")) || id == "0" ||
            type !in vehicleTypes
        ) invalid()
        return RegisteredVehicle(id, driver, Vehicle(plate, type, account))
    }

    private suspend fun fetch(driver: Long): VehicleSnapshot {
        val response = api.getVehicles()
        checkAccess()
        response.requireStatus(200)
        val body = response.body()?.takeIf { it.success } ?: invalid()
        val ids = mutableSetOf<String>()
        val plates = mutableSetOf<String>()
        val rows = (body.vehicles ?: invalid()).mapNotNull { dto ->
            val row = dto.checked(driver)
            if (!ids.add(row.id)) invalid()
            if (!dto.is_active) return@mapNotNull null
            if (!plates.add(row.vehicle.licensePlate)) invalid()
            row
        }
        return VehicleSnapshot(rows, body.booking_vehicle_id_supported)
    }

    private suspend fun commit(snapshot: VehicleSnapshot): VehicleSnapshot {
        checkAccess()
        repository.replaceVehicles(snapshot.items.map { it.vehicle })
        checkAccess()
        return snapshot
    }

    suspend fun refresh(): VehicleSnapshot = db.vehicleSyncLock.withLock {
        commit(fetch(driverId()))
    }

    suspend fun register(request: CreateVehicleRequest): VehicleSnapshot = db.vehicleSyncLock.withLock {
        val plate = normalizedPlate(request.license_plate) ?: throw VehicleFailure("Check the license plate.")
        if (request.type !in vehicleTypes || request.idempotencyKey.isBlank()) invalid()
        val driver = driverId()
        val snapshot = fetch(driver)
        if (snapshot.items.any { it.vehicle.licensePlate == plate }) {
            throw VehicleFailure("Vehicle already registered. Refresh your vehicles.")
        }
        val response = api.addVehicle(request.copy(license_plate = plate))
        response.requireStatus(200, 201)
        val row = response.body()?.takeIf { it.is_active }?.checked(driver) ?: invalid()
        if (row.vehicle.licensePlate != plate || row.vehicle.type != request.type ||
            snapshot.items.any { it.id == row.id }
        ) invalid()
        commit(snapshot.copy(items = snapshot.items + row))
    }

    suspend fun delete(target: RegisteredVehicle): VehicleSnapshot = db.vehicleSyncLock.withLock {
        val snapshot = fetch(driverId())
        if (target !in snapshot.items) throw VehicleFailure("Vehicle changed. Refresh before removing it.")
        val plate = target.vehicle.licensePlate
        if (repository.hasActiveBookingForVehicle(plate) ||
            db.bookingDao().attempt(account, "create")?.registration?.let {
                it.id == target.id || normalizedPlate(it.plate) == plate
            } == true
        ) throw VehicleFailure("Cannot remove a vehicle with a pending or active booking.")
        checkAccess()
        api.deleteVehicle(target.id).requireStatus(204)
        commit(snapshot.copy(items = snapshot.items - target))
    }

    // Keep another refresh or removal from racing the reservation. The server must
    // also enforce ownership in the debit transaction, including idempotent replays.
    suspend fun <T> withSelection(
        selected: RegisteredVehicle,
        publish: (VehicleSnapshot) -> Unit,
        reserve: suspend () -> T
    ): T = db.vehicleSyncLock.withLock {
        val snapshot = commit(fetch(driverId()))
        publish(snapshot)
        if (selected !in snapshot.items) throw VehicleFailure("Vehicle changed. Select a registered vehicle again.")
        if (!snapshot.bookingSupported) throw VehicleFailure("The server cannot verify vehicles for booking yet.")
        reserve()
    }
}

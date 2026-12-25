package io.opacly.app.data

import androidx.room.withTransaction
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.BookingSpot
import io.opacly.app.data.network.BookingSpotResponse
import io.opacly.app.data.network.ChangeFacility
import io.opacly.app.data.network.CreateFacility
import io.opacly.app.data.network.FacilityApi
import io.opacly.app.data.network.verifiedIdentity
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.sync.withLock
import retrofit2.Response
import java.util.Locale

// An active public catalog is not a complete operator inventory or a settlement report.
internal data class FacilityTotals(
    val facilityCount: Int? = null,
    val active: Int? = null,
    val pending: Int? = null,
    val completed: Int? = null,
    val revenue: Double? = null,
    val occupancyPercent: Double? = null,
    val activeUsers: Int? = null
)

internal fun FacilityRecord.asListing() = ParkingListing(
    id = serverId.toString(), name = name,
    address = address.ifBlank { String.format(Locale.US, "%.5f, %.5f", latitude, longitude) },
    latitude = latitude, longitude = longitude, ratePerHour = basePrice * multiplier,
    totalSlots = capacity, availableSlots = availableSlots ?: -1,
    isAiPricingEnabled = multiplier > 1.0, originalRate = basePrice,
    accountId = accountId, isPublic = role != "OWNER"
)

internal class FacilityFailure(message: String) : Exception(message)
internal class FacilitySessionChanged : Exception()

private fun invalid(): Nothing = throw FacilityFailure("Incomplete facility response. Refresh and try again.")

private fun <T> Response<T>.confirmed(): T {
    if (code() != 200) throw FacilityFailure("Facility request failed (HTTP ${code()}). Refresh and try again.")
    return body() ?: invalid()
}

// Never use a weak validator, a list ETag or a locally generated version for If-Match.
private fun Response<*>.version(): String? = headers()["ETag"]?.takeIf {
    it.length > 2 && it.first() == '"' && it.last() == '"' &&
        it.substring(1, it.lastIndex).all { c -> c in '!'..'~' && c != '"' }
}

internal class FacilitySync(
    private val repository: ParkingRepository,
    private val role: String,
    private val api: FacilityApi,
    private val verifySession: suspend () -> Response<AuthMeResponse>?,
    private val authorized: () -> Boolean
) {
    private val db = repository.database
    private val account = repository.accountId

    private suspend fun checkAccess() {
        currentCoroutineContext().ensureActive()
        if (!authorized()) throw FacilityFailure("Your session changed. Unlock or sign in and retry.")
    }

    private suspend fun operatorId(): Long {
        checkAccess()
        val response = verifySession()
        if (response?.code() in setOf(401, 403)) throw FacilitySessionChanged()
        val principal = response?.confirmed()?.verifiedIdentity(account)
        if (role !in setOf("ADMIN", "OWNER") || principal == null || principal.role != role) {
            throw FacilitySessionChanged()
        }
        checkAccess()
        return principal.id
    }

    private fun BookingSpot.record(
        version: String? = null, previous: FacilityRecord? = null, owner: Long? = owner_id
    ): FacilityRecord {
        if (id <= 0 || name.isBlank() || latitude == null || latitude !in -90.0..90.0 ||
            longitude == null || longitude !in -180.0..180.0 || total_capacity <= 0 ||
            base_price <= 0 || dynamic_multiplier < 1 || !(base_price * dynamic_multiplier).isFinite() ||
            (available_slots != null && available_slots !in 0..total_capacity) ||
            (owner_id != null && owner_id <= 0)
        ) invalid()
        val address = previous?.takeIf { it.latitude == latitude && it.longitude == longitude }?.address.orEmpty()
        return FacilityRecord(
            account, role, id, name, latitude, longitude, base_price, dynamic_multiplier,
            total_capacity, available_slots, is_available, version, address, escrow_supported, owner
        )
    }

    suspend fun refresh(): FacilityTotals {
        // A slower discovery response must not overwrite a newer booking's capacity.
        val lock = if (role == "DRIVER") db.bookingSyncLock else db.facilitySyncLock
        return lock.withLock { refreshLocked() }
    }

    private suspend fun refreshLocked(): FacilityTotals {
        checkAccess()
        val operator = if (role == "DRIVER") null else operatorId()
        val response = api.catalog().confirmed()
        val spots = response.data?.takeIf { response.success } ?: invalid()
        if (spots.distinctBy { it.id }.size != spots.size) invalid()
        val active = spots.filter { it.is_available }
        val rows = if (role == "OWNER") {
            ownedRows(spots, requireNotNull(operator))
        } else active.map { it.record() }
        val totals = when (role) {
            "ADMIN" -> {
                checkAccess()
                val stats = api.adminStats().confirmed()
                if (stats.total_active_users < 0 || stats.total_completed_bookings < 0 ||
                    !stats.total_revenue.isFinite() || stats.total_revenue < 0 ||
                    stats.occupancy_rate_percent !in 0.0..100.0
                ) invalid()
                FacilityTotals(
                    facilityCount = rows.size, completed = stats.total_completed_bookings,
                    revenue = stats.total_revenue, occupancyPercent = stats.occupancy_rate_percent,
                    activeUsers = stats.total_active_users
                )
            }
            "DRIVER" -> FacilityTotals(facilityCount = rows.size)
            else -> FacilityTotals()
        }
        checkAccess()
        if (role == "DRIVER") {
            db.withTransaction {
                repository.cacheBookingSpots(active)
                repository.replaceFacilities(role, rows)
            }
        } else repository.replaceFacilities(role, rows)
        return totals
    }

    private suspend fun ownedRows(spots: List<BookingSpot>, operator: Long): List<FacilityRecord> {
        // FastAPI currently omits owner_id. Only a confirmed create binds such an ID to
        // this operator. Public absence can mean paused, so re-read known IDs individually.
        val known = repository.facilityCatalog(role).first().filter { it.ownerId == operator }.associateBy { it.serverId }
        val catalog = spots.associateBy { it.id }
        val ids = known.keys + spots.filter { it.owner_id == operator }.map { it.id }
        return ids.mapNotNull { id ->
            val claimedOwner = catalog[id]?.owner_id
            if (claimedOwner != null && claimedOwner != operator) return@mapNotNull null
            checkAccess()
            val response = api.detail(id)
            val spot = response.spot(id)
            if (spot.owner_id != null && spot.owner_id != operator) return@mapNotNull null
            spot.record(response.version(), known[id], operator)
        }
    }

    private fun Response<BookingSpotResponse>.spot(id: Long): BookingSpot {
        val body = confirmed()
        return body.data?.takeIf { body.success && it.id == id } ?: invalid()
    }

    suspend fun create(request: CreateFacility, address: String) = db.facilitySyncLock.withLock {
        // A new facility has no server ID or version against which to issue an approval.
        if (request.dynamic_multiplier != 1.0) throw FacilityFailure(INVALID_PRICE)
        val operator = operatorId()
        val spot = api.create(request).confirmed()
        if (spot.name != request.name || spot.latitude != request.latitude || spot.longitude != request.longitude ||
            spot.base_price != request.base_price || spot.total_capacity != request.total_capacity ||
            spot.dynamic_multiplier != request.dynamic_multiplier || spot.is_available != request.is_available ||
            (spot.owner_id != null && spot.owner_id != operator)
        ) invalid()
        val row = spot.record(owner = operator).copy(address = address)
        checkAccess()
        repository.saveFacility(row)
    }

    private suspend fun current(
        expected: FacilityRecord, operator: Long, requireOwner: Boolean = false
    ): FacilityRecord {
        checkAccess()
        val response = api.detail(expected.serverId)
        val spot = response.spot(expected.serverId)
        if (role == "OWNER" && (requireOwner || spot.owner_id != null) && spot.owner_id != operator) {
            throw FacilityFailure("Facility ownership changed. Refresh your facilities.")
        }
        return spot.record(response.version(), expected, expected.ownerId)
    }

    private suspend fun conflict(row: FacilityRecord): Nothing {
        checkAccess()
        repository.saveFacility(row)
        throw FacilityFailure("This facility changed on the server. Review the refreshed details before saving.")
    }

    private suspend fun checkedDetail(expected: FacilityRecord, operator: Long, pricing: Boolean): FacilityRecord {
        if (expected.accountId != account || expected.role != role ||
            (role == "OWNER" && expected.ownerId != operator)
        ) throw FacilityFailure("You cannot edit this facility.")
        val latest = current(expected, operator, requireOwner = pricing)
        val version = latest.version
            ?: throw FacilityFailure("Server version checks are unavailable. No changes were sent.")
        if (expected.copy(version = expected.version ?: version, availableSlots = latest.availableSlots) != latest) {
            conflict(latest)
        }
        checkAccess()
        return latest
    }

    // Snapshot the authoritative owner and strong version before contacting the proxy.
    suspend fun pricingTarget(expected: FacilityRecord): FacilityRecord = db.facilitySyncLock.withLock {
        checkedDetail(expected, operatorId(), pricing = true)
    }

    suspend fun update(
        expected: FacilityRecord,
        change: ChangeFacility,
        approval: PricingSuggestion? = null,
        now: () -> Long = System::currentTimeMillis
    ) = db.facilitySyncLock.withLock {
        // Manual edits can reset dynamic pricing, but cannot supply a new multiplier.
        val setsDynamicRate = change.dynamic_multiplier != null && change.dynamic_multiplier != 1.0
        if (approval == null && (setsDynamicRate || change.recommendation_id != null)) {
            throw FacilityFailure(INVALID_PRICE)
        }
        val operator = operatorId()
        val latest = checkedDetail(expected, operator, pricing = approval != null)
        val version = requireNotNull(latest.version)
        // The lock, identity and detail reads can all outlive a short-lived recommendation.
        if (approval != null && (!approval.validFor(latest, now()) || change != approval.change(latest))) {
            throw FacilityFailure(INVALID_PRICE)
        }
        val response = api.update(expected.serverId, version, change)
        if (response.code() == 409 || response.code() == 412) {
            conflict(current(expected, operator))
        }
        val spot = response.spot(expected.serverId)
        val next = response.version() ?: invalid()
        if (next == version || (approval != null && spot.base_price != latest.basePrice) ||
            (approval != null && role == "OWNER" && spot.owner_id != operator) ||
            (change.base_price != null && spot.base_price != change.base_price) ||
            (change.dynamic_multiplier != null && spot.dynamic_multiplier != change.dynamic_multiplier) ||
            (change.is_available != null && spot.is_available != change.is_available) ||
            (role == "OWNER" && spot.owner_id != null && spot.owner_id != operator)
        ) invalid()
        val row = spot.record(next, expected, expected.ownerId)
        checkAccess()
        repository.saveFacility(row)
    }
}

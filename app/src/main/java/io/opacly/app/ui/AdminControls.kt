package io.opacly.app.ui

import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.SimpleSuccessResponse
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import retrofit2.Response
import java.io.IOException

internal data class AdminState(
    val authorized: Boolean = false,
    val loadingFlags: Boolean = false,
    val loadingUsers: Boolean = false,
    val flagError: String? = null,
    val userError: String? = null,
    val pendingFlags: Set<String> = emptySet(),
    val pendingUsers: Set<String> = emptySet(),
    val pendingListings: Set<String> = emptySet()
)

// Until the first confirmed snapshot, leave optional features and new reservations off.
internal data class FeaturePolicy(
    val maintenance: Boolean = true,
    val escrow: Boolean = false,
    val pricing: Boolean = false,
    val biometricEnrollment: Boolean = false,
    val announcements: Boolean = false,
    val quickFill: Boolean = false,
    val copilot: Boolean = false
) {
    val canReserve get() = !maintenance

    companion object {
        fun from(flags: List<FeatureFlag>): FeaturePolicy {
            val enabled = flags.filter { it.value }.mapTo(mutableSetOf()) { it.name }
            val maintenance = "maintenance_mode" in enabled
            return FeaturePolicy(
                maintenance = maintenance,
                escrow = "escrow_system_enabled" in enabled,
                pricing = !maintenance && "ai_pricing_enabled" in enabled,
                copilot = !maintenance && "copilot_enabled" in enabled,
                biometricEnrollment = "biometrics_enabled" in enabled,
                announcements = "announcements_enabled" in enabled,
                quickFill = "seed_accounts_quickfill_enabled" in enabled
            )
        }
    }
}

// Calls and publications are serialized on the ViewModel's main dispatcher. Public flag
// reads belong to the session, while the directory and mutations also require admin access.
internal class AdminControls(
    private val session: () -> CoroutineScope,
    private val canManage: () -> Boolean,
    private val service: () -> OpaclyApi,
    private val sessionFailure: suspend (Exception) -> Boolean
) {
    private val status = MutableStateFlow(AdminState())
    val state = status.asStateFlow()
    // Keep the existing directory observers in sync before publishing load completion.
    private val userError = MutableStateFlow<String?>(null)
    val directoryError = userError.asStateFlow()
    private val loadingUsers = MutableStateFlow(false)
    val directoryLoading = loadingUsers.asStateFlow()
    private var current: AdminState
        get() = status.value
        set(value) {
            userError.value = value.userError
            loadingUsers.value = value.loadingUsers
            status.value = value
        }
    private val flags = MutableStateFlow<List<FeatureFlag>>(emptyList())
    val featureFlags = flags.asStateFlow()
    private val policy = MutableStateFlow(FeaturePolicy())
    val featurePolicy = policy.asStateFlow()
    private val users = MutableStateFlow<List<AdminUserItem>>(emptyList())
    val directory = users.asStateFlow()
    private var adminScope: CoroutineScope? = null
    private var flagRead: Job? = null
    private var userRead: Job? = null

    // A lock or role change can happen before the session observer gets a chance to run.
    private fun authorizedScope(): CoroutineScope? {
        if (!canManage()) setAuthorized(false)
        return adminScope
    }

    fun reset() {
        adminScope?.cancel()
        adminScope = null
        flagRead?.cancel()
        userRead?.cancel()
        users.value = emptyList()
        flags.value = emptyList()
        policy.value = FeaturePolicy()
        current = AdminState()
    }

    fun setAuthorized(allowed: Boolean) {
        if (allowed == current.authorized) return
        if (allowed) {
            val context = session().coroutineContext
            adminScope = CoroutineScope(context + SupervisorJob(context[Job]))
            current = current.copy(authorized = true)
            fetchUsers()
        } else {
            adminScope?.cancel()
            adminScope = null
            users.value = emptyList()
            val interrupted = current.pendingFlags.isNotEmpty()
            current = AdminState(loadingFlags = current.loadingFlags)
            if (interrupted) fetchFlags()
        }
    }

    private fun publishFlags(snapshot: List<FeatureFlag>) {
        policy.value = FeaturePolicy.from(snapshot)
        flags.value = snapshot
    }

    private fun httpError(code: Int): String = when (code) {
        401 -> "Your session was rejected. Sign in again."
        403 -> "Permission denied. Check your access."
        409 -> "The record changed. Refresh and try again."
        else -> "Server request failed (HTTP $code). Please retry."
    }

    // An obsolete GET must never restore deleted rows or overwrite an acknowledged PUT.
    // Check cancellation even when a service completes a cancelled request normally.
    private suspend fun <T> request(
        call: suspend () -> Response<T>,
        accept: (T?) -> Boolean
    ): String? {
        val response = try {
            call()
        } catch (error: Exception) {
            // Propagate parent cancellation, but finish a request whose own timeout expired.
            currentCoroutineContext().ensureActive()
            if (error is CancellationException) return "Request cancelled or timed out. Please retry."
            if (sessionFailure(error)) throw CancellationException("Session reset")
            return if (error is IOException) "Could not reach the server. Check your connection and retry."
            else "Could not complete the request. Please retry."
        }
        currentCoroutineContext().ensureActive()
        if (!response.isSuccessful) return httpError(response.code())
        return if (accept(response.body())) null else "The response was incomplete or inconsistent. Refresh and retry."
    }

    fun fetchFlags() {
        if (current.pendingFlags.isNotEmpty()) return
        flagRead?.cancel()
        current = current.copy(loadingFlags = true, flagError = null)
        flagRead = session().launch {
            val error = request({ service().getFeatureFlags() }) { rows ->
                if (rows == null || rows.any { it.name.isBlank() } || rows.distinctBy { it.name }.size != rows.size) {
                    return@request false
                }
                publishFlags(rows)
                true
            }
            current = current.copy(loadingFlags = false, flagError = error)
        }
    }

    fun fetchUsers() {
        val scope = authorizedScope() ?: return
        if (current.pendingUsers.isNotEmpty()) return
        userRead?.cancel()
        current = current.copy(loadingUsers = true, userError = null)
        userRead = scope.launch {
            val error = request({ service().getUsers() }) { rows ->
                if (rows == null || rows.any { it.email.isBlank() } ||
                    rows.distinctBy { it.email.trim().lowercase() }.size != rows.size
                ) return@request false
                users.value = rows
                true
            }
            current = current.copy(loadingUsers = false, userError = error)
        }
    }

    fun updateFlag(name: String, value: Boolean, complete: (Boolean) -> Unit) {
        val scope = authorizedScope()
        val flag = flags.value.singleOrNull { it.name == name }
        if (scope == null || flag == null || flag.is_protected) {
            current = current.copy(flagError = "This flag is unavailable or protected.")
            complete(false)
            return
        }
        if (name in current.pendingFlags) {
            complete(false)
            return
        }
        flagRead?.cancel()
        current = current.copy(
            loadingFlags = false, flagError = null, pendingFlags = current.pendingFlags + name
        )
        scope.launch {
            val error = request({ service().updateFeatureFlag(name, FeatureFlagUpdateRequest(value)) }) { saved ->
                if (saved == null || saved.name != name || saved.value != value) return@request false
                publishFlags(flags.value.map { if (it.name == name) saved else it })
                true
            }
            current = current.copy(
                pendingFlags = current.pendingFlags - name, flagError = error ?: current.flagError
            )
            complete(error == null)
        }
    }

    fun deleteUser(email: String, complete: (Boolean, String) -> Unit) {
        val scope = authorizedScope()
        val target = users.value.singleOrNull { it.email == email }
        if (scope == null || target == null || target.is_protected) {
            val error = "This account is unavailable or protected."
            current = current.copy(userError = error)
            complete(false, error)
            return
        }
        if (email in current.pendingUsers) {
            complete(false, "Deletion is already in progress.")
            return
        }
        userRead?.cancel()
        current = current.copy(
            loadingUsers = false, userError = null, pendingUsers = current.pendingUsers + email
        )
        scope.launch {
            val error = request({ service().deleteUser(email) }) {
                // DELETE can acknowledge with 204 No Content.
                users.value = users.value.filterNot { it.email == email }
                true
            }
            current = current.copy(
                pendingUsers = current.pendingUsers - email, userError = error ?: current.userError
            )
            complete(error == null, error ?: "User deleted.")
        }
    }

    fun deleteListing(
        id: String,
        send: suspend () -> Response<SimpleSuccessResponse>,
        removeConfirmed: suspend () -> Unit,
        complete: (Boolean, String?) -> Unit
    ) {
        val scope = authorizedScope()
        if (scope == null || id in current.pendingListings) {
            complete(false, if (scope == null) "Administrator access required." else "Deletion is already in progress.")
            return
        }
        current = current.copy(pendingListings = current.pendingListings + id)
        scope.launch {
            var error = request({
                val response = send()
                if (response.code() == 204) Response.success(SimpleSuccessResponse(true)) else response
            }) { it?.success == true }
            if (error == null) {
                try {
                    removeConfirmed()
                } catch (failure: Exception) {
                    currentCoroutineContext().ensureActive()
                    error = "Facility deleted on the server. Refresh the local list."
                }
            }
            currentCoroutineContext().ensureActive()
            current = current.copy(pendingListings = current.pendingListings - id)
            complete(error == null, error)
        }
    }
}

package io.opacly.app.ui

// [SPEC VERIFIED: /.app/app_user_flows.md - Customer Booking, Vendor Check-in, Role-Based Flow Management]
// [SPEC VERIFIED: /.app/app_feature_flags.md - Feature Flags Resolution and Payout/Portal Gateways]
// [SPEC VERIFIED: /.app/app_error_handling.md - Network Recovery & User-friendly Mapped Errors]
// [SPEC VERIFIED: /.app/app_loading_empty_offline.md - Cached reads and network recovery]
import android.app.Application
import android.content.Context
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.opacly.app.data.*
import io.opacly.app.data.security.BiometricGate
import io.opacly.app.data.security.BiometricVerifier
import io.opacly.app.data.security.PasswordPolicy
import io.opacly.app.data.security.deleteBiometricKey
import io.opacly.app.data.security.SecureStorage
import io.opacly.app.data.security.StorageException
import io.opacly.app.data.security.StorageFailure
import io.opacly.app.data.network.ApiInitializationException
import io.opacly.app.data.network.AuthMeResponse
import io.opacly.app.data.network.BookingApi
import io.opacly.app.data.network.ChangeFacility
import io.opacly.app.data.network.CreateFacility
import io.opacly.app.data.network.DeviceConnection
import io.opacly.app.data.network.NotificationApi
import io.opacly.app.data.network.deviceConnectivity
import io.opacly.app.data.network.FacilityApi
import io.opacly.app.data.network.WalletApi
import io.opacly.app.data.network.CreateVehicleRequest
import io.opacly.app.data.network.VehicleApi
import io.opacly.app.data.network.CustomerSignupRequest
import io.opacly.app.data.network.GeocodePlace
import io.opacly.app.data.network.GeocodingService
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.OpaclyPlatformApi
import io.opacly.app.data.network.PasswordResetRequest
import io.opacly.app.data.network.PrivacyConsentRequest
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.RegisterResponse
import io.opacly.app.data.network.RetrofitClient
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.data.network.initializeApi
import io.opacly.app.data.network.isLoginToken
import io.opacly.app.data.network.portalRole
import io.opacly.app.data.network.verifiedIdentity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Deferred
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.async
import kotlinx.coroutines.awaitAll
import kotlinx.coroutines.cancel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.job
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.Response
import java.io.IOException
import java.security.MessageDigest
import java.util.UUID

internal interface SessionTokens {
    fun get(): String?
    fun save(token: String)
    fun clear()
    fun invalidate() = clear()
}

internal sealed interface SessionFailure {
    data class Storage(val reason: StorageFailure) : SessionFailure
    data object ApiInitialization : SessionFailure
}

sealed interface SessionStatus {
    data object Restoring : SessionStatus
    data object SignedOut : SessionStatus
    data object Locked : SessionStatus
    data class Verified(val profile: UserProfile, val allowedRoles: Set<String>) : SessionStatus
}

// FastAPI currently grants one role. Never infer another portal from a profile or link.
internal fun SessionStatus.authorizedRole(): String? {
    if (this !is SessionStatus.Verified) return null
    val role = allowedRoles.singleOrNull() ?: return null
    return role.takeIf { it == profile.role && it.portalRole() == it }
}

internal data class VehicleState(
    val items: List<RegisteredVehicle> = emptyList(),
    val selected: RegisteredVehicle? = null,
    val confirmed: Boolean = false,
    val bookingSupported: Boolean = false,
    val loading: Boolean = false,
    val creating: Boolean = false,
    val deletingId: String? = null,
    val error: String? = null
) {
    val busy get() = loading || creating || deletingId != null
    val canBook get() = confirmed && !busy && bookingSupported && selected != null && selected in items

    fun select(id: String): VehicleState {
        if (busy || !confirmed || !bookingSupported) return this
        return copy(selected = items.singleOrNull { it.id == id }, error = null)
    }

    fun reconcile(snapshot: VehicleSnapshot): VehicleState {
        // Preselect the first registration only for an empty garage. A replacement,
        // edit or removal requires the driver to choose again and review payment.
        val next = if (items.isEmpty()) snapshot.items.firstOrNull()
            else selected?.takeIf { it in snapshot.items }
        return VehicleState(snapshot.items, next, confirmed = true, bookingSupported = snapshot.bookingSupported)
    }
}

internal data class FacilityState(
    val loading: Boolean = false,
    val confirmed: Boolean = false,
    val error: String? = null,
    val creating: Boolean = false,
    val pending: Set<String> = emptySet(),
    val available: Set<String> = emptySet(),
    val totals: FacilityTotals = FacilityTotals()
)

internal class PricingReview(
    val original: FacilityRecord,
    val snapshot: FacilityRecord,
    val suggestion: PricingSuggestion
) {
    val listing = original.asListing()
}

class ParkingViewModel internal constructor(
    application: Application,
    private val database: AppDatabase,
    apiFactory: () -> OpaclyApi,
    private val tokens: SessionTokens,
    private val removeBiometricKey: suspend (String) -> Unit = ::deleteBiometricKey,
    private val platformApiFactory: (() -> OpaclyPlatformApi)? = null,
    private val bookingApiFactory: (() -> BookingApi)? = null,
    private val walletApiFactory: (() -> WalletApi)? = null,
    private val facilityApiFactory: (() -> FacilityApi)? = null,
    private val vehicleApiFactory: (() -> VehicleApi)? = null,
    private val notificationApiFactory: (() -> NotificationApi)? = null,
    connectivity: Flow<DeviceConnection> = deviceConnectivity(application),
    private val verifySession: suspend () -> Response<AuthMeResponse>? = {
        platformApiFactory?.let { initializeApi(it) }?.getMe()
    },
    private val nowMillis: () -> Long = System::currentTimeMillis,
    private val requestPricing: suspend (ParkingListing, OpaclyPlatformApi?) -> PricingSuggestion = { listing, platform ->
        GeminiService.requestPricingSuggestion(listing.id, platform)
    },
    private val chat: suspend (String, String, String) -> String = { prompt, _, mode ->
        GeminiService.chat(mode, prompt, platformApiFactory?.let { initializeApi(it) })
    }
) : AndroidViewModel(application) {
    internal constructor(
        application: Application, database: AppDatabase, api: OpaclyApi, tokens: SessionTokens
    ) : this(application, database, { api }, tokens)

    constructor(application: Application) : this(
        application, AppDatabase.getInstance(application), { RetrofitClient.getApi(application) },
        object : SessionTokens {
            override fun get() = SecureStorage.getToken(application).getOrThrow()
            override fun save(token: String) = SecureStorage.saveToken(application, token).getOrThrow()
            override fun clear() = SecureStorage.clearToken(application).getOrThrow()
            override fun invalidate() = SecureStorage.clearToken(application, invalidate = true).getOrThrow()
        },
        platformApiFactory = { RetrofitClient.getPlatformApi(application) },
        bookingApiFactory = { RetrofitClient.getBookingApi(application) },
        walletApiFactory = { RetrofitClient.getWalletApi(application) },
        facilityApiFactory = { RetrofitClient.getFacilityApi(application) },
        vehicleApiFactory = { RetrofitClient.getPlatformApi(application) },
        notificationApiFactory = { RetrofitClient.getPlatformApi(application) }
    )

    // Kotlin lazy retries a failed initializer without caching the exception.
    private val service by lazy { initializeApi(apiFactory) }
    private val platformService: OpaclyPlatformApi? by lazy {
        platformApiFactory?.let { initializeApi(it) }
    }
    private val bookingApi by lazy { bookingApiFactory?.let { initializeApi(it) } }
    private val walletApi by lazy { walletApiFactory?.let { initializeApi(it) } }
    private val facilityApi by lazy { facilityApiFactory?.let { initializeApi(it) } }
    private val vehicleApi by lazy { vehicleApiFactory?.let { initializeApi(it) } }
    private val _bookingsRefreshing = MutableStateFlow(false)
    val bookingsRefreshing = _bookingsRefreshing.asStateFlow()
    private val _bookingSyncError = MutableStateFlow<String?>(null)
    val bookingSyncError = _bookingSyncError.asStateFlow()
    private val _bookingEscrowSupported = MutableStateFlow(false)
    val bookingEscrowSupported = _bookingEscrowSupported.asStateFlow()
    private val session by lazy { application.getSharedPreferences("opacly_session", Context.MODE_PRIVATE) }
    private val uiPrefs by lazy { application.getSharedPreferences("opacly_ui_prefs", Context.MODE_PRIVATE) }
    internal var driverNavigationScope = ""
        private set
    private val credentialLock = Mutex()
    private val _sessionFailure = MutableStateFlow<SessionFailure?>(null)
    internal val sessionFailure = _sessionFailure.asStateFlow()
    private val _sessionStatus = MutableStateFlow<SessionStatus>(SessionStatus.Restoring)
    val sessionStatus: StateFlow<SessionStatus> = _sessionStatus.asStateFlow()
    private val _allowedRoles = MutableStateFlow<Set<String>>(emptySet())
    val allowedRoles: StateFlow<Set<String>> = _allowedRoles.asStateFlow()
    private var sessionScope = newSessionScope()
    private var activeRepository: ParkingRepository? = null
    private val biometrics = BiometricGate()
    internal val biometricState = biometrics.state
    private var recoveryAccount: String? = null

    private val _isAuthLoading = MutableStateFlow(false)
    val isAuthLoading: StateFlow<Boolean> = _isAuthLoading.asStateFlow()
    private val _authError = MutableStateFlow<String?>(null)
    val authError: StateFlow<String?> = _authError.asStateFlow()
    private val _canRetrySession = MutableStateFlow(false)
    internal val canRetrySession = _canRetrySession.asStateFlow()

    // Clear replayed data synchronously, even when its screen has no active collectors.
    private val _parkingListings = MutableStateFlow<List<ParkingListing>>(emptyList())
    val parkingListings = _parkingListings.asStateFlow()
    private val _facilities = MutableStateFlow(FacilityState())
    internal val facilities = _facilities.asStateFlow()
    private var facilityRows = emptyMap<String, FacilityRecord>()
    // Keep only the in-memory scanner target across same-account revalidation.
    private val _gateTarget = MutableStateFlow<GateTarget?>(null)
    internal val gateTarget = _gateTarget.asStateFlow()
    private val _bookings = MutableStateFlow<List<Booking>>(emptyList())
    val bookings = _bookings.asStateFlow()
    private val _vehicles = MutableStateFlow<List<Vehicle>>(emptyList())
    val vehicles = _vehicles.asStateFlow()
    private val _vehicleState = MutableStateFlow(VehicleState())
    internal val vehicleState = _vehicleState.asStateFlow()
    private var pendingRegistration: CreateVehicleRequest? = null
    private val _walletTransactions = MutableStateFlow<List<WalletTransaction>>(emptyList())
    val walletTransactions = _walletTransactions.asStateFlow()
    private val _wallet = MutableStateFlow<WalletAccount?>(null)
    val wallet = _wallet.asStateFlow()
    private val _walletRefreshing = MutableStateFlow(false)
    val walletRefreshing = _walletRefreshing.asStateFlow()
    private val _walletError = MutableStateFlow<String?>(null)
    val walletError = _walletError.asStateFlow()
    private val _notifications = MutableStateFlow<List<NotificationItem>>(emptyList())
    val notifications = _notifications.asStateFlow()
    private val _userProfile = MutableStateFlow<UserProfile?>(null)
    val userProfile = _userProfile.asStateFlow()
    private val _mutationPending = MutableStateFlow(false)
    val mutationPending = _mutationPending.asStateFlow()
    private val _mutationError = MutableStateFlow<String?>(null)
    val mutationError = _mutationError.asStateFlow()

    // Device connectivity is a prerequisite for sync, not proof of server readiness.
    private val connection = connectivity.stateIn(viewModelScope, SharingStarted.Eagerly, DeviceConnection.UNKNOWN)
    val isOnline: StateFlow<Boolean> = connection.map { it == DeviceConnection.ONLINE }
        .stateIn(viewModelScope, SharingStarted.Eagerly, false)
    private val _inboxState = MutableStateFlow(InboxState())
    internal val inboxState = _inboxState.asStateFlow()
    private var inboxRequest: Job? = null

    // Theme state (persisted across restarts; defaults to Light editorial mode)
    private val _isDarkMode = MutableStateFlow(uiPrefs.getBoolean("dark_mode", false))
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun setDarkMode(dark: Boolean) {
        _isDarkMode.value = dark
        uiPrefs.edit().putBoolean("dark_mode", dark).apply()
    }

    // Read-only compatibility signal. There is no simulated session mode.
    val isUsingMockBackend: StateFlow<Boolean> = MutableStateFlow(false).asStateFlow()

    private val admin = AdminControls(
        session = { sessionScope },
        canManage = {
            canAccessPortal("ADMIN") && !isUsingMockBackend.value
        },
        service = { service },
        sessionFailure = { handleSessionFailure(it) }
    )
    internal val adminState = admin.state
    internal val featurePolicy = admin.featurePolicy
    val featureFlags = admin.featureFlags
    val adminUsersList = admin.directory
    private val _announcement = MutableStateFlow<NotificationItem?>(null)
    internal val announcement = _announcement.asStateFlow()
    val adminUsersLoading = admin.directoryLoading
    val adminUsersError = admin.directoryError

    private val _unreadNotificationCount = MutableStateFlow(0)
    val unreadNotificationCount = _unreadNotificationCount.asStateFlow()

    private val initialMessages = listOf(ChatMessage("How can I help with parking?", false))
    private val _chatError = MutableStateFlow<String?>(null)
    val chatError = _chatError.asStateFlow()
    private val _chatMessages = MutableStateFlow(initialMessages)
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()
    private var chatJob: Job? = null

    private val _pricingLoadingIds = MutableStateFlow<Set<String>>(emptySet())
    val pricingLoadingIds: StateFlow<Set<String>> = _pricingLoadingIds.asStateFlow()
    private val pricingJobs = mutableMapOf<String, Job>()
    private val submittedPrices = mutableSetOf<String>()
    private val _pricingReviews = MutableStateFlow<Map<String, PricingReview>>(emptyMap())
    internal val pricingReviews = _pricingReviews.asStateFlow()

    private val _upiCheckout = MutableStateFlow<UpiCheckoutState?>(null)
    val upiCheckout: StateFlow<UpiCheckoutState?> = _upiCheckout.asStateFlow()
    private var upiPollingJob: Job? = null

    private val _geocodeResults = MutableStateFlow<List<GeocodePlace>>(emptyList())
    val geocodeResults: StateFlow<List<GeocodePlace>> = _geocodeResults.asStateFlow()
    private val _geocodeFailed = MutableStateFlow(false)
    val geocodeFailed = _geocodeFailed.asStateFlow()
    private var geocodeJob: Job? = null

    private val _backendHealth = MutableStateFlow<String?>(null)
    val backendHealth: StateFlow<String?> = _backendHealth.asStateFlow()

    init {
        checkSavedSession()
    }

    private fun newSessionScope() = CoroutineScope(
        viewModelScope.coroutineContext + SupervisorJob(viewModelScope.coroutineContext[Job])
    )

    // Bind the server-provided email to this specific token without copying the token to disk.
    private fun sessionKey(token: String): String =
        android.util.Base64.encodeToString(
            MessageDigest.getInstance("SHA-256").digest(token.toByteArray()), android.util.Base64.NO_WRAP
        )

    // Serialize token and owner writes across session cancellation and account switches.
    private suspend fun <T> credentials(action: () -> T): T = withContext(Dispatchers.IO) {
        credentialLock.withLock {
            ensureActive()
            try {
                action()
            } catch (failure: CancellationException) {
                throw failure
            } catch (failure: StorageException) {
                throw failure
            } catch (_: Exception) {
                throw StorageException(StorageFailure.PERSISTENCE)
            }
        }
    }

    private suspend fun clearCredentials(invalidate: Boolean = false) = credentials {
        try {
            if (!session.edit().clear().commit()) throw StorageException(StorageFailure.PERSISTENCE)
        } finally {
            if (invalidate) tokens.invalidate() else tokens.clear()
        }
    }

    private suspend fun persistCredentials(token: String, email: String) = credentials {
        tokens.save(token)
        if (tokens.get() != token) throw StorageException(StorageFailure.DECRYPTION)
        if (!session.edit().clear().putString(sessionKey(token), email).commit()) {
            throw StorageException(StorageFailure.PERSISTENCE)
        }
    }

    private suspend fun handleSessionFailure(error: Exception, discard: Boolean = false): Boolean {
        currentCoroutineContext().ensureActive()
        var failure: SessionFailure = when (error) {
            is CancellationException -> throw error
            is StorageException -> SessionFailure.Storage(error.reason)
            is ApiInitializationException -> SessionFailure.ApiInitialization
            else -> return false
        }
        // A transient read or client failure can be retried without destroying a valid session.
        val reason = (error as? StorageException)?.reason
        if (discard || reason == StorageFailure.INVALIDATED || reason == StorageFailure.DECRYPTION ||
            reason == StorageFailure.MISSING
        ) {
            try {
                clearCredentials(invalidate = reason == StorageFailure.INVALIDATED)
            } catch (cleanup: StorageException) {
                failure = SessionFailure.Storage(cleanup.reason)
            }
        }
        currentCoroutineContext().ensureActive()
        resetSession()
        _sessionFailure.value = failure
        _sessionStatus.value = SessionStatus.SignedOut
        return true
    }

    internal fun revalidateSession() {
        if (isAuthLoading.value || sessionStatus.value == SessionStatus.Restoring) return
        if (activeRepository == null) return
        val email = userProfile.value?.email ?: return
        if (sessionStatus.value == SessionStatus.SignedOut) return

        // Drop the old account scope and its pending work before requesting current claims.
        // Preserve a live biometric challenge, including lockout or recovery state.
        resetSession(preserveGate = true)
        checkSavedSession(expectedEmail = email)
    }

    private fun checkSavedSession(expectedEmail: String? = null) {
        _sessionStatus.value = SessionStatus.Restoring
        sessionScope.launch {
            try {
                // Initialize TLS and adapters before any account can be published.
                withContext(Dispatchers.IO) { service }
                val (token, email) = credentials {
                    val saved = tokens.get()?.takeIf { it.isLoginToken() }
                    saved to saved?.let { session.getString(sessionKey(it), null) }
                }
                if (expectedEmail != null && email != null && email != expectedEmail) {
                    finishSignedOut("Your session changed. Sign in again.")
                    return@launch
                }
                val profile = email?.takeIf { it.isNotBlank() }?.let { database.userProfileDao().getProfile(it) }
                if (token == null || profile == null || profile.email != email ||
                    profile.email.startsWith("demo:", ignoreCase = true)
                ) {
                    clearCredentials()
                    finishSignedOut()
                    return@launch
                }

                // Local ownership is a prerequisite, never evidence that a token is still valid.
                val response = withContext(Dispatchers.IO) { verifySession() }
                ensureActive()
                // Do not publish a response for a token that was replaced during the request.
                if (!credentials { tokens.get() == token && session.getString(sessionKey(token), null) == email }) {
                    finishSignedOut("Your session changed. Sign in again.")
                    return@launch
                }
                val account = response?.takeIf { it.isSuccessful }?.body()?.verifiedIdentity(profile.email)
                if (account == null) {
                    if (response?.code() == 401 || response?.code() == 403) {
                        clearCredentials(invalidate = true)
                        finishSignedOut("Your session expired. Sign in again.")
                    } else if (response?.body()?.data?.is_active == false) {
                        clearCredentials()
                        finishSignedOut("This account is unavailable. Sign in again.")
                    } else {
                        finishSignedOut("Could not verify your session. Retry or sign in again.", retry = true)
                    }
                    return@launch
                }

                val confirmed = profile.copy(
                    name = account.full_name?.takeIf { it.isNotBlank() } ?: profile.name,
                    role = account.role
                )
                if (confirmed != profile) database.userProfileDao().saveProfile(confirmed)
                ensureActive()
                activate(confirmed)
            } catch (error: Exception) {
                if (!handleSessionFailure(error)) finishSignedOut(authFailureMessage(error), retry = true)
            }
        }
    }

    private fun finishSignedOut(message: String? = null, retry: Boolean = false) {
        closeGate()
        biometrics.bind(null, enabled = false)
        _authError.value = message
        _canRetrySession.value = retry
        _sessionStatus.value = SessionStatus.SignedOut
        fetchFeatureFlags()
    }

    fun retrySession() {
        if (_isAuthLoading.value || _sessionStatus.value == SessionStatus.Restoring) return
        resetSession()
        checkSavedSession()
    }

    private fun resetSession(preserveGate: Boolean = false) {
        upiPollingJob?.cancel()
        geocodeJob?.cancel()
        clearChat()
        discardReviews()
        submittedPrices.clear()
        RetrofitClient.clearSessionCookies()
        sessionScope.cancel()
        sessionScope = newSessionScope()
        activeRepository = null
        if (!preserveGate) {
            driverNavigationScope = ""
            closeGate()
            biometrics.bind(null, enabled = false)
        }
        _sessionFailure.value = null
        _sessionStatus.value = if (preserveGate) SessionStatus.Restoring else SessionStatus.SignedOut
        _allowedRoles.value = emptySet()
        _isAuthLoading.value = false
        clearAuthError()
        _mutationPending.value = false
        _mutationError.value = null
        _upiCheckout.value = null
        _wallet.value = null
        _walletError.value = null
        _walletRefreshing.value = false
        _geocodeResults.value = emptyList()
        _geocodeFailed.value = false
        _userProfile.value = null
        _parkingListings.value = emptyList()
        facilityRows = emptyMap()
        _facilities.value = FacilityState()
        _bookings.value = emptyList()
        _bookingsRefreshing.value = false
        _bookingSyncError.value = null
        _bookingEscrowSupported.value = false
        _vehicles.value = emptyList()
        _vehicleState.value = VehicleState()
        pendingRegistration = null
        _walletTransactions.value = emptyList()
        inboxRequest = null
        _inboxState.value = InboxState()
        _notifications.value = emptyList()
        _unreadNotificationCount.value = 0
        admin.reset()
        _announcement.value = null
    }

    private fun <T> observe(source: Flow<T>, state: MutableStateFlow<T>): Deferred<Unit> {
        val ready = CompletableDeferred<Unit>()
        sessionScope.launch {
            source.collect {
                ensureActive()
                state.value = it
                ready.complete(Unit)
            }
        }.invokeOnCompletion { ready.cancel() }
        return ready
    }

    private suspend fun activate(profile: UserProfile) {
        if (profile.role != "DRIVER") closeGate()
        val repository = ParkingRepository(database, profile.email)
        // Wait for Room's first account snapshots. An immediate write after login must not
        // race observer registration or leave the UI showing an initial empty list.
        awaitAll(
            observe(
                if (facilityApiFactory == null) repository.parkingListings
                else repository.facilityCatalog(profile.role).map { rows ->
                    currentCoroutineContext().ensureActive()
                    facilityRows = rows.associateBy { it.serverId.toString() }
                    _pricingReviews.update { reviews ->
                        reviews.filter { (id, review) -> facilityRows[id] == review.original }
                    }
                    _facilities.update { state ->
                        state.copy(available = facilityRows.filterValues { it.available }.keys)
                    }
                    _bookingEscrowSupported.value = rows.any { it.available && it.escrowSupported }
                    rows.map { it.asListing() }
                },
                _parkingListings
            ),
            observe(repository.bookings, _bookings),
            observe(repository.vehicles, _vehicles),
            observe(repository.walletTransactions, _walletTransactions),
            observe(repository.wallet, _wallet),
            observe(repository.notifications, _notifications)
        )
        currentCoroutineContext().ensureActive()
        recoveryAccount = null
        // A fresh login replaces the entire session preference file. Only a reverified
        // session may reuse its random UI namespace, including after process death.
        driverNavigationScope = if (profile.role == "DRIVER") {
            session.getString("driver_navigation", null) ?: UUID.randomUUID().toString().also {
                session.edit().putString("driver_navigation", it).apply()
            }
        } else ""
        val effectiveRoles = setOf(profile.role)
        _allowedRoles.value = effectiveRoles
        if (!biometricState.value.enabled) biometrics.bind(profile.email, profile.isBiometricEnabled)
        activeRepository = repository
        _userProfile.value = profile
        _sessionStatus.value = if (biometricState.value.locked) {
            SessionStatus.Locked
        } else {
            SessionStatus.Verified(profile, effectiveRoles)
        }
        // Room supplies mutable profile fields, never the authenticated principal or role.
        observe(repository.userProfile.map { cached ->
            cached?.takeIf { it.email == profile.email }?.copy(role = profile.role)
        }.onEach { refreshed ->
            // A different activity can enable this account's lock. A refresh must never
            // lower the gate or turn a verified local enable into a second prompt.
            val lock = biometricState.value
            if (activeRepository === repository && refreshed?.isBiometricEnabled == true &&
                !lock.enabled && !lock.busy
            ) biometrics.bind(refreshed.email, enabled = true)
        }, _userProfile)
        sessionScope.launch {
            combine(userProfile, biometricState) { current, lock ->
                when {
                    current == null -> SessionStatus.SignedOut
                    lock.locked -> SessionStatus.Locked
                    else -> SessionStatus.Verified(current, effectiveRoles)
                }
            }.collect { status ->
                if (activeRepository === repository) _sessionStatus.value = status
            }
        }
        sessionScope.launch {
            combine(featurePolicy, biometricState) { policy, lock -> policy to lock.locked }
                .distinctUntilChanged().collect { (policy, locked) ->
                    ensureActive()
                    if (locked || !policy.pricing) discardReviews()
                    if (locked || !policy.copilot) clearChat()
                }
        }
        fetchFeatureFlags()
        observeInbox(profile.role)
        if (vehicleApiFactory != null && profile.role == "DRIVER") {
            refreshVehicles()
            sessionScope.launch {
                combine(sessionStatus, biometricState, isOnline) { status, lock, online ->
                    (status.authorizedRole() == "DRIVER" && !lock.locked) to online
                }.distinctUntilChanged().drop(1).collect { (unlocked, online) ->
                    if (unlocked && (online || !vehicleState.value.confirmed)) refreshVehicles()
                }
            }
        }
        if (facilityApiFactory != null) {
            sessionScope.launch {
                combine(sessionStatus, biometricState, isOnline) { status, lock, online ->
                    (status.authorizedRole() == profile.role && !lock.locked) to online
                }.distinctUntilChanged().collect { (unlocked, online) ->
                    if (unlocked && (online || !facilities.value.confirmed)) refreshFacilities()
                }
            }
        }
        if ((bookingApiFactory != null || walletApiFactory != null) && !isUsingMockBackend.value) {
            if (bookingApiFactory != null) refreshBookings()
            refreshRemoteWalletBalance()
            sessionScope.launch {
                combine(isOnline, biometricState) { online, lock -> online && !lock.locked }
                    .distinctUntilChanged().drop(1).collect { connected ->
                        ensureActive()
                        if (connected) {
                            if (bookingApiFactory != null) refreshBookings()
                            refreshRemoteWalletBalance()
                        }
                    }
            }
            // Match webapp 60s cache renewal: silently refresh while active, online, and unlocked.
            sessionScope.launch {
                combine(isOnline, biometricState) { online, lock -> online && !lock.locked }
                    .distinctUntilChanged().collectLatest { connected ->
                        if (!connected) return@collectLatest
                        while (true) {
                            delay(60_000L)
                            ensureActive()
                            if (facilityApiFactory != null) refreshFacilities()
                            if (bookingApiFactory != null) refreshBookings()
                            refreshRemoteWalletBalance()
                        }
                    }
            }
        }
        if (profile.role == "ADMIN" && !isUsingMockBackend.value) {
            admin.setAuthorized(canAccessPortal("ADMIN"))
            sessionScope.launch {
                combine(sessionStatus, biometricState) { status, lock ->
                    status.authorizedRole() == "ADMIN" && !lock.locked
                }.distinctUntilChanged().collect {
                    ensureActive()
                    admin.setAuthorized(it)
                }
            }
        }
        sessionScope.launch {
            combine(notifications, featurePolicy, biometricState) { items, policy, lock ->
                if (!policy.announcements || lock.locked) null
                else items.firstOrNull { it.accountId == profile.email && !it.isRead }
            }.collect {
                ensureActive()
                _announcement.value = it
            }
        }
    }

    private fun withAccount(action: suspend (ParkingRepository) -> Unit) {
        if (biometricState.value.locked || sessionStatus.value.authorizedRole() == null) return
        val repository = activeRepository ?: return
        sessionScope.launch { action(repository) }
    }

    private fun observeInbox(role: String) {
        sessionScope.launch {
            notifications.collect { items ->
                ensureActive()
                _unreadNotificationCount.value = items.count { !it.isRead }
            }
        }
        sessionScope.launch {
            combine(sessionStatus, biometricState, connection) { status, lock, device ->
                device.takeIf { !lock.locked && status.authorizedRole() == role }
            }.distinctUntilChanged().collect { device ->
                ensureActive()
                inboxRequest?.cancel()
                _inboxState.value = when (device) {
                    DeviceConnection.UNKNOWN -> InboxState(InboxStatus.UNKNOWN)
                    DeviceConnection.OFFLINE -> InboxState(InboxStatus.OFFLINE)
                    else -> InboxState()
                }
                if (device == DeviceConnection.ONLINE) refreshNotifications()
            }
        }
        // Check again while the verified portal is visible, even if the device
        // stayed connected throughout a backend outage. Never replay a PATCH.
        sessionScope.launch {
            _inboxState.subscriptionCount.map { it > 0 }.distinctUntilChanged().collectLatest { visible ->
                if (!visible) return@collectLatest
                while (true) {
                    delay(60_000)
                    refreshNotifications()
                }
            }
        }
    }

    override fun onCleared() {
        super.onCleared()
        upiPollingJob?.cancel()
        geocodeJob?.cancel()
        chatJob?.cancel()
    }

    // --- Actions ---

    fun clearAuthError() {
        _authError.value = null
        _canRetrySession.value = false
    }

    fun loginUser(email: String, password: String, onResult: (UserProfile?) -> Unit) {
        if (_isAuthLoading.value) return
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || password.isBlank()) {
            _authError.value = "Enter your email address and password."
            onResult(null)
            return
        }
        resetSession()
        _isAuthLoading.value = true
        sessionScope.launch {
            val signedIn = try {
                clearCredentials()
                val client = withContext(Dispatchers.IO) { service }
                val response = client.login(trimmedEmail, password)
                ensureActive()
                val profile = commitLogin(response, trimmedEmail)
                if (profile == null) {
                    _authError.value = when (response.code()) {
                        400, 401, 403, 422 -> "Invalid email or password."
                        429 -> "Too many sign-in attempts. Please wait a moment and try again."
                        404, 405, 501 -> "Sign-in service unavailable. Please try again later."
                        else -> "Could not verify your sign-in. Please try again."
                    }
                } else {
                    activate(profile)
                }
                profile
            } catch (error: Exception) {
                if (handleSessionFailure(error, discard = true)) {
                    onResult(null)
                    return@launch
                }
                try {
                    clearCredentials()
                } catch (cleanup: StorageException) {
                    handleSessionFailure(cleanup)
                    onResult(null)
                    return@launch
                }
                ensureActive()
                _authError.value = authFailureMessage(error)
                null
            }
            ensureActive()
            _isAuthLoading.value = false
            onResult(signedIn)
        }
    }

    private suspend fun commitLogin(response: Response<TokenResponse>, email: String): UserProfile? {
        var confirmed: UserProfile? = null
        response.authenticatedProfile(expectedEmail = email) { token, user ->
            val repository = ParkingRepository(database, user.email)
            val previous = repository.getProfile()
            val current = user.copy(
                isBiometricEnabled = previous?.isBiometricEnabled ?: false,
                vendorType = previous?.vendorType,
                // FastAPI /me does not carry a wallet snapshot.
                walletBalance = if (response.body()?.wallet_balance == null && previous != null) {
                    previous.walletBalance
                } else user.walletBalance
            )
            persistCredentials(token, user.email)
            repository.saveProfile(current)
            currentCoroutineContext().ensureActive()
            // Only a fresh verified login for this account can recover an unusable biometric key.
            if (recoveryAccount == user.email && current.isBiometricEnabled) {
                try {
                    removeBiometricKey(user.email)
                    repository.updateBiometric(false)
                } catch (cancelled: CancellationException) {
                    throw cancelled
                } catch (_: Exception) {
                    throw StorageException(StorageFailure.KEYSTORE)
                }
            }
            confirmed = checkNotNull(repository.getProfile()).copy(email = user.email, role = user.role)
        }
        return confirmed
    }

    private fun authFailureMessage(error: Exception) = when (error) {
        is java.io.EOFException, is com.squareup.moshi.JsonEncodingException ->
            "Could not verify the server response. Please try again."
        is java.net.SocketTimeoutException -> "The server timed out. Please try again."
        is IOException -> "Could not reach the server. Check your internet connection."
        else -> "Could not verify the server response. Please try again."
    }

    fun requestPasswordReset(email: String, onResult: (Boolean, String) -> Unit) {
        if (_isAuthLoading.value) return
        clearAuthError()
        val trimmed = email.trim().lowercase()
        if (!android.util.Patterns.EMAIL_ADDRESS.matcher(trimmed).matches()) {
            onResult(false, "Enter a valid email address to reset your password.")
            return
        }
        _isAuthLoading.value = true
        sessionScope.launch {
            val result = try {
                val platform = withContext(Dispatchers.IO) { platformService }
                val response = platform?.requestPasswordReset(PasswordResetRequest(trimmed))
                val body = response?.body()
                when {
                    response == null || response.code() in setOf(404, 405, 501) ->
                        false to "Password reset is unavailable right now."
                    response.isSuccessful && body?.success == true && !body.data?.message.isNullOrBlank() ->
                        true to "Reset request accepted. Email delivery is not confirmed."
                    response.code() == 429 ->
                        false to "Too many reset requests. Please wait a few minutes before retrying."
                    response.code() == 400 || response.code() == 422 ->
                        false to "Check the email address and try again."
                    else -> false to "Could not confirm your reset request. Please try again."
                }
            } catch (error: Exception) {
                if (handleSessionFailure(error)) {
                    onResult(false, "Password reset is unavailable right now.")
                    return@launch
                }
                false to authFailureMessage(error)
            }
            ensureActive()
            _isAuthLoading.value = false
            onResult(result.first, result.second)
        }
    }

    internal fun registerUser(request: RegisterRequest, onResult: (RegistrationResult) -> Unit) {
        if (_isAuthLoading.value) return
        _isAuthLoading.value = true
        sessionScope.launch {
            val result = try {
                submitRegistration(request) { submitted ->
                    val client = withContext(Dispatchers.IO) { service }
                    val legacyResp = client.register(submitted)
                    if (legacyResp.code() == 404 && submitted.role == "DRIVER") {
                        val platform = withContext(Dispatchers.IO) { platformService }
                            ?: return@submitRegistration legacyResp
                        if (!PasswordPolicy.validate(submitted.password).isValid) {
                            return@submitRegistration Response.error(
                                422,
                                okhttp3.ResponseBody.create(null, "{}")
                            )
                        }
                        val signupResp = platform.signupCustomer(
                            CustomerSignupRequest(
                                full_name = submitted.name,
                                email = submitted.email.lowercase(),
                                password = submitted.password
                            )
                        )
                        val body = signupResp.body()
                        if (signupResp.isSuccessful && body?.success == true) {
                            Response.success(
                                RegisterResponse(
                                    success = true,
                                    message = "Account created",
                                    email = body.user?.email ?: submitted.email
                                )
                            )
                        } else {
                            Response.error(
                                signupResp.code().coerceAtLeast(400),
                                okhttp3.ResponseBody.create(null, "{}")
                            )
                        }
                    } else {
                        legacyResp
                    }
                }
            } catch (error: ApiInitializationException) {
                handleSessionFailure(error)
                onResult(RegistrationResult.FAILED)
                return@launch
            }
            ensureActive()
            _isAuthLoading.value = false
            if (result == RegistrationResult.CREATED) {
                if (_sessionFailure.value == SessionFailure.ApiInitialization) {
                    _sessionFailure.value = null
                }
                sessionScope.launch { recordDeviceConsentProof(request.email.trim().lowercase()) }
            }
            onResult(result)
        }
    }

    fun logOut(onComplete: () -> Unit) {
        recoveryAccount = null
        resetSession()
        sessionScope.launch {
            try {
                clearCredentials()
            } catch (error: StorageException) {
                handleSessionFailure(error)
            }
            onComplete()
        }
    }

    fun fetchFeatureFlags() = admin.fetchFlags()

    fun fetchAdminUsers() = admin.fetchUsers()

    fun checkBackendHealth() {
        val platform = platformService ?: return
        sessionScope.launch {
            try {
                val resp = withContext(Dispatchers.IO) { platform.getHealth() }
                ensureActive()
                val body = resp.body()
                _backendHealth.value = if (resp.isSuccessful && body != null) {
                    body.overall_status.takeIf { it.isNotBlank() && it != "unknown" }
                        ?: body.status.ifBlank { "ok" }
                } else {
                    "degraded (${resp.code()})"
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                _backendHealth.value = "unreachable"
            }
        }
    }

    fun updateFeatureFlag(name: String, value: Boolean, onComplete: (Boolean) -> Unit = {}) {
        admin.updateFlag(name, value, onComplete)
    }

    fun deleteAdminUser(email: String, onResult: (Boolean, String) -> Unit) {
        if (email.equals(userProfile.value?.email, ignoreCase = true)) {
            onResult(false, "You cannot delete your active session account here.")
            return
        }
        admin.deleteUser(email, onResult)
    }

    internal fun canAccessPortal(role: String): Boolean {
        val requested = role.portalRole() ?: return false
        val verified = sessionStatus.value as? SessionStatus.Verified ?: return false
        return !biometricState.value.locked && verified.authorizedRole() == requested &&
            userProfile.value?.email == verified.profile.email && activeRepository != null
    }

    // No role-switch contract exists. A same-portal request is an idempotent permission check.
    fun switchRole(role: String): Boolean {
        if (canAccessPortal(role)) return true
        _mutationError.value = "Your verified session does not allow access to this portal."
        return false
    }

    internal fun refreshNotifications() = requestInbox()

    fun markNotificationRead(id: Long) = requestInbox(notifications.value.filter { it.id == id })

    internal fun markAllNotificationsRead() = requestInbox(notifications.value)

    // A null selection means refresh. An empty selection never becomes a bulk write.
    private fun requestInbox(selection: List<NotificationItem>? = null) {
        val repository = activeRepository ?: return
        val role = sessionStatus.value.authorizedRole() ?: return
        val before = inboxState.value
        if (!canAccessPortal(role) || before.busy) return
        val rows = selection.orEmpty().filter { it.accountId == repository.accountId && !it.isRead }
        if (selection != null && rows.isEmpty()) return
        val remote = selection == null || rows.any { it.serverId != null }
        if (remote && (notificationApiFactory == null || connection.value != DeviceConnection.ONLINE)) return
        if (remote && selection != null && before.status !in setOf(InboxStatus.SYNCED, InboxStatus.FAILED)) return
        val request = before.copy(refreshing = selection == null, pending = rows.map { it.id }.toSet(), error = null)
        if (!_inboxState.compareAndSet(before, request)) return
        inboxRequest = sessionScope.launch {
            fun authorized() = activeRepository === repository && canAccessPortal(role) &&
                (!remote || connection.value == DeviceConnection.ONLINE)
            try {
                if (!remote) {
                    for (row in rows) {
                        ensureActive()
                        if (!authorized()) return@launch
                        repository.markNotificationRead(row.id)
                    }
                } else {
                    val client = initializeApi(requireNotNull(notificationApiFactory))
                    val sync = NotificationSync(repository, client, verifySession, role, ::authorized)
                    withContext(Dispatchers.IO) {
                        if (selection != null) sync.markRead(request.pending)
                        // A retry after a sync error needs a full snapshot before showing "synced".
                        if (selection == null || before.status != InboxStatus.SYNCED) sync.refresh()
                    }
                }
                ensureActive()
                if (authorized()) _inboxState.value = if (remote) InboxState(InboxStatus.SYNCED) else before
            } catch (error: Exception) {
                if (!handleSessionFailure(error) && authorized()) _inboxState.value = request.failed(error)
            }
        }
    }

    private fun facilitySync(repository: ParkingRepository, role: String, pricing: Boolean = false): FacilitySync {
        val client = facilityApi ?: throw FacilityFailure("Facility service unavailable. Retry later.")
        return FacilitySync(repository, role, client, verifySession) {
            activeRepository === repository && canAccessPortal(role) && !isUsingMockBackend.value &&
                (!pricing || featurePolicy.value.pricing)
        }
    }

    private suspend fun facilityError(error: Exception): String {
        if (handleSessionFailure(error)) throw CancellationException("Session reset")
        if (error is FacilitySessionChanged) {
            revalidateSession()
            throw CancellationException("Facility access changed")
        }
        return when (error) {
            is FacilityFailure -> error.message.orEmpty()
            is IOException -> "Connection interrupted. Refresh facilities before retrying."
            else -> "Could not confirm facility details. Refresh and try again."
        }
    }

    fun refreshFacilities() {
        val repository = activeRepository ?: return
        val role = sessionStatus.value.authorizedRole() ?: return
        if (!canAccessPortal(role)) return
        val state = facilities.value
        if (state.loading || state.creating || state.pending.isNotEmpty()) return
        _facilities.value = state.copy(loading = true)
        sessionScope.launch {
            try {
                val totals = facilitySync(repository, role).refresh()
                ensureActive()
                if (activeRepository === repository && canAccessPortal(role)) {
                    _facilities.update {
                        it.copy(confirmed = role != "OWNER", totals = totals, error = null)
                    }
                }
            } catch (error: Exception) {
                val message = facilityError(error)
                if (activeRepository === repository) _facilities.update { it.copy(error = message) }
            } finally {
                if (activeRepository === repository) _facilities.update { it.copy(loading = false) }
            }
        }
    }

    private fun facilityMutation(
        id: String?,
        onResult: (Boolean, String?) -> Unit,
        pricing: Boolean = false,
        role: String = "OWNER",
        action: suspend FacilitySync.() -> Unit
    ) {
        if (!requirePortal(role, onResult)) return
        val repository = activeRepository ?: return
        val state = facilities.value
        if (state.loading || (if (id == null) state.creating else id in state.pending)) {
            onResult(false, "A facility request is already in progress.")
            return
        }
        _facilities.value = if (id == null) state.copy(creating = true)
            else state.copy(pending = state.pending + id)
        sessionScope.launch {
            val failure = try {
                facilitySync(repository, role, pricing).action()
                ensureActive()
                null
            } catch (error: Exception) {
                facilityError(error)
            } finally {
                if (activeRepository === repository) _facilities.update {
                    if (id == null) it.copy(creating = false) else it.copy(pending = it.pending - id)
                }
            }
            if (activeRepository !== repository) return@launch
            _mutationError.value = failure
            _facilities.update { it.copy(error = failure) }
            if (canAccessPortal(role)) onResult(failure == null, failure)
        }
    }

    internal suspend fun serveBiometrics(verifier: BiometricVerifier) = biometrics.serve(verifier)

    internal fun onBackground() = biometrics.onBackground()

    internal fun unlockBiometric() {
        sessionScope.launch { biometrics.unlock() }
    }

    internal fun recoverBiometrics() {
        if (!biometricState.value.canRecover) return
        val email = userProfile.value?.email ?: return
        logOut {}
        recoveryAccount = email
    }

    fun updateBiometric(enabled: Boolean) {
        val email = userProfile.value?.email ?: return
        if (mutationPending.value || (enabled && !featurePolicy.value.biometricEnrollment)) return
        withAccount { repository ->
            if (enabled && !featurePolicy.value.biometricEnrollment) return@withAccount
            biometrics.change(enabled) { verifiedSetting ->
                // A refresh may have disabled new enrollment while the prompt was open.
                check(!verifiedSetting || featurePolicy.value.biometricEnrollment)
                if (!verifiedSetting) removeBiometricKey(email)
                repository.updateBiometric(verifiedSetting)
            }
        }
    }

    private fun vehicleSync(repository: ParkingRepository): VehicleSync {
        val client = vehicleApi ?: throw VehicleFailure("Vehicle service unavailable. Retry later.")
        return VehicleSync(repository, client, verifySession) {
            activeRepository === repository && canAccessPortal("DRIVER") && !isUsingMockBackend.value
        }
    }

    private suspend fun vehicleError(error: Exception): String {
        if (handleSessionFailure(error)) throw CancellationException("Session reset")
        if (error is VehicleSessionChanged) {
            revalidateSession()
            throw CancellationException("Vehicle access changed")
        }
        return when (error) {
            is VehicleFailure -> error.message.orEmpty()
            is IOException -> "Connection interrupted. Refresh vehicles before retrying."
            else -> "Could not verify vehicles. Refresh and try again."
        }
    }

    private fun vehicleRequest(
        pending: VehicleState,
        onResult: (Boolean, String?) -> Unit,
        call: suspend VehicleSync.() -> VehicleSnapshot
    ) {
        if (!requirePortal("DRIVER", onResult)) return
        val repository = activeRepository ?: return
        val previous = vehicleState.value
        if (previous.busy || mutationPending.value) {
            onResult(false, "A request is already in progress.")
            return
        }
        _vehicleState.value = pending.copy(error = null)
        sessionScope.launch {
            val confirmed = try {
                vehicleSync(repository).call()
            } catch (error: Exception) {
                val message = vehicleError(error)
                if (activeRepository === repository) {
                    _vehicleState.value = previous.copy(confirmed = previous.confirmed && !pending.loading, error = message)
                    onResult(false, message)
                }
                return@launch
            }
            ensureActive()
            if (activeRepository !== repository) return@launch
            if (pending.creating) pendingRegistration = null
            _vehicleState.value = previous.reconcile(confirmed)
            onResult(true, null)
        }
    }

    fun refreshVehicles() {
        if (!canAccessPortal("DRIVER")) return
        vehicleRequest(vehicleState.value.copy(loading = true), { _, _ -> }) { refresh() }
    }

    fun selectVehicle(id: String) {
        if (canAccessPortal("DRIVER") && !mutationPending.value) {
            _vehicleState.update { it.select(id) }
        }
    }

    fun addVehicle(licensePlate: String, type: String, onResult: (Boolean, String?) -> Unit) {
        if (!requirePortal("DRIVER", onResult)) return
        val plate = normalizedPlate(licensePlate)
        if (plate == null || type !in vehicleTypes) {
            onResult(false, "Choose a supported type and enter 4 to 15 letters and digits.")
            return
        }
        val state = vehicleState.value
        if (state.confirmed && state.items.any { it.vehicle.licensePlate == plate }) {
            onResult(false, "Vehicle already registered.")
            return
        }
        vehicleRequest(state.copy(creating = true), onResult) {
            // Reuse the original key after an ambiguous response. A successful list
            // also rejects an already committed plate before retrying POST.
            val request = pendingRegistration?.takeIf { it.license_plate == plate && it.type == type }
                ?: CreateVehicleRequest(plate, type).also { pendingRegistration = it }
            register(request)
        }
    }

    internal fun deleteVehicle(target: RegisteredVehicle, onResult: (Boolean, String?) -> Unit) {
        if (!requirePortal("DRIVER", onResult)) return
        val state = vehicleState.value
        if (!state.confirmed || target !in state.items) {
            onResult(false, "Vehicle changed. Refresh before removing it.")
            return
        }
        vehicleRequest(state.copy(deletingId = target.id), onResult) { delete(target) }
    }

    fun clearMutationError() {
        _mutationError.value = null
    }

    private suspend fun <T : Any> ParkingRepository.runMutation(action: suspend () -> Result<T>): T? {
        if (activeRepository !== this || !_mutationPending.compareAndSet(false, true)) return null
        try {
            if (!biometrics.authorizeAction() || activeRepository !== this) return null
            val result = action()
            if (activeRepository !== this) return null
            _mutationError.value = result.exceptionOrNull()?.message
            return result.getOrNull()
        } finally {
            if (activeRepository === this) _mutationPending.value = false
        }
    }

    private suspend fun walletFailure(error: Exception): String {
        currentCoroutineContext().ensureActive()
        if (error !is CancellationException && handleSessionFailure(error)) {
            throw CancellationException("Session reset")
        }
        return when (error) {
            is WalletFailure -> error.message.orEmpty()
            is IOException, is CancellationException -> "Connection interrupted. Check your wallet before retrying."
            else -> "Your wallet could not be verified. Refresh and try again."
        }
    }

    private fun walletSync(repository: ParkingRepository): WalletSync {
        if (repository !== activeRepository || biometricState.value.locked || isUsingMockBackend.value) {
            throw WalletFailure("Sign in and unlock your account to use the wallet.")
        }
        val client = walletApi ?: throw WalletFailure("Verified wallet service is unavailable.")
        return WalletSync(repository, client)
    }

    fun refreshRemoteWalletBalance() {
        val repository = activeRepository ?: return
        if (walletApiFactory == null || biometricState.value.locked || isUsingMockBackend.value ||
            !_walletRefreshing.compareAndSet(false, true)
        ) return
        sessionScope.launch {
            try {
                val payment = walletSync(repository).refresh()
                ensureActive()
                if (activeRepository !== repository) return@launch
                _walletError.value = null
                if (payment != null) {
                    val previous = _upiCheckout.value
                    _upiCheckout.value = payment.uiState(previous?.paymentUrl)
                    if (payment.status == "pending" && upiPollingJob?.isActive != true) {
                        pollWallet(repository, payment.amountMinor)
                    }
                }
            } catch (error: Exception) {
                val message = walletFailure(error)
                if (activeRepository === repository) _walletError.value = message
            } finally {
                if (activeRepository === repository) _walletRefreshing.value = false
            }
        }
    }

    private fun WalletPayment.uiState(previousUrl: String? = null): UpiCheckoutState =
        UpiCheckoutState(
            amountMinor = amountMinor,
            status = if (status == "pending" && paymentUrl == null && previousUrl == null) "unknown" else status,
            paymentUrl = if (status == "pending") paymentUrl ?: previousUrl else null
        )

    fun startUpiWalletTopup(raw: String) {
        if (upiCheckout.value != null || mutationPending.value) return
        val minor = parseTopUpMinor(raw)
        if (minor == null) {
            _upiCheckout.value = UpiCheckoutState(0, "failed", error = "Enter ₹1.00 to ₹100,000.00 with up to two decimals.")
            return
        }
        submitTopUp(minor, retry = false)
    }

    fun retryWalletTopUp() {
        val intent = upiCheckout.value ?: return
        if (intent.status !in setOf("timeout", "unknown") || mutationPending.value) return
        submitTopUp(intent.amountMinor, retry = true)
    }

    private fun submitTopUp(amount: Long, retry: Boolean) {
        withAccount { repository ->
            val result = repository.runMutation {
                _upiCheckout.value = UpiCheckoutState(amount, "creating")
                try {
                    val sync = walletSync(repository)
                    // Check for a lost acknowledgement before replaying the original intent.
                    val recovered = if (retry) sync.refresh() else null
                    val payment = if (recovered != null && recovered.status !in setOf("unknown", "pending")) {
                        recovered
                    } else {
                        sync.start(amount, retry)
                    }
                    Result.success(payment)
                } catch (error: Exception) {
                    val message = walletFailure(error)
                    // Failure to read the durable intent is itself ambiguous. Keep
                    // checkout blocked until a later wallet refresh can resolve it.
                    val lookup = runCatching { database.walletDao().topUp(repository.accountId) }
                    currentCoroutineContext().ensureActive()
                    val unresolved = lookup.getOrNull()
                    if (activeRepository === repository) {
                        _upiCheckout.value = UpiCheckoutState(
                            unresolved?.amountMinor ?: amount,
                            if (lookup.isFailure || unresolved != null) "unknown" else "failed",
                            error = message
                        )
                    }
                    Result.failure(WalletFailure(message))
                }
            } ?: return@withAccount
            if (repository !== activeRepository) return@withAccount
            if (retry) _walletError.value = null
            _upiCheckout.value = result.uiState()
            if (result.status == "pending") pollWallet(repository, result.amountMinor)
        }
    }

    private fun pollWallet(repository: ParkingRepository, amount: Long) {
        upiPollingJob?.cancel()
        upiPollingJob = sessionScope.launch {
            repeat(12) {
                delay(4_000L)
                if (activeRepository !== repository || biometricState.value.locked ||
                    upiCheckout.value?.status !in setOf("pending", "unknown")
                ) return@launch
                refreshRemoteWalletBalance()
                walletRefreshing.first { !it }
            }
            if (activeRepository === repository && upiCheckout.value?.status in setOf("pending", "unknown")) {
                _upiCheckout.value = UpiCheckoutState(amount, "timeout", error = "Confirmation delayed. Check status before retrying.")
            }
        }
    }

    fun dismissUpiCheckout() {
        if (upiCheckout.value?.status !in setOf("paid", "expired", "failed", "cancelled")) return
        upiPollingJob?.cancel()
        _upiCheckout.value = null
    }

    fun searchLocations(query: String) {
        geocodeJob?.cancel()
        _geocodeResults.value = emptyList()
        _geocodeFailed.value = false
        val trimmed = query.trim()
        if (trimmed.length < 3) return
        geocodeJob = sessionScope.launch {
            delay(450L)
            try {
                val places = GeocodingService.searchPlaces(trimmed)
                ensureActive()
                _geocodeResults.value = places
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                ensureActive()
                _geocodeFailed.value = true
            }
        }
    }

    private suspend fun recordDeviceConsentProof(userEmail: String) {
        if (userEmail.isBlank()) return
        try {
            val rawDeviceInput = "${Build.BRAND}|${Build.MODEL}|${Build.FINGERPRINT}|$userEmail"
            val digest = MessageDigest.getInstance("SHA-256")
                .digest(rawDeviceInput.toByteArray(Charsets.UTF_8))
                .joinToString("") { "%02x".format(it) }
            val consentId = "cns-${UUID.randomUUID().toString().take(8)}"
            val client = withContext(Dispatchers.IO) { platformService } ?: return
            client.recordPrivacyConsent(
                PrivacyConsentRequest(
                    user_id = userEmail,
                    consent_id = consentId,
                    device_fingerprint = digest,
                    policy_types = "terms,privacy,refund,cookies,security",
                    purpose = "ACCOUNT_REGISTRATION_AND_PARKING_OPERATIONS",
                    data_categories = "account,vehicle,booking,wallet",
                    status = "GRANTED",
                    version = "1.0",
                    source = "ANDROID_APP"
                )
            )
        } catch (_: Exception) {
            // Non-blocking audit log
        }
    }

    private suspend fun <T> ParkingRepository.bookingCall(block: suspend BookingSync.() -> T): Result<T> {
        return try {
            if (activeRepository !== this || biometricState.value.locked || isUsingMockBackend.value) {
                throw BookingFailure("Sign in and unlock your account to manage bookings.")
            }
            val client = bookingApi ?: throw BookingFailure("Booking service unavailable. Please retry.")
            Result.success(BookingSync(this, client).block())
        } catch (error: Exception) {
            currentCoroutineContext().ensureActive()
            if (error !is CancellationException && handleSessionFailure(error)) {
                throw CancellationException("Session reset")
            }
            val message = when (error) {
                is BookingFailure -> error.message
                is IOException, is CancellationException ->
                    "Connection interrupted. Refresh your bookings or retry the same request."
                else -> "Booking could not be confirmed. Refresh and try again."
            }
            Result.failure(BookingFailure(message ?: "Refresh your bookings and retry."))
        }
    }

    fun refreshBookings() {
        val repository = activeRepository ?: return
        if (biometricState.value.locked || !_bookingsRefreshing.compareAndSet(false, true)) return
        sessionScope.launch {
            try {
                val result = repository.bookingCall { refresh() }
                ensureActive()
                if (activeRepository === repository) {
                    _bookingSyncError.value = result.exceptionOrNull()?.message
                }
            } finally {
                if (activeRepository === repository) _bookingsRefreshing.value = false
            }
        }
    }

    fun reserveSlot(
        parkingId: String,
        vehicleNo: String,
        durationHours: Int,
        amount: Double,
        isEscrow: Boolean = false,
        vehicleId: String? = vehicleState.value.selected?.id,
        onError: (String) -> Unit = {},
        onComplete: (Long) -> Unit
    ) {
        fun verifyPolicy() {
            if (!featurePolicy.value.canReserve) {
                throw BookingFailure("New bookings are temporarily paused for maintenance.")
            }
            if (walletApiFactory != null && (wallet.value == null || walletError.value != null)) {
                throw BookingFailure("Refresh your wallet to verify available funds.")
            }
            if (isEscrow && !featurePolicy.value.escrow) {
                throw BookingFailure("Escrow is unavailable. Review your payment choice.")
            }
        }
        try {
            verifyPolicy()
        } catch (error: BookingFailure) {
            val message = error.message.orEmpty()
            _mutationError.value = message
            onError(message)
            return
        }
        val state = vehicleState.value
        val selected = state.selected
        if (!canAccessPortal("DRIVER") || !state.canBook || selected == null ||
            selected.id != vehicleId || selected.vehicle.licensePlate != normalizedPlate(vehicleNo)
        ) {
            val message = "Select a verified vehicle for this account and retry."
            _mutationError.value = message
            onError(message)
            return
        }
        withAccount { repository ->
            val localId = repository.runMutation {
                try {
                    vehicleSync(repository).withSelection(selected, { snapshot ->
                        _vehicleState.update { it.reconcile(snapshot) }
                    }) {
                        repository.bookingCall {
                            create(parkingId, selected, durationHours, amount, isEscrow) {
                                verifyPolicy()
                                if (activeRepository !== repository || !canAccessPortal("DRIVER") ||
                                    vehicleState.value.selected != selected
                                ) throw BookingFailure("Vehicle or session changed. Review the booking again.")
                            }
                        }
                    }
                } catch (error: Exception) {
                    val message = vehicleError(error)
                    _vehicleState.update { it.copy(error = message, confirmed = false) }
                    Result.failure(BookingFailure(message))
                }
            }
            if (localId != null) {
                refreshRemoteWalletBalance()
                if (facilityApiFactory != null) refreshFacilities()
                onComplete(localId)
            } else if (activeRepository === repository) _mutationError.value?.let(onError)
        }
    }

    internal fun openGate(booking: Booking, entry: Boolean) {
        val target = GateTarget(booking.id, booking.serverId ?: return, entry)
        if (booking.accountId == userProfile.value?.email && canVerify(target)) _gateTarget.value = target
    }

    internal fun closeGate() {
        _gateTarget.value = null
    }

    private fun canVerify(target: GateTarget): Boolean {
        if (!canAccessPortal("DRIVER")) return false
        val account = userProfile.value?.email ?: return false
        val expected = if (target.entry) "PENDING" else "ACTIVE"
        return bookings.value.any {
            it.id == target.bookingId && it.serverId == target.serverId && it.accountId == account &&
                it.status == expected && it.paymentStatus == "paid"
        }
    }

    // Manual and camera proofs must both take the existing authenticated booking path.
    internal suspend fun verifyGate(target: GateTarget, code: String): String? {
        if (gateTarget.value !== target || !canVerify(target)) {
            return "This pass is unavailable. Go back and refresh your bookings."
        }
        if (mutationPending.value) return "A request is already in progress. Wait and retry."
        val repository = activeRepository
        clearMutationError()
        val accepted = if (target.entry) checkInVehicle(target.bookingId, code)
            else checkOutVehicle(target.bookingId, code)
        if (repository !== activeRepository || !canAccessPortal("DRIVER")) return "Sign in and unlock your account."
        return if (accepted) null else mutationError.value ?: "Verification failed. Request a fresh code and retry."
    }

    private suspend fun submitGate(bookingId: Long, action: BookingAction, proof: String): Boolean {
        val repository = activeRepository ?: return false
        if (biometricState.value.locked || mutationPending.value) return false
        val accepted = sessionScope.async {
            repository.runMutation {
                repository.bookingCall { transition(bookingId, action, proof.trim()) }
            } != null
        }.await()
        if (accepted) {
            refreshRemoteWalletBalance()
            if (facilityApiFactory != null) refreshFacilities()
        }
        return accepted
    }

    suspend fun checkInVehicle(bookingId: Long, enteredOtp: String): Boolean =
        submitGate(bookingId, BookingAction.ENTRY, enteredOtp)

    suspend fun checkOutVehicle(bookingId: Long, enteredOtp: String): Boolean =
        submitGate(bookingId, BookingAction.EXIT, enteredOtp)

    fun cancelBooking(bookingId: Long, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        withAccount { repository ->
            val ok = repository.runMutation {
                repository.bookingCall { transition(bookingId, BookingAction.CANCEL) }
            } != null
            if (ok) {
                refreshRemoteWalletBalance()
                if (facilityApiFactory != null) refreshFacilities()
            }
            if (activeRepository === repository) onResult(ok, if (ok) null else _mutationError.value)
        }
    }

    private fun requirePortal(role: String, onDenied: (Boolean, String?) -> Unit): Boolean {
        if (canAccessPortal(role)) return true
        val message = "Your verified session does not allow this action."
        _mutationError.value = message
        onDenied(false, message)
        return false
    }

    fun addListing(
        name: String,
        address: String,
        rate: Double,
        slots: Int,
        lat: Double,
        lng: Double,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        if (!requirePortal("OWNER", onResult)) return
        val cleanName = name.trim()
        val cleanAddress = address.trim()
        if (cleanName.isBlank() || cleanAddress.isBlank()) {
            val msg = "Facility name and address are required."
            _mutationError.value = msg
            onResult(false, msg)
            return
        }
        if (!rate.isFinite() || rate <= 0.0 || rate > 10000.0) {
            val msg = "Enter a valid hourly rate up to ₹10,000."
            _mutationError.value = msg
            onResult(false, msg)
            return
        }
        if (slots !in 1..5000) {
            val msg = "Slot capacity must be between 1 and 5000."
            _mutationError.value = msg
            onResult(false, msg)
            return
        }
        if (!lat.isFinite() || !lng.isFinite() || lat !in -90.0..90.0 || lng !in -180.0..180.0) {
            val msg = "Select a valid facility location."
            _mutationError.value = msg
            onResult(false, msg)
            return
        }

        facilityMutation(null, onResult) {
            create(CreateFacility(cleanName, lat, lng, rate, slots), cleanAddress)
        }
    }

    fun deleteListing(id: String, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        if (!requirePortal("ADMIN", onResult)) return
        // The mounted FastAPI routes do not expose DELETE. Never remove a cached row
        // or infer that this device sees every active booking for the facility.
        val message = when {
            id !in facilityRows -> "This facility is unavailable. Refresh and try again."
            bookings.value.any {
                it.serverId != null && it.parkingId == id && it.status in setOf("PENDING", "ACTIVE")
            } -> "Cannot delete a facility with pending or active bookings."
            else -> "Facility deletion is unavailable on the server. No changes were made."
        }
        _mutationError.value = message
        onResult(false, message)
    }

    private fun discardReviews() {
        pricingJobs.values.toList().forEach { it.cancel() }
        pricingJobs.clear()
        _pricingLoadingIds.value = emptySet()
        _pricingReviews.value = emptyMap()
    }

    private fun pricingRole(): String? = sessionStatus.value.authorizedRole()?.takeIf {
        (it == "OWNER" || it == "ADMIN") && canAccessPortal(it) && !isUsingMockBackend.value
    }

    private suspend fun aiError(error: Exception): String {
        currentCoroutineContext().ensureActive()
        if (error is FacilityFailure || error is FacilitySessionChanged) return facilityError(error)
        if (handleSessionFailure(error)) throw CancellationException("Session reset")
        return when (error) {
            is AiFailure -> error.message.orEmpty()
            is IOException -> "Cannot reach the AI service. Check your connection and retry."
            else -> "AI service unavailable. Please try again."
        }
    }

    fun getAiPricingRecommendation(listingId: String, onResult: (PricingSuggestion) -> Unit) {
        val role = pricingRole()
        val account = activeRepository
        val expected = facilityRows[listingId]
        val state = facilities.value
        val reason = when {
            role == null || account == null -> "An unlocked operator session is required."
            !featurePolicy.value.pricing -> "AI pricing is disabled."
            expected == null -> "Refresh facilities and retry."
            expected.multiplier != 1.0 -> "Disable the current AI rate first."
            listingId in state.pending || listingId in pricingJobs -> "A facility request is already in progress."
            listingId in pricingReviews.value -> "Review or dismiss the existing recommendation first."
            else -> null
        }
        if (reason != null || role == null || account == null || expected == null) {
            onResult(PricingSuggestion.rejected(reason ?: "Refresh facilities and retry."))
            return
        }

        val job = sessionScope.launch(start = CoroutineStart.LAZY) {
            try {
                val result = try {
                    val snapshot = facilitySync(account, role, pricing = true).pricingTarget(expected)
                    val suggestion = requestPricing(snapshot.asListing(), platformService)
                    ensureActive()
                    if (pricingRole() != role || !featurePolicy.value.pricing || activeRepository !== account) return@launch
                    if (facilityRows[listingId] != expected || listingId in facilities.value.pending ||
                        !suggestion.validFor(snapshot, nowMillis()) || suggestion.recommendationId in submittedPrices
                    ) throw AiFailure(INVALID_PRICE)
                    val review = PricingReview(expected, snapshot, suggestion)
                    _pricingReviews.update { it + (listingId to review) }
                    suggestion
                } catch (error: Exception) {
                    PricingSuggestion.rejected(aiError(error))
                }
                if (activeRepository === account && pricingRole() == role && featurePolicy.value.pricing) {
                    onResult(result)
                }
            } finally {
                if (pricingJobs[listingId] === coroutineContext.job) {
                    pricingJobs.remove(listingId)
                    _pricingLoadingIds.update { it - listingId }
                }
            }
        }
        pricingJobs[listingId] = job
        _pricingLoadingIds.update { it + listingId }
        job.start()
    }

    internal fun dismissPricing(listingId: String, recommendationId: String) {
        if (pricingReviews.value[listingId]?.suggestion?.recommendationId == recommendationId) {
            _pricingReviews.update { it - listingId }
        }
    }

    internal fun saveDynamicPricing(
        listingId: String,
        recommendationId: String,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        val role = pricingRole()
        val review = pricingReviews.value[listingId]
        if (role == null || !featurePolicy.value.pricing || review == null ||
            review.suggestion.recommendationId != recommendationId
        ) {
            onResult(false, "No authorized recommendation. Request a new rate.")
            return
        }
        val state = facilities.value
        if (state.loading || listingId in state.pending) {
            onResult(false, "A facility request is already in progress.")
            return
        }
        // Consume exactly the reviewed ID before launching. An uncertain PUT must
        // be reconciled with the server before another recommendation is generated.
        dismissPricing(listingId, recommendationId)
        val suggestion = review.suggestion
        if (facilityRows[listingId] != review.original || !suggestion.validFor(review.snapshot, nowMillis()) ||
            !submittedPrices.add(recommendationId)
        ) {
            onResult(false, INVALID_PRICE)
            return
        }
        facilityMutation(listingId, onResult, pricing = true, role = role) {
            update(review.snapshot, suggestion.change(review.snapshot), suggestion, nowMillis)
        }
    }

    private fun editFacility(
        id: String,
        onResult: (Boolean, String?) -> Unit,
        change: (FacilityRecord) -> ChangeFacility
    ) {
        if (!requirePortal("OWNER", onResult)) return
        val row = facilityRows[id]
        if (row == null) {
            onResult(false, "This facility is unavailable. Refresh and try again.")
            return
        }
        facilityMutation(id, onResult) { update(row, change(row)) }
    }

    fun setHourlyRate(listingId: String, rate: Double, onResult: (Boolean, String?) -> Unit) {
        editFacility(listingId, onResult) {
            if (!rate.isFinite() || rate <= 0.0 || rate > 10000.0) {
                throw FacilityFailure("Enter a valid hourly rate up to ₹10,000.")
            }
            ChangeFacility(base_price = rate, dynamic_multiplier = 1.0)
        }
    }

    fun setFacilityAvailability(listingId: String, available: Boolean, onResult: (Boolean, String?) -> Unit) {
        editFacility(listingId, onResult) { ChangeFacility(is_available = available) }
    }

    fun disableDynamicPricing(listingId: String, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        editFacility(listingId, onResult) { ChangeFacility(dynamic_multiplier = 1.0) }
    }

    fun clearChat() {
        chatJob?.cancel()
        chatJob = null
        _isChatLoading.value = false
        _chatError.value = null
        _chatMessages.value = initialMessages
    }

    fun askGemini(prompt: String, mode: String = "low_latency"): Boolean {
        if (_isChatLoading.value) return false
        val account = activeRepository
        val role = sessionStatus.value.authorizedRole()
        if (account == null || role == null || !canAccessPortal(role) || isUsingMockBackend.value) {
            _chatError.value = "Sign in and unlock your account to use Copilot."
            return false
        }
        val error = if (!featurePolicy.value.copilot) "Copilot is unavailable."
            else GeminiService.promptError(mode, prompt)
        _chatError.value = error
        if (error != null) return false
        val question = prompt.trim()
        _chatMessages.update { it + ChatMessage(question, true) }
        _isChatLoading.value = true

        fun authorized() = activeRepository === account && canAccessPortal(role) && featurePolicy.value.copilot
        val job = sessionScope.launch(start = CoroutineStart.LAZY) {
            try {
                if (!authorized()) return@launch
                val reply = chat(question, "", mode)
                ensureActive()
                if (authorized()) {
                    if (reply.isBlank()) throw AiFailure("Copilot returned an empty reply. Try again.")
                    _chatMessages.update { it + ChatMessage(reply, false) }
                }
            } catch (error: Exception) {
                val message = aiError(error)
                if (authorized()) _chatError.value = message
            } finally {
                // Clear can cancel a request and start a new one before this finally runs.
                if (chatJob === coroutineContext.job) {
                    chatJob = null
                    _isChatLoading.value = false
                }
            }
        }
        chatJob = job
        job.start()
        return true
    }
}

internal enum class RegistrationResult(val message: String) {
    CREATED("Account created. Sign in to continue."),
    INVALID_PASSWORD("Enter a password instead of blank or masked text."),
    CONSENT_REQUIRED("Accept the policies to continue."),
    INVALID_DETAILS("Check your account details and try again."),
    CONFLICT("An account already exists. Sign in or use another email."),
    OFFLINE("Could not connect. Check your connection and try again."),
    FAILED("Registration failed. Please try again.")
}

internal suspend fun submitRegistration(
    request: RegisterRequest,
    register: suspend (RegisterRequest) -> Response<RegisterResponse>
): RegistrationResult {
    if (!request.accepted_terms) return RegistrationResult.CONSENT_REQUIRED
    if (request.password.all { it.isWhitespace() || it == '\u2022' }) return RegistrationResult.INVALID_PASSWORD
    if (request.email.isBlank() || request.name.isBlank() ||
        request.role !in setOf("DRIVER", "OWNER") ||
        (request.role == "OWNER" && request.vendor_type !in setOf("Independent", "Organization"))
    ) return RegistrationResult.INVALID_DETAILS

    val submitted = request.copy(
        email = request.email.trim(),
        name = request.name.trim(),
        vendor_type = request.vendor_type.takeIf { request.role == "OWNER" }
    )
    return try {
        val response = register(submitted)
        when {
            response.isSuccessful && response.body()?.success == true -> RegistrationResult.CREATED
            response.code() == 409 -> RegistrationResult.CONFLICT
            response.code() == 400 || response.code() == 422 -> RegistrationResult.INVALID_DETAILS
            else -> RegistrationResult.FAILED
        }
    } catch (e: CancellationException) {
        throw e
    } catch (e: ApiInitializationException) {
        throw e
    } catch (_: IOException) {
        RegistrationResult.OFFLINE
    } catch (_: Exception) {
        RegistrationResult.FAILED
    }
}

internal suspend fun Response<TokenResponse>.authenticatedProfile(
    expectedEmail: String? = null,
    saveSession: suspend (String, UserProfile) -> Unit
): UserProfile? {
    val login = body() ?: return null
    if (!isSuccessful || !login.access_token.isLoginToken() || !login.token_type.equals("bearer", true) ||
        login.email.isBlank() || (expectedEmail != null && !login.email.equals(expectedEmail, true)) ||
        login.role !in setOf("DRIVER", "OWNER", "ADMIN")
    ) return null
    val profile = UserProfile(
        email = login.email,
        name = login.name,
        role = login.role,
        walletBalance = login.wallet_balance?.takeIf { inrMinor(it) != null } ?: 0.0
    )
    saveSession(login.access_token, profile)
    return profile
}

data class ChatMessage(
    val text: String,
    val isUser: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)

data class UpiCheckoutState(
    val amountMinor: Long,
    val status: String,
    val paymentUrl: String? = null,
    val error: String? = null
)

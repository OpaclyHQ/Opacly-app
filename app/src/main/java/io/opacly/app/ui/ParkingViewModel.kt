package io.opacly.app.ui

// [SPEC VERIFIED: /.app/app_user_flows.md - Customer Booking, Vendor Check-in, Role-Based Flow Management]
// [SPEC VERIFIED: /.app/app_feature_flags.md - Feature Flags Resolution and Payout/Portal Gateways]
// [SPEC VERIFIED: /.app/app_error_handling.md - Network Recovery & User-friendly Mapped Errors]
// [SPEC VERIFIED: /.app/app_loading_empty_offline.md - Offline Detection, SQLite Cache Sync Queue]
import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.opacly.app.BuildConfig
import io.opacly.app.data.*
import io.opacly.app.data.security.BiometricGate
import io.opacly.app.data.security.BiometricVerifier
import io.opacly.app.data.security.PasswordPolicy
import io.opacly.app.data.security.deleteBiometricKey
import io.opacly.app.data.security.SecureStorage
import io.opacly.app.data.security.StorageException
import io.opacly.app.data.security.StorageFailure
import io.opacly.app.data.network.ApiInitializationException
import io.opacly.app.data.network.BookingApi
import io.opacly.app.data.network.CreateListingRequest
import io.opacly.app.data.network.WalletApi
import io.opacly.app.data.network.CreateVehicleRequest
import io.opacly.app.data.network.CustomerLoginRequest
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
import io.opacly.app.data.network.SpotDto
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.data.network.UpdateListingRequest
import io.opacly.app.data.network.initializeApi
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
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

class ParkingViewModel internal constructor(
    application: Application,
    private val database: AppDatabase,
    apiFactory: () -> OpaclyApi,
    private val tokens: SessionTokens,
    private val removeBiometricKey: suspend (String) -> Unit = ::deleteBiometricKey,
    private val platformApiFactory: (() -> OpaclyPlatformApi)? = null,
    private val bookingApiFactory: (() -> BookingApi)? = null,
    private val walletApiFactory: (() -> WalletApi)? = null,
    private val requestPricing: suspend (ParkingListing, OpaclyPlatformApi?) -> PricingSuggestion = { listing, platform ->
        GeminiService.requestPricingSuggestion(
            listingId = listing.id, listingName = listing.name, address = listing.address,
            currentRateInr = listing.ratePerHour, availableSlots = listing.availableSlots,
            totalSlots = listing.totalSlots, platformApi = platform
        )
    },
    private val chat: suspend (String, String, String) -> String
) : AndroidViewModel(application) {
    internal constructor(
        application: Application, database: AppDatabase, api: OpaclyApi, tokens: SessionTokens,
        chat: suspend (String, String, String) -> String
    ) : this(application, database, { api }, tokens, chat = chat)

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
        chat = { prompt, instruction, mode ->
            requestPlatformChat(application, prompt, instruction, mode)
        }
    )

    // Kotlin lazy retries a failed initializer without caching the exception.
    private val service by lazy { initializeApi(apiFactory) }
    private val platformService: OpaclyPlatformApi? by lazy {
        platformApiFactory?.let { initializeApi(it) }
    }
    private val bookingApi by lazy { bookingApiFactory?.let { initializeApi(it) } }
    private val walletApi by lazy { walletApiFactory?.let { initializeApi(it) } }
    private val _bookingsRefreshing = MutableStateFlow(false)
    val bookingsRefreshing = _bookingsRefreshing.asStateFlow()
    private val _bookingSyncError = MutableStateFlow<String?>(null)
    val bookingSyncError = _bookingSyncError.asStateFlow()
    private val _bookingEscrowSupported = MutableStateFlow(false)
    val bookingEscrowSupported = _bookingEscrowSupported.asStateFlow()
    private val session by lazy { application.getSharedPreferences("opacly_session", Context.MODE_PRIVATE) }
    private val uiPrefs by lazy { application.getSharedPreferences("opacly_ui_prefs", Context.MODE_PRIVATE) }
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

    // Clear replayed data synchronously, even when its screen has no active collectors.
    private val _parkingListings = MutableStateFlow<List<ParkingListing>>(emptyList())
    val parkingListings = _parkingListings.asStateFlow()
    private val _bookings = MutableStateFlow<List<Booking>>(emptyList())
    val bookings = _bookings.asStateFlow()
    private val _vehicles = MutableStateFlow<List<Vehicle>>(emptyList())
    val vehicles = _vehicles.asStateFlow()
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

    // Network connectivity monitoring state
    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    // Theme state (persisted across restarts; defaults to Light editorial mode)
    private val _isDarkMode = MutableStateFlow(uiPrefs.getBoolean("dark_mode", false))
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun setDarkMode(dark: Boolean) {
        _isDarkMode.value = dark
        uiPrefs.edit().putBoolean("dark_mode", dark).apply()
    }

    // Track if the app is currently running in a mock backend fallback mode
    private val _isUsingMockBackend = MutableStateFlow(false)
    val isUsingMockBackend: StateFlow<Boolean> = _isUsingMockBackend.asStateFlow()

    private val admin = AdminControls(
        session = { sessionScope },
        canManage = {
            userProfile.value?.role == "ADMIN" && "ADMIN" in allowedRoles.value &&
                !biometricState.value.locked && !isUsingMockBackend.value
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
    private var marketplaceRefresh: Job? = null

    // Unread notification badge count
    val unreadNotificationCount: StateFlow<Int> = _notifications
        .map { items -> items.count { !it.isRead } }
        .stateIn(viewModelScope, SharingStarted.Eagerly, 0)

    // Gemini Chat & AI Pricing state
    private val initialMessages =
        listOf(ChatMessage("Hi there! I am your OPACLY AI Assistant. How can I help you discover, book, or manage parking slots today?", false))
    private val _chatMessages = MutableStateFlow(initialMessages)
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()
    private var chatJob: Job? = null

    private val _pricingLoadingIds = MutableStateFlow<Set<String>>(emptySet())
    val pricingLoadingIds: StateFlow<Set<String>> = _pricingLoadingIds.asStateFlow()

    private val _upiCheckout = MutableStateFlow<UpiCheckoutState?>(null)
    val upiCheckout: StateFlow<UpiCheckoutState?> = _upiCheckout.asStateFlow()
    private var upiPollingJob: Job? = null

    private val _geocodeResults = MutableStateFlow<List<GeocodePlace>>(emptyList())
    val geocodeResults: StateFlow<List<GeocodePlace>> = _geocodeResults.asStateFlow()
    private var geocodeJob: Job? = null

    init {
        monitorNetwork()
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

    private fun rolesKey(token: String) = "${sessionKey(token)}_roles"

    private fun parseAllowedRoles(raw: String?, fallbackRole: String): Set<String> {
        val valid = setOf("DRIVER", "OWNER", "ADMIN")
        val parsed = raw.orEmpty()
            .split(",")
            .map { normalizeRole(it) }
            .filter { it in valid }
            .toSet()
        return parsed.ifEmpty { setOf(normalizeRole(fallbackRole).takeIf { it in valid } ?: "DRIVER") }
    }

    private fun normalizeRole(raw: String?): String = when (raw?.trim()?.uppercase()) {
        "CUSTOMER", "DRIVER" -> "DRIVER"
        "OWNER", "VENDOR" -> "OWNER"
        "ADMIN" -> "ADMIN"
        else -> "DRIVER"
    }

    private suspend fun persistCredentials(
        token: String,
        email: String,
        roles: Set<String> = emptySet()
    ) = credentials {
        tokens.save(token)
        if (tokens.get() != token) throw StorageException(StorageFailure.DECRYPTION)
        val editor = session.edit().clear().putString(sessionKey(token), email)
        if (roles.isNotEmpty()) {
            editor.putString(rolesKey(token), roles.joinToString(","))
        }
        if (!editor.commit()) {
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

    private fun checkSavedSession() {
        _sessionStatus.value = SessionStatus.Restoring
        sessionScope.launch {
            try {
                // Confirm the client (including TLS and DTO adapters) before publishing any account.
                withContext(Dispatchers.IO) { service }
                val storedToken = credentials { tokens.get()?.takeIf { it.isLoginToken() } }
                val email = storedToken?.let { token ->
                    credentials { session.getString(sessionKey(token), null) }
                }
                val savedRolesRaw = storedToken?.let { token ->
                    credentials { session.getString(rolesKey(token), null) }
                }
                val localProfile = email?.takeIf { it.isNotBlank() }?.let { database.userProfileDao().getProfile(it) }
                ensureActive()
                if (localProfile != null) {
                    var resolvedProfile = localProfile
                    var resolvedRoles = parseAllowedRoles(savedRolesRaw, localProfile.role)
                    val platform = platformService
                    // A cached portal role alone cannot grant access to the directory.
                    var adminConfirmed = false
                    if (platform != null) {
                        try {
                            val meResp = withContext(Dispatchers.IO) { platform.getMe() }
                            ensureActive()
                            if (meResp.code() == 401 || meResp.code() == 403) {
                                clearCredentials(invalidate = true)
                                resetSession()
                                _sessionStatus.value = SessionStatus.SignedOut
                                fetchFeatureFlags()
                                return@launch
                            }
                            val meBody = meResp.body()
                            if (meResp.isSuccessful && meBody != null) {
                                val serverRole = normalizeRole(meBody.session?.role ?: meBody.role ?: localProfile.role)
                                val serverRolesList = (meBody.session?.allowed_roles ?: meBody.allowed_roles)
                                    ?.map { normalizeRole(it) }
                                    ?.filter { it in setOf("DRIVER", "OWNER", "ADMIN") }
                                    ?.toSet()
                                val confirmedEmail = meBody.session?.email ?: meBody.email
                                val confirmedRole = meBody.session?.role ?: meBody.role
                                adminConfirmed = meBody.success && localProfile.email.equals(confirmedEmail, true) &&
                                    (normalizeRole(confirmedRole) == "ADMIN" || "ADMIN" in serverRolesList.orEmpty())
                                resolvedRoles = if (!serverRolesList.isNullOrEmpty()) {
                                    serverRolesList + serverRole
                                } else {
                                    setOf(serverRole)
                                }
                                resolvedProfile = localProfile.copy(
                                    name = (meBody.session?.name ?: meBody.name)?.takeIf { it.isNotBlank() } ?: localProfile.name,
                                    role = serverRole
                                )
                                if (resolvedProfile != localProfile) {
                                    database.userProfileDao().saveProfile(resolvedProfile)
                                }
                            }
                        } catch (c: CancellationException) {
                            throw c
                        } catch (_: IOException) {
                            // Offline restoration keeps cached local profile and persisted allowedRoles
                        } catch (_: Exception) {
                            // Transient decoding/network error preserves cached local profile
                        }
                    }
                    activate(resolvedProfile, resolvedRoles, adminConfirmed)
                } else {
                    // A legacy token has no reliable association with any one v2 profile.
                    clearCredentials()
                    _sessionStatus.value = SessionStatus.SignedOut
                    fetchFeatureFlags()
                }
            } catch (error: Exception) {
                if (!handleSessionFailure(error)) throw error
            }
        }
    }

    fun retrySession() {
        resetSession()
        checkSavedSession()
    }

    private fun resetSession() {
        upiPollingJob?.cancel()
        geocodeJob?.cancel()
        chatJob?.cancel()
        RetrofitClient.clearSessionCookies()
        sessionScope.cancel()
        sessionScope = newSessionScope()
        activeRepository = null
        biometrics.bind(null, enabled = false)
        _sessionFailure.value = null
        _sessionStatus.value = SessionStatus.SignedOut
        _allowedRoles.value = emptySet()
        _isAuthLoading.value = false
        _authError.value = null
        _mutationPending.value = false
        _mutationError.value = null
        _upiCheckout.value = null
        _wallet.value = null
        _walletError.value = null
        _walletRefreshing.value = false
        _geocodeResults.value = emptyList()
        _userProfile.value = null
        _parkingListings.value = emptyList()
        _bookings.value = emptyList()
        _bookingsRefreshing.value = false
        _bookingSyncError.value = null
        _bookingEscrowSupported.value = false
        _vehicles.value = emptyList()
        _walletTransactions.value = emptyList()
        _notifications.value = emptyList()
        admin.reset()
        _announcement.value = null
        marketplaceRefresh = null
        _chatMessages.value = initialMessages
        _isChatLoading.value = false
        _pricingLoadingIds.value = emptySet()
        _isUsingMockBackend.value = false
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

    private suspend fun activate(
        profile: UserProfile,
        authorizedRoles: Set<String>,
        adminConfirmed: Boolean = false
    ) {
        val repository = ParkingRepository(database, profile.email)
        // Wait for Room's first account snapshots. An immediate write after login must not
        // race observer registration or leave the UI showing an initial empty list.
        awaitAll(
            observe(repository.parkingListings, _parkingListings),
            observe(repository.bookings, _bookings),
            observe(repository.vehicles, _vehicles),
            observe(repository.walletTransactions, _walletTransactions),
            observe(repository.wallet, _wallet),
            observe(repository.notifications, _notifications)
        )
        currentCoroutineContext().ensureActive()
        recoveryAccount = null
        val effectiveRoles = authorizedRoles + normalizeRole(profile.role)
        _allowedRoles.value = effectiveRoles
        biometrics.bind(profile.email, profile.isBiometricEnabled)
        activeRepository = repository
        _userProfile.value = profile
        _sessionStatus.value = if (biometricState.value.locked) {
            SessionStatus.Locked
        } else {
            SessionStatus.Verified(profile, effectiveRoles)
        }
        observe(repository.userProfile.onEach { refreshed ->
            // A different activity can enable this account's lock. A refresh must never
            // lower the gate or turn a verified local enable into a second prompt.
            val lock = biometricState.value
            if (activeRepository === repository && refreshed?.isBiometricEnabled == true &&
                !lock.enabled && !lock.busy
            ) biometrics.bind(refreshed.email, enabled = true)
            if (activeRepository === repository && refreshed != null) {
                _sessionStatus.value = if (biometricState.value.locked) {
                    SessionStatus.Locked
                } else {
                    SessionStatus.Verified(refreshed, _allowedRoles.value)
                }
            }
        }, _userProfile)
        fetchFeatureFlags()
        refreshMarketplaceListings(repository)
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
        }
        if (adminConfirmed && "ADMIN" in authorizedRoles && !_isUsingMockBackend.value) {
            admin.setAuthorized(profile.role == "ADMIN" && !biometricState.value.locked)
            sessionScope.launch {
                combine(userProfile, biometricState) { user, lock ->
                    user != null && user.email == profile.email && user.role == "ADMIN" && !lock.locked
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
        if (biometricState.value.locked) return
        val repository = activeRepository ?: return
        sessionScope.launch { action(repository) }
    }

    private fun monitorNetwork() {
        try {
            val connectivityManager = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager

            val activeNetwork = connectivityManager.activeNetwork
            val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
            _isOnline.value = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                capabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)

            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .addCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                .build()

            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    val caps = connectivityManager.getNetworkCapabilities(network)
                    _isOnline.value = caps?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                        caps.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                }

                override fun onCapabilitiesChanged(network: Network, networkCapabilities: NetworkCapabilities) {
                    _isOnline.value = networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) &&
                        networkCapabilities.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                }

                override fun onLost(network: Network) {
                    val remaining = connectivityManager.getNetworkCapabilities(connectivityManager.activeNetwork)
                    _isOnline.value = remaining?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true &&
                        remaining.hasCapability(NetworkCapabilities.NET_CAPABILITY_VALIDATED)
                }
            }
            this.networkCallback = callback
            connectivityManager.registerNetworkCallback(request, callback)
        } catch (_: Throwable) {
            _isOnline.value = true
        }
    }

    override fun onCleared() {
        super.onCleared()
        upiPollingJob?.cancel()
        geocodeJob?.cancel()
        chatJob?.cancel()
        networkCallback?.let { callback ->
            try {
                val connectivityManager = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
                connectivityManager.unregisterNetworkCallback(callback)
            } catch (e: Exception) {
                // Ignore if already unregistered or if connectivity service is unavailable
            }
        }
    }

    // --- Actions ---

    fun clearAuthError() {
        _authError.value = null
    }

    fun loginUser(email: String, password: String, onResult: (UserProfile?) -> Unit) {
        if (_isAuthLoading.value) return
        resetSession()
        val trimmedEmail = email.trim()
        if (trimmedEmail.isBlank() || password.isBlank()) {
            _authError.value = "Enter your email address and password."
            onResult(null)
            return
        }
        _isAuthLoading.value = true
        _authError.value = null
        sessionScope.launch {
            var profile: UserProfile? = null
            var serverRoles: Set<String> = emptySet()
            var adminConfirmed = false
            var errorMessage: String? = null
            try {
                clearCredentials()
                val client = withContext(Dispatchers.IO) { service }
                val legacyResponse = client.login(trimmedEmail, password)
                var confirmedCredential = legacyResponse.isSuccessful
                val response = if (legacyResponse.code() == 404 && platformService != null) {
                    val platform = withContext(Dispatchers.IO) { platformService }
                    val customerResp = platform?.loginCustomer(CustomerLoginRequest(trimmedEmail.lowercase(), password))
                    val cBody = customerResp?.body()
                    if (customerResp != null && customerResp.isSuccessful && cBody?.user != null) {
                        val user = cBody.user
                        confirmedCredential = cBody.success && cBody.profileToken.isLoginToken()
                        val normalized = normalizeRole(user.role)
                        serverRoles = setOf(normalized)
                        Response.success(
                            TokenResponse(
                                access_token = cBody.profileToken ?: "session_${user.id}",
                                token_type = "bearer",
                                email = user.email,
                                name = cBody.profile?.full_name ?: user.full_name ?: user.email.substringBefore("@"),
                                role = normalized,
                                wallet_balance = cBody.profile?.wallet_balance
                            )
                        )
                    } else if (customerResp != null) {
                        errorMessage = when (customerResp.code()) {
                            401, 403 -> "Invalid email or password."
                            429 -> "Too many sign-in attempts. Please wait a moment and try again."
                            else -> cBody?.detail ?: "Unable to sign in right now. Please try again."
                        }
                        legacyResponse
                    } else {
                        legacyResponse
                    }
                } else {
                    if (!legacyResponse.isSuccessful) {
                        errorMessage = when (legacyResponse.code()) {
                            401, 403 -> "Invalid email or password."
                            429 -> "Too many sign-in attempts. Please wait a moment and try again."
                            404 -> "Sign-in service unavailable. Check your connection and try again."
                            else -> "Unable to sign in (HTTP ${legacyResponse.code()})."
                        }
                    }
                    legacyResponse
                }
                ensureActive()
                response.authenticatedProfile { token, user ->
                    val normalizedRole = normalizeRole(user.role)
                    val resolvedRoles = (serverRoles + normalizedRole).filter { it in setOf("DRIVER", "OWNER", "ADMIN") }.toSet()
                    serverRoles = resolvedRoles
                    adminConfirmed = confirmedCredential && "ADMIN" in resolvedRoles
                    val repository = ParkingRepository(database, user.email)
                    val previous = repository.getProfile()
                    val current = user.copy(
                        role = normalizedRole,
                        isBiometricEnabled = previous?.isBiometricEnabled ?: false,
                        vendorType = previous?.vendorType
                    )
                    persistCredentials(token, user.email, resolvedRoles)
                    repository.saveProfile(current)
                    ensureActive()
                    // Only an explicit recovery followed by a new, verified login for this
                    // account may reset an unusable key. Session restoration never comes here.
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
                    profile = repository.getProfile()
                }
            } catch (e: CancellationException) {
                throw e
            } catch (error: Exception) {
                // Storage and client initialization failures can also be IOExceptions.
                if (handleSessionFailure(error, discard = true)) {
                    _isAuthLoading.value = false
                    onResult(null)
                    return@launch
                }
                try {
                    clearCredentials()
                } catch (cleanup: StorageException) {
                    handleSessionFailure(cleanup)
                    _isAuthLoading.value = false
                    onResult(null)
                    return@launch
                }
                errorMessage = if (error is IOException) {
                    "Could not reach the server. Check your internet connection."
                } else {
                    "Sign-in failed. Please try again."
                }
            }
            ensureActive()
            _isAuthLoading.value = false
            profile?.let { signedIn ->
                _authError.value = null
                activate(signedIn, serverRoles.ifEmpty { setOf(normalizeRole(signedIn.role)) }, adminConfirmed)
                onResult(signedIn)
                return@launch
            }
            _authError.value = errorMessage ?: "Invalid email or password."
            onResult(null)
        }
    }

    /**
     * Local sandbox preview login strictly gated to debug builds (`BuildConfig.DEBUG`).
     */
    fun loginDebugDemo(email: String, onResult: (UserProfile?) -> Unit) {
        if (!BuildConfig.DEBUG || !featurePolicy.value.quickFill) {
            _authError.value = "Demo accounts are unavailable."
            onResult(null)
            return
        }
        val trimmedEmail = email.trim()
        val mockRole = when (trimmedEmail) {
            "opacly.main.1@gmail.com", "demo.admin@demo.io" -> "ADMIN"
            "vendor@demo.io" -> "OWNER"
            "customer@demo.io" -> "DRIVER"
            else -> {
                onResult(null)
                return
            }
        }
        val displayName = when (trimmedEmail) {
            "opacly.main.1@gmail.com" -> "Primary Administrator"
            "demo.admin@demo.io" -> "Demo Administrator"
            "vendor@demo.io" -> "Demo Vendor"
            else -> "Demo Customer"
        }
        resetSession()
        sessionScope.launch {
            val demoAccount = "demo:$trimmedEmail"
            val demo = ParkingRepository(database, demoAccount)
            demo.seedDemoPrototypeIfEmpty()
            val demoProfile = UserProfile(
                email = demoAccount,
                name = displayName,
                role = mockRole
            )
            demo.saveProfile(demoProfile)
            ensureActive()
            _isUsingMockBackend.value = true
            activate(demoProfile, setOf(mockRole))
            onResult(demoProfile)
        }
    }

    fun requestPasswordReset(email: String, onResult: (Boolean, String) -> Unit) {
        val trimmed = email.trim().lowercase()
        val emailRegex = Regex("^[A-Za-z0-9+_.-]+@[A-Za-z0-9.-]+\\.[A-Za-z]{2,}$")
        if (!emailRegex.matches(trimmed)) {
            onResult(false, "Enter a valid email address to reset your password.")
            return
        }
        if (_isAuthLoading.value) return
        _isAuthLoading.value = true
        sessionScope.launch {
            val result = try {
                val platform = withContext(Dispatchers.IO) { platformService }
                if (platform == null) {
                    false to "Password reset is unavailable right now."
                } else {
                    val primary = platform.requestPasswordReset(PasswordResetRequest(trimmed))
                    val response = if (primary.code() == 404) {
                        platform.forgotPassword(PasswordResetRequest(trimmed))
                    } else {
                        primary
                    }
                    when {
                        response.isSuccessful -> {
                            true to "If an account exists for $trimmed, password reset instructions have been sent."
                        }
                        response.code() == 429 -> {
                            false to "Too many reset requests. Please wait a few minutes before retrying."
                        }
                        else -> {
                            false to (response.body()?.detail ?: "Unable to process password reset right now.")
                        }
                    }
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                false to "Check your internet connection and try again."
            } catch (_: Exception) {
                false to "Unable to reach the reset service."
            }
            _isAuthLoading.value = false
            onResult(result.first, result.second)
        }
    }

    internal fun registerUser(request: RegisterRequest, onResult: (RegistrationResult) -> Unit) {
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

    fun switchRole(role: String): Boolean {
        val normalized = normalizeRole(role)
        if (normalized !in _allowedRoles.value || normalized !in setOf("DRIVER", "OWNER", "ADMIN")) {
            _mutationError.value = "You are not authorized to access the $normalized portal."
            return false
        }
        withAccount { repository ->
            val current = repository.getProfile() ?: return@withAccount
            val updated = current.copy(role = normalized)
            repository.saveProfile(updated)
            if (activeRepository === repository) {
                _sessionStatus.value = if (biometricState.value.locked) {
                    SessionStatus.Locked
                } else {
                    SessionStatus.Verified(updated, _allowedRoles.value)
                }
            }
        }
        return true
    }

    fun markNotificationRead(id: Long) {
        withAccount { repository ->
            repository.markNotificationRead(id)
            val platform = platformService
            if (platform != null && _isOnline.value && !_isUsingMockBackend.value) {
                runCatching { platform.markNotificationRead(id.toString()) }
            }
        }
    }

    private fun refreshMarketplaceListings(repository: ParkingRepository) {
        val platform = platformService ?: return
        if (!_isOnline.value || _isUsingMockBackend.value) return
        marketplaceRefresh = sessionScope.launch {
            try {
                database.bookingSyncLock.withLock {
                    val response = platform.getSpots()
                    ensureActive()
                    val body = response.body()
                    if (response.isSuccessful && body?.success == true) {
                        val spots = body.data
                        if (spots != null) {
                            repository.cacheBookingSpots(spots)
                            ensureActive()
                            _bookingEscrowSupported.value = spots.any { it.escrow_supported }
                        } else {
                            repository.upsertListings(body.allSpots().map { it.toParkingListing() })
                        }
                    }
                }
            } catch (c: CancellationException) {
                throw c
            } catch (_: Exception) {
                // Keep cached Room listings when offline
            }
        }
    }

    private fun SpotDto.toParkingListing(): ParkingListing {
        val resolvedRate = price_per_hour?.takeIf { it.isFinite() && it > 0.0 }
            ?: rate_minor?.let { it / 100.0 }?.takeIf { it.isFinite() && it > 0.0 }
            ?: 50.0
        val resolvedCapacity = (capacity ?: total_slots).coerceAtLeast(1)
        val resolvedAvailable = available_slots.coerceIn(0, resolvedCapacity)
        return ParkingListing(
            id = id,
            accountId = "",
            name = name,
            address = address,
            latitude = latitude,
            longitude = longitude,
            ratePerHour = resolvedRate,
            totalSlots = resolvedCapacity,
            availableSlots = resolvedAvailable,
            isAiPricingEnabled = ai_enabled,
            originalRate = resolvedRate,
            isPublic = true
        )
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

    fun addVehicle(licensePlate: String, type: String): Boolean {
        val normalizedPlate = licensePlate.trim().uppercase()
        if (!Regex("^[A-Z0-9-]{4,15}$").matches(normalizedPlate)) {
            _mutationError.value = "Enter a valid license plate (4 to 15 letters, numbers, or hyphens)."
            return false
        }
        if (_vehicles.value.any { it.licensePlate.equals(normalizedPlate, ignoreCase = true) }) {
            _mutationError.value = "Vehicle $normalizedPlate is already registered."
            return false
        }
        val normalizedType = type.trim().ifBlank { "Car" }
        _mutationError.value = null
        withAccount { repository ->
            repository.addVehicle(Vehicle(licensePlate = normalizedPlate, type = normalizedType))
            val platform = platformService
            if (platform != null && _isOnline.value && !_isUsingMockBackend.value) {
                runCatching {
                    platform.addVehicle(CreateVehicleRequest(normalizedPlate, normalizedType))
                }
            }
        }
        return true
    }

    fun deleteVehicle(vehicle: Vehicle, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        withAccount { repository ->
            // A committed cancellation may not yet have reached the UI's booking snapshot.
            if (repository.hasActiveBookingForVehicle(vehicle.licensePlate)) {
                val msg = "Cannot remove ${vehicle.licensePlate} while it has a pending or active booking."
                _mutationError.value = msg
                onResult(false, msg)
                return@withAccount
            }
            _mutationError.value = null
            repository.deleteVehicle(vehicle)
            onResult(true, null)
        }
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
        val trimmed = query.trim()
        if (trimmed.length < 3) {
            _geocodeResults.value = emptyList()
            return
        }
        geocodeJob = sessionScope.launch {
            delay(450L)
            _geocodeResults.value = GeocodingService.searchPlaces(trimmed)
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
        withAccount { repository ->
            val localId = repository.runMutation {
                repository.bookingCall {
                    create(parkingId, vehicleNo, durationHours, amount, isEscrow, ::verifyPolicy)
                }
            }
            if (localId != null) {
                refreshRemoteWalletBalance()
                onComplete(localId)
            } else if (activeRepository === repository) _mutationError.value?.let(onError)
        }
    }

    private suspend fun submitGate(bookingId: Long, action: BookingAction, proof: String): Boolean {
        val repository = activeRepository ?: return false
        if (biometricState.value.locked || mutationPending.value) return false
        val accepted = sessionScope.async {
            repository.runMutation {
                repository.bookingCall { transition(bookingId, action, proof.trim()) }
            } != null
        }.await()
        if (accepted) refreshRemoteWalletBalance()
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
            if (ok) refreshRemoteWalletBalance()
            if (activeRepository === repository) onResult(ok, if (ok) null else _mutationError.value)
        }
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
        val cleanName = name.trim()
        val cleanAddress = address.trim()
        if (cleanName.isBlank() || cleanAddress.isBlank()) {
            val msg = "Facility name and address are required."
            _mutationError.value = msg
            onResult(false, msg)
            return
        }
        if (!rate.isFinite() || rate <= 0.0) {
            val msg = "Enter a valid hourly rate greater than zero."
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

        withAccount { repository ->
            var id = "listing_" + System.currentTimeMillis()
            var finalRate = rate
            var finalSlots = slots
            val platform = platformService
            if (platform != null && _isOnline.value && !_isUsingMockBackend.value) {
                try {
                    val resp = withContext(Dispatchers.IO) {
                        platform.createListing(
                            CreateListingRequest(
                                name = cleanName,
                                address = cleanAddress,
                                latitude = lat,
                                longitude = lng,
                                rate_minor = kotlin.math.round(rate * 100.0).toLong(),
                                capacity = slots
                            )
                        )
                    }
                    if (!resp.isSuccessful && resp.code() != 404) {
                        val msg = resp.body()?.detail ?: "Unable to create listing (HTTP ${resp.code()})."
                        _mutationError.value = msg
                        onResult(false, msg)
                        return@withAccount
                    }
                    resp.body()?.listing?.let { created ->
                        id = created.id
                        finalRate = created.price_per_hour ?: ((created.rate_minor ?: kotlin.math.round(rate * 100).toLong()) / 100.0)
                        finalSlots = created.capacity ?: created.total_slots
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: IOException) {
                    val msg = "Connect to the internet to publish a new parking facility."
                    _mutationError.value = msg
                    onResult(false, msg)
                    return@withAccount
                }
            }
            _mutationError.value = null
            val listing = ParkingListing(
                id = id,
                name = cleanName,
                address = cleanAddress,
                latitude = lat,
                longitude = lng,
                ratePerHour = finalRate,
                totalSlots = finalSlots,
                availableSlots = finalSlots
            )
            repository.addListing(listing)
            onResult(true, null)
        }
    }

    fun deleteListing(id: String, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        val repository = activeRepository
        if (repository == null || parkingListings.value.none { it.id == id }) {
            onResult(false, "This facility is unavailable. Refresh and try again.")
            return
        }
            if (bookings.value.any { it.serverId != null && it.parkingId == id && (it.status == "PENDING" || it.status == "ACTIVE") }) {
            val msg = "Cannot delete facility while bookings are pending or active."
            _mutationError.value = msg
            onResult(false, msg)
            return
        }
        admin.deleteListing(
            id,
            send = {
                val platform = platformService ?: throw IOException()
                platform.deleteListing(id)
            },
            removeConfirmed = {
                // An older directory response must not restore this row.
                marketplaceRefresh?.cancel()
                repository.deleteListing(id)
            },
            complete = { ok, message ->
                _mutationError.value = message
                onResult(ok, message)
            }
        )
    }

    fun getAiPricingRecommendation(
        listingId: String,
        onResult: (PricingSuggestion) -> Unit
    ) {
        if (!featurePolicy.value.pricing || biometricState.value.locked) {
            onResult(PricingSuggestion(success = false, rationale = "", error = "AI pricing is currently disabled by administrator policy."))
            return
        }
        val listing = parkingListings.value.find { it.id == listingId } ?: return
        if (listingId in _pricingLoadingIds.value) return
        val account = activeRepository ?: return
        _pricingLoadingIds.value = _pricingLoadingIds.value + listingId
        sessionScope.launch {
            try {
                if (!featurePolicy.value.pricing || biometricState.value.locked) return@launch
                val suggestion = requestPricing(listing, platformService)
                ensureActive()
                if (featurePolicy.value.pricing && !biometricState.value.locked) onResult(suggestion)
            } finally {
                if (activeRepository === account) _pricingLoadingIds.value = _pricingLoadingIds.value - listingId
            }
        }
    }

    fun saveDynamicPricing(
        listingId: String,
        newRate: Double,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        if (!featurePolicy.value.pricing) {
            val msg = "AI pricing is currently disabled by administrator policy."
            _mutationError.value = msg
            onResult(false, msg)
            return
        }
        if (!newRate.isFinite() || newRate <= 0.0 || newRate > 10000.0) {
            val msg = "Recommended rate must be greater than ₹0 and at most ₹10,000/hr."
            _mutationError.value = msg
            onResult(false, msg)
            return
        }
        withAccount { repository ->
            if (!featurePolicy.value.pricing) {
                onResult(false, "AI pricing is currently disabled by administrator policy.")
                return@withAccount
            }
            val listing = parkingListings.value.find { it.id == listingId } ?: return@withAccount
            val platform = platformService
            if (platform != null && _isOnline.value && !_isUsingMockBackend.value) {
                try {
                    val resp = withContext(Dispatchers.IO) {
                        platform.updateListing(
                            listingId,
                            UpdateListingRequest(
                                rate_minor = kotlin.math.round(newRate * 100.0).toLong(),
                                ai_enabled = true
                            )
                        )
                    }
                    if (!resp.isSuccessful && resp.code() != 404) {
                        val msg = resp.body()?.detail ?: "Server rejected pricing update (HTTP ${resp.code()})."
                        _mutationError.value = msg
                        onResult(false, msg)
                        return@withAccount
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: IOException) {
                    val msg = "Connect to the internet to update facility pricing."
                    _mutationError.value = msg
                    onResult(false, msg)
                    return@withAccount
                }
            }
            _mutationError.value = null
            repository.updateListing(listing.copy(ratePerHour = newRate, isAiPricingEnabled = true))
            onResult(true, null)
        }
    }

    fun disableDynamicPricing(listingId: String) {
        withAccount { repository ->
            val listing = parkingListings.value.find { it.id == listingId } ?: return@withAccount
            val platform = platformService
            if (platform != null && _isOnline.value && !_isUsingMockBackend.value) {
                runCatching {
                    withContext(Dispatchers.IO) {
                        platform.updateListing(
                            listingId,
                            UpdateListingRequest(
                                rate_minor = kotlin.math.round(listing.originalRate * 100.0).toLong(),
                                ai_enabled = false
                            )
                        )
                    }
                }
            }
            repository.updateListing(listing.copy(ratePerHour = listing.originalRate, isAiPricingEnabled = false))
        }
    }

    // --- Gemini Chat Actions ---
    fun clearChat() {
        chatJob?.cancel()
        _isChatLoading.value = false
        val name = userProfile.value?.name?.takeIf { it.isNotBlank() } ?: "there"
        _chatMessages.value = listOf(
            ChatMessage("Hi $name! I am your OPACLY AI Assistant. How can I help you discover, book, or manage parking slots today?", false)
        )
    }

    fun askGemini(prompt: String, mode: String = "low_latency") {
        if (activeRepository == null || prompt.isBlank() || _isChatLoading.value) return

        val trimmedPrompt = prompt.trim()
        val userMsg = ChatMessage(trimmedPrompt, true)
        _chatMessages.value = _chatMessages.value + userMsg
        _isChatLoading.value = true
        val name = userProfile.value?.name?.takeIf { it.isNotBlank() } ?: "Driver"

        chatJob?.cancel()
        chatJob = sessionScope.launch {
            try {
                val systemInstruction = """
                    You are the OPACLY assistant for smart parking in India.
                    Help drivers, parking operators, and administrators with booking discovery, OTP-verified entry and exit, escrow-protected payments, and wallet balances.
                    Keep replies clear, direct, and helpful.
                    Address $name directly.
                """.trimIndent()

                val reply = chat(trimmedPrompt, systemInstruction, mode)
                ensureActive()

                val assistantMsg = ChatMessage(reply, false)
                _chatMessages.value = _chatMessages.value + assistantMsg
            } finally {
                _isChatLoading.value = false
            }
        }
    }
}

private suspend fun requestPlatformChat(
    application: Application,
    prompt: String,
    instruction: String,
    mode: String
): String {
    val platformApi = try {
        RetrofitClient.getPlatformApi(application)
    } catch (_: Exception) {
        null
    }
    return GeminiService.chat(
        mode = mode,
        prompt = prompt,
        systemInstruction = instruction,
        platformApi = platformApi
    ).message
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

private fun String?.isLoginToken() = !isNullOrBlank() && !startsWith("mock_")

internal suspend fun Response<TokenResponse>.authenticatedProfile(
    saveSession: suspend (String, UserProfile) -> Unit
): UserProfile? {
    val login = body() ?: return null
    if (!isSuccessful || !login.access_token.isLoginToken() || login.email.isBlank() ||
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

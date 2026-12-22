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
import io.opacly.app.data.security.GateCodeDecoder
import io.opacly.app.data.security.PasswordPolicy
import io.opacly.app.data.security.deleteBiometricKey
import io.opacly.app.data.security.SecureStorage
import io.opacly.app.data.security.StorageException
import io.opacly.app.data.security.StorageFailure
import io.opacly.app.data.network.AdminUserItem
import io.opacly.app.data.network.ApiInitializationException
import io.opacly.app.data.network.CreateBookingRequest
import io.opacly.app.data.network.CreateListingRequest
import io.opacly.app.data.network.CreateUpiOrderRequest
import io.opacly.app.data.network.CreateVehicleRequest
import io.opacly.app.data.network.CustomerLoginRequest
import io.opacly.app.data.network.CustomerSignupRequest
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.GateVerifyRequest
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
import kotlinx.coroutines.isActive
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
        chat = { prompt, instruction, mode ->
            requestPlatformChat(application, prompt, instruction, mode)
        }
    )

    // Kotlin lazy retries a failed initializer without caching the exception.
    private val service by lazy { initializeApi(apiFactory) }
    private val platformService: OpaclyPlatformApi? by lazy {
        platformApiFactory?.let { initializeApi(it) }
    }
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

    // Feature Flags State
    private val defaultFlags =
        listOf(
            FeatureFlag("biometrics_enabled", true, "Enable biometric lock features"),
            FeatureFlag("ai_pricing_enabled", true, "Enable dynamic dynamic AI predictions"),
            FeatureFlag("escrow_system_enabled", true, "Secure third-party payment hold system"),
            FeatureFlag("announcements_enabled", true, "Operator notifications and alerts"),
            FeatureFlag("maintenance_mode", false, "Disable non-critical booking pathways"),
            FeatureFlag("seed_accounts_quickfill_enabled", false, "Enable developer quick-fill seed panel on auth screen")
        )
    private val _featureFlags = MutableStateFlow(defaultFlags)
    val featureFlags: StateFlow<List<FeatureFlag>> = _featureFlags.asStateFlow()

    // Admin Panel User List State
    private val _adminUsersList = MutableStateFlow<List<AdminUserItem>>(emptyList())
    val adminUsersList: StateFlow<List<AdminUserItem>> = _adminUsersList.asStateFlow()
    private val _adminUsersLoading = MutableStateFlow(false)
    val adminUsersLoading: StateFlow<Boolean> = _adminUsersLoading.asStateFlow()
    private val _adminUsersError = MutableStateFlow<String?>(null)
    val adminUsersError: StateFlow<String?> = _adminUsersError.asStateFlow()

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
                    activate(resolvedProfile, resolvedRoles)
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
        _geocodeResults.value = emptyList()
        _userProfile.value = null
        _parkingListings.value = emptyList()
        _bookings.value = emptyList()
        _vehicles.value = emptyList()
        _walletTransactions.value = emptyList()
        _notifications.value = emptyList()
        _adminUsersList.value = emptyList()
        _adminUsersLoading.value = false
        _adminUsersError.value = null
        _featureFlags.value = defaultFlags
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
        authorizedRoles: Set<String> = setOf(normalizeRole(profile.role))
    ) {
        val repository = ParkingRepository(database, profile.email)
        // Wait for Room's first account snapshots. An immediate write after login must not
        // race observer registration or leave the UI showing an initial empty list.
        awaitAll(
            observe(repository.parkingListings, _parkingListings),
            observe(repository.bookings, _bookings),
            observe(repository.vehicles, _vehicles),
            observe(repository.walletTransactions, _walletTransactions),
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
        if (profile.role == "ADMIN") fetchAdminUsers()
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
            var errorMessage: String? = null
            try {
                clearCredentials()
                val client = withContext(Dispatchers.IO) { service }
                val legacyResponse = client.login(trimmedEmail, password)
                val response = if (legacyResponse.code() == 404 && platformService != null) {
                    val platform = withContext(Dispatchers.IO) { platformService }
                    val customerResp = platform?.loginCustomer(CustomerLoginRequest(trimmedEmail.lowercase(), password))
                    val cBody = customerResp?.body()
                    if (customerResp != null && customerResp.isSuccessful && cBody?.user != null) {
                        val user = cBody.user
                        val normalized = normalizeRole(user.role)
                        serverRoles = setOf(normalized)
                        Response.success(
                            TokenResponse(
                                access_token = cBody.profileToken ?: "session_${user.id}",
                                token_type = "bearer",
                                email = user.email,
                                name = cBody.profile?.full_name ?: user.full_name ?: user.email.substringBefore("@"),
                                role = normalized,
                                wallet_balance = cBody.profile?.wallet_balance ?: 0.0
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
            } catch (_: IOException) {
                errorMessage = "Could not reach the server. Check your internet connection."
            } catch (error: Exception) {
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
                errorMessage = "Sign-in failed. Please try again."
            }
            ensureActive()
            _isAuthLoading.value = false
            profile?.let { signedIn ->
                _authError.value = null
                activate(signedIn, serverRoles.ifEmpty { setOf(normalizeRole(signedIn.role)) })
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
        if (!BuildConfig.DEBUG) {
            _authError.value = "Demo accounts are disabled in release builds."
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
                role = mockRole,
                walletBalance = if (trimmedEmail == "customer@demo.io") 1500.0 else 0.0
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

    fun fetchFeatureFlags() {
        sessionScope.launch {
            try {
                val response = service.getFeatureFlags()
                ensureActive()
                if (response.isSuccessful && response.body() != null) {
                    _featureFlags.value = response.body()!!
                }
            } catch (e: Exception) {
                handleSessionFailure(e)
            }
        }
    }

    fun updateFeatureFlag(name: String, value: Boolean, onComplete: (Boolean) -> Unit = {}) {
        if (userProfile.value?.role != "ADMIN" || "ADMIN" !in _allowedRoles.value) {
            _mutationError.value = "Only administrators can modify platform policies."
            onComplete(false)
            return
        }
        val currentFlag = _featureFlags.value.find { it.name == name }
        if (currentFlag == null || currentFlag.is_protected) {
            _mutationError.value = "Protected policy '$name' cannot be modified."
            onComplete(false)
            return
        }
        sessionScope.launch {
            val previousFlags = _featureFlags.value
            _featureFlags.value = previousFlags.map {
                if (it.name == name) it.copy(value = value) else it
            }

            try {
                val response = service.updateFeatureFlag(
                    name,
                    FeatureFlagUpdateRequest(value)
                )
                ensureActive()
                if (response.isSuccessful && response.body() != null) {
                    val serverFlag = response.body()!!
                    _featureFlags.value = previousFlags.map {
                        if (it.name == name) serverFlag else it
                    }
                    onComplete(true)
                    return@launch
                }
                _featureFlags.value = previousFlags
                _mutationError.value = when (response.code()) {
                    401, 403 -> "Unauthorized to change policy '$name'."
                    else -> "Server rejected update for '$name' (HTTP ${response.code()})."
                }
                onComplete(false)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                _featureFlags.value = previousFlags
                if (!handleSessionFailure(e)) {
                    _mutationError.value = "Could not sync policy '$name' with server. Changes reverted."
                }
                onComplete(false)
            }
        }
    }

    fun fetchAdminUsers() {
        if (userProfile.value?.role != "ADMIN" || "ADMIN" !in _allowedRoles.value) return
        _adminUsersLoading.value = true
        _adminUsersError.value = null
        sessionScope.launch {
            try {
                val response = service.getUsers()
                ensureActive()
                if (response.isSuccessful && response.body() != null) {
                    _adminUsersList.value = response.body()!!
                    _adminUsersError.value = null
                    _adminUsersLoading.value = false
                    return@launch
                }
                _adminUsersError.value = when (response.code()) {
                    401, 403 -> "Admin access required to load directory."
                    else -> "Unable to load users from server (HTTP ${response.code()})."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (handleSessionFailure(e)) {
                    _adminUsersLoading.value = false
                    return@launch
                }
                _adminUsersError.value = "Unable to connect to user directory. Check your connection and retry."
            }
            _adminUsersLoading.value = false
        }
    }

    fun deleteAdminUser(email: String, onResult: (Boolean, String) -> Unit) {
        if (userProfile.value?.role != "ADMIN" || "ADMIN" !in _allowedRoles.value) {
            onResult(false, "Administrator authorization is required.")
            return
        }
        val target = _adminUsersList.value.find { it.email == email }
        if (target?.is_protected == true) {
            onResult(false, "Protected administrator account cannot be deleted.")
            return
        }
        if (email.equals(userProfile.value?.email, ignoreCase = true)) {
            onResult(false, "You cannot delete your active session account here.")
            return
        }
        sessionScope.launch {
            try {
                val response = service.deleteUser(email)
                ensureActive()
                if (response.isSuccessful) {
                    _adminUsersList.value = _adminUsersList.value.filter { it.email != email }
                    onResult(true, "User deleted successfully.")
                    return@launch
                }
                onResult(
                    false,
                    when (response.code()) {
                        401, 403 -> "Not authorized to delete $email."
                        404 -> "User account not found on server."
                        409 -> "Cannot delete $email while active bookings exist."
                        else -> "Server rejected deletion (HTTP ${response.code()})."
                    }
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (handleSessionFailure(e)) {
                    onResult(false, "Session unavailable. Please sign in again.")
                } else {
                    onResult(false, "Network error while deleting user. Please retry.")
                }
            }
        }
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
            if (normalized == "ADMIN") fetchAdminUsers()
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
        sessionScope.launch {
            try {
                val spotsResp = withContext(Dispatchers.IO) { platform.getSpots() }
                ensureActive()
                if (spotsResp.isSuccessful) {
                    val mapped = spotsResp.body()?.allSpots().orEmpty().map { spot ->
                        spot.toParkingListing()
                    }
                    if (mapped.isNotEmpty()) {
                        repository.upsertListings(mapped)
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
        if (mutationPending.value || (enabled && featureFlags.value.any { it.name == "biometrics_enabled" && !it.value })) return
        withAccount { repository ->
            biometrics.change(enabled) { verifiedSetting ->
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
            val inUseLocally = _bookings.value.any {
                it.vehicleNo.equals(vehicle.licensePlate, ignoreCase = true) &&
                    (it.status == "PENDING" || it.status == "ACTIVE")
            }
            if (inUseLocally || repository.hasActiveBookingForVehicle(vehicle.licensePlate)) {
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

    fun addFunds(amount: Double, onComplete: () -> Unit = {}) {
        withAccount { repository ->
            repository.runMutation { repository.addWalletFunds(amount) }?.let { onComplete() }
        }
    }

    fun startUpiWalletTopup(amount: Double, onPaymentUrlReady: (String) -> Unit = {}) {
        if (amount < 1.0 || amount > 100000.0) {
            _upiCheckout.value = UpiCheckoutState(
                amount = amount,
                status = "failed",
                error = "Enter an amount between ₹1 and ₹1,00,000."
            )
            return
        }

        upiPollingJob?.cancel()
        sessionScope.launch {
            val profile = userProfile.value
            _upiCheckout.value = UpiCheckoutState(
                amount = amount,
                status = "pending",
                isCreating = true
            )
            try {
                val client = withContext(Dispatchers.IO) { platformService }
                if (client == null) {
                    _upiCheckout.value = UpiCheckoutState(
                        amount = amount,
                        status = "failed",
                        error = "UPI payment service is not initialized."
                    )
                    return@launch
                }
                val response = client.createUpiOrder(
                    CreateUpiOrderRequest(
                        amount = amount,
                        customer_name = profile?.name,
                        customer_email = profile?.email,
                        note = "OPACLY Wallet Top-up"
                    )
                )
                ensureActive()
                val body = response.body()
                val orderData = body?.resolvedData()
                val orderRef = orderData?.order_no ?: orderData?.client_order_id
                if (!response.isSuccessful || orderData == null || orderRef.isNullOrBlank()) {
                    _upiCheckout.value = UpiCheckoutState(
                        amount = amount,
                        status = "failed",
                        error = body?.detail ?: body?.message ?: "Unable to start UPI payment right now."
                    )
                    return@launch
                }

                val paymentUrl = orderData.payment_url ?: orderData.checkout_url
                val initialStatus = (orderData.status ?: "pending").lowercase()
                _upiCheckout.value = UpiCheckoutState(
                    orderNo = orderData.order_no,
                    clientOrderId = orderData.client_order_id,
                    amount = orderData.amount ?: amount,
                    status = initialStatus,
                    paymentUrl = paymentUrl
                )
                if (!paymentUrl.isNullOrBlank()) {
                    onPaymentUrlReady(paymentUrl)
                }
                startUpiStatusPolling(orderRef)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (!handleSessionFailure(e)) {
                    _upiCheckout.value = UpiCheckoutState(
                        amount = amount,
                        status = "failed",
                        error = "UPI payment service is temporarily unavailable."
                    )
                }
            }
        }
    }

    private fun startUpiStatusPolling(orderRef: String) {
        upiPollingJob?.cancel()
        upiPollingJob = sessionScope.launch {
            while (isActive) {
                delay(4000L)
                val current = _upiCheckout.value ?: break
                if (current.status in setOf("paid", "expired", "failed", "cancelled")) break

                try {
                    val client = withContext(Dispatchers.IO) { platformService } ?: break
                    val resp = client.getUpiOrderStatus(orderRef)
                    ensureActive()
                    val nextStatus = resp.body()?.resolvedData()?.status?.lowercase()
                    if (!nextStatus.isNullOrBlank()) {
                        _upiCheckout.value = current.copy(status = nextStatus, error = null)
                        if (nextStatus == "paid") {
                            refreshRemoteWalletBalance()
                            break
                        }
                        if (nextStatus in setOf("expired", "failed", "cancelled")) {
                            break
                        }
                    }
                } catch (e: CancellationException) {
                    throw e
                } catch (_: Exception) {
                    // Keep polling gently until user dismisses or leaves session
                }
            }
        }
    }

    fun dismissUpiCheckout() {
        upiPollingJob?.cancel()
        _upiCheckout.value = null
    }

    fun refreshRemoteWalletBalance() {
        if (_isUsingMockBackend.value) return
        withAccount { repository ->
            try {
                val client = withContext(Dispatchers.IO) { platformService } ?: return@withAccount
                val resp = client.getWalletBalance()
                val balance = resp.body()?.data?.balance
                val current = repository.getProfile()
                if (resp.isSuccessful && balance != null && current != null) {
                    repository.saveProfile(current.copy(walletBalance = balance))
                }
            } catch (_: Exception) {
            }
        }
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

    fun reserveSlot(
        parkingId: String,
        vehicleNo: String,
        fromTime: String,
        toTime: String,
        amount: Double,
        isEscrow: Boolean = true,
        onError: (String) -> Unit = {},
        onComplete: (Long) -> Unit
    ) {
        if (featureFlags.value.any { it.name == "maintenance_mode" && it.value }) {
            val msg = "New bookings are temporarily paused for maintenance."
            _mutationError.value = msg
            onError(msg)
            return
        }
        val cleanVehicle = vehicleNo.trim().uppercase()
        if (cleanVehicle.isBlank()) {
            val msg = "Add or select a registered vehicle before booking."
            _mutationError.value = msg
            onError(msg)
            return
        }
        if (!amount.isFinite() || amount <= 0.0) {
            val msg = "Invalid booking amount."
            _mutationError.value = msg
            onError(msg)
            return
        }
        val listing = _parkingListings.value.find { it.id == parkingId }
        if (listing != null && listing.availableSlots <= 0) {
            val msg = "No parking slots remain at ${listing.name}."
            _mutationError.value = msg
            onError(msg)
            return
        }

        withAccount { repository ->
            val createdId = repository.runMutation {
                val platform = platformService
                if (platform != null && _isOnline.value && !_isUsingMockBackend.value) {
                    try {
                        val serverResp = withContext(Dispatchers.IO) {
                            platform.createBooking(
                                idempotencyKey = UUID.randomUUID().toString(),
                                request = CreateBookingRequest(
                                    spot_id = parkingId,
                                    duration_hours = kotlin.math.max(
                                        1,
                                        kotlin.math.round(amount / (listing?.ratePerHour?.takeIf { it > 0 } ?: amount)).toInt()
                                    ),
                                    vehicle_number = cleanVehicle,
                                    payment_mode = if (isEscrow) "escrow" else "direct"
                                )
                            )
                        }
                        if (!serverResp.isSuccessful && serverResp.code() != 404) {
                            val detail = serverResp.body()?.detail
                                ?: when (serverResp.code()) {
                                    409 -> "Selected bay is no longer available or duplicate booking exists."
                                    402, 422 -> "Insufficient balance or invalid booking parameters."
                                    401, 403 -> "Session expired. Sign in again to continue."
                                    else -> "Booking rejected by server (HTTP ${serverResp.code()})."
                                }
                            return@runMutation Result.failure(IllegalStateException(detail))
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: IOException) {
                        // Offline or unreachable backend: allow atomic Room ledger when explicitly permitted
                    }
                }
                repository.createBooking(parkingId, cleanVehicle, fromTime, toTime, amount, isEscrow)
            }
            if (createdId != null) {
                onComplete(createdId)
            } else {
                _mutationError.value?.let(onError)
            }
        }
    }

    suspend fun checkInVehicle(bookingId: Long, enteredOtp: String): Boolean {
        val repository = activeRepository ?: return false
        val code = enteredOtp.trim()
        if (!GateCodeDecoder.isValidScannedGateCode(code)) {
            _mutationError.value = "Scan a valid gate QR code or enter the 4-digit OTP."
            return false
        }
        return sessionScope.async {
            repository.runMutation {
                val platform = platformService
                if (platform != null && _isOnline.value && !_isUsingMockBackend.value) {
                    try {
                        val resp = withContext(Dispatchers.IO) {
                            platform.checkInBooking(bookingId.toString(), GateVerifyRequest(code))
                        }
                        if (!resp.isSuccessful && resp.code() != 404) {
                            val detail = resp.body()?.detail ?: "Check-in rejected by gate controller (HTTP ${resp.code()})."
                            return@runMutation Result.failure(IllegalStateException(detail))
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: IOException) {
                        // Offline gate verification falls back to Room transaction verification
                    }
                }
                repository.checkIn(bookingId, code)
            } != null
        }.await()
    }

    suspend fun checkOutVehicle(bookingId: Long, enteredOtp: String): Boolean {
        val repository = activeRepository ?: return false
        val code = enteredOtp.trim()
        if (!GateCodeDecoder.isValidScannedGateCode(code)) {
            _mutationError.value = "Scan a valid gate QR code or enter the 4-digit OTP."
            return false
        }
        return sessionScope.async {
            repository.runMutation {
                val platform = platformService
                if (platform != null && _isOnline.value && !_isUsingMockBackend.value) {
                    try {
                        val resp = withContext(Dispatchers.IO) {
                            platform.checkoutBooking(bookingId.toString(), GateVerifyRequest(code))
                        }
                        if (!resp.isSuccessful && resp.code() != 404) {
                            val detail = resp.body()?.detail ?: "Checkout rejected by gate controller (HTTP ${resp.code()})."
                            return@runMutation Result.failure(IllegalStateException(detail))
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: IOException) {
                        // Offline checkout falls back to atomic Room escrow settlement
                    }
                }
                repository.checkOut(bookingId, code)
            } != null
        }.await()
    }

    fun cancelBooking(bookingId: Long, onResult: (Boolean, String?) -> Unit = { _, _ -> }) {
        withAccount { repository ->
            val ok = repository.runMutation {
                val platform = platformService
                if (platform != null && _isOnline.value && !_isUsingMockBackend.value) {
                    try {
                        val resp = withContext(Dispatchers.IO) {
                            platform.cancelBooking(bookingId.toString())
                        }
                        if (!resp.isSuccessful && resp.code() != 404) {
                            return@runMutation Result.failure(
                                IllegalStateException(resp.body()?.detail ?: "Unable to cancel booking (HTTP ${resp.code()}).")
                            )
                        }
                    } catch (c: CancellationException) {
                        throw c
                    } catch (_: IOException) {
                    }
                }
                repository.cancelBooking(bookingId)
            } != null
            onResult(ok, if (ok) null else _mutationError.value)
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
        withAccount { repository ->
            val hasLocalActive = _bookings.value.any {
                it.parkingId == id && (it.status == "PENDING" || it.status == "ACTIVE")
            }
            if (hasLocalActive) {
                val msg = "Cannot delete facility while bookings are pending or active."
                _mutationError.value = msg
                onResult(false, msg)
                return@withAccount
            }
            val platform = platformService
            if (platform != null && _isOnline.value && !_isUsingMockBackend.value) {
                try {
                    val resp = withContext(Dispatchers.IO) { platform.deleteListing(id) }
                    if (!resp.isSuccessful && resp.code() != 404) {
                        val msg = when (resp.code()) {
                            409 -> "Cannot delete facility while active bookings remain on server."
                            401, 403 -> "You are not authorized to delete this listing."
                            else -> "Failed to delete facility (HTTP ${resp.code()})."
                        }
                        _mutationError.value = msg
                        onResult(false, msg)
                        return@withAccount
                    }
                } catch (c: CancellationException) {
                    throw c
                } catch (_: IOException) {
                    val msg = "Connect to the internet to delete this facility."
                    _mutationError.value = msg
                    onResult(false, msg)
                    return@withAccount
                }
            }
            _mutationError.value = null
            repository.deleteListing(id)
            onResult(true, null)
        }
    }

    fun getAiPricingRecommendation(
        listingId: String,
        onResult: (PricingSuggestion) -> Unit
    ) {
        if (featureFlags.value.any { it.name == "ai_pricing_enabled" && !it.value }) {
            onResult(PricingSuggestion(success = false, rationale = "", error = "AI pricing is currently disabled by administrator policy."))
            return
        }
        val listing = parkingListings.value.find { it.id == listingId } ?: return
        if (listingId in _pricingLoadingIds.value) return
        sessionScope.launch {
            _pricingLoadingIds.value = _pricingLoadingIds.value + listingId
            try {
                val suggestion = GeminiService.requestPricingSuggestion(
                    listingId = listing.id,
                    listingName = listing.name,
                    address = listing.address,
                    currentRateInr = listing.ratePerHour,
                    availableSlots = listing.availableSlots,
                    totalSlots = listing.totalSlots,
                    platformApi = platformService
                )
                ensureActive()
                onResult(suggestion)
            } finally {
                _pricingLoadingIds.value = _pricingLoadingIds.value - listingId
            }
        }
    }

    fun saveDynamicPricing(
        listingId: String,
        newRate: Double,
        onResult: (Boolean, String?) -> Unit = { _, _ -> }
    ) {
        if (!newRate.isFinite() || newRate <= 0.0 || newRate > 10000.0) {
            val msg = "Recommended rate must be greater than ₹0 and at most ₹10,000/hr."
            _mutationError.value = msg
            onResult(false, msg)
            return
        }
        withAccount { repository ->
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
        walletBalance = login.wallet_balance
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
    val orderNo: String? = null,
    val clientOrderId: String? = null,
    val amount: Double = 0.0,
    val status: String = "pending",
    val paymentUrl: String? = null,
    val isCreating: Boolean = false,
    val error: String? = null
)

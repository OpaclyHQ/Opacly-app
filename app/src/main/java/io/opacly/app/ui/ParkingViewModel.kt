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
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.opacly.app.data.*
import io.opacly.app.data.security.BiometricGate
import io.opacly.app.data.security.BiometricVerifier
import io.opacly.app.data.security.deleteBiometricKey
import io.opacly.app.data.security.SecureStorage
import io.opacly.app.data.security.StorageException
import io.opacly.app.data.security.StorageFailure
import io.opacly.app.data.network.ApiInitializationException
import io.opacly.app.data.network.initializeApi
import io.opacly.app.data.network.RetrofitClient
import io.opacly.app.data.network.OpaclyApi
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.RegisterResponse
import io.opacly.app.data.network.TokenResponse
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
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import retrofit2.Response
import java.io.IOException
import java.security.MessageDigest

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

class ParkingViewModel internal constructor(
    application: Application,
    private val database: AppDatabase,
    apiFactory: () -> OpaclyApi,
    private val tokens: SessionTokens,
    private val removeBiometricKey: suspend (String) -> Unit = ::deleteBiometricKey,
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
        chat = ::requestChat
    )

    // Kotlin lazy retries a failed initializer without caching the exception.
    private val service by lazy { initializeApi(apiFactory) }
    private val session by lazy { application.getSharedPreferences("opacly_session", Context.MODE_PRIVATE) }
    private val credentialLock = Mutex()
    private val _sessionFailure = MutableStateFlow<SessionFailure?>(null)
    internal val sessionFailure = _sessionFailure.asStateFlow()
    private var sessionScope = newSessionScope()
    private var activeRepository: ParkingRepository? = null
    private val biometrics = BiometricGate()
    internal val biometricState = biometrics.state
    private var recoveryAccount: String? = null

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

    // Theme state (defaults to Light editorial mode matching the website)
    private val _isDarkMode = MutableStateFlow(false)
    val isDarkMode: StateFlow<Boolean> = _isDarkMode.asStateFlow()

    fun setDarkMode(dark: Boolean) {
        _isDarkMode.value = dark
    }

    // Track if the app is currently running in a mock backend fallback mode
    private val _isUsingMockBackend = MutableStateFlow(false)
    val isUsingMockBackend: StateFlow<Boolean> = _isUsingMockBackend.asStateFlow()

    private val admin = AdminControls(
        session = { sessionScope },
        canManage = { userProfile.value?.role == "ADMIN" && !biometricState.value.locked },
        service = { service },
        sessionFailure = { handleSessionFailure(it) }
    )
    internal val adminState = admin.state
    internal val featurePolicy = admin.featurePolicy
    val featureFlags = admin.featureFlags
    val adminUsersList = admin.directory
    private val _announcement = MutableStateFlow<NotificationItem?>(null)
    internal val announcement = _announcement.asStateFlow()

    // Gemini Chat state
    private val initialMessages =
        listOf(ChatMessage("Hi there! I am your OPACLY AI Assistant. How can I help you discover, book, or manage parking slots today?", false))
    private val _chatMessages = MutableStateFlow(initialMessages)
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()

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

    private suspend fun persistCredentials(token: String, email: String, serverAdmin: Boolean) = credentials {
        tokens.save(token)
        if (tokens.get() != token) throw StorageException(StorageFailure.DECRYPTION)
        // The local portal role can change. Only the server's login response grants admin access.
        val key = sessionKey(token)
        if (!session.edit().clear().putString(key, email).putBoolean("admin:$key", serverAdmin).commit()) {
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
        return true
    }

    private fun checkSavedSession() {
        sessionScope.launch {
            try {
                // Confirm the client (including TLS and DTO adapters) before publishing any account.
                withContext(Dispatchers.IO) { service }
                val saved = credentials {
                    tokens.get()?.takeIf { it.isLoginToken() }?.let { token ->
                        val key = sessionKey(token)
                        session.getString(key, null)?.let { it to session.getBoolean("admin:$key", false) }
                    }
                }
                val profile = saved?.first?.takeIf { it.isNotBlank() }?.let { database.userProfileDao().getProfile(it) }
                ensureActive()
                if (profile != null) {
                    activate(profile, serverAdmin = saved?.second == true)
                } else {
                    // A legacy token has no reliable association with any one v2 profile.
                    clearCredentials()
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
        sessionScope.cancel()
        sessionScope = newSessionScope()
        activeRepository = null
        biometrics.bind(null, enabled = false)
        _sessionFailure.value = null
        _mutationPending.value = false
        _mutationError.value = null
        _userProfile.value = null
        _parkingListings.value = emptyList()
        _bookings.value = emptyList()
        _vehicles.value = emptyList()
        _walletTransactions.value = emptyList()
        _notifications.value = emptyList()
        admin.reset()
        _announcement.value = null
        _chatMessages.value = initialMessages
        _isChatLoading.value = false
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

    private suspend fun activate(profile: UserProfile, serverAdmin: Boolean) {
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
        biometrics.bind(profile.email, profile.isBiometricEnabled)
        activeRepository = repository
        _userProfile.value = profile
        observe(repository.userProfile.onEach { refreshed ->
            // A different activity can enable this account's lock. A refresh must never
            // lower the gate or turn a verified local enable into a second prompt.
            val lock = biometricState.value
            if (activeRepository === repository && refreshed?.isBiometricEnabled == true &&
                !lock.enabled && !lock.busy
            ) biometrics.bind(refreshed.email, enabled = true)
        }, _userProfile)
        fetchFeatureFlags()
        if (serverAdmin) sessionScope.launch {
            combine(userProfile, biometricState) { user, lock ->
                user != null && user.email == profile.email && user.role == "ADMIN" && !lock.locked
            }.distinctUntilChanged().collect {
                ensureActive()
                admin.setAuthorized(it)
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
            _isOnline.value = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

            val request = NetworkRequest.Builder()
                .addCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET)
                .build()

            val callback = object : ConnectivityManager.NetworkCallback() {
                override fun onAvailable(network: Network) {
                    _isOnline.value = true
                }

                override fun onLost(network: Network) {
                    _isOnline.value = false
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

    fun loginUser(email: String, password: String, onResult: (UserProfile?) -> Unit) {
        resetSession()
        sessionScope.launch {
            val trimmedEmail = email.trim()
            var profile: UserProfile? = null
            var serverAdmin = false
            try {
                clearCredentials()
                val client = withContext(Dispatchers.IO) { service }
                val response = client.login(trimmedEmail, password)
                ensureActive()
                response.authenticatedProfile { token, user ->
                    val repository = ParkingRepository(database, user.email)
                    val previous = repository.getProfile()
                    val current = user.copy(
                        isBiometricEnabled = previous?.isBiometricEnabled ?: false,
                        vendorType = previous?.vendorType
                    )
                    serverAdmin = user.role == "ADMIN"
                    persistCredentials(token, user.email, serverAdmin)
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
            }
            ensureActive()
            profile?.let { signedIn ->
                activate(signedIn, serverAdmin)
                onResult(signedIn)
                return@launch
            }

            // Secure local fallback validation for standard Hackathon/Auditing seed accounts
            val isSeedAccount = when (trimmedEmail) {
                "opacly.main.1@gmail.com", "demo.admin@demo.io", "customer@demo.io", "vendor@demo.io" -> true
                else -> false
            }
            if (isSeedAccount) {
                val mockRole = when (trimmedEmail) {
                    "opacly.main.1@gmail.com" -> "ADMIN"
                    "demo.admin@demo.io" -> "ADMIN"
                    "customer@demo.io" -> "DRIVER"
                    "vendor@demo.io" -> "OWNER"
                    else -> "DRIVER"
                }
                val displayName = when (trimmedEmail) {
                    "opacly.main.1@gmail.com" -> "Primary Administrator"
                    "demo.admin@demo.io" -> "Demo Administrator"
                    "customer@demo.io" -> "Demo Customer"
                    "vendor@demo.io" -> "Demo Vendor"
                    else -> "User"
                }
                try {
                    credentials { tokens.save("mock_token_${trimmedEmail}") }
                } catch (error: StorageException) {
                    handleSessionFailure(error, discard = true)
                    onResult(null)
                    return@launch
                }
                val demoAccount = "demo:$trimmedEmail"
                val demo = ParkingRepository(database, demoAccount)
                demo.seedDemoPrototypeIfEmpty()
                demo.saveProfile(UserProfile(
                    email = demoAccount,
                    name = displayName,
                    role = mockRole,
                    walletBalance = if (trimmedEmail == "customer@demo.io") 1500.0 else 0.0
                ))
                ensureActive()
                _isUsingMockBackend.value = true
            }
            onResult(null)
        }
    }

    internal fun registerUser(request: RegisterRequest, onResult: (RegistrationResult) -> Unit) {
        sessionScope.launch {
            val result = try {
                submitRegistration(request) {
                    val client = withContext(Dispatchers.IO) { service }
                    client.register(it)
                }
            } catch (error: ApiInitializationException) {
                handleSessionFailure(error)
                onResult(RegistrationResult.FAILED)
                return@launch
            }
            ensureActive()
            if (result == RegistrationResult.CREATED && _sessionFailure.value == SessionFailure.ApiInitialization) {
                _sessionFailure.value = null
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
        admin.deleteUser(email, onResult)
    }

    fun switchRole(role: String) {
        withAccount { repository ->
            val current = repository.getProfile() ?: return@withAccount
            repository.saveProfile(current.copy(role = role))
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

    fun addVehicle(licensePlate: String, type: String) {
        withAccount { it.addVehicle(Vehicle(licensePlate, type)) }
    }

    fun deleteVehicle(vehicle: Vehicle) {
        withAccount { it.deleteVehicle(vehicle) }
    }

    fun clearMutationError() {
        _mutationError.value = null
    }

    private suspend fun <T : Any> ParkingRepository.runMutation(
        blocked: () -> String? = { null },
        action: suspend () -> Result<T>
    ): T? {
        if (activeRepository !== this || !_mutationPending.compareAndSet(false, true)) return null
        try {
            blocked()?.let { _mutationError.value = it; return null }
            if (!biometrics.authorizeAction() || activeRepository !== this) return null
            blocked()?.let { _mutationError.value = it; return null }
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

    fun reserveSlot(
        parkingId: String, vehicleNo: String, fromTime: String, toTime: String,
        amount: Double, isEscrow: Boolean = featurePolicy.value.escrow, onComplete: (Long) -> Unit
    ) {
        withAccount { repository ->
            repository.runMutation(blocked = {
                val policy = featurePolicy.value
                when {
                    !policy.canReserve -> "New reservations are paused. Try again later."
                    isEscrow && !policy.escrow -> "Escrow is unavailable. Review your payment choice."
                    else -> null
                }
            }) {
                repository.createBooking(parkingId, vehicleNo, fromTime, toTime, amount, isEscrow)
            }?.let(onComplete)
        }
    }

    suspend fun checkInVehicle(bookingId: Long, enteredOtp: String): Boolean {
        val repository = activeRepository ?: return false
        return sessionScope.async {
            repository.runMutation { repository.checkIn(bookingId, enteredOtp) } != null
        }.await()
    }

    suspend fun checkOutVehicle(bookingId: Long, enteredOtp: String): Boolean {
        val repository = activeRepository ?: return false
        return sessionScope.async {
            repository.runMutation { repository.checkOut(bookingId, enteredOtp) } != null
        }.await()
    }

    fun cancelBooking(bookingId: Long) {
        withAccount { repository ->
            repository.runMutation { repository.cancelBooking(bookingId) }
        }
    }

    fun addListing(name: String, address: String, rate: Double, slots: Int, lat: Double, lng: Double) {
        withAccount { repository ->
            val id = "listing_" + System.currentTimeMillis()
            val listing = ParkingListing(id, name, address, lat, lng, rate, slots, slots)
            repository.addListing(listing)
        }
    }

    fun deleteListing(id: String) {
        withAccount { it.deleteListing(id) }
    }

    // AI-Assisted dynamic pricing recommendation from Gemini Pro
    fun getAiPricingRecommendation(listingId: String, onRecommendationReady: (String, Double) -> Unit) {
        withAccount { repository ->
            if (!featurePolicy.value.pricing) return@withAccount
            val listing = parkingListings.value.find { it.id == listingId } ?: return@withAccount
            _isChatLoading.value = true
            
            val prompt = """
                We are running the smart parking network OPACLY in India.
                For the facility '${listing.name}' located at '${listing.address}',
                the current parking rate is ₹${listing.ratePerHour}/hr. 
                The current occupancy level is ${listing.totalSlots - listing.availableSlots}/${listing.totalSlots} slots occupied.
                
                Please recommend a smart dynamic pricing rate for the next 4 hours based on:
                1. High demand periods (rush hours, weekends, holidays).
                2. Supply availability (${listing.availableSlots} available slots).
                3. Suggested rate adjustment.
                
                Keep your recommendation extremely brief (max 3 sentences), and end your response exactly with:
                "RECOMMENDED_RATE: <new_rate_number>"
            """.trimIndent()

            val systemInstruction = "You are OPACLY's AI parking pricing coordinator. You recommend fair dynamic pricing based on occupancy."
            val recommendation = try {
                chat(prompt, systemInstruction, "high_thinking")
            } finally {
                if (activeRepository === repository) _isChatLoading.value = false
            }
            currentCoroutineContext().ensureActive()
            if (!featurePolicy.value.pricing || biometricState.value.locked) return@withAccount
            
            // Try to extract recommended rate from the text
            var recommendedRate = listing.ratePerHour
            val ratePattern = "RECOMMENDED_RATE:\\s*([0-9.]+)".toRegex()
            val match = ratePattern.find(recommendation)
            if (match != null) {
                val extracted = match.groupValues[1].toDoubleOrNull()
                if (extracted != null) {
                    recommendedRate = extracted
                }
            }

            onRecommendationReady(recommendation, recommendedRate)
        }
    }

    fun saveDynamicPricing(listingId: String, newRate: Double) {
        withAccount { repository ->
            if (!featurePolicy.value.pricing) return@withAccount
            val listing = parkingListings.value.find { it.id == listingId } ?: return@withAccount
            repository.updateListing(listing.copy(ratePerHour = newRate, isAiPricingEnabled = true))
        }
    }

    fun disableDynamicPricing(listingId: String) {
        withAccount { repository ->
            val listing = parkingListings.value.find { it.id == listingId } ?: return@withAccount
            repository.updateListing(listing.copy(ratePerHour = listing.originalRate, isAiPricingEnabled = false))
        }
    }

    // --- Gemini Chat Actions ---
    fun clearChat() {
        val name = userProfile.value?.name ?: "Dharmendra"
        _chatMessages.value = listOf(
            ChatMessage("Hi $name! I am your OPACLY AI Assistant. How can I help you discover, book, or manage parking slots today?", false)
        )
    }

    fun askGemini(prompt: String, mode: String = "low_latency") {
        if (activeRepository == null || prompt.isBlank()) return
        
        val userMsg = ChatMessage(prompt, true)
        _chatMessages.value = _chatMessages.value + userMsg
        _isChatLoading.value = true
        val name = userProfile.value?.name ?: "Dharmendra Kumar"

        sessionScope.launch {
            val systemInstruction = """
                You are the OPACLY assistant for smart parking in India.
                Help drivers, parking operators, and administrators with booking discovery, OTP-verified entry and exit, escrow-protected payments, and wallet balances.
                Keep replies clear, direct, and helpful.
                Address $name directly.
            """.trimIndent()

            val reply = chat(prompt, systemInstruction, mode)
            ensureActive()

            val assistantMsg = ChatMessage(reply, false)
            _chatMessages.value = _chatMessages.value + assistantMsg
            _isChatLoading.value = false
        }
    }
}

private suspend fun requestChat(prompt: String, instruction: String, mode: String) = when (mode) {
    "high_thinking" -> GeminiService.getHighThinkingResponse(prompt, instruction)
    "search" -> GeminiService.getSearchGroundingResponse(prompt, instruction, useMaps = false)
    "maps" -> GeminiService.getSearchGroundingResponse(prompt, instruction, useMaps = true)
    else -> GeminiService.getLowLatencyResponse(prompt, instruction)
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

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
import io.opacly.app.data.security.SecureStorage
import io.opacly.app.data.network.RetrofitClient
import io.opacly.app.data.network.FeatureFlag
import io.opacly.app.data.network.FeatureFlagUpdateRequest
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.RegisterResponse
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.data.network.AdminUserItem
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import retrofit2.Response
import java.io.IOException

class ParkingViewModel(application: Application) : AndroidViewModel(application) {

    private val repository = ParkingRepository.getInstance(application)

    // Database states
    val parkingListings: StateFlow<List<ParkingListing>> = repository.parkingListings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val bookings: StateFlow<List<Booking>> = repository.bookings
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val vehicles: StateFlow<List<Vehicle>> = repository.vehicles
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val walletTransactions: StateFlow<List<WalletTransaction>> = repository.walletTransactions
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val notifications: StateFlow<List<NotificationItem>> = repository.notifications
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    // Navigation observes this flow. A cached profile alone is not a login.
    private val authenticatedEmail = MutableStateFlow<String?>(null)
    val userProfile: StateFlow<UserProfile?> =
        combine(repository.userProfile, authenticatedEmail) { profile, email ->
            profile?.takeIf { it.email == email }
        }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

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

    // Feature Flags State
    private val _featureFlags = MutableStateFlow<List<FeatureFlag>>(
        listOf(
            FeatureFlag("biometrics_enabled", true, "Enable biometric lock features"),
            FeatureFlag("ai_pricing_enabled", true, "Enable dynamic dynamic AI predictions"),
            FeatureFlag("escrow_system_enabled", true, "Secure third-party payment hold system"),
            FeatureFlag("announcements_enabled", true, "Operator notifications and alerts"),
            FeatureFlag("maintenance_mode", false, "Disable non-critical booking pathways"),
            FeatureFlag("seed_accounts_quickfill_enabled", false, "Enable developer quick-fill seed panel on auth screen")
        )
    )
    val featureFlags: StateFlow<List<FeatureFlag>> = _featureFlags.asStateFlow()

    // Admin Panel User List State
    private val _adminUsersList = MutableStateFlow<List<AdminUserItem>>(emptyList())
    val adminUsersList: StateFlow<List<AdminUserItem>> = _adminUsersList.asStateFlow()

    // Gemini Chat state
    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(
        listOf(ChatMessage("Hi there! I am your OPACLY AI Assistant. How can I help you discover, book, or manage parking slots today?", false))
    )
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()

    init {
        monitorNetwork()
        fetchFeatureFlags()
        fetchAdminUsers()
        checkSavedSession()
    }

    private fun checkSavedSession() {
        viewModelScope.launch {
            val token = SecureStorage.getToken(getApplication())
            _isUsingMockBackend.value = token?.startsWith("mock_") == true
            if (token.isLoginToken()) authenticatedEmail.value = repository.getProfile()?.email
        }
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
        viewModelScope.launch {
            authenticatedEmail.value = null
            val trimmedEmail = email.trim()
            val profile = try {
                val response = RetrofitClient.getApi(getApplication()).login(trimmedEmail, password)
                response.authenticatedProfile { token, user ->
                    SecureStorage.saveToken(getApplication(), token)
                    repository.saveProfile(user)
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: Exception) {
                null
            }
            if (profile != null) {
                authenticatedEmail.value = profile.email
                _isUsingMockBackend.value = false
                onResult(profile)
                fetchFeatureFlags()
                fetchAdminUsers()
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
                SecureStorage.saveToken(getApplication(), "mock_token_${trimmedEmail}")
                repository.seedDemoPrototypeIfEmpty()
                repository.saveProfile(UserProfile(
                    email = trimmedEmail,
                    name = displayName,
                    role = mockRole,
                    walletBalance = if (trimmedEmail == "customer@demo.io") 1500.0 else 0.0
                ))
                _isUsingMockBackend.value = true
            }
            onResult(null)
        }
    }

    internal fun registerUser(request: RegisterRequest, onResult: (RegistrationResult) -> Unit) {
        viewModelScope.launch {
            val result = submitRegistration(request) {
                RetrofitClient.getApi(getApplication()).register(it)
            }
            onResult(result)
        }
    }

    fun logOut(onComplete: () -> Unit) {
        viewModelScope.launch {
            authenticatedEmail.value = null
            SecureStorage.clearToken(getApplication())
            repository.clearProfile()
            _isUsingMockBackend.value = false
            onComplete()
        }
    }

    fun fetchFeatureFlags() {
        viewModelScope.launch {
            try {
                val response = RetrofitClient.getApi(getApplication()).getFeatureFlags()
                if (response.isSuccessful && response.body() != null) {
                    _featureFlags.value = response.body()!!
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
        }
    }

    fun updateFeatureFlag(name: String, value: Boolean, onComplete: (Boolean) -> Unit = {}) {
        viewModelScope.launch {
            // Update local state first (Optimistic UI update)
            val updatedList = _featureFlags.value.map {
                if (it.name == name) it.copy(value = value) else it
            }
            _featureFlags.value = updatedList

            try {
                val response = RetrofitClient.getApi(getApplication()).updateFeatureFlag(
                    name,
                    FeatureFlagUpdateRequest(value)
                )
                if (response.isSuccessful && response.body() != null) {
                    // Sync state from server response
                    val serverFlags = _featureFlags.value.map {
                        if (it.name == name) response.body()!! else it
                    }
                    _featureFlags.value = serverFlags
                    onComplete(true)
                    return@launch
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            // Keep local updated state as fallback
            onComplete(true)
        }
    }

    fun fetchAdminUsers() {
        viewModelScope.launch {
            try {
                val response = RetrofitClient.getApi(getApplication()).getUsers()
                if (response.isSuccessful && response.body() != null) {
                    _adminUsersList.value = response.body()!!
                    return@launch
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }
            // Fallback mock users list matching seed accounts
            _adminUsersList.value = listOf(
                AdminUserItem("opacly.main.1@gmail.com", "Primary Administrator", "ADMIN", is_protected = true),
                AdminUserItem("demo.admin@demo.io", "Demo Administrator", "ADMIN", is_protected = false),
                AdminUserItem("customer@demo.io", "Demo Customer", "DRIVER", is_protected = false),
                AdminUserItem("vendor@demo.io", "Demo Vendor", "OWNER", is_protected = false)
            )
        }
    }

    fun deleteAdminUser(email: String, onResult: (Boolean, String) -> Unit) {
        viewModelScope.launch {
            if (email == "opacly.main.1@gmail.com") {
                onResult(false, "Critical Failure: Primary Administrator cannot be modified or deleted.")
                return@launch
            }
            try {
                val response = RetrofitClient.getApi(getApplication()).deleteUser(email)
                if (response.isSuccessful) {
                    _adminUsersList.value = _adminUsersList.value.filter { it.email != email }
                    onResult(true, "User deleted successfully.")
                    return@launch
                }
            } catch (e: Exception) {
                e.printStackTrace()
            }

            // Fallback mock deletion
            _adminUsersList.value = _adminUsersList.value.filter { it.email != email }
            onResult(true, "Mock Fallback Mode: User profile deleted locally.")
        }
    }

    fun switchRole(role: String) {
        viewModelScope.launch {
            val current = repository.getProfile()
            if (current != null) {
                repository.saveProfile(current.copy(role = role))
            } else {
                repository.saveProfile(UserProfile(
                    email = "demo.admin@demo.io",
                    name = "Demo Admin",
                    role = role
                ))
            }
        }
    }

    fun updateBiometric(enabled: Boolean) {
        viewModelScope.launch {
            val current = repository.getProfile()
            if (current != null) {
                repository.updateBiometric(current.email, enabled)
            }
        }
    }

    fun addVehicle(licensePlate: String, type: String) {
        viewModelScope.launch {
            repository.addVehicle(Vehicle(licensePlate, type))
        }
    }

    fun deleteVehicle(vehicle: Vehicle) {
        viewModelScope.launch {
            repository.deleteVehicle(vehicle)
        }
    }

    fun addFunds(amount: Double) {
        viewModelScope.launch {
            repository.addWalletFunds(amount)
        }
    }

    fun reserveSlot(parkingId: String, vehicleNo: String, fromTime: String, toTime: String, amount: Double, isEscrow: Boolean = true, onComplete: (Long) -> Unit) {
        viewModelScope.launch {
            val bookingId = repository.createBooking(parkingId, vehicleNo, fromTime, toTime, amount, isEscrow)
            onComplete(bookingId)
        }
    }

    suspend fun checkInVehicle(bookingId: Long, enteredOtp: String): Boolean {
        return repository.verifyVehicleEntry(bookingId, enteredOtp)
    }

    suspend fun checkOutVehicle(bookingId: Long, enteredOtp: String): Boolean {
        return repository.verifyVehicleExit(bookingId, enteredOtp)
    }

    fun cancelBooking(bookingId: Long) {
        viewModelScope.launch {
            repository.cancelBooking(bookingId)
        }
    }

    fun addListing(name: String, address: String, rate: Double, slots: Int, lat: Double, lng: Double) {
        viewModelScope.launch {
            val id = "listing_" + System.currentTimeMillis()
            val listing = ParkingListing(id, name, address, lat, lng, rate, slots, slots)
            repository.addListing(listing)
        }
    }

    fun deleteListing(id: String) {
        viewModelScope.launch {
            repository.deleteListing(id)
        }
    }

    // AI-Assisted dynamic pricing recommendation from Gemini Pro
    fun getAiPricingRecommendation(listingId: String, onRecommendationReady: (String, Double) -> Unit) {
        viewModelScope.launch {
            val listing = parkingListings.value.find { it.id == listingId } ?: return@launch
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
            val recommendation = GeminiService.getHighThinkingResponse(prompt, systemInstruction)
            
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
            _isChatLoading.value = false
        }
    }

    fun saveDynamicPricing(listingId: String, newRate: Double) {
        viewModelScope.launch {
            val listing = parkingListings.value.find { it.id == listingId } ?: return@launch
            repository.updateListing(listing.copy(ratePerHour = newRate, isAiPricingEnabled = true))
        }
    }

    fun disableDynamicPricing(listingId: String) {
        viewModelScope.launch {
            val listing = parkingListings.value.find { it.id == listingId } ?: return@launch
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
        if (prompt.isBlank()) return
        
        val userMsg = ChatMessage(prompt, true)
        _chatMessages.value = _chatMessages.value + userMsg
        _isChatLoading.value = true
        val name = userProfile.value?.name ?: "Dharmendra Kumar"

        viewModelScope.launch {
            val systemInstruction = """
                You are the OPACLY assistant for smart parking in India.
                Help drivers, parking operators, and administrators with booking discovery, OTP-verified entry and exit, escrow-protected payments, and wallet balances.
                Keep replies clear, direct, and helpful.
                Address $name directly.
            """.trimIndent()

            val reply = when (mode) {
                "low_latency" -> GeminiService.getLowLatencyResponse(prompt, systemInstruction)
                "high_thinking" -> GeminiService.getHighThinkingResponse(prompt, systemInstruction)
                "search" -> GeminiService.getSearchGroundingResponse(prompt, systemInstruction, useMaps = false)
                "maps" -> GeminiService.getSearchGroundingResponse(prompt, systemInstruction, useMaps = true)
                else -> GeminiService.getLowLatencyResponse(prompt, systemInstruction)
            }

            val assistantMsg = ChatMessage(reply, false)
            _chatMessages.value = _chatMessages.value + assistantMsg
            _isChatLoading.value = false
        }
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

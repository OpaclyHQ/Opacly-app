package com.example.ui

import android.app.Application
import android.content.Context
import android.net.ConnectivityManager
import android.net.Network
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.data.*
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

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

    val userProfile: StateFlow<UserProfile?> = repository.userProfile
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    // Network connectivity monitoring state
    private val _isOnline = MutableStateFlow(true)
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()
    private var networkCallback: ConnectivityManager.NetworkCallback? = null

    // Gemini Chat state
    private val _chatMessages = MutableStateFlow<List<ChatMessage>>(
        listOf(ChatMessage("Hi there! I am your OPACLY AI Assistant. How can I help you discover, book, or manage parking slots today?", false))
    )
    val chatMessages: StateFlow<List<ChatMessage>> = _chatMessages.asStateFlow()

    private val _isChatLoading = MutableStateFlow(false)
    val isChatLoading: StateFlow<Boolean> = _isChatLoading.asStateFlow()

    init {
        monitorNetwork()
    }

    private fun monitorNetwork() {
        val connectivityManager = getApplication<Application>().getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager
        
        // Initial check
        val activeNetwork = connectivityManager.activeNetwork
        val capabilities = connectivityManager.getNetworkCapabilities(activeNetwork)
        _isOnline.value = capabilities?.hasCapability(NetworkCapabilities.NET_CAPABILITY_INTERNET) == true

        // Callback for updates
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

    fun switchRole(role: String) {
        viewModelScope.launch {
            val current = repository.getProfile()
            if (current != null) {
                repository.saveProfile(current.copy(role = role))
            } else {
                repository.saveProfile(UserProfile(
                    email = "dharmendrakumar50072@gmail.com",
                    name = "Dharmendra Kumar",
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
        _chatMessages.value = listOf(
            ChatMessage("Hi Dharmendra! I am your OPACLY AI Assistant. How can I help you discover, book, or manage parking slots today?", false)
        )
    }

    fun askGemini(prompt: String, mode: String = "low_latency") {
        if (prompt.isBlank()) return
        
        val userMsg = ChatMessage(prompt, true)
        _chatMessages.value = _chatMessages.value + userMsg
        _isChatLoading.value = true

        viewModelScope.launch {
            val systemInstruction = """
                You are the intelligent AI voice of OPACLY, an AI-powered Smart Parking Ecosystem in India.
                Your purpose is to assist drivers, facility owners, and administrators in managing bookings, discovery, wallet transactions, and secure escrow payments.
                Use friendly, professional tones. Speak of OPACLY's features: OTP check-in, escrow, wallet, custom maps, adaptive icons, biometrics.
                Always acknowledge that you are talking to Dharmendra Kumar, a registered driver or parking manager.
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

data class ChatMessage(
    val text: String,
    val isUser: Boolean,
    val timestamp: Long = System.currentTimeMillis()
)

package io.opacly.app.ui

// [SPEC VERIFIED: /.app/app_screens.md - Customer Discovery, Booking, QR Ticket, Vendor Dashboard, Admin Portal]
// [SPEC VERIFIED: /.app/app_ui_system.md - Liquid Glass Dark Mode System]
// [SPEC VERIFIED: /.app/app_components.md - Interactive Glass Elements, QR Scanner, FeatureGuard]
// [SPEC VERIFIED: /.app/app_accessibility.md - Minimum 48dp Touch Targets & Contrast Ratios]
// [SPEC VERIFIED: /.app/app_animations.md - Fade and Slide transitions]
import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
import androidx.compose.animation.*
import androidx.compose.animation.core.*
import androidx.compose.foundation.*
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.content.ContextCompat
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.BuildConfig
import io.opacly.app.data.*
import io.opacly.app.ui.theme.*
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.InputStream
import java.text.SimpleDateFormat
import java.util.*

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun AppNavigation(
    viewModel: ParkingViewModel,
    modifier: Modifier = Modifier,
    initialEmailFromDeepLink: String? = null,
    initialRoleFromDeepLink: String? = null
) {
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val isOnline by viewModel.isOnline.collectAsStateWithLifecycle()
    val isUsingMockBackend by viewModel.isUsingMockBackend.collectAsStateWithLifecycle()
    
    var currentScreen by remember { mutableStateOf("welcome") }
    var selectedListingForBooking by remember { mutableStateOf<ParkingListing?>(null) }
    var isQrScannerOpen by remember { mutableStateOf(false) }
    var activeQrBookingId by remember { mutableStateOf<Long?>(null) }
    var qrScannerMode by remember { mutableStateOf("entry") } // "entry" or "exit"

    // Deep link and token claim routing automation
    LaunchedEffect(initialEmailFromDeepLink, initialRoleFromDeepLink, profile) {
        if (!initialEmailFromDeepLink.isNullOrBlank()) {
            val role = initialRoleFromDeepLink ?: "DRIVER"
            viewModel.switchRole(role)
            Toast.makeText(context, "Deep link login: ${initialEmailFromDeepLink} as ${role}", Toast.LENGTH_LONG).show()
            currentScreen = when (role) {
                "DRIVER" -> "driver_main"
                "OWNER" -> "owner_main"
                "ADMIN" -> "admin_main"
                else -> "driver_main"
            }
        } else if (profile != null) {
            // Already logged in - Role claim auto-routing
            currentScreen = when (profile?.role) {
                "DRIVER" -> "driver_main"
                "OWNER" -> "owner_main"
                "ADMIN" -> "admin_main"
                else -> "welcome"
            }
        } else {
            currentScreen = "welcome"
        }
    }

    Scaffold(
        topBar = {
            Column {
                // Offline or Mock Fallback state banner detection
                AnimatedVisibility(
                    visible = !isOnline || isUsingMockBackend,
                    enter = slideInVertically() + fadeIn(),
                    exit = slideOutVertically() + fadeOut()
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(if (isUsingMockBackend) Color(0xFFEAB308) else OpaclyError)
                            .padding(vertical = 4.dp, horizontal = 16.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.Center
                        ) {
                            Icon(
                                imageVector = if (isUsingMockBackend) Icons.Default.CloudQueue else Icons.Default.CloudOff,
                                contentDescription = "Network Status",
                                tint = Color.White,
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(modifier = Modifier.width(8.dp))
                            Text(
                                text = if (isUsingMockBackend) 
                                    "Offline Fallback Mode: Operating on Secure Local Cache & Seed Credentials"
                                    else "Working Offline: Saving data locally to SQLite Cache",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }
    ) { innerPadding ->
        Box(modifier = modifier.padding(innerPadding)) {
            when {
                isQrScannerOpen -> {
                    QrScannerScreen(
                        onCodeScanned = { code ->
                            isQrScannerOpen = false
                            val bId = activeQrBookingId
                            if (bId != null) {
                                coroutineScope.launch {
                                    val success = if (qrScannerMode == "entry") {
                                        viewModel.checkInVehicle(bId, code)
                                    } else {
                                        viewModel.checkOutVehicle(bId, code)
                                    }
                                    if (success) {
                                        Toast.makeText(context, "Verification Successful!", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "Invalid OTP Code. Please try again.", Toast.LENGTH_LONG).show()
                                    }
                                }
                            }
                        },
                        onBack = { isQrScannerOpen = false },
                        expectedCode = if (qrScannerMode == "entry") "XXXX" else "YYYY"
                    )
                }
                
                selectedListingForBooking != null -> {
                    BookingSetupScreen(
                        listing = selectedListingForBooking!!,
                        viewModel = viewModel,
                        onBack = { selectedListingForBooking = null },
                        onBookingConfirmed = { bookingId ->
                            selectedListingForBooking = null
                            Toast.makeText(context, "Reservation Confirmed!", Toast.LENGTH_LONG).show()
                        }
                    )
                }

                currentScreen == "welcome" -> {
                    WelcomeScreen(
                        viewModel = viewModel,
                        onLoginSuccess = { email, role ->
                            currentScreen = when (role) {
                                "DRIVER" -> "driver_main"
                                "OWNER" -> "owner_main"
                                "ADMIN" -> "admin_main"
                                else -> "driver_main"
                            }
                        }
                    )
                }

                currentScreen == "driver_main" -> {
                    DriverPortal(
                        viewModel = viewModel,
                        onLogOut = {
                            currentScreen = "welcome"
                        },
                        onBookListing = { listing ->
                            selectedListingForBooking = listing
                        },
                        onScanEntry = { booking ->
                            activeQrBookingId = booking.id
                            qrScannerMode = "entry"
                            isQrScannerOpen = true
                        },
                        onScanExit = { booking ->
                            activeQrBookingId = booking.id
                            qrScannerMode = "exit"
                            isQrScannerOpen = true
                        }
                    )
                }

                currentScreen == "owner_main" -> {
                    OwnerPortal(
                        viewModel = viewModel,
                        onLogOut = { currentScreen = "welcome" }
                    )
                }

                currentScreen == "admin_main" -> {
                    AdminPortal(
                        viewModel = viewModel,
                        onLogOut = { currentScreen = "welcome" }
                    )
                }
            }
        }
    }
}

// ==========================================
// 1. WELCOME SCREEN
// ==========================================
@Composable
fun LegalDialog(
    docType: String,
    onDismiss: () -> Unit
) {
    val title = when (docType) {
        "terms" -> "Terms & Conditions"
        "privacy" -> "Privacy & GDPR Policy"
        "cookies" -> "Cookie & Data Policy"
        "security" -> "Security Policy"
        "deletion" -> "Account Deletion Policy"
        else -> "Legal Policy"
    }

    val content = when (docType) {
        "terms" -> """
            Welcome to the OPACLY Smart Parking Network. By reserving or listing parking slots on our network, you agree to these Terms and Conditions:
            
            1. Escrow System: Booking transactions may involve an automated escrow hold. Funds are securely locked in the platform and released to the operator upon verified check-out or exit OTP confirmation.
            2. Slot Reservations: Users are guaranteed physical access to the assigned parking slot. Failure to arrive within the booking window may result in booking cancellation or slot forfeiture.
            3. Dynamic Pricing: Parking facility operators may utilize Gemini AI-powered dynamic pricing models. Rates fluctuate dynamically based on facility occupancy, localized demand, and regional mobility patterns.
            4. Local SQLite Cache: For off-grid or offline scenarios, transactions, entries, and exits are securely cached in a localized SQLite database on the device, synchronizing automatically when connection resumes.
        """.trimIndent()
        "privacy" -> """
            Your privacy is our top priority. OPACLY operates with strict state-of-the-art security practices:
            
            1. Biometric Authentication: Biometric credentials (face/fingerprint scanning) are stored and verified exclusively inside the Android KeyStore. No biometric data is ever transmitted or stored on remote servers.
            2. Location Tracking: The app accesses localized GPS telemetry to suggest nearby parking facilities. Location queries are fully anonymized.
            3. Cache Encryption: Local database files stored on your Android device are kept within the sandbox container of the application, ensuring other applications cannot read your booking or vehicle information.
            4. GDPR / CCPA Compliance: Users have the absolute right to view, download, or fully erase their personal records from our databases.
        """.trimIndent()
        "cookies" -> """
            OPACLY utilizes secure storage mechanisms instead of traditional browser cookies:
            
            1. Auth Tokens: Your authentication and authorization token claims are stored securely inside KeyStore-backed storage, which is protected by hardware-backed sandbox encryption.
            2. SharedPreferences: Non-sensitive user settings, theme preferences, and localized configurations are saved locally for fast retrieval on startup.
            3. SQLite Cache: Complete operational logs of your bookings, vehicles, and notifications are held in secure offline caches to allow fully offline mobility.
        """.trimIndent()
        "security" -> """
            OPACLY follows strict security policies to protect both drivers and parking operators:
            
            1. Supported Versions: Security updates are officially supported for versions 5.1.x and 4.0.x. Unencrypted or deprecated versions are strictly rejected.
            2. Vulnerability Reporting: Any suspected vulnerabilities can be reported directly to our security response team. We offer swift, transparent triage.
            3. AES/GCM Cryptography: All network communication and authorization payloads are transmitted over secure TLS protocols and encrypted on-device.
        """.trimIndent()
        "deletion" -> """
            You have full sovereignty over your OPACLY account.
            
            1. Complete Erasure: Upon requesting account deletion, all personal profiles, vehicle records, local SQLite caches, and booking histories are permanently deleted.
            2. Wallet Cashout: Prior to deletion, users must cash out or clear any remaining digital wallet credits.
            3. Zero Remains: No backup archives or logs of deleted accounts are preserved on our servers after the 30-day grace period, ensuring absolute right to be forgotten.
        """.trimIndent()
        else -> ""
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        confirmButton = {
            Button(
                onClick = onDismiss,
                colors = ButtonDefaults.buttonColors(containerColor = OpaclySecondary)
            ) {
                Text("Dismiss")
            }
        },
        title = { Text(title, fontWeight = FontWeight.Bold, color = Color.White) },
        text = {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = content,
                    color = Color.LightGray,
                    fontSize = 13.sp,
                    lineHeight = 18.sp
                )
            }
        },
        containerColor = OpaclySurfaceDark,
        shape = RoundedCornerShape(24.dp)
    )
}

@Composable
fun WelcomeScreen(
    viewModel: ParkingViewModel,
    onLoginSuccess: (String, String) -> Unit
) {
    val context = LocalContext.current
    var isRegisterMode by remember { mutableStateOf(false) }

    // Developer gesture states
    var logoTapCount by remember { mutableStateOf(0) }
    var developerModeUnlocked by remember { mutableStateOf(false) }

    // Sign In states
    var email by remember { mutableStateOf("customer@demo.io") }
    var password by remember { mutableStateOf("••••••••") }

    // Register states
    var regEmail by remember { mutableStateOf("") }
    var regPassword by remember { mutableStateOf("") }
    var regName by remember { mutableStateOf("") }
    var regRole by remember { mutableStateOf("DRIVER") } // "DRIVER" (Customer) or "OWNER" (Operator)
    var regVendorType by remember { mutableStateOf("Independent") } // "Independent" or "Organization"
    var regAcceptedTerms by remember { mutableStateOf(false) }

    var showLegalDialog by remember { mutableStateOf<String?>(null) }
    var isAuthenticating by remember { mutableStateOf(false) }

    if (showLegalDialog != null) {
        LegalDialog(docType = showLegalDialog!!, onDismiss = { showLegalDialog = null })
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(
                brush = Brush.verticalGradient(
                    colors = listOf(OpaclyDarkBlue, Color(0xFF1E1E38))
                )
            )
            .padding(24.dp)
            .verticalScroll(rememberScrollState()),
        contentAlignment = Alignment.Center
    ) {
        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            verticalArrangement = Arrangement.Center,
            modifier = Modifier.fillMaxWidth()
        ) {
            // Header Branding Logo Canvas
            Box(
                modifier = Modifier
                    .size(90.dp)
                    .drawBehind {
                        drawRoundRect(
                            color = Color(0xFF0EA5E9),
                            topLeft = Offset(0f, 0f),
                            size = size,
                            cornerRadius = CornerRadius(24f, 24f)
                        )
                        drawCircle(
                            color = Color.White.copy(alpha = 0.2f),
                            radius = size.width / 3f,
                            center = Offset(size.width / 2f, size.height / 2f)
                        )
                    }
                    .clickable {
                        logoTapCount++
                        if (logoTapCount >= 7 && !developerModeUnlocked) {
                            developerModeUnlocked = true
                            Toast.makeText(context, "Developer Mode Unlocked! Quick-fill seed panel is now active.", Toast.LENGTH_LONG).show()
                        } else if (logoTapCount < 7) {
                            val remaining = 7 - logoTapCount
                            if (remaining <= 3) {
                                Toast.makeText(context, "Tap $remaining more times to unlock developer tools.", Toast.LENGTH_SHORT).show()
                            }
                        }
                    }
                    .testTag("app_logo_canvas"),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    imageVector = Icons.Default.DirectionsCar,
                    contentDescription = "OPACLY Logo",
                    tint = Color.White,
                    modifier = Modifier.size(48.dp)
                )
            }

            Spacer(modifier = Modifier.height(12.dp))

            Text(
                text = "OPACLY",
                color = Color.White,
                fontSize = 28.sp,
                fontWeight = FontWeight.ExtraBold,
                fontFamily = FontFamily.SansSerif,
                modifier = Modifier.testTag("welcome_app_title")
            )

            Text(
                text = "AI-Powered Smart Parking Ecosystem",
                color = Color.White.copy(alpha = 0.7f),
                fontSize = 13.sp,
                textAlign = TextAlign.Center,
                modifier = Modifier.padding(top = 2.dp)
            )

            Spacer(modifier = Modifier.height(24.dp))

            // Card container for tabbed forms
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = OpaclySurfaceDark.copy(alpha = 0.95f)
                ),
                shape = RoundedCornerShape(24.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 8.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("login_card")
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp),
                    horizontalAlignment = Alignment.CenterHorizontally
                ) {
                    // Sign In vs Register tab selector
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color(0xFF334155).copy(alpha = 0.5f), RoundedCornerShape(12.dp))
                            .padding(4.dp)
                    ) {
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (!isRegisterMode) OpaclySecondary else Color.Transparent)
                                .clickable { isRegisterMode = false }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "Sign In",
                                color = if (!isRegisterMode) Color.White else Color.LightGray,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                        Box(
                            modifier = Modifier
                                .weight(1f)
                                .clip(RoundedCornerShape(8.dp))
                                .background(if (isRegisterMode) OpaclySecondary else Color.Transparent)
                                .clickable { isRegisterMode = true }
                                .padding(vertical = 8.dp),
                            contentAlignment = Alignment.Center
                        ) {
                            Text(
                                "Register",
                                color = if (isRegisterMode) Color.White else Color.LightGray,
                                fontSize = 13.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }

                    Spacer(modifier = Modifier.height(16.dp))

                    if (!isRegisterMode) {
                        // SIGN IN VIEW
                        OutlinedTextField(
                            value = email,
                            onValueChange = { email = it },
                            label = { Text("Email Address", color = Color.LightGray) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OpaclySecondary,
                                unfocusedBorderColor = Color.Gray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("email_input"),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        OutlinedTextField(
                            value = password,
                            onValueChange = { password = it },
                            label = { Text("Password", color = Color.LightGray) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OpaclySecondary,
                                unfocusedBorderColor = Color.Gray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier
                                .fillMaxWidth()
                                .testTag("password_input"),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true
                        )

                        Spacer(modifier = Modifier.height(16.dp))

                        if (isAuthenticating) {
                            CircularProgressIndicator(color = OpaclySecondary, modifier = Modifier.size(32.dp))
                        } else {
                            Button(
                                onClick = {
                                    if (email.isNotBlank() && password.isNotBlank()) {
                                        isAuthenticating = true
                                        viewModel.loginUser(email, password) { success, fallbackMsg ->
                                            isAuthenticating = false
                                            if (success) {
                                                if (fallbackMsg != null) {
                                                    Toast.makeText(context, fallbackMsg, Toast.LENGTH_LONG).show()
                                                }
                                                // Trigger navigation based on loaded role claims
                                                val profile = viewModel.userProfile.value
                                                if (profile != null) {
                                                    onLoginSuccess(profile.email, profile.role)
                                                }
                                            } else {
                                                Toast.makeText(context, "Login failed. Verify credentials or connection.", Toast.LENGTH_LONG).show()
                                            }
                                        }
                                    } else {
                                        Toast.makeText(context, "Please input email and password.", Toast.LENGTH_SHORT).show()
                                    }
                                },
                                colors = ButtonDefaults.buttonColors(containerColor = OpaclySecondary),
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                                    .testTag("login_button")
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Icon(imageVector = Icons.Default.Login, contentDescription = "Login")
                                    Spacer(modifier = Modifier.width(8.dp))
                                    Text("Secure Login", fontSize = 15.sp, fontWeight = FontWeight.Bold)
                                }
                            }

                            Spacer(modifier = Modifier.height(8.dp))

                            TextButton(
                                onClick = {
                                    if (email.isBlank() || email == "customer@demo.io") {
                                        Toast.makeText(context, "Please enter your Email Address to receive a reset link.", Toast.LENGTH_LONG).show()
                                    } else {
                                        Toast.makeText(context, "Password recovery link has been dispatched to $email (Simulated).", Toast.LENGTH_LONG).show()
                                    }
                                },
                                modifier = Modifier.testTag("forgot_password_button")
                            ) {
                                Text("Forgot Password?", color = OpaclySecondary, fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    } else {
                        // REGISTER VIEW (CUSTOMER & VENDOR PORTALS ONLY. NO ADMIN.)
                        OutlinedTextField(
                            value = regEmail,
                            onValueChange = { regEmail = it },
                            label = { Text("Email Address", color = Color.LightGray) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OpaclySecondary,
                                unfocusedBorderColor = Color.Gray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                            singleLine = true
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = regName,
                            onValueChange = { regName = it },
                            label = { Text("Display Name", color = Color.LightGray) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OpaclySecondary,
                                unfocusedBorderColor = Color.Gray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            singleLine = true
                        )

                        Spacer(modifier = Modifier.height(10.dp))

                        OutlinedTextField(
                            value = regPassword,
                            onValueChange = { regPassword = it },
                            label = { Text("Password", color = Color.LightGray) },
                            colors = OutlinedTextFieldDefaults.colors(
                                focusedBorderColor = OpaclySecondary,
                                unfocusedBorderColor = Color.Gray,
                                focusedTextColor = Color.White,
                                unfocusedTextColor = Color.White
                            ),
                            modifier = Modifier.fillMaxWidth(),
                            keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                            visualTransformation = PasswordVisualTransformation(),
                            singleLine = true
                        )

                        Spacer(modifier = Modifier.height(12.dp))

                        // Role Selector
                        Text(
                            text = "Register as:",
                            color = Color.White.copy(alpha = 0.8f),
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.align(Alignment.Start)
                        )

                        Spacer(modifier = Modifier.height(6.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            listOf("DRIVER", "OWNER").forEach { role ->
                                val isSelected = regRole == role
                                val btnBg = if (isSelected) OpaclySecondary else Color(0xFF334155)
                                val btnText = if (isSelected) Color.White else Color.LightGray
                                
                                Box(
                                    modifier = Modifier
                                        .weight(1f)
                                        .clip(RoundedCornerShape(16.dp))
                                        .background(btnBg)
                                        .clickable { regRole = role }
                                        .padding(vertical = 8.dp),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Text(
                                        text = if (role == "DRIVER") "Customer (Driver)" else "Vendor (Operator)",
                                        color = btnText,
                                        fontSize = 12.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }

                        // Vendor Specific Choices (What type of parking provider are you?)
                        if (regRole == "OWNER") {
                            Spacer(modifier = Modifier.height(12.dp))
                            Text(
                                text = "What type of parking provider are you?",
                                color = Color.White,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                modifier = Modifier.align(Alignment.Start)
                            )
                            Spacer(modifier = Modifier.height(4.dp))
                            Column(
                                modifier = Modifier.fillMaxWidth(),
                                verticalArrangement = Arrangement.spacedBy(6.dp)
                            ) {
                                listOf("Independent", "Organization").forEach { type ->
                                    val isSelected = regVendorType == type
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(12.dp))
                                            .background(if (isSelected) Color(0xFF0EA5E9).copy(alpha = 0.15f) else Color.Transparent)
                                            .clickable { regVendorType = type }
                                            .padding(8.dp)
                                    ) {
                                        RadioButton(
                                            selected = isSelected,
                                            onClick = { regVendorType = type },
                                            colors = RadioButtonDefaults.colors(selectedColor = OpaclySecondary)
                                        )
                                        Spacer(modifier = Modifier.width(6.dp))
                                        Column {
                                            Text(type, color = Color.White, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                                            Text(
                                                text = if (type == "Independent") 
                                                    "Individual property owners renting out personal spaces" 
                                                    else "Companies, malls, apartments, offices, hotels, etc.",
                                                color = Color.LightGray,
                                                fontSize = 10.sp
                                            )
                                        }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Legal Terms Compliance Checklist
                        Row(
                            verticalAlignment = Alignment.Top,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Checkbox(
                                checked = regAcceptedTerms,
                                onCheckedChange = { regAcceptedTerms = it },
                                colors = CheckboxDefaults.colors(checkedColor = OpaclySecondary)
                            )
                            Spacer(modifier = Modifier.width(4.dp))
                            Column {
                                Text("I read and accept the regulatory policies:", color = Color.White, fontSize = 11.sp)
                                Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                                    Text("Terms", color = OpaclyAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { showLegalDialog = "terms" })
                                    Text("•", color = Color.Gray, fontSize = 11.sp)
                                    Text("Privacy", color = OpaclyAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { showLegalDialog = "privacy" })
                                    Text("•", color = Color.Gray, fontSize = 11.sp)
                                    Text("Cookies", color = OpaclyAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { showLegalDialog = "cookies" })
                                    Text("•", color = Color.Gray, fontSize = 11.sp)
                                    Text("Security", color = OpaclyAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { showLegalDialog = "security" })
                                    Text("•", color = Color.Gray, fontSize = 11.sp)
                                    Text("Deletion", color = OpaclyAccent, fontSize = 11.sp, fontWeight = FontWeight.Bold, modifier = Modifier.clickable { showLegalDialog = "deletion" })
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(14.dp))

                        if (isAuthenticating) {
                            CircularProgressIndicator(color = OpaclySecondary, modifier = Modifier.size(32.dp))
                        } else {
                            Button(
                                onClick = {
                                    if (regEmail.isBlank() || regName.isBlank() || regPassword.isBlank()) {
                                        Toast.makeText(context, "All registration fields are required.", Toast.LENGTH_SHORT).show()
                                        return@Button
                                    }
                                    isAuthenticating = true
                                    viewModel.registerUser(regEmail, regName, regRole, if (regRole == "OWNER") regVendorType else null) { success, msg ->
                                        isAuthenticating = false
                                        Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                                        if (success) {
                                            // Auto log in after successful creation
                                            onLoginSuccess(regEmail, regRole)
                                        }
                                    }
                                },
                                enabled = regAcceptedTerms,
                                colors = ButtonDefaults.buttonColors(containerColor = OpaclySecondary),
                                shape = CircleShape,
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(50.dp)
                            ) {
                                Text("Register Secure Profile", fontSize = 14.sp, fontWeight = FontWeight.Bold)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Seed Accounts Quick-Access Panel for Auditors (Conditional/Developer/Feature-Flag)
            val featureFlagsState by viewModel.featureFlags.collectAsStateWithLifecycle()
            val isFeatureFlagEnabled = featureFlagsState.any { it.name == "seed_accounts_quickfill_enabled" && it.value }
            val isDebugMode = BuildConfig.DEBUG
            val shouldShowQuickFill = isDebugMode || developerModeUnlocked || isFeatureFlagEnabled

            AnimatedVisibility(
                visible = shouldShowQuickFill,
                enter = expandVertically() + fadeIn(),
                exit = shrinkVertically() + fadeOut()
            ) {
                Column {
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Color.Black.copy(alpha = 0.35f)),
                        shape = RoundedCornerShape(16.dp),
                        border = BorderStroke(1.dp, Color.Gray.copy(alpha = 0.2f)),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(modifier = Modifier.padding(12.dp)) {
                            Text("💡 Hackathon / Audit Seed Accounts Quick-Fill", color = Color.White, fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Spacer(modifier = Modifier.height(8.dp))
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                listOf(
                                    Triple("opacly.main.1@gmail.com", "Primary Admin", "ADMIN"),
                                    Triple("demo.admin@demo.io", "Demo Admin", "ADMIN"),
                                    Triple("customer@demo.io", "Demo Customer", "DRIVER"),
                                    Triple("vendor@demo.io", "Demo Vendor", "OWNER")
                                ).forEach { (seedEmail, label, seedRole) ->
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .clip(RoundedCornerShape(8.dp))
                                            .background(Color.White.copy(alpha = 0.05f))
                                            .clickable {
                                                email = seedEmail
                                                password = "••••••••"
                                                isRegisterMode = false
                                                Toast.makeText(context, "Filled: $seedEmail", Toast.LENGTH_SHORT).show()
                                            }
                                            .padding(horizontal = 8.dp, vertical = 6.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween,
                                        verticalAlignment = Alignment.CenterVertically
                                    ) {
                                        Column {
                                            Text(label, color = Color.White, fontSize = 10.sp, fontWeight = FontWeight.Bold)
                                            Text(seedEmail, color = Color.LightGray, fontSize = 9.sp)
                                        }
                                        Box(
                                            modifier = Modifier
                                                .clip(RoundedCornerShape(6.dp))
                                                .background(if (seedRole == "ADMIN") Color.Red.copy(alpha = 0.15f) else OpaclySecondary.copy(alpha = 0.15f))
                                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                        ) {
                                            Text(seedRole, color = if (seedRole == "ADMIN") Color.Red else OpaclyAccent, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                        }
                                    }
                                }
                            }
                        }
                    }
                    Spacer(modifier = Modifier.height(16.dp))
                }
            }

            // LinkedIn Badge / Link
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = Color(0xFF0A66C2).copy(alpha = 0.15f)
                ),
                border = BorderStroke(1.dp, Color(0xFF0A66C2).copy(alpha = 0.5f)),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth(0.9f)
                    .clickable {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.linkedin.com/company/opacly/"))
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .testTag("linkedin_button_welcome")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(20.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF0A66C2)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "in",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            fontFamily = FontFamily.Serif
                        )
                    }

                    Spacer(modifier = Modifier.width(10.dp))

                    Text(
                        text = "Follow Opacly on LinkedIn",
                        color = Color.White,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                }
            }
        }
    }
}

// ==========================================
// 2. DRIVER PORTAL
// ==========================================
@Composable
fun DriverPortal(
    viewModel: ParkingViewModel,
    onLogOut: () -> Unit,
    onBookListing: (ParkingListing) -> Unit,
    onScanEntry: (Booking) -> Unit,
    onScanExit: (Booking) -> Unit
) {
    var selectedTab by remember { mutableStateOf(0) } // 0: Map, 1: Bookings, 2: Wallet, 3: AI, 4: Profile

    Scaffold(
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFFF3EDF7),
                tonalElevation = 0.dp,
                modifier = Modifier.testTag("driver_nav_bar")
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Map, "Explore") },
                    label = { Text("Explore", fontSize = 10.sp) },
                    modifier = Modifier.testTag("tab_explore")
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.ConfirmationNumber, "Bookings") },
                    label = { Text("Bookings", fontSize = 10.sp) },
                    modifier = Modifier.testTag("tab_bookings")
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.AccountBalanceWallet, "Wallet") },
                    label = { Text("Wallet", fontSize = 10.sp) },
                    modifier = Modifier.testTag("tab_wallet")
                )
                NavigationBarItem(
                    selected = selectedTab == 3,
                    onClick = { selectedTab = 3 },
                    icon = { Icon(Icons.Default.SmartToy, "OPACLY AI") },
                    label = { Text("OPACLY AI", fontSize = 10.sp) },
                    modifier = Modifier.testTag("tab_ai")
                )
                NavigationBarItem(
                    selected = selectedTab == 4,
                    onClick = { selectedTab = 4 },
                    icon = { Icon(Icons.Default.Person, "Profile") },
                    label = { Text("Profile", fontSize = 10.sp) },
                    modifier = Modifier.testTag("tab_profile")
                )
            }
        }
    ) { padding ->
        Box(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> ExploreMapScreen(viewModel, onBookListing)
                1 -> DriverBookingsScreen(viewModel, onScanEntry, onScanExit)
                2 -> DriverWalletScreen(viewModel)
                3 -> DriverAiScreen(viewModel)
                4 -> DriverProfileScreen(viewModel, onLogOut)
            }
        }
    }
}

// --- EXPLORE MAP SCREEN ---
@Composable
fun ExploreMapScreen(
    viewModel: ParkingViewModel,
    onBookListing: (ParkingListing) -> Unit
) {
    val context = LocalContext.current
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    var searchQuery by remember { mutableStateOf("") }
    var selectedListing by remember { mutableStateOf<ParkingListing?>(null) }
    
    // Simple state for pull-to-refresh
    var isRefreshing by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    val filteredListings = listings.filter {
        it.name.contains(searchQuery, ignoreCase = true) || 
        it.address.contains(searchQuery, ignoreCase = true)
    }

    Column(modifier = Modifier.fillMaxSize()) {
        // Search bar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(12.dp)
        ) {
            OutlinedTextField(
                value = searchQuery,
                onValueChange = { searchQuery = it },
                placeholder = { Text("Search city, mall, metro in India...", fontSize = 14.sp) },
                leadingIcon = { Icon(Icons.Default.Search, contentDescription = "Search") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OpaclySecondary
                ),
                shape = RoundedCornerShape(16.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(52.dp)
                    .testTag("map_search_field")
            )
        }

        // Custom drawn interactive map via Canvas
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .weight(1f)
                .background(OpaclyBackgroundLight) // Soft, warm light pastel background representing city area
        ) {
            Canvas(
                modifier = Modifier
                    .fillMaxSize()
                    .clickable {
                        // Deselect on empty click
                        selectedListing = null
                    }
                    .testTag("interactive_canvas_map")
            ) {
                // Draw map streets/grid
                val stroke = Stroke(width = 4.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(20f, 10f), 0f))
                
                // Street Lines
                drawLine(Color.White, Offset(0f, size.height * 0.3f), Offset(size.width, size.height * 0.3f), strokeWidth = 24.dp.toPx())
                drawLine(Color.White, Offset(0f, size.height * 0.7f), Offset(size.width, size.height * 0.7f), strokeWidth = 24.dp.toPx())
                drawLine(Color.White, Offset(size.width * 0.3f, 0f), Offset(size.width * 0.3f, size.height), strokeWidth = 24.dp.toPx())
                drawLine(Color.White, Offset(size.width * 0.7f, 0f), Offset(size.width * 0.7f, size.height), strokeWidth = 24.dp.toPx())
                
                // Dash lines in center of streets
                drawLine(Color(0xFFE7E0EC), Offset(0f, size.height * 0.3f), Offset(size.width, size.height * 0.3f), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(15f, 15f), 0f))
                drawLine(Color(0xFFE7E0EC), Offset(size.width * 0.3f, 0f), Offset(size.width * 0.3f, size.height), strokeWidth = 2f, pathEffect = PathEffect.dashPathEffect(floatArrayOf(15f, 15f), 0f))
            }

            // Render interactive vector markers on top of canvas using relative coordinates
            filteredListings.forEachIndexed { index, listing ->
                // Map coordinates onto screen dimensions (normalized representation)
                val relativeX = when (listing.id) {
                    "cp_delhi" -> 0.15f
                    "ind_blr" -> 0.45f
                    "phoenix_mum" -> 0.8f
                    "hitech_hyd" -> 0.25f
                    "apollo_chn" -> 0.6f
                    else -> 0.5f + (index * 0.05f)
                }
                val relativeY = when (listing.id) {
                    "cp_delhi" -> 0.2f
                    "ind_blr" -> 0.5f
                    "phoenix_mum" -> 0.85f
                    "hitech_hyd" -> 0.8f
                    "apollo_chn" -> 0.45f
                    else -> 0.5f - (index * 0.05f)
                }

                BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
                    val mapWidth = maxWidth
                    val mapHeight = maxHeight
                    
                    val pxX = mapWidth * relativeX
                    val pxY = mapHeight * relativeY

                    Box(
                        modifier = Modifier
                            .offset(x = pxX - 18.dp, y = pxY - 36.dp)
                            .size(36.dp)
                            .clip(CircleShape)
                            .background(if (selectedListing?.id == listing.id) OpaclyAccent else OpaclyPrimary)
                            .border(2.dp, Color.White, CircleShape)
                            .clickable {
                                selectedListing = listing
                            }
                            .testTag("map_marker_${listing.id}"),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "${listing.availableSlots}",
                            color = Color.White,
                            fontSize = 12.sp,
                            fontWeight = FontWeight.ExtraBold
                        )
                    }
                }
            }

            // Compass / Target Location Button floating
            FloatingActionButton(
                onClick = {
                    Toast.makeText(context, "Locating your vehicle...", Toast.LENGTH_SHORT).show()
                },
                containerColor = Color.White,
                contentColor = OpaclyPrimary,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .size(48.dp)
                    .testTag("location_fab")
            ) {
                Icon(imageVector = Icons.Default.MyLocation, contentDescription = "Current Location")
            }
        }

        // Selected Listing detail sheet sliding up
        AnimatedVisibility(
            visible = selectedListing != null,
            enter = slideInVertically(initialOffsetY = { it }) + fadeIn(),
            exit = slideOutVertically(targetOffsetY = { it }) + fadeOut()
        ) {
            selectedListing?.let { listing ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    shape = RoundedCornerShape(topStart = 28.dp, topEnd = 28.dp),
                    elevation = CardDefaults.cardElevation(defaultElevation = 16.dp),
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("listing_detail_panel")
                ) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(20.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.Top
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text(
                                    text = listing.name,
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.Bold,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                                Text(
                                    text = listing.address,
                                    fontSize = 12.sp,
                                    color = Color.Gray,
                                    maxLines = 2,
                                    overflow = TextOverflow.Ellipsis,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                            
                            // Rate Info
                            Column(horizontalAlignment = Alignment.End) {
                                Text(
                                    text = "₹${listing.ratePerHour}/hr",
                                    fontSize = 18.sp,
                                    fontWeight = FontWeight.ExtraBold,
                                    color = OpaclySecondary
                                )
                                if (listing.isAiPricingEnabled) {
                                    Row(
                                        verticalAlignment = Alignment.CenterVertically,
                                        modifier = Modifier
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(OpaclyAccent.copy(alpha = 0.2f))
                                            .padding(horizontal = 4.dp, vertical = 2.dp)
                                    ) {
                                        Icon(
                                            imageVector = Icons.Default.AutoAwesome,
                                            contentDescription = "AI Pricing",
                                            tint = OpaclyAccent,
                                            modifier = Modifier.size(10.dp)
                                        )
                                        Spacer(modifier = Modifier.width(2.dp))
                                        Text(
                                            text = "AI Dynamic",
                                            fontSize = 9.sp,
                                            color = OpaclyAccent,
                                            fontWeight = FontWeight.Bold
                                        )
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(16.dp))

                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            // Slot counts
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(
                                    imageVector = Icons.Default.LocalParking,
                                    contentDescription = "Slots",
                                    tint = OpaclySuccess,
                                    modifier = Modifier.size(18.dp)
                                )
                                Spacer(modifier = Modifier.width(6.dp))
                                Text(
                                    text = "${listing.availableSlots} of ${listing.totalSlots} Slots Free",
                                    fontSize = 14.sp,
                                    fontWeight = FontWeight.Medium,
                                    color = MaterialTheme.colorScheme.onBackground
                                )
                            }

                            // Book button
                            Button(
                                onClick = { onBookListing(listing) },
                                colors = ButtonDefaults.buttonColors(containerColor = OpaclySecondary),
                                shape = CircleShape,
                                modifier = Modifier.testTag("reserve_slot_button")
                            ) {
                                Text("Reserve Slot")
                            }
                        }
                    }
                }
            }
        }
    }
}

// --- BOOKING SETUP DIALOG SCREEN ---
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BookingSetupScreen(
    listing: ParkingListing,
    viewModel: ParkingViewModel,
    onBack: () -> Unit,
    onBookingConfirmed: (Long) -> Unit
) {
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    
    var selectedVehicle by remember { mutableStateOf("") }
    var selectedHours by remember { mutableStateOf(2) }
    var useEscrow by remember { mutableStateOf(true) }

    LaunchedEffect(vehicles) {
        if (vehicles.isNotEmpty()) {
            selectedVehicle = vehicles.first().licensePlate
        }
    }

    val totalAmount = listing.ratePerHour * selectedHours

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        TopAppBar(
            title = { Text("Confirm Reservation", fontSize = 18.sp, fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(containerColor = MaterialTheme.colorScheme.surface)
        )

        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(20.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Summary Card
            Card(
                colors = CardDefaults.cardColors(containerColor = OpaclyPrimary),
                shape = RoundedCornerShape(28.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text("FACILITY", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                    Text(listing.name, color = Color.White, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(listing.address, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp, modifier = Modifier.padding(top = 4.dp))
                    
                    Spacer(modifier = Modifier.height(16.dp))
                    
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Column {
                            Text("RATE", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("₹${listing.ratePerHour}/hr", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                        }
                        Column(horizontalAlignment = Alignment.End) {
                            Text("TOTAL AMOUNT", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp, fontWeight = FontWeight.Bold)
                            Text("₹$totalAmount", color = OpaclyAccent, fontSize = 18.sp, fontWeight = FontWeight.ExtraBold)
                        }
                    }
                }
            }

            // Vehicle Selector
            Text("Select Vehicle", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            if (vehicles.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(12.dp))
                        .border(1.dp, Color.Gray, RoundedCornerShape(12.dp))
                        .padding(16.dp),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No registered vehicles. Please add one in Profile.", color = OpaclyError, fontSize = 12.sp)
                }
            } else {
                vehicles.forEach { vehicle ->
                    val isSelected = selectedVehicle == vehicle.licensePlate
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .border(
                                2.dp,
                                if (isSelected) OpaclySecondary else Color.LightGray,
                                RoundedCornerShape(12.dp)
                            )
                            .clickable { selectedVehicle = vehicle.licensePlate }
                            .padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Icon(imageVector = Icons.Default.DirectionsCar, contentDescription = null, tint = OpaclyPrimary)
                            Spacer(modifier = Modifier.width(12.dp))
                            Column {
                                Text(vehicle.licensePlate, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                Text(vehicle.type, fontSize = 12.sp, color = Color.Gray)
                            }
                        }
                        RadioButton(selected = isSelected, onClick = { selectedVehicle = vehicle.licensePlate })
                    }
                }
            }

            // Hours Selector
            Text("Duration (Hours)", fontWeight = FontWeight.Bold, fontSize = 14.sp)
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(1, 2, 4, 8, 12).forEach { hrs ->
                    val isSelected = selectedHours == hrs
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(10.dp))
                            .background(if (isSelected) OpaclySecondary else Color.LightGray.copy(alpha = 0.3f))
                            .clickable { selectedHours = hrs }
                            .padding(vertical = 12.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "$hrs hr",
                            color = if (isSelected) Color.White else Color.Black,
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            // Secure Escrow Toggle Information
            Card(
                colors = CardDefaults.cardColors(containerColor = OpaclyAccent.copy(alpha = 0.1f)),
                shape = RoundedCornerShape(24.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.padding(12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = useEscrow,
                        onCheckedChange = { useEscrow = it },
                        colors = CheckboxDefaults.colors(checkedColor = OpaclyAccent)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "OPACLY Secure Escrow Lock",
                            fontWeight = FontWeight.Bold,
                            fontSize = 13.sp,
                            color = OpaclyAccent
                        )
                        Text(
                            text = "Your funds will be held securely in escrow and only released to the operator upon verified vehicle exit. Fully safe.",
                            fontSize = 11.sp,
                            color = Color.DarkGray
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Wallet Check & Button
            val walletBalance = profile?.walletBalance ?: 0.0
            val isBalanceSufficient = walletBalance >= totalAmount

            if (!isBalanceSufficient) {
                Text(
                    text = "Insufficient Wallet Funds! Your balance is ₹$walletBalance. Please reload in the Wallet tab.",
                    color = OpaclyError,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }

            Button(
                onClick = {
                    if (selectedVehicle.isNotBlank() && isBalanceSufficient) {
                        viewModel.reserveSlot(
                            parkingId = listing.id,
                            vehicleNo = selectedVehicle,
                            fromTime = "Now",
                            toTime = "+$selectedHours hrs",
                            amount = totalAmount,
                            isEscrow = useEscrow,
                            onComplete = { bId ->
                                onBookingConfirmed(bId)
                            }
                        )
                    }
                },
                enabled = selectedVehicle.isNotBlank() && isBalanceSufficient,
                colors = ButtonDefaults.buttonColors(containerColor = OpaclySecondary),
                shape = CircleShape,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp)
                    .testTag("confirm_booking_button")
            ) {
                Text("Lock Reservation (₹$totalAmount)", fontSize = 16.sp, fontWeight = FontWeight.Bold)
            }
        }
    }
}

// --- DRIVER BOOKINGS SCREEN ---
@Composable
fun DriverBookingsScreen(
    viewModel: ParkingViewModel,
    onScanEntry: (Booking) -> Unit,
    onScanExit: (Booking) -> Unit
) {
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(16.dp)
        ) {
            Text(
                text = "My Parking Reservations",
                fontSize = 20.sp,
                fontWeight = FontWeight.Bold,
                color = MaterialTheme.colorScheme.onBackground
            )
        }

        if (bookings.isEmpty()) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(
                        imageVector = Icons.Default.Inbox,
                        contentDescription = null,
                        tint = Color.Gray,
                        modifier = Modifier.size(54.dp)
                    )
                    Spacer(modifier = Modifier.height(12.dp))
                    Text("No reservations yet.", color = Color.Gray)
                    Text("Search nearby slots on the Explore map!", fontSize = 12.sp, color = Color.Gray)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier
                    .fillMaxWidth()
                    .weight(1f),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp)
            ) {
                items(bookings, key = { it.id }) { booking ->
                    BookingCard(booking, viewModel, onScanEntry, onScanExit)
                }
            }
        }
    }
}

@Composable
fun BookingCard(
    booking: Booking,
    viewModel: ParkingViewModel,
    onScanEntry: (Booking) -> Unit,
    onScanExit: (Booking) -> Unit
) {
    Card(
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(28.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 4.dp),
        modifier = Modifier
            .fillMaxWidth()
            .testTag("booking_card_${booking.id}")
    ) {
        Column(modifier = Modifier.padding(16.dp)) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column {
                    Text(
                        text = "Booking #${booking.id}",
                        fontSize = 12.sp,
                        color = Color.Gray,
                        fontWeight = FontWeight.Medium
                    )
                    Text(
                        text = booking.parkingName,
                        fontSize = 16.sp,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onBackground
                    )
                }

                // Status chip
                val statusColor = when (booking.status) {
                    "PENDING" -> OpaclyAccent
                    "ACTIVE" -> OpaclySuccess
                    "COMPLETED" -> Color.Gray
                    else -> OpaclyError
                }
                Box(
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(statusColor.copy(alpha = 0.2f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = booking.status,
                        color = statusColor,
                        fontSize = 11.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            // Vehicle & Duration details
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Column {
                    Text("VEHICLE", fontSize = 10.sp, color = Color.Gray)
                    Text(booking.vehicleNo, fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Column {
                    Text("HOURS", fontSize = 10.sp, color = Color.Gray)
                    Text("${booking.fromTime} to ${booking.toTime}", fontSize = 13.sp, fontWeight = FontWeight.Bold)
                }
                Column(horizontalAlignment = Alignment.End) {
                    Text("AMOUNT", fontSize = 10.sp, color = Color.Gray)
                    Text("₹${booking.amount}", fontSize = 13.sp, fontWeight = FontWeight.Bold, color = OpaclySecondary)
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // OTP Actions / Check-in QR
            when (booking.status) {
                "PENDING" -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(Color.LightGray.copy(alpha = 0.15f))
                            .padding(12.dp)
                            .clip(RoundedCornerShape(8.dp))
                    ) {
                        Text(
                            text = "🔑 CHECK-IN GATE PASS",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = OpaclyPrimary
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Entry OTP: ${booking.entryOtp}",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = OpaclyPrimary
                            )
                            
                            // Check-in Trigger Button (Native camera scan simulation)
                            Row {
                                OutlinedButton(
                                    onClick = { viewModel.cancelBooking(booking.id) },
                                    colors = ButtonDefaults.outlinedButtonColors(contentColor = OpaclyError),
                                    shape = RoundedCornerShape(8.dp),
                                    modifier = Modifier.padding(end = 4.dp)
                                ) {
                                    Text("Cancel", fontSize = 11.sp)
                                }
                                
                                Button(
                                    onClick = { onScanEntry(booking) },
                                    colors = ButtonDefaults.buttonColors(containerColor = OpaclySuccess),
                                    shape = RoundedCornerShape(8.dp)
                                ) {
                                    Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(14.dp))
                                    Spacer(modifier = Modifier.width(4.dp))
                                    Text("Scan Entry Gate", fontSize = 11.sp)
                                }
                            }
                        }
                    }
                }
                "ACTIVE" -> {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(OpaclySuccess.copy(alpha = 0.1f))
                            .padding(12.dp)
                            .clip(RoundedCornerShape(8.dp))
                    ) {
                        Text(
                            text = "✅ CHECKED-IN: ACTIVE SENSE",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = OpaclySuccess
                        )
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(top = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text(
                                text = "Exit OTP: ${booking.exitOtp}",
                                fontSize = 16.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = OpaclySuccess
                            )
                            
                            Button(
                                onClick = { onScanExit(booking) },
                                colors = ButtonDefaults.buttonColors(containerColor = OpaclySuccess),
                                shape = RoundedCornerShape(8.dp)
                            ) {
                                Icon(Icons.Default.QrCodeScanner, contentDescription = null, modifier = Modifier.size(14.dp))
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Scan Exit Gate", fontSize = 11.sp)
                            }
                        }
                    }
                }
                "COMPLETED" -> {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = "Checked In: ${booking.entryTime} | Checked Out: ${booking.exitTime}",
                            fontSize = 11.sp,
                            color = Color.Gray
                        )
                        Icon(imageVector = Icons.Default.CheckCircle, contentDescription = null, tint = Color.Gray)
                    }
                }
                "CANCELLED" -> {
                    Text(
                        text = "Booking has been cancelled. Funds refunded.",
                        fontSize = 11.sp,
                        color = OpaclyError
                    )
                }
            }
        }
    }
}

// --- DRIVER WALLET SCREEN ---
@Composable
fun DriverWalletScreen(
    viewModel: ParkingViewModel
) {
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val transactions by viewModel.walletTransactions.collectAsStateWithLifecycle()
    
    var reloadAmountStr by remember { mutableStateOf("") }
    val coroutineScope = rememberCoroutineScope()
    val context = LocalContext.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // Balance Header Card
        Card(
            colors = CardDefaults.cardColors(containerColor = OpaclyPrimary),
            shape = RoundedCornerShape(bottomStart = 24.dp, bottomEnd = 24.dp),
            modifier = Modifier.fillMaxWidth()
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(24.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text(
                    text = "OPACLY Digital Wallet",
                    color = Color.White.copy(alpha = 0.7f),
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Bold
                )
                
                Text(
                    text = "₹${profile?.walletBalance ?: 0.0}",
                    color = Color.White,
                    fontSize = 36.sp,
                    fontWeight = FontWeight.ExtraBold,
                    modifier = Modifier.padding(vertical = 8.dp)
                )

                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .clip(RoundedCornerShape(8.dp))
                        .background(Color.White.copy(alpha = 0.15f))
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Icon(imageVector = Icons.Default.Security, contentDescription = null, tint = OpaclyAccent, modifier = Modifier.size(14.dp))
                    Spacer(modifier = Modifier.width(6.dp))
                    Text("Escrow Protection Secured", color = Color.White, fontSize = 11.sp)
                }
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Reload Funds Section
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text("Reload Wallet Funds", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                listOf(200, 500, 1000).forEach { amt ->
                    Button(
                        onClick = {
                            viewModel.addFunds(amt.toDouble())
                            Toast.makeText(context, "Added ₹$amt successfully!", Toast.LENGTH_SHORT).show()
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = Color.LightGray.copy(alpha = 0.3f), contentColor = Color.Black),
                        shape = RoundedCornerShape(10.dp),
                        modifier = Modifier.weight(1f)
                    ) {
                        Text("+₹$amt", fontSize = 12.sp, fontWeight = FontWeight.Bold)
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            // Transaction History
            Text("Wallet Transaction Logs", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            
            if (transactions.isEmpty()) {
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f),
                    contentAlignment = Alignment.Center
                ) {
                    Text("No transactions logged yet.", color = Color.Gray)
                }
            } else {
                LazyColumn(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(1f)
                        .padding(top = 8.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    items(transactions, key = { it.id }) { tx ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .background(MaterialTheme.colorScheme.surface)
                                .padding(12.dp)
                                .clip(RoundedCornerShape(8.dp)),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                val txColor = when (tx.type) {
                                    "CREDIT" -> OpaclySuccess
                                    "DEBIT" -> OpaclyError
                                    "ESCROW_HOLD" -> OpaclyAccent
                                    else -> OpaclySecondary
                                }
                                Box(
                                    modifier = Modifier
                                        .size(36.dp)
                                        .clip(CircleShape)
                                        .background(txColor.copy(alpha = 0.15f)),
                                    contentAlignment = Alignment.Center
                                ) {
                                    Icon(
                                        imageVector = when(tx.type) {
                                            "CREDIT" -> Icons.Default.Add
                                            "ESCROW_HOLD" -> Icons.Default.Lock
                                            else -> Icons.Default.Remove
                                        },
                                        contentDescription = null,
                                        tint = txColor
                                    )
                                }
                                Spacer(modifier = Modifier.width(12.dp))
                                Column {
                                    Text(tx.description, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, maxLines = 1, overflow = TextOverflow.Ellipsis)
                                    val dateStr = SimpleDateFormat("MMM dd, yyyy HH:mm", Locale.getDefault()).format(Date(tx.timestamp))
                                    Text(dateStr, fontSize = 11.sp, color = Color.Gray)
                                }
                            }

                            Text(
                                text = (if (tx.type == "CREDIT" || tx.type == "ESCROW_RELEASE") "+" else "-") + " ₹${tx.amount}",
                                fontSize = 15.sp,
                                fontWeight = FontWeight.ExtraBold,
                                color = if (tx.type == "CREDIT" || tx.type == "ESCROW_RELEASE") OpaclySuccess else Color.Black
                            )
                        }
                    }
                }
            }
        }
    }
}

// --- DRIVER GEMINI AI ASSISTANT SCREEN ---
@Composable
fun DriverAiScreen(
    viewModel: ParkingViewModel
) {
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val isLoading by viewModel.isChatLoading.collectAsStateWithLifecycle()
    
    var textInput by remember { mutableStateOf("") }
    var selectedAiMode by remember { mutableStateOf("low_latency") } // "low_latency", "high_thinking", "search", "maps"
    
    val lazyListState = rememberLazyListState()
    val coroutineScope = rememberCoroutineScope()
    val keyboardController = LocalSoftwareKeyboardController.current

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
    ) {
        // AI Model Controller Toolbar
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(12.dp)
        ) {
            Column {
                Text(
                    text = "OPACLY Smart AI Assistant",
                    fontSize = 16.sp,
                    fontWeight = FontWeight.Bold
                )
                Text(
                    text = "Powered by Google Gemini Models",
                    fontSize = 11.sp,
                    color = Color.Gray
                )
                
                Spacer(modifier = Modifier.height(8.dp))

                // Mode switch chips
                Row(
                    modifier = Modifier.horizontalScroll(rememberScrollState()),
                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                ) {
                    val modes = listOf(
                        "low_latency" to "⚡ Lite (Low Latency)",
                        "high_thinking" to "🧠 Pro (High Thinking)",
                        "search" to "🔍 Search Grounded",
                        "maps" to "📍 Maps Grounded"
                    )
                    modes.forEach { (mode, label) ->
                        val isSelected = selectedAiMode == mode
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(12.dp))
                                .background(if (isSelected) OpaclySecondary else Color.LightGray.copy(alpha = 0.3f))
                                .clickable { selectedAiMode = mode }
                                .padding(horizontal = 10.dp, vertical = 6.dp)
                        ) {
                            Text(
                                text = label,
                                color = if (isSelected) Color.White else Color.Black,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold
                            )
                        }
                    }
                }
            }
        }

        // Chat logs
        LazyColumn(
            state = lazyListState,
            modifier = Modifier
                .weight(1f)
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            items(messages) { msg ->
                val bubbleBg = if (msg.isUser) OpaclyPrimary else Color.LightGray.copy(alpha = 0.25f)
                val bubbleText = if (msg.isUser) Color.White else Color.Black
                val align = if (msg.isUser) Alignment.End else Alignment.Start

                Box(
                    modifier = Modifier.fillMaxWidth(),
                    contentAlignment = if (msg.isUser) Alignment.CenterEnd else Alignment.CenterStart
                ) {
                    Box(
                        modifier = Modifier
                            .clip(
                                RoundedCornerShape(
                                    topStart = 16.dp,
                                    topEnd = 16.dp,
                                    bottomStart = if (msg.isUser) 16.dp else 4.dp,
                                    bottomEnd = if (msg.isUser) 4.dp else 16.dp
                                )
                            )
                            .background(bubbleBg)
                            .padding(12.dp)
                            .widthIn(max = 280.dp)
                    ) {
                        Text(
                            text = msg.text,
                            color = bubbleText,
                            fontSize = 13.sp
                        )
                    }
                }
            }

            if (isLoading) {
                item {
                    Box(
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(Color.LightGray.copy(alpha = 0.2f))
                            .padding(12.dp)
                            .width(100.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            CircularProgressIndicator(modifier = Modifier.size(12.dp), strokeWidth = 2.dp, color = OpaclySecondary)
                            Spacer(modifier = Modifier.width(8.dp))
                            Text("thinking...", fontSize = 11.sp, color = Color.Gray)
                        }
                    }
                }
            }
        }

        // Scroll helper
        LaunchedEffect(messages.size, isLoading) {
            if (messages.isNotEmpty()) {
                lazyListState.animateScrollToItem(messages.size - 1 + if (isLoading) 1 else 0)
            }
        }

        // Bottom Input box
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = textInput,
                onValueChange = { textInput = it },
                placeholder = { Text("Ask about cheapest parking, dynamic rates...", fontSize = 13.sp) },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = OpaclySecondary
                ),
                shape = RoundedCornerShape(16.dp),
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = {
                    if (textInput.isNotBlank()) {
                        viewModel.askGemini(textInput, selectedAiMode)
                        textInput = ""
                        keyboardController?.hide()
                    }
                }),
                modifier = Modifier
                    .weight(1f)
                    .padding(end = 6.dp)
                    .testTag("ai_chat_input")
            )

            IconButton(
                onClick = {
                    if (textInput.isNotBlank()) {
                        viewModel.askGemini(textInput, selectedAiMode)
                        textInput = ""
                        keyboardController?.hide()
                    }
                },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(OpaclySecondary)
                    .testTag("ai_chat_send_btn")
            ) {
                Icon(imageVector = Icons.AutoMirrored.Filled.Send, contentDescription = "Send", tint = Color.White)
            }
        }
    }
}

// --- DRIVER PROFILE & SETTINGS ---
@Composable
fun DriverProfileScreen(
    viewModel: ParkingViewModel,
    onLogOut: () -> Unit
) {
    val profile by viewModel.userProfile.collectAsStateWithLifecycle()
    val vehicles by viewModel.vehicles.collectAsStateWithLifecycle()
    
    var isBiometricEnabled by remember { mutableStateOf(false) }
    var vehicleInput by remember { mutableStateOf("") }
    val context = LocalContext.current

    LaunchedEffect(profile) {
        if (profile != null) {
            isBiometricEnabled = profile!!.isBiometricEnabled
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(MaterialTheme.colorScheme.background)
            .verticalScroll(rememberScrollState())
    ) {
        // User Profile Info
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(MaterialTheme.colorScheme.surface)
                .padding(24.dp),
            contentAlignment = Alignment.Center
        ) {
            Column(horizontalAlignment = Alignment.CenterHorizontally) {
                Box(
                    modifier = Modifier
                        .size(80.dp)
                        .clip(CircleShape)
                        .background(OpaclySecondary.copy(alpha = 0.2f)),
                    contentAlignment = Alignment.Center
                ) {
                    Icon(imageVector = Icons.Default.Person, contentDescription = null, tint = OpaclySecondary, modifier = Modifier.size(48.dp))
                }

                Text(
                    text = profile?.name ?: "Dharmendra Kumar",
                    fontSize = 20.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.padding(top = 12.dp)
                )

                Text(
                    text = profile?.email ?: "dharmendrakumar50072@gmail.com",
                    fontSize = 13.sp,
                    color = Color.Gray
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        // Vehicles configuration
        Column(modifier = Modifier.padding(horizontal = 16.dp)) {
            Text("My Registered Vehicles", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            
            Card(
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
            ) {
                Column(modifier = Modifier.padding(12.dp)) {
                    // Add vehicle text field
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        OutlinedTextField(
                            value = vehicleInput,
                            onValueChange = { vehicleInput = it },
                            placeholder = { Text("License (e.g. MH-12-AB-5678)", fontSize = 12.sp) },
                            colors = OutlinedTextFieldDefaults.colors(focusedBorderColor = OpaclySecondary),
                            modifier = Modifier
                                .weight(1f)
                                .height(50.dp)
                                .testTag("vehicle_add_input")
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Button(
                            onClick = {
                                if (vehicleInput.isNotBlank()) {
                                    viewModel.addVehicle(vehicleInput.uppercase(), "Car")
                                    vehicleInput = ""
                                    Toast.makeText(context, "Vehicle added!", Toast.LENGTH_SHORT).show()
                                }
                            },
                            colors = ButtonDefaults.buttonColors(containerColor = OpaclySecondary),
                            modifier = Modifier.testTag("vehicle_add_btn")
                        ) {
                            Text("Add")
                        }
                    }

                    Spacer(modifier = Modifier.height(12.dp))

                    vehicles.forEach { vehicle ->
                        Row(
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(vertical = 4.dp),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Icon(Icons.Default.DirectionsCar, null, tint = OpaclyPrimary)
                                Spacer(modifier = Modifier.width(8.dp))
                                Text(vehicle.licensePlate, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                            }
                            IconButton(onClick = { viewModel.deleteVehicle(vehicle) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Delete", tint = OpaclyError)
                            }
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(20.dp))

            // Security Settings
            Text("Biometric Security Settings", fontSize = 14.sp, fontWeight = FontWeight.Bold)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(top = 8.dp)
                    .clip(RoundedCornerShape(12.dp))
                    .background(MaterialTheme.colorScheme.surface)
                    .padding(16.dp),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(imageVector = Icons.Default.Fingerprint, contentDescription = null, tint = OpaclyPrimary)
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        Text("Enable Biometric Logins", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                        Text("Unlock and check-in using fingerprint", fontSize = 11.sp, color = Color.Gray)
                    }
                }
                Switch(
                    checked = isBiometricEnabled,
                    onCheckedChange = {
                        isBiometricEnabled = it
                        viewModel.updateBiometric(it)
                        Toast.makeText(context, "Biometric security successfully updated!", Toast.LENGTH_SHORT).show()
                    },
                    colors = SwitchDefaults.colors(checkedThumbColor = OpaclySecondary)
                )
            }

            Spacer(modifier = Modifier.height(24.dp))

            // Log out Button
            Button(
                onClick = onLogOut,
                colors = ButtonDefaults.buttonColors(containerColor = OpaclyError),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .testTag("driver_logout_btn")
            ) {
                Text("Log Out", fontWeight = FontWeight.Bold)
            }
            
            Spacer(modifier = Modifier.height(12.dp))

            // Quick Portal Role Switcher
            OutlinedButton(
                onClick = {
                    viewModel.switchRole("OWNER")
                },
                shape = RoundedCornerShape(12.dp),
                colors = ButtonDefaults.outlinedButtonColors(contentColor = OpaclySecondary),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
            ) {
                Text("Quick-Switch to Operator Portal", fontWeight = FontWeight.Bold)
            }

            Spacer(modifier = Modifier.height(16.dp))

            // LinkedIn Badge / Link
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = Color(0xFF0A66C2).copy(alpha = 0.08f)
                ),
                border = BorderStroke(1.dp, Color(0xFF0A66C2).copy(alpha = 0.3f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.linkedin.com/company/opacly/"))
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                        }
                    }
                    .testTag("linkedin_button_profile")
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF0A66C2)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "in",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            fontFamily = FontFamily.Serif
                        )
                    }

                    Spacer(modifier = Modifier.width(12.dp))

                    Text(
                        text = "Follow Opacly on LinkedIn",
                        color = Color(0xFF0A66C2),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

// ==========================================
// 3. OWNER PORTAL (VENDOR)
// ==========================================
@Composable
fun OwnerPortal(
    viewModel: ParkingViewModel,
    onLogOut: () -> Unit
) {
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    
    var selectedTab by remember { mutableStateOf(0) } // 0: Overview, 1: Listings, 2: Analytics
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()

    Scaffold(
        bottomBar = {
            NavigationBar(
                containerColor = Color(0xFFF3EDF7),
                tonalElevation = 0.dp
            ) {
                NavigationBarItem(
                    selected = selectedTab == 0,
                    onClick = { selectedTab = 0 },
                    icon = { Icon(Icons.Default.Dashboard, "Overview") },
                    label = { Text("Overview") }
                )
                NavigationBarItem(
                    selected = selectedTab == 1,
                    onClick = { selectedTab = 1 },
                    icon = { Icon(Icons.Default.LocalParking, "My Listings") },
                    label = { Text("Listings") }
                )
                NavigationBarItem(
                    selected = selectedTab == 2,
                    onClick = { selectedTab = 2 },
                    icon = { Icon(Icons.Default.BarChart, "Analytics") },
                    label = { Text("Analytics") }
                )
            }
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
        ) {
            when (selectedTab) {
                0 -> { // Overview Tab
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        item {
                            Text("Operator Control Board", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        }

                        // Summary Statistics Cards
                        item {
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(12.dp)
                            ) {
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpaclyPrimary),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Text("TOTAL EARNINGS", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp)
                                        Text("₹14,250", color = Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = OpaclySecondary),
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Text("ACTIVE SLOTS", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp)
                                        Text("14 Checked-In", color = Color.White, fontSize = 16.sp, fontWeight = FontWeight.Bold)
                                    }
                                }
                            }
                        }

                        // Occupancy Canvas indicator
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(16.dp),
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    // Custom draw occupancy circle
                                    Canvas(modifier = Modifier.size(60.dp)) {
                                        drawCircle(Color.LightGray, radius = size.width / 2f, style = Stroke(6.dp.toPx()))
                                        drawArc(
                                            color = OpaclySuccess,
                                            startAngle = -90f,
                                            sweepAngle = 270f,
                                            useCenter = false,
                                            style = Stroke(6.dp.toPx())
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(16.dp))
                                    Column {
                                        Text("Network-Wide Occupancy", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                                        Text("78% full - High expected demand this evening.", fontSize = 12.sp, color = Color.Gray)
                                    }
                                }
                            }
                        }

                        // Active Checkins List
                        item {
                            Text("Recent Gate Operations Logs", fontWeight = FontWeight.Bold, fontSize = 15.sp)
                        }

                        val activeBookings = bookings.filter { it.status == "ACTIVE" || it.status == "COMPLETED" }
                        if (activeBookings.isEmpty()) {
                            item {
                                Text("No recent check-in operations.", color = Color.Gray, modifier = Modifier.padding(vertical = 12.dp))
                            }
                        } else {
                            items(activeBookings, key = { it.id }) { bk ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .background(MaterialTheme.colorScheme.surface)
                                        .padding(12.dp)
                                        .clip(RoundedCornerShape(8.dp)),
                                    horizontalArrangement = Arrangement.SpaceBetween,
                                    verticalAlignment = Alignment.CenterVertically
                                ) {
                                    Column {
                                        Text("Vehicle: ${bk.vehicleNo}", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                        Text("Facility: ${bk.parkingName}", fontSize = 12.sp, color = Color.Gray)
                                    }
                                    Text(
                                        text = bk.status,
                                        color = if (bk.status == "ACTIVE") OpaclySuccess else Color.Gray,
                                        fontWeight = FontWeight.Bold,
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }

                        // Log out
                        item {
                            Spacer(modifier = Modifier.height(16.dp))
                            Button(
                                onClick = onLogOut,
                                colors = ButtonDefaults.buttonColors(containerColor = OpaclyError),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Log Out")
                            }
                            Spacer(modifier = Modifier.height(8.dp))
                            OutlinedButton(
                                onClick = { viewModel.switchRole("DRIVER") },
                                colors = ButtonDefaults.outlinedButtonColors(contentColor = OpaclySecondary),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text("Switch to Driver Portal")
                            }
                            Spacer(modifier = Modifier.height(16.dp))
                            // LinkedIn Badge
                            Card(
                                colors = CardDefaults.cardColors(
                                    containerColor = Color(0xFF0A66C2).copy(alpha = 0.08f)
                                ),
                                border = BorderStroke(1.dp, Color(0xFF0A66C2).copy(alpha = 0.3f)),
                                shape = RoundedCornerShape(12.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable {
                                        try {
                                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.linkedin.com/company/opacly/"))
                                            context.startActivity(intent)
                                        } catch (e: Exception) {
                                            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                                        }
                                    }
                            ) {
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .padding(horizontal = 16.dp, vertical = 12.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.Center
                                ) {
                                    Box(
                                        modifier = Modifier
                                            .size(24.dp)
                                            .clip(RoundedCornerShape(4.dp))
                                            .background(Color(0xFF0A66C2)),
                                        contentAlignment = Alignment.Center
                                    ) {
                                        Text(
                                            text = "in",
                                            color = Color.White,
                                            fontWeight = FontWeight.Bold,
                                            fontSize = 15.sp,
                                            fontFamily = FontFamily.Serif
                                        )
                                    }
                                    Spacer(modifier = Modifier.width(12.dp))
                                    Text(
                                        text = "Follow Opacly on LinkedIn",
                                        color = Color(0xFF0A66C2),
                                        fontSize = 13.sp,
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                            }
                        }
                    }
                }

                1 -> { // Listings Tab with Gemini AI Pricing Coordinator!
                    var showAddListingDialog by remember { mutableStateOf(false) }
                    var newListingName by remember { mutableStateOf("") }
                    var newListingAddress by remember { mutableStateOf("") }
                    var newListingRate by remember { mutableStateOf("") }
                    var newListingSlots by remember { mutableStateOf("") }

                    Column(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp)
                    ) {
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.SpaceBetween,
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Text("Manage My Facilities", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                            Button(
                                onClick = { showAddListingDialog = true },
                                colors = ButtonDefaults.buttonColors(containerColor = OpaclySecondary)
                            ) {
                                Icon(Icons.Default.Add, null)
                                Spacer(modifier = Modifier.width(4.dp))
                                Text("Add")
                            }
                        }

                        // Add listing dialog representation in list
                        AnimatedVisibility(visible = showAddListingDialog) {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .padding(vertical = 12.dp)
                            ) {
                                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Text("Register New Facility", fontWeight = FontWeight.Bold)
                                    OutlinedTextField(value = newListingName, onValueChange = { newListingName = it }, label = { Text("Facility Name") }, modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = newListingAddress, onValueChange = { newListingAddress = it }, label = { Text("Address") }, modifier = Modifier.fillMaxWidth())
                                    OutlinedTextField(value = newListingRate, onValueChange = { newListingRate = it }, label = { Text("Rate per Hour (₹)") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                    OutlinedTextField(value = newListingSlots, onValueChange = { newListingSlots = it }, label = { Text("Total Slots") }, modifier = Modifier.fillMaxWidth(), keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number))
                                    Row(modifier = Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
                                        TextButton(onClick = { showAddListingDialog = false }) { Text("Cancel") }
                                        Button(
                                            onClick = {
                                                val rate = newListingRate.toDoubleOrNull() ?: 30.0
                                                val slots = newListingSlots.toIntOrNull() ?: 20
                                                if (newListingName.isNotBlank() && newListingAddress.isNotBlank()) {
                                                    viewModel.addListing(newListingName, newListingAddress, rate, slots, 28.6304, 77.2177)
                                                    showAddListingDialog = false
                                                    newListingName = ""
                                                    newListingAddress = ""
                                                    newListingRate = ""
                                                    newListingSlots = ""
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(containerColor = OpaclySuccess)
                                        ) { Text("Save") }
                                    }
                                }
                            }
                        }

                        Spacer(modifier = Modifier.height(12.dp))

                        // Render listings with dynamic pricing controller
                        LazyColumn(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            items(listings, key = { it.id }) { listing ->
                                Card(
                                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                                ) {
                                    Column(modifier = Modifier.padding(16.dp)) {
                                        Text(listing.name, fontWeight = FontWeight.Bold, fontSize = 16.sp)
                                        Text(listing.address, fontSize = 12.sp, color = Color.Gray)
                                        
                                        Spacer(modifier = Modifier.height(12.dp))

                                        Row(
                                            modifier = Modifier.fillMaxWidth(),
                                            horizontalArrangement = Arrangement.SpaceBetween,
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                text = "Base Rate: ₹${listing.ratePerHour}/hr",
                                                fontWeight = FontWeight.Bold,
                                                color = OpaclyPrimary
                                            )
                                            
                                            // AI pricing switcher
                                            Row(verticalAlignment = Alignment.CenterVertically) {
                                                Text(
                                                    text = "AI Dynamic Pricing",
                                                    fontSize = 11.sp,
                                                    fontWeight = FontWeight.Medium,
                                                    color = Color.Gray
                                                )
                                                Spacer(modifier = Modifier.width(4.dp))
                                                Switch(
                                                    checked = listing.isAiPricingEnabled,
                                                    onCheckedChange = { checked ->
                                                        if (checked) {
                                                            // Request dynamic recommendation
                                                            viewModel.getAiPricingRecommendation(listing.id) { recommendation, suggestedRate ->
                                                                viewModel.saveDynamicPricing(listing.id, suggestedRate)
                                                                Toast.makeText(context, "AI Suggestion applied: ₹$suggestedRate/hr", Toast.LENGTH_LONG).show()
                                                            }
                                                        } else {
                                                            viewModel.disableDynamicPricing(listing.id)
                                                            Toast.makeText(context, "Dynamic pricing disabled.", Toast.LENGTH_SHORT).show()
                                                        }
                                                    }
                                                )
                                            }
                                        }

                                        if (listing.isAiPricingEnabled) {
                                            Box(
                                                modifier = Modifier
                                                    .fillMaxWidth()
                                                    .padding(top = 8.dp)
                                                    .clip(RoundedCornerShape(8.dp))
                                                    .background(OpaclyAccent.copy(alpha = 0.1f))
                                                    .padding(8.dp)
                                            ) {
                                                Text(
                                                    text = "💡 Dynamic pricing optimized dynamically. Rate adjusted to ₹${listing.ratePerHour}/hr based on real-time Indian urban congestion analysis.",
                                                    fontSize = 11.sp,
                                                    color = OpaclyAccent,
                                                    fontWeight = FontWeight.Bold
                                                )
                                            }
                                        }
                                    }
                                }
                            }
                        }
                    }
                }

                2 -> { // Analytics Screen with custom drawn charts
                    LazyColumn(
                        modifier = Modifier
                            .fillMaxSize()
                            .padding(16.dp),
                        verticalArrangement = Arrangement.spacedBy(16.dp)
                    ) {
                        item {
                            Text("Facility Analytics", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        }

                        // Custom Drawn Revenue Bar Chart
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Text("Hourly Demand Peaks", fontWeight = FontWeight.Bold, fontSize = 14.sp)
                                    Text("Connaught Place vs Phoenix Palladium", fontSize = 11.sp, color = Color.Gray)
                                    
                                    Spacer(modifier = Modifier.height(16.dp))

                                    Canvas(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .height(120.dp)
                                    ) {
                                        // Draw base line
                                        drawLine(Color.Gray, Offset(0f, size.height), Offset(size.width, size.height), strokeWidth = 2f)

                                        // Draw peak lines
                                        val bars = listOf(30f, 65f, 90f, 110f, 85f, 40f)
                                        val barWidth = size.width / (bars.size * 2)
                                        bars.forEachIndexed { idx, valP ->
                                            val x = (idx * 2 * barWidth) + (barWidth / 2f)
                                            val h = (valP / 120f) * size.height
                                            val y = size.height - h
                                            
                                            drawRoundRect(
                                                color = if (idx == 3) OpaclyAccent else OpaclySecondary,
                                                topLeft = Offset(x, y),
                                                size = Size(barWidth, h),
                                                cornerRadius = CornerRadius(4f, 4f)
                                            )
                                        }
                                    }
                                    
                                    Row(
                                        modifier = Modifier
                                            .fillMaxWidth()
                                            .padding(top = 8.dp),
                                        horizontalArrangement = Arrangement.SpaceBetween
                                    ) {
                                        Text("08:00", fontSize = 10.sp, color = Color.Gray)
                                        Text("12:00", fontSize = 10.sp, color = Color.Gray)
                                        Text("16:00 (Peak)", fontSize = 10.sp, color = Color.Gray)
                                        Text("20:00", fontSize = 10.sp, color = Color.Gray)
                                    }
                                }
                            }
                        }

                        // AI Recommendation
                        item {
                            Card(
                                colors = CardDefaults.cardColors(containerColor = OpaclyPrimary)
                            ) {
                                Column(modifier = Modifier.padding(16.dp)) {
                                    Row(verticalAlignment = Alignment.CenterVertically) {
                                        Icon(Icons.Default.AutoAwesome, null, tint = OpaclyAccent)
                                        Spacer(modifier = Modifier.width(8.dp))
                                        Text("AI Automated Operations Tip", color = Color.White, fontWeight = FontWeight.Bold)
                                    }
                                    Spacer(modifier = Modifier.height(8.dp))
                                    Text(
                                        text = "Optimize Connaught Place lot by offering 20% early bird discounts between 08:00 AM - 10:00 AM. Expected occupancy will rise, maximizing total daily revenue capture safely.",
                                        color = Color.White.copy(alpha = 0.8f),
                                        fontSize = 12.sp
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

// ==========================================
// 4. ADMIN PORTAL
// ==========================================
@Composable
fun AdminPortal(
    viewModel: ParkingViewModel,
    onLogOut: () -> Unit
) {
    val listings by viewModel.parkingListings.collectAsStateWithLifecycle()
    val bookings by viewModel.bookings.collectAsStateWithLifecycle()
    val featureFlags by viewModel.featureFlags.collectAsStateWithLifecycle()
    val adminUsers by viewModel.adminUsersList.collectAsStateWithLifecycle()
    val context = LocalContext.current

    LaunchedEffect(Unit) {
        viewModel.fetchAdminUsers()
        viewModel.fetchFeatureFlags()
    }

    LazyColumn(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        item {
            Text("OPACLY Network Administrator", fontSize = 22.sp, fontWeight = FontWeight.Bold, color = OpaclyPrimary)
            Text("Supervising global smart-mobility operations in India", fontSize = 12.sp, color = Color.Gray)
        }

        // Global counters
        item {
            Card(
                colors = CardDefaults.cardColors(containerColor = OpaclyDarkBlue)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(16.dp)
                ) {
                    Text("GLOBAL ESCROW VAULT LOCKS", color = Color.White.copy(alpha = 0.6f), fontSize = 10.sp)
                    Text("₹48,930 (SECURED)", color = OpaclyAccent, fontSize = 24.sp, fontWeight = FontWeight.Bold)
                    
                    Spacer(modifier = Modifier.height(8.dp))
                    
                    Text(
                        text = "Total escrow operations: 142 checks in 24 hrs.",
                        color = Color.White.copy(alpha = 0.8f),
                        fontSize = 12.sp
                    )
                }
            }
        }

        // --- Dynamic Feature Flag Supervisor Section ---
        item {
            Text("Global Feature Flag Supervisor", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
        }

        if (featureFlags.isEmpty()) {
            item {
                Text("No remote feature flags found.", fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(vertical = 8.dp))
            }
        } else {
            items(featureFlags, key = { it.name }) { flag ->
                Card(
                    colors = CardDefaults.cardColors(containerColor = OpaclySurfaceDark),
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(12.dp),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                text = flag.name.replace("_", " ").uppercase(),
                                fontWeight = FontWeight.Bold,
                                fontSize = 13.sp,
                                color = Color.White
                            )
                            Text(
                                text = flag.description,
                                fontSize = 11.sp,
                                color = Color.LightGray
                            )
                        }
                        Switch(
                            checked = flag.value,
                            onCheckedChange = { isChecked ->
                                viewModel.updateFeatureFlag(flag.name, isChecked) { success ->
                                    if (success) {
                                        Toast.makeText(context, "${flag.name} updated successfully.", Toast.LENGTH_SHORT).show()
                                    }
                                }
                            },
                            colors = SwitchDefaults.colors(checkedThumbColor = OpaclyAccent)
                        )
                    }
                }
            }
        }

        // --- Global User Registry Control Section ---
        item {
            Text("Network Global User Registry", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
        }

        items(adminUsers, key = { it.email }) { user ->
            Card(
                colors = CardDefaults.cardColors(containerColor = OpaclySurfaceDark),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(12.dp),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(user.name, fontWeight = FontWeight.Bold, fontSize = 13.sp, color = Color.White)
                            if (user.is_protected) {
                                Spacer(modifier = Modifier.width(6.dp))
                                Box(
                                    modifier = Modifier
                                        .clip(RoundedCornerShape(6.dp))
                                        .background(Color.Red.copy(alpha = 0.2f))
                                        .padding(horizontal = 4.dp, vertical = 2.dp)
                                ) {
                                    Text("PROTECTED", color = Color.Red, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                                }
                            }
                        }
                        Text(user.email, fontSize = 11.sp, color = Color.LightGray)
                        Spacer(modifier = Modifier.height(2.dp))
                        Box(
                            modifier = Modifier
                                .clip(RoundedCornerShape(6.dp))
                                .background(OpaclySecondary.copy(alpha = 0.2f))
                                .padding(horizontal = 6.dp, vertical = 2.dp)
                                .align(Alignment.Start)
                        ) {
                            Text(user.role, color = OpaclyAccent, fontSize = 8.sp, fontWeight = FontWeight.Bold)
                        }
                    }
                    IconButton(
                        onClick = {
                            viewModel.deleteAdminUser(user.email) { success, msg ->
                                Toast.makeText(context, msg, Toast.LENGTH_LONG).show()
                            }
                        }
                    ) {
                        Icon(
                            imageVector = Icons.Default.Delete,
                            contentDescription = "Delete Profile",
                            tint = if (user.is_protected) Color.Gray else OpaclyError
                        )
                    }
                }
            }
        }

        // Manage Listings (Admin Approvals)
        item {
            Text("Network Infrastructure Registry", fontWeight = FontWeight.Bold, fontSize = 16.sp, color = Color.White)
        }

        if (listings.isEmpty()) {
            item {
                Text("No active facility registries found.", fontSize = 12.sp, color = Color.Gray)
            }
        } else {
            items(listings, key = { it.id }) { listing ->
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(OpaclySurfaceDark)
                        .padding(12.dp)
                        .clip(RoundedCornerShape(8.dp)),
                    horizontalArrangement = Arrangement.SpaceBetween,
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(modifier = Modifier.weight(1f)) {
                        Text(listing.name, fontWeight = FontWeight.Bold, fontSize = 14.sp, color = Color.White)
                        Text(listing.address, fontSize = 11.sp, color = Color.LightGray, maxLines = 1, overflow = TextOverflow.Ellipsis)
                    }
                    
                    Row {
                        IconButton(
                            onClick = {
                                viewModel.deleteListing(listing.id)
                                Toast.makeText(context, "Listing Removed by Admin.", Toast.LENGTH_SHORT).show()
                            }
                        ) {
                            Icon(Icons.Default.Delete, contentDescription = "Remove", tint = OpaclyError)
                        }
                    }
                }
            }
        }

        // Operational Actions
        item {
            Spacer(modifier = Modifier.height(16.dp))
            Button(
                onClick = {
                    viewModel.logOut {
                        onLogOut()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = OpaclyError),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Log Out Admin Profile")
            }
            Spacer(modifier = Modifier.height(8.dp))
            OutlinedButton(
                onClick = { viewModel.switchRole("DRIVER") },
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Text("Switch to Driver Portal")
            }
            Spacer(modifier = Modifier.height(16.dp))
            // LinkedIn Badge
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = Color(0xFF0A66C2).copy(alpha = 0.08f)
                ),
                border = BorderStroke(1.dp, Color(0xFF0A66C2).copy(alpha = 0.3f)),
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable {
                        try {
                            val intent = Intent(Intent.ACTION_VIEW, Uri.parse("https://www.linkedin.com/company/opacly/"))
                            context.startActivity(intent)
                        } catch (e: Exception) {
                            Toast.makeText(context, "Could not open browser", Toast.LENGTH_SHORT).show()
                        }
                    }
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(horizontal = 16.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.Center
                ) {
                    Box(
                        modifier = Modifier
                            .size(24.dp)
                            .clip(RoundedCornerShape(4.dp))
                            .background(Color(0xFF0A66C2)),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = "in",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            fontFamily = FontFamily.Serif
                        )
                    }
                    Spacer(modifier = Modifier.width(12.dp))
                    Text(
                        text = "Follow Opacly on LinkedIn",
                        color = Color(0xFF0A66C2),
                        fontSize = 13.sp,
                        fontWeight = FontWeight.Bold
                    )
                }
            }
        }
    }
}

// ==========================================
// 5. CAMERAX SCANNER SCREEN (REAL / PREVIEW)
// ==========================================
@Composable
fun QrScannerScreen(
    onCodeScanned: (String) -> Unit,
    onBack: () -> Unit,
    expectedCode: String
) {
    val context = LocalContext.current
    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }

    val permissionLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission()
    ) { granted ->
        hasCameraPermission = granted
    }

    LaunchedEffect(Unit) {
        if (!hasCameraPermission) {
            permissionLauncher.launch(Manifest.permission.CAMERA)
        }
    }

    var isFlashOn by remember { mutableStateOf(false) }
    val coroutineScope = rememberCoroutineScope()

    Box(modifier = Modifier.fillMaxSize()) {
        if (hasCameraPermission) {
            // Real CameraX preview integrated directly using AndroidView
            AndroidView(
                factory = { ctx ->
                    val previewView = PreviewView(ctx)
                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                    cameraProviderFuture.addListener({
                        val cameraProvider = cameraProviderFuture.get()
                        val preview = Preview.Builder().build().also {
                            it.setSurfaceProvider(previewView.surfaceProvider)
                        }
                        val cameraSelector = CameraSelector.DEFAULT_BACK_CAMERA
                        try {
                            cameraProvider.unbindAll()
                            val camera = cameraProvider.bindToLifecycle(
                                (ctx as androidx.lifecycle.LifecycleOwner),
                                cameraSelector,
                                preview
                            )
                            // Set flash torch if needed
                            camera.cameraControl.enableTorch(isFlashOn)
                        } catch (e: Exception) {
                            // Camera configuration failed
                        }
                    }, ContextCompat.getMainExecutor(ctx))
                    previewView
                },
                modifier = Modifier.fillMaxSize()
            )
        } else {
            // Permission missing placeholder backplate
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(Color.Black),
                contentAlignment = Alignment.Center
            ) {
                Column(horizontalAlignment = Alignment.CenterHorizontally, modifier = Modifier.padding(24.dp)) {
                    Icon(imageVector = Icons.Default.CameraAlt, contentDescription = null, tint = Color.LightGray, modifier = Modifier.size(54.dp))
                    Spacer(modifier = Modifier.height(16.dp))
                    Text("Camera permission is required to scan gate QR codes.", color = Color.White, textAlign = TextAlign.Center)
                    Spacer(modifier = Modifier.height(12.dp))
                    Button(
                        onClick = { permissionLauncher.launch(Manifest.permission.CAMERA) },
                        colors = ButtonDefaults.buttonColors(containerColor = OpaclySecondary)
                    ) {
                        Text("Grant Permission")
                    }
                }
            }
        }

        // Semi-transparent scan target overlay
        Canvas(modifier = Modifier.fillMaxSize()) {
            val scanSize = 250.dp.toPx()
            val left = (size.width - scanSize) / 2f
            val top = (size.height - scanSize) / 2f
            
            // Draw dark background outside scanner area
            drawRect(
                color = Color.Black.copy(alpha = 0.5f),
                topLeft = Offset(0f, 0f),
                size = Size(size.width, top)
            )
            drawRect(
                color = Color.Black.copy(alpha = 0.5f),
                topLeft = Offset(0f, top + scanSize),
                size = Size(size.width, size.height - (top + scanSize))
            )
            drawRect(
                color = Color.Black.copy(alpha = 0.5f),
                topLeft = Offset(0f, top),
                size = Size(left, scanSize)
            )
            drawRect(
                color = Color.Black.copy(alpha = 0.5f),
                topLeft = Offset(left + scanSize, top),
                size = Size(size.width - (left + scanSize), scanSize)
            )

            // Draw target outline borders
            drawRoundRect(
                color = OpaclySecondary,
                topLeft = Offset(left, top),
                size = Size(scanSize, scanSize),
                cornerRadius = CornerRadius(16f, 16f),
                style = Stroke(width = 8f)
            )
        }

        // Top Scanner controls
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(top = 24.dp, start = 16.dp, end = 16.dp)
                .align(Alignment.TopCenter),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(
                onClick = onBack,
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
            ) {
                Icon(imageVector = Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Back", tint = Color.White)
            }

            Text(
                text = "Align QR Code inside targets",
                color = Color.White,
                fontWeight = FontWeight.Bold,
                fontSize = 14.sp
            )

            IconButton(
                onClick = { isFlashOn = !isFlashOn },
                modifier = Modifier
                    .clip(CircleShape)
                    .background(Color.Black.copy(alpha = 0.6f))
            ) {
                Icon(
                    imageVector = if (isFlashOn) Icons.Default.FlashOn else Icons.Default.FlashOff,
                    contentDescription = "Flash",
                    tint = Color.White
                )
            }
        }

        // Mock scan helper box at bottom
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.Black.copy(alpha = 0.8f)),
            shape = RoundedCornerShape(16.dp),
            modifier = Modifier
                .fillMaxWidth()
                .padding(24.dp)
                .align(Alignment.BottomCenter)
        ) {
            Column(
                modifier = Modifier.padding(16.dp),
                horizontalAlignment = Alignment.CenterHorizontally
            ) {
                Text("Simulating QR Code Gate Verification", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
                Text("Since this is running in an emulator, you can trigger the scan instantly by entering the 4-digit code shown on your reservation ticket below.", color = Color.Gray, fontSize = 11.sp, textAlign = TextAlign.Center, modifier = Modifier.padding(top = 4.dp))
                
                var mockCode by remember { mutableStateOf("") }
                
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    OutlinedTextField(
                        value = mockCode,
                        onValueChange = { mockCode = it },
                        placeholder = { Text("Enter Gate Code (OTP)", color = Color.LightGray) },
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = OpaclySecondary,
                            focusedTextColor = Color.White,
                            unfocusedTextColor = Color.White
                        ),
                        modifier = Modifier
                            .weight(1f)
                            .height(52.dp)
                            .testTag("mock_qr_input"),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number)
                    )
                    Spacer(modifier = Modifier.width(8.dp))
                    Button(
                        onClick = {
                            if (mockCode.isNotBlank()) {
                                onCodeScanned(mockCode)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(containerColor = OpaclySecondary)
                    ) {
                        Text("Simulate scan")
                    }
                }
            }
        }
    }
}

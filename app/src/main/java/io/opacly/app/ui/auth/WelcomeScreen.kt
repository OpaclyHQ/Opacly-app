package io.opacly.app.ui.auth

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.RadioButtonUnchecked
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.BuildConfig
import io.opacly.app.R
import io.opacly.app.data.UserProfile
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.security.PasswordPolicy
import io.opacly.app.data.security.StorageFailure
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.RegistrationResult
import io.opacly.app.ui.SessionFailure
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.components.LegalDocumentDialog
import io.opacly.app.ui.components.OpaclyLogo
import io.opacly.app.ui.components.OpaclyLogoSize
import io.opacly.app.ui.components.ThemeToggle
import io.opacly.app.ui.theme.*

internal fun allowedSignInPresets(debugBuild: Boolean, quickFillEnabled: Boolean) =
    if (debugBuild && quickFillEnabled) signInPresets else emptyList()

private data class AuthFeedback(val message: String, val accepted: Boolean = false)

@Composable
fun WelcomeScreen(
    viewModel: ParkingViewModel,
    onTryDemo: (() -> Unit)? = null
) {
    val isDarkMode by viewModel.isDarkMode.collectAsStateWithLifecycle()
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()
    val failure by viewModel.sessionFailure.collectAsStateWithLifecycle()
    val authError by viewModel.authError.collectAsStateWithLifecycle()
    val authPending by viewModel.isAuthLoading.collectAsStateWithLifecycle()
    val canRetrySession by viewModel.canRetrySession.collectAsStateWithLifecycle()
    WelcomeContent(
        isDarkMode = isDarkMode,
        onToggleTheme = viewModel::setDarkMode,
        quickFillEnabled = policy.quickFill,
        onRegister = viewModel::registerUser,
        onLogin = viewModel::loginUser,
        authPending = authPending,
        authError = authError,
        onClearAuthError = viewModel::clearAuthError,
        onForgotPassword = viewModel::requestPasswordReset,
        sessionFailure = failure,
        canRetrySession = canRetrySession,
        onRetry = viewModel::retrySession,
        onTryDemo = onTryDemo
    )
}

@Composable
internal fun WelcomeContent(
    isDarkMode: Boolean,
    onToggleTheme: (Boolean) -> Unit,
    quickFillEnabled: Boolean,
    onRegister: (RegisterRequest, (RegistrationResult) -> Unit) -> Unit,
    onLogin: (String, String, (UserProfile?) -> Unit) -> Unit,
    sessionFailure: SessionFailure? = null,
    onRetry: () -> Unit = {},
    authError: String? = null,
    onClearAuthError: () -> Unit = {},
    onForgotPassword: ((String, (Boolean, String) -> Unit) -> Unit)? = null,
    authPending: Boolean = false,
    canRetrySession: Boolean = false,
    onTryDemo: (() -> Unit)? = null,
    onLoginSuccess: (String, String) -> Unit = { _, _ -> }
) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors

    var isRegisterMode by remember { mutableStateOf(false) }

    // Sign In states (empty by default; never pre-fill demo credentials)
    var email by remember { mutableStateOf("") }
    var password by remember { mutableStateOf("") }
    var showPassword by remember { mutableStateOf(false) }

    // Register states
    var regEmail by remember { mutableStateOf("") }
    var regPassword by remember { mutableStateOf("") }
    var showRegPassword by remember { mutableStateOf(false) }
    var regName by remember { mutableStateOf("") }
    var regRole by remember { mutableStateOf("DRIVER") }
    var regVendorType by remember { mutableStateOf("Independent") }
    var regAcceptedTerms by remember { mutableStateOf(false) }
    var regError by remember { mutableStateOf<String?>(null) }

    // Interactive LoginWatcher concierge focus & mood tracking
    var watcherFocus by remember { mutableStateOf("idle") }

    var showLegalDialog by remember { mutableStateOf<String?>(null) }
    var feedback by remember { mutableStateOf<AuthFeedback?>(null) }
    var submitting by remember { mutableStateOf(false) }
    val isAuthenticating = submitting || authPending

    val activeErrorText = when {
        !isRegisterMode -> authError?.takeIf { it.isNotBlank() } ?: feedback?.takeIf { !it.accepted }?.message
        else -> regError?.takeIf { it.isNotBlank() }
    }
    val watcherMood = when {
        isAuthenticating -> WatcherMood.LOADING
        activeErrorText != null -> WatcherMood.ERROR
        watcherFocus == "password" -> if (if (isRegisterMode) showRegPassword else showPassword) {
            WatcherMood.PEEK
        } else {
            WatcherMood.PASSWORD
        }
        watcherFocus == "watching" -> WatcherMood.WATCHING
        feedback?.accepted == true && !isRegisterMode -> WatcherMood.SUCCESS
        else -> WatcherMood.IDLE
    }

    fun clearFeedback() {
        feedback = null
        onClearAuthError()
    }

    if (showLegalDialog != null) {
        LegalDocumentDialog(docType = showLegalDialog!!, onDismiss = { showLegalDialog = null })
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
            .imePadding()
            .verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp, vertical = 16.dp),
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        // Top Editorial Header matching HeroSection.jsx
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(bottom = 14.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(modifier = Modifier.testTag("app_logo_canvas")) {
                OpaclyLogo(
                    size = OpaclyLogoSize.SM,
                    framed = true,
                    showWordmark = true
                )
            }

            ThemeToggle(
                isDarkMode = isDarkMode,
                onToggle = onToggleTheme
            )
        }

        HorizontalDivider(color = colors.borderDefault, thickness = 1.dp)

        Spacer(modifier = Modifier.height(24.dp))

        // Website Hero Headline & Subtitle
        Text(
            text = "OPACLY: Smart Parking for Smart Cities",
            fontFamily = GeistFontFamily,
            fontWeight = FontWeight.ExtraBold,
            fontSize = 30.sp,
            lineHeight = 34.sp,
            letterSpacing = (-0.6).sp,
            color = colors.brandPurpleText,
            textAlign = TextAlign.Center,
            modifier = Modifier.testTag("welcome_app_title")
        )

        Spacer(modifier = Modifier.height(10.dp))

        Text(
            text = "Book nearby parking spaces easily and avoid wasting time searching for slots.",
            fontFamily = InterFontFamily,
            fontWeight = FontWeight.Medium,
            fontSize = 15.sp,
            lineHeight = 22.sp,
            color = colors.textSecondary,
            textAlign = TextAlign.Center
        )

        Spacer(modifier = Modifier.height(20.dp))

        // Crisp Unblurred Hero Showcase Card matching HeroSection.jsx
        Surface(
            shape = OpaclyShapes.CardShapeLarge,
            color = colors.surfaceDefault,
            border = BorderStroke(1.dp, colors.borderDefault),
            shadowElevation = if (colors.isDark) 0.dp else 4.dp,
            modifier = Modifier.fillMaxWidth()
        ) {
            Column {
                Image(
                    painter = painterResource(id = R.drawable.hero_parking_bay),
                    contentDescription = "OPACLY Smart Parking Bay",
                    contentScale = ContentScale.Crop,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(168.dp)
                )
                Column(modifier = Modifier.padding(14.dp)) {
                    Text(
                        text = "SMART PARKING ECOSYSTEM",
                        fontFamily = JetBrainsMonoFontFamily,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                        letterSpacing = 1.4.sp,
                        color = colors.brandTeal
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        TrustPill("OTP entry & exit", modifier = Modifier.weight(1f))
                        TrustPill("Wallet payments", modifier = Modifier.weight(1f))
                    }
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LoginWatcher(
            mood = watcherMood,
            isRegisterMode = isRegisterMode,
            errorText = activeErrorText
        )

        // Sign In / Register Card
        GlassCard(
            modifier = Modifier.fillMaxWidth(),
            shape = OpaclyShapes.CardShapeLarge,
            containerColor = colors.surfaceDefault,
            borderColor = colors.borderDefault,
            testTag = "login_card"
        ) {
            if (sessionFailure != null) {
                val message = when (sessionFailure) {
                    SessionFailure.ApiInitialization -> "Secure connection setup failed. Check the app configuration and retry."
                    is SessionFailure.Storage -> when (sessionFailure.reason) {
                        StorageFailure.MISSING, StorageFailure.DECRYPTION, StorageFailure.INVALIDATED ->
                            "Your saved session is no longer valid. Please sign in again."
                        StorageFailure.KEYSTORE -> "Secure storage is unavailable. Unlock your device and retry."
                        StorageFailure.ENCRYPTION, StorageFailure.PERSISTENCE ->
                            "Your session could not be saved securely. Please sign in again."
                    }
                }
                Text(
                    message,
                    color = colors.sysError,
                    modifier = Modifier
                        .semantics { liveRegion = LiveRegionMode.Assertive }
                        .testTag("session_failure")
                )
            }
            if (sessionFailure != null || canRetrySession) {
                TextButton(
                    onClick = {
                        password = ""
                        regPassword = ""
                        clearFeedback()
                        onRetry()
                    },
                    enabled = !isAuthenticating
                ) { Text(if (canRetrySession) "Retry session verification" else "Retry session setup") }
            }
            // Mode Switcher
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(OpaclyShapes.InputShape)
                    .background(colors.surfaceElevated)
                    .border(1.dp, colors.borderDefault, OpaclyShapes.InputShape)
                    .padding(4.dp)
            ) {
                listOf(false to "Sign In", true to "Register").forEach { (registerTab, label) ->
                    val active = isRegisterMode == registerTab
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .clip(RoundedCornerShape(6.dp))
                            .background(if (active) colors.brandPurple else Color.Transparent)
                            .clickable(enabled = !isAuthenticating) {
                                if (isRegisterMode != registerTab) {
                                    password = ""
                                    regPassword = ""
                                    showPassword = false
                                    showRegPassword = false
                                    watcherFocus = "idle"
                                    regError = null
                                    clearFeedback()
                                    isRegisterMode = registerTab
                                }
                            }
                            .padding(vertical = 10.dp),
                        contentAlignment = Alignment.Center
                    ) {
                        Text(
                            text = label,
                            fontFamily = InterFontFamily,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp,
                            color = if (active) colors.brandChartreuse else colors.textSecondary
                        )
                    }
                }
            }

            Spacer(modifier = Modifier.height(16.dp))

            val fieldColors = OutlinedTextFieldDefaults.colors(
                focusedBorderColor = colors.interactiveDefault,
                unfocusedBorderColor = colors.borderDefault,
                focusedLabelColor = colors.interactiveDefault,
                unfocusedLabelColor = colors.textSecondary,
                focusedTextColor = colors.textPrimary,
                unfocusedTextColor = colors.textPrimary,
                cursorColor = colors.interactiveDefault
            )

            if (!isRegisterMode) {
                OutlinedTextField(
                    value = email,
                    onValueChange = {
                        email = it
                        clearFeedback()
                    },
                    enabled = !isAuthenticating,
                    label = { Text("Email Address", fontFamily = InterFontFamily) },
                    colors = fieldColors,
                    shape = OpaclyShapes.InputShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) watcherFocus = "watching" else if (watcherFocus == "watching") watcherFocus = "idle" }
                        .testTag("email_input"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(12.dp))

                OutlinedTextField(
                    value = password,
                    onValueChange = {
                        password = it
                        clearFeedback()
                    },
                    enabled = !isAuthenticating,
                    label = { Text("Password", fontFamily = InterFontFamily) },
                    colors = fieldColors,
                    shape = OpaclyShapes.InputShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) watcherFocus = "password" else if (watcherFocus == "password") watcherFocus = "idle" }
                        .testTag("password_input"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = if (showPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = { showPassword = !showPassword },
                            enabled = !isAuthenticating,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("password_visibility_toggle")
                        ) {
                            Icon(
                                imageVector = if (showPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showPassword) "Hide password" else "Show password",
                                tint = colors.textSecondary
                            )
                        }
                    },
                    singleLine = true
                )

                val status = authError?.takeIf { it.isNotBlank() }?.let { AuthFeedback(it) } ?: feedback
                if (status != null) {
                    Spacer(modifier = Modifier.height(8.dp))
                    Text(
                        text = status.message,
                        fontFamily = InterFontFamily,
                        color = if (status.accepted) colors.textPrimary else colors.sysError,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Assertive }
                            .testTag(if (status.accepted) "recovery_accepted" else "auth_error_text")
                    )
                }

                Spacer(modifier = Modifier.height(16.dp))

                if (isAuthenticating) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(
                            color = colors.interactiveDefault,
                            modifier = Modifier.size(32.dp)
                        )
                    }
                } else {
                    Button(
                        onClick = {
                            if (submitting || authPending) return@Button
                            clearFeedback()
                            val submittedPassword = password
                            password = ""
                            showPassword = false
                            if (email.isBlank() || submittedPassword.isBlank()) {
                                feedback = AuthFeedback("Enter your email address and password.")
                                return@Button
                            }
                            submitting = true
                            onLogin(email.trim(), submittedPassword) { profile ->
                                submitting = false
                                if (profile != null) onLoginSuccess(profile.email, profile.role)
                            }
                        },
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.brandPurple,
                            contentColor = colors.brandChartreuse
                        ),
                        shape = OpaclyShapes.ButtonShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                            .testTag("login_button")
                    ) {
                        Text(
                            text = "SIGN IN",
                            fontFamily = GeistFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                        Spacer(modifier = Modifier.width(8.dp))
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowForward,
                            contentDescription = "Sign In",
                            modifier = Modifier.size(16.dp)
                        )
                    }

                    Spacer(modifier = Modifier.height(6.dp))

                    TextButton(
                        enabled = !isAuthenticating,
                        onClick = {
                            if (submitting || authPending) return@TextButton
                            password = ""
                            clearFeedback()
                            if (email.isBlank()) {
                                feedback = AuthFeedback("Enter your email address to reset your password.")
                            } else if (onForgotPassword != null) {
                                submitting = true
                                onForgotPassword(email.trim()) { accepted, message ->
                                    submitting = false
                                    feedback = AuthFeedback(message, accepted)
                                }
                            } else {
                                feedback = AuthFeedback("Password recovery is unavailable.")
                            }
                        },
                        modifier = Modifier
                            .align(Alignment.CenterHorizontally)
                            .testTag("forgot_password_button")
                    ) {
                        Text(
                            text = "Forgot Password?",
                            fontFamily = InterFontFamily,
                            color = colors.interactiveDefault,
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
            } else {
                OutlinedTextField(
                    value = regEmail,
                    onValueChange = { regEmail = it },
                    enabled = !isAuthenticating,
                    label = { Text("Email Address", fontFamily = InterFontFamily) },
                    colors = fieldColors,
                    shape = OpaclyShapes.InputShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) watcherFocus = "watching" else if (watcherFocus == "watching") watcherFocus = "idle" }
                        .testTag("register_email"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Email),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = regName,
                    onValueChange = { regName = it },
                    enabled = !isAuthenticating,
                    label = { Text("Full Name", fontFamily = InterFontFamily) },
                    colors = fieldColors,
                    shape = OpaclyShapes.InputShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) watcherFocus = "watching" else if (watcherFocus == "watching") watcherFocus = "idle" }
                        .testTag("register_name"),
                    singleLine = true
                )

                Spacer(modifier = Modifier.height(10.dp))

                OutlinedTextField(
                    value = regPassword,
                    onValueChange = { regPassword = it },
                    enabled = !isAuthenticating,
                    label = { Text("Password", fontFamily = InterFontFamily) },
                    colors = fieldColors,
                    shape = OpaclyShapes.InputShape,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { if (it.isFocused) watcherFocus = "password" else if (watcherFocus == "password") watcherFocus = "idle" }
                        .testTag("register_password"),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Password),
                    visualTransformation = if (showRegPassword) VisualTransformation.None else PasswordVisualTransformation(),
                    trailingIcon = {
                        IconButton(
                            onClick = { showRegPassword = !showRegPassword },
                            enabled = !isAuthenticating,
                            modifier = Modifier
                                .size(48.dp)
                                .testTag("register_password_visibility_toggle")
                        ) {
                            Icon(
                                imageVector = if (showRegPassword) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                                contentDescription = if (showRegPassword) "Hide password" else "Show password",
                                tint = colors.textSecondary
                            )
                        }
                    },
                    singleLine = true
                )

                if (regPassword.isNotEmpty()) {
                    val passwordEval = remember(regPassword) { PasswordPolicy.validate(regPassword) }
                    Spacer(modifier = Modifier.height(8.dp))
                    Surface(
                        shape = OpaclyShapes.InputShape,
                        color = colors.surfaceElevated,
                        border = BorderStroke(1.dp, colors.borderDefault),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(
                            modifier = Modifier.padding(10.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            Text(
                                text = "Password strength: ${passwordEval.label}",
                                fontFamily = JetBrainsMonoFontFamily,
                                fontSize = 11.sp,
                                fontWeight = FontWeight.Bold,
                                color = if (passwordEval.isValid) colors.sysSuccess else colors.textSecondary
                            )
                            listOf(
                                passwordEval.checks.minLength to "At least 8 characters",
                                passwordEval.checks.hasUpper to "One uppercase letter",
                                passwordEval.checks.hasLower to "One lowercase letter",
                                passwordEval.checks.hasNumber to "One numeric digit",
                                passwordEval.checks.hasSpecial to "One special symbol",
                                passwordEval.checks.notGeneric to "Not a common passphrase"
                            ).forEach { (met, label) ->
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        imageVector = if (met) Icons.Default.CheckCircle else Icons.Default.RadioButtonUnchecked,
                                        contentDescription = null,
                                        tint = if (met) colors.sysSuccess else colors.textSecondary,
                                        modifier = Modifier.size(13.dp)
                                    )
                                    Text(
                                        text = label,
                                        fontFamily = InterFontFamily,
                                        fontSize = 11.sp,
                                        color = if (met) colors.textPrimary else colors.textSecondary
                                    )
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(14.dp))

                Text(
                    text = "Register as",
                    fontFamily = InterFontFamily,
                    color = colors.textSecondary,
                    fontSize = 12.sp,
                    fontWeight = FontWeight.Medium
                )

                Spacer(modifier = Modifier.height(6.dp))

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    listOf("DRIVER" to "Driver", "OWNER" to "Parking Operator").forEach { (role, label) ->
                        val isSelected = regRole == role
                        Surface(
                            modifier = Modifier
                                .weight(1f)
                                .clip(OpaclyShapes.ButtonShapeSmall)
                                .clickable(enabled = !isAuthenticating) { regRole = role },
                            shape = OpaclyShapes.ButtonShapeSmall,
                            color = if (isSelected) colors.interactiveDefault else colors.surfaceElevated,
                            border = BorderStroke(1.dp, if (isSelected) colors.interactiveDefault else colors.borderDefault)
                        ) {
                            Box(
                                modifier = Modifier.padding(vertical = 10.dp),
                                contentAlignment = Alignment.Center
                            ) {
                                Text(
                                    text = label,
                                    fontFamily = InterFontFamily,
                                    color = if (isSelected) Color.White else colors.textPrimary,
                                    fontSize = 13.sp,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }

                if (regRole == "OWNER") {
                    Spacer(modifier = Modifier.height(12.dp))
                    Text(
                        text = "Provider type",
                        fontFamily = InterFontFamily,
                        color = colors.textSecondary,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.Medium
                    )
                    Spacer(modifier = Modifier.height(6.dp))
                    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                        listOf(
                            "Independent" to "Individual property owners renting personal spaces",
                            "Organization" to "Malls, offices, apartments, and commercial lots"
                        ).forEach { (type, desc) ->
                            val isSelected = regVendorType == type
                            Surface(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .clickable(enabled = !isAuthenticating) { regVendorType = type },
                                shape = OpaclyShapes.InputShape,
                                color = if (isSelected) colors.brandPurpleLight else colors.surfaceElevated,
                                border = BorderStroke(1.dp, if (isSelected) colors.brandPurple else colors.borderDefault)
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    modifier = Modifier.padding(10.dp)
                                ) {
                                    RadioButton(
                                        selected = isSelected,
                                        enabled = !isAuthenticating,
                                        onClick = { regVendorType = type },
                                        colors = RadioButtonDefaults.colors(selectedColor = colors.brandPurple)
                                    )
                                    Spacer(modifier = Modifier.width(6.dp))
                                    Column {
                                        Text(
                                            text = type,
                                            fontFamily = InterFontFamily,
                                            color = colors.textPrimary,
                                            fontSize = 13.sp,
                                            fontWeight = FontWeight.SemiBold
                                        )
                                        Text(
                                            text = desc,
                                            fontFamily = InterFontFamily,
                                            color = colors.textSecondary,
                                            fontSize = 11.sp
                                        )
                                    }
                                }
                            }
                        }
                    }
                }

                Spacer(modifier = Modifier.height(12.dp))

                Row(
                    verticalAlignment = Alignment.Top,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Checkbox(
                        checked = regAcceptedTerms,
                        onCheckedChange = { regAcceptedTerms = it },
                        modifier = Modifier.testTag("register_terms"),
                        enabled = !isAuthenticating,
                        colors = CheckboxDefaults.colors(checkedColor = colors.interactiveDefault)
                    )
                    Column(modifier = Modifier.padding(top = 6.dp)) {
                        Text(
                            text = "I accept the OPACLY policies:",
                            fontFamily = InterFontFamily,
                            color = colors.textPrimary,
                            fontSize = 12.sp
                        )
                        Spacer(modifier = Modifier.height(4.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            listOf("terms" to "Terms", "privacy" to "Privacy", "refund" to "Refunds", "cookies" to "Cookies", "security" to "Security").forEach { (key, label) ->
                                Text(
                                    text = label,
                                    fontFamily = InterFontFamily,
                                    color = colors.interactiveDefault,
                                    fontSize = 11.sp,
                                    fontWeight = FontWeight.SemiBold,
                                    modifier = Modifier.clickable { showLegalDialog = key }
                                )
                            }
                        }
                    }
                }

                if (!regError.isNullOrBlank()) {
                    Spacer(modifier = Modifier.height(10.dp))
                    Text(
                        text = regError!!,
                        fontFamily = InterFontFamily,
                        color = colors.sysError,
                        fontSize = 12.sp,
                        modifier = Modifier
                            .fillMaxWidth()
                            .semantics { liveRegion = LiveRegionMode.Assertive }
                            .testTag("register_error_text")
                    )
                }

                Spacer(modifier = Modifier.height(14.dp))

                if (isAuthenticating) {
                    Box(modifier = Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = colors.interactiveDefault, modifier = Modifier.size(32.dp))
                    }
                } else {
                    Button(
                        onClick = {
                            if (submitting || authPending) return@Button
                            regError = null
                            val request = RegisterRequest(
                                email = regEmail,
                                password = regPassword,
                                name = regName,
                                role = regRole,
                                vendor_type = regVendorType.takeIf { regRole == "OWNER" },
                                accepted_terms = regAcceptedTerms
                            )
                            submitting = true
                            regPassword = ""
                            showRegPassword = false
                            onRegister(request) { result ->
                                submitting = false
                                Toast.makeText(context, result.message, Toast.LENGTH_LONG).show()
                                if (result == RegistrationResult.CREATED) {
                                    regError = null
                                    email = request.email.trim()
                                    password = ""
                                    regAcceptedTerms = false
                                    isRegisterMode = false
                                } else {
                                    regError = result.message
                                }
                            }
                        },
                        enabled = regAcceptedTerms,
                        colors = ButtonDefaults.buttonColors(
                            containerColor = colors.brandPurple,
                            contentColor = colors.brandChartreuse,
                            disabledContainerColor = colors.borderDefault,
                            disabledContentColor = colors.textSecondary
                        ),
                        shape = OpaclyShapes.ButtonShape,
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(50.dp)
                    ) {
                        Text(
                            text = "CREATE ACCOUNT",
                            fontFamily = GeistFontFamily,
                            fontSize = 14.sp,
                            fontWeight = FontWeight.Bold,
                            letterSpacing = 1.sp
                        )
                    }
                }
            }
        }

        if (onTryDemo != null) {
            Spacer(modifier = Modifier.height(12.dp))
            GlassCard(
                modifier = Modifier.fillMaxWidth(),
                shape = OpaclyShapes.CardShape,
                containerColor = colors.surfaceDefault,
                borderColor = colors.borderDefault
            ) {
                OutlinedButton(
                    onClick = onTryDemo,
                    enabled = !isAuthenticating,
                    shape = OpaclyShapes.ButtonShape,
                    border = BorderStroke(1.dp, colors.interactiveDefault.copy(alpha = 0.6f)),
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(48.dp)
                        .testTag("try_demo_driver_button")
                ) {
                    Text(
                        text = "Try Demo Driver Account (16 Spaces)",
                        fontFamily = InterFontFamily,
                        fontSize = 13.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = colors.interactiveDefault
                    )
                }
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = "Opens an isolated preview profile with 16 parking spaces. Never touches real accounts or payments.",
                    fontFamily = InterFontFamily,
                    fontSize = 11.sp,
                    color = colors.textSecondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))

        val presets = allowedSignInPresets(BuildConfig.DEBUG, quickFillEnabled)
        if (presets.isNotEmpty()) {
            GlassCard(
                modifier = Modifier
                    .fillMaxWidth()
                    .padding(bottom = 16.dp),
                shape = OpaclyShapes.CardShape,
                containerColor = colors.surfaceDefault,
                borderColor = colors.borderDefault
            ) {
                Text(
                    text = "DEBUG SANDBOX ACCOUNTS",
                    fontFamily = JetBrainsMonoFontFamily,
                    color = colors.textSecondary,
                    fontSize = 10.sp,
                    fontWeight = FontWeight.Bold,
                    letterSpacing = 1.2.sp
                )
                Spacer(modifier = Modifier.height(8.dp))
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    presets.forEach { (seedEmail, label, seedRole) ->
                        Surface(
                            modifier = Modifier
                                .fillMaxWidth()
                                .clickable(enabled = !isAuthenticating) {
                                    email = seedEmail
                                    password = ""
                                    regPassword = ""
                                    clearFeedback()
                                    isRegisterMode = false
                                },
                            shape = OpaclyShapes.InputShape,
                            color = colors.surfaceElevated,
                            border = BorderStroke(1.dp, colors.borderDefault)
                        ) {
                            Row(
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column {
                                    Text(label, fontFamily = InterFontFamily, color = colors.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                                    Text(seedEmail, fontFamily = JetBrainsMonoFontFamily, color = colors.textSecondary, fontSize = 10.sp)
                                }
                                Surface(
                                    shape = OpaclyShapes.BadgeShape,
                                    color = if (seedRole == "ADMIN") colors.sysError.copy(alpha = 0.12f) else colors.interactiveDefault.copy(alpha = 0.12f)
                                ) {
                                    Text(
                                        text = seedRole,
                                        fontFamily = JetBrainsMonoFontFamily,
                                        color = if (seedRole == "ADMIN") colors.sysError else colors.interactiveDefault,
                                        fontSize = 10.sp,
                                        fontWeight = FontWeight.Bold,
                                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }

        // LinkedIn Footer Link
        Surface(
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
                .testTag("linkedin_button_welcome"),
            shape = OpaclyShapes.ButtonShape,
            color = colors.surfaceDefault,
            border = BorderStroke(1.dp, colors.borderDefault)
        ) {
            Row(
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 12.dp),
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
                        fontSize = 12.sp
                    )
                }
                Spacer(modifier = Modifier.width(10.dp))
                Text(
                    text = "Follow OPACLY on LinkedIn",
                    fontFamily = InterFontFamily,
                    color = colors.textPrimary,
                    fontSize = 13.sp,
                    fontWeight = FontWeight.Medium
                )
            }
        }

        Spacer(modifier = Modifier.height(16.dp))
    }
}

@Composable
private fun TrustPill(text: String, modifier: Modifier = Modifier) {
    val colors = OpaclyTheme.colors
    Row(
        modifier = modifier,
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        Icon(
            imageVector = Icons.Default.CheckCircle,
            contentDescription = null,
            tint = colors.brandTeal,
            modifier = Modifier.size(14.dp)
        )
        Text(
            text = text,
            fontFamily = InterFontFamily,
            fontSize = 12.sp,
            fontWeight = FontWeight.Medium,
            color = colors.textSecondary
        )
    }
}

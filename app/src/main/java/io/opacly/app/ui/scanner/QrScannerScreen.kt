package io.opacly.app.ui.scanner

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.QrCodeScanner
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.opacly.app.data.security.GateCodeDecoder
import io.opacly.app.ui.components.GlassButton
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.theme.*
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch

@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun QrScannerScreen(
    verify: suspend (String) -> String?,
    onVerified: () -> Unit,
    onBack: () -> Unit,
    guard: GateSubmissionGuard,
    modeLabel: String = "Gate QR & OTP Verification",
    permission: CameraPermission = rememberCameraPermission(),
    preview: @Composable ((String) -> Unit, () -> Boolean, () -> Unit) -> Unit = { decoded, enabled, failed ->
        GateCameraPreview(decoded, enabled, failed)
    }
) {
    val colors = OpaclyTheme.colors
    val scope = rememberCoroutineScope()
    val access = permission.access
    var cameraFailed by remember(access) { mutableStateOf(false) }
    val focus = LocalFocusManager.current
    var editing by remember { mutableStateOf(false) }
    var manualOtp by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf<String?>(null) }
    var errorMessage by remember { mutableStateOf<String?>(null) }
    var closed by remember { mutableStateOf(false) }
    val isVerifying = guard.busy

    fun leave() {
        if (closed) return
        closed = true
        onBack()
    }

    BackHandler { leave() }

    fun submit(code: String, manual: Boolean) {
        if (closed || !guard.tryStart(code, manual)) return
        focus.clearFocus()
        manualError = null
        manualOtp = ""
        errorMessage = null
        scope.launch(start = CoroutineStart.UNDISPATCHED) {
            try {
                val failure = verify(code)
                currentCoroutineContext().ensureActive()
                if (closed) return@launch
                if (failure == null) {
                    closed = true
                    onVerified()
                } else {
                    errorMessage = failure
                }
            } finally {
                guard.complete()
            }
        }
    }

    Scaffold(
        containerColor = colors.canvasEditorial,
        topBar = {
            TopAppBar(
                title = {
                    Text(
                        text = modeLabel,
                        fontFamily = GeistFontFamily,
                        fontSize = 18.sp,
                        fontWeight = FontWeight.Bold,
                        color = colors.textPrimary
                    )
                },
                navigationIcon = {
                    IconButton(
                        onClick = { leave() },
                        modifier = Modifier.testTag("scanner_back_button")
                    ) {
                        Icon(
                            imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                            contentDescription = "Back",
                            tint = colors.textPrimary
                        )
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = colors.surfaceDefault)
            )
        }
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .imePadding()
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(
                shape = OpaclyShapes.CardShapeLarge,
                color = DeepGraphite,
                border = BorderStroke(1.dp, colors.borderDefault),
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
            ) {
                when {
                    access == CameraAccess.PAUSED -> Unit
                    access == CameraAccess.NO_CAMERA -> {
                        ScannerStatusMessage(
                            title = "No camera detected",
                            subtitle = "Use your 4-digit gate pass code below.",
                            accentColor = colors.brandChartreuse
                        )
                    }
                    access != CameraAccess.GRANTED -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Icon(
                                imageVector = Icons.Default.QrCodeScanner,
                                contentDescription = null,
                                tint = colors.brandChartreuse,
                                modifier = Modifier.size(44.dp)
                            )
                            Spacer(modifier = Modifier.height(8.dp))
                            Text(
                                text = when (access) {
                                    CameraAccess.SETTINGS -> "Camera access is blocked. Enable it in Settings or enter your code below."
                                    CameraAccess.RATIONALE -> "Camera access is only used to scan gate codes. You can also enter your code below."
                                    else -> "Allow camera access to scan a QR, or enter your code below."
                                },
                                fontFamily = InterFontFamily,
                                color = Color.White,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(onClick = permission.request) {
                                Text(
                                    text = if (access == CameraAccess.SETTINGS) "Open Settings" else "Grant Camera Access",
                                    color = colors.brandChartreuse
                                )
                            }
                        }
                    }
                    cameraFailed -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = "Camera unavailable. Retry or use your code below.",
                                fontFamily = InterFontFamily,
                                color = Color.White,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(onClick = { cameraFailed = false }) {
                                Text("Retry Camera", color = colors.brandChartreuse)
                            }
                        }
                    }
                    else -> {
                        val canScan = { !closed && !guard.busy && !editing && manualOtp.isEmpty() && manualError == null }
                        preview(
                            { code ->
                                if (canScan() && GateCodeDecoder.isValidScannedGateCode(code)) {
                                    submit(code, manual = false)
                                }
                            },
                            canScan,
                            { cameraFailed = true }
                        )
                    }
                }
            }

            errorMessage?.let { message ->
                Surface(
                    shape = OpaclyShapes.InputShape,
                    color = colors.sysError.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, colors.sysError.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = message,
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        color = colors.sysError,
                        modifier = Modifier
                            .padding(10.dp)
                            .semantics { liveRegion = LiveRegionMode.Assertive }
                    )
                }
            }

            if ((guard.canRetry || editing || manualError != null) && !guard.busy &&
                access == CameraAccess.GRANTED && !cameraFailed
            ) {
                TextButton(
                    onClick = {
                        focus.clearFocus()
                        manualOtp = ""
                        manualError = null
                        errorMessage = null
                        guard.retry()
                    },
                    modifier = Modifier.testTag("retry_gate_scan")
                ) {
                    Text("Scan again")
                }
            }

            GlassCard(modifier = Modifier.fillMaxWidth()) {
                Text(
                    text = "Or enter 4-digit gate OTP",
                    fontFamily = GeistFontFamily,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.textPrimary
                )
                Spacer(modifier = Modifier.height(10.dp))
                OutlinedTextField(
                    value = manualOtp,
                    enabled = !isVerifying,
                    onValueChange = { next ->
                        if (next.length <= 4 && next.all { it in '0'..'9' }) {
                            manualOtp = next
                            manualError = null
                        } else {
                            // Never turn a mixed or overlong paste into a different, valid proof.
                            manualOtp = ""
                            manualError = "Enter exactly 4 digits."
                        }
                    },
                    placeholder = { Text("Enter 4-digit gate pass code", fontFamily = JetBrainsMonoFontFamily) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    isError = manualError != null,
                    shape = OpaclyShapes.InputShape,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .onFocusChanged { editing = it.isFocused }
                        .testTag("gate_otp_input")
                )
                manualError?.let { message ->
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = message,
                        fontFamily = InterFontFamily,
                        fontSize = 11.sp,
                        color = colors.sysError,
                        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Assertive }
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                GlassButton(
                    text = if (isVerifying) "Verifying..." else "Verify Gate Code",
                    enabled = !isVerifying && !closed,
                    onClick = {
                        val normalized = GateCodeDecoder.normalizeManualOtp(manualOtp)
                        if (normalized == null) {
                            manualError = "Enter all 4 digits of your gate OTP."
                        } else {
                            submit(normalized, manual = true)
                        }
                    },
                    containerColor = colors.brandPurple,
                    contentColor = colors.brandChartreuse,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }
    }
}

@Composable
private fun ScannerStatusMessage(
    title: String,
    subtitle: String,
    accentColor: Color
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .padding(16.dp),
        verticalArrangement = Arrangement.Center,
        horizontalAlignment = Alignment.CenterHorizontally
    ) {
        Icon(
            imageVector = Icons.Default.QrCodeScanner,
            contentDescription = null,
            tint = accentColor,
            modifier = Modifier.size(44.dp)
        )
        Spacer(modifier = Modifier.height(8.dp))
        Text(text = title, fontFamily = GeistFontFamily, color = Color.White, fontWeight = FontWeight.Bold, fontSize = 14.sp)
        Spacer(modifier = Modifier.height(4.dp))
        Text(text = subtitle, fontFamily = InterFontFamily, color = Color.White.copy(alpha = 0.8f), fontSize = 12.sp)
    }
}

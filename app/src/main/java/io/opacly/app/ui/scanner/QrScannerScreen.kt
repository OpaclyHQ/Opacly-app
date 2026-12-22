package io.opacly.app.ui.scanner

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.camera.core.CameraSelector
import androidx.camera.core.ImageAnalysis
import androidx.camera.core.ImageProxy
import androidx.camera.core.Preview
import androidx.camera.lifecycle.ProcessCameraProvider
import androidx.camera.view.PreviewView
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
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import io.opacly.app.data.security.GateCodeDecoder
import io.opacly.app.ui.components.GlassButton
import io.opacly.app.ui.components.GlassCard
import io.opacly.app.ui.theme.*
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QrScannerScreen(
    onCodeScanned: (String) -> Unit,
    onBack: () -> Unit,
    isVerifying: Boolean = false,
    errorMessage: String? = null,
    modeLabel: String = "Gate QR & OTP Verification"
) {
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val colors = OpaclyTheme.colors

    var hasCameraPermission by remember {
        mutableStateOf(
            ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) == PackageManager.PERMISSION_GRANTED
        )
    }
    var permanentlyDenied by remember { mutableStateOf(false) }
    var cameraError by remember { mutableStateOf<String?>(null) }
    var cameraRetryNonce by remember { mutableStateOf(0) }
    var cameraPaused by remember { mutableStateOf(false) }
    var manualOtp by remember { mutableStateOf("") }
    var manualError by remember { mutableStateOf<String?>(null) }

    val hasCameraHardware = remember(context) {
        context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY)
    }

    val launcher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.RequestPermission(),
        onResult = { granted ->
            hasCameraPermission = granted
            if (!granted) {
                val activity = context as? Activity
                permanentlyDenied = activity != null &&
                    !ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
            } else {
                permanentlyDenied = false
                cameraError = null
            }
        }
    )

    LaunchedEffect(hasCameraHardware) {
        if (hasCameraHardware && !hasCameraPermission) {
            launcher.launch(Manifest.permission.CAMERA)
        }
    }

    BackHandler {
        if (!isVerifying) onBack()
    }

    val analysisExecutor = remember { Executors.newSingleThreadExecutor() }
    val qrReader = remember { GateCodeDecoder.createReader() }
    val latestOnCodeScanned by rememberUpdatedState(onCodeScanned)
    val latestIsVerifying by rememberUpdatedState(isVerifying)

    DisposableEffect(Unit) {
        onDispose {
            analysisExecutor.shutdownNow()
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
                        onClick = onBack,
                        enabled = !isVerifying,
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
                    .height(260.dp)
            ) {
                when {
                    !hasCameraHardware -> {
                        ScannerStatusMessage(
                            title = "No camera detected",
                            subtitle = "Use your 4-digit gate pass code below.",
                            accentColor = colors.brandChartreuse
                        )
                    }
                    !hasCameraPermission -> {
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
                                text = if (permanentlyDenied) {
                                    "Camera permission was permanently denied. Enable it in Settings or enter your 4-digit code below."
                                } else {
                                    "Camera permission required for QR scan."
                                },
                                fontFamily = InterFontFamily,
                                color = Color.White,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = {
                                    if (permanentlyDenied) {
                                        val intent = Intent(
                                            Settings.ACTION_APPLICATION_DETAILS_SETTINGS,
                                            Uri.fromParts("package", context.packageName, null)
                                        )
                                        context.startActivity(intent)
                                    } else {
                                        launcher.launch(Manifest.permission.CAMERA)
                                    }
                                }
                            ) {
                                Text(
                                    text = if (permanentlyDenied) "Open Settings" else "Grant Camera Access",
                                    color = colors.brandChartreuse
                                )
                            }
                        }
                    }
                    cameraError != null -> {
                        Column(
                            modifier = Modifier
                                .fillMaxSize()
                                .padding(16.dp),
                            verticalArrangement = Arrangement.Center,
                            horizontalAlignment = Alignment.CenterHorizontally
                        ) {
                            Text(
                                text = cameraError ?: "Camera unavailable.",
                                fontFamily = InterFontFamily,
                                color = Color.White,
                                fontSize = 13.sp
                            )
                            Spacer(modifier = Modifier.height(10.dp))
                            OutlinedButton(
                                onClick = {
                                    cameraError = null
                                    cameraRetryNonce++
                                }
                            ) {
                                Text("Retry Camera", color = colors.brandChartreuse)
                            }
                        }
                    }
                    else -> {
                        key(cameraRetryNonce, lifecycleOwner) {
                            var boundProvider by remember { mutableStateOf<ProcessCameraProvider?>(null) }
                            val active = remember { AtomicBoolean(true) }

                            DisposableEffect(lifecycleOwner) {
                                onDispose {
                                    active.set(false)
                                    try {
                                        boundProvider?.unbindAll()
                                    } catch (_: Throwable) {
                                    }
                                }
                            }

                            AndroidView(
                                factory = { ctx ->
                                    val previewView = PreviewView(ctx)
                                    val cameraProviderFuture = ProcessCameraProvider.getInstance(ctx)
                                    cameraProviderFuture.addListener({
                                        if (!active.get()) return@addListener
                                        try {
                                            val cameraProvider = cameraProviderFuture.get()
                                            boundProvider = cameraProvider
                                            val preview = Preview.Builder().build().also {
                                                it.surfaceProvider = previewView.surfaceProvider
                                            }
                                            val analysis = ImageAnalysis.Builder()
                                                .setBackpressureStrategy(ImageAnalysis.STRATEGY_KEEP_ONLY_LATEST)
                                                .build()
                                                .also { imageAnalysis ->
                                                    imageAnalysis.setAnalyzer(analysisExecutor) { imageProxy ->
                                                        processCameraFrame(
                                                            imageProxy = imageProxy,
                                                            reader = qrReader,
                                                            shouldDecode = {
                                                                active.get() && !latestIsVerifying &&
                                                                    !cameraPaused && manualOtp.isEmpty()
                                                            },
                                                            onDecoded = { decoded ->
                                                                ContextCompat.getMainExecutor(ctx).execute {
                                                                    if (active.get() && !latestIsVerifying &&
                                                                        !cameraPaused && manualOtp.isEmpty() &&
                                                                        lifecycleOwner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)
                                                                    ) {
                                                                        // A rejected frame must never submit again automatically.
                                                                        cameraPaused = true
                                                                        latestOnCodeScanned(decoded)
                                                                    }
                                                                }
                                                            }
                                                        )
                                                    }
                                                }
                                            cameraProvider.unbindAll()
                                            cameraProvider.bindToLifecycle(
                                                lifecycleOwner,
                                                CameraSelector.DEFAULT_BACK_CAMERA,
                                                preview,
                                                analysis
                                            )
                                        } catch (_: Throwable) {
                                            cameraError = "Unable to start camera preview. Use manual gate code below."
                                        }
                                    }, ContextCompat.getMainExecutor(ctx))
                                    previewView
                                },
                                modifier = Modifier.fillMaxSize()
                            )
                        }
                    }
                }
            }

            if (!errorMessage.isNullOrBlank()) {
                Surface(
                    shape = OpaclyShapes.InputShape,
                    color = colors.sysError.copy(alpha = 0.12f),
                    border = BorderStroke(1.dp, colors.sysError.copy(alpha = 0.4f)),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = errorMessage,
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        color = colors.sysError,
                        modifier = Modifier.padding(10.dp)
                    )
                }
            }

            if (cameraPaused && !isVerifying && hasCameraPermission && hasCameraHardware && cameraError == null) {
                TextButton(
                    onClick = {
                        manualOtp = ""
                        manualError = null
                        cameraPaused = false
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
                        val filtered = next.filter { it.isDigit() }.take(4)
                        manualOtp = filtered
                        manualError = null
                    },
                    placeholder = { Text("Enter 4-digit gate pass code", fontFamily = JetBrainsMonoFontFamily) },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.NumberPassword),
                    visualTransformation = PasswordVisualTransformation(),
                    isError = manualError != null,
                    shape = OpaclyShapes.InputShape,
                    singleLine = true,
                    modifier = Modifier
                        .fillMaxWidth()
                        .testTag("mock_qr_input")
                )
                if (manualError != null) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = manualError!!,
                        fontFamily = InterFontFamily,
                        fontSize = 11.sp,
                        color = colors.sysError
                    )
                }
                Spacer(modifier = Modifier.height(12.dp))
                GlassButton(
                    text = if (isVerifying) "Verifying..." else "Verify Gate Code",
                    onClick = {
                        if (isVerifying) return@GlassButton
                        val normalized = GateCodeDecoder.normalizeManualOtp(manualOtp)
                        if (normalized == null) {
                            manualError = "Enter all 4 digits of your gate OTP."
                        } else {
                            manualError = null
                            manualOtp = ""
                            cameraPaused = true
                            onCodeScanned(normalized)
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

private fun processCameraFrame(
    imageProxy: ImageProxy,
    reader: com.google.zxing.MultiFormatReader,
    shouldDecode: () -> Boolean,
    onDecoded: (String) -> Unit
) {
    try {
        if (!shouldDecode()) return
        val yPlane = imageProxy.planes.firstOrNull() ?: return
        val width = imageProxy.width
        val height = imageProxy.height
        val rowStride = yPlane.rowStride
        val buffer = yPlane.buffer
        buffer.rewind()

        val luminance = if (rowStride == width) {
            ByteArray(width * height).also { buffer.get(it) }
        } else {
            val rowBytes = ByteArray(rowStride)
            ByteArray(width * height).also { packed ->
                for (row in 0 until height) {
                    val remaining = buffer.remaining()
                    if (remaining <= 0) break
                    val toRead = minOf(rowStride, remaining)
                    buffer.get(rowBytes, 0, toRead)
                    System.arraycopy(rowBytes, 0, packed, row * width, minOf(width, toRead))
                }
            }
        }

        val decoded = GateCodeDecoder.decodeLuminanceFrame(
            yPlaneBytes = luminance,
            width = width,
            height = height,
            rotationDegrees = imageProxy.imageInfo.rotationDegrees,
            reader = reader
        )
        if (!decoded.isNullOrBlank()) {
            onDecoded(decoded)
        }
    } finally {
        imageProxy.close()
    }
}

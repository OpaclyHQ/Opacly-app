package io.opacly.app.ui.scanner

import android.Manifest
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.platform.LocalContext
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.LocalLifecycleOwner

internal enum class CameraAccess { PAUSED, NO_CAMERA, REQUEST, RATIONALE, SETTINGS, GRANTED }

internal fun cameraAccess(hardware: Boolean, granted: Boolean, denied: Boolean, rationale: Boolean) = when {
    !hardware -> CameraAccess.NO_CAMERA
    granted -> CameraAccess.GRANTED
    rationale -> CameraAccess.RATIONALE
    denied -> CameraAccess.SETTINGS
    else -> CameraAccess.REQUEST
}

internal class CameraPermission(val access: CameraAccess, val request: () -> Unit)

@Composable
internal fun rememberCameraPermission(): CameraPermission {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val owner = LocalLifecycleOwner.current
    var denied by rememberSaveable { mutableStateOf(false) }
    var access by remember { mutableStateOf(CameraAccess.PAUSED) }

    fun check() {
        val granted = ContextCompat.checkSelfPermission(context, Manifest.permission.CAMERA) ==
            PackageManager.PERMISSION_GRANTED
        if (granted) denied = false
        access = cameraAccess(
            hardware = context.packageManager.hasSystemFeature(PackageManager.FEATURE_CAMERA_ANY),
            granted = granted,
            denied = denied,
            rationale = activity != null &&
                ActivityCompat.shouldShowRequestPermissionRationale(activity, Manifest.permission.CAMERA)
        )
    }

    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) { granted ->
        denied = !granted
        if (owner.lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) check()
    }
    // Re-read grants on every foreground entry, including returns from Settings.
    LifecycleResumeEffect(context, lifecycleOwner = owner) {
        check()
        onPauseOrDispose { access = CameraAccess.PAUSED }
    }

    // Ask on a deliberate tap so the permission dialog never blocks manual entry.
    return CameraPermission(access) {
        try {
            when (access) {
                CameraAccess.SETTINGS -> context.startActivity(
                    Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
                )
                CameraAccess.REQUEST, CameraAccess.RATIONALE -> launcher.launch(Manifest.permission.CAMERA)
                else -> Unit
            }
        } catch (_: RuntimeException) {
            // Some managed devices have no settings activity or cannot launch requests.
            access = CameraAccess.SETTINGS
        }
    }
}

package io.opacly.app.ui.driver

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import android.net.Uri
import android.os.SystemClock
import android.provider.Settings
import androidx.activity.compose.LocalActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.MyLocation
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.sp
import androidx.core.app.ActivityCompat
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import androidx.lifecycle.compose.LifecycleResumeEffect
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import io.opacly.app.ui.theme.InterFontFamily
import io.opacly.app.ui.theme.OpaclyTheme
import kotlin.coroutines.resume
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withTimeout

private const val TIMEOUT_MS = 12_000L
private const val MAX_AGE_MS = 30_000L

internal enum class LocationGrant { NONE, APPROXIMATE, PRECISE }

internal interface ExploreLocationSource {
    fun grant(): LocationGrant
    fun enabled(): Boolean
    suspend fun locate(): Location?
}

private class FusedLocationSource(private val context: Context) : ExploreLocationSource {
    override fun grant() = when {
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED -> LocationGrant.PRECISE
        ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) ==
            PackageManager.PERMISSION_GRANTED -> LocationGrant.APPROXIMATE
        else -> LocationGrant.NONE
    }

    override fun enabled() = context.getSystemService(LocationManager::class.java)
        ?.let { LocationManagerCompat.isLocationEnabled(it) } == true

    override suspend fun locate(): Location? = suspendCancellableCoroutine { continuation ->
        val priority = if (grant() == LocationGrant.PRECISE) {
            Priority.PRIORITY_HIGH_ACCURACY
        } else {
            Priority.PRIORITY_BALANCED_POWER_ACCURACY
        }
        // Permit a recent fused fix, never an unbounded last-known location.
        val request = CurrentLocationRequest.Builder()
            .setPriority(priority)
            .setMaxUpdateAgeMillis(MAX_AGE_MS)
            .setDurationMillis(TIMEOUT_MS)
            .build()
        val cancellation = CancellationTokenSource()
        continuation.invokeOnCancellation { cancellation.cancel() }
        if (ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_FINE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.ACCESS_COARSE_LOCATION) !=
            PackageManager.PERMISSION_GRANTED
        ) {
            throw SecurityException()
        }
        LocationServices.getFusedLocationProviderClient(context)
            .getCurrentLocation(request, cancellation.token)
            .addOnCompleteListener { task ->
                if (continuation.isActive) continuation.resume(if (task.isSuccessful) task.result else null)
            }
    }
}

internal enum class LocateState(val message: String, val action: String = "My location") {
    IDLE("Find parking near you"),
    REQUESTING("Waiting for location permission"),
    DENIED("Allow approximate or precise location to find nearby parking.", "Retry"),
    BLOCKED("Allow location in app settings, then retry.", "Settings"),
    DISABLED("Turn on device location, then retry.", "Settings"),
    LOADING("Finding your location…"),
    TIMEOUT("Location timed out. Retry or search for a place.", "Retry"),
    UNAVAILABLE("Location unavailable. Retry or search for a place.", "Retry"),
    PRECISE("Using device location"),
    APPROXIMATE("Using approximate location")
}

internal class ExploreLocator(
    private val source: ExploreLocationSource,
    private val scope: CoroutineScope,
    private val onLocated: (MapPoint) -> Unit,
    private val nowNanos: () -> Long = SystemClock::elapsedRealtimeNanos
) {
    private val _state = MutableStateFlow(LocateState.IDLE)
    val state = _state.asStateFlow()
    private var job: Job? = null
    private var resumed = false
    private var awaitingResume = false

    fun resume() {
        resumed = true
        if (awaitingResume) {
            awaitingResume = false
            resolve()
        } else if (_state.value == LocateState.DISABLED || _state.value == LocateState.BLOCKED) {
            try {
                if (source.grant() != LocationGrant.NONE) {
                    _state.value = if (source.enabled()) LocateState.IDLE else LocateState.DISABLED
                }
            } catch (_: RuntimeException) {
                _state.value = LocateState.UNAVAILABLE
            }
        }
    }

    fun pause() {
        resumed = false
        job?.cancel()
        if (_state.value == LocateState.LOADING) _state.value = LocateState.IDLE
    }

    fun request(askPermission: () -> Unit, openSettings: (Boolean) -> Unit) {
        if (!resumed || _state.value == LocateState.REQUESTING || _state.value == LocateState.LOADING) return
        try {
            when {
                source.grant() == LocationGrant.NONE -> {
                    if (_state.value == LocateState.BLOCKED) return openSettings(true)
                    _state.value = LocateState.REQUESTING
                    askPermission()
                }
                !source.enabled() && _state.value == LocateState.DISABLED -> openSettings(false)
                else -> resolve()
            }
        } catch (_: RuntimeException) {
            _state.value = LocateState.UNAVAILABLE
        }
    }

    fun permissionResult(showRationale: Boolean) {
        if (_state.value != LocateState.REQUESTING) return
        when {
            source.grant() == LocationGrant.NONE ->
                _state.value = if (showRationale) LocateState.DENIED else LocateState.BLOCKED
            resumed -> resolve()
            else -> awaitingResume = true
        }
    }

    private fun resolve() {
        _state.value = LocateState.LOADING
        job = scope.launch {
            val point = try {
                val grant = source.grant()
                if (grant == LocationGrant.NONE) {
                    _state.value = LocateState.DENIED
                    return@launch
                }
                if (!source.enabled()) {
                    _state.value = LocateState.DISABLED
                    return@launch
                }
                val fix = withTimeout(TIMEOUT_MS) { source.locate() }
                ensureActive()
                val target = fix?.let { MapPoint(it.latitude, it.longitude) }
                _state.value = when {
                    grant != source.grant() -> LocateState.DENIED
                    !source.enabled() -> LocateState.DISABLED
                    fix == null || target == null || !target.valid || fix.elapsedRealtimeNanos <= 0L ||
                        nowNanos() - fix.elapsedRealtimeNanos !in 0L..MAX_AGE_MS * 1_000_000L ->
                        LocateState.UNAVAILABLE
                    grant == LocationGrant.APPROXIMATE -> LocateState.APPROXIMATE
                    else -> LocateState.PRECISE
                }
                target
            } catch (_: TimeoutCancellationException) {
                _state.value = LocateState.TIMEOUT
                return@launch
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: SecurityException) {
                _state.value = LocateState.DENIED
                return@launch
            } catch (_: RuntimeException) {
                _state.value = LocateState.UNAVAILABLE
                return@launch
            }
            if (point != null && (_state.value == LocateState.PRECISE || _state.value == LocateState.APPROXIMATE)) {
                onLocated(point)
            }
        }
    }
}

@Composable
internal fun ExploreLocationControl(onLocated: (MapPoint) -> Unit, modifier: Modifier = Modifier) {
    val context = LocalContext.current
    val activity = LocalActivity.current
    val scope = rememberCoroutineScope()
    val latestCallback by rememberUpdatedState(onLocated)
    val locator = remember(context, scope) {
        ExploreLocator(FusedLocationSource(context.applicationContext), scope, { latestCallback(it) })
    }
    val permission = rememberLauncherForActivityResult(ActivityResultContracts.RequestMultiplePermissions()) { result ->
        // A dismissed dialog returns no decisions. Let the user ask again.
        locator.permissionResult(
            result.isEmpty() || activity != null && ActivityCompat.shouldShowRequestPermissionRationale(
                activity, Manifest.permission.ACCESS_COARSE_LOCATION
            )
        )
    }
    LifecycleResumeEffect(locator) {
        locator.resume()
        onPauseOrDispose { locator.pause() }
    }
    ExploreLocationRow(
        locator,
        askPermission = {
            permission.launch(
                arrayOf(Manifest.permission.ACCESS_COARSE_LOCATION, Manifest.permission.ACCESS_FINE_LOCATION)
            )
        },
        openSettings = { app ->
            val intent = if (app) {
                Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.fromParts("package", context.packageName, null))
            } else {
                Intent(Settings.ACTION_LOCATION_SOURCE_SETTINGS)
            }
            context.startActivity(intent)
        },
        modifier = modifier
    )
}

@Composable
internal fun ExploreLocationRow(
    locator: ExploreLocator,
    askPermission: () -> Unit,
    openSettings: (Boolean) -> Unit,
    modifier: Modifier = Modifier
) {
    val state by locator.state.collectAsStateWithLifecycle()
    Row(modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(
            state.message, modifier = Modifier.weight(1f), fontFamily = InterFontFamily,
            fontSize = 12.sp, color = OpaclyTheme.colors.textSecondary
        )
        TextButton(
            modifier = Modifier.testTag("location_fab"),
            enabled = state != LocateState.LOADING && state != LocateState.REQUESTING,
            onClick = { locator.request(askPermission, openSettings) }
        ) {
            Icon(Icons.Default.MyLocation, contentDescription = "Current Location")
            Text(state.action, fontFamily = InterFontFamily)
        }
    }
}

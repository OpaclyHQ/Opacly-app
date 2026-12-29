package io.opacly.app.ui.driver

import android.Manifest
import android.content.Context
import android.content.pm.PackageManager
import android.location.Location
import android.location.LocationManager
import androidx.core.content.ContextCompat
import androidx.core.location.LocationManagerCompat
import com.google.android.gms.location.CurrentLocationRequest
import com.google.android.gms.location.LocationServices
import com.google.android.gms.location.Priority
import com.google.android.gms.tasks.CancellationTokenSource
import kotlin.coroutines.resume
import kotlinx.coroutines.suspendCancellableCoroutine

private const val FULL_TIMEOUT_MS = 12_000L
private const val FULL_MAX_AGE_MS = 30_000L

internal fun createPlatformLocationSource(context: Context): ExploreLocationSource = FusedLocationSource(context)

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
        val request = CurrentLocationRequest.Builder()
            .setPriority(priority)
            .setMaxUpdateAgeMillis(FULL_MAX_AGE_MS)
            .setDurationMillis(FULL_TIMEOUT_MS)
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

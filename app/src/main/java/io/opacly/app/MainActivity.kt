package io.opacly.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.opacly.app.data.security.AndroidBiometricVerifier
import io.opacly.app.ui.AppNavigation
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.theme.OpaclyAppTheme
import io.opacly.app.ui.theme.OpaclyTheme
import kotlinx.coroutines.launch

class MainActivity : FragmentActivity() {
    private val viewModel: ParkingViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val verifier = AndroidBiometricVerifier(this)
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.serveBiometrics(verifier) }
        }
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.RESUMED) {
                viewModel.biometricState.collect { state ->
                    if (state.enabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
                    if (state.locked && !state.busy && state.error == null) viewModel.unlockBiometric()
                }
            }
        }
        MapplsInitializer.initialize(application)

        val intentUri = intent?.data
        var initialEmail: String? = null
        var initialRole: String? = null
        if (intentUri != null && intentUri.scheme == "opacly" &&
            intentUri.host in setOf(null, "", "login", "portal", "open")
        ) {
            initialEmail = intentUri.getQueryParameter("email")?.trim()?.takeIf { it.isNotBlank() }
            initialRole = intentUri.getQueryParameter("role")?.trim()?.uppercase()
                ?.takeIf { it in setOf("DRIVER", "OWNER", "ADMIN") }
        }

        setContent {
            val isDarkMode by viewModel.isDarkMode.collectAsState()

            LaunchedEffect(isDarkMode) {
                enableEdgeToEdge(
                    statusBarStyle = if (isDarkMode) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    },
                    navigationBarStyle = if (isDarkMode) {
                        SystemBarStyle.dark(AndroidColor.TRANSPARENT)
                    } else {
                        SystemBarStyle.light(AndroidColor.TRANSPARENT, AndroidColor.TRANSPARENT)
                    }
                )
            }

            OpaclyAppTheme(darkTheme = isDarkMode) {
                Scaffold(
                    modifier = Modifier.fillMaxSize(),
                    containerColor = OpaclyTheme.colors.canvasEditorial
                ) { innerPadding ->
                    AppNavigation(
                        viewModel = viewModel,
                        modifier = Modifier.padding(innerPadding),
                        initialEmailFromDeepLink = initialEmail,
                        initialRoleFromDeepLink = initialRole
                    )
                }
            }
        }
    }

    override fun onPause() {
        // A system biometric dialog itself can pause the activity.
        if (!viewModel.biometricState.value.busy) viewModel.onBackground()
        super.onPause()
    }

    override fun onStop() {
        viewModel.onBackground()
        super.onStop()
    }
}

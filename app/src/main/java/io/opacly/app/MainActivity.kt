package io.opacly.app

import android.content.Intent
import android.graphics.Color as AndroidColor
import android.os.Bundle
import android.view.WindowManager
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.fragment.app.FragmentActivity
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import io.opacly.app.data.security.AndroidBiometricVerifier
import io.opacly.app.ui.AppNavigation
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.SessionStatus
import io.opacly.app.ui.components.LiquidGlassWelcomeOverlay
import io.opacly.app.ui.theme.OpaclyAppTheme
import io.opacly.app.ui.theme.OpaclyTheme
import kotlinx.coroutines.launch

// The only public destination is the verified home screen (or sign-in). Never read query claims.
internal fun Intent.isLoginLink(): Boolean {
    val uri = data ?: return false
    return action == Intent.ACTION_VIEW && uri.isHierarchical && uri.scheme == "opacly" &&
        uri.encodedAuthority == "login" && uri.encodedPath.orEmpty() in setOf("", "/") &&
        uri.encodedFragment == null
}

private fun Intent.consumeLink() =
    if (action == Intent.ACTION_VIEW || data != null) Intent(Intent.ACTION_MAIN) else this

class MainActivity : FragmentActivity() {
    private val viewModel: ParkingViewModel by viewModels()
    private var returningFromBackground = false

    override fun onCreate(savedInstanceState: Bundle?) {
        val loginLink = intent?.isLoginLink() == true
        intent?.let { setIntent(it.consumeLink()) }
        super.onCreate(savedInstanceState)
        // A new ViewModel already checks /me. Recheck a retained session before composing it.
        if (loginLink || savedInstanceState != null) viewModel.revalidateSession()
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

        setContent {
            val isDarkMode by viewModel.isDarkMode.collectAsState()
            val session by viewModel.sessionStatus.collectAsState()
            val biometricState by viewModel.biometricState.collectAsState()
            var splashDismissed by rememberSaveable { mutableStateOf(false) }
            val isAppReady = session != SessionStatus.Restoring
            val showWelcomeReveal = !splashDismissed && !biometricState.locked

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
                Box(modifier = Modifier.fillMaxSize()) {
                    Scaffold(
                        modifier = Modifier.fillMaxSize(),
                        containerColor = OpaclyTheme.colors.canvasEditorial
                    ) { innerPadding ->
                        AppNavigation(viewModel, Modifier.padding(innerPadding))
                    }

                    LiquidGlassWelcomeOverlay(
                        isAppReady = isAppReady,
                        visible = showWelcomeReveal,
                        onDismissed = { splashDismissed = true }
                    )
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        val sanitized = intent.consumeLink()
        super.onNewIntent(sanitized)
        setIntent(sanitized)
        if (intent.isLoginLink()) {
            returningFromBackground = false
            viewModel.revalidateSession()
        }
    }

    override fun onStart() {
        if (returningFromBackground) {
            returningFromBackground = false
            viewModel.revalidateSession()
        }
        super.onStart()
    }

    override fun onPause() {
        // A system biometric dialog itself can pause the activity.
        if (!viewModel.biometricState.value.busy) viewModel.onBackground()
        super.onPause()
    }

    override fun onStop() {
        returningFromBackground = true
        viewModel.onBackground()
        super.onStop()
    }
}

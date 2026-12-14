package io.opacly.app

import android.graphics.Color as AndroidColor
import android.os.Bundle
import androidx.activity.ComponentActivity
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
import com.mappls.sdk.maps.Mappls
import io.opacly.app.ui.AppNavigation
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.theme.OpaclyAppTheme
import io.opacly.app.ui.theme.OpaclyTheme

class MainActivity : ComponentActivity() {
    private val viewModel: ParkingViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        try {
            Mappls.getInstance(applicationContext)
        } catch (_: Throwable) {
            // Safe fallback when Mappls release config (.a.olf) is not bundled
        }

        val intentUri = intent?.data
        var initialEmail: String? = null
        var initialRole: String? = null
        if (intentUri != null && intentUri.scheme == "opacly") {
            initialEmail = intentUri.getQueryParameter("email")
            initialRole = intentUri.getQueryParameter("role")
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
}

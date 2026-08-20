package io.opacly.app

// [SPEC VERIFIED: /.app/app_platform_requirements.md - Android API 26+, Edge-to-Edge]
// [SPEC VERIFIED: /.app/app_navigation.md - Deep Link Handling (opacly:// scheme)]
// [SPEC VERIFIED: /.app/app_maps_location.md - Mappls SDK Initialization]
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.ui.Modifier
import io.opacly.app.ui.AppNavigation
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.theme.MyApplicationTheme
import com.mappls.sdk.maps.Mappls

class MainActivity : ComponentActivity() {
    private val viewModel: ParkingViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        Mappls.getInstance(applicationContext)
        
        // Extract deep link parameters if present for automated logins
        val intentUri = intent?.data
        var initialEmail: String? = null
        var initialRole: String? = null
        if (intentUri != null && intentUri.scheme == "opacly") {
            initialEmail = intentUri.getQueryParameter("email")
            initialRole = intentUri.getQueryParameter("role")
        }

        setContent {
            MyApplicationTheme {
                Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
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

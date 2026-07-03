package com.example

import android.net.Uri
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Scaffold
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.AppNavigation
import com.example.ui.ParkingViewModel
import com.example.ui.theme.MyApplicationTheme

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()

    // Handle deep link logins (e.g. opacly://login?email=test@example.com&role=DRIVER)
    val intentData: Uri? = intent?.data
    var deepLinkEmail: String? = null
    var deepLinkRole: String? = null
    if (intentData != null && intentData.scheme == "opacly") {
        deepLinkEmail = intentData.getQueryParameter("email")
        deepLinkRole = intentData.getQueryParameter("role")
    }

    setContent {
      MyApplicationTheme {
        val viewModel: ParkingViewModel = viewModel()
        Scaffold(modifier = Modifier.fillMaxSize()) { innerPadding ->
          AppNavigation(
              viewModel = viewModel,
              modifier = Modifier.padding(innerPadding),
              initialEmailFromDeepLink = deepLinkEmail,
              initialRoleFromDeepLink = deepLinkRole
          )
        }
      }
    }
  }
}

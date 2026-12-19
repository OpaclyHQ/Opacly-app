package io.opacly.app

import android.app.Application
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import io.opacly.app.data.network.RegisterRequest
import io.opacly.app.data.network.RegisterResponse
import io.opacly.app.data.network.TokenResponse
import io.opacly.app.ui.auth.WelcomeContent
import io.opacly.app.ui.authenticatedProfile
import io.opacly.app.ui.submitRegistration
import io.opacly.app.ui.theme.OpaclyAppTheme
import kotlinx.coroutines.runBlocking
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import retrofit2.Response

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class RegistrationComposeTest {
    @get:Rule val compose = createComposeRule()

    @Test
    fun registrationReturnsToSignInAndOnlySuccessfulLoginOpensTheServerRole() {
        val email = "operator@example.test"
        val chosenPassword = "Chosen pass 42!"
        val requests = mutableListOf<RegisterRequest>()
        val portals = mutableListOf<Pair<String, String>>()
        var loginAttempts = 0
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                WelcomeContent(
                    isDarkMode = false,
                    onToggleTheme = {},
                    quickFillEnabled = false,
                    onRegister = { request, complete ->
                        complete(runBlocking {
                            submitRegistration(request) {
                                requests += it
                                Response.success(RegisterResponse(true, "Created"))
                            }
                        })
                    },
                    onLogin = { submittedEmail, password, complete ->
                        loginAttempts++
                        assertEquals(email, submittedEmail)
                        val response = if (password == chosenPassword) {
                            Response.success(TokenResponse("fixture", "bearer", email, "Test", "DRIVER"))
                        } else {
                            Response.error<TokenResponse>(401, "{}".toResponseBody())
                        }
                        complete(runBlocking { response.authenticatedProfile { _, _ -> } })
                    },
                    onLoginSuccess = { account, role -> portals += account to role }
                )
            }
        }

        compose.onNodeWithText("Register").performScrollTo().performClick()
        compose.onNodeWithTag("register_email").performScrollTo().performTextInput(email)
        compose.onNodeWithTag("register_name").performScrollTo().performTextInput("Test")
        compose.onNodeWithTag("register_password").performScrollTo().performTextInput(chosenPassword)
        compose.onNodeWithText("Parking Operator").performScrollTo().performClick()
        compose.onNodeWithText("CREATE ACCOUNT").assertIsNotEnabled()
        compose.onNodeWithTag("register_terms").performScrollTo().performClick()
        compose.onNodeWithText("CREATE ACCOUNT").performScrollTo().performClick()

        compose.onNodeWithTag("email_input").assertTextContains(email)
        compose.runOnIdle {
            assertEquals(chosenPassword, requests.single().password)
            assertEquals("OWNER", requests.single().role)
            assertEquals("Independent", requests.single().vendor_type)
            assertTrue(requests.single().accepted_terms)
            assertEquals(0, loginAttempts)
            assertTrue(portals.isEmpty())
        }

        compose.onNodeWithTag("password_input").performScrollTo().performTextInput("incorrect")
        compose.onNodeWithTag("login_button").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(1, loginAttempts)
            assertTrue(portals.isEmpty())
        }
        compose.onNodeWithTag("password_input").performScrollTo().performTextInput(chosenPassword)
        compose.onNodeWithTag("login_button").performScrollTo().performClick()
        compose.runOnIdle {
            assertEquals(2, loginAttempts)
            assertEquals(listOf(email to "DRIVER"), portals)
        }
    }
}

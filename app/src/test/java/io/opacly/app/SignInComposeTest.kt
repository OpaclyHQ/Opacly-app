package io.opacly.app

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.semantics.SemanticsActions
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextContains
import androidx.compose.ui.test.click
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import androidx.compose.ui.test.performTouchInput
import io.opacly.app.data.UserProfile
import io.opacly.app.ui.auth.WelcomeContent
import io.opacly.app.ui.auth.allowedSignInPresets
import io.opacly.app.ui.auth.signInPresets
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class SignInComposeTest {
    @get:Rule val compose = createComposeRule()

    private val email = "driver@example.test"
    private val authError = mutableStateOf<String?>(null)

    private fun show(
        quickFill: Boolean = false,
        login: (String, String, (UserProfile?) -> Unit) -> Unit = { _, _, _ -> error("Unexpected login") },
        reset: ((String, (Boolean, String) -> Unit) -> Unit)? = null
    ) {
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                WelcomeContent(
                    isDarkMode = false,
                    onToggleTheme = {},
                    quickFillEnabled = quickFill,
                    onRegister = { _, _ -> error("Unexpected registration") },
                    onLogin = login,
                    authError = authError.value,
                    onClearAuthError = { authError.value = null },
                    onForgotPassword = reset,
                    onLoginSuccess = { _, _ -> error("Unexpected portal access") }
                )
            }
        }
    }

    private fun enter(tag: String, text: String) {
        compose.onNodeWithTag(tag).performScrollTo().performTextInput(text)
    }

    private fun assertEmpty(tag: String) {
        val field = compose.onNodeWithTag(tag).fetchSemanticsNode()
        assertEquals("", field.config[SemanticsProperties.EditableText].text)
    }

    @Test
    fun releaseDeniesPresetsEvenWithFlagAndRepeatedLogoTapsHaveNoAction() {
        assertTrue(allowedSignInPresets(debugBuild = false, quickFillEnabled = true).isEmpty())
        assertTrue(allowedSignInPresets(debugBuild = true, quickFillEnabled = false).isEmpty())
        show()
        val logo = compose.onNodeWithTag("app_logo_canvas").performScrollTo()
        assertFalse(logo.fetchSemanticsNode().config.contains(SemanticsActions.OnClick))
        logo.performTouchInput { repeat(7) { click() } }
        compose.onNodeWithText("DEBUG SANDBOX ACCOUNTS").assertDoesNotExist()
        assertEmpty("email_input")
        assertEmpty("password_input")
    }

    @Test
    fun enabledFlagOnlyProvidesEmailShortcutsOnDebugBuildsAndNeverSubmits() {
        show(quickFill = true)
        assertEmpty("email_input")
        assertEmpty("password_input")
        if (BuildConfig.DEBUG) {
            val preset = signInPresets.first().first
            enter("password_input", "typed before selecting a different account")
            compose.onNodeWithText(preset).performScrollTo().performClick()
            compose.onNodeWithTag("email_input").assertTextContains(preset)
            assertEmpty("password_input")
            compose.onNodeWithTag("login_button").performScrollTo().performClick()
            compose.onNodeWithTag("auth_error_text").assertExists()
        } else {
            assertTrue(signInPresets.isEmpty())
            compose.onNodeWithText("DEBUG SANDBOX ACCOUNTS").assertDoesNotExist()
        }
    }

    @Test
    fun passwordIsMaskedAndClearedBeforeServerReplyAndRejectionKeepsFormOpen() {
        val entered = " chosen value 42! "
        lateinit var finish: (UserProfile?) -> Unit
        show(login = { account, password, callback ->
            assertEquals(email, account)
            assertEquals(entered, password)
            finish = callback
        })
        enter("email_input", email)
        enter("password_input", entered)
        val password = compose.onNodeWithTag("password_input")
        assertTrue(password.fetchSemanticsNode().config.contains(SemanticsProperties.Password))
        compose.onNodeWithTag("login_button").performScrollTo().performClick()
        assertEmpty("password_input")
        password.assertIsNotEnabled()
        compose.onNodeWithTag("forgot_password_button").assertDoesNotExist()
        compose.runOnIdle {
            authError.value = "Sign-in was rejected."
            finish(null)
        }
        compose.onNodeWithTag("auth_error_text").assertTextContains("Sign-in was rejected.")
        password.assertIsEnabled()
        enter("password_input", "another attempt")
        compose.onNodeWithTag("auth_error_text").assertDoesNotExist()
        compose.onNodeWithText("Register").performScrollTo().performClick()
        compose.onNodeWithText("Sign In").performScrollTo().performClick()
        assertEmpty("password_input")
    }

    @Test
    fun resetClearsPasswordAndOnlyShowsAnAcknowledgmentAfterServerAcceptance() {
        lateinit var reply: (Boolean, String) -> Unit
        show(reset = { account, callback ->
            assertEquals(email, account)
            reply = callback
        })
        enter("email_input", email)
        enter("password_input", "never part of recovery")
        val reset = compose.onNodeWithTag("forgot_password_button")
        reset.performScrollTo().performClick()
        assertEmpty("password_input")
        compose.onNodeWithTag("recovery_accepted").assertDoesNotExist()
        compose.runOnIdle { reply(false, "Unable to reach the reset service.") }
        compose.onNodeWithTag("auth_error_text").assertTextContains("Unable to reach the reset service.")
        compose.onNodeWithTag("recovery_accepted").assertDoesNotExist()
        reset.performScrollTo().performClick()
        val accepted = "Reset request accepted. Email delivery is not confirmed."
        compose.runOnIdle { reply(true, accepted) }
        compose.onNodeWithTag("recovery_accepted").assertTextContains(accepted)
        compose.onNodeWithTag("auth_error_text").assertDoesNotExist()
        enter("password_input", "signing in")
        compose.onNodeWithTag("recovery_accepted").assertDoesNotExist()
    }

    @Test
    fun unsupportedRecoveryDoesNotClaimDelivery() {
        show()
        enter("email_input", email)
        compose.onNodeWithTag("forgot_password_button").performScrollTo().performClick()
        compose.onNodeWithTag("auth_error_text").assertTextContains("Password recovery is unavailable.")
        compose.onNodeWithTag("recovery_accepted").assertDoesNotExist()
    }
}

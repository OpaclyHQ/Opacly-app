package io.opacly.app

import android.app.Application
import androidx.compose.runtime.mutableStateOf
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.assertIsEnabled
import androidx.compose.ui.test.assertIsNotEnabled
import androidx.compose.ui.test.assertTextEquals
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performImeAction
import androidx.compose.ui.test.performTextReplacement
import io.opacly.app.data.GeminiService
import io.opacly.app.ui.driver.CopilotContent
import io.opacly.app.ui.theme.OpaclyAppTheme
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(application = Application::class)
class CopilotComposeTest {
    @get:Rule val compose = createComposeRule()
    private val pending = mutableStateOf(false)
    private val enabled = mutableStateOf(true)
    private val error = mutableStateOf<String?>(null)
    private val submissions = mutableListOf<Pair<String, String>>()
    private var clears = 0
    private val input get() = compose.onNodeWithTag("ai_chat_input")
    private val send get() = compose.onNodeWithTag("ai_chat_send_btn")
    private val feedback get() = compose.onNodeWithTag("ai_chat_feedback")

    private fun show(accept: Boolean = true) {
        compose.setContent {
            OpaclyAppTheme(darkTheme = false) {
                CopilotContent(
                    messages = emptyList(),
                    isLoading = pending.value,
                    enabled = enabled.value,
                    error = error.value,
                    onSend = { text, mode ->
                        submissions.add(text to mode)
                        pending.value = accept
                        accept
                    },
                    onClear = {
                        clears++
                        pending.value = false
                        error.value = null
                    }
                )
            }
        }
    }

    @Test fun keyboardAndButtonSharePendingGuardAndClearRemainsAvailable() {
        show()
        compose.onNodeWithText("Places").assertDoesNotExist()
        input.performClick().performTextReplacement("  Check rates  ")
        input.performImeAction()
        input.assertIsNotEnabled()
        send.assertIsNotEnabled()
        compose.onNodeWithText("Clear").performClick()
        input.assertIsEnabled()
        send.assertIsNotEnabled()
        compose.onNodeWithText("Deep").performClick()
        input.performTextReplacement("Compare rates")
        send.assertIsEnabled().performClick()
        input.assertIsNotEnabled()
        send.assertIsNotEnabled()
        assertEquals(1, clears)
        assertEquals(
            listOf("Check rates" to "low_latency", "Compare rates" to "high_thinking"),
            submissions
        )
    }

    @Test fun whitespaceAndOverLimitPromptsCannotSubmitByEitherPath() {
        show()
        input.performClick().performTextReplacement("   ")
        send.assertIsNotEnabled()
        input.performImeAction()
        val limit = GeminiService.MAX_PROMPT_LENGTH
        input.performTextReplacement("a".repeat(limit + 1))
        feedback.assertTextEquals("Use $limit characters or fewer.")
        send.assertIsNotEnabled()
        input.performImeAction()
        assertTrue(submissions.isEmpty())
        input.performTextReplacement("a".repeat(limit))
        feedback.assertDoesNotExist()
        send.assertIsEnabled()
    }

    @Test fun revokedAccessStopsEditingAndDiscardsThePrivateDraft() {
        show()
        input.performTextReplacement("Private draft")
        send.assertIsEnabled()
        compose.runOnIdle { enabled.value = false }
        input.assertIsNotEnabled()
        send.assertIsNotEnabled()
        feedback.assertIsDisplayed().assertTextEquals("Copilot is currently unavailable.")
        compose.runOnIdle { enabled.value = true }
        feedback.assertDoesNotExist()
        send.assertIsNotEnabled()
        assertTrue(submissions.isEmpty())
    }

    @Test fun rejectedSubmissionPreservesInputAndClearDismissesTheSeparateError() {
        show(accept = false)
        input.performTextReplacement("My question")
        send.performClick()
        compose.runOnIdle { error.value = "Try again later." }
        feedback.assertTextEquals("Try again later.")
        input.assertTextEquals("My question")
        compose.onNodeWithText("Clear").performClick()
        feedback.assertDoesNotExist()
        send.assertIsNotEnabled()
        assertEquals(1, clears)
    }
}

package io.opacly.app.ui.driver

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import io.opacly.app.data.GeminiService
import io.opacly.app.ui.ChatMessage
import io.opacly.app.ui.ParkingViewModel
import io.opacly.app.ui.theme.*

@Composable
fun DriverAiScreen(viewModel: ParkingViewModel) {
    val messages by viewModel.chatMessages.collectAsStateWithLifecycle()
    val isLoading by viewModel.isChatLoading.collectAsStateWithLifecycle()
    val error by viewModel.chatError.collectAsStateWithLifecycle()
    val policy by viewModel.featurePolicy.collectAsStateWithLifecycle()
    CopilotContent(messages, isLoading, policy.copilot, error, viewModel::askGemini, viewModel::clearChat)
}

@Composable
internal fun CopilotContent(
    messages: List<ChatMessage>,
    isLoading: Boolean,
    enabled: Boolean,
    error: String?,
    onSend: (String, String) -> Boolean,
    onClear: () -> Unit
) {
    val colors = OpaclyTheme.colors
    var textInput by remember(enabled) { mutableStateOf("") }
    val navigation = driverNavigation()
    val selectedAiMode = navigation.mode
    val listState = rememberLazyListState()
    val keyboardController = LocalSoftwareKeyboardController.current
    val canEdit = enabled && !isLoading
    val tooLong = textInput.length > GeminiService.MAX_PROMPT_LENGTH
    val canSend = canEdit && !tooLong && textInput.isNotBlank()

    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) {
            listState.animateScrollToItem(messages.size - 1)
        }
    }

    fun sendPrompt() {
        if (canSend && onSend(textInput.trim(), selectedAiMode)) {
            textInput = ""
            keyboardController?.hide()
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(colors.canvasEditorial)
            .imePadding()
            .padding(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = "OPACLY Copilot",
                    fontFamily = GeistFontFamily,
                    fontSize = 22.sp,
                    fontWeight = FontWeight.Bold,
                    color = colors.textPrimary
                )
                Text(
                    text = "Ask about parking, rates, or bookings.",
                    fontFamily = InterFontFamily,
                    fontSize = 12.sp,
                    color = colors.textSecondary
                )
            }
            TextButton(onClick = {
                textInput = ""
                onClear()
            }) {
                Text("Clear", fontFamily = InterFontFamily, color = colors.interactiveDefault)
            }
        }

        Spacer(modifier = Modifier.height(8.dp))

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            listOf(
                "low_latency" to "Fast",
                "high_thinking" to "Deep"
            ).forEach { (mode, label) ->
                val active = selectedAiMode == mode
                Surface(
                    modifier = Modifier.clickable(enabled = canEdit) { navigation.mode = mode },
                    shape = OpaclyShapes.BadgeShape,
                    color = if (active) colors.brandPurple else colors.surfaceDefault,
                    border = BorderStroke(1.dp, if (active) colors.brandPurple else colors.borderDefault)
                ) {
                    Text(
                        text = label,
                        fontFamily = InterFontFamily,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        color = if (active) colors.brandChartreuse else colors.textSecondary,
                        modifier = Modifier.padding(horizontal = 12.dp, vertical = 6.dp)
                    )
                }
            }
        }

        Spacer(modifier = Modifier.height(12.dp))

        LazyColumn(
            state = listState,
            verticalArrangement = Arrangement.spacedBy(10.dp),
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
        ) {
            items(messages) { msg ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (msg.isUser) Arrangement.End else Arrangement.Start
                ) {
                    Surface(
                        color = if (msg.isUser) colors.brandPurple else colors.surfaceDefault,
                        shape = OpaclyShapes.CardShape,
                        border = if (msg.isUser) null else BorderStroke(1.dp, colors.borderDefault),
                        modifier = Modifier.widthIn(max = 300.dp)
                    ) {
                        Text(
                            text = msg.text,
                            fontFamily = InterFontFamily,
                            fontSize = 14.sp,
                            lineHeight = 20.sp,
                            color = if (msg.isUser) Color.White else colors.textPrimary,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }
            if (isLoading) {
                item {
                    CircularProgressIndicator(
                        color = colors.interactiveDefault,
                        modifier = Modifier.size(24.dp)
                    )
                }
            }
        }

        val feedback = when {
            !enabled -> "Copilot is currently unavailable."
            tooLong -> "Use ${GeminiService.MAX_PROMPT_LENGTH} characters or fewer."
            else -> error
        }
        feedback?.let {
            Text(
                text = it,
                color = colors.sysError,
                fontFamily = InterFontFamily,
                fontSize = 13.sp,
                modifier = Modifier.testTag("ai_chat_feedback")
            )
        }
        Spacer(modifier = Modifier.height(10.dp))

        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            OutlinedTextField(
                value = textInput,
                onValueChange = { textInput = it },
                enabled = canEdit,
                isError = tooLong,
                placeholder = { Text("Ask OPACLY Copilot...", fontFamily = InterFontFamily) },
                shape = OpaclyShapes.InputShape,
                singleLine = true,
                keyboardOptions = KeyboardOptions(imeAction = ImeAction.Send),
                keyboardActions = KeyboardActions(onSend = { sendPrompt() }),
                modifier = Modifier
                    .weight(1f)
                    .testTag("ai_chat_input")
            )

            IconButton(
                onClick = ::sendPrompt,
                enabled = canSend,
                modifier = Modifier
                    .size(48.dp)
                    .clip(OpaclyShapes.ButtonShape)
                    .background(
                        if (canSend) colors.interactiveDefault
                        else colors.borderDefault
                    )
                    .testTag("ai_chat_send_btn")
            ) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.Send,
                    contentDescription = "Send",
                    tint = Color.White
                )
            }
        }
    }
}

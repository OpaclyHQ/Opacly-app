package io.opacly.app.ui.components

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import io.opacly.app.ui.theme.GeistFontFamily
import io.opacly.app.ui.theme.InterFontFamily
import io.opacly.app.ui.theme.OpaclyShapes
import io.opacly.app.ui.theme.OpaclyTheme

data class LegalDocMeta(
    val key: String,
    val title: String,
    val assetFile: String
)

val OPACLY_LEGAL_DOCS = listOf(
    LegalDocMeta("terms", "Terms & Conditions", "legal/terms.txt"),
    LegalDocMeta("privacy", "Privacy Policy", "legal/privacy.txt"),
    LegalDocMeta("refund", "Cancellation & Refund Policy", "legal/refund.txt"),
    LegalDocMeta("dpdp", "DPDP Act 2023 Data Rights", "legal/dpdp.txt"),
    LegalDocMeta("cookies", "Local Storage & Cookie Policy", "legal/cookies.txt"),
    LegalDocMeta("security", "Security Policy", "legal/security.txt"),
    LegalDocMeta("notices", "Third-Party Notices", "legal/notices.txt")
)

@Composable
fun LegalDocumentDialog(
    docType: String,
    onDismiss: () -> Unit
) {
    val context = LocalContext.current
    val colors = OpaclyTheme.colors
    val meta = OPACLY_LEGAL_DOCS.find { it.key == docType }
        ?: LegalDocMeta("terms", "Legal Notice", "legal/terms.txt")

    val bodyText = remember(meta.assetFile) {
        try {
            context.assets.open(meta.assetFile).bufferedReader().use { it.readText() }
        } catch (e: Exception) {
            "Document unavailable. Please contact opacly.main.1@gmail.com."
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = colors.surfaceDefault,
        titleContentColor = colors.textPrimary,
        textContentColor = colors.textSecondary,
        shape = OpaclyShapes.CardShapeLarge,
        title = {
            Text(
                text = meta.title,
                fontFamily = GeistFontFamily,
                fontWeight = FontWeight.Bold,
                fontSize = 18.sp
            )
        },
        text = {
            Box(
                modifier = Modifier
                    .heightIn(max = 380.dp)
                    .verticalScroll(rememberScrollState())
            ) {
                Text(
                    text = bodyText,
                    fontFamily = InterFontFamily,
                    fontSize = 13.sp,
                    lineHeight = 20.sp,
                    color = colors.textSecondary
                )
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text(
                    text = "Close",
                    fontFamily = InterFontFamily,
                    fontWeight = FontWeight.SemiBold,
                    color = colors.interactiveDefault
                )
            }
        }
    )
}

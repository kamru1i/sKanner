package me.kamrulislam.skanner.ui.ocr

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.widget.Toast
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.AutoAwesome
import androidx.compose.material.icons.rounded.ContentCopy
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Save
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import me.kamrulislam.skanner.AppContainer
import me.kamrulislam.skanner.ocr.OcrMode
import me.kamrulislam.skanner.ui.theme.SharpGreen

/**
 * Reusable interactive OCR Studio sheet supporting:
 *  - Offline Bangla + English (Tesseract 5.5 OpenMP)
 *  - Ultra-fast Offline Latin (ML Kit v2)
 *  - Optional Gemini 2.5 Flash Vision AI Ultra (handwriting, tables, complex Bangla deeds/NIDs)
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun OcrStudioSheet(
    title: String,
    container: AppContainer,
    initialText: String,
    autoRunIfBlank: Boolean = true,
    allowSaveEdits: Boolean = true,
    onRunOcr: suspend (OcrMode, String) -> String,
    onSaveText: (suspend (String) -> Unit)? = null,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true)

    var selectedMode by remember { mutableStateOf(container.ocrPrefs.preferredMode) }
    var geminiKey by remember { mutableStateOf(container.ocrPrefs.geminiApiKey) }
    var showKeyInput by remember { mutableStateOf(selectedMode == OcrMode.AI_GEMINI_VISION && geminiKey.isBlank()) }
    var ocrText by remember(initialText) { mutableStateOf(initialText) }
    var isRunning by remember { mutableStateOf(false) }
    var errorMsg by remember { mutableStateOf<String?>(null) }
    var hasAutoStarted by remember { mutableStateOf(false) }

    fun executeOcr(mode: OcrMode) {
        if (mode == OcrMode.AI_GEMINI_VISION && geminiKey.isBlank()) {
            showKeyInput = true
            errorMsg = "Paste your free Google AI Studio Gemini API key below, then tap Save & Run."
            return
        }
        scope.launch {
            isRunning = true
            errorMsg = null
            runCatching {
                onRunOcr(mode, geminiKey)
            }.onSuccess { result ->
                ocrText = result
                isRunning = false
                if (result.isBlank()) {
                    errorMsg = "No text detected. Try switching to True Scan or ✨ AI Ultra."
                }
            }.onFailure { err ->
                isRunning = false
                errorMsg = err.message ?: "OCR failed."
            }
        }
    }

    if (autoRunIfBlank && initialText.isBlank() && !hasAutoStarted && !isRunning) {
        hasAutoStarted = true
        if (selectedMode != OcrMode.AI_GEMINI_VISION || geminiKey.isNotBlank()) {
            executeOcr(selectedMode)
        }
    }

    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = sheetState,
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 20.dp)
                .padding(bottom = 28.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Button(
                    enabled = !isRunning,
                    onClick = { executeOcr(selectedMode) },
                    contentPadding = PaddingValues(horizontal = 12.dp, vertical = 6.dp),
                ) {
                    if (isRunning) {
                        CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    } else {
                        Icon(Icons.Rounded.Refresh, null, Modifier.size(16.dp))
                    }
                    Spacer(Modifier.width(4.dp))
                    Text(if (isRunning) "Scanning…" else "Run OCR")
                }
            }

            // Engine selector chips
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(OcrMode.entries) { mode ->
                    FilterChip(
                        selected = selectedMode == mode,
                        onClick = {
                            selectedMode = mode
                            container.ocrPrefs.preferredMode = mode
                            errorMsg = null
                            showKeyInput = mode == OcrMode.AI_GEMINI_VISION && geminiKey.isBlank()
                        },
                        leadingIcon = if (mode == OcrMode.AI_GEMINI_VISION) {
                            { Icon(Icons.Rounded.AutoAwesome, null, Modifier.size(15.dp)) }
                        } else null,
                        label = { Text(mode.label, maxLines = 1) },
                    )
                }
            }

            Text(
                text = selectedMode.subtitle + " · Shadow-stripped pre-pass",
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )

            if (selectedMode == OcrMode.AI_GEMINI_VISION) {
                if (showKeyInput || geminiKey.isBlank()) {
                    Surface(
                        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.55f),
                        shape = RoundedCornerShape(12.dp),
                    ) {
                        Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            Text(
                                "Free Gemini API Key (aistudio.google.com/apikey)",
                                style = MaterialTheme.typography.labelMedium,
                                fontWeight = FontWeight.SemiBold,
                            )
                            OutlinedTextField(
                                value = geminiKey,
                                onValueChange = { geminiKey = it },
                                placeholder = { Text("AIza…") },
                                singleLine = true,
                                visualTransformation = PasswordVisualTransformation(),
                                modifier = Modifier.fillMaxWidth(),
                            )
                            Button(
                                onClick = {
                                    container.ocrPrefs.geminiApiKey = geminiKey
                                    showKeyInput = false
                                    executeOcr(OcrMode.AI_GEMINI_VISION)
                                },
                                enabled = geminiKey.isNotBlank() && !isRunning,
                            ) {
                                Text("Save Key & Run AI Ultra")
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Gemini API key saved", color = SharpGreen, style = MaterialTheme.typography.labelSmall)
                        TextButton(onClick = { showKeyInput = true }) { Text("Change Key") }
                    }
                }
            }

            errorMsg?.let { msg ->
                Surface(
                    color = MaterialTheme.colorScheme.errorContainer,
                    shape = RoundedCornerShape(10.dp),
                    modifier = Modifier.fillMaxWidth(),
                ) {
                    Text(
                        text = msg,
                        color = MaterialTheme.colorScheme.onErrorContainer,
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(10.dp),
                    )
                }
            }

            OutlinedTextField(
                value = ocrText,
                onValueChange = { ocrText = it },
                label = { Text("Extracted Text (Editable)") },
                placeholder = { Text(if (isRunning) "Extracting text from shadow-cleaned page…" else "Tap Run OCR to extract Bangla & English text") },
                minLines = 7,
                maxLines = 14,
                modifier = Modifier.fillMaxWidth(),
            )

            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
            ) {
                Button(
                    onClick = {
                        val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                        cm.setPrimaryClip(ClipData.newPlainText("sKanner OCR", ocrText))
                        Toast.makeText(context, "Copied to clipboard!", Toast.LENGTH_SHORT).show()
                    },
                    enabled = ocrText.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.ContentCopy, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Copy")
                }
                if (allowSaveEdits && onSaveText != null) {
                    OutlinedButton(
                        onClick = {
                            scope.launch {
                                onSaveText(ocrText)
                                Toast.makeText(context, "OCR text saved", Toast.LENGTH_SHORT).show()
                            }
                        },
                        enabled = ocrText.isNotBlank(),
                        modifier = Modifier.weight(1f),
                    ) {
                        Icon(Icons.Rounded.Save, null, Modifier.size(16.dp))
                        Spacer(Modifier.width(4.dp))
                        Text("Save")
                    }
                }
                OutlinedButton(
                    onClick = {
                        val intent = Intent(Intent.ACTION_SEND).apply {
                            type = "text/plain"
                            putExtra(Intent.EXTRA_TEXT, ocrText)
                        }
                        context.startActivity(Intent.createChooser(intent, "Share Text"))
                    },
                    enabled = ocrText.isNotBlank(),
                    modifier = Modifier.weight(1f),
                ) {
                    Icon(Icons.Rounded.Share, null, Modifier.size(16.dp))
                    Spacer(Modifier.width(4.dp))
                    Text("Share")
                }
            }
            Spacer(Modifier.height(4.dp))
        }
    }
}

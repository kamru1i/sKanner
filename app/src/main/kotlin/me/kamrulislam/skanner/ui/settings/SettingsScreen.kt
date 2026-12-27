package me.kamrulislam.skanner.ui.settings

import android.content.Intent
import android.net.Uri
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.ArrowBack
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.CloudUpload
import androidx.compose.material.icons.rounded.FolderOpen
import androidx.compose.material.icons.rounded.SystemUpdate
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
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
import me.kamrulislam.skanner.BuildConfig
import me.kamrulislam.skanner.ocr.OcrMode
import me.kamrulislam.skanner.ui.theme.SharpGreen
import me.kamrulislam.skanner.update.UpdateCheckResult

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SettingsScreen(
    container: AppContainer,
    onBack: () -> Unit,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val cloudConfig by container.cloudBackup.config.collectAsState()

    var githubRepo by remember { mutableStateOf(container.updateChecker.githubRepo) }
    var driveTokenInput by remember { mutableStateOf(cloudConfig.driveAccessToken) }
    var showAdvancedDrive by remember { mutableStateOf(false) }
    var preferredOcrMode by remember { mutableStateOf(container.ocrPrefs.preferredMode) }
    var geminiKeyInput by remember { mutableStateOf(container.ocrPrefs.geminiApiKey) }
    var checkingUpdate by remember { mutableStateOf(false) }
    var updateResult by remember { mutableStateOf<UpdateCheckResult?>(null) }

    val folderPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocumentTree(),
    ) { uri ->
        if (uri != null) {
            container.cloudBackup.saveSafFolder(uri)
            Toast.makeText(context, "Cloud backup folder connected!", Toast.LENGTH_SHORT).show()
        }
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Settings & Free Cloud") },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Rounded.ArrowBack, contentDescription = "Back")
                    }
                },
            )
        },
    ) { padding ->
        Column(
            modifier = Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            // Card 1: Zero-Cost Cloud Storage Backup
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (cloudConfig.isConfigured) Icons.Rounded.CloudDone else Icons.Rounded.CloudUpload,
                            contentDescription = null,
                            tint = if (cloudConfig.isConfigured) SharpGreen else MaterialTheme.colorScheme.primary,
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Free Cloud Storage Auto-Backup",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        "Pick your own Google Drive, OneDrive, Nextcloud, or local backup folder once. " +
                            "Zero server cost, zero OAuth login required.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    if (!cloudConfig.safFolderLabel.isNullOrBlank()) {
                        Text(
                            text = "Connected folder: ${cloudConfig.safFolderLabel}",
                            style = MaterialTheme.typography.bodyMedium,
                            color = SharpGreen,
                            fontWeight = FontWeight.Medium,
                        )
                    }
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { folderPicker.launch(null) }) {
                            Icon(Icons.Rounded.FolderOpen, null)
                            Spacer(Modifier.width(6.dp))
                            Text(if (cloudConfig.safFolderLabel == null) "Select Cloud Folder" else "Change Folder")
                        }
                        if (cloudConfig.safFolderLabel != null) {
                            OutlinedButton(onClick = { container.cloudBackup.clearSafFolder() }) {
                                Text("Unlink")
                            }
                        }
                    }
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Text("Auto-backup every exported PDF", style = MaterialTheme.typography.bodyMedium)
                        Switch(
                            checked = cloudConfig.autoBackupEnabled,
                            onCheckedChange = { container.cloudBackup.setAutoBackupEnabled(it) },
                        )
                    }
                    cloudConfig.lastStatus?.let { status ->
                        Text(
                            "Last status: $status",
                            style = MaterialTheme.typography.labelSmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                        )
                    }

                    TextButton(onClick = { showAdvancedDrive = !showAdvancedDrive }) {
                        Text(if (showAdvancedDrive) "Hide Google Drive API Token" else "Advanced: Direct Google Drive REST API v3")
                    }
                    if (showAdvancedDrive) {
                        OutlinedTextField(
                            value = driveTokenInput,
                            onValueChange = { driveTokenInput = it },
                            label = { Text("OAuth Bearer Token (drive.file scope)") },
                            singleLine = true,
                            modifier = Modifier.fillMaxWidth(),
                        )
                        Button(onClick = {
                            container.cloudBackup.saveDriveAccessToken(driveTokenInput)
                            Toast.makeText(context, "Drive API token saved", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Save Token")
                        }
                    }
                }
            }

            // Card 2: Free App Updates (No Play Store $25 Fee)
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.SystemUpdate, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "Free App Updates (GitHub Releases)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        "Current version: v${BuildConfig.VERSION_NAME} (Android 13–16 · minSdk 33 · targetSdk 36 · 16 KB Aligned)",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    OutlinedTextField(
                        value = githubRepo,
                        onValueChange = {
                            githubRepo = it
                            container.updateChecker.githubRepo = it
                        },
                        label = { Text("GitHub Repository (owner/repo)") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Button(
                        enabled = !checkingUpdate,
                        onClick = {
                            scope.launch {
                                checkingUpdate = true
                                updateResult = container.updateChecker.checkForUpdate(BuildConfig.VERSION_NAME)
                                checkingUpdate = false
                            }
                        },
                    ) {
                        if (checkingUpdate) {
                            CircularProgressIndicator(strokeWidth = 2.dp, modifier = Modifier.height(18.dp).width(18.dp))
                            Spacer(Modifier.width(8.dp))
                        }
                        Text(if (checkingUpdate) "Checking…" else "Check for Updates")
                    }

                    when (val res = updateResult) {
                        is UpdateCheckResult.UpToDate -> {
                            Text("You're up to date (v${res.currentVersion}).", color = SharpGreen, style = MaterialTheme.typography.bodySmall)
                        }
                        is UpdateCheckResult.Error -> {
                            Text(res.message, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
                        }
                        is UpdateCheckResult.UpdateAvailable -> {
                            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                                Text(
                                    "New version available: ${res.latestVersion}",
                                    fontWeight = FontWeight.SemiBold,
                                    color = SharpGreen,
                                )
                                if (res.releaseNotes.isNotBlank()) {
                                    Text(res.releaseNotes, style = MaterialTheme.typography.bodySmall)
                                }
                                Button(onClick = {
                                    val url = res.apkDownloadUrl ?: res.releasePageUrl
                                    context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)))
                                }) {
                                    Text(if (res.apkDownloadUrl != null) "Download APK" else "Open Release Page")
                                }
                            }
                        }
                        null -> Unit
                    }
                }
            }

            // Card 3: OCR Engine & Optional AI Ultra Key
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.TextFields, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text(
                            "OCR Engine (বাংলা + English)",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                    Text(
                        "Default OCR runs 100% offline with Tesseract 5.5 OpenMP (ben+eng). " +
                            "Optionally add a free Google AI Studio Gemini API key for AI Ultra handwriting & table accuracy.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(OcrMode.entries) { mode ->
                            FilterChip(
                                selected = preferredOcrMode == mode,
                                onClick = {
                                    preferredOcrMode = mode
                                    container.ocrPrefs.preferredMode = mode
                                },
                                label = { Text(mode.label, maxLines = 1) },
                            )
                        }
                    }
                    OutlinedTextField(
                        value = geminiKeyInput,
                        onValueChange = { geminiKeyInput = it },
                        label = { Text("Optional Gemini API Key (AI Ultra OCR)") },
                        placeholder = { Text("AIza…") },
                        singleLine = true,
                        visualTransformation = PasswordVisualTransformation(),
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = {
                            container.ocrPrefs.geminiApiKey = geminiKeyInput
                            Toast.makeText(context, "Gemini OCR key saved!", Toast.LENGTH_SHORT).show()
                        }) {
                            Text("Save Key")
                        }
                        if (geminiKeyInput.isNotBlank()) {
                            OutlinedButton(onClick = {
                                geminiKeyInput = ""
                                container.ocrPrefs.geminiApiKey = ""
                                Toast.makeText(context, "Gemini key cleared", Toast.LENGTH_SHORT).show()
                            }) {
                                Text("Clear")
                            }
                        }
                    }
                }
            }

            // Card 4: Build & Privacy Info
            Card(shape = RoundedCornerShape(16.dp), modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(Icons.Rounded.VerifiedUser, null, tint = MaterialTheme.colorScheme.primary)
                        Spacer(Modifier.width(8.dp))
                        Text("Privacy & Engine", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    }
                    Text("• 100% On-Device Processing (OpenCV 4.14.0 + Tesseract 5.5 বাংলা+EN + ML Kit)", style = MaterialTheme.typography.bodySmall)
                    Text("• Zero Watermarks, Zero Ads, Zero Forced Login", style = MaterialTheme.typography.bodySmall)
                    Text("• Android 13–16 (minSdk 33 · targetSdk 36 · 16 KB Aligned)", style = MaterialTheme.typography.bodySmall)
                    Text("• Firebase App Distribution & Play Internal Testing Compatible", style = MaterialTheme.typography.bodySmall)
                }
            }
        }
    }
}

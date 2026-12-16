package com.example.ui.screens

import android.app.TimePickerDialog
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.provider.Settings
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Logout
import androidx.compose.material.icons.rounded.AudioFile
import androidx.compose.material.icons.rounded.CloudDone
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.PhonelinkLock
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.credentials.CredentialManager
import com.example.alarm.ReminderAlarmScheduler
import com.example.auth.onGoogleSignInClicked
import com.example.auth.signOutGoogle
import com.example.model.ImportMode
import com.example.model.ImportPreview
import com.example.model.PersistenceMode
import com.example.model.QuietBehavior
import com.example.model.RecurrenceEngine
import com.example.model.SoundProfile
import com.example.model.ThemeMode
import com.example.model.ToneSource
import com.example.model.UserPreferences
import com.google.firebase.Firebase
import com.google.firebase.FirebaseApp
import com.google.firebase.auth.auth
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@OptIn(ExperimentalLayoutApi::class)
@Composable
fun SettingsScreen(
    preferences: UserPreferences,
    isCloudMode: Boolean,
    importPreview: ImportPreview?,
    onSavePreferences: (UserPreferences) -> Unit,
    onPreviewTone: (ToneSource, String?) -> Unit,
    onBuildExportJson: suspend () -> Result<String>,
    onParseImportJson: (String) -> Unit,
    onConfirmImport: (ImportMode) -> Unit,
    onDismissImportPreview: () -> Unit,
    onSwitchedToCloud: () -> Unit,
    onSwitchedToOffline: () -> Unit,
    onShowMessage: (String) -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val credentialManager = remember { CredentialManager.create(context) }
    var isAuthBusy by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json")
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        scope.launch {
            onBuildExportJson()
                .onSuccess { jsonText ->
                    runCatching {
                        context.contentResolver.openOutputStream(uri)?.use { out ->
                            out.write(jsonText.toByteArray(Charsets.UTF_8))
                        } ?: error("Cannot open destination file")
                    }.onSuccess {
                        onShowMessage("Backup exported successfully")
                    }.onFailure { err ->
                        onShowMessage(err.message ?: "Failed to write backup file")
                    }
                }
                .onFailure { err ->
                    onShowMessage(err.message ?: "Failed to prepare backup")
                }
        }
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri == null) return@rememberLauncherForActivityResult
        runCatching {
            context.contentResolver.openInputStream(uri)?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }
                ?: error("Unable to read selected file")
        }.onSuccess { jsonText ->
            onParseImportJson(jsonText)
        }.onFailure { err ->
            onShowMessage(err.message ?: "Failed to read backup file")
        }
    }

    val defaultAudioLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument()
    ) { uri: Uri? ->
        if (uri != null) {
            runCatching {
                context.contentResolver.takePersistableUriPermission(
                    uri,
                    Intent.FLAG_GRANT_READ_URI_PERMISSION
                )
            }
            val label = queryDisplayName(context, uri)
            onSavePreferences(
                preferences.copy(
                    defaultToneSource = ToneSource.CUSTOM_AUDIO_URI,
                    defaultCustomToneUri = uri.toString(),
                    defaultCustomToneLabel = label
                )
            )
        }
    }

    if (importPreview != null) {
        AlertDialog(
            onDismissRequest = onDismissImportPreview,
            title = { Text("Restore Backup") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        "Found ${importPreview.taskCount} reminder(s) and ${importPreview.streakLogCount} streak log(s) (exported from ${importPreview.envelope.sourceMode} mode)."
                    )
                    if (importPreview.customToneUriWarnings > 0) {
                        Text(
                            "${importPreview.customToneUriWarnings} custom device audio link(s) are unavailable on this device and will safely use Crisp Bell.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Text(
                        "Merge keeps existing tasks and updates matching IDs. Replace clears current tasks first.",
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(onClick = { onConfirmImport(ImportMode.MERGE) }) {
                    Text("Merge")
                }
            },
            dismissButton = {
                Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    TextButton(onClick = onDismissImportPreview) { Text("Cancel") }
                    OutlinedButton(onClick = { onConfirmImport(ImportMode.REPLACE) }) {
                        Text("Replace All")
                    }
                }
            }
        )
    }

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        LazyColumn(
            modifier = Modifier
                .widthIn(max = 680.dp)
                .fillMaxSize(),
            contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(10.dp)
                        ) {
                            Icon(
                                imageVector = if (isCloudMode) Icons.Rounded.CloudDone else Icons.Rounded.PhonelinkLock,
                                contentDescription = null,
                                tint = MaterialTheme.colorScheme.primary
                            )
                            Column {
                                Text(
                                    text = if (isCloudMode) "Cloud Synced Account" else "Offline Mode (No Account)",
                                    style = MaterialTheme.typography.titleMedium
                                )
                                Text(
                                    text = if (isCloudMode) {
                                        if (FirebaseApp.getApps(context).isNotEmpty()) {
                                            Firebase.auth.currentUser?.email ?: "Signed in with Google"
                                        } else {
                                            "Offline Mode"
                                        }
                                    } else {
                                        "All reminders and streaks stay strictly on this device."
                                    },
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                        }

                        if (!isCloudMode) {
                            Button(
                                onClick = {
                                    isAuthBusy = true
                                    onGoogleSignInClicked(
                                        context = context,
                                        credentialManager = credentialManager,
                                        onAuthSuccess = {
                                            isAuthBusy = false
                                            onSwitchedToCloud()
                                        },
                                        onAuthError = { msg ->
                                            isAuthBusy = false
                                            onShowMessage(msg)
                                        },
                                        scope = scope,
                                        onAuthCancelled = { isAuthBusy = false }
                                    )
                                },
                                enabled = !isAuthBusy,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_google_sign_in_button")
                            ) {
                                if (isAuthBusy) {
                                    CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp)
                                } else {
                                    Text("Sign in with Google for Cloud Sync")
                                }
                            }
                        } else {
                            OutlinedButton(
                                onClick = {
                                    isAuthBusy = true
                                    signOutGoogle(credentialManager, scope) {
                                        isAuthBusy = false
                                        onSwitchedToOffline()
                                    }
                                },
                                enabled = !isAuthBusy,
                                shape = RoundedCornerShape(16.dp),
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .testTag("settings_sign_out_button")
                            ) {
                                Icon(Icons.AutoMirrored.Rounded.Logout, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text("Sign Out & Switch to Offline Mode")
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(10.dp)
                    ) {
                        Text("Manual Backup & Restore", style = MaterialTheme.typography.titleMedium)
                        Text(
                            text = if (isCloudMode) {
                                "Available anytime even while cloud synced: export a portable JSON snapshot or import/update reminders manually."
                            } else {
                                "Export a portable JSON file of all tasks, snooze rules, and streaks to back up or transfer between devices."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                        Row(
                            horizontalArrangement = Arrangement.spacedBy(10.dp),
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Button(
                                onClick = {
                                    val stamp = SimpleDateFormat("yyyy-MM-dd", Locale.US).format(Date())
                                    exportLauncher.launch("nudgeloop-backup-$stamp.json")
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("export_backup_button")
                            ) {
                                Icon(Icons.Rounded.Upload, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Export")
                            }
                            OutlinedButton(
                                onClick = {
                                    importLauncher.launch(arrayOf("application/json", "text/plain", "*/*"))
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier
                                    .weight(1f)
                                    .testTag("import_backup_button")
                            ) {
                                Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Import")
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Row(
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.SpaceBetween,
                            modifier = Modifier.fillMaxWidth()
                        ) {
                            Column(modifier = Modifier.weight(1f)) {
                                Text("Overnight Quiet Hours", style = MaterialTheme.typography.titleMedium)
                                Text(
                                    "Pause or silence reminder pings during sleep",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = MaterialTheme.colorScheme.onSurfaceVariant
                                )
                            }
                            Switch(
                                checked = preferences.quietHoursEnabled,
                                onCheckedChange = {
                                    onSavePreferences(preferences.copy(quietHoursEnabled = it))
                                },
                                modifier = Modifier.testTag("quiet_hours_switch")
                            )
                        }

                        if (preferences.quietHoursEnabled) {
                            Row(
                                horizontalArrangement = Arrangement.spacedBy(10.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                OutlinedButton(
                                    onClick = {
                                        TimePickerDialog(
                                            context,
                                            { _, h, m ->
                                                onSavePreferences(preferences.copy(quietStartMinutes = h * 60 + m))
                                            },
                                            preferences.quietStartMinutes / 60,
                                            preferences.quietStartMinutes % 60,
                                            false
                                        ).show()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Start: ${RecurrenceEngine.formatMinutesOfDay(preferences.quietStartMinutes)}")
                                }
                                OutlinedButton(
                                    onClick = {
                                        TimePickerDialog(
                                            context,
                                            { _, h, m ->
                                                onSavePreferences(preferences.copy(quietEndMinutes = h * 60 + m))
                                            },
                                            preferences.quietEndMinutes / 60,
                                            preferences.quietEndMinutes % 60,
                                            false
                                        ).show()
                                    },
                                    modifier = Modifier.weight(1f)
                                ) {
                                    Text("Wake: ${RecurrenceEngine.formatMinutesOfDay(preferences.quietEndMinutes)}")
                                }
                            }

                            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                QuietBehavior.entries.forEach { behavior ->
                                    FilterChip(
                                        selected = preferences.quietBehavior == behavior,
                                        onClick = { onSavePreferences(preferences.copy(quietBehavior = behavior)) },
                                        label = { Text(behavior.label) }
                                    )
                                }
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Default Sound & Alert Tone", style = MaterialTheme.typography.titleMedium)

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            SoundProfile.entries.forEach { profile ->
                                FilterChip(
                                    selected = preferences.defaultSoundProfile == profile,
                                    onClick = { onSavePreferences(preferences.copy(defaultSoundProfile = profile)) },
                                    label = { Text(profile.label) }
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            PersistenceMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = preferences.defaultPersistenceMode == mode,
                                    onClick = { onSavePreferences(preferences.copy(defaultPersistenceMode = mode)) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }

                        FlowRow(
                            horizontalArrangement = Arrangement.spacedBy(8.dp),
                            verticalArrangement = Arrangement.spacedBy(4.dp)
                        ) {
                            ToneSource.entries.filter { it != ToneSource.CUSTOM_AUDIO_URI }.forEach { tone ->
                                FilterChip(
                                    selected = preferences.defaultToneSource == tone,
                                    onClick = { onSavePreferences(preferences.copy(defaultToneSource = tone)) },
                                    label = { Text(tone.label) }
                                )
                            }
                            if (preferences.defaultCustomToneUri != null) {
                                FilterChip(
                                    selected = preferences.defaultToneSource == ToneSource.CUSTOM_AUDIO_URI,
                                    onClick = {
                                        onSavePreferences(preferences.copy(defaultToneSource = ToneSource.CUSTOM_AUDIO_URI))
                                    },
                                    label = { Text(preferences.defaultCustomToneLabel ?: "Custom Audio") }
                                )
                            }
                        }

                        Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                            OutlinedButton(
                                onClick = { defaultAudioLauncher.launch(arrayOf("audio/*")) },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.weight(1f)
                            ) {
                                Icon(Icons.Rounded.AudioFile, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(6.dp))
                                Text("Choose Audio File")
                            }
                            OutlinedButton(
                                onClick = {
                                    onPreviewTone(preferences.defaultToneSource, preferences.defaultCustomToneUri)
                                },
                                shape = RoundedCornerShape(14.dp)
                            ) {
                                Icon(Icons.Rounded.PlayArrow, contentDescription = null, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(4.dp))
                                Text("Preview")
                            }
                        }
                    }
                }
            }

            item {
                Card(
                    shape = RoundedCornerShape(24.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainerLow),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(
                        modifier = Modifier.padding(18.dp),
                        verticalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Text("Appearance & Alarm Precision", style = MaterialTheme.typography.titleMedium)

                        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            ThemeMode.entries.forEach { mode ->
                                FilterChip(
                                    selected = preferences.themeMode == mode,
                                    onClick = { onSavePreferences(preferences.copy(themeMode = mode)) },
                                    label = { Text(mode.label) }
                                )
                            }
                        }

                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            Row(
                                verticalAlignment = Alignment.CenterVertically,
                                horizontalArrangement = Arrangement.SpaceBetween,
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text("Material You Dynamic Colors", style = MaterialTheme.typography.bodyLarge)
                                    Text(
                                        "Blend wallpaper colors instead of Warm Coral",
                                        style = MaterialTheme.typography.bodySmall,
                                        color = MaterialTheme.colorScheme.onSurfaceVariant
                                    )
                                }
                                Switch(
                                    checked = preferences.useDynamicColor,
                                    onCheckedChange = {
                                        onSavePreferences(preferences.copy(useDynamicColor = it))
                                    }
                                )
                            }
                        }

                        val hasExact = ReminderAlarmScheduler.canScheduleExactAlarms(context)
                        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                            OutlinedButton(
                                onClick = {
                                    context.startActivity(
                                        Intent(
                                            Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM,
                                            Uri.parse("package:${context.packageName}")
                                        )
                                    )
                                },
                                shape = RoundedCornerShape(14.dp),
                                modifier = Modifier.fillMaxWidth()
                            ) {
                                Text(
                                    if (hasExact) "Exact Alarms: Enabled" else "Grant Exact Alarm Permission"
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

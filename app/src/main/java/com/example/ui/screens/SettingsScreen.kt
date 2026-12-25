package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.example.data.prefs.LocalProfile
import com.example.ui.components.GlassCard
import com.example.ui.components.MonogramAvatar
import com.example.ui.components.SectionHeader
import com.example.ui.theme.AccentIce
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.TextPrimary
import com.example.ui.theme.TextSecondary
import com.example.ui.theme.TextTertiary
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
fun SettingsScreen(
    profile: LocalProfile,
    localFingerprint: String,
    onUpdateProfile: (name: String, bio: String, pickedAvatar: Uri?, keepExisting: Boolean) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onImportBackup: (Uri) -> Unit,
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showEditDialog by remember { mutableStateOf(false) }

    val exportLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri != null) onExportBackup(uri)
    }

    val importLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri != null) onImportBackup(uri)
    }

    LazyColumn(
        modifier = modifier.fillMaxSize(),
        contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 104.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        item(key = "header") {
            Text(
                text = "Settings",
                style = MaterialTheme.typography.headlineMedium,
                color = TextPrimary,
            )
        }

        // Local Profile Card
        item(key = "profile") {
            SectionHeader("Local Profile")
            GlassCard(contentPadding = PaddingValues(16.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MonogramAvatar(
                        name = profile.displayName.ifBlank { "O" },
                        avatarUri = profile.avatarUri,
                        size = 58.dp,
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = profile.displayName.ifBlank { "OF Chat User" },
                            style = MaterialTheme.typography.titleLarge,
                            color = TextPrimary,
                        )
                        if (profile.bio.isNotBlank()) {
                            Text(
                                text = profile.bio,
                                style = MaterialTheme.typography.bodySmall,
                                color = TextSecondary,
                            )
                        }
                        Spacer(modifier = Modifier.height(2.dp))
                        Text(
                            text = "ID: ${profile.nodeId.ifBlank { "initializing" }}",
                            style = MaterialTheme.typography.labelSmall,
                            color = TextTertiary,
                        )
                    }
                    IconButton(
                        onClick = { showEditDialog = true },
                        modifier = Modifier.testTag("settings_edit_profile_button"),
                    ) {
                        Icon(
                            imageVector = Icons.Rounded.Edit,
                            contentDescription = "Edit profile",
                            tint = AccentIce,
                        )
                    }
                }
            }
        }

        // JSON Backup & Restore (zero broad storage permissions via SAF)
        item(key = "backup") {
            SectionHeader("Backup & Restore (JSON)")
            GlassCard(contentPadding = PaddingValues(16.dp)) {
                val backupText = if (profile.lastBackupMillis > 0L) {
                    val fmt = SimpleDateFormat("MMM d, HH:mm", Locale.getDefault())
                    "Last backup: ${fmt.format(Date(profile.lastBackupMillis))}"
                } else {
                    "No backup exported yet."
                }
                Text(
                    text = "Export your local chats, peers, and per-chat themes as a JSON file using Android's document picker. PIN hashes are omitted for security.",
                    style = MaterialTheme.typography.bodySmall,
                    color = TextSecondary,
                )
                Spacer(modifier = Modifier.height(6.dp))
                Text(
                    text = backupText,
                    style = MaterialTheme.typography.labelSmall,
                    color = TextTertiary,
                )
                Spacer(modifier = Modifier.height(14.dp))
                Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Button(
                        onClick = {
                            val stamp = SimpleDateFormat("yyyyMMdd_HHmm", Locale.US).format(Date())
                            exportLauncher.launch("ofchat_backup_$stamp.json")
                        },
                        shape = RoundedCornerShape(14.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = AccentIce, contentColor = ObsidianBg),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("export_backup_button"),
                    ) {
                        Icon(Icons.Rounded.Upload, null, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Export")
                    }
                    OutlinedButton(
                        onClick = { importLauncher.launch(arrayOf("application/json", "text/plain")) },
                        shape = RoundedCornerShape(14.dp),
                        modifier = Modifier
                            .weight(1f)
                            .testTag("import_backup_button"),
                    ) {
                        Icon(Icons.Rounded.Download, null, tint = AccentIce, modifier = Modifier.size(16.dp))
                        Spacer(modifier = Modifier.width(6.dp))
                        Text("Restore", color = AccentIce)
                    }
                }
            }
        }

        // Developer Contact at the very bottom
        item(key = "developer_contact") {
            SectionHeader("Developer")
            com.example.ui.components.DeveloperContactCard(
                onOpenFailed = { onNotify("Could not open browser for Facebook profile.") },
                modifier = Modifier
                    .fillMaxWidth()
                    .testTag("settings_developer_contact_button"),
            )
        }
    }

    if (showEditDialog) {
        EditProfileDialog(
            profile = profile,
            onDismiss = { showEditDialog = false },
            onSave = { name, bio, picked, keepExisting ->
                onUpdateProfile(name, bio, picked, keepExisting)
                showEditDialog = false
            },
        )
    }
}

@Composable
private fun EditProfileDialog(
    profile: LocalProfile,
    onDismiss: () -> Unit,
    onSave: (String, String, Uri?, Boolean) -> Unit,
) {
    var name by remember { mutableStateOf(profile.displayName) }
    var bio by remember { mutableStateOf(profile.bio) }
    var newAvatar by remember { mutableStateOf<Uri?>(null) }
    var keepExisting by remember { mutableStateOf(true) }

    val picker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickVisualMedia(),
    ) { uri ->
        if (uri != null) {
            newAvatar = uri
            keepExisting = false
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GlassSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("Edit Local Profile") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    MonogramAvatar(
                        name = name.ifBlank { "O" },
                        avatarUri = when {
                            newAvatar != null -> newAvatar.toString()
                            keepExisting -> profile.avatarUri
                            else -> null
                        },
                        size = 56.dp,
                    )
                    Spacer(modifier = Modifier.width(12.dp))
                    Column {
                        TextButton(
                            onClick = {
                                picker.launch(
                                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageOnly),
                                )
                            },
                        ) {
                            Text("Change Photo", color = AccentIce)
                        }
                        if (profile.avatarUri != null || newAvatar != null) {
                            TextButton(
                                onClick = {
                                    newAvatar = null
                                    keepExisting = false
                                },
                            ) {
                                Text("Use Monogram", color = TextSecondary)
                            }
                        }
                    }
                }
                OutlinedTextField(
                    value = name,
                    onValueChange = { if (it.length <= 32) name = it },
                    label = { Text("Display name") },
                    singleLine = true,
                    colors = glassTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
                OutlinedTextField(
                    value = bio,
                    onValueChange = { if (it.length <= 120) bio = it },
                    label = { Text("Bio") },
                    maxLines = 2,
                    colors = glassTextFieldColors(),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("Cancel", color = TextSecondary) }
        },
        confirmButton = {
            Button(
                onClick = { onSave(name, bio, newAvatar, keepExisting) },
                enabled = name.trim().isNotEmpty(),
                colors = ButtonDefaults.buttonColors(containerColor = AccentIce, contentColor = ObsidianBg),
            ) {
                Text("Save", fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

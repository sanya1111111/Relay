package com.example.ui.screens

import android.net.Uri
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.MenuBook
import androidx.compose.material.icons.rounded.BrightnessAuto
import androidx.compose.material.icons.rounded.ChevronRight
import androidx.compose.material.icons.rounded.DarkMode
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.LightMode
import androidx.compose.material.icons.rounded.PrivacyTip
import androidx.compose.material.icons.rounded.Upload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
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
import com.example.data.AppThemeMode
import com.example.data.prefs.LocalProfile
import com.example.ui.components.GlassCard
import com.example.ui.components.MonogramAvatar
import com.example.ui.components.SectionHeader
import com.example.ui.theme.AccentIce
import com.example.ui.theme.GlassHairline
import com.example.ui.theme.GlassSurface
import com.example.ui.theme.ObsidianBg
import com.example.ui.theme.StatusReady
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
    themeMode: AppThemeMode = AppThemeMode.SYSTEM,
    onCycleThemeMode: () -> Unit = {},
    onUpdateProfile: (name: String, bio: String, pickedAvatar: Uri?, keepExisting: Boolean) -> Unit,
    onExportBackup: (Uri) -> Unit,
    onImportBackup: (Uri) -> Unit,
    onNotify: (String) -> Unit = {},
    modifier: Modifier = Modifier,
) {
    var showEditDialog by remember { mutableStateOf(false) }
    var showUserGuideDialog by remember { mutableStateOf(false) }
    var showPrivacyDialog by remember { mutableStateOf(false) }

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
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Text(
                    text = "Settings",
                    style = MaterialTheme.typography.headlineMedium,
                    color = TextPrimary,
                    modifier = Modifier.weight(1f),
                )
                IconButton(
                    onClick = onCycleThemeMode,
                    modifier = Modifier.testTag("settings_theme_toggle_button"),
                ) {
                    val (icon, desc) = when (themeMode) {
                        AppThemeMode.SYSTEM -> Icons.Rounded.BrightnessAuto to "Theme: System default (tap for Light)"
                        AppThemeMode.LIGHT -> Icons.Rounded.LightMode to "Theme: Light (tap for Dark)"
                        AppThemeMode.DARK -> Icons.Rounded.DarkMode to "Theme: Dark (tap for System)"
                    }
                    Icon(
                        imageVector = icon,
                        contentDescription = desc,
                        tint = AccentIce,
                    )
                }
                IconButton(
                    onClick = { showEditDialog = true },
                    modifier = Modifier.testTag("settings_top_edit_button"),
                ) {
                    Icon(
                        imageVector = Icons.Rounded.Edit,
                        contentDescription = "Edit profile",
                        tint = AccentIce,
                    )
                }
            }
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

        // Help & Legal: User Guide BEFORE Privacy Policy
        item(key = "help_and_privacy") {
            SectionHeader("Guide & Privacy")
            GlassCard(contentPadding = PaddingValues(vertical = 4.dp)) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 58.dp)
                        .clickable { showUserGuideDialog = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("settings_user_guide_button"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Rounded.MenuBook,
                        contentDescription = null,
                        tint = AccentIce,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "User Guide",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Text(
                            text = "Learn how to use every feature in OF Chat",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = TextTertiary,
                    )
                }

                HorizontalDivider(color = GlassHairline, thickness = 0.6.dp)

                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 58.dp)
                        .clickable { showPrivacyDialog = true }
                        .padding(horizontal = 16.dp, vertical = 12.dp)
                        .testTag("settings_privacy_policy_button"),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Icon(
                        imageVector = Icons.Rounded.PrivacyTip,
                        contentDescription = null,
                        tint = StatusReady,
                        modifier = Modifier.size(22.dp),
                    )
                    Spacer(modifier = Modifier.width(14.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Privacy Policy",
                            style = MaterialTheme.typography.titleMedium,
                            color = TextPrimary,
                        )
                        Text(
                            text = "100% offline • Zero cloud servers or tracking",
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                    Icon(
                        imageVector = Icons.Rounded.ChevronRight,
                        contentDescription = null,
                        tint = TextTertiary,
                    )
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

    if (showUserGuideDialog) {
        UserGuideDialog(onDismiss = { showUserGuideDialog = false })
    }

    if (showPrivacyDialog) {
        PrivacyPolicyDialog(onDismiss = { showPrivacyDialog = false })
    }
}

@Composable
private fun UserGuideDialog(onDismiss: () -> Unit) {
    val sections = remember {
        listOf(
            "1. Connect Offline or Same Wi-Fi" to "Use Wi-Fi Direct anywhere with zero router, OR connect to the same Wi-Fi router and OF Chat will automatically detect other users there as \"Same Wi-Fi\" — same chat profile and full features work across both modes.",
            "2. Messaging, Reactions & Replies" to "Type messages, send 1–5 emojis as Jumbo Emojis, swipe right on incoming or left on outgoing messages to reply, and long-press any message to react (+ for full picker), Reply, Copy, or Forward. Single tick = Sent, double grey tick = Delivered, double blue tick = Seen.",
            "3. Quick Like & Voice Notes" to "Tap the Mic icon to record and stop voice notes. Tap the emoji button on the far right to send a quick reaction instantly, or long-press it to customize the emoji per chat.",
            "4. Original Files, Photos & Save Once" to "Send multiple photos, videos, or files together — original filenames are preserved. Tap any photo to swipe left/right through all chat photos. Each photo or file can only be saved once to prevent duplicates.",
            "5. Audio & Video Calls" to "Tap the Phone or Video button inside an active chat. Calls work over both Wi-Fi Direct and Same Wi-Fi router. Opening the app automatically clears active notifications.",
            "6. Themes, Wallpaper Blur & System Mode" to "App follows your phone's System theme by default. Tap the top-right theme button to cycle System → Light → Dark. Inside a chat, tap + → Theme to pick a wallpaper photo and adjust the Background Blur slider.",
            "7. Chat Lock, Block & Profile Sync" to "Long-press a chat on Home to Lock (PIN / Biometric), Block, or Delete it. Blocking disconnects the peer immediately. If a blocked person sends a new request, they stay blocked until YOU explicitly tap Accept.",
            "8. Background Keep-Alive & Disconnect" to "OF Chat keeps your links alive when minimized. Tap Disconnect in the notification to fully stop background activity and hide the notification until you reopen the app.",
            "9. Backup & Restore" to "Use Settings → Backup & Restore (JSON) to export or restore your local conversations and chat themes offline using Android's document picker.",
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GlassSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("OF Chat User Guide") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                sections.forEach { (heading, body) ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = heading,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Got it", color = AccentIce, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
private fun PrivacyPolicyDialog(onDismiss: () -> Unit) {
    val clauses = remember {
        listOf(
            "No Cloud Servers or Tracking" to "OF Chat operates strictly offline phone-to-phone over Android Wi-Fi Direct. We do not collect, transmit, store, or sell personal data, analytics, contacts, or location history on any external server.",
            "End-to-End Encryption" to "Direct messages and metadata are encrypted on your device using ECDH P-256 key exchange and AES-256-GCM before leaving your phone.",
            "Local Storage Only" to "All conversations, media files, wallpapers, profile photos, PIN hashes, and settings are stored solely inside your device's private app storage. Uninstalling the app or deleting a chat removes that data locally.",
            "Permissions Purpose" to "Wi-Fi / Nearby Devices and Location are used strictly by Android to discover nearby Wi-Fi Direct phones (never to track your GPS location). Microphone and Camera are used only during voice notes and live calls. Notifications keep connections alive and alert you to incoming messages and calls.",
            "User Control & Backups" to "You can lock chats with a PIN/Biometric, block peers (instantly severing connections and removing the Wi-Fi Direct group), export/restore local JSON backups (with PIN hashes omitted), or delete chats anytime.",
            "Photo & File Access" to "OF Chat uses Android's zero-permission Photo Picker and Storage Access Framework so the app only accesses items you explicitly select.",
        )
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = GlassSurface,
        titleContentColor = TextPrimary,
        textContentColor = TextSecondary,
        title = { Text("Privacy Policy") },
        text = {
            Column(
                modifier = Modifier
                    .heightIn(max = 420.dp)
                    .verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp),
            ) {
                Text(
                    text = "Effective: Local Offline Build",
                    style = MaterialTheme.typography.labelSmall,
                    color = StatusReady,
                    fontWeight = FontWeight.SemiBold,
                )
                clauses.forEach { (heading, body) ->
                    Column(verticalArrangement = Arrangement.spacedBy(3.dp)) {
                        Text(
                            text = heading,
                            style = MaterialTheme.typography.titleSmall,
                            color = TextPrimary,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Text(
                            text = body,
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary,
                        )
                    }
                }
            }
        },
        confirmButton = {
            TextButton(onClick = onDismiss) {
                Text("Close", color = AccentIce, fontWeight = FontWeight.SemiBold)
            }
        },
    )
}

@Composable
internal fun EditProfileDialog(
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

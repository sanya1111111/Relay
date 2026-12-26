package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.util.Base64
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import com.example.p2p.RelayEngineHolder
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

class AlreadySavedException(message: String) : IllegalStateException(message)

data class CopiedMediaInfo(
    val internalUri: String,
    val displayName: String,
    val sizeBytes: Long,
)

object MediaHelper {

    /**
     * Keeps the original filename intact (including spaces and Unicode characters)
     * while stripping only illegal filesystem path characters.
     */
    fun sanitizeOriginalFileName(rawName: String?, fallbackName: String): String {
        val candidate = rawName
            ?.substringAfterLast('/')
            ?.substringAfterLast('\\')
            ?.replace(Regex("[\\\\/:*?\"<>|\\x00]"), "_")
            ?.trim()
            .orEmpty()
        return candidate.ifBlank { fallbackName }
    }

    fun copyUriToInternal(context: Context, sourceUri: Uri, subdir: String, defaultExt: String): CopiedMediaInfo? {
        return runCatching {
            val dir = File(context.filesDir, subdir).apply { mkdirs() }
            var displayName = ""
            var sizeBytes = 0L

            context.contentResolver.query(
                sourceUri,
                arrayOf(OpenableColumns.DISPLAY_NAME, OpenableColumns.SIZE),
                null,
                null,
                null,
            )?.use { cursor ->
                if (cursor.moveToFirst()) {
                    val nameIdx = cursor.getColumnIndex(OpenableColumns.DISPLAY_NAME)
                    val sizeIdx = cursor.getColumnIndex(OpenableColumns.SIZE)
                    if (nameIdx >= 0 && !cursor.isNull(nameIdx)) {
                        displayName = cursor.getString(nameIdx).orEmpty()
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }

            if (displayName.isBlank()) {
                val seg = sourceUri.lastPathSegment?.substringAfterLast('/').orEmpty()
                displayName = if (seg.contains('.') && !seg.startsWith("msf:")) seg else ""
            }
            if (displayName.isBlank()) {
                val mime = context.contentResolver.getType(sourceUri)
                val ext = MimeTypeMap.getSingleton().getExtensionFromMimeType(mime).orEmpty().ifBlank { defaultExt }
                displayName = "attachment.$ext"
            }

            val cleanOriginalName = sanitizeOriginalFileName(displayName, "attachment.$defaultExt")
            // Store inside a unique subdirectory so the file itself keeps its EXACT original filename
            val itemDir = File(dir, UUID.randomUUID().toString().take(8)).apply { mkdirs() }
            val destFile = File(itemDir, cleanOriginalName)
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                destFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return null

            CopiedMediaInfo(
                internalUri = Uri.fromFile(destFile).toString(),
                displayName = cleanOriginalName,
                sizeBytes = if (sizeBytes > 0L) sizeBytes else destFile.length(),
            )
        }.getOrNull()
    }

    /**
     * Compresses the local user's profile avatar into a compact JPEG thumbnail (max 220px)
     * suitable for instant P2P handshake sync with zero socket lag.
     */
    fun encodeAvatarThumbnailBase64(avatarUri: String?): String {
        val file = resolveLocalFile(avatarUri) ?: return ""
        return runCatching {
            val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
            BitmapFactory.decodeFile(file.absolutePath, bounds)
            val maxDim = 220
            var sample = 1
            val longest = maxOf(bounds.outWidth, bounds.outHeight)
            while (longest / sample > maxDim * 2) {
                sample *= 2
            }
            val decodeOpts = BitmapFactory.Options().apply { inSampleSize = sample }
            val decoded = BitmapFactory.decodeFile(file.absolutePath, decodeOpts) ?: return@runCatching ""
            val scale = minOf(1f, maxDim.toFloat() / maxOf(decoded.width, decoded.height).coerceAtLeast(1))
            val scaled = if (scale < 1f) {
                Bitmap.createScaledBitmap(
                    decoded,
                    (decoded.width * scale).toInt().coerceAtLeast(1),
                    (decoded.height * scale).toInt().coerceAtLeast(1),
                    true,
                ).also { if (it !== decoded) decoded.recycle() }
            } else {
                decoded
            }
            val out = ByteArrayOutputStream()
            scaled.compress(Bitmap.CompressFormat.JPEG, 76, out)
            scaled.recycle()
            Base64.encodeToString(out.toByteArray(), Base64.NO_WRAP)
        }.getOrDefault("")
    }

    /** Saves a peer's synced avatar thumbnail locally and returns a file:// URI. */
    fun savePeerAvatarFromBase64(context: Context, peerId: String, avatarBase64: String): String? {
        if (avatarBase64.isBlank()) return null
        return runCatching {
            val bytes = Base64.decode(avatarBase64, Base64.NO_WRAP)
            if (bytes.isEmpty()) return@runCatching null
            val dir = File(context.filesDir, "peer_avatars").apply { mkdirs() }
            val safeId = peerId.replace(Regex("[^a-zA-Z0-9_-]"), "_")
            val file = File(dir, "$safeId.jpg")
            file.writeBytes(bytes)
            Uri.fromFile(file).toString()
        }.getOrNull()
    }

    fun resolveLocalFile(uriString: String?): File? {
        if (uriString.isNullOrBlank()) return null
        val path = Uri.parse(uriString).path ?: return null
        return File(path).takeIf { it.exists() && it.length() > 0L }
    }

    fun guessMimeType(displayName: String?): String {
        val ext = displayName
            ?.substringAfterLast('.', "")
            ?.lowercase(Locale.US)
            .orEmpty()
        if (ext.isBlank()) return "*/*"
        return MimeTypeMap.getSingleton().getMimeTypeFromExtension(ext) ?: when (ext) {
            "jpg", "jpeg" -> "image/jpeg"
            "png" -> "image/png"
            "webp" -> "image/webp"
            "gif" -> "image/gif"
            "pdf" -> "application/pdf"
            "zip" -> "application/zip"
            "mp4" -> "video/mp4"
            "mp3" -> "audio/mpeg"
            "m4a" -> "audio/mp4"
            "txt" -> "text/plain"
            "apk" -> "application/vnd.android.package-archive"
            else -> "*/*"
        }
    }

    fun openFileWithSystem(context: Context, uriString: String, displayName: String?): Result<Unit> = runCatching {
        val file = resolveLocalFile(uriString) ?: error("File not available yet.")
        val contentUri = FileProvider.getUriForFile(
            context,
            "${context.packageName}.fileprovider",
            file,
        )
        val mime = guessMimeType(displayName ?: file.name)
        val viewIntent = Intent(Intent.ACTION_VIEW).apply {
            setDataAndType(contentUri, mime)
            addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        val chooser = Intent.createChooser(viewIntent, "Open ${displayName ?: file.name}").apply {
            addFlags(Intent.FLAG_ACTIVITY_NEW_TASK)
        }
        context.startActivity(chooser)
    }

    fun saveImageToGallery(
        context: Context,
        uriString: String,
        displayName: String,
        messageId: String? = null,
    ): Result<String> = runCatching {
        val file = resolveLocalFile(uriString) ?: error("Photo not available yet.")
        val cleanName = sanitizeOriginalFileName(displayName, "OFChat_${System.currentTimeMillis()}.jpg")
        val prefs = RelayEngineHolder.getChatPrefsStore(context)
        if (prefs.isMediaSaved(messageId, cleanName, file.length())) {
            throw AlreadySavedException("Already saved — $cleanName can only be saved once.")
        }
        val mime = guessMimeType(cleanName).let { if (it.startsWith("image/")) it else "image/jpeg" }

        val message = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Images.Media.DISPLAY_NAME, cleanName)
                put(MediaStore.Images.Media.MIME_TYPE, mime)
                put(MediaStore.Images.Media.RELATIVE_PATH, "${Environment.DIRECTORY_PICTURES}/OF Chat")
                put(MediaStore.Images.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Images.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create gallery entry.")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input -> input.copyTo(out) }
            } ?: error("Could not write photo.")
            values.clear()
            values.put(MediaStore.Images.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Saved to Pictures/OF Chat/$cleanName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_PICTURES), "OF Chat")
            dir.mkdirs()
            val outFile = File(dir, cleanName)
            file.copyTo(outFile, overwrite = true)
            "Saved to Pictures/OF Chat/${outFile.name}"
        }
        prefs.markMediaSaved(messageId, cleanName, file.length())
        message
    }

    fun saveFileToDownloads(
        context: Context,
        uriString: String,
        displayName: String,
        messageId: String? = null,
    ): Result<String> = runCatching {
        val file = resolveLocalFile(uriString) ?: error("File not available yet.")
        val cleanName = sanitizeOriginalFileName(displayName, "OFChat_${System.currentTimeMillis()}.bin")
        val prefs = RelayEngineHolder.getChatPrefsStore(context)
        if (prefs.isMediaSaved(messageId, cleanName, file.length())) {
            throw AlreadySavedException("Already saved — $cleanName can only be saved once.")
        }
        val mime = guessMimeType(cleanName).let { if (it == "*/*") "application/octet-stream" else it }

        val message = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Downloads.DISPLAY_NAME, cleanName)
                put(MediaStore.Downloads.MIME_TYPE, mime)
                put(MediaStore.Downloads.RELATIVE_PATH, "${Environment.DIRECTORY_DOWNLOADS}/OF Chat")
                put(MediaStore.Downloads.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Downloads.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create download entry.")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input -> input.copyTo(out) }
            } ?: error("Could not write file.")
            values.clear()
            values.put(MediaStore.Downloads.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Saved to Downloads/OF Chat/$cleanName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_DOWNLOADS), "OF Chat")
            dir.mkdirs()
            val outFile = File(dir, cleanName)
            file.copyTo(outFile, overwrite = true)
            "Saved to Downloads/OF Chat/${outFile.name}"
        }
        prefs.markMediaSaved(messageId, cleanName, file.length())
        message
    }

    fun isVideoUri(context: Context, uri: Uri): Boolean {
        val mime = context.contentResolver.getType(uri).orEmpty()
        if (mime.startsWith("video/")) return true
        val ext = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase(Locale.US).orEmpty()
        return ext in setOf("mp4", "mkv", "mov", "webm", "3gp", "avi")
    }

    fun saveVideoToGallery(
        context: Context,
        uriString: String,
        displayName: String,
        messageId: String? = null,
    ): Result<String> = runCatching {
        val file = resolveLocalFile(uriString) ?: error("Video not available yet.")
        val cleanName = sanitizeOriginalFileName(displayName, "OFChat_${System.currentTimeMillis()}.mp4")
        val prefs = RelayEngineHolder.getChatPrefsStore(context)
        if (prefs.isMediaSaved(messageId, cleanName, file.length())) {
            throw AlreadySavedException("Already saved — $cleanName can only be saved once.")
        }
        val mime = guessMimeType(cleanName).let { if (it.startsWith("video/")) it else "video/mp4" }

        val message = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val values = ContentValues().apply {
                put(MediaStore.Video.Media.DISPLAY_NAME, cleanName)
                put(MediaStore.Video.Media.MIME_TYPE, mime)
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/OF Chat")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
            val resolver = context.contentResolver
            val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
                ?: error("Could not create video gallery entry.")
            resolver.openOutputStream(uri)?.use { out ->
                FileInputStream(file).use { input -> input.copyTo(out) }
            } ?: error("Could not write video.")
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            resolver.update(uri, values, null, null)
            "Saved to Movies/OF Chat/$cleanName"
        } else {
            @Suppress("DEPRECATION")
            val dir = File(Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MOVIES), "OF Chat")
            dir.mkdirs()
            val outFile = File(dir, cleanName)
            file.copyTo(outFile, overwrite = true)
            "Saved to Movies/OF Chat/${outFile.name}"
        }
        prefs.markMediaSaved(messageId, cleanName, file.length())
        message
    }

    fun saveMediaToPublic(
        context: Context,
        messageType: String,
        uriString: String,
        displayName: String,
        messageId: String? = null,
    ): Result<String> = when (messageType) {
        com.example.data.db.MessageType.IMAGE -> saveImageToGallery(context, uriString, displayName, messageId)
        com.example.data.db.MessageType.VIDEO -> saveVideoToGallery(context, uriString, displayName, messageId)
        else -> saveFileToDownloads(context, uriString, displayName, messageId)
    }

    fun formatBytes(bytes: Long): String {
        if (bytes <= 0L) return "0 B"
        val kb = bytes / 1024.0
        val mb = kb / 1024.0
        return when {
            mb >= 1.0 -> String.format(Locale.US, "%.1f MB", mb)
            kb >= 1.0 -> String.format(Locale.US, "%.0f KB", kb)
            else -> "$bytes B"
        }
    }

    fun formatTime(millis: Long): String {
        val formatter = SimpleDateFormat("HH:mm", Locale.getDefault())
        return formatter.format(Date(millis))
    }

    fun formatDayOrTime(millis: Long): String {
        val now = System.currentTimeMillis()
        val diff = now - millis
        return when {
            diff < 86_400_000L -> formatTime(millis)
            diff < 604_800_000L -> SimpleDateFormat("EEE", Locale.getDefault()).format(Date(millis))
            else -> SimpleDateFormat("MMM d", Locale.getDefault()).format(Date(millis))
        }
    }

    fun formatDuration(seconds: Int): String {
        val s = seconds.coerceAtLeast(0)
        val m = s / 60
        val r = s % 60
        return String.format(Locale.US, "%d:%02d", m, r)
    }
}

class VoiceNoteRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var startedAtMillis: Long = 0L

    fun start(): Result<Unit> = runCatching {
        stopAndDiscard()
        val dir = File(context.filesDir, "voice_notes").apply { mkdirs() }
        val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
        currentFile = file
        val rec = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        rec.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(64000)
            setAudioSamplingRate(22050)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = rec
        startedAtMillis = System.currentTimeMillis()
    }

    fun stopAndSave(): CopiedMediaInfo? {
        val file = currentFile ?: return null
        val durationSec = ((System.currentTimeMillis() - startedAtMillis) / 1000L).toInt().coerceAtLeast(1)
        runCatching {
            recorder?.stop()
        }
        runCatching {
            recorder?.release()
        }
        recorder = null
        currentFile = null
        if (!file.exists() || file.length() == 0L) return null
        return CopiedMediaInfo(
            internalUri = Uri.fromFile(file).toString(),
            displayName = file.name,
            sizeBytes = durationSec.toLong(),
        )
    }

    fun stopAndDiscard() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        currentFile?.delete()
        currentFile = null
    }
}

class VoiceNotePlayer {
    private var player: MediaPlayer? = null
    private var currentMessageId: String? = null

    fun toggle(messageId: String, uriString: String, onFinished: () -> Unit): Boolean {
        if (currentMessageId == messageId && player?.isPlaying == true) {
            stop()
            return false
        }
        stop()
        val ok = runCatching {
            val path = Uri.parse(uriString).path ?: return@runCatching false
            val mp = MediaPlayer().apply {
                setDataSource(path)
                setOnCompletionListener {
                    stop()
                    onFinished()
                }
                prepare()
                start()
            }
            player = mp
            currentMessageId = messageId
            true
        }.getOrDefault(false)
        if (!ok) stop()
        return ok
    }

    fun stop() {
        runCatching {
            if (player?.isPlaying == true) player?.stop()
            player?.release()
        }
        player = null
        currentMessageId = null
    }
}

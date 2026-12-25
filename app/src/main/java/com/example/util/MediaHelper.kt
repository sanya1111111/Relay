package com.example.util

import android.content.ContentValues
import android.content.Context
import android.content.Intent
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.provider.OpenableColumns
import android.webkit.MimeTypeMap
import androidx.core.content.FileProvider
import java.io.File
import java.io.FileInputStream
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

data class CopiedMediaInfo(
    val internalUri: String,
    val displayName: String,
    val sizeBytes: Long,
)

object MediaHelper {

    fun copyUriToInternal(context: Context, sourceUri: Uri, subdir: String, defaultExt: String): CopiedMediaInfo? {
        return runCatching {
            val dir = File(context.filesDir, subdir).apply { mkdirs() }
            var displayName = "attachment.$defaultExt"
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
                        displayName = cursor.getString(nameIdx)
                    }
                    if (sizeIdx >= 0 && !cursor.isNull(sizeIdx)) {
                        sizeBytes = cursor.getLong(sizeIdx)
                    }
                }
            }

            val safeName = displayName.replace(Regex("[^a-zA-Z0-9._-]"), "_")
            val destFile = File(dir, "${UUID.randomUUID().toString().take(8)}_$safeName")
            context.contentResolver.openInputStream(sourceUri)?.use { input ->
                destFile.outputStream().use { output -> input.copyTo(output) }
            } ?: return null

            CopiedMediaInfo(
                internalUri = Uri.fromFile(destFile).toString(),
                displayName = displayName,
                sizeBytes = if (sizeBytes > 0L) sizeBytes else destFile.length(),
            )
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

    fun saveImageToGallery(context: Context, uriString: String, displayName: String): Result<String> = runCatching {
        val file = resolveLocalFile(uriString) ?: error("Photo not available yet.")
        val cleanName = displayName.ifBlank { "OFChat_${System.currentTimeMillis()}.jpg" }
        val mime = guessMimeType(cleanName).let { if (it.startsWith("image/")) it else "image/jpeg" }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
            val outFile = File(dir, cleanName.replace(Regex("[^a-zA-Z0-9._-]"), "_"))
            file.copyTo(outFile, overwrite = true)
            "Saved to Pictures/OF Chat/${outFile.name}"
        }
    }

    fun saveFileToDownloads(context: Context, uriString: String, displayName: String): Result<String> = runCatching {
        val file = resolveLocalFile(uriString) ?: error("File not available yet.")
        val cleanName = displayName.ifBlank { "OFChat_${System.currentTimeMillis()}.bin" }
        val mime = guessMimeType(cleanName).let { if (it == "*/*") "application/octet-stream" else it }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
            val outFile = File(dir, cleanName.replace(Regex("[^a-zA-Z0-9._-]"), "_"))
            file.copyTo(outFile, overwrite = true)
            "Saved to Downloads/OF Chat/${outFile.name}"
        }
    }

    fun isVideoUri(context: Context, uri: Uri): Boolean {
        val mime = context.contentResolver.getType(uri).orEmpty()
        if (mime.startsWith("video/")) return true
        val ext = uri.lastPathSegment?.substringAfterLast('.', "")?.lowercase(Locale.US).orEmpty()
        return ext in setOf("mp4", "mkv", "mov", "webm", "3gp", "avi")
    }

    fun saveVideoToGallery(context: Context, uriString: String, displayName: String): Result<String> = runCatching {
        val file = resolveLocalFile(uriString) ?: error("Video not available yet.")
        val cleanName = displayName.ifBlank { "OFChat_${System.currentTimeMillis()}.mp4" }
        val mime = guessMimeType(cleanName).let { if (it.startsWith("video/")) it else "video/mp4" }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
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
            val outFile = File(dir, cleanName.replace(Regex("[^a-zA-Z0-9._-]"), "_"))
            file.copyTo(outFile, overwrite = true)
            "Saved to Movies/OF Chat/${outFile.name}"
        }
    }

    fun saveMediaToPublic(
        context: Context,
        messageType: String,
        uriString: String,
        displayName: String,
    ): Result<String> = when (messageType) {
        com.example.data.db.MessageType.IMAGE -> saveImageToGallery(context, uriString, displayName)
        com.example.data.db.MessageType.VIDEO -> saveVideoToGallery(context, uriString, displayName)
        else -> saveFileToDownloads(context, uriString, displayName)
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
        val safe = seconds.coerceAtLeast(0)
        val m = safe / 60
        val s = safe % 60
        return String.format(Locale.US, "%d:%02d", m, s)
    }
}

class VoiceNoteRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var outputFile: File? = null
    private var startMillis: Long = 0L

    fun start(): Result<Unit> = runCatching {
        stopAndDiscard()
        val dir = File(context.filesDir, "voice_notes").apply { mkdirs() }
        val file = File(dir, "voice_${System.currentTimeMillis()}.m4a")
        outputFile = file

        val r = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        r.apply {
            setAudioSource(MediaRecorder.AudioSource.MIC)
            setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            setAudioEncodingBitRate(64_000)
            setAudioSamplingRate(22_050)
            setOutputFile(file.absolutePath)
            prepare()
            start()
        }
        recorder = r
        startMillis = System.currentTimeMillis()
    }

    fun stopAndSave(): CopiedMediaInfo? {
        val file = outputFile
        val elapsedSec = ((System.currentTimeMillis() - startMillis) / 1000L).toInt().coerceAtLeast(1)
        val stoppedOk = runCatching {
            recorder?.stop()
            true
        }.getOrDefault(false)
        runCatching { recorder?.release() }
        recorder = null
        outputFile = null

        return if (stoppedOk && file != null && file.exists() && file.length() > 0L) {
            CopiedMediaInfo(
                internalUri = Uri.fromFile(file).toString(),
                displayName = file.name,
                sizeBytes = elapsedSec.toLong(),
            )
        } else {
            file?.delete()
            null
        }
    }

    fun stopAndDiscard() {
        runCatching { recorder?.stop() }
        runCatching { recorder?.release() }
        recorder = null
        outputFile?.delete()
        outputFile = null
    }
}

class VoiceNotePlayer {
    private var player: MediaPlayer? = null
    var activeMessageId: String? = null
        private set

    fun toggle(messageId: String, uriString: String, onComplete: () -> Unit): Boolean {
        if (activeMessageId == messageId && player?.isPlaying == true) {
            stop()
            return false
        }
        stop()
        return runCatching {
            val path = Uri.parse(uriString).path ?: return false
            val file = File(path)
            if (!file.exists()) return false
            val mp = MediaPlayer().apply {
                setDataSource(file.absolutePath)
                setOnCompletionListener {
                    stop()
                    onComplete()
                }
                prepare()
                start()
            }
            player = mp
            activeMessageId = messageId
            true
        }.getOrDefault(false)
    }

    fun stop() {
        runCatching {
            player?.stop()
        }
        runCatching {
            player?.release()
        }
        player = null
        activeMessageId = null
    }
}

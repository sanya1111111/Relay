package com.example.util

import android.content.Context
import android.media.MediaPlayer
import android.media.MediaRecorder
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import java.io.File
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

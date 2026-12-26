package com.example.p2p

import android.annotation.SuppressLint
import android.content.Context
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.ImageFormat
import android.graphics.Matrix
import android.graphics.Rect
import android.graphics.YuvImage
import android.media.AudioAttributes
import android.media.AudioDeviceInfo
import android.media.AudioFormat
import android.media.AudioManager
import android.media.AudioRecord
import android.media.AudioTrack
import android.media.MediaRecorder
import android.os.Build
import android.os.Process
import androidx.camera.core.ImageProxy
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.ByteArrayOutputStream
import java.net.DatagramPacket
import java.net.DatagramSocket
import java.net.InetAddress
import java.net.InetSocketAddress
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.locks.LockSupport

/**
 * High-quality, ultra-low-latency direct P2P UDP media streaming engine for Wi-Fi Direct & Same-Wi-Fi calls:
 *  - Dedicated URGENT_AUDIO threads (10ms 16kHz mono PCM, DSCP EF 0xB8).
 *  - Dedicated VideoTX / VideoRX threads (DSCP AF41 0x88) with 1-2 MB socket buffers.
 *  - True 720p HD single-pass JPEG (up to 1280px, quality 84, ~24 fps target) — eliminates double
 *    lossy compression and tiny 288px scaling.
 *  - MTU-safe 1200-byte UDP chunking (no IP fragmentation loss) with 8-slot frame reassembly
 *    and automatic adaptive quality fallback for congested links or low-light noise.
 */
class MediaStreamEngine {

    private var audioTxThread: Thread? = null
    private var audioRxThread: Thread? = null
    private var videoTxThread: Thread? = null
    private var videoRxThread: Thread? = null

    private var audioSendSocket: DatagramSocket? = null
    private var audioRecvSocket: DatagramSocket? = null
    private var videoSendSocket: DatagramSocket? = null
    private var videoRecvSocket: DatagramSocket? = null

    private var audioRecord: AudioRecord? = null
    private var audioTrack: AudioTrack? = null
    private var audioManager: AudioManager? = null
    private var previousAudioMode: Int = AudioManager.MODE_NORMAL
    private var previousSpeakerState: Boolean = false

    private val running = AtomicBoolean(false)
    private val videoFrameCounter = AtomicInteger(0)

    private data class QueuedVideoFrame(
        val bitmap: Bitmap,
        val rotationDegrees: Int,
        val mirrorFrontCamera: Boolean,
    )

    // Capacity 1 = latest-frame-only queue so there is zero video queueing latency
    private val videoTxQueue = LinkedBlockingQueue<QueuedVideoFrame>(1)

    @Volatile
    private var muted: Boolean = false

    @Volatile
    private var speakerEnabled: Boolean = true

    @Volatile
    private var remoteHost: String? = null

    @Volatile
    private var remoteInetAddress: InetAddress? = null

    @Volatile
    private var lastFrameSentMillis: Long = 0L

    // Adaptive HD tuning (starts at crisp 720p HD @ quality 84)
    @Volatile
    private var adaptiveMaxSide: Int = HD_MAX_SIDE

    @Volatile
    private var adaptiveQuality: Int = HD_JPEG_QUALITY

    private val _remoteVideoFrame = MutableStateFlow<Bitmap?>(null)
    val remoteVideoFrame: StateFlow<Bitmap?> = _remoteVideoFrame.asStateFlow()

    fun setMuted(isMuted: Boolean) {
        muted = isMuted
    }

    fun setSpeakerEnabled(enabled: Boolean) {
        speakerEnabled = enabled
        applySpeakerRouting(enabled)
        runCatching {
            audioTrack?.setVolume(1.0f)
        }
    }

    @Suppress("DEPRECATION")
    private fun applySpeakerRouting(enabled: Boolean) {
        val am = audioManager ?: return
        runCatching {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                val targetType = if (enabled) {
                    AudioDeviceInfo.TYPE_BUILTIN_SPEAKER
                } else {
                    AudioDeviceInfo.TYPE_BUILTIN_EARPIECE
                }
                val device = am.availableCommunicationDevices.firstOrNull { it.type == targetType }
                if (device != null) {
                    am.setCommunicationDevice(device)
                } else {
                    am.clearCommunicationDevice()
                }
            } else {
                am.isSpeakerphoneOn = enabled
            }
        }
    }

    @Suppress("DEPRECATION")
    @SuppressLint("MissingPermission")
    fun startCallMedia(
        peerHost: String,
        enableVideo: Boolean,
        localBindIp: String? = null,
        context: Context? = null,
    ) {
        stopAll()
        remoteHost = peerHost
        remoteInetAddress = runCatching { InetAddress.getByName(peerHost) }.getOrNull()
        adaptiveMaxSide = HD_MAX_SIDE
        adaptiveQuality = HD_JPEG_QUALITY
        running.set(true)

        if (context != null) {
            val am = context.applicationContext.getSystemService(Context.AUDIO_SERVICE) as? AudioManager
            audioManager = am
            if (am != null) {
                runCatching {
                    previousAudioMode = am.mode
                    previousSpeakerState = am.isSpeakerphoneOn
                    am.mode = AudioManager.MODE_IN_COMMUNICATION
                }
                applySpeakerRouting(speakerEnabled)
            }
        }

        startAudioRxThread()
        startAudioTxThread(peerHost, localBindIp)

        if (enableVideo) {
            startVideoRxThread()
            startVideoTxThread(peerHost, localBindIp)
        }
    }

    private fun createBoundDatagramSocket(localBindIp: String?): DatagramSocket {
        if (!localBindIp.isNullOrBlank()) {
            val bound = runCatching {
                DatagramSocket(InetSocketAddress(localBindIp, 0))
            }.getOrNull()
            if (bound != null) return bound
        }
        return DatagramSocket()
    }

    @SuppressLint("MissingPermission")
    private fun startAudioTxThread(peerHost: String, localBindIp: String?) {
        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            runCatching {
                val sampleRate = 16_000
                val frameBytes = 320 // 10ms @ 16kHz 16-bit mono for ultra-low latency
                val minBuf = AudioRecord.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(frameBytes)
                val recBufBytes = ((minBuf + frameBytes - 1) / frameBytes) * frameBytes

                val rec = AudioRecord(
                    MediaRecorder.AudioSource.VOICE_COMMUNICATION,
                    sampleRate,
                    AudioFormat.CHANNEL_IN_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                    recBufBytes,
                )
                audioRecord = rec

                val sock = createBoundDatagramSocket(localBindIp).apply {
                    sendBufferSize = 8 * 1024
                    trafficClass = 0xB8 // DSCP EF (Expedited Forwarding) for voice
                }
                audioSendSocket = sock
                val targetAddr = remoteInetAddress ?: InetAddress.getByName(peerHost)

                val buf = ByteArray(frameBytes)
                rec.startRecording()
                while (running.get() && rec.recordingState == AudioRecord.RECORDSTATE_RECORDING) {
                    val read = rec.read(buf, 0, frameBytes)
                    if (read > 0 && !muted) {
                        val packet = DatagramPacket(
                            buf,
                            read,
                            targetAddr,
                            WifiDirectRelayEngine.AUDIO_PORT,
                        )
                        runCatching { sock.send(packet) }
                    }
                }
            }
        }, "OFChat-AudioTX").apply {
            isDaemon = true
            start()
        }
        audioTxThread = thread
    }

    private fun startAudioRxThread() {
        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_URGENT_AUDIO)
            runCatching {
                val sampleRate = 16_000
                val frameBytes = 320 // 10ms frame
                val minBuf = AudioTrack.getMinBufferSize(
                    sampleRate,
                    AudioFormat.CHANNEL_OUT_MONO,
                    AudioFormat.ENCODING_PCM_16BIT,
                ).coerceAtLeast(frameBytes)
                val trackBufBytes = ((minBuf + frameBytes - 1) / frameBytes) * frameBytes

                val attrs = AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_VOICE_COMMUNICATION)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build()
                val fmt = AudioFormat.Builder()
                    .setSampleRate(sampleRate)
                    .setEncoding(AudioFormat.ENCODING_PCM_16BIT)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build()
                val trackBuilder = AudioTrack.Builder()
                    .setAudioAttributes(attrs)
                    .setAudioFormat(fmt)
                    .setTransferMode(AudioTrack.MODE_STREAM)
                    .setBufferSizeInBytes(trackBufBytes)
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                    trackBuilder.setPerformanceMode(AudioTrack.PERFORMANCE_MODE_LOW_LATENCY)
                }
                val track = trackBuilder.build()
                audioTrack = track
                track.setVolume(1.0f)
                track.play()

                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    receiveBufferSize = 8 * 1024
                    trafficClass = 0xB8
                    bind(InetSocketAddress(WifiDirectRelayEngine.AUDIO_PORT))
                }
                audioRecvSocket = sock

                val recvBuf = ByteArray(1400)
                while (running.get() && !sock.isClosed) {
                    val pkt = DatagramPacket(recvBuf, recvBuf.size)
                    sock.receive(pkt)
                    if (pkt.length > 0) {
                        track.write(pkt.data, pkt.offset, pkt.length, AudioTrack.WRITE_BLOCKING)
                    }
                }
            }
        }, "OFChat-AudioRX").apply {
            isDaemon = true
            start()
        }
        audioRxThread = thread
    }

    private fun startVideoTxThread(peerHost: String, localBindIp: String?) {
        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE)
            runCatching {
                val sock = createBoundDatagramSocket(localBindIp).apply {
                    sendBufferSize = 1024 * 1024 // 1 MB avoids TX drops on HD bursts
                    trafficClass = 0x88 // DSCP AF41 video priority
                }
                videoSendSocket = sock
                val targetAddr = remoteInetAddress ?: InetAddress.getByName(peerHost)

                val jpegOut = ByteArrayOutputStream(96 * 1024)
                val packetBuf = ByteArray(HEADER_SIZE + MAX_CHUNK_PAYLOAD)
                val datagram = DatagramPacket(packetBuf, packetBuf.size, targetAddr, WifiDirectRelayEngine.VIDEO_PORT)

                while (running.get() && !sock.isClosed) {
                    val item = videoTxQueue.poll(500L, TimeUnit.MILLISECONDS) ?: continue
                    val startMs = System.currentTimeMillis()
                    var rotated: Bitmap? = null
                    try {
                        val src = item.bitmap
                        val maxSide = maxOf(src.width, src.height).coerceAtLeast(1)
                        val targetMax = adaptiveMaxSide
                        val scale = (targetMax.toFloat() / maxSide).coerceAtMost(1f)

                        val needsTransform = scale < 0.99f || item.rotationDegrees != 0 || item.mirrorFrontCamera
                        val encodeBmp = if (needsTransform) {
                            val matrix = Matrix().apply {
                                if (scale < 0.99f) postScale(scale, scale)
                                if (item.rotationDegrees != 0) postRotate(item.rotationDegrees.toFloat())
                                if (item.mirrorFrontCamera) postScale(-1f, 1f)
                            }
                            Bitmap.createBitmap(src, 0, 0, src.width, src.height, matrix, true).also {
                                rotated = it
                            }
                        } else {
                            src
                        }

                        var quality = adaptiveQuality
                        jpegOut.reset()
                        encodeBmp.compress(Bitmap.CompressFormat.JPEG, quality, jpegOut)

                        // Guarantee frame fits cleanly inside MAX_FRAME_BYTES even on very noisy scenes
                        if (jpegOut.size() > MAX_FRAME_BYTES) {
                            quality = (quality - 14).coerceAtLeast(MIN_JPEG_QUALITY)
                            jpegOut.reset()
                            encodeBmp.compress(Bitmap.CompressFormat.JPEG, quality, jpegOut)
                        }
                        if (jpegOut.size() > MAX_FRAME_BYTES) {
                            quality = MIN_JPEG_QUALITY
                            jpegOut.reset()
                            encodeBmp.compress(Bitmap.CompressFormat.JPEG, quality, jpegOut)
                        }

                        val jpegBytes = jpegOut.toByteArray()
                        val totalLen = jpegBytes.size
                        if (totalLen in 1..MAX_FRAME_BYTES) {
                            val totalChunks = (totalLen + MAX_CHUNK_PAYLOAD - 1) / MAX_CHUNK_PAYLOAD
                            if (totalChunks in 1..MAX_CHUNKS) {
                                val frameId = videoFrameCounter.incrementAndGet()
                                var offset = 0
                                for (chunkIdx in 0 until totalChunks) {
                                    val chunkLen = minOf(MAX_CHUNK_PAYLOAD, totalLen - offset)
                                    writeHeader(packetBuf, frameId, chunkIdx, totalChunks)
                                    System.arraycopy(jpegBytes, offset, packetBuf, HEADER_SIZE, chunkLen)
                                    datagram.setData(packetBuf, 0, HEADER_SIZE + chunkLen)
                                    datagram.address = targetAddr
                                    datagram.port = WifiDirectRelayEngine.VIDEO_PORT
                                    runCatching { sock.send(datagram) }
                                    offset += chunkLen

                                    // Gentle micro-pacing prevents Wi-Fi chipset burst drops on 2.4 GHz
                                    if (totalChunks > 24 && (chunkIdx and 7) == 7) {
                                        LockSupport.parkNanos(120_000L)
                                    }
                                }
                            }
                        }

                        // Lightweight adaptive quality control based on encode latency + frame size
                        val elapsedMs = System.currentTimeMillis() - startMs
                        if (elapsedMs > 62L || totalLen > 190_000) {
                            adaptiveMaxSide = (adaptiveMaxSide - 80).coerceAtLeast(MIN_ADAPTIVE_SIDE)
                            adaptiveQuality = (adaptiveQuality - 3).coerceAtLeast(MIN_ADAPTIVE_QUALITY)
                        } else if (elapsedMs < 36L && totalLen < 120_000) {
                            adaptiveMaxSide = (adaptiveMaxSide + 40).coerceAtMost(HD_MAX_SIDE)
                            adaptiveQuality = (adaptiveQuality + 2).coerceAtMost(HD_JPEG_QUALITY)
                        }
                    } catch (_: Throwable) {
                        // Drop single bad frame cleanly without breaking the live call
                    } finally {
                        if (rotated != null && rotated !== item.bitmap) {
                            rotated?.recycle()
                        }
                        item.bitmap.recycle()
                    }
                }
            }
        }, "OFChat-VideoTX").apply {
            isDaemon = true
            start()
        }
        videoTxThread = thread
    }

    private class FrameAssembly(
        val frameId: Int,
        val totalChunks: Int,
        val createdAtMs: Long,
    ) {
        val chunks: Array<ByteArray?> = arrayOfNulls(totalChunks)
        var receivedCount: Int = 0
        var totalBytes: Int = 0

        fun addChunk(index: Int, data: ByteArray, offset: Int, length: Int): Boolean {
            if (index < 0 || index >= totalChunks) return false
            if (chunks[index] == null) {
                val copy = ByteArray(length)
                System.arraycopy(data, offset, copy, 0, length)
                chunks[index] = copy
                receivedCount++
                totalBytes += length
            }
            return receivedCount == totalChunks
        }

        fun assemble(): ByteArray {
            val out = ByteArray(totalBytes)
            var pos = 0
            for (i in 0 until totalChunks) {
                val c = chunks[i] ?: continue
                System.arraycopy(c, 0, out, pos, c.size)
                pos += c.size
            }
            return out
        }
    }

    private fun startVideoRxThread() {
        val thread = Thread({
            Process.setThreadPriority(Process.THREAD_PRIORITY_MORE_FAVORABLE)
            runCatching {
                val sock = DatagramSocket(null).apply {
                    reuseAddress = true
                    receiveBufferSize = 2 * 1024 * 1024 // 2 MB prevents kernel RX buffer drops
                    bind(InetSocketAddress(WifiDirectRelayEngine.VIDEO_PORT))
                }
                videoRecvSocket = sock

                val recvBuf = ByteArray(64 * 1024)
                val assemblies = LinkedHashMap<Int, FrameAssembly>(12)
                var latestDisplayedFrameId = -1
                val decodeOpts = BitmapFactory.Options().apply {
                    inPreferredConfig = Bitmap.Config.ARGB_8888
                }

                while (running.get() && !sock.isClosed) {
                    val pkt = DatagramPacket(recvBuf, recvBuf.size)
                    sock.receive(pkt)
                    val len = pkt.length
                    if (len <= 0) continue

                    val data = pkt.data
                    val off = pkt.offset

                    // Check for v2 MTU-safe chunked HD frame header
                    if (len > HEADER_SIZE &&
                        data[off] == MAGIC_0 &&
                        data[off + 1] == MAGIC_1 &&
                        data[off + 2] == PROTOCOL_VERSION
                    ) {
                        val frameId = readInt(data, off + 4)
                        val chunkIdx = readUnsignedShort(data, off + 8)
                        val totalChunks = readUnsignedShort(data, off + 10)
                        if (totalChunks !in 1..MAX_CHUNKS || chunkIdx !in 0 until totalChunks) continue

                        // Ignore very old out-of-order packets
                        if (latestDisplayedFrameId >= 0 && frameId < latestDisplayedFrameId) {
                            continue
                        }

                        val now = System.currentTimeMillis()
                        val assembly = assemblies.getOrPut(frameId) {
                            FrameAssembly(frameId, totalChunks, now)
                        }
                        if (assembly.totalChunks != totalChunks) continue

                        val payloadLen = len - HEADER_SIZE
                        val complete = assembly.addChunk(chunkIdx, data, off + HEADER_SIZE, payloadLen)
                        if (complete) {
                            assemblies.remove(frameId)
                            // Drop stale older partial frames so video stays live
                            val iter = assemblies.entries.iterator()
                            while (iter.hasNext()) {
                                val entry = iter.next()
                                if (entry.key < frameId || now - entry.value.createdAtMs > 400L) {
                                    iter.remove()
                                }
                            }
                            val fullBytes = assembly.assemble()
                            val bmp = BitmapFactory.decodeByteArray(fullBytes, 0, fullBytes.size, decodeOpts)
                            if (bmp != null) {
                                latestDisplayedFrameId = frameId
                                _remoteVideoFrame.value = bmp
                            }
                        } else if (assemblies.size > MAX_CONCURRENT_ASSEMBLIES) {
                            val oldestKey = assemblies.entries.iterator().next().key
                            assemblies.remove(oldestKey)
                        }
                    } else if (len >= 2 && data[off] == 0xFF.toByte() && data[off + 1] == 0xD8.toByte()) {
                        // Backward-compatible fallback for single-datagram raw JPEG packets
                        val bmp = BitmapFactory.decodeByteArray(data, off, len, decodeOpts)
                        if (bmp != null) {
                            _remoteVideoFrame.value = bmp
                        }
                    }
                }
            }
        }, "OFChat-VideoRX").apply {
            isDaemon = true
            start()
        }
        videoRxThread = thread
    }

    /**
     * Captures a CameraX [ImageProxy] cleanly into a native ARGB Bitmap and submits it to the
     * latest-frame-only [videoTxQueue] (~24 fps target). Caller closes [image] right after return.
     */
    fun sendCameraFrame(image: ImageProxy, mirrorFrontCamera: Boolean) {
        if (!running.get() || remoteHost == null || videoSendSocket == null) return
        val now = System.currentTimeMillis()
        if (now - lastFrameSentMillis < MIN_FRAME_INTERVAL_MS) return
        // Avoid wasted native conversions if the TX thread is still finishing the previous HD frame
        if (videoTxQueue.remainingCapacity() == 0) return

        val rawBmp = runCatching {
            image.toBitmap()
        }.getOrNull() ?: yuvFallbackToBitmap(image) ?: return

        lastFrameSentMillis = now
        val frame = QueuedVideoFrame(
            bitmap = rawBmp,
            rotationDegrees = image.imageInfo.rotationDegrees,
            mirrorFrontCamera = mirrorFrontCamera,
        )
        if (!videoTxQueue.offer(frame)) {
            rawBmp.recycle()
        }
    }

    private fun yuvFallbackToBitmap(image: ImageProxy): Bitmap? {
        return runCatching {
            val yPlane = image.planes[0]
            val uPlane = image.planes[1]
            val vPlane = image.planes[2]
            val width = image.width
            val height = image.height
            val nv21 = ByteArray(width * height * 3 / 2)

            val yBuffer = yPlane.buffer
            val yRowStride = yPlane.rowStride
            var pos = 0
            for (row in 0 until height) {
                yBuffer.position(row * yRowStride)
                yBuffer.get(nv21, pos, width)
                pos += width
            }

            val vBuffer = vPlane.buffer
            val uBuffer = uPlane.buffer
            val chromaRowStride = vPlane.rowStride
            val chromaPixelStride = vPlane.pixelStride
            val halfH = height / 2
            val halfW = width / 2
            for (row in 0 until halfH) {
                for (col in 0 until halfW) {
                    val index = row * chromaRowStride + col * chromaPixelStride
                    nv21[pos++] = vBuffer.get(index)
                    nv21[pos++] = uBuffer.get(index)
                }
            }

            val out = ByteArrayOutputStream()
            YuvImage(nv21, ImageFormat.NV21, width, height, null)
                .compressToJpeg(Rect(0, 0, width, height), 85, out)
            val bytes = out.toByteArray()
            BitmapFactory.decodeByteArray(bytes, 0, bytes.size)
        }.getOrNull()
    }

    private fun writeHeader(buf: ByteArray, frameId: Int, chunkIdx: Int, totalChunks: Int) {
        buf[0] = MAGIC_0
        buf[1] = MAGIC_1
        buf[2] = PROTOCOL_VERSION
        buf[3] = 0
        buf[4] = ((frameId ushr 24) and 0xFF).toByte()
        buf[5] = ((frameId ushr 16) and 0xFF).toByte()
        buf[6] = ((frameId ushr 8) and 0xFF).toByte()
        buf[7] = (frameId and 0xFF).toByte()
        buf[8] = ((chunkIdx ushr 8) and 0xFF).toByte()
        buf[9] = (chunkIdx and 0xFF).toByte()
        buf[10] = ((totalChunks ushr 8) and 0xFF).toByte()
        buf[11] = (totalChunks and 0xFF).toByte()
    }

    private fun readInt(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 24) or
            ((buf[offset + 1].toInt() and 0xFF) shl 16) or
            ((buf[offset + 2].toInt() and 0xFF) shl 8) or
            (buf[offset + 3].toInt() and 0xFF)
    }

    private fun readUnsignedShort(buf: ByteArray, offset: Int): Int {
        return ((buf[offset].toInt() and 0xFF) shl 8) or
            (buf[offset + 1].toInt() and 0xFF)
    }

    @Suppress("DEPRECATION")
    fun stopAll() {
        running.set(false)
        remoteHost = null
        remoteInetAddress = null
        _remoteVideoFrame.value = null

        while (true) {
            val dropped = videoTxQueue.poll() ?: break
            dropped.bitmap.recycle()
        }

        runCatching { audioSendSocket?.close() }
        audioSendSocket = null
        runCatching { audioRecvSocket?.close() }
        audioRecvSocket = null
        runCatching { videoSendSocket?.close() }
        videoSendSocket = null
        runCatching { videoRecvSocket?.close() }
        videoRecvSocket = null

        runCatching { audioRecord?.stop() }
        runCatching { audioRecord?.release() }
        audioRecord = null
        runCatching { audioTrack?.stop() }
        runCatching { audioTrack?.release() }
        audioTrack = null

        audioTxThread?.interrupt()
        audioTxThread = null
        audioRxThread?.interrupt()
        audioRxThread = null
        videoTxThread?.interrupt()
        videoTxThread = null
        videoRxThread?.interrupt()
        videoRxThread = null

        audioManager?.let { am ->
            runCatching {
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                    am.clearCommunicationDevice()
                } else {
                    am.isSpeakerphoneOn = previousSpeakerState
                }
                am.mode = previousAudioMode
            }
        }
        audioManager = null
    }

    companion object {
        private const val MAGIC_0: Byte = 0x4F // 'O'
        private const val MAGIC_1: Byte = 0x46 // 'F'
        private const val PROTOCOL_VERSION: Byte = 0x02
        private const val HEADER_SIZE = 12
        private const val MAX_CHUNK_PAYLOAD = 1200 // MTU-safe on Wi-Fi Direct & routers
        private const val MAX_CHUNKS = 220
        private const val MAX_FRAME_BYTES = MAX_CHUNK_PAYLOAD * MAX_CHUNKS // ~264 KB
        private const val MAX_CONCURRENT_ASSEMBLIES = 8

        private const val HD_MAX_SIDE = 1280 // True 720p HD
        private const val MIN_ADAPTIVE_SIDE = 720
        private const val HD_JPEG_QUALITY = 84
        private const val MIN_ADAPTIVE_QUALITY = 70
        private const val MIN_JPEG_QUALITY = 58
        private const val MIN_FRAME_INTERVAL_MS = 40L // ~25 fps target
    }
}


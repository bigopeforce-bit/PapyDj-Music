package com.nexamusic.music.playback.audio

import android.content.Context
import android.content.Intent
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.os.Environment
import androidx.core.content.FileProvider
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.tanh

/**
 * Dual-deck stereo PCM16 WAV mix recorder with soft-clip limiting, sampler summing,
 * Mix History management, FileProvider sharing, and AAC (.m4a) export.
 */
class DjMixTapeRecorder {
    private val lock = Any()
    private var outputFile: File? = null
    private var stream: BufferedOutputStream? = null
    private var bytesWritten: Long = 0L
    private var sampleRate: Int = 44100
    private var channelCount: Int = 2

    // Pending standby/secondary deck PCM bytes to sum with primary deck
    private val secondaryQueue = ArrayDeque<ByteArray>()
    private val samplerQueue = ArrayDeque<ShortArray>()
    private var secondaryQueuedBytes = 0

    // Reused across PCM callbacks so mixing does not allocate a ByteArray every frame.
    private var mixScratch = ByteArray(0)
    private var mixOutBuf: ByteBuffer = ByteBuffer.allocate(0).order(ByteOrder.LITTLE_ENDIAN)
    private var mixValidBytes = 0

    @Volatile
    var activeProcessor: Any? = null

    @Volatile
    var secondaryProcessor: Any? = null

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordedMs = MutableStateFlow(0L)
    val recordedMs: StateFlow<Long> = _recordedMs.asStateFlow()

    private val _lastSavedPath = MutableStateFlow<String?>(null)
    val lastSavedPath: StateFlow<String?> = _lastSavedPath.asStateFlow()

    private val _levelDb = MutableStateFlow(-60f)
    val levelDb: StateFlow<Float> = _levelDb.asStateFlow()

    private val trackEvents = mutableListOf<String>()
    @Volatile private var startedAtEpochMs: Long = 0L
    @Volatile private var coverArtSource: String? = null

    fun markTrack(title: String, artist: String, deck: String) {
        if (!_isRecording.value) return
        val ts = _recordedMs.value
        val mm = (ts / 60000L).toInt()
        val ss = ((ts / 1000L) % 60).toInt()
        val line = String.format(Locale.US, "%02d:%02d  [%s] %s — %s", mm, ss, deck, title, artist)
        synchronized(lock) { trackEvents.add(line) }
    }

    fun setCoverArtSource(pathOrUrl: String?) { coverArtSource = pathOrUrl }

    fun startRecording(context: Context): Boolean = synchronized(lock) {
        if (_isRecording.value) return@synchronized true
        val dir = resolveMixDir(context)

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "PapyDj_Mix_$stamp.wav")
        return@synchronized runCatching {
            val fos = BufferedOutputStream(FileOutputStream(file))
            fos.write(ByteArray(44))
            outputFile = file
            stream = fos
            bytesWritten = 0L
            secondaryQueue.clear()
            samplerQueue.clear()
            secondaryQueuedBytes = 0
            trackEvents.clear()
            startedAtEpochMs = System.currentTimeMillis()
            _recordedMs.value = 0L
            _levelDb.value = -60f
            _isRecording.value = true
            true
        }.getOrElse {
            false
        }
    }

    fun mixExternalMonoPcm(pcm: ShortArray) {
        if (!_isRecording.value || pcm.isEmpty()) return
        synchronized(lock) {
            if (samplerQueue.size < 32) {
                samplerQueue.addLast(pcm)
            }
        }
    }

    internal fun onPcmChunk(source: Any, pcm: ByteArray, rate: Int, channels: Int) {
        if (!_isRecording.value) return
        val isPrimary = activeProcessor === source
        val isSecondary = !isPrimary && secondaryProcessor === source
        if (!isPrimary && !isSecondary) return

        synchronized(lock) {
            if (!_isRecording.value) return
            if (isSecondary) {
                if (secondaryQueuedBytes < 65536) {
                    secondaryQueue.addLast(pcm)
                    secondaryQueuedBytes += pcm.size
                }
                return
            }

            val outStream = stream ?: return
            if (bytesWritten == 0L && rate > 0 && channels in 1..2) {
                sampleRate = rate
                channelCount = channels
            }

            val finalBytes = if (secondaryQueue.isEmpty() && samplerQueue.isEmpty()) {
                pcm
            } else {
                mixWithSecondaryAndSampler(pcm, channelCount)
            }

            val validBytes = if (finalBytes === mixScratch) mixValidBytes else finalBytes.size
            // Simple RMS level meter for UI gain meter.
            runCatching {
                val buf = ByteBuffer.wrap(finalBytes, 0, validBytes).order(ByteOrder.LITTLE_ENDIAN)
                var sum = 0.0
                var n = 0
                while (buf.remaining() >= 2) { val v = buf.short / 32768.0; sum += v*v; n++ }
                if (n > 0) {
                    val rms = kotlin.math.sqrt(sum / n)
                    val db = if (rms <= 0.00001) -60f else (20.0 * kotlin.math.log10(rms)).toFloat().coerceIn(-60f, 0f)
                    _levelDb.value = db
                }
            }
            runCatching {
                outStream.write(finalBytes, 0, validBytes)
                bytesWritten += validBytes
                val bytesPerSec = sampleRate.toLong() * channelCount * 2L
                if (bytesPerSec > 0) {
                    _recordedMs.value = (bytesWritten * 1000L) / bytesPerSec
                }
            }
        }
    }

    private fun mixWithSecondaryAndSampler(primary: ByteArray, ch: Int): ByteArray {
        val sampleCount = primary.size / 2
        if (mixScratch.size < primary.size) {
            mixScratch = ByteArray(primary.size)
            mixOutBuf = ByteBuffer.wrap(mixScratch).order(ByteOrder.LITTLE_ENDIAN)
        }
        val out = mixScratch
        val inBuf = ByteBuffer.wrap(primary).order(ByteOrder.LITTLE_ENDIAN)
        val outBuf = mixOutBuf
        outBuf.clear()

        val secShorts = if (secondaryQueue.isNotEmpty()) {
            val secBytes = secondaryQueue.removeFirst()
            secondaryQueuedBytes = (secondaryQueuedBytes - secBytes.size).coerceAtLeast(0)
            ByteBuffer.wrap(secBytes).order(ByteOrder.LITTLE_ENDIAN)
        } else null

        val smp = if (samplerQueue.isNotEmpty()) samplerQueue.removeFirst() else null
        val smpLen = smp?.size ?: 0

        for (i in 0 until sampleCount) {
            var sum = inBuf.short / 32768.0
            if (secShorts != null && secShorts.remaining() >= 2) {
                sum += secShorts.short / 32768.0
            }
            if (smp != null) {
                val frameIdx = i / ch
                if (frameIdx < smpLen) {
                    sum += smp[frameIdx] / 32768.0
                }
            }
            // Soft-clip knee limiter via tanh
            val limited = tanh(sum)
            outBuf.putShort((limited * 32767.0).roundToInt().coerceIn(-32767, 32767).toShort())
        }
        mixValidBytes = outBuf.position()
        return out
    }

    fun listRecordedMixes(context: Context): List<File> =
        resolveMixDir(context)
            .listFiles { file ->
                file.isFile &&
                    (file.extension.equals("wav", ignoreCase = true) || file.extension.equals("m4a", ignoreCase = true)) &&
                    file.length() > 44L
            }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun deleteMix(path: String): Boolean = runCatching {
        val f = File(path)
        if (_lastSavedPath.value == path) _lastSavedPath.value = null
        f.exists() && f.delete()
    }.getOrDefault(false)

    fun renameMix(oldPath: String, newBaseName: String): String? = runCatching {
        val src = File(oldPath)
        if (!src.exists()) return@runCatching null
        val clean = newBaseName.trim().replace(Regex("[^a-zA-Z0-9._ -]"), "_").ifBlank { return@runCatching null }
        val ext = src.extension.ifBlank { "wav" }
        val dstName = if (clean.endsWith(".$ext", ignoreCase = true)) clean else "$clean.$ext"
        val dst = File(src.parentFile, dstName)
        if (src.renameTo(dst)) dst.absolutePath else null
    }.getOrNull()

    fun shareMix(context: Context, path: String) {
        runCatching {
            val file = File(path)
            if (!file.exists()) return
            val uri = FileProvider.getUriForFile(context, "${context.packageName}.FileProvider", file)
            val mime = if (file.extension.equals("m4a", ignoreCase = true)) "audio/mp4" else "audio/wav"
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = mime
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_ACTIVITY_NEW_TASK)
            }
            context.startActivity(Intent.createChooser(intent, "Share PapyDj Mix").addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        }
    }

    fun exportTracklist(sourcePath: String, queueTitles: List<String> = emptyList(), coverArt: String? = null): String? = runCatching {
        val src = File(sourcePath)
        if (!src.exists()) return@runCatching null
        val stamp = SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(startedAtEpochMs.takeIf { it > 0L } ?: src.lastModified()))
        val txt = File(src.parentFile, src.nameWithoutExtension + "_tracklist.txt")
        val body = buildString {
            appendLine("PapyDj Music Mix Tracklist")
            appendLine("Mix: ${src.name}")
            appendLine("Created: $stamp")
            appendLine("Duration: ${(_recordedMs.value/1000L)}s")
            val cover = coverArt ?: coverArtSource
            if (!cover.isNullOrBlank()) appendLine("Cover art: $cover")
            appendLine()
            appendLine("Timeline:")
            val events = synchronized(lock) { trackEvents.toList() }
            if (events.isEmpty()) appendLine("(no tracked transitions yet)") else events.forEach { appendLine(it) }
            if (queueTitles.isNotEmpty()) {
                appendLine()
                appendLine("Queue:")
                queueTitles.forEachIndexed { i, t -> appendLine("${i+1}. $t") }
            }
        }
        txt.writeText(body)
        txt.absolutePath
    }.getOrNull()

    fun exportMixToM4a(wavPath: String): String? = runCatching {
        val wav = File(wavPath)
        if (!wav.exists() || wav.length() <= 44L) return@runCatching null
        val outFile = File(wav.parentFile, wav.nameWithoutExtension + ".m4a")
        val header = ByteArray(44)
        FileInputStream(wav).use { fis ->
            if (fis.read(header) < 44) return@runCatching null
            val hdrBuf = ByteBuffer.wrap(header).order(ByteOrder.LITTLE_ENDIAN)
            val ch = hdrBuf.getShort(22).toInt().coerceIn(1, 2)
            val rate = hdrBuf.getInt(24).coerceIn(8000, 96000)

            val format = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, rate, ch).apply {
                setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
                setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
                setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16384)
            }
            val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
            codec.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            val muxer = MediaMuxer(outFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)
            var trackIndex = -1
            var muxerStarted = false
            val bufInfo = MediaCodec.BufferInfo()
            val chunk = ByteArray(4096)
            var inputDone = false
            var outputDone = false
            var totalFrames = 0L

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx) ?: continue
                        inBuf.clear()
                        val maxRead = min(chunk.size, inBuf.remaining())
                        val read = fis.read(chunk, 0, maxRead)
                        if (read < 0) {
                            codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                            inputDone = true
                        } else {
                            inBuf.put(chunk, 0, read)
                            val ptsUs = (totalFrames * 1_000_000L) / rate
                            totalFrames += (read / (2 * ch))
                            codec.queueInputBuffer(inIdx, 0, read, ptsUs, 0)
                        }
                    }
                }
                val outIdx = codec.dequeueOutputBuffer(bufInfo, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        if (!muxerStarted) {
                            trackIndex = muxer.addTrack(codec.outputFormat)
                            muxer.start()
                            muxerStarted = true
                        }
                    }
                    outIdx >= 0 -> {
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && bufInfo.size > 0 && (bufInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0 && muxerStarted) {
                            outBuf.position(bufInfo.offset)
                            outBuf.limit(bufInfo.offset + bufInfo.size)
                            muxer.writeSampleData(trackIndex, outBuf, bufInfo)
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((bufInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                            outputDone = true
                        }
                    }
                }
            }
            codec.stop()
            codec.release()
            if (muxerStarted) muxer.stop()
            muxer.release()
        }
        if (outFile.exists() && outFile.length() > 128L) outFile.absolutePath else null
    }.getOrNull()

    private fun resolveMixDir(context: Context): File =
        runCatching {
            File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "PapyDj Mixes"
            ).apply { mkdirs() }.takeIf { it.exists() && it.canWrite() }
        }.getOrNull() ?: File(
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir,
            "PapyDj Mixes"
        ).apply { mkdirs() }

    fun stopRecording(): String? = synchronized(lock) {
        if (!_isRecording.value) return@synchronized _lastSavedPath.value
        _isRecording.value = false
        val file = outputFile
        val written = bytesWritten
        runCatching {
            stream?.flush()
            stream?.close()
        }
        stream = null
        outputFile = null
        secondaryQueue.clear()
        samplerQueue.clear()
        secondaryQueuedBytes = 0

        if (file != null && file.exists() && written > 0) {
            runCatching { writeWavHeader(file, written, sampleRate, channelCount) }
            _lastSavedPath.value = file.absolutePath
            return@synchronized file.absolutePath
        }
        runCatching { file?.delete() }
        return@synchronized null
    }

    private fun writeWavHeader(file: File, pcmBytes: Long, sampleRate: Int, channels: Int) {
        val totalDataLen = pcmBytes + 36
        val byteRate = sampleRate.toLong() * channels * 2L
        val header = ByteBuffer.allocate(44).order(ByteOrder.LITTLE_ENDIAN)
        header.put("RIFF".toByteArray(Charsets.US_ASCII))
        header.putInt(totalDataLen.toInt())
        header.put("WAVE".toByteArray(Charsets.US_ASCII))
        header.put("fmt ".toByteArray(Charsets.US_ASCII))
        header.putInt(16)
        header.putShort(1)
        header.putShort(channels.toShort())
        header.putInt(sampleRate)
        header.putInt(byteRate.toInt())
        header.putShort((channels * 2).toShort())
        header.putShort(16)
        header.put("data".toByteArray(Charsets.US_ASCII))
        header.putInt(pcmBytes.toInt())

        RandomAccessFile(file, "rw").use { raf ->
            raf.seek(0)
            raf.write(header.array())
        }
    }
}

/**
 * Per-player pass-through PCM16 audio processor that forwards samples to [recorder]
 * when its [sourceTag] owns active or secondary capture.
 */
@UnstableApi
class DjMixRecorderAudioProcessor(
    private val recorder: DjMixTapeRecorder = DjMixTapeRecorder(),
) : BaseAudioProcessor() {

    private var configuredRate: Int = 44100
    private var configuredChannels: Int = 2

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        if (inputAudioFormat.encoding != C.ENCODING_PCM_16BIT ||
            inputAudioFormat.sampleRate <= 0 ||
            inputAudioFormat.channelCount !in 1..2
        ) {
            return AudioProcessor.AudioFormat.NOT_SET
        }
        configuredRate = inputAudioFormat.sampleRate
        configuredChannels = inputAudioFormat.channelCount
        return inputAudioFormat
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining == 0) return

        val shouldCapture = recorder.isRecording.value &&
            (recorder.activeProcessor === this || recorder.secondaryProcessor === this)
        val duplicate = if (shouldCapture) inputBuffer.duplicate() else null

        val out = replaceOutputBuffer(remaining)
        out.put(inputBuffer)
        out.flip()

        if (duplicate != null) {
            val copy = ByteArray(remaining)
            duplicate.get(copy)
            recorder.onPcmChunk(this, copy, configuredRate, configuredChannels)
        }
    }
}

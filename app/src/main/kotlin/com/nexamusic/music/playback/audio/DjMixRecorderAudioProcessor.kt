package com.nexamusic.music.playback.audio

import android.content.Context
import android.os.Environment
import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.io.BufferedOutputStream
import java.io.File
import java.io.FileOutputStream
import java.io.RandomAccessFile
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Shared WAV mix recorder coordinated across active/standby DJ decks so crossfades
 * and deck handoffs capture continuously into one PCM16 WAV file.
 */
class DjMixTapeRecorder {
    private val lock = Any()
    private var outputFile: File? = null
    private var stream: BufferedOutputStream? = null
    private var bytesWritten: Long = 0L
    private var sampleRate: Int = 44100
    private var channelCount: Int = 2

    @Volatile
    var activeProcessor: Any? = null

    private val _isRecording = MutableStateFlow(false)
    val isRecording: StateFlow<Boolean> = _isRecording.asStateFlow()

    private val _recordedMs = MutableStateFlow(0L)
    val recordedMs: StateFlow<Long> = _recordedMs.asStateFlow()

    private val _lastSavedPath = MutableStateFlow<String?>(null)
    val lastSavedPath: StateFlow<String?> = _lastSavedPath.asStateFlow()

    fun startRecording(context: Context): Boolean = synchronized(lock) {
        if (_isRecording.value) return@synchronized true
        val dir = resolveMixDir(context)

        val stamp = SimpleDateFormat("yyyyMMdd_HHmmss", Locale.US).format(Date())
        val file = File(dir, "PikaDJ_Mix_$stamp.wav")
        return@synchronized runCatching {
            val fos = BufferedOutputStream(FileOutputStream(file))
            fos.write(ByteArray(44))
            outputFile = file
            stream = fos
            bytesWritten = 0L
            _recordedMs.value = 0L
            _isRecording.value = true
            true
        }.getOrElse {
            false
        }
    }

    fun listRecordedMixes(context: Context): List<File> =
        resolveMixDir(context)
            .listFiles { file -> file.isFile && file.extension.equals("wav", ignoreCase = true) && file.length() > 44L }
            ?.sortedByDescending { it.lastModified() }
            ?: emptyList()

    fun deleteMix(path: String): Boolean = runCatching {
        val f = File(path)
        if (_lastSavedPath.value == path) _lastSavedPath.value = null
        f.exists() && f.delete()
    }.getOrDefault(false)

    private fun resolveMixDir(context: Context): File =
        runCatching {
            File(
                Environment.getExternalStoragePublicDirectory(Environment.DIRECTORY_MUSIC),
                "PikaDJ Mixes"
            ).apply { mkdirs() }.takeIf { it.exists() && it.canWrite() }
        }.getOrNull() ?: File(
            context.getExternalFilesDir(Environment.DIRECTORY_MUSIC) ?: context.filesDir,
            "PikaDJ Mixes"
        ).apply { mkdirs() }

    internal fun onPcmChunk(source: Any, pcm: ByteArray, rate: Int, channels: Int) {
        if (!_isRecording.value || activeProcessor !== source) return
        synchronized(lock) {
            if (!_isRecording.value || activeProcessor !== source) return
            val outStream = stream ?: return
            if (bytesWritten == 0L && rate > 0 && channels in 1..2) {
                sampleRate = rate
                channelCount = channels
            }
            runCatching {
                outStream.write(pcm)
                bytesWritten += pcm.size
                val bytesPerSec = sampleRate.toLong() * channelCount * 2L
                if (bytesPerSec > 0) {
                    _recordedMs.value = (bytesWritten * 1000L) / bytesPerSec
                }
            }
        }
    }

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
 * when its [sourceTag] owns active capture.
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

        val shouldCapture = recorder.isRecording.value && recorder.activeProcessor === this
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

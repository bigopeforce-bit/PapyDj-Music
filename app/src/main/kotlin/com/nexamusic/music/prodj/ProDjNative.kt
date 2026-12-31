package com.nexamusic.music.prodj

/**
 * JNI facade for the optional native professional-DJ backends.
 *
 * All analysis and stretcher calls are worker-thread APIs. None may be called from an
 * Oboe real-time callback or Android UI thread.
 */
object ProDjNative {
    @Volatile private var loaded = false
    @Volatile private var loadError: String? = null

    @Synchronized
    fun initialize(): Boolean {
        if (loaded) return true
        return try {
            System.loadLibrary("papydj_pro_dj")
            loaded = true
            loadError = null
            true
        } catch (t: Throwable) {
            loadError = t.message ?: t.javaClass.simpleName
            false
        }
    }

    fun status(): ProDjBackendStatus {
        val ok = initialize()
        if (!ok) return ProDjBackendStatus(false, false, false, false, loadError)
        val flags = nativeBackendFlags()
        return ProDjBackendStatus(true, flags and 1 != 0, flags and 2 != 0, flags and 4 != 0)
    }

    /** Pass normalized mono Float32 PCM. Run on Dispatchers.Default/IO. */
    fun analyzeEssentia(monoPcm: FloatArray, sampleRate: Int): EssentiaAnalysis? {
        require(sampleRate in 8_000..96_000)
        require(monoPcm.isNotEmpty())
        if (!initialize() || !status().essentia) return null
        return nativeAnalyzeEssentia(monoPcm, sampleRate)
    }

    /** Creates a worker-owned Rubber Band stretcher. Returns 0 when unavailable. */
    fun createStretcher(format: PcmFormat, timeRatio: Double = 1.0, pitchScale: Double = 1.0): Long {
        require(timeRatio in 0.5..2.0)
        require(pitchScale in 0.5..2.0)
        if (!initialize() || !status().rubberBand) return 0L
        return nativeCreateStretcher(format.sampleRate, format.channels, timeRatio, pitchScale)
    }

    fun setStretcherRatio(handle: Long, timeRatio: Double, pitchScale: Double = 1.0): Boolean {
        require(timeRatio in 0.5..2.0 && pitchScale in 0.5..2.0)
        return handle != 0L && nativeSetStretcherRatio(handle, timeRatio, pitchScale)
    }

    /**
     * Processes interleaved float PCM. The returned FloatArray may be empty while Rubber Band
     * buffers input. This call allocates and must not run on an audio callback.
     */
    fun processStretcher(handle: Long, interleaved: FloatArray, finalBlock: Boolean = false): FloatArray {
        require(handle != 0L)
        require(interleaved.isNotEmpty())
        return nativeProcessStretcher(handle, interleaved, finalBlock)
    }

    fun destroyStretcher(handle: Long) {
        if (handle != 0L && loaded) nativeDestroyStretcher(handle)
    }

    /** Open low-latency Oboe output/capture stream. Audio callback is native-only. */
    fun openOboe(sampleRate: Int = 48_000, channels: Int = 2, input: Boolean = false): Boolean {
        require(sampleRate in 8_000..192_000 && channels in 1..2)
        return initialize() && nativeOpenOboe(sampleRate, channels, input)
    }

    fun startOboe(): Boolean = loaded && nativeStartOboe()
    fun stopOboe() { if (loaded) nativeStopOboe() }
    fun closeOboe() { if (loaded) nativeCloseOboe() }

    private external fun nativeBackendFlags(): Int
    private external fun nativeAnalyzeEssentia(pcm: FloatArray, sampleRate: Int): EssentiaAnalysis?
    private external fun nativeCreateStretcher(rate: Int, channels: Int, timeRatio: Double, pitchScale: Double): Long
    private external fun nativeSetStretcherRatio(handle: Long, timeRatio: Double, pitchScale: Double): Boolean
    private external fun nativeProcessStretcher(handle: Long, pcm: FloatArray, finalBlock: Boolean): FloatArray
    private external fun nativeDestroyStretcher(handle: Long)
    private external fun nativeOpenOboe(rate: Int, channels: Int, input: Boolean): Boolean
    private external fun nativeStartOboe(): Boolean
    private external fun nativeStopOboe()
    private external fun nativeCloseOboe()
}

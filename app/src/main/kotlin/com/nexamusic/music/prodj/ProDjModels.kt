package com.nexamusic.music.prodj

data class EssentiaAnalysis(
    val bpm: Double,
    val beatConfidence: Double,
    val beatTimesSeconds: DoubleArray,
    val key: String,
    val scale: String,
    val keyConfidence: Double,
    val sampleRate: Int,
    val durationSeconds: Double
) {
    val hasTempo: Boolean get() = bpm in 50.0..220.0 && beatConfidence >= 0.35
    val hasKey: Boolean get() = key.isNotBlank() && keyConfidence >= 0.35
}

data class ProDjBackendStatus(
    val nativeLoaded: Boolean,
    val oboe: Boolean,
    val essentia: Boolean,
    val rubberBand: Boolean,
    val error: String? = null
)

data class PcmFormat(
    val sampleRate: Int,
    val channels: Int
) {
    init {
        require(sampleRate in 8_000..192_000)
        require(channels in 1..2)
    }
}

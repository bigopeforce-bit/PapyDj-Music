package com.nexamusic.music.prodj

/**
 * Explicit lifecycle wrapper. Call from a service/controller, never from a Compose recomposition.
 * RECORD_AUDIO permission must be granted before opening input=true.
 */
class OboeMonitor {
    var isOpen: Boolean = false
        private set
    var isRunning: Boolean = false
        private set

    fun open(sampleRate: Int = 48_000, channels: Int = 2, captureInput: Boolean = false): Boolean {
        if (isOpen) close()
        isOpen = ProDjNative.openOboe(sampleRate, channels, captureInput)
        return isOpen
    }

    fun start(): Boolean {
        if (!isOpen) return false
        isRunning = ProDjNative.startOboe()
        return isRunning
    }

    fun stop() {
        if (isOpen) ProDjNative.stopOboe()
        isRunning = false
    }

    fun close() {
        stop()
        if (isOpen) ProDjNative.closeOboe()
        isOpen = false
    }
}

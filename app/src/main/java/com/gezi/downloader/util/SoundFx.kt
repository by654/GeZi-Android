package com.gezi.downloader.util

import android.media.AudioManager
import android.media.ToneGenerator

object SoundFx {
    @Volatile
    var enabled: Boolean = true

    private var tone: ToneGenerator? = null

    fun init() {
        if (tone != null) return
        tone = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 55)
        } catch (_: Exception) {
            null
        }
    }

    fun click() = play(ToneGenerator.TONE_PROP_BEEP, 18)

    fun success() = play(ToneGenerator.TONE_PROP_ACK, 90)

    fun error() = play(ToneGenerator.TONE_PROP_NACK, 130)

    private fun play(kind: Int, durationMs: Int) {
        if (!enabled) return
        val t = tone ?: return
        try {
            synchronized(this) { t.startTone(kind, durationMs) }
        } catch (_: Exception) {
        }
    }
}

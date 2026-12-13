package com.gezi.downloader.util

import android.media.AudioManager
import android.media.ToneGenerator

/**
 * 极简界面音效：不依赖任何音频资源文件，用系统提示音即时合成。
 * 音量跟随媒体音量，`enabled` 由设置页「界面音效」控制。
 */
object SoundFx {
    @Volatile
    var enabled: Boolean = true

    private var tone: ToneGenerator? = null

    /** 应用启动时调用一次；重复调用无副作用。 */
    fun init() {
        if (tone != null) return
        tone = try {
            ToneGenerator(AudioManager.STREAM_MUSIC, 55)
        } catch (_: Exception) {
            null
        }
    }

    /** 按钮点击：短促轻响。 */
    fun click() = play(ToneGenerator.TONE_PROP_BEEP, 18)

    /** 操作成功：解析完成、任务下载完成。 */
    fun success() = play(ToneGenerator.TONE_PROP_ACK, 90)

    /** 操作失败：下载失败、取链失败。 */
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

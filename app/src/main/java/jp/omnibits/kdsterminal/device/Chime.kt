package jp.omnibits.kdsterminal.device

import android.media.AudioManager
import android.media.ToneGenerator

/**
 * 通知音。音源ファイルを持たず、システムのトーンで鳴らす。
 * 新規注文は厨房向けに目立つ 2 連音、できあがりは短い 1 音。
 */
class Chime {
    private val tone: ToneGenerator? = try {
        ToneGenerator(AudioManager.STREAM_NOTIFICATION, 90)
    } catch (_: RuntimeException) {
        null
    }

    fun newOrder() {
        tone?.startTone(ToneGenerator.TONE_PROP_BEEP2, 400)
    }

    fun ready() {
        tone?.startTone(ToneGenerator.TONE_PROP_ACK, 250)
    }

    fun release() {
        tone?.release()
    }
}

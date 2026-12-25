package net.ryuya_dev.galaxycapture

import kotlin.jvm.JvmStatic

/** 現在のスレッドでミックス中のレコーダーだけを対象にする。 */
object SpeakerMixContext {
    private val mixer: ThreadLocal<Any?> = ThreadLocal<Any?>()

    @JvmStatic
    fun enter(owner: Any?): Any? {
        val previous = SpeakerMixContext.mixer.get()
        SpeakerMixContext.mixer.set(owner)
        return previous
    }

    @JvmStatic
    fun restore(previous: Any?) {
        // エントリーを再利用し、次のバッファでの再割り当てを避ける。
        mixer.set(previous)
    }

    @JvmStatic
    fun includePlayback(owner: Any?): Boolean {
        return owner != null && owner === SpeakerMixContext.mixer.get()
    }
}

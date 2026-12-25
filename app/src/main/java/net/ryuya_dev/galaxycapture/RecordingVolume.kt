package net.ryuya_dev.galaxycapture

import io.github.libxposed.api.XposedInterface.Chain
import net.ryuya_dev.galaxycapture.hook.HookCallback
import net.ryuya_dev.galaxycapture.hook.HookCallback.MethodHookParam
import net.ryuya_dev.galaxycapture.hook.Hooks
import net.ryuya_dev.galaxycapture.hook.Reflect
import java.lang.reflect.Field
import kotlin.jvm.JvmStatic

/** 端末の音声経路は変えず、録画用の音声サンプルだけを調節する。 */
object RecordingVolume {
    private const val LEVELS: String = "galaxycapture.audioLevels"
    private val mixedOwner: ThreadLocal<Any?> = ThreadLocal<Any?>()

    private val unity: Any = 1f

    /** 同種のバッファが続くため、毎回のリフレクション用の検索キー生成も省く。 */
    private class AudioField(private val name: String) {
        @Volatile private var cached: Field? = null

        fun read(instance: Any): Any? {
            val field = cached?.takeIf { it.declaringClass.isInstance(instance) }
                ?: Reflect.field(instance, name).also { cached = it }
            return field.get(instance)
        }
    }

    private val ownerField = AudioField("pRecorder")
    private val samplesField = AudioField("shortDataArr")
    private val lengthsField = AudioField("readSize")

    internal fun usesIndependentLevels(owner: Any?): Boolean = owner != null && owner === mixedOwner.get()

    /** 音量補正とスピーカー再生判定を一度の純正呼び出しに限定し、再入時も外側の状態を復元する。 */
    internal fun mix(chain: Chain, speaker: Boolean, levels: AudioLevels?, fail: (Throwable) -> Unit): Any? {
        if (!speaker && levels == null) return chain.proceed()
        val owner: Any
        try {
            owner = requireNotNull(ownerField.read(requireNotNull(chain.thisObject)))
            if (levels != null) {
                val buffer = requireNotNull(chain.getArg(0))
                val samples = samplesField.read(buffer) as Array<*>
                val lengths = lengthsField.read(buffer) as IntArray
                AudioLevels.scale(samples[0] as ShortArray, lengths[0], levels.mic)
                AudioLevels.scale(samples[1] as ShortArray, lengths[1], levels.media)
            }
        } catch (error: Throwable) {
            fail(error)
            return chain.proceed()
        }
        val previousVolume = mixedOwner.get()
        val previousSpeaker = SpeakerMixContext.enter(if (speaker) owner else null)
        mixedOwner.set(if (levels != null) owner else null)
        try {
            return chain.proceed()
        } finally {
            mixedOwner.set(previousVolume)
            SpeakerMixContext.restore(previousSpeaker)
        }
    }

    @JvmStatic
    fun install(rt: HookRuntime, loader: ClassLoader?) {
        val base: String = "com.samsung.android.app.smartcapture.screenrecorder.recorder.core."
        for (name in
            arrayOf<String>(
                "SystemAudioRecorder",
                "MicAudioRecorder",
                "EnhancedMicAudioRecorder",
            )) {
            val type = Reflect.findClass(base + name, loader)
            Hooks.hookAllMethods(
                type,
                "createAudioRecord",
                object : HookCallback() {
                    override fun beforeHookedMethod(p: MethodHookParam) {
                        // 音声経路が変わり同じ録画で再構築された場合も、開始時の値を使う。
                        if (
                            Reflect.getAdditionalInstanceField(
                                p.thisObject,
                                RecordingVolume.LEVELS,
                            ) == null
                        )
                            Reflect.setAdditionalInstanceField(
                                p.thisObject,
                                RecordingVolume.LEVELS,
                                AudioLevels.from(rt.options!!),
                            )
                    }
                },
            )
        }
        Hooks.hookAllMethods(
            Reflect.findClass(base + "MP4Recorder", loader),
            "getAudioScale",
            object : HookCallback() {
                override fun intercept(chain: Chain): Any? {
                    val original = chain.proceed()
                    return if (usesIndependentLevels(chain.thisObject) && rt.guard.allowed()) unity else original
                }
            },
        )
        Hooks.hookAllMethods(
            Reflect.findClass(base + "BaseAudioRecorder", loader),
            "putShortArrToByteBuffer",
            object : HookCallback() {
                override fun intercept(chain: Chain): Any? {
                    try {
                        val recorder = chain.thisObject
                        val levels = levels(rt, recorder)
                        val name = recorder?.javaClass?.simpleName
                        if (levels != null && (name == "SystemAudioRecorder" || name == "MicAudioRecorder")) {
                            val buffer = requireNotNull(chain.getArg(0))
                            val data = samplesField.read(buffer) as Array<*>
                            val valid = lengthsField.read(buffer) as IntArray
                            AudioLevels.scale(data[0] as ShortArray, valid[0],
                                if (name == "SystemAudioRecorder") levels.media else levels.mic)
                        }
                    } catch (error: Throwable) {
                        rt.fail(error)
                    }
                    return chain.proceed()
                }
            },
        )
    }

    @JvmStatic
    internal fun levels(rt: HookRuntime, recorder: Any?): AudioLevels? {
        val value: AudioLevels? =
            Reflect.getAdditionalInstanceField(recorder, RecordingVolume.LEVELS) as AudioLevels?
        return if (value != null && value.enabled && rt.guard.allowed()) value else null
    }
}

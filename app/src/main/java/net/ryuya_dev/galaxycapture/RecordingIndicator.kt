package net.ryuya_dev.galaxycapture

import android.os.Handler
import net.ryuya_dev.galaxycapture.compat.compatibleName
import net.ryuya_dev.galaxycapture.hook.HookCallback
import net.ryuya_dev.galaxycapture.hook.HookCallback.MethodHookParam
import net.ryuya_dev.galaxycapture.hook.Hooks
import net.ryuya_dev.galaxycapture.hook.Reflect
import kotlin.jvm.JvmStatic

/** 既知のローカル録画と重複するキャストアイコンだけを非表示にする。 */
object RecordingIndicator {
    internal fun install(
        rt: HookRuntime,
        loader: ClassLoader?,
        previous: Any?,
        registration: SystemUiRegistration,
    ): RightRecordingIndicator? = install(
        registration,
        castIcon = { installCastIcon(rt, loader) },
        recordingChip = { RightRecordingIndicator.install(rt, loader, previous) },
    )

    internal fun <T : Any> install(
        registration: SystemUiRegistration,
        castIcon: () -> Unit,
        recordingChip: () -> T?,
    ): T? {
        registration.install("cast icon", castIcon)
        return registration.install("recording chip", recordingChip)
    }

    private fun installCastIcon(rt: HookRuntime, loader: ClassLoader?) {
        val controller =
            Reflect.findClass(
                "com.android.systemui.statusbar.phone.SamsungCastIconController",
                loader,
            )
        val hooks =
            Hooks.hookAllMethods(
                controller,
                "access\$updateIconVisibility",
                object : HookCallback() {
                    @Volatile private var unavailable = false

                    override fun beforeHookedMethod(p: MethodHookParam) {
                        if (unavailable) return
                        if (
                            !rt.options!!.enabled ||
                                (!rt.options!!.hideDuplicateIndicator &&
                                    !rt.options!!.recordingIconRight) ||
                                !rt.guard.allowed()
                        )
                            return
                        try {
                            val owner: Any? = p!!.args!![0]
                            val cast = Reflect.getObjectField(owner!!, "castController")
                            val devices: MutableList<*>? =
                                Reflect.callMethod(cast!!, "getCastDevices") as MutableList<*>?
                            var recorder: Boolean = false
                            var samsungOnly: Boolean = true
                            for (device in devices!!) {
                                if (!Reflect.getBooleanField(device!!, "isCasting")) continue
                                val tag = Reflect.getObjectField(device!!, "tag")
                                if (
                                    tag == null ||
                                        (tag.javaClass.compatibleName() !=
                                            "android.media.projection.MediaProjectionInfo")
                                )
                                    return
                                val pkg: String? =
                                    Reflect.callMethod(tag, "getPackageName") as String?
                                if (
                                    pkg != "com.samsung.android.app.smartcapture" &&
                                        pkg != "com.android.systemui"
                                )
                                    return
                                samsungOnly =
                                    samsungOnly and (pkg == "com.samsung.android.app.smartcapture")
                                recorder = true
                            }
                            if (!recorder || (!rt.options!!.hideDuplicateIndicator && !samsungOnly))
                                return
                            val handler: Handler? =
                                Reflect.getObjectField(owner!!, "mainHandler") as Handler?
                            handler!!.removeCallbacks(
                                Reflect.getObjectField(owner!!, "removeRunnable") as Runnable
                            )
                            val icons = Reflect.getObjectField(owner!!, "iconController")
                            val slot: String? =
                                Reflect.getObjectField(owner!!, "slotName") as String?
                            Reflect.callMethod(icons!!, "setIconVisibility", slot, false)
                            p.setResult(null)
                        } catch (error: Throwable) {
                            // この機能だけ停止し、以降は純正表示に任せる。
                            unavailable = true
                            Hooks.log("GalaxyCapture cast icon disabled: " + error.javaClass.simpleName)
                        }
                    }
                },
            )
        check(hooks.isNotEmpty()) { "Cast indicator callback unavailable" }
    }
}

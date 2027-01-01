package net.ryuya_dev.galaxycapture

import android.graphics.Bitmap
import android.graphics.Bitmap.Config
import android.graphics.Color
import android.os.Binder
import android.view.SurfaceControl
import android.view.WindowManager
import net.ryuya_dev.galaxycapture.compat.compatibleName
import net.ryuya_dev.galaxycapture.hook.HookCallback
import net.ryuya_dev.galaxycapture.hook.HookCallback.MethodHookParam
import net.ryuya_dev.galaxycapture.hook.Hooks
import net.ryuya_dev.galaxycapture.hook.Reflect
import java.lang.Boolean as JavaBoolean
import java.util.Arrays
import java.util.function.Consumer
import kotlin.jvm.JvmStatic

/** 撮影元や履歴、キャスト、対象外の撮影要求では FLAG_SECURE を維持する。 */
object SecureCapture {
    private val screenshot: ThreadLocal<SecureCapture.Shot?> = ThreadLocal<SecureCapture.Shot?>()
    private val projection: ThreadLocal<Any?> = ThreadLocal<Any?>()
    private val preflight: ThreadLocal<Boolean?> = ThreadLocal<Boolean?>()

    @JvmStatic
    private fun enabled(rt: HookRuntime?): Boolean {
        return rt?.options?.enabled == true && rt.guard.allowed()
    }

    @JvmStatic
    private fun owner(rt: HookRuntime, uid: Int, pkg: String?): Boolean {
        val names = rt.context.getPackageManager().getPackagesForUid(uid)
        return names != null && Arrays.asList<String?>(*names).contains(pkg)
    }

    @JvmStatic
    fun installFramework(loader: ClassLoader?) {
        val shots = Reflect.findClass("com.android.server.wm.WmScreenshotController", loader)
        Hooks.hookAllMethods(
            shots,
            "takeScreenshotToTargetWindow",
            object : HookCallback() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    // 同じスレッドで入れ子になった対象外の撮影に、外側の許可を引き継がせない。
                    screenshot.get()?.let { previous ->
                        param.setObjectExtra("previousShot", previous)
                        screenshot.remove()
                    }
                    val runtime = FrameworkHooks.runtime ?: return
                    val options = runtime.options ?: return
                    if (!options.secureScreenshot && !options.excludeVolumeBarInScreenshot) return
                    if (!enabled(runtime)) return
                    val controller = param.thisObject ?: return
                    val displayId = param.args.getOrNull(0) as? Int
                    val targetWindowType = param.args.getOrNull(1) as? Int
                    try {
                        // 呼び出し元の照会は WindowManager のロックを取る前に一度だけ行う。
                        val packages = runtime.context.packageManager.getPackagesForUid(Binder.getCallingUid())
                        val decision = SecureCapturePolicy.screenshot(
                            options,
                            runtime.guard.allowed(),
                            packages,
                            targetWindowType.takeIf { displayId != null },
                        ) ?: return
                        runtime.guard.beginCapture()
                        screenshot.set(Shot(controller, decision.allowSecure, decision.excludeVolumeBar, displayId))
                    } catch (error: Throwable) {
                        Hooks.log(error)
                    }
                }

                override fun afterHookedMethod(param: MethodHookParam) {
                    val shot = screenshot.get()
                    val previous = param.getObjectExtra("previousShot") as? Shot
                    if (previous == null) screenshot.remove() else screenshot.set(previous)
                    if (shot == null) return
                    val runtime = FrameworkHooks.runtime ?: return
                    runtime.guard.endCapture()
                    if (shot.allowSecure) param.getThrowable()?.let(runtime::fail)
                }
            },
        )
        Hooks.hookAllMethods(
            shots,
            "isScreenshotAllowedByPolicy",
            object : HookCallback() {
                override fun afterHookedMethod(param: MethodHookParam) {
                    val shot = screenshot.get() ?: return
                    if (!shot.allowSecure || shot.controller !== param.thisObject || param.hasThrowable()) return
                    val runtime = FrameworkHooks.runtime ?: return
                    if (!enabled(runtime) || runtime.options?.secureScreenshot != true) return
                    try {
                        val sensitive = Reflect.getBooleanField(shot.controller, "mIsBlockedBySensitiveContents")
                        val reason = Reflect.getIntField(shot.controller, "mReasonForFailure")
                        // 端末ポリシーの拒否は理由 32 に反映済み。ロック順序が逆転するため、
                        // WindowManager のロック保持中は DevicePolicyManager に問い合わせない。
                        if (SecureCapturePolicy.onlySecureFlag(reason, sensitive)) {
                            Reflect.setIntField(shot.controller, "mReasonForFailure", reason and 16.inv())
                            param.setResult(true)
                        }
                        shot.policyAllowed = param.getResult() == true && !sensitive
                    } catch (error: Throwable) {
                        runtime.fail(error)
                    }
                }
            },
        )
        Hooks.hookAllMethods(
            shots,
            "screenshot",
            object : HookCallback() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    val shot = screenshot.get() ?: return
                    val runtime = FrameworkHooks.runtime ?: return
                    if (shot.controller !== param.thisObject || !enabled(runtime)) return
                    val options = runtime.options ?: return
                    if (shot.allowSecure && shot.policyAllowed && options.secureScreenshot &&
                        param.args.getOrNull(5) is Boolean
                    ) {
                        param.args[5] = true
                    }
                    if (shot.excludeVolumeBar && options.excludeVolumeBarInScreenshot) {
                        excludeVolumeLayers(param, shot.controller, shot.displayId ?: return)
                    }
                }
            },
        )

        // 許可済みの録画要求の範囲内だけで処理し、投影の同意や有効性の判定、撮影元は変更しない。
        val displays =
            Reflect.findClass(
                "com.android.server.display.DisplayManagerService\$BinderService",
                loader,
            )
        Hooks.hookAllMethods(
            displays,
            "createVirtualDisplay",
            object : HookCallback() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val rt = FrameworkHooks.runtime
                    if (
                        !SecureCapture.enabled(rt) ||
                            !rt!!.options!!.secureRecording ||
                            p.args!!.size != 4 ||
                            p!!.args!![2] == null
                    )
                        return
                    try {
                        val pkg: String? = p!!.args!![3] as String?
                        val name: String? =
                            Reflect.callMethod(p!!.args!![0]!!, "getName") as String?
                        if (
                            !SecureCapturePolicy.recording(true, true, true, pkg, name) ||
                                !SecureCapture.owner(rt!!, Binder.getCallingUid(), pkg)
                        )
                            return
                        rt!!.guard.beginCapture()
                        p.setObjectExtra("previousProjection", SecureCapture.projection.get())
                        p.setObjectExtra("projectionEntered", true)
                        SecureCapture.projection.set(p!!.args!![2])
                    } catch (e: Throwable) {
                        rt!!.fail(e)
                    }
                }

                override fun afterHookedMethod(p: MethodHookParam) {
                    if (JavaBoolean.TRUE != p.getObjectExtra("projectionEntered")) return
                    val previous = p.getObjectExtra("previousProjection")
                    if (previous == null) SecureCapture.projection.remove()
                    else SecureCapture.projection.set(previous)
                    FrameworkHooks.runtime!!.guard.endCapture()
                    if (p.hasThrowable()) FrameworkHooks.runtime!!.fail(p.getThrowable()!!)
                }
            },
        )
        val token =
            Reflect.findClass(
                "com.android.server.media.projection.MediaProjectionManagerService\$MediaProjection",
                loader,
            )
        Hooks.hookAllMethods(
            token,
            "applyVirtualDisplayFlags",
            object : HookCallback() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (
                        p.thisObject === SecureCapture.projection.get() &&
                            SecureCapture.enabled(FrameworkHooks.runtime) &&
                            !p.hasThrowable()
                    )
                        p.setResult(p.getResult() as Int or 4)
                }
            },
        )
        Hooks.hookAllMethods(
            token,
            "canProjectSecureVideo",
            object : HookCallback() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (
                        p.thisObject === SecureCapture.projection.get() &&
                            SecureCapture.enabled(FrameworkHooks.runtime) &&
                            !p.hasThrowable()
                    )
                        p.setResult(true)
                }
            },
        )
        for (method in
            Reflect.findClass("com.android.server.display.DisplayManagerService", loader)!!
                .getDeclaredMethods()) if (
            method.compatibleName().contains("createVirtualDisplayInternal")
        )
            Hooks.deoptimize(method)
        for (method in shots!!.getDeclaredMethods()) if (
            method.compatibleName() == "takeScreenshotToTargetWindow"
        )
            Hooks.deoptimize(method)
    }

    @JvmStatic
    fun installRecorder(rt: HookRuntime, loader: ClassLoader?) {
        val controller =
            Reflect.findClass(
                "com.samsung.android.app.smartcapture.screenrecorder.ScreenRecorderController",
                loader,
            )
        Hooks.hookAllMethods(
            controller,
            "checkPreConditions",
            object : HookCallback() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    p.setObjectExtra("previousPreflight", SecureCapture.preflight.get())
                    SecureCapture.preflight.set(
                        SecureCapture.enabled(rt) && rt.options!!.secureRecording
                    )
                }

                override fun afterHookedMethod(p: MethodHookParam) {
                    val previous: Boolean? = p.getObjectExtra("previousPreflight") as Boolean?
                    if (previous == null) SecureCapture.preflight.remove()
                    else SecureCapture.preflight.set(previous)
                }
            },
        )
        // 事前判定用の画像は保存されない。電池、空き容量、通話、同意の確認と録画開始手順は維持する。
        Hooks.hookAllMethods(
            Reflect.findClass(
                "com.samsung.android.app.smartcapture.baseutil.view.CaptureUtils",
                loader,
            ),
            "captureScreen",
            object : HookCallback() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (
                        (JavaBoolean.TRUE != SecureCapture.preflight.get()) ||
                            !SecureCapture.enabled(rt) ||
                            p.hasThrowable()
                    )
                        return
                    if (p.getResult() == null) {
                        val probe = Bitmap.createBitmap(2, 2, Config.ARGB_8888)
                        probe.eraseColor(Color.WHITE)
                        p.setResult(probe)
                    }
                }
            },
        )
    }

    private fun excludeVolumeLayers(param: MethodHookParam, controller: Any, displayId: Int) {
        val args = param.args
        if (args.size < 7 || (args[6] != null && args[6] !is Array<*>)) return
        try {
            // null を取る別のオーバーロードに除外配列を渡さない。
            val layerArrayType = Array<SurfaceControl>::class.java
            if (param.method?.parameterTypes?.getOrNull(6) != layerArrayType) return
            val existing = layerArrayType.cast(args[6])
            val volumeLayers = collectVolumeLayers(controller, displayId)
            val merged = SecureCapturePolicy.mergeExcludeLayers(existing, volumeLayers)
            if (merged !== existing) args[6] = merged
        } catch (error: Throwable) {
            // 機種差などで列挙できない場合は純正の引数で撮影を続け、障害停止にはしない。
            Hooks.log("GalaxyCapture: 音量パネルを除外できませんでした: $error")
        }
    }

    private fun collectVolumeLayers(controller: Any, displayId: Int): List<SurfaceControl> {
        val service = Reflect.getObjectField(controller, "mService") ?: return emptyList()
        val globalLock = Reflect.getObjectField(service, "mGlobalLock") ?: return emptyList()
        val root = Reflect.getObjectField(service, "mRoot") ?: return emptyList()
        val layers = mutableListOf<SurfaceControl>()
        val collect = Consumer<Any> { window ->
            val attrs = Reflect.getObjectField(window, "mAttrs") as? WindowManager.LayoutParams
            if (attrs?.type != SecureCapturePolicy.TYPE_VOLUME_OVERLAY) return@Consumer
            val surface = Reflect.getObjectField(window, "mSurfaceControl") as? SurfaceControl
            if (surface != null && surface.isValid) layers.add(surface)
        }
        // 対象ディスプレイの走査だけをロック内で行い、配列の結合と撮影は解放後に行う。
        synchronized(globalLock) {
            val display = Reflect.callMethod(root, "getDisplayContent", displayId) ?: return emptyList()
            Reflect.callMethod(display, "forAllWindows", collect, true)
        }
        return layers
    }

    private class Shot(
        val controller: Any,
        val allowSecure: Boolean,
        val excludeVolumeBar: Boolean,
        val displayId: Int?,
    ) {
        var policyAllowed = false
    }
}

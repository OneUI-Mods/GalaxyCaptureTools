package net.ryuya_dev.galaxycapture

import android.app.Activity
import android.app.Service
import android.content.Context
import android.media.projection.MediaProjection
import android.media.projection.MediaProjectionManager
import android.os.Bundle
import android.os.CountDownTimer
import android.os.Handler
import android.os.Looper
import android.os.ResultReceiver
import net.ryuya_dev.galaxycapture.hook.HookCallback
import net.ryuya_dev.galaxycapture.hook.HookCallback.MethodHookParam
import net.ryuya_dev.galaxycapture.hook.Hooks
import net.ryuya_dev.galaxycapture.hook.Reflect
import java.io.IOException
import kotlin.concurrent.Volatile
import kotlin.jvm.JvmRecord
import kotlin.jvm.JvmStatic
import kotlin.jvm.Synchronized

object SamsungSelection {
    @Volatile private var target: SamsungSelection.Target? = null
    private var earlyProjection: MediaProjection? = null
    private var earlyOwner: Any? = null
    private var projectionWrapper: Class<*>? = null
    private var pendingRequest: ResultReceiver? = null
    private var approvedOwner: Any? = null

    internal fun canApply(mode: Int, options: Options, allowed: Boolean): Boolean =
        allowed && options.enabled && options.samsungApp &&
            (mode == 2 || (mode == 3 && options.singleWindow))

    internal enum class Start { NATIVE, CANCEL, ACTIVATE, APPROVED }

    internal fun startDecision(custom: Boolean, valid: Boolean, approved: Boolean): Start = when {
        !custom -> Start.NATIVE
        !valid -> Start.CANCEL
        approved -> Start.APPROVED
        else -> Start.ACTIVATE
    }

    @JvmStatic
    fun target(): SamsungSelection.Target? {
        return SamsungSelection.target
    }

    internal fun installSystemUi(
        rt: HookRuntime,
        loader: ClassLoader?,
        previous: Any?,
        registration: SystemUiRegistration,
    ): RightRecordingIndicator? {
        registration.install("screen recorder") { installScreenRecorder(rt, loader) }
        registration.install("recording permission UI") { AospRecordingUi.install(rt, loader) }
        registration.install("recording audio scope") { AudioScope.installAosp(rt, loader) }
        return registration.install("recording indicators") {
            RecordingIndicator.install(rt, loader, previous, registration)
        }
    }

    private fun installScreenRecorder(rt: HookRuntime, loader: ClassLoader?) = Hooks.registerGroup {
        val recorder =
            Reflect.findClass("com.android.systemui.screenrecord.ScreenMediaRecorder", loader)
        methods(
            recorder,
            "start",
            object : HookCallback() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (!rt.options!!.enabled || !rt.options!!.singleWindow) return
                    try {
                        TargetBridge.requireReady(rt)
                    } catch (error: Throwable) {
                        p.setThrowable(IOException("Window recording unavailable", error))
                    }
                }
            },
        )
    }

    @JvmStatic
    fun installRecorder(rt: HookRuntime, loader: ClassLoader?): Boolean {
        if (loader != null) {
            runCatching { SamsungSettingsUi.install(loader) }.onFailure {
                Hooks.log("GalaxyCapture settings hooks unavailable: ${it.javaClass.simpleName}")
            }
        }
        val toolbarControl = GameScreenshotToolbar.install(rt, loader)
        val analysisControl = ScreenshotToolbarAnalysis.install(rt, loader)
        CaptureControls.install(rt, loader)
        RecordingVolume.install(rt, loader)
        SecureCapture.installRecorder(rt, loader)
        val controller =
            Reflect.findClass(
                "com.samsung.android.app.smartcapture.screenrecorder.ScreenRecorderController",
                loader,
            )
        val countdownHooks = Hooks.hookAllMethods(
            controller,
            "startCountDownTimer",
            object : HookCallback() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val owner = p.thisObject ?: return
                    try {
                        start(owner, p)
                    } catch (error: Throwable) {
                        // 汎用コールバックの例外処理で純正の全画面録画に戻らないようにする。
                        p.setResult(null)
                        runCatching { cancel(owner, rt) }
                        runCatching { rt.fail(error) }
                    }
                }

                private fun start(owner: Any, p: MethodHookParam) {
                    val approved = approvedOwner === owner
                    if (!approved && (pendingRequest != null || target != null)) {
                        p.setResult(null)
                        return
                    }
                    val custom = approved || SamsungRecordingUi.hasCustomSelection(owner)
                    val state = SamsungRecordingUi.state(owner)
                    val valid = state != null && !state.selected.isNullOrBlank() &&
                        rt.canApplySelection(state.mode) && (!approved || target != null)
                    when (startDecision(custom, valid, approved)) {
                        Start.NATIVE -> return
                        Start.APPROVED -> {
                            approvedOwner = null
                            return
                        }
                        Start.CANCEL -> {
                            p.setResult(null)
                            cancel(owner, rt)
                            rt.report("Selected target unavailable; select again")
                            return
                        }
                        Start.ACTIVATE -> p.setResult(null)
                    }
                    if (state == null) return
                    val mode = state.mode
                    val selected = state.selected
                    val request = Bundle()
                    request.putString("id", state.selected)
                    request.putBoolean("windows", state.mode == 3)
                    val result =
                        object : ResultReceiver(Handler(Looper.getMainLooper())) {
                            override fun onReceiveResult(code: Int, result: Bundle?) {
                                if (pendingRequest !== this) return
                                pendingRequest = null
                                if (
                                    code != Activity.RESULT_OK ||
                                        result == null ||
                                        SamsungRecordingUi.state(owner) !== state ||
                                        state.mode != mode || state.selected != selected ||
                                        !rt.canApplySelection(mode)
                                ) {
                                    cancel(owner, rt)
                                    rt.report("Selected target unavailable; recording canceled")
                                    return
                                }
                                try {
                                    val binder = result.getBinder("cookie")
                                    val task = result.getInt("task_id", -1)
                                    val uid = result.getInt("uid", -1)
                                    check(!(binder == null || uid < 0)) { "Invalid capture target" }
                                    val cookie =
                                        Reflect.newInstance(
                                            Reflect.findClass(
                                                "android.app.ActivityOptions\$LaunchCookie",
                                                null,
                                            ),
                                            binder,
                                        )
                                    SamsungSelection.target =
                                        SamsungSelection.Target(cookie, task, uid, state.audioOnly, mode)
                                    rt.guard.arm()
                                    approvedOwner = owner
                                    Reflect.callMethod(owner, "startCountDownTimer")
                                    if (target == null) return
                                    rt.report(
                                        "Selected target; countdown started; app audio=" +
                                            state.audioOnly
                                    )
                                } catch (error: Throwable) {
                                    approvedOwner = null
                                    cancel(owner, rt)
                                    rt.fail(error)
                                }
                            }
                        }
                    pendingRequest = result
                    TargetBridge.request(rt, "activate", request, result)
                    Handler(Looper.getMainLooper()).postDelayed({
                        if (pendingRequest === result) result.send(Activity.RESULT_CANCELED, Bundle.EMPTY)
                    }, 5000)
                }

                override fun afterHookedMethod(p: MethodHookParam) {
                    if (
                        p.skip || p.hasThrowable() ||
                            !rt.options!!.enabled ||
                            rt.options!!.countdown ||
                            !rt.guard.allowed()
                    )
                        return
                    try {
                        // 選択待ちや中止時には以前のタイマーを完了させない。
                        val timer: CountDownTimer? =
                            Reflect.getObjectField(p.thisObject!!, "mCountDownTimer")
                                as CountDownTimer?
                        if (timer == null) return
                        timer.cancel()
                        // 純正の完了処理にタイマーの破棄と録画開始を任せる。
                        timer.onFinish()
                    } catch (error: Throwable) {
                        cancel(p.thisObject, rt)
                        rt.fail(error)
                    }
                }
            },
        )
        check(countdownHooks.isNotEmpty())
        SamsungSelection.projectionWrapper =
            Reflect.findClass(
                "com.samsung.android.app.smartcapture.baseutil.sep.SepWrapper\$MediaProjectionManager",
                loader,
            )
        val projectionHooks = Hooks.hookAllMethods(
            SamsungSelection.projectionWrapper!!,
            "semGetMediaProjection",
            object : HookCallback() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    if (SamsungSelection.earlyProjection != null)
                        p.setResult(SamsungSelection.earlyProjection)
                }

                override fun afterHookedMethod(p: MethodHookParam) {
                    val t = SamsungSelection.target
                    if (t == null || p.hasThrowable() || p.getResult() == null) return
                    if (!rt.canApplySelection(t.mode)) {
                        runCatching { Reflect.callMethod(p.getResult()!!, "stop") }
                        p.setThrowable(IllegalStateException("Capture target disabled"))
                        rt.report("Selected target disabled; recording canceled")
                        return
                    }
                    try {
                        val impl = Reflect.callMethod(p.getResult()!!, "getProjection")
                        Reflect.callMethod(impl!!, "setLaunchCookie", t.cookie)
                        Reflect.callMethod(impl!!, "setTaskId", t.taskId)
                    } catch (error: Throwable) {
                        try {
                            Reflect.callMethod(p.getResult()!!, "stop")
                        } catch (ignored: Throwable) {}
                        p.setThrowable(IllegalStateException("Capture target rejected", error))
                        rt.fail(error)
                    }
                }
            },
        )
        check(projectionHooks.isNotEmpty())
        val recorder =
            Reflect.findClass(
                "com.samsung.android.app.smartcapture.screenrecorder.recorder.core.MP4Recorder",
                loader,
            )
        Hooks.hookAllMethods(
            recorder,
            "stopVirtualDisplay",
            object : HookCallback() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    pendingRequest = null
                    SamsungSelection.target = null
                    approvedOwner = null
                    SamsungSelection.earlyProjection = null
                    SamsungSelection.earlyOwner = null
                    rt.guard.finish()
                    if (rt.guard.allowed()) rt.report("Ready; recording ended")
                }
            },
        )
        AudioScope.installSamsung(rt, loader)
        SamsungRecordingUi.install(rt, loader)
        return toolbarControl || analysisControl
    }

    fun ownsRecordingState() =
        pendingRequest != null || approvedOwner != null || target != null || earlyOwner != null || earlyProjection != null

    @JvmStatic
    @Synchronized
    fun audioProjection(owner: Any?): MediaProjection? {
        if (owner === SamsungSelection.earlyOwner && SamsungSelection.earlyProjection != null)
            return SamsungSelection.earlyProjection
        var projection: MediaProjection? =
            Reflect.getObjectField(owner!!, "mMediaProjection") as MediaProjection?
        if (projection == null) {
            val c: Context? = Reflect.getObjectField(owner!!, "mContext") as Context?
            projection =
                Reflect.callStaticMethod(
                    SamsungSelection.projectionWrapper!!,
                    "semGetMediaProjection",
                    c!!.getSystemService<MediaProjectionManager?>(
                        MediaProjectionManager::class.java
                    ),
                    0,
                ) as MediaProjection?
            checkNotNull(projection) { "Audio projection unavailable" }
            Reflect.setObjectField(owner!!, "mMediaProjection", projection)
        }
        SamsungSelection.earlyOwner = owner
        SamsungSelection.earlyProjection = projection
        return projection
    }

    @JvmStatic
    private fun cancel(owner: Any?, rt: HookRuntime) {
        pendingRequest = null
        if (target != null) rt.guard.finish()
        SamsungSelection.target = null
        approvedOwner = null
        try {
            (Reflect.getObjectField(owner!!, "mScreenRecorderService") as Service).stopSelf()
        } catch (ignored: Throwable) {}
    }

    @JvmRecord
    data class Target(val cookie: Any?, val taskId: Int, val uid: Int, val audioOnly: Boolean, val mode: Int) {
        override fun toString(): String =
            "Target[cookie=$cookie, taskId=$taskId, uid=$uid, audioOnly=$audioOnly]"
    }
}

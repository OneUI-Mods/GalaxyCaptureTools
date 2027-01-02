package net.ryuya_dev.galaxycapture

import android.content.res.Configuration
import android.content.res.Resources.NotFoundException
import android.graphics.Rect
import android.os.Build
import android.os.Bundle
import android.os.Handler
import android.os.Looper
import android.view.View
import android.view.View.OnAttachStateChangeListener
import android.view.View.OnClickListener
import android.view.View.OnLayoutChangeListener
import android.view.ViewGroup
import android.view.ViewTreeObserver
import android.view.ViewTreeObserver.OnPreDrawListener
import android.widget.LinearLayout
import dev.ryuya.xposedkit.snapshotPairs
import dev.ryuya.xposedkit.snapshotValues
import net.ryuya_dev.galaxycapture.compat.compatibleDeclaredField
import net.ryuya_dev.galaxycapture.compat.compatibleDeclaredMethod
import net.ryuya_dev.galaxycapture.compat.compatibleName
import net.ryuya_dev.galaxycapture.hook.HookCallback
import net.ryuya_dev.galaxycapture.hook.HookCallback.MethodHookParam
import net.ryuya_dev.galaxycapture.hook.Hooks
import net.ryuya_dev.galaxycapture.hook.Reflect
import java.lang.ref.WeakReference
import java.util.WeakHashMap
import kotlin.jvm.JvmField
import kotlin.jvm.JvmStatic
import kotlin.math.log
import kotlin.math.min

/** ジェスチャーや停止ダイアログを保ったまま純正の録画チップを移す。 */
class RightRecordingIndicator private constructor(runtime: HookRuntime) {
    /** ロック解除前はビューを操作せず、所有者ごとに最新の関連付けだけを弱参照で記録する。 */
    internal class EarlyChips private constructor() {
        private val chips = WeakHashMap<Any, WeakReference<View>>()
        private var handles = emptySet<HookCallback.Unhook>()

        fun take(): Array<Array<WeakReference<*>>> {
            handles.forEach { runCatching { it.unhook() } }
            handles = emptySet()
            return chips.snapshotPairs().map { (owner, view) ->
                arrayOf<WeakReference<*>>(WeakReference(owner), view)
            }.toTypedArray().also { chips.clear() }
        }

        private fun install(loader: ClassLoader) {
            val fragment = Build.VERSION.SDK_INT == 36
            val name = if (fragment) "com.android.systemui.statusbar.phone.fragment.CollapsedStatusBarFragment"
                else "com.android.systemui.statusbar.phone.ongoingcast.SamsungOngoingCastController"
            val type = Class.forName(name, false, loader)
            val bind = if (fragment) type.getDeclaredMethod("onViewCreated", View::class.java, Bundle::class.java)
                else type.getDeclaredMethod("setChipView", View::class.java)
            handles = Hooks.registerHooks { register ->
                register(bind, object : HookCallback() {
                    override fun afterHookedMethod(param: MethodHookParam) {
                        val owner = param.thisObject ?: return
                        if (param.hasThrowable()) return
                        val view = param.args.firstOrNull() as? View
                        if (view == null) chips.remove(owner) else chips[owner] = WeakReference(view)
                    }
                })
                if (fragment) register(type.getDeclaredMethod("onDestroyView"), object : HookCallback() {
                    override fun beforeHookedMethod(param: MethodHookParam) {
                        chips.remove(param.thisObject)
                    }
                })
            }
        }

        companion object {
            fun observe(loader: ClassLoader): EarlyChips? = runCatching {
                EarlyChips().also { it.install(loader) }
            }.onFailure { Hooks.log("GalaxyCapture early chip unavailable: " + it.javaClass.simpleName) }.getOrNull()
        }
    }

    private val rt: HookRuntime
    private val main: Handler = Handler(Looper.getMainLooper())
    private val states: MutableMap<Any?, RightRecordingIndicator.State?> =
        WeakHashMap<Any?, RightRecordingIndicator.State?>()
    private var nativeChip: Class<*>? = null
    private var android16Controller: Class<*>? = null
    private val pendingAttachments = WeakHashMap<View, OnAttachStateChangeListener>()
    private var retired = false
    private var failed: Boolean = false

    init {
        rt = runtime
    }

    @Throws(Exception::class)
    private fun install(loader: ClassLoader?) {
        if (
            HookCompatibility.platform(Build.VERSION.SDK_INT) ==
                HookCompatibility.Platform.ANDROID_17
        ) {
            installAndroid17(loader)
        } else {
            installAndroid16(loader)
        }
    }

    /* Android 16 ではフラグメントの生存期間に合わせて管理する。 */
    @Throws(Exception::class)
    private fun installAndroid16(loader: ClassLoader?) = Hooks.registerGroup {
        val fragment =
            Reflect.findClass(
                "com.android.systemui.statusbar.phone.fragment.CollapsedStatusBarFragment",
                loader,
            )
        val controller =
            Reflect.findClass(
                "com.android.systemui.statusbar.phone.ongoingcast.SamsungOngoingCastController",
                loader,
            )
        nativeChip =
            Reflect.findClass(
                "com.android.systemui.statusbar.phone.TouchInterceptFrameLayout",
                loader,
            )
        check(
            !(!ViewGroup::class.java.isAssignableFrom(nativeChip) ||
                (nativeChip!!.compatibleDeclaredField("customClickListener").getType() !=
                    OnClickListener::class.java) ||
                nativeChip!!.compatibleDeclaredField("touchForwardView").getType() !=
                    View::class.java)
        ) {
            "Native interactive chip contract changed"
        }
        fragment!!.compatibleDeclaredMethod("onViewCreated", View::class.java, Bundle::class.java)
        fragment!!.compatibleDeclaredMethod("onDestroyView")
        controller!!.compatibleDeclaredMethod("updateAll", String::class.java)
        android16Controller = controller
        methods(
            fragment,
            "onViewCreated",
            object : HookCallback() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (failed || p.hasThrowable()) return
                    p.thisObject?.let(::bindAndroid16)
                }
            },
        )
        methods(
            fragment,
            "onDestroyView",
            object : HookCallback() {
                override fun beforeHookedMethod(p: MethodHookParam) {
                    val state = states.remove(p.thisObject)
                    if (state != null) state.destroy()
                }
            },
        )
        methods(
            controller,
            "updateAll",
            object : HookCallback() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (failed || p.hasThrowable()) return
                    for (state in states.snapshotValues()) {
                        if (state != null && state.owner.get() === p.thisObject) state.nativeUpdated()
                    }
                }
            },
        )
        rt.onOptionsChanged(
            Runnable {
                main.post(
                    Runnable {
                        for (state in states.snapshotValues()) {
                            if (retired) return@Runnable
                            if (state == null) continue
                            state.fitRejected = false
                            state.queue()
                        }
                    }
                )
            }
        )
        Hooks.log("GalaxyCapture: native Samsung recording chip relocation ready")
    }

    private fun bindAndroid16(fragment: Any) {
        try {
            val owner = Reflect.getObjectField(fragment, "mOngoingCastController")
            val root: View? =
                Reflect.getObjectField(fragment, "mStatusBar") as View?
            val chip: View? =
                Reflect.getObjectField(fragment, "mOngoingCastChip") as View?
            check(
                !(!android16Controller!!.isInstance(owner) ||
                    !nativeChip!!.isInstance(chip) ||
                    ("samsung_ongoing_cast_chip" !=
                        RightRecordingIndicator.name(chip!!)))
            ) {
                "Recording chip binding changed"
            }
            val id =
                root!!
                    .getResources()
                    .getIdentifier(
                        "status_bar_end_side_content",
                        "id",
                        "com.android.systemui",
                    )
            val end: View? = if (id == 0) null else root!!.findViewById<View?>(id)
            check(
                !((end !is LinearLayout) ||
                    end.getOrientation() != LinearLayout.HORIZONTAL ||
                    (chip!!.getParent() !is LinearLayout))
            ) {
                "Status-bar chip containers changed"
            }
            val prior = states.remove(fragment)
            if (prior != null) prior.destroy()
            val original = chip!!.parent as LinearLayout
            val state = State(root!!, chip, original, end!!, owner)
            states.put(fragment, state)
            state.observe()
            state.queue()
        } catch (error: Throwable) {
            fail(error)
        }
    }

    /* Android 17 ではコントローラーから純正のチップを取得する。 */
    @Throws(Exception::class)
    private fun installAndroid17(loader: ClassLoader?) = Hooks.registerGroup {
        val controller =
            Reflect.findClass(
                "com.android.systemui.statusbar.phone.ongoingcast.SamsungOngoingCastController",
                loader,
            )
        nativeChip =
            Reflect.findClass(
                "com.android.systemui.statusbar.phone.TouchInterceptFrameLayout",
                loader,
            )
        controller!!.compatibleDeclaredMethod("setChipView", View::class.java)
        controller!!.compatibleDeclaredMethod("updateAll", String::class.java)
        check(
            !(!ViewGroup::class.java.isAssignableFrom(nativeChip) ||
                (nativeChip!!.compatibleDeclaredField("customClickListener").getType() !=
                    OnClickListener::class.java) ||
                nativeChip!!.compatibleDeclaredField("touchForwardView").getType() !=
                    View::class.java)
        ) {
            "Android 17 native interactive chip contract changed"
        }
        methods(
            controller,
            "setChipView",
            object : HookCallback() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    if (failed || p.hasThrowable()) return
                    val previous = states.remove(p.thisObject)
                    if (previous != null) previous.destroy()
                    if (p!!.args!![0] !is View) return
                    val chip = p.args[0] as View
                    val owner = p.thisObject
                    observeAndroid17(owner, chip)
                }
            },
        )
        methods(
            controller,
            "updateAll",
            object : HookCallback() {
                override fun afterHookedMethod(p: MethodHookParam) {
                    val state = states.get(p.thisObject)
                    if (!failed && !p.hasThrowable() && state != null) state.nativeUpdated()
                }
            },
        )
        rt.onOptionsChanged(
            Runnable {
                main.post(
                    Runnable {
                        for (state in states.snapshotValues()) {
                            if (retired) return@Runnable
                            if (state == null) continue
                            state.fitRejected = false
                            state.queue()
                        }
                    }
                )
            }
        )
        Hooks.log(
            "GalaxyCapture: Android 17 controller chip binding registered; visual test pending"
        )
    }

    private fun observeAndroid17(owner: Any?, chip: View) {
        if (retired) return
        pendingAttachments.remove(chip)?.let(chip::removeOnAttachStateChangeListener)
        if (chip.isAttachedToWindow) {
            bindAndroid17(owner, chip)
            return
        }
        val listener = object : OnAttachStateChangeListener {
            override fun onViewAttachedToWindow(view: View) {
                pendingAttachments.remove(view)
                view.removeOnAttachStateChangeListener(this)
                bindAndroid17(owner, view)
            }

            override fun onViewDetachedFromWindow(view: View) = Unit
        }
        pendingAttachments[chip] = listener
        chip.addOnAttachStateChangeListener(listener)
    }

    internal fun stateForReload(): Array<Array<WeakReference<*>>> =
        states.snapshotPairs().mapNotNull { (owner, state) ->
            val chip = state?.chip?.get() ?: return@mapNotNull null
            if (owner == null || !chip.isAttachedToWindow) return@mapNotNull null
            arrayOf<WeakReference<*>>(WeakReference(owner), WeakReference(chip))
        }.toTypedArray()

    internal fun canRetire(): Boolean =
        pendingAttachments.isEmpty() && states.snapshotValues().none { it?.moving == true }

    internal fun close() {
        retired = true
        main.removeCallbacksAndMessages(null)
        for ((view, listener) in pendingAttachments.snapshotPairs()) {
            view.removeOnAttachStateChangeListener(listener)
        }
        pendingAttachments.clear()
        states.snapshotValues().forEach { it?.destroy() }
        states.clear()
    }

    private fun reconnect(previous: Any?) {
        for (item in (previous as? Array<*>).orEmpty()) {
            val pair = item as? Array<*> ?: continue
            val owner = (pair.getOrNull(0) as? WeakReference<*>)?.get() ?: continue
            val chip = (pair.getOrNull(1) as? WeakReference<*>)?.get() as? View ?: continue
            if (android16Controller != null) bindAndroid16(owner)
            else observeAndroid17(owner, chip)
        }
    }

    private fun bindAndroid17(owner: Any?, chip: View) {
        if (failed || retired || !chip.isAttachedToWindow()) return
        try {
            if (Reflect.getObjectField(owner!!, "chipView") !== chip) return
            var previous = states.get(owner)
            if (previous != null && previous.chip.get() === chip) {
                previous.queue()
                return
            }
            previous = states.remove(owner)
            if (previous != null) previous.destroy()
            val root = chip.getRootView()
            check(
                !(!nativeChip!!.isInstance(chip) ||
                    "samsung_ongoing_cast_chip" != RightRecordingIndicator.name(chip))
            ) {
                "Android 17 cast chip view changed"
            }
            val id =
                root
                    .getResources()
                    .getIdentifier("status_bar_end_side_content", "id", "com.android.systemui")
            val end: View? = if (id == 0) null else root.findViewById<View?>(id)
            check(
                !((end !is LinearLayout) ||
                    end.getOrientation() != LinearLayout.HORIZONTAL ||
                    (chip.getParent() !is LinearLayout))
            ) {
                "Android 17 chip containers require further validation"
            }
            val original = chip!!.parent as LinearLayout
            val state = State(root!!, chip, original, end!!, owner)
            states.put(owner, state)
            state.observe()
            state.attachment =
                object : OnAttachStateChangeListener {
                    override fun onViewAttachedToWindow(view: View) {}

                    override fun onViewDetachedFromWindow(view: View) {
                        // チップの移動中にも切り離しが通知される。
                        if (state.moving) return
                        val boundOwner = state.owner.get()
                        state.destroy()
                        if (boundOwner != null && states.get(boundOwner) == state)
                            states.remove(boundOwner)
                    }
                }
            chip.addOnAttachStateChangeListener(state.attachment)
            state.queue()
        } catch (error: Throwable) {
            fail(error)
        }
    }

    private fun samsungRecording(controller: Any?): Boolean {
        if (Reflect.getBooleanField(controller!!, "isLinkToWindowing")) return false
        val raw =
            Reflect.callMethod(
                Reflect.getObjectField(controller!!, "castController")!!,
                "getCastDevices",
            )
        check(raw is MutableList<*>) { "Cast device list changed" }
        var recording: Boolean = false
        for (device in raw) {
            if (!Reflect.getBooleanField(device!!, "isCasting")) continue
            val tag = Reflect.getObjectField(device!!, "tag")
            if (
                tag == null ||
                    ("android.media.projection.MediaProjectionInfo" !=
                        tag.javaClass.compatibleName()) ||
                    ("com.samsung.android.app.smartcapture" !=
                        Reflect.callMethod(tag, "getPackageName"))
            )
                return false
            recording = true
        }
        return recording
    }

    private fun fail(error: Throwable) {
        failed = true
        for (state in states.snapshotValues()) state?.restore()
        rt.report("Ready; recordingChip=unavailable: " + error.javaClass.getSimpleName())
        Hooks.log("GalaxyCapture: chip relocation disabled; native controls retained: " + error)
    }

    private inner class State(
        bar: View?,
        view: View,
        start: LinearLayout,
        end: LinearLayout?,
        controller: Any?,
    ) {
        @JvmField val root: WeakReference<View?>
        @JvmField val chip: WeakReference<View?>
        @JvmField val original: WeakReference<LinearLayout?>
        @JvmField val target: WeakReference<LinearLayout?>
        @JvmField val owner: WeakReference<Any?>
        @JvmField val index: Int
        @JvmField val originalParams: android.view.ViewGroup.LayoutParams
        @JvmField val layout: OnLayoutChangeListener
        @JvmField var attachment: OnAttachStateChangeListener? = null
        @JvmField val apply: Runnable = Runnable { this.apply() }
        private val queueOnMain = Runnable { queue() }
        @JvmField val beforeDraw: OnPreDrawListener = OnPreDrawListener { this.beforeDraw() }
        private var preDrawAttached = false
        private var preDrawObserver: ViewTreeObserver? = null
        @JvmField var nativeUpdatePending: Boolean = false
        @JvmField var moved: Boolean = false
        @JvmField var moving: Boolean = false
        @JvmField var fitRejected: Boolean = false
        @JvmField var destroyed: Boolean = false
        @JvmField var pending: Boolean = false
        @JvmField var parentRevision: Int = 0
        @JvmField var diagnostic: String = ""

        init {
            root = WeakReference<View?>(bar)
            chip = WeakReference<View?>(view)
            original = WeakReference<LinearLayout?>(start)
            target = WeakReference<LinearLayout?>(end)
            owner = WeakReference<Any?>(controller)
            index = start.indexOfChild(view)
            originalParams = view.getLayoutParams()
            layout =
                OnLayoutChangeListener {
                    v: View?,
                    l: Int,
                    t: Int,
                    r: Int,
                    b: Int,
                    ol: Int,
                    ot: Int,
                    or: Int,
                    ob: Int ->
                    if (r - l != or - ol || b - t != ob - ot) fitRejected = false
                    val opts = rt.options
                    if (shouldSkipLayoutQueue(moved, failed, opts) { chip.get()?.visibility == View.VISIBLE })
                        return@OnLayoutChangeListener
                    queue()
                }
        }

        fun observe() {
            root.get()?.addOnLayoutChangeListener(layout)
        }

        private fun attachPreDraw() {
            val observer = root.get()?.viewTreeObserver?.takeIf { it.isAlive } ?: return
            if (preDrawAttached && preDrawObserver === observer) return
            detachPreDraw()
            observer.addOnPreDrawListener(beforeDraw)
            preDrawObserver = observer
            preDrawAttached = true
        }

        private fun detachPreDraw() {
            if (!preDrawAttached) return
            // 切り離し後は登録先を、接続時に監視先が統合された場合は現在の監視先を使う。
            val observer = preDrawObserver?.takeIf { it.isAlive } ?: root.get()?.viewTreeObserver
            preDrawObserver = null
            preDrawAttached = false
            observer?.takeIf { it.isAlive }?.removeOnPreDrawListener(beforeDraw)
        }

        fun queue() {
            if (destroyed) return
            // 純正の更新が別スレッドから届いた場合も、ビューの操作はメインに限定する。
            if (Looper.myLooper() != main.looper) {
                main.post(queueOnMain)
                return
            }
            main.removeCallbacks(apply)
            pending = true
            attachPreDraw()
            if (!main.post(apply)) {
                pending = false
                detachPreDraw()
            }
        }

        fun nativeUpdated() {
            // 純正のクリック処理と表示状態が確定した直後、初回描画の前に移す。
            if (Looper.myLooper() == main.looper) {
                if (pending) main.removeCallbacks(apply)
                apply(fromNativeUpdate = true)
            } else {
                synchronized(this) {
                    if (destroyed || nativeUpdatePending) return
                    nativeUpdatePending = true
                    queue()
                }
            }
        }

        fun beforeDraw(): Boolean {
            if (destroyed || !pending) {
                detachPreDraw()
                return true
            }
            val revision: Int = parentRevision
            main.removeCallbacks(apply)
            apply()
            if (!pending) detachPreDraw()
            val bar = root.get()
            // 配置中に移動した場合は新しい親の計測を待ち、移動前の位置で描画しない。
            return parentRevision == revision || bar == null || !bar.isLayoutRequested()
        }

        fun apply(fromNativeUpdate: Boolean = false) {
            pending = false
            detachPreDraw()
            val evaluateNative = synchronized(this) {
                val evaluate = fromNativeUpdate || nativeUpdatePending
                if (nativeUpdatePending) main.removeCallbacks(queueOnMain)
                nativeUpdatePending = false
                evaluate
            }
            if (moving || destroyed) return
            try {
                val bar = root.get()
                val view = chip.get()
                val start = original.get()
                val end = target.get()
                val controller = owner.get()
                val opts = rt.options
                val on: Boolean =
                    !failed &&
                        opts?.enabled == true &&
                        rt.guard.allowed() &&
                        opts.recordingIconRight &&
                        !fitRejected
                if (
                    !on ||
                        bar == null ||
                        view == null ||
                        start == null ||
                        end == null ||
                        controller == null ||
                        !bar.isAttachedToWindow() ||
                        bar.getDisplay() == null ||
                        bar.getDisplay().getDisplayId() != 0 ||
                        (bar.getResources().getConfiguration().orientation !=
                            Configuration.ORIENTATION_PORTRAIT) ||
                        view.getRootView() !== end.getRootView() ||
                        !shouldEvaluateSamsungRecording(moved, evaluateNative, view.visibility == View.VISIBLE) ||
                        !samsungRecording(controller)
                ) {
                    restore()
                    report(if (fitRejected) "left-space-limited" else "left")
                    return
                }
                if (
                    Reflect.getObjectField(controller, "chipView") !== view ||
                        Reflect.getObjectField(view, "customClickListener") == null
                ) {
                    restore()
                    report("waiting-native-click")
                    return
                }
                if (!moved) {
                    check(
                        !(view.getParent() !== start ||
                            originalParams !is android.widget.LinearLayout.LayoutParams)
                    ) {
                        "Chip parent changed"
                    }
                    val next = android.widget.LinearLayout.LayoutParams(originalParams)
                    next.width = android.view.ViewGroup.LayoutParams.WRAP_CONTENT
                    next.weight = 0f
                    moving = true
                    start.removeView(view)
                    try {
                        end.addView(view, 0, next)
                        moved = true
                        parentRevision++
                    } catch (error: Throwable) {
                        start.addView(view, min(index, start.getChildCount()), originalParams)
                        throw error
                    } finally {
                        moving = false
                    }
                    // 同じビューを使い、クリック処理や時計、ダイアログを保持する。
                    queue()
                    report("right; nativeView=true; nativeClick=true")
                } else if (
                    view.getParent() === end &&
                        view.getVisibility() == View.VISIBLE &&
                        view.getWidth() > 0
                ) {
                    val visible = Rect()
                    if (
                        view.isShown() &&
                            (!view.getGlobalVisibleRect(visible) ||
                                visible.width() < view.getWidth() ||
                                visible.height() < view.getHeight())
                    ) {
                        fitRejected = true
                        restore()
                        report("left-space-limited")
                    }
                }
            } catch (error: Throwable) {
                fail(error)
            }
        }

        fun report(value: String) {
            if (value == diagnostic) return
            diagnostic = value
            rt.report("Ready; recordingChip=" + value)
            Hooks.log("GalaxyCapture: recordingChip=" + value)
        }

        fun restore() {
            val view = chip.get()
            val start = original.get()
            val end = target.get()
            if (!moved || moving || view == null || start == null) return
            moving = true
            try {
                if (view.getParent() === end) {
                    end.removeView(view)
                    start.addView(view, min(index, start.getChildCount()), originalParams)
                    parentRevision++
                }
                moved = false
            } catch (error: Throwable) {
                // 復元中に外部から配置が変更されても操作用のビューを残す。
                if (view.getParent() == null && end != null) {
                    try {
                        end.addView(view)
                    } catch (ignored: Throwable) {}
                }
                Hooks.log("GalaxyCapture: native chip restoration failed: " + error)
            } finally {
                moving = false
            }
        }

        fun destroy() {
            synchronized(this) {
                destroyed = true
                nativeUpdatePending = false
                main.removeCallbacks(queueOnMain)
            }
            pending = false
            main.removeCallbacks(apply)
            detachPreDraw()
            val bar = root.get()
            if (bar != null) {
                bar.removeOnLayoutChangeListener(layout)
                bar.viewTreeObserver.takeIf { it.isAlive }?.removeOnPreDrawListener(beforeDraw)
            }
            val view = chip.get()
            if (view != null && attachment != null)
                view.removeOnAttachStateChangeListener(attachment)
            restore()
        }
    }

    companion object {
        internal inline fun shouldSkipLayoutQueue(
            moved: Boolean,
            failed: Boolean,
            options: Options?,
            chipVisible: () -> Boolean,
        ): Boolean =
            !moved && (failed || options?.enabled != true || !options.recordingIconRight || !chipVisible())

        internal fun shouldEvaluateSamsungRecording(moved: Boolean, evaluateNative: Boolean, chipVisible: Boolean) =
            moved || evaluateNative || chipVisible

        internal fun install(rt: HookRuntime, loader: ClassLoader?, previous: Any?): RightRecordingIndicator? {
            val bridge = RightRecordingIndicator(rt)
            try {
                bridge.install(loader)
                bridge.reconnect(previous)
            } catch (error: Throwable) {
                if (error !is Exception && error !is LinkageError) throw error
                bridge.fail(error)
            }
            if (bridge.failed) {
                bridge.close()
                return null
            }
            return bridge
        }

        @JvmStatic
        private fun name(view: View): String? {
            val rawId = view.getId()
            // 未設定ID（View.NO_ID=0xffffffff）や動的IDのJNIログ出力・NotFoundException多発を防ぐ。
            if (rawId == View.NO_ID || (rawId ushr 24) == 0 || (rawId ushr 24) == 0xff) return null
            try {
                return view.getResources().getResourceEntryName(rawId)
            } catch (ignored: NotFoundException) {
                return ""
            }
        }
    }
}

package net.ryuya_dev.galaxycapture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.Looper
import android.os.UserManager
import net.ryuya_dev.galaxycapture.compat.DexSymbols
import net.ryuya_dev.galaxycapture.hook.Hooks
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.Volatile
import kotlin.concurrent.withLock
import kotlin.jvm.JvmField
import kotlin.math.min

/** 最後に投入した状態と同じ通知を、通信の完了を待たずにまとめる。 */
internal class ReportDeduplicator {
    private var hasValue = false
    private var lastValue: String? = null

    // 強制通知で状態が上書きされた場合や通信失敗時は、録画条件が同じでも再送する。
    @Volatile var generation = 0L
        private set

    @Synchronized fun shouldSend(value: String?, force: Boolean): Boolean {
        if (!force && hasValue && value == lastValue) return false
        hasValue = true
        lastValue = value
        if (force) generation++
        return true
    }

    @Synchronized fun resetIfMatches(value: String?) {
        if (!hasValue || lastValue != value) return
        hasValue = false
        lastValue = null
        generation++
    }
}

internal interface WorkerTimer {
    fun postDelayed(task: Runnable, token: Any, delayMillis: Long): Boolean
    fun removeCallbacks(task: Runnable, token: Any)
    fun removeCallbacksAndMessages(token: Any)
}

private object MainWorkerTimer : WorkerTimer {
    private val handler = Handler(Looper.getMainLooper())

    override fun postDelayed(task: Runnable, token: Any, delayMillis: Long) =
        handler.postDelayed(task, token, delayMillis)

    override fun removeCallbacks(task: Runnable, token: Any) = handler.removeCallbacks(task, token)

    override fun removeCallbacksAndMessages(token: Any) = handler.removeCallbacksAndMessages(token)
}

/** メインスレッドは遅延通知にだけ使い、処理本体と退役時の状態保存を排他する。 */
class IdleSerialWorker internal constructor(
    private val tasks: ReentrantLock,
    private val retired: () -> Boolean,
    private val timer: WorkerTimer = MainWorkerTimer,
    private val createExecutor: () -> ThreadPoolExecutor = {
        BackgroundExecutors.serial("GalaxyCaptureConfig", daemon = true, idleMillis = 30_000L)
    },
) {
    private val stateLock = Any()
    private val timerToken = Any()
    private val delayed = ArrayList<Delayed>()
    private val queued = ArrayList<Work>()
    private var executor: ThreadPoolExecutor? = null
    private var closed = false

    private inner class Delayed(val task: Runnable) : Runnable {
        override fun run() {
            synchronized(stateLock) {
                // タイマーの取り消しとワーカーへの引き渡しの間に隙間を作らない。
                if (delayed.remove(this)) post(task)
            }
        }
    }

    private inner class Work(val task: Runnable) : Runnable {
        override fun run() {
            // キューから取り出された後も、保存用ロックを取得するまでは取り消せる。
            tasks.withLock {
                val ready = synchronized(stateLock) { queued.remove(this) && !closed && !retired() }
                if (ready) task.run()
            }
        }
    }

    fun post(task: Runnable): Boolean = synchronized(stateLock) {
        if (closed || retired()) return false
        val pool = executor ?: createExecutor().also { executor = it }
        val work = Work(task)
        queued.add(work)
        try {
            pool.execute(work)
            true
        } catch (_: RejectedExecutionException) {
            queued.remove(work)
            false
        }
    }

    fun postDelayed(task: Runnable, delayMillis: Long): Boolean = synchronized(stateLock) {
        if (closed || retired()) return false
        val callback = Delayed(task)
        delayed.add(callback)
        if (timer.postDelayed(callback, timerToken, delayMillis)) return true
        delayed.remove(callback)
        false
    }

    fun removeCallbacks(task: Runnable) {
        synchronized(stateLock) {
            delayed.removeAll {
                if (it.task !== task) return@removeAll false
                timer.removeCallbacks(it, timerToken)
                true
            }
            queued.removeAll {
                if (it.task !== task) return@removeAll false
                executor?.remove(it)
                true
            }
        }
    }

    fun removeCallbacksAndMessages(token: Any?) {
        synchronized(stateLock) {
            if (token != null && token !== timerToken) return
            timer.removeCallbacksAndMessages(timerToken)
            delayed.clear()
            queued.clear()
            executor?.shutdownNow()
            executor = null
        }
    }

    fun shutdown() {
        synchronized(stateLock) {
            if (closed) return
            closed = true
            removeCallbacksAndMessages(null)
        }
    }
}

/** 設定取得中の障害停止を優先し、古い応答で設定が戻るのを防ぐ。 */
internal class RuntimeUpdates {
    private var generation = 0L

    @Synchronized fun begin(): Long = ++generation

    @Synchronized fun apply(ticket: Long, action: () -> Unit): Boolean {
        if (ticket != generation) return false
        action()
        return true
    }

    @Synchronized fun invalidate(action: () -> Unit) {
        generation++
        action()
    }
}

class HookRuntime(c: Context, host: String?, configureSymbols: Boolean = true) {
    @JvmField val context: Context
    @JvmField val guard: HostGuard
    private val hostName: String = requireNotNull(host)
    @JvmField @Volatile var options: Options? = Options.OFF
    @JvmField @Volatile var frameworkReady: Boolean = false
    private val optionListeners: MutableList<Runnable?> = CopyOnWriteArrayList<Runnable?>()

    fun onOptionsChanged(listener: Runnable?) {
        optionListeners.add(listener)
    }

    private fun notifyOptions() {
        for (listener in optionListeners) {
            try {
                listener!!.run()
            } catch (error: Throwable) {
                Hooks.log("GalaxyCapture option listener: " + error)
            }
        }
    }

    private val updates = RuntimeUpdates()
    private val deduplicator = ReportDeduplicator()
    internal val reportGeneration: Long get() = deduplicator.generation
    private var lastResetEpoch = 0L
    private var configRetries: Int = 0
    private val configRetry = Runnable { reload() }
    private val resetConfigRetry = Runnable {
        configRetries = 0
        reload()
    }

    internal fun canApplySelection(mode: Int): Boolean {
        val current = options ?: return false
        return !retired && SamsungSelection.canApply(mode, current, guard.allowed())
    }

    private val tasks = ReentrantLock()
    private val receivers = ArrayList<BroadcastReceiver>()
    private val retireActions = ArrayList<() -> Unit>()
    @Volatile private var retired = false
    @JvmField val worker = IdleSerialWorker(tasks, { retired })

    internal fun tryRetireStandby(save: () -> Unit): Boolean {
        if (!tryPauseWorker {
                save()
                true
            }) return false
        closeRetiredWorker()
        return true
    }

    internal fun tryPauseWorker(save: () -> Boolean): Boolean {
        if (!tasks.tryLock()) return false
        try {
            if (!save()) return false
            retired = true
            return true
        } finally {
            tasks.unlock()
        }
    }

    /** 初期化の途中で失敗した場合も、登録できたものを必ず解放する。 */
    internal fun abortInitialization() {
        retired = true
        updates.invalidate {
            options = Options.OFF
            frameworkReady = false
        }
        tasks.withLock { closeRetiredWorker() }
    }

    internal fun closeRetiredWorker() {
        worker.shutdown()
        for (action in retireActions.asReversed()) {
            runCatching(action).onFailure { Hooks.log("GalaxyCapture standby cleanup: ${it.javaClass.simpleName}") }
        }
        retireActions.clear()
        for (receiver in receivers) {
            runCatching { context.unregisterReceiver(receiver) }
                .onFailure { Hooks.log("GalaxyCapture receiver cleanup: ${it.javaClass.simpleName}") }
        }
        receivers.clear()
        optionListeners.clear()
    }

    internal fun ownStandby(onRetire: () -> Unit) {
        retireActions.add(onRetire)
    }

    internal fun ownReceiver(receiver: BroadcastReceiver) {
        receivers.add(receiver)
    }

    init {
        context = c
        if (configureSymbols) DexSymbols.configure(c)
        guard = HostGuard(c, hostName)
        fun register(action: String, permission: String?, flags: Int) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    if (retired) return
                    worker.removeCallbacks(configRetry)
                    worker.removeCallbacks(resetConfigRetry)
                    worker.post(resetConfigRetry)
                }
            }
            c.registerReceiver(receiver, IntentFilter(action), permission, null, flags)
            ownReceiver(receiver)
        }
        try {
            register(CONFIG_CHANGED, ConfigProvider.PERMISSION, Context.RECEIVER_EXPORTED)
            register(Intent.ACTION_USER_UNLOCKED, null, Context.RECEIVER_NOT_EXPORTED)
            check(worker.post(configRetry))
        } catch (error: Throwable) {
            abortInitialization()
            throw error
        }
    }

    private fun reload() {
        val ticket = updates.begin()
        worker.removeCallbacks(configRetry)
        try {
            if (context.getSystemService(UserManager::class.java)?.isUserUnlocked != true) {
                updates.apply(ticket) {
                    options = Options.OFF
                    frameworkReady = false
                }
                return
            }
            // 設定取得の通信中はフック側の障害停止を待たせない。
            val config = checkNotNull(context.contentResolver.call(ConfigProvider.URI!!, "config", null, null))
            val next = Options.from(config)
            val epoch = config.getLong(CrashGuard.RESET_EPOCH)
            if (epoch > lastResetEpoch) {
                CrashGuard.syncResetEpoch(context, hostName == "framework", epoch)
                lastResetEpoch = epoch
            }
            updates.apply(ticket) {
                if (retired) return@apply
                configRetries = 0
                guard.reset(config.getString("reset", ""))
                val allowed = guard.allowed()
                frameworkReady = allowed && config.getBoolean("framework_ready", false)
                options = if (allowed) next else Options.OFF
                report(if (allowed) "Ready; " + options else "Stopped by crash protection", force = true)
            }
        } catch (error: Throwable) {
            updates.apply(ticket) {
                if (retired) return@apply
                options = Options.OFF
                frameworkReady = false
                report("Waiting for settings")
                // ソフトリブート直後はプロバイダーがまだ準備できていない場合がある。
                if (configRetries < 7) worker.postDelayed(configRetry, min(30000L, 1000L shl configRetries++))
            }
        } finally {
            if (!retired) notifyOptions()
        }
    }

    // 複数スレッドから通知されても、重複判定とワーカーへの投入の順序を揃える。
    @Synchronized
    @JvmOverloads
    fun report(value: String?, force: Boolean = false) {
        if (!deduplicator.shouldSend(value, force)) return
        val posted = worker.post {
            try {
                val extras = android.os.Bundle().apply { putString("host", hostName) }
                context.contentResolver.call(ConfigProvider.URI!!, "status", value, extras)
            } catch (_: Throwable) {
                deduplicator.resetIfMatches(value)
            }
        }
        if (!posted) deduplicator.resetIfMatches(value)
    }

    fun fail(error: Throwable) {
        updates.invalidate {
            options = Options.OFF
            frameworkReady = false
            guard.fail()
        }
        notifyOptions()
        Hooks.log("GalaxyCapture: stopped: " + error)
        report("Stopped after hook error: " + error.javaClass.getSimpleName(), force = true)
    }

    companion object {
        const val CONFIG_CHANGED: String = "net.ryuya_dev.galaxycapture.CONFIG_CHANGED"
    }
}

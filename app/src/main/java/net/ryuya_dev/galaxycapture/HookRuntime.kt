package net.ryuya_dev.galaxycapture

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Handler
import android.os.HandlerThread
import android.os.Message
import java.util.concurrent.locks.ReentrantLock
import kotlin.concurrent.withLock
import android.os.UserManager
import net.ryuya_dev.galaxycapture.compat.DexSymbols
import net.ryuya_dev.galaxycapture.hook.Hooks
import java.util.concurrent.CopyOnWriteArrayList
import kotlin.concurrent.Volatile
import kotlin.jvm.JvmField
import kotlin.math.min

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
    @JvmField val worker: Handler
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
    private var lastResetEpoch = 0L
    private var configRetries: Int = 0
    private val configRetry = Runnable { reload() }

    internal fun canApplySelection(mode: Int): Boolean {
        val current = options ?: return false
        return !retired && SamsungSelection.canApply(mode, current, guard.allowed())
    }

    private val thread = HandlerThread("GalaxyCaptureConfig")
    private val tasks = ReentrantLock()
    private val receivers = ArrayList<BroadcastReceiver>()
    private val retireActions = ArrayList<() -> Unit>()
    @Volatile private var retired = false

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
        worker.removeCallbacksAndMessages(null)
        thread.quit()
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
        thread.start()
        try {
            worker = object : Handler(thread.looper) {
                override fun dispatchMessage(message: Message) {
                    tasks.withLock {
                        if (!retired) super.dispatchMessage(message)
                    }
                }
            }
        } catch (error: Throwable) {
            thread.quit()
            throw error
        }
        fun register(action: String, permission: String?, flags: Int) {
            val receiver = object : BroadcastReceiver() {
                override fun onReceive(c: Context?, i: Intent?) {
                    if (retired) return
                    configRetries = 0
                    worker.removeCallbacks(configRetry)
                    worker.post(configRetry)
                }
            }
            c.registerReceiver(receiver, IntentFilter(action), permission, worker, flags)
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
                report(if (allowed) "Ready; " + options else "Stopped by crash protection")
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

    fun report(value: String?) {
        worker.post(
            Runnable {
                try {
                    val extras = android.os.Bundle().apply { putString("host", hostName) }
                    context.getContentResolver().call(ConfigProvider.URI!!, "status", value, extras)
                } catch (ignored: Throwable) {}
            },
        )
    }

    fun fail(error: Throwable) {
        updates.invalidate {
            options = Options.OFF
            frameworkReady = false
            guard.fail()
        }
        notifyOptions()
        Hooks.log("GalaxyCapture: stopped: " + error)
        report("Stopped after hook error: " + error.javaClass.getSimpleName())
    }

    companion object {
        const val CONFIG_CHANGED: String = "net.ryuya_dev.galaxycapture.CONFIG_CHANGED"
    }
}

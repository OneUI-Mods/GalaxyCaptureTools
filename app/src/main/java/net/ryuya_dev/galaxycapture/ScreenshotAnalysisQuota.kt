package net.ryuya_dev.galaxycapture

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.os.Process
import android.os.UserHandle
import android.util.Log
import dev.ryuya.xposedkit.HotReloadGate
import net.ryuya_dev.galaxycapture.hook.HookCallback
import net.ryuya_dev.galaxycapture.hook.Hooks
import net.ryuya_dev.galaxycapture.hook.Reflect
import java.io.File
import java.util.concurrent.CompletableFuture
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

internal object ScreenshotAnalysisQuota {
    private const val TAG = "CaptureAnalysisQuota"
    private const val CAPTURE = "com.samsung.android.app.smartcapture"
    const val WORKER_PROCESS = "$CAPTURE:ondemandscreenshotworker"
    const val REQUEST = "apply_screenshot_analysis_quota"
    private const val FLAG_NAME = "screenshot-analysis-quota-enabled"
    private const val RECOVERY_MARKER = "screenshot-analysis-quota-recovery-v1"
    // 起動やグループ変更直後の高速監視を終えるとこの間隔に移り、安定が続けば倍にする。
    private const val STABLE_POLL_SECONDS = "0.5"
    private const val SCRIPT = "screenshot-analysis-quota.sh"
    private val workers = mutableMapOf<Int, java.lang.Process>()
    private val reloadGate = HotReloadGate()

    fun tryRetireHook(save: () -> Unit): Boolean = reloadGate.tryRetire(save)

    fun installWorkerHook(context: Context, loader: ClassLoader?): Boolean {
        try {
            val type = Reflect.findClass("$CAPTURE.solution.scheduling.OnDemandScreenshotWorker", loader)
            val method = type.getDeclaredMethod("startRemoteWork")
            if (method.returnType.name != "com.google.common.util.concurrent.ListenableFuture") return false
            reloadGate.track()
            Hooks.hook(method, object : HookCallback() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    reloadGate.runOrBypass(bypass = {}) {
                        runCatching {
                            context.contentResolver.call(ConfigProvider.URI!!, REQUEST, null, null)
                        }.onFailure { Hooks.log("GalaxyCapture analysis quota: ${it.javaClass.simpleName}") }
                    }
                }
            })
            return true
        } catch (error: Throwable) {
            Hooks.log("GalaxyCapture analysis quota unavailable: ${error.javaClass.simpleName}")
            return false
        }
    }

    private fun enabled(context: Context): Boolean {
        val preferences = context.getSharedPreferences("config", Context.MODE_PRIVATE)
        return preferences.getBoolean("enabled", false) &&
            preferences.getBoolean(CaptureSettings.SCREENSHOT_ANALYSIS_CPU_LIMIT.key, false)
    }

    fun syncEnabled(context: Context) {
        runCatching {
            val flag = File(context.filesDir, FLAG_NAME)
            if (enabled(context)) flag.createNewFile() else flag.delete()
        }.onFailure { Log.w(TAG, "Could not update the quota setting", it) }
    }

    fun needsLegacyRecovery(context: Context): Boolean =
        context.getSharedPreferences("config", Context.MODE_PRIVATE)
            .contains(CaptureSettings.SCREENSHOT_ANALYSIS_CPU_LIMIT.key) &&
            !File(context.filesDir, RECOVERY_MARKER).exists()

    fun recoverLegacyReaders(context: Context) {
        var root: java.lang.Process? = null
        try {
            val capture = context.packageManager.getApplicationInfo(CAPTURE, PackageManager.ApplicationInfoFlags.of(0))
            if (capture.flags and ApplicationInfo.FLAG_SYSTEM == 0) return
            val flag = File(context.filesDir, FLAG_NAME)
            val process = ProcessBuilder(
                "su", "-c", "timeout -s KILL 5 sh -s -- --recover-legacy ${capture.uid} ${quote(flag)}",
            ).redirectErrorStream(true).start()
            root = process
            context.assets.open(SCRIPT).use { source -> process.outputStream.use { source.copyTo(it) } }
            if (!process.waitFor(7, TimeUnit.SECONDS) || process.exitValue() != 0) {
                Log.w(TAG, "Legacy screenshot analysis recovery did not finish")
                return
            }
            val recovered = process.inputStream.bufferedReader().useLines { lines ->
                lines.count { it.toIntOrNull() != null }
            }
            File(context.filesDir, RECOVERY_MARKER).createNewFile()
            Log.i(TAG, "Recovered $recovered legacy screenshot analysis readers")
        } catch (error: Exception) {
            Log.w(TAG, "Could not recover legacy screenshot analysis readers", error)
        } finally {
            if (root?.isAlive == true) root.destroy()
        }
    }

    private fun quote(file: File): String = "'" + file.absolutePath.replace("'", "'\"'\"'") + "'"

    fun requestRoot() {
        Thread({
            try {
                val check = ProcessBuilder("su", "-c", "id -u").start()
                if (!check.waitFor(10, TimeUnit.SECONDS)) {
                    check.destroy()
                } else if (check.exitValue() != 0 || check.inputStream.bufferedReader().use { it.readLine() } != "0") {
                    Log.i(TAG, "Root access is unavailable")
                }
            } catch (_: Exception) {
                Log.i(TAG, "Root access is unavailable")
            }
        }, "CaptureQuotaRoot").start()
    }

    private fun stopProcess(process: java.lang.Process) {
        runCatching { process.destroyForcibly() }
        runCatching { process.inputStream.close() }
    }

    /** 適用の通知だけを待ち、通知後も出力が終わるまでパイプを読み続ける。 */
    internal fun awaitReadyAndDrain(process: java.lang.Process, timeoutMs: Long = 900L): Boolean {
        val output = try {
            process.inputStream.bufferedReader()
        } catch (_: Exception) {
            stopProcess(process)
            return false
        }
        val ready = CompletableFuture<Boolean>()
        val drain = thread(start = false, isDaemon = true, name = "CaptureQuotaOutput") {
            try {
                output.use { reader ->
                    while (true) {
                        val line = reader.readLine() ?: break
                        if (line.startsWith("READY ")) ready.complete(true)
                    }
                }
            } catch (_: Exception) {
                // タイムアウトによる切断も含め、通知前の読み取り失敗は下で待機側に伝える。
            } finally {
                ready.complete(false)
            }
        }
        try {
            drain.start()
            if (ready.get(timeoutMs, TimeUnit.MILLISECONDS)) return true
        } catch (_: InterruptedException) {
            Thread.currentThread().interrupt()
        } catch (_: Exception) {
            // 期限切れや待機失敗でも、通知前の終了と同じ後始末を行う。
        }
        // readLine が保持するロックを待たずに済むよう、先に読み取りを中断し元のパイプを閉じる。
        runCatching { drain.interrupt() }
        stopProcess(process)
        runCatching { output.close() }
        return false
    }

    @Synchronized
    fun applyToCaller(context: Context, uid: Int, pid: Int): Boolean {
        if (pid <= 0 || UserHandle.getUserHandleForUid(uid) != Process.myUserHandle()) return false
        val target = try {
            context.packageManager.getApplicationInfo(CAPTURE, PackageManager.ApplicationInfoFlags.of(0))
        } catch (_: PackageManager.NameNotFoundException) {
            return false
        }
        if (target.uid != uid || target.flags and ApplicationInfo.FLAG_SYSTEM == 0 || !enabled(context)) return false
        workers.entries.removeAll { !it.value.isAlive }
        if (workers.containsKey(pid)) return true
        val flag = File(context.filesDir, FLAG_NAME)
        var root: java.lang.Process? = null
        try {
            flag.createNewFile()
            val process = ProcessBuilder("su", "-c", "sh -s -- $pid $uid ${quote(flag)} $STABLE_POLL_SECONDS")
                .redirectErrorStream(true).start()
            root = process
            context.assets.open(SCRIPT).use { source -> process.outputStream.use { source.copyTo(it) } }
            if (!awaitReadyAndDrain(process)) return false
            workers[pid] = process
            Log.i(TAG, "Applied 10% CPU quota to the screenshot analysis worker")
            return true
        } catch (error: Exception) {
            root?.let(::stopProcess)
            Log.w(TAG, "Could not apply the screenshot analysis CPU quota", error)
            return false
        }
    }
}

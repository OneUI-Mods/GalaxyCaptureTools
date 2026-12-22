package net.ryuya_dev.galaxycapture

import android.app.Application
import android.content.Context
import android.os.Build
import dev.ryuya.xposedkit.AppCrashGuard
import dev.ryuya.xposedkit.CrashGuardPolicy
import dev.ryuya.xposedkit.SystemServerCrashGuard
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService
import java.util.concurrent.TimeUnit

/** フック登録時の起動失敗を記録する。録画・撮影中の保護は引き続き [HostGuard] が担当する。 */
internal object CrashGuard {
    const val DEFAULT_SYSTEM_PATH = "/data/system/galaxycapture_system_guard.properties"
    private const val LOG_TAG = "GalaxyCapture"
    private val systemGuard = SystemServerCrashGuard(DEFAULT_SYSTEM_PATH, LOG_TAG)
    private val appGuards = ConcurrentHashMap<String, AppCrashGuard>()
    private var healthyExecutor: ScheduledExecutorService? = null

    fun appFileName(processName: String) =
        "galaxycapture_crash_guard_${HostGuard.sanitizeProcessName(processName)}.properties"

    private fun appGuard(fileName: String) =
        appGuards.computeIfAbsent(fileName) { AppCrashGuard(it, LOG_TAG) }

    fun beginAppAttempt(
        context: Context,
        processName: String = Application.getProcessName(),
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        resetEpoch: Long = 0L,
    ): Boolean = appGuard(appFileName(processName)).beginAttempt(context, moduleVersion, resetEpoch)

    fun markAppHealthy(
        context: Context,
        processName: String = Application.getProcessName(),
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        resetEpoch: Long = 0L,
    ) = appGuard(appFileName(processName)).markHealthy(context, moduleVersion, resetEpoch)

    internal fun beginAppAttempt(
        file: File,
        moduleVersion: Int,
        hostSignature: String,
        resetEpoch: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
    ): Boolean = appGuard(file.name).beginAttempt(file, moduleVersion, hostSignature, resetEpoch, nowMs)

    internal fun markAppHealthy(
        file: File,
        moduleVersion: Int,
        hostSignature: String,
        resetEpoch: Long = 0L,
    ) = appGuard(file.name).markHealthy(file, moduleVersion, hostSignature, resetEpoch)

    fun beginSystemServerAttempt(
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        fingerprint: String = Build.FINGERPRINT.orEmpty(),
        resetEpoch: Long = 0L,
        nowMs: Long = System.currentTimeMillis(),
        file: File = File(DEFAULT_SYSTEM_PATH),
    ): Boolean = systemGuard.beginAttempt(moduleVersion, fingerprint, resetEpoch, nowMs, file)

    fun markSystemServerHealthy(
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        fingerprint: String = Build.FINGERPRINT.orEmpty(),
        resetEpoch: Long = 0L,
        file: File = File(DEFAULT_SYSTEM_PATH),
    ) = systemGuard.markHealthy(moduleVersion, fingerprint, resetEpoch, file)

    @Synchronized
    fun scheduleSystemServerHealthy(delayMs: Long = CrashGuardPolicy.DEFAULT_SYSTEM_HEALTHY_DELAY_MS) {
        cancelPendingSystemServerHealthy()
        val executor = Executors.newSingleThreadScheduledExecutor { task ->
            Thread(task, "GalaxyCapture-healthy").apply { isDaemon = true }
        }
        healthyExecutor = executor
        executor.schedule({
            synchronized(this) {
                // 退避や再予約と実行開始が重なっても、古い予約では状態を書き換えない。
                if (healthyExecutor === executor) {
                    healthyExecutor = null
                    executor.shutdown()
                    markSystemServerHealthy()
                }
            }
        }, delayMs, TimeUnit.MILLISECONDS)
    }

    @Synchronized
    fun cancelPendingSystemServerHealthy() {
        healthyExecutor?.shutdownNow()
        healthyExecutor = null
    }
}

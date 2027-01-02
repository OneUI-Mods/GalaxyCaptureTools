package net.ryuya_dev.galaxycapture

import android.app.Application
import android.content.Context
import android.os.Build
import dev.ryuya.xposedkit.AppCrashGuard
import dev.ryuya.xposedkit.CancelHandle
import dev.ryuya.xposedkit.CrashGuardPolicy
import dev.ryuya.xposedkit.SystemServerCrashGuard
import java.io.File
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executors
import java.util.concurrent.ScheduledExecutorService

/** フック登録時の起動失敗を記録する。録画・撮影中の保護は引き続き [HostGuard] が担当する。 */
internal object CrashGuard {
    const val REMOTE_GROUP = "capture_guard"
    const val RESET_EPOCH = "resetEpoch"
    const val INITIAL_EPOCH = 1L

    fun nextEpoch(previous: Long, now: Long = System.currentTimeMillis()): Long =
        maxOf(INITIAL_EPOCH + 1, previous + 1, now)

    /** 初回ロック解除前でも読めるフレームワーク側の値を使う。取得不能時は既存の保護を維持する。 */
    fun startupEpoch(read: () -> Long): Long = runCatching { read().coerceAtLeast(INITIAL_EPOCH) }.getOrDefault(0L)

    const val DEFAULT_SYSTEM_PATH = "/data/system/galaxycapture_system_guard.properties"
    private const val LOG_TAG = "GalaxyCapture"
    private val systemGuard = SystemServerCrashGuard(DEFAULT_SYSTEM_PATH, LOG_TAG)
    private val appGuards = ConcurrentHashMap<String, AppCrashGuard>()
    private var healthyExecutor: ScheduledExecutorService? = null
    private var healthyHandle: CancelHandle? = null

    fun appFileName(processName: String) =
        "galaxycapture_crash_guard_${HostGuard.sanitizeProcessName(processName)}.properties"

    private fun appGuard(fileName: String) =
        appGuards.computeIfAbsent(fileName) { AppCrashGuard(it, LOG_TAG) }

    /** 解除前の先行監視と、解除後の本登録・設定同期で同じファイルを参照する。 */
    private fun guardContext(context: Context): Context =
        if (context.isDeviceProtectedStorage) context else context.createDeviceProtectedStorageContext()

    fun beginAppAttempt(
        context: Context,
        processName: String = Application.getProcessName(),
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        resetEpoch: Long = 0L,
    ): Boolean = appGuard(appFileName(processName)).beginAttempt(guardContext(context), moduleVersion, resetEpoch)

    fun markAppHealthy(
        context: Context,
        processName: String = Application.getProcessName(),
        moduleVersion: Int = BuildConfig.VERSION_CODE,
        resetEpoch: Long = 0L,
    ) = appGuard(appFileName(processName)).markHealthy(guardContext(context), moduleVersion, resetEpoch)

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

    fun syncResetEpoch(context: Context, systemServer: Boolean, epoch: Long) {
        if (epoch <= INITIAL_EPOCH) return
        if (systemServer) {
            systemGuard.syncResetEpoch(BuildConfig.VERSION_CODE, epoch)
        } else {
            appGuard(appFileName(Application.getProcessName())).syncResetEpoch(guardContext(context), BuildConfig.VERSION_CODE, epoch)
        }
    }

    @Synchronized
    fun scheduleSystemServerHealthy(
        resetEpoch: Long,
        delayMs: Long = CrashGuardPolicy.DEFAULT_SYSTEM_HEALTHY_DELAY_MS,
    ) {
        scheduleSystemServerHealthy(
            delayMs = delayMs,
            createExecutor = {
                Executors.newSingleThreadScheduledExecutor { task ->
                    Thread(task, "GalaxyCapture-healthy").apply { isDaemon = true }
                }
            },
            isBootCompleted = CrashGuardPolicy::isSystemBootCompleted,
            onHealthy = { markSystemServerHealthy(resetEpoch = resetEpoch) },
        )
    }

    @Synchronized
    internal fun scheduleSystemServerHealthy(
        delayMs: Long,
        createExecutor: () -> ScheduledExecutorService,
        isBootCompleted: () -> Boolean,
        onHealthy: () -> Unit,
    ) {
        cancelPendingSystemServerHealthy()
        val executor = createExecutor()
        healthyExecutor = executor
        try {
            healthyHandle = CrashGuardPolicy.scheduleSystemHealthy(
                executor = executor,
                onHealthy = Runnable {
                    synchronized(this) {
                        // 退避や再予約と実行開始が重なっても、古い予約では状態を書き換えない。
                        if (healthyExecutor === executor) {
                            healthyHandle = null
                            healthyExecutor = null
                            try {
                                onHealthy()
                            } finally {
                                executor.shutdown()
                            }
                        }
                    }
                },
                maxDelayMs = delayMs,
                isBootCompleted = isBootCompleted,
            )
        } catch (error: Throwable) {
            healthyExecutor = null
            executor.shutdownNow()
            throw error
        }
    }

    @Synchronized
    fun cancelPendingSystemServerHealthy() {
        healthyHandle?.cancel()
        healthyHandle = null
        healthyExecutor?.shutdownNow()
        healthyExecutor = null
    }
}

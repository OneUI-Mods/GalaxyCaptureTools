package net.ryuya_dev.galaxycapture

import android.app.ActivityManager
import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Process
import java.io.File
import java.io.FileInputStream
import java.io.FileOutputStream
import java.io.IOException
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.StandardCopyOption
import java.nio.file.StandardOpenOption
import java.util.Properties
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.Executor
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference
import kotlin.jvm.Synchronized
import kotlin.math.max

/**
 * ホストプロセス単位の永続クラッシュ保護ガード。
 *
 * - 非 framework ホストは DE ストレージ配下の専用サブディレクトリ (`galaxycapture_guard/`) に
 *   プロセス名別ファイル (`guard_<sanitized_process>.properties`) を作成し、
 *   ホストアプリ自身の `filesDir` 権限は一切変更しない。
 * - すべての読み書きを `FileChannel.lock()` で排他制御し、複数プロセス競合を防止する。
 * - フレームワークおよび Samsung Capture ではフック呼び出し中の同期書き込みを避け、
 *   バックグラウンド専用単一スレッドへコアレス非同期永続化する。
 */
class HostGuard internal constructor(
    private val guardFile: File,
    private val guardDir: File,
    private val asyncPersistence: Boolean,
    private val persistenceExecutor: Executor,
    private val pidProvider: () -> Int,
    private val nowProvider: () -> Long,
    private val moduleVersion: Int,
    private val hostVersion: Long,
    private val fingerprint: String,
    private val exitLookup: (previousPid: Int, lastTime: Long, consumed: Long) -> Pair<RestartLedger.ExitVerdict, Long>,
) {
    private val lockFile: File = File(guardDir, guardFile.name.removeSuffix(".properties") + ".lock")
    private val state: Properties = Properties()
    private var blocked: Boolean = false
    private var recordingActive: Boolean = false
    private var captureOperations: Int = 0
    private val pendingSnapshot = AtomicReference<Properties?>()
    private val flushScheduled = AtomicBoolean(false)

    constructor(context: Context, host: String) : this(
        guardFile = resolveGuardFile(context, host),
        guardDir = resolveGuardFile(context, host).parentFile!!,
        asyncPersistence = host == "framework" || host == "samsung",
        persistenceExecutor = sharedIoExecutor,
        pidProvider = Process::myPid,
        nowProvider = System::currentTimeMillis,
        moduleVersion = BuildConfig.VERSION_CODE,
        hostVersion =
            if (host == "framework") 0L
            else
                runCatching {
                    context.packageManager.getPackageInfo(context.packageName, 0).longVersionCode
                }.getOrDefault(0L),
        fingerprint = Build.FINGERPRINT ?: "",
        exitLookup = { previousPid, lastTime, consumed ->
            if (host == "framework") {
                RestartLedger.ExitVerdict.UNKNOWN to 0L
            } else {
                lookupExitVerdict(context, previousPid, lastTime, consumed)
            }
        },
    )

    init {
        synchronized(this) {
            initialize()
        }
    }

    private fun initialize() {
        try {
            loadStateLocked()
            val now = nowProvider()
            val pid = pidProvider()
            val previousPid = state.getProperty("pid", "").toIntOrNull() ?: -1
            val lastTime = state.getProperty("time", "0").toLongOrNull() ?: 0L
            val consumed = state.getProperty("consumed", "0").toLongOrNull() ?: 0L
            val (exitVerdict, exitTimestamp) =
                if (previousPid > 0 && previousPid != pid) {
                    exitLookup(previousPid, lastTime, consumed)
                } else {
                    RestartLedger.ExitVerdict.UNKNOWN to 0L
                }
            RestartLedger.observe(
                state = state,
                now = now,
                pid = pid,
                currentModuleVersion = moduleVersion,
                currentHostVersion = hostVersion,
                exitVerdict = exitVerdict,
                exitTimestamp = exitTimestamp,
                currentFingerprint = fingerprint,
            )
            blocked = state.getProperty("blocked", "false").toBoolean()
            persistState(forceSync = !asyncPersistence)
        } catch (_: Throwable) {
            blocked = true
        }
    }

    @Synchronized
    fun canRetire() = !recordingActive && captureOperations == 0 &&
        !flushScheduled.get() && pendingSnapshot.get() == null

    @Synchronized
    fun allowed(): Boolean = !blocked

    @Synchronized
    fun reset(token: String) {
        if (token.isEmpty() || token == state.getProperty("reset", "")) return
        state.setProperty("reset", token)
        state.setProperty("blocked", "false")
        state.setProperty("count", "0")
        state.setProperty("active", (recordingActive || captureOperations > 0).toString())
        state.remove("consumed")
        if (moduleVersion > 0) state.setProperty("module_version", moduleVersion.toString())
        if (hostVersion > 0L) state.setProperty("host_version", hostVersion.toString())
        if (fingerprint.isNotEmpty()) state.setProperty("fingerprint", fingerprint)
        blocked = false
        try {
            persistState(forceSync = !asyncPersistence)
        } catch (_: Throwable) {
            blocked = true
        }
    }

    @Synchronized
    @Throws(IOException::class)
    fun arm() {
        if (blocked) throw IOException("Guard blocked")
        recordingActive = true
        state.setProperty("active", "true")
        state.setProperty("time", nowProvider().toString())
        persistState(forceSync = !asyncPersistence)
    }

    @Synchronized
    fun finish() {
        recordingActive = false
        state.setProperty("active", (captureOperations > 0).toString())
        try {
            persistState(forceSync = !asyncPersistence)
        } catch (_: Throwable) {
            blocked = true
        }
    }

    @Synchronized
    @Throws(IOException::class)
    fun beginCapture() {
        if (blocked) throw IOException("Guard blocked")
        captureOperations++
        state.setProperty("active", "true")
        state.setProperty("time", nowProvider().toString())
        persistState(forceSync = !asyncPersistence)
    }

    @Synchronized
    fun endCapture() {
        captureOperations = max(0, captureOperations - 1)
        state.setProperty("active", (recordingActive || captureOperations > 0).toString())
        try {
            persistState(forceSync = !asyncPersistence)
        } catch (_: Throwable) {
            blocked = true
        }
    }

    @Synchronized
    fun fail() {
        blocked = true
        state.setProperty("blocked", "true")
        state.setProperty("active", "false")
        try {
            persistState(forceSync = !asyncPersistence)
        } catch (_: Throwable) {}
    }

    private fun copyState(): Properties {
        val snapshot = Properties()
        for (name in state.stringPropertyNames()) {
            snapshot.setProperty(name, state.getProperty(name))
        }
        return snapshot
    }

    @Throws(IOException::class)
    private fun persistState(forceSync: Boolean) {
        val snapshot = copyState()
        if (!forceSync) {
            // 最新の状態にまとめて専用の直列ワーカーで書き込む。
            pendingSnapshot.set(snapshot)
            if (flushScheduled.compareAndSet(false, true)) {
                persistenceExecutor.execute { drainAsyncSaves() }
            }
            return
        }
        writeSnapshotLocked(snapshot)
    }

    private fun drainAsyncSaves() {
        try {
            while (true) {
                val snapshot = pendingSnapshot.getAndSet(null) ?: break
                try {
                    writeSnapshotLocked(snapshot)
                } catch (_: Throwable) {
                    synchronized(this) {
                        // 新しいリセットの保存が既に予約されていれば、その結果に従う。
                        if (snapshot.getProperty("reset") == state.getProperty("reset")) {
                            blocked = true
                            state.setProperty("blocked", "true")
                            if (pendingSnapshot.get() != null) pendingSnapshot.set(copyState())
                        }
                    }
                }
            }
        } finally {
            flushScheduled.set(false)
            if (pendingSnapshot.get() != null && flushScheduled.compareAndSet(false, true)) {
                persistenceExecutor.execute { drainAsyncSaves() }
            }
        }
    }

    private fun ensureGuardDirectory() {
        if (!guardDir.isDirectory && !guardDir.mkdirs() && !guardDir.isDirectory) {
            throw IOException("Guard directory unavailable")
        }
        // 専用サブディレクトリのみ 0700 へ制限し、ホストアプリの filesDir 本体には触れない。
        guardDir.setReadable(false, false)
        guardDir.setWritable(false, false)
        guardDir.setExecutable(false, false)
        guardDir.setReadable(true, true)
        guardDir.setWritable(true, true)
        guardDir.setExecutable(true, true)
    }

    private fun <T> withFileLock(block: () -> T): T {
        ensureGuardDirectory()
        val monitor = fileMonitors.computeIfAbsent(lockFile.absolutePath) { Any() }
        return synchronized(monitor) {
            FileChannel.open(
                    lockFile.toPath(),
                    StandardOpenOption.CREATE,
                    StandardOpenOption.WRITE,
                )
                .use { channel ->
                    channel.lock().use { block() }
                }
        }
    }

    @Throws(IOException::class)
    private fun loadStateLocked() {
        val bakFile = File("${guardFile}.bak")
        if (!guardFile.exists() && !bakFile.exists()) return
        withFileLock {
            if (guardFile.length() > MAX_STATE_BYTES || bakFile.length() > MAX_STATE_BYTES) {
                throw IOException("Guard state exceeds limit")
            }
            val source = if (guardFile.exists()) guardFile else bakFile
            if (source.exists()) {
                FileInputStream(source).use { input -> state.load(input) }
            }
        }
    }

    @Throws(IOException::class)
    private fun writeSnapshotLocked(snapshot: Properties) {
        withFileLock {
            val pending = File(guardDir, "${guardFile.name}.tmp")
            try {
                FileOutputStream(pending).use { out ->
                    snapshot.store(out, "Galaxy Capture crash protection")
                    out.fd.sync()
                }
                Files.move(
                    pending.toPath(),
                    guardFile.toPath(),
                    StandardCopyOption.REPLACE_EXISTING,
                    StandardCopyOption.ATOMIC_MOVE,
                )
            } catch (error: Throwable) {
                runCatching { pending.delete() }
                throw IOException("Guard persistence", error)
            }
        }
    }

    companion object {
        internal const val GUARD_SUBDIR: String = "galaxycapture_guard"
        private const val MAX_STATE_BYTES: Long = 8192L
        private val fileMonitors = ConcurrentHashMap<String, Any>()
        private val sharedIoExecutor: Executor by lazy {
            BackgroundExecutors.serial("GalaxyCaptureGuardIo", daemon = true)
        }

        /** プロセス名を安全なファイル名サフィックスへ正規化する。 */
        internal fun sanitizeProcessName(processName: String?): String {
            val raw = processName?.trim().orEmpty()
            if (raw.isEmpty()) return "default"
            val sanitized =
                raw.replace(Regex("[^a-zA-Z0-9._-]"), "_")
                    .replace(Regex("\\.{2,}"), "_")
                    .trim('.')
                    .take(120)
            return sanitized.ifEmpty { "default" }
        }

        /** ホスト種別とプロセス名に応じた専用サブディレクトリ配下のガードファイルパスを返す。 */
        internal fun resolveGuardFile(
            deFilesDir: File,
            host: String,
            processName: String?,
            frameworkDir: File = File("/data/system/galaxycapture"),
        ): File {
            if (host == "framework") {
                return File(frameworkDir, "guard_framework.properties")
            }
            val dir = File(deFilesDir, GUARD_SUBDIR)
            return File(dir, "guard_${sanitizeProcessName(processName)}.properties")
        }

        private fun resolveGuardFile(context: Context, host: String): File {
            val processName =
                runCatching { Application.getProcessName() }.getOrNull().takeUnless { it.isNullOrBlank() }
                    ?: context.packageName
            val deFilesDir =
                if (host == "framework") File("/data/system/galaxycapture")
                else context.createDeviceProtectedStorageContext().filesDir
            return resolveGuardFile(deFilesDir, host, processName)
        }

        /** アプリプロセス向けに `ApplicationExitInfo` から前回 PID の終了理由を照会する。 */
        private fun lookupExitVerdict(
            context: Context,
            previousPid: Int,
            lastTime: Long,
            consumed: Long,
        ): Pair<RestartLedger.ExitVerdict, Long> {
            return runCatching {
                val am = context.getSystemService(ActivityManager::class.java) ?: return@runCatching null
                val reasons = am.getHistoricalProcessExitReasons(context.packageName, previousPid, 4)
                for (exit in reasons) {
                    if (exit.pid != previousPid) continue
                    if (exit.timestamp < lastTime || exit.timestamp <= consumed) continue
                    val verdict =
                        RestartLedger.classifyExitReason(
                            reason = exit.reason,
                            importance = exit.importance,
                            description = exit.description,
                        )
                    return@runCatching verdict to exit.timestamp
                }
                null
            }.getOrNull() ?: (RestartLedger.ExitVerdict.UNKNOWN to 0L)
        }
    }
}

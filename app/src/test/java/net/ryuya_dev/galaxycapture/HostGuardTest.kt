package net.ryuya_dev.galaxycapture

import java.io.File
import java.nio.file.Files
import java.nio.file.attribute.PosixFilePermission
import java.util.concurrent.Callable
import java.util.concurrent.CopyOnWriteArrayList
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import org.junit.Assert.*
import org.junit.Test

/** [HostGuard] のプロセス分離・権限保護・非同期永続化・排他制御を検証するテスト。 */
class HostGuardTest {
    private fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("host-guard-test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    @Test
    fun separateProcessesUseIsolatedFilesInsideDedicatedSubdirectory() = withTempDir { deFiles ->
        val mainCapture = HostGuard.resolveGuardFile(deFiles, "samsung", "com.samsung.android.app.smartcapture")
        val recorder =
            HostGuard.resolveGuardFile(deFiles, "samsung", "com.samsung.android.app.smartcapture:screenrecorder")
        val systemUi = HostGuard.resolveGuardFile(deFiles, "systemui", "com.android.systemui")
        val screenshot = HostGuard.resolveGuardFile(deFiles, "systemui", "com.android.systemui:screenshot")

        assertEquals(File(deFiles, HostGuard.GUARD_SUBDIR), mainCapture.parentFile)
        assertEquals(File(deFiles, HostGuard.GUARD_SUBDIR), recorder.parentFile)
        assertEquals(File(deFiles, HostGuard.GUARD_SUBDIR), systemUi.parentFile)
        assertEquals(File(deFiles, HostGuard.GUARD_SUBDIR), screenshot.parentFile)

        // 同一パッケージ内の異なるプロセスが別ファイルへ分離されていること
        assertNotEquals(mainCapture.name, recorder.name)
        assertNotEquals(systemUi.name, screenshot.name)
        assertEquals("guard_com.samsung.android.app.smartcapture.properties", mainCapture.name)
        assertEquals("guard_com.samsung.android.app.smartcapture_screenrecorder.properties", recorder.name)
        assertEquals("guard_com.android.systemui_screenshot.properties", screenshot.name)

        // 不正文字を含むプロセス名でも専用ディレクトリ外へ脱出できないこと
        val traversed = HostGuard.resolveGuardFile(deFiles, "samsung", "../../etc/passwd")
        assertEquals(File(deFiles, HostGuard.GUARD_SUBDIR), traversed.parentFile)
        assertFalse(traversed.name.contains(".."))
    }

    @Test
    fun saveDoesNotAlterHostFilesDirPermissions() = withTempDir { hostFilesDir ->
        // ホストアプリの DE filesDir 権限を 0755 に設定し、HostGuard 初期化・保存後も維持されることを確認する。
        val originalPermissions =
            setOf(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE,
                PosixFilePermission.GROUP_READ,
                PosixFilePermission.GROUP_EXECUTE,
                PosixFilePermission.OTHERS_READ,
                PosixFilePermission.OTHERS_EXECUTE,
            )
        Files.setPosixFilePermissions(hostFilesDir.toPath(), originalPermissions)

        val guardFile = HostGuard.resolveGuardFile(hostFilesDir, "samsung", "com.samsung.android.app.smartcapture")
        val guard =
            HostGuard(
                guardFile = guardFile,
                guardDir = guardFile.parentFile!!,
                asyncPersistence = false,
                persistenceExecutor = Executor { it.run() },
                pidProvider = { 1001 },
                nowProvider = { 10_000L },
                moduleVersion = 71,
                hostVersion = 624429000L,
                fingerprint = "fp-1",
                exitLookup = { _, _, _ -> RestartLedger.ExitVerdict.UNKNOWN to 0L },
            )
        guard.arm()
        guard.finish()

        val afterHostPerms = Files.getPosixFilePermissions(hostFilesDir.toPath())
        assertEquals(originalPermissions, afterHostPerms)

        // 専用サブディレクトリのみ 0700 に制限されていること
        val subdirPerms = Files.getPosixFilePermissions(guardFile.parentFile!!.toPath())
        assertEquals(
            setOf(
                PosixFilePermission.OWNER_READ,
                PosixFilePermission.OWNER_WRITE,
                PosixFilePermission.OWNER_EXECUTE,
            ),
            subdirPerms,
        )
    }

    @Test
    fun frameworkGuardOffloadsPersistenceToBackgroundExecutor() = withTempDir { frameworkDir ->
        val queued = CopyOnWriteArrayList<Runnable>()
        val manualExecutor = Executor { task -> queued += task }
        val guardFile = File(frameworkDir, "guard_framework.properties")

        val guard =
            HostGuard(
                guardFile = guardFile,
                guardDir = frameworkDir,
                asyncPersistence = true,
                persistenceExecutor = manualExecutor,
                pidProvider = { 100 },
                nowProvider = { 1000L },
                moduleVersion = 71,
                hostVersion = 0L,
                fingerprint = "fp-1",
                exitLookup = { _, _, _ -> RestartLedger.ExitVerdict.UNKNOWN to 0L },
            )
        // init 時点では呼び出しスレッドで同期書込せず、ワーカーへキュー投入されること
        assertFalse(guardFile.exists())
        assertTrue(queued.isNotEmpty())

        guard.beginCapture()
        guard.endCapture()
        assertFalse(guardFile.exists())

        // キューを消化すると最新の安全な状態がディスクへ永続化されること
        while (queued.isNotEmpty()) {
            queued.removeAt(0).run()
        }
        assertTrue(guardFile.exists())
        assertTrue(guard.allowed())
        assertTrue(guard.canRetire())
    }

    @Test
    fun benignExitSkipsBlockingWhileCrashCountsToBlockAndResetsCleanly() = withTempDir { deFiles ->
        val guardFile = HostGuard.resolveGuardFile(deFiles, "samsung", "com.samsung.android.app.smartcapture")
        val direct = Executor { it.run() }

        fun openGuard(pid: Int, now: Long, verdict: RestartLedger.ExitVerdict, exitTs: Long): HostGuard =
            HostGuard(
                guardFile = guardFile,
                guardDir = guardFile.parentFile!!,
                asyncPersistence = false,
                persistenceExecutor = direct,
                pidProvider = { pid },
                nowProvider = { now },
                moduleVersion = 71,
                hostVersion = 624429000L,
                fingerprint = "fp-1",
                exitLookup = { _, _, _ -> verdict to exitTs },
            )

        // 1 回目: arm 後に無害終了（force-stop 等）→ カウントされない
        openGuard(10, 1000L, RestartLedger.ExitVerdict.UNKNOWN, 0L).arm()
        val afterBenign = openGuard(11, 2000L, RestartLedger.ExitVerdict.BENIGN, 1500L)
        assertTrue(afterBenign.allowed())

        // 3 回連続のクラッシュでブロック発動
        afterBenign.arm()
        val g2 = openGuard(12, 3000L, RestartLedger.ExitVerdict.CRASH, 2500L)
        assertTrue(g2.allowed())
        g2.arm()
        val g3 = openGuard(13, 4000L, RestartLedger.ExitVerdict.CRASH, 3500L)
        assertTrue(g3.allowed())
        g3.arm()
        val blocked = openGuard(14, 5000L, RestartLedger.ExitVerdict.CRASH, 4500L)
        assertFalse(blocked.allowed())

        // 手動リセットトークンで解除され、再起動後も維持される
        blocked.reset("reset-token-1")
        assertTrue(blocked.allowed())
        val afterReset = openGuard(15, 6000L, RestartLedger.ExitVerdict.UNKNOWN, 0L)
        assertTrue(afterReset.allowed())
    }

    @Test
    fun concurrentReadsAndWritesRemainConsistentWithFileLock() = withTempDir { deFiles ->
        val guardFile = HostGuard.resolveGuardFile(deFiles, "systemui", "com.android.systemui")
        val direct = Executor { it.run() }
        val pool = Executors.newFixedThreadPool(6)
        try {
            val guard =
                HostGuard(
                    guardFile = guardFile,
                    guardDir = guardFile.parentFile!!,
                    asyncPersistence = false,
                    persistenceExecutor = direct,
                    pidProvider = { 500 },
                    nowProvider = { 10_000L },
                    moduleVersion = 71,
                    hostVersion = 37L,
                    fingerprint = "fp-1",
                    exitLookup = { _, _, _ -> RestartLedger.ExitVerdict.UNKNOWN to 0L },
                )
            val tasks =
                (1..24).map {
                    Callable {
                        guard.beginCapture()
                        guard.endCapture()
                        guard.allowed()
                    }
                }
            pool.invokeAll(tasks).forEach { assertTrue(it.get()) }
            assertTrue(guard.canRetire())
        } finally {
            pool.shutdownNow()
        }
    }

    @Test
    fun recordingArmAndFinishStayOffCallerAndDoNotRaceRetirement() = withTempDir { dir ->
        val writes = mutableListOf<Runnable>()
        val file = File(dir, "guard.properties")
        val guard = HostGuard(
            file, dir, true, Executor { writes.add(it) }, { 123 }, { 2000L }, 81, 1L, "host",
        ) { _, _, _ -> RestartLedger.ExitVerdict.UNKNOWN to 0L }
        writes.removeAt(0).run()
        val before = file.readBytes()
        guard.arm()
        assertArrayEquals(before, file.readBytes())
        assertFalse(guard.canRetire())
        assertEquals(1, writes.size)
        writes.removeAt(0).run()
        assertTrue(file.readText().contains("active=true"))
        guard.finish()
        assertFalse(guard.canRetire())
        writes.removeAt(0).run()
        assertTrue(file.readText().contains("active=false"))
        assertTrue(guard.canRetire())
    }

    @Test
    fun failedBackgroundSaveBlocksUntilANewReset() = withTempDir { dir ->
        val writes = mutableListOf<Runnable>()
        val parent = File(dir, "guard")
        parent.writeText("一時的に保存できない状態")
        val guard = HostGuard(
            File(parent, "guard.properties"), parent, true, Executor { writes.add(it) },
            { 123 }, { 2000L }, 81, 1L, "host",
        ) { _, _, _ -> RestartLedger.ExitVerdict.UNKNOWN to 0L }
        writes.removeAt(0).run()
        assertFalse(guard.allowed())
        parent.delete()
        guard.reset("new")
        writes.removeAt(0).run()
        assertTrue(guard.allowed())
        guard.fail()
        guard.reset("new")
        assertFalse(guard.allowed())
    }
}

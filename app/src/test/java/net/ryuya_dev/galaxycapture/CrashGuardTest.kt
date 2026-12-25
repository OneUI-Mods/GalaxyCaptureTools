package net.ryuya_dev.galaxycapture

import dev.ryuya.xposedkit.CrashGuardPolicy
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class CrashGuardTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun blockApp(file: File) {
        repeat(3) { attempt ->
            assertTrue(CrashGuard.beginAppAttempt(file, 1, "host", nowMs = 1000L + attempt))
        }
        assertFalse(CrashGuard.beginAppAttempt(file, 1, "host", nowMs = 1003L))
    }

    private fun blockSystemServer(file: File) {
        repeat(3) { attempt ->
            assertTrue(CrashGuard.beginSystemServerAttempt(1, "build", nowMs = 1000L + attempt, file = file))
        }
        assertFalse(CrashGuard.beginSystemServerAttempt(1, "build", nowMs = 1003L, file = file))
    }

    @Test
    fun appBlocksFourthAttemptAndHealthyRestoresAllAttempts() {
        val file = temporaryFolder.newFile()
        blockApp(file)
        CrashGuard.markAppHealthy(file, 1, "host")
        blockApp(file)
    }

    @Test
    fun appStartsAnotherWindowBeforeReachingTheLimit() {
        val file = temporaryFolder.newFile()
        assertTrue(CrashGuard.beginAppAttempt(file, 1, "host", nowMs = 1000L))
        assertTrue(CrashGuard.beginAppAttempt(file, 1, "host", nowMs = 1001L))
        val nextWindow = 1000L + CrashGuardPolicy.DEFAULT_STRIKE_WINDOW_MS + 1
        repeat(3) { attempt ->
            assertTrue(CrashGuard.beginAppAttempt(file, 1, "host", nowMs = nextWindow + attempt))
        }
        assertFalse(CrashGuard.beginAppAttempt(file, 1, "host", nowMs = nextWindow + 3))
    }

    @Test
    fun appUnblocksOnModuleHostOrResetEpochChange() {
        val module = temporaryFolder.newFile()
        val host = temporaryFolder.newFile()
        val reset = temporaryFolder.newFile()
        blockApp(module)
        blockApp(host)
        blockApp(reset)
        assertTrue(CrashGuard.beginAppAttempt(module, 2, "host", nowMs = 1004L))
        assertTrue(CrashGuard.beginAppAttempt(host, 1, "updated", nowMs = 1004L))
        assertTrue(CrashGuard.beginAppAttempt(reset, 1, "host", resetEpoch = 1L, nowMs = 1004L))
    }

    @Test
    fun appFilesIsolateProcessesWithinOnePackage() {
        val main = CrashGuard.appFileName("com.android.systemui")
        val worker = CrashGuard.appFileName("com.android.systemui:screenshot")
        assertEquals("galaxycapture_crash_guard_com.android.systemui_screenshot.properties", worker)
        assertNotEquals(main, worker)
        blockApp(File(temporaryFolder.root, main))
        assertTrue(CrashGuard.beginAppAttempt(File(temporaryFolder.root, worker), 1, "host", nowMs = 1004L))
    }

    @Test
    fun systemServerBlocksFourthAttemptAndHealthyRestoresAllAttempts() {
        val file = temporaryFolder.newFile()
        blockSystemServer(file)
        CrashGuard.markSystemServerHealthy(1, "build", file = file)
        blockSystemServer(file)
    }

    @Test
    fun systemServerUnblocksOnModuleFingerprintOrResetEpochChange() {
        val module = temporaryFolder.newFile()
        val fingerprint = temporaryFolder.newFile()
        val reset = temporaryFolder.newFile()
        blockSystemServer(module)
        blockSystemServer(fingerprint)
        blockSystemServer(reset)
        assertTrue(CrashGuard.beginSystemServerAttempt(2, "build", nowMs = 1004L, file = module))
        assertTrue(CrashGuard.beginSystemServerAttempt(1, "updated", nowMs = 1004L, file = fingerprint))
        assertTrue(CrashGuard.beginSystemServerAttempt(1, "build", resetEpoch = 1L, nowMs = 1004L, file = reset))
    }

    @Test
    fun systemServerAllowsStartupWhenGuardCannotBeWritten() {
        // 親を通常ファイルにして、実行ユーザーの権限に依存せず書き込みを失敗させる。
        val file = File(temporaryFolder.newFile(), "guard.properties")
        assertTrue(CrashGuard.beginSystemServerAttempt(1, "build", nowMs = 1000L, file = file))
        CrashGuard.markSystemServerHealthy(1, "build", file = file)
        assertFalse(file.exists())
    }

    @Test
    fun remoteEpochClearsBlockedStartupOnceAndIsRetainedThroughHealthy() {
        val app = temporaryFolder.newFile()
        val system = temporaryFolder.newFile()
        val initial = CrashGuard.startupEpoch { CrashGuard.INITIAL_EPOCH }
        val reset = CrashGuard.nextEpoch(initial, now = 0L)
        assertTrue(reset > initial && initial > 0L)
        assertTrue(CrashGuard.nextEpoch(reset, now = reset) > reset)
        assertEquals(0L, CrashGuard.startupEpoch { error("接続不能") })
        fun appStart(epoch: Long, now: Long) = CrashGuard.beginAppAttempt(app, 1, "host", epoch, now)
        fun serverStart(epoch: Long, now: Long) = CrashGuard.beginSystemServerAttempt(1, "build", epoch, now, system)
        repeat(3) {
            assertTrue(appStart(initial, 1000L + it))
            assertTrue(serverStart(initial, 1000L + it))
        }
        assertFalse(appStart(initial, 1003))
        assertFalse(serverStart(initial, 1003))
        assertTrue(appStart(reset, 1004))
        assertTrue(serverStart(reset, 1004))
        CrashGuard.markAppHealthy(app, 1, "host", reset)
        CrashGuard.markSystemServerHealthy(1, "build", reset, system)
        repeat(3) {
            assertTrue(appStart(reset, 1010L + it))
            assertTrue(serverStart(reset, 1010L + it))
        }
        assertFalse(appStart(reset, 1013))
        assertFalse(serverStart(reset, 1013))
    }

    @Test
    fun synchronizingEpochDuringAnAttemptDoesNotLetOldHealthyRevertTheReset() {
        val file = temporaryFolder.newFile()
        val guard = dev.ryuya.xposedkit.AppCrashGuard(file.name, "test")
        assertTrue(guard.beginAttempt(file, 81, "host", 1L, 1000L))
        guard.syncResetEpoch(file, 81, "host", 2L)
        guard.markHealthy(file, 81, "host", 1L)
        repeat(3) { assertTrue(guard.beginAttempt(file, 81, "host", 2L, 2000L + it)) }
        assertFalse(guard.beginAttempt(file, 81, "host", 2L, 2003L))
        guard.syncResetEpoch(file, 81, "host", 2L)
        assertFalse(guard.beginAttempt(file, 81, "host", 2L, 2004L))
        guard.syncResetEpoch(file, 81, "host", 3L)
        assertTrue(guard.beginAttempt(file, 81, "host", 3L, 2005L))
    }
}

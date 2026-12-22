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
}

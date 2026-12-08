package net.ryuya_dev.galaxycapture

import java.util.Properties
import kotlin.jvm.JvmStatic
import org.junit.Assert.*
import org.junit.Test

/** [RestartLedger] のクラッシュ計上・終了理由分類・バージョン自動解除を検証するテスト。 */
open class RestartLedgerTest {
    @Test
    open fun threeInterruptedRecordingsStopFutureHooks() {
        val p = Properties()
        for (i in 1..3) {
            arm(p, i, (1000 * i).toLong())
            RestartLedger.observe(p, (1000 * i + 10).toLong(), i + 1)
            assertEquals(i >= 3, p.getProperty("blocked", "false").toBoolean())
        }
        assertEquals("3", p.getProperty("count"))
    }

    @Test
    open fun completedRecordingDoesNotCountAProcessRestart() {
        val p = Properties()
        arm(p, 1, 1000)
        p.setProperty("active", "false")
        RestartLedger.observe(p, 1010, 2)
        assertEquals("0", p.getProperty("count", "0"))
    }

    @Test
    open fun sameProcessCannotBeCountedTwice() {
        val p = Properties()
        arm(p, 1, 1000)
        RestartLedger.observe(p, 1010, 1)
        assertEquals("0", p.getProperty("count", "0"))
    }

    @Test
    open fun olderFailuresDoNotMakeAnUnrelatedRestartLookLikeALoop() {
        val p = Properties()
        p.setProperty("count", "2")
        arm(p, 1, 1000)
        RestartLedger.observe(p, 121000, 2)
        assertEquals("1", p.getProperty("count"))
        assertFalse(p.getProperty("blocked", "false").toBoolean())
    }

    @Test
    open fun clockRollbackDoesNotCompleteAFalseCrashLoop() {
        val p = Properties()
        p.setProperty("count", "2")
        arm(p, 1, 1000)
        RestartLedger.observe(p, 900, 2)
        assertEquals("1", p.getProperty("count"))
        assertFalse(p.getProperty("blocked", "false").toBoolean())
    }

    @Test
    open fun anExistingStopSurvivesNormalRestartsAndTimePassing() {
        val p = Properties()
        p.setProperty("blocked", "true")
        RestartLedger.observe(p, 999999, 3)
        assertTrue(p.getProperty("blocked").toBoolean())
        RestartLedger.observe(p, 1999999, 4)
        assertTrue(p.getProperty("blocked").toBoolean())
    }

    @Test
    open fun observingARecoveredProcessDoesNotKeepItArmed() {
        val p = Properties()
        arm(p, 1, 1000)
        RestartLedger.observe(p, 1010, 2)
        RestartLedger.observe(p, 1020, 3)
        assertEquals("1", p.getProperty("count"))
    }

    @Test
    open fun versionAndFingerprintChangeResetBlockedState() {
        val p = Properties()
        p.setProperty("blocked", "true")
        p.setProperty("count", "3")
        p.setProperty("module_version", "70")
        p.setProperty("host_version", "100")
        p.setProperty("fingerprint", "build-1")
        RestartLedger.observe(
            p,
            5000,
            10,
            currentModuleVersion = 71,
            currentHostVersion = 100,
            currentFingerprint = "build-1",
        )
        assertFalse(p.getProperty("blocked", "false").toBoolean())
        assertEquals("0", p.getProperty("count"))
        assertEquals("71", p.getProperty("module_version"))

        p.setProperty("blocked", "true")
        p.setProperty("count", "3")
        RestartLedger.observe(
            p,
            6000,
            11,
            currentModuleVersion = 71,
            currentHostVersion = 101,
            currentFingerprint = "build-1",
        )
        assertFalse(p.getProperty("blocked", "false").toBoolean())
        assertEquals("0", p.getProperty("count"))
        assertEquals("101", p.getProperty("host_version"))

        p.setProperty("blocked", "true")
        p.setProperty("count", "3")
        RestartLedger.observe(
            p,
            7000,
            12,
            currentModuleVersion = 71,
            currentHostVersion = 101,
            currentFingerprint = "build-2",
        )
        assertFalse(p.getProperty("blocked", "false").toBoolean())
        assertEquals("0", p.getProperty("count"))
        assertEquals("build-2", p.getProperty("fingerprint"))
    }

    @Test
    fun exitReasonClassificationFiltersOutBenignExits() {
        // クラッシュ・ネイティブクラッシュ・フォアグラウンド ANR は計上対象
        assertEquals(
            RestartLedger.ExitVerdict.CRASH,
            RestartLedger.classifyExitReason(RestartLedger.REASON_CRASH, 100, "Java crash"),
        )
        assertEquals(
            RestartLedger.ExitVerdict.CRASH,
            RestartLedger.classifyExitReason(RestartLedger.REASON_CRASH_NATIVE, 100, "SIGSEGV"),
        )
        assertEquals(
            RestartLedger.ExitVerdict.CRASH,
            RestartLedger.classifyExitReason(RestartLedger.REASON_ANR, 100, "Input dispatching timed out"),
        )

        // バックグラウンド ANR や通常終了・低メモリ・ユーザー停止は誤カウント防止のため無害扱い
        assertEquals(
            RestartLedger.ExitVerdict.BENIGN,
            RestartLedger.classifyExitReason(RestartLedger.REASON_ANR, 400, "Broadcast of Intent"),
        )
        assertEquals(
            RestartLedger.ExitVerdict.BENIGN,
            RestartLedger.classifyExitReason(RestartLedger.REASON_ANR, 100, "bg anr in receiver"),
        )
        assertEquals(
            RestartLedger.ExitVerdict.BENIGN,
            RestartLedger.classifyExitReason(1 /* REASON_EXIT_SELF */, 100, null),
        )
        assertEquals(
            RestartLedger.ExitVerdict.BENIGN,
            RestartLedger.classifyExitReason(3 /* REASON_LOW_MEMORY */, 300, null),
        )
        assertEquals(
            RestartLedger.ExitVerdict.BENIGN,
            RestartLedger.classifyExitReason(10 /* REASON_USER_REQUESTED */, 100, "force-stop"),
        )
    }

    @Test
    fun benignExitDoesNotIncrementCrashCounter() {
        val p = Properties()
        arm(p, 1, 1000)
        RestartLedger.observe(
            state = p,
            now = 1050,
            pid = 2,
            exitVerdict = RestartLedger.ExitVerdict.BENIGN,
            exitTimestamp = 1020,
        )
        assertEquals("0", p.getProperty("count", "0"))
        assertFalse(p.getProperty("blocked", "false").toBoolean())
    }

    @Test
    fun duplicateExitTimestampIsNotCountedTwice() {
        val p = Properties()
        arm(p, 1, 1000)
        RestartLedger.observe(
            state = p,
            now = 1050,
            pid = 2,
            exitVerdict = RestartLedger.ExitVerdict.CRASH,
            exitTimestamp = 1020,
        )
        assertEquals("1", p.getProperty("count"))

        arm(p, 2, 1060)
        RestartLedger.observe(
            state = p,
            now = 1100,
            pid = 3,
            exitVerdict = RestartLedger.ExitVerdict.CRASH,
            exitTimestamp = 1020,
        )
        assertEquals("1", p.getProperty("count"))
    }

    companion object {
        @JvmStatic
        private fun arm(p: Properties, pid: Int, now: Long) {
            p.setProperty("active", "true")
            p.setProperty("pid", pid.toString())
            p.setProperty("time", now.toString())
        }
    }
}

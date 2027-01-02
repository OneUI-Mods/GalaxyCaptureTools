package net.ryuya_dev.galaxycapture

import net.ryuya_dev.galaxycapture.SamsungSelection.Start
import org.junit.Assert.*
import org.junit.Test

class CaptureRegressionTest {
    @Test
    fun currentGrantFollowsNestedRegistrationAndRestoration() {
        val outer = CallAudioPermissionScope.Grant(Any(), 10050)
        val inner = CallAudioPermissionScope.Grant(Any(), 10051)
        assertNull(CallAudioPermissionScope.current())
        val previous = CallAudioPermissionScope.enter(outer)
        try {
            assertNull(previous)
            assertSame(outer, CallAudioPermissionScope.current())
            val saved = CallAudioPermissionScope.enter(null)
            assertSame(outer, saved)
            assertNull(CallAudioPermissionScope.current())
            assertNull(CallAudioPermissionScope.enter(inner))
            assertSame(inner, CallAudioPermissionScope.current())
            CallAudioPermissionScope.restore(saved)
            assertSame(outer, CallAudioPermissionScope.current())
        } finally {
            CallAudioPermissionScope.restore(previous)
        }
        assertNull(CallAudioPermissionScope.current())
    }

    @Test
    fun reportsSuppressOnlyConsecutiveDuplicatesAndRetryMatchingFailures() {
        val reports = ReportDeduplicator()
        assertTrue(reports.shouldSend(null, force = false))
        assertFalse(reports.shouldSend(null, force = false))
        reports.resetIfMatches(null)
        assertTrue(reports.shouldSend(null, force = false))
        assertTrue(reports.shouldSend("Ready", force = false))
        assertFalse(reports.shouldSend("Ready", force = false))
        assertTrue(reports.shouldSend("Ready", force = true))
        assertTrue(reports.shouldSend("Recording", force = false))
        reports.resetIfMatches("Ready")
        assertFalse(reports.shouldSend("Recording", force = false))
        reports.resetIfMatches("Recording")
        assertTrue(reports.shouldSend("Recording", force = false))
        assertTrue(reports.shouldSend("Ready", force = false))
    }

    @Test
    fun recordingReportChangesWithEachOutputPropertyAndNewSession() {
        val tracker = RecordingReportTracker()
        fun checkChange(rotation: Int, window: Boolean, width: Int, height: Int) {
            assertTrue(tracker.shouldSend(rotation, window, width, height))
            assertFalse(tracker.shouldSend(rotation, window, width, height))
        }
        checkChange(0, false, 1080, 1920)
        checkChange(1, false, 1080, 1920)
        checkChange(1, true, 1080, 1920)
        checkChange(1, true, 720, 1920)
        checkChange(1, true, 720, 1280)
        assertTrue(RecordingReportTracker().shouldSend(1, true, 720, 1280))
    }

    @Test
    fun unchangedRecordingCanReportAgainAfterFailureOrForcedStatus() {
        val tracker = RecordingReportTracker()
        val reports = ReportDeduplicator()
        fun frame() = tracker.shouldSend(0, false, 1080, 1920, reports.generation) &&
            reports.shouldSend("Recording", force = false)
        assertTrue(frame())
        assertFalse(frame())
        reports.resetIfMatches("Recording")
        assertTrue(frame())
        assertFalse(frame())
        assertTrue(reports.shouldSend("Ready", force = true))
        assertTrue(frame())
        assertFalse(frame())
    }

    @Test
    fun layoutSkipsInactiveChipButKeepsRestoreAndVisibleFallback() {
        val enabled = Options.OFF.copy(enabled = true, recordingIconRight = true)
        fun skip(moved: Boolean, failed: Boolean, options: Options?) =
            RightRecordingIndicator.shouldSkipLayoutQueue(moved, failed, options) {
                error("Unexpected visibility lookup")
            }
        assertTrue(skip(false, true, enabled))
        assertTrue(skip(false, false, null))
        assertTrue(skip(false, false, enabled.copy(enabled = false)))
        assertTrue(skip(false, false, enabled.copy(recordingIconRight = false)))
        assertFalse(skip(true, true, null))
        assertFalse(skip(true, false, enabled))
        assertTrue(RightRecordingIndicator.shouldSkipLayoutQueue(false, false, enabled) { false })
        assertFalse(RightRecordingIndicator.shouldSkipLayoutQueue(false, false, enabled) { true })
    }

    @Test
    fun hiddenChipNeedsRecordingCheckOnlyAfterMoveOrNativeUpdate() {
        assertFalse(RightRecordingIndicator.shouldEvaluateSamsungRecording(false, false, false))
        assertTrue(RightRecordingIndicator.shouldEvaluateSamsungRecording(false, true, false))
        assertTrue(RightRecordingIndicator.shouldEvaluateSamsungRecording(true, false, false))
        assertTrue(RightRecordingIndicator.shouldEvaluateSamsungRecording(false, false, true))
        assertTrue(RightRecordingIndicator.shouldEvaluateSamsungRecording(true, true, true))
    }

    @Test
    fun volumeExclusionIsOptInAndLimitedToFullGalaxySettings() {
        val toggle = CaptureSettings.EXCLUDE_VOLUME_BAR_IN_SCREENSHOT
        assertEquals("exclude_volume_bar_in_screenshot", toggle.key)
        assertFalse(toggle.defaultValue)
        assertTrue(toggle in CaptureSettings.GALAXY!!)
        assertEquals(1, CaptureSettings.all().count { it?.key == toggle.key })
        assertFalse(toggle in CaptureSettings.OLDER_SCREENSHOT_TOGGLES)
        assertFalse(Options.OFF.excludeVolumeBarInScreenshot)
        assertEquals(Options.OFF, Options.from(null))
        val active = Options.OFF.copy(excludeVolumeBarInScreenshot = true)
        assertTrue(active.toString().contains("excludeVolumeBarInScreenshot=true"))
    }

    @Test
    fun customTargetNeverFallsBackWhenSettingsOrGuardChange() {
        val enabled = Options.OFF.copy(enabled = true, samsungApp = true, singleWindow = true)
        for (approved in listOf(false, true)) {
            for (mode in listOf(2, 3)) {
                for (options in listOf(Options.OFF, enabled.copy(samsungApp = false), enabled.copy(enabled = false))) {
                    val valid = SamsungSelection.canApply(mode, options, true)
                    assertEquals(Start.CANCEL, SamsungSelection.startDecision(true, valid, approved))
                }
                assertFalse(SamsungSelection.canApply(mode, enabled, false))
                assertTrue(SamsungSelection.canApply(mode, enabled, true))
            }
            assertFalse(SamsungSelection.canApply(3, enabled.copy(singleWindow = false), true))
            assertEquals(Start.CANCEL, SamsungSelection.startDecision(true, false, approved))
        }
        assertEquals(Start.NATIVE, SamsungSelection.startDecision(false, false, false))
        assertEquals(Start.ACTIVATE, SamsungSelection.startDecision(true, true, false))
        assertEquals(Start.APPROVED, SamsungSelection.startDecision(true, true, true))
    }

    @Test
    fun pendingListWorkIsCancelledOrRejectedAfterReplacementAndDestruction() {
        val original = Any()
        val removed = mutableListOf<Runnable>()
        val posted = mutableListOf<Runnable>()
        val action = DeferredListAction<Any>({ _, task -> posted.add(task) }, { _, task -> removed.add(task) })
        var current: Any? = original
        var attached = true
        var calls = 0
        fun schedule(): Runnable {
            action.schedule(original, { current }, { attached }) { calls++ }
            return posted.last()
        }
        val scroll = schedule()
        val restore = schedule()
        assertSame(scroll, removed.single())
        scroll.run()
        action.cancel()
        assertSame(restore, removed.last())
        restore.run()
        current = Any()
        schedule().run()
        current = original
        attached = false
        schedule().run()
        current = null
        schedule().run()
        assertEquals(0, calls)
        current = original
        attached = true
        val valid = schedule()
        valid.run()
        valid.run()
        assertEquals(1, calls)
    }

    @Test
    fun staleConfigurationCannotReenableHooksAfterFailure() {
        val updates = RuntimeUpdates()
        var enabled = true
        val pending = updates.begin()
        updates.invalidate { enabled = false }
        assertFalse(updates.apply(pending) { enabled = true })
        assertFalse(enabled)
        val stale = updates.begin()
        assertTrue(updates.apply(updates.begin()) { enabled = true })
        assertFalse(updates.apply(stale) { enabled = false })
        assertTrue(enabled)
    }

    @Test
    fun recorderReloadRequiresConfirmedIdleServiceEvenBeforeDiscoveryFinishes() {
        assertFalse(SamsungRecorderOwners.canRetire(true, null))
        assertFalse(SamsungRecorderOwners.canRetire(true, false))
        assertTrue(SamsungRecorderOwners.canRetire(true, true))
        assertTrue(SamsungRecorderOwners.canRetire(false, null))
    }

    @Test
    fun configRequiresTrustedPackageAndMatchingUid() {
        val own = 10100
        val ui = "com.android.systemui"
        val capture = "com.samsung.android.app.smartcapture"
        val settings = "com.android.settings"
        val shared = arrayOf("android", ui, settings)
        fun allowed(uid: Int, name: String?, packages: Array<String>?) =
            StatusHostResolver.canReadConfig(uid, own, name, packages)

        assertTrue(allowed(own, null, null))
        assertFalse(allowed(own, settings, shared))
        assertTrue(allowed(1000, "android", shared))
        assertTrue(allowed(1000, ui, shared))
        assertTrue(allowed(10200, capture, arrayOf(capture)))
        assertFalse(allowed(1000, settings, shared))
        assertFalse(allowed(1000, null, shared))
        assertFalse(allowed(10200, "android", shared))
        assertFalse(allowed(10200, ui, arrayOf(capture)))
        assertFalse(allowed(10200, capture, null))
        assertFalse(allowed(110200, capture, arrayOf(capture)))
    }
}

package net.ryuya_dev.galaxycapture

import net.ryuya_dev.galaxycapture.SamsungSelection.Start
import org.junit.Assert.*
import org.junit.Test

class CaptureRegressionTest {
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

package net.ryuya_dev.galaxycapture

import net.ryuya_dev.galaxycapture.SecureCapturePolicy.ScreenshotDecision
import org.junit.Assert.*
import org.junit.Test

open class SecureCapturePolicyTest {
    private val systemUi = arrayOf("android", "com.android.systemui")
    private val samsungCapture = arrayOf("com.samsung.android.app.smartcapture")
    private val secureOnly = Options.OFF.copy(enabled = true, secureScreenshot = true)
    private val volumeOnly = Options.OFF.copy(enabled = true, excludeVolumeBarInScreenshot = true)
    private val both = secureOnly.copy(excludeVolumeBarInScreenshot = true)

    @Test
    open fun separateSwitchesCannotEnableEachOther() {
        assertEquals(ScreenshotDecision(true, false), SecureCapturePolicy.screenshot(secureOnly, true, systemUi, 0))
        assertFalse(
            SecureCapturePolicy.recording(
                true,
                false,
                true,
                "com.android.systemui",
                "Recording Display",
            )
        )
        assertNull(SecureCapturePolicy.screenshot(Options.OFF.copy(enabled = true), true, systemUi, 0))
        assertTrue(
            SecureCapturePolicy.recording(
                true,
                true,
                true,
                "com.android.systemui",
                "Recording Display",
            )
        )
    }

    @Test
    open fun masterAndGuardAlwaysWin() {
        for (master in booleanArrayOf(false, true)) for (guard in booleanArrayOf(false, true)) {
            if (master && guard) continue
            assertNull(SecureCapturePolicy.screenshot(both.copy(enabled = master), guard, systemUi, 0))
            assertNull(SecureCapturePolicy.screenshot(volumeOnly.copy(enabled = master), guard, samsungCapture, 0))
            assertFalse(
                SecureCapturePolicy.recording(
                    master,
                    true,
                    guard,
                    "com.samsung.android.app.smartcapture",
                    "ScreenRecorder",
                )
            )
        }
    }

    @Test
    open fun castsOtherDisplaysAndScreenshotPreflightDoNotInheritShotSetting() {
        assertNull(SecureCapturePolicy.screenshot(secureOnly, true, samsungCapture, 0))
        assertNull(SecureCapturePolicy.screenshot(both, true, arrayOf("com.example.app"), 0))
        assertFalse(SecureCapturePolicy.recording(true, true, true, "com.android.systemui", "Cast"))
        assertFalse(
            SecureCapturePolicy.recording(true, true, true, "com.example.app", "ScreenRecorder")
        )
        assertTrue(
            SecureCapturePolicy.recording(
                true,
                true,
                true,
                "com.samsung.android.app.smartcapture",
                "ScreenRecorder",
            )
        )
    }

    @Test
    fun volumeExclusionDoesNotGrantSecureCapture() {
        val excludeOnly = ScreenshotDecision(allowSecure = false, excludeVolumeBar = true)
        assertEquals(excludeOnly, SecureCapturePolicy.screenshot(volumeOnly, true, systemUi, 0))
        assertEquals(excludeOnly, SecureCapturePolicy.screenshot(volumeOnly, true, samsungCapture, 0))
        assertEquals(excludeOnly, SecureCapturePolicy.screenshot(both, true, samsungCapture, 0))
        assertEquals(ScreenshotDecision(true, true), SecureCapturePolicy.screenshot(both, true, systemUi, 0))
        assertNull(SecureCapturePolicy.screenshot(volumeOnly, true, arrayOf("android"), 0))
        assertNull(SecureCapturePolicy.screenshot(both, true, null, 0))
    }

    @Test
    fun volumePanelBackgroundAndUnknownTargetsKeepOriginalLayers() {
        for (target in listOf(2020, null)) {
            assertNull(SecureCapturePolicy.screenshot(volumeOnly, true, systemUi, target))
            assertNull(SecureCapturePolicy.screenshot(both, true, samsungCapture, target))
            assertEquals(
                ScreenshotDecision(allowSecure = true, excludeVolumeBar = false),
                SecureCapturePolicy.screenshot(both, true, systemUi, target),
            )
        }
    }

    @Test
    fun mergePreservesOriginalLayersAndAddsEachVolumeLayerOnce() {
        val existing = arrayOf("caption", "toolbar", "volume")
        val merged = SecureCapturePolicy.mergeExcludeLayers(existing, listOf("volume", "expanded", "expanded"))
        assertNotSame(existing, merged)
        assertArrayEquals(arrayOf("caption", "toolbar", "volume"), existing)
        assertArrayEquals(arrayOf("caption", "toolbar", "volume", "expanded"), merged)
        assertArrayEquals(
            arrayOf("volume", "expanded"),
            SecureCapturePolicy.mergeExcludeLayers(null, listOf("volume", "volume", "expanded")),
        )
    }

    @Test
    fun noVolumeLayersLeaveNullOrOriginalArrayUntouched() {
        val existing = arrayOf("caption")
        assertSame(existing, SecureCapturePolicy.mergeExcludeLayers(existing, emptyList()))
        assertNull(SecureCapturePolicy.mergeExcludeLayers<String>(null, emptyList()))
    }

    @Test
    open fun onlyFlagSecureMayBeOverridden() {
        assertTrue(SecureCapturePolicy.onlySecureFlag(16, false))
        for (reason in intArrayOf(0, 1, 2, 4, 8, 32, 48)) assertFalse(
            SecureCapturePolicy.onlySecureFlag(reason, false)
        )
        assertFalse(SecureCapturePolicy.onlySecureFlag(16, true))
    }
}

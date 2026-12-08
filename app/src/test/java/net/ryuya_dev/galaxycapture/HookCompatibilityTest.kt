package net.ryuya_dev.galaxycapture

import org.junit.Assert.*
import org.junit.Test

/** SDK バージョン判定とメーカー縛り撤廃を検証するテスト。 */
open class HookCompatibilityTest {
    @Test
    fun android16And17AllowAnyManufacturerAndBuildWithoutHardcodedLock() {
        assertEquals(HookCompatibility.Platform.ANDROID_16, HookCompatibility.platform(36))
        assertEquals(HookCompatibility.Platform.ANDROID_17, HookCompatibility.platform(37))
        assertEquals(HookCompatibility.Platform.ANDROID_17, HookCompatibility.platform(38))
        assertTrue(HookCompatibility.supports(36, "samsung", "SM-S948Q", "m3q", Android16Hooks.BUILD))
        assertTrue(HookCompatibility.supports(36, "samsung", "other", "other", "any-a16-build"))
        assertTrue(HookCompatibility.supports(36, "other", "SM-S948Q", "m3q", Android16Hooks.BUILD))
        assertTrue(HookCompatibility.supports(36, null, null, null, null))
        assertTrue(HookCompatibility.supports(37, "samsung", "SM-S948Q", "m3q", Android17Hooks.BUILD))
        assertTrue(HookCompatibility.supports(37, "samsung", "SM-S948Q", "m3q", "CP2A.260605.016.S948QOPS1BZK6"))
        assertTrue(HookCompatibility.supports(37, "samsung", "other", "other", "future-ota-build"))
        assertTrue(HookCompatibility.supports(37, "other", "SM-S948Q", "m3q", Android17Hooks.BUILD))
        assertTrue(HookCompatibility.supports(37, null, null, null, null))
    }

    @Test
    open fun olderSdkIsRejected() {
        assertEquals(HookCompatibility.Platform.UNSUPPORTED, HookCompatibility.platform(35))
        assertFalse(HookCompatibility.supports(35, "samsung", "SM-S948Q", "m3q", Android16Hooks.BUILD))
        assertFalse(HookCompatibility.supports(35, "other", "other", "other", "any"))
    }

    @Test
    open fun nativeSamsungDialogBindingsAreVersionSpecific() {
        val old = HookCompatibility.samsungDialog(36)
        assertEquals("M4.c", old!!.builderClass)
        assertEquals("f", old.createMethod)
        val current = HookCompatibility.samsungDialog(37)
        assertEquals("androidx.recyclerview.widget.g2", current!!.builderClass)
        assertEquals("h", current.createMethod)
    }
}

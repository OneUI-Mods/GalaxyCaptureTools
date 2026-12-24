package net.ryuya_dev.galaxycapture

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SamsungSettingsUiTest {
    @Test
    fun unrestrictedSettingsBlockReloadUntilFragmentIsDestroyed() {
        val owner = Any()
        assertTrue(SamsungSettingsUi.idleForHotReload())
        try {
            SamsungSettingsUi.attachFragment(owner, allowedSettings = null) { settings ->
                assertNull(settings)
                Any()
            }
            assertFalse(SamsungSettingsUi.idleForHotReload())
        } finally {
            SamsungSettingsUi.detachFragment(owner)
        }
        assertTrue(SamsungSettingsUi.idleForHotReload())
    }

    @Test
    fun reloadWaitsForTheLastFragmentRegardlessOfSettingsFilter() {
        val normal = Any()
        val limited = Any()
        val filter = setOf("secure_screenshot")
        try {
            SamsungSettingsUi.attachFragment(normal, null) { Any() }
            SamsungSettingsUi.attachFragment(limited, filter) { settings ->
                assertEquals(filter, settings)
                Any()
            }
            SamsungSettingsUi.detachFragment(normal)
            assertFalse(SamsungSettingsUi.idleForHotReload())
        } finally {
            SamsungSettingsUi.detachFragment(normal)
            SamsungSettingsUi.detachFragment(limited)
        }
        assertTrue(SamsungSettingsUi.idleForHotReload())
    }
}

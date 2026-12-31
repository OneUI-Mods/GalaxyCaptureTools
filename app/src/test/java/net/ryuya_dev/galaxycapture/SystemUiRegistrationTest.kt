package net.ryuya_dev.galaxycapture

import io.github.libxposed.api.error.HookFailedError
import net.ryuya_dev.galaxycapture.hook.HookCallback
import net.ryuya_dev.galaxycapture.hook.Hooks
import net.ryuya_dev.galaxycapture.hook.Reflect
import net.ryuya_dev.galaxycapture.hook.RegistrationTest
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class SystemUiRegistrationTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private val manager = "com.android.systemui.screenrecord.ScreenRecordPermissionContentManager"
    private val binder = "com.android.systemui.screenrecord.ScreenRecordPermissionViewBinder"

    @Test
    fun contentManagerHasPriorityWhenBothClassesExist() {
        val names = mutableListOf<String>()
        val result = AospRecordingUi.permissionClass { name ->
            names += name
            if (name == manager) String::class.java else Any::class.java
        }
        assertSame(String::class.java, result)
        assertEquals(listOf(manager), names)
    }

    @Test
    fun missingContentManagerFallsBackToViewBinder() {
        val names = mutableListOf<String>()
        val result = AospRecordingUi.permissionClass { name ->
            names += name
            if (name != binder) throw ClassNotFoundException(name)
            Any::class.java
        }
        assertSame(Any::class.java, result)
        assertEquals(listOf(manager, binder), names)
    }

    @Test
    fun missingPermissionClassesAndAudioDoNotBlockLaterRegistrations() {
        val registration = SystemUiRegistration()
        val loader = javaClass.classLoader
        assertNull(registration.install("permission") {
            AospRecordingUi.permissionClass { Class.forName(it, false, loader) }
        })
        assertNull(registration.install<Unit>("audio") { throw NoClassDefFoundError() })
        assertFalse(registration.installed)
        val indicator = Any()
        var castInstalled = false
        assertSame(indicator, RecordingIndicator.install(registration, { castInstalled = true }, { indicator }))
        assertTrue(castInstalled)
        assertTrue(registration.installed)
    }

    @Test
    fun missingCastControllersKeepRecorderHealthyAcrossRestarts() {
        val guard = temporaryFolder.newFile()
        val framework = RegistrationTest.Framework()
        Hooks.attach(framework.api(102))
        val loader = javaClass.classLoader
        val phone = "com.android.systemui.statusbar.phone"
        repeat(4) { attempt ->
            assertTrue(CrashGuard.beginAppAttempt(guard, 1, "systemui", nowMs = 1000L + attempt))
            val registration = SystemUiRegistration()
            registration.install("recorder") {
                Hooks.registerGroup {
                    methods(Recorder::class.java, "start", object : HookCallback() {})
                }
            }
            var chipAttempted = false
            val indicator = RecordingIndicator.install(registration, castIcon = {
                Reflect.findClass("$phone.SamsungCastIconController", loader)
            }, recordingChip = {
                chipAttempted = true
                Reflect.findClass("$phone.ongoingcast.SamsungOngoingCastController", loader)
            })
            assertTrue(chipAttempted)
            assertNull(indicator)
            assertTrue(registration.installed)
            if (registration.installed) CrashGuard.markAppHealthy(guard, 1, "systemui")
        }
        assertEquals(4, framework.registered.size)
        assertEquals(0, framework.unhooked)
    }

    @Test
    fun eachIndicatorCanSurviveFailureOfTheOther() {
        val castOnly = SystemUiRegistration()
        assertNull(RecordingIndicator.install<Any>(castOnly, {}, { throw HookFailedError("chip") }))
        assertTrue(castOnly.installed)

        val chipOnly = SystemUiRegistration()
        val chip = Any()
        assertSame(chip, RecordingIndicator.install(chipOnly, { throw HookFailedError("icon") }, { chip }))
        assertTrue(chipOnly.installed)
    }

    @Test
    fun incompleteGroupIsRolledBackAndDoesNotCountAsSuccess() {
        val framework = RegistrationTest.Framework()
        Hooks.attach(framework.api(102))
        val registration = SystemUiRegistration()
        registration.install("audio") {
            Hooks.registerGroup {
                constructors(Recorder::class.java, object : HookCallback() {})
                methods(Recorder::class.java, "missing", object : HookCallback() {})
            }
        }
        assertEquals(1, framework.unhooked)
        assertNull(RecordingIndicator.install<Any>(registration, { throw ClassNotFoundException() }, { null }))
        assertFalse(registration.installed)
        registration.install("standby") { Unit }
        assertTrue(registration.installed)
    }

    private class Recorder {
        fun start() = Unit
    }
}

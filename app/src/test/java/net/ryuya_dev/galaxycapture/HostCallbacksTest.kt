package net.ryuya_dev.galaxycapture

import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import org.junit.Assert.*
import org.junit.Test

open class HostCallbacksTest {
    fun interface Click {
        fun b(preference: Any?): Boolean
    }

    fun interface Change {
        fun onPreferenceChange(preference: Any?, value: Any?): Boolean
    }

    fun interface Switch {
        fun a(widget: Any?, checked: Boolean)
    }

    private class FixturePreference {
        fun interface RenamedClick {
            fun b(preference: FixturePreference): Boolean
        }

        fun interface Change {
            fun onPreferenceChange(preference: FixturePreference, value: Any): Boolean
        }

        fun interface OtherClick {
            fun a(preference: FixturePreference): Boolean
        }

        @Suppress("UNUSED_PARAMETER")
        fun setClick(listener: RenamedClick) = Unit

        @Suppress("UNUSED_PARAMETER")
        fun setChange(listener: Change) = Unit

        @Suppress("UNUSED_PARAMETER")
        fun setAmbiguous(listener: RenamedClick) = Unit

        @Suppress("UNUSED_PARAMETER")
        fun setAmbiguous(listener: OtherClick) = Unit

        @Suppress("UNUSED_PARAMETER")
        fun setExternal(listener: Runnable) = Unit

        fun c() = Unit
    }

    @Test
    fun verifiesListenerTypesWithoutDependingOnCallbackName() {
        val preference = FixturePreference::class.java
        val boolean = Boolean::class.javaPrimitiveType!!
        val click = HostCallbacks.findSetter(preference, "setClick", boolean, preference)
        assertEquals(FixturePreference.RenamedClick::class.java, click!!.parameterTypes.single())
        val change = HostCallbacks.findSetter(preference, "setChange", boolean, preference, Any::class.java)
        assertEquals(FixturePreference.Change::class.java, change!!.parameterTypes.single())
    }

    @Test
    fun rejectsMissingAmbiguousOrUntrustedRegistrationMethods() {
        val preference = FixturePreference::class.java
        val boolean = Boolean::class.javaPrimitiveType!!
        assertNull(HostCallbacks.findSetter(preference, "setClick", Void.TYPE, preference))
        assertNull(HostCallbacks.findSetter(preference, "setChange", boolean, preference))
        assertNull(HostCallbacks.findSetter(preference, "setAmbiguous", boolean, preference))
        assertNull(HostCallbacks.findSetter(preference, "setExternal", Void.TYPE))
        assertNull(HostCallbacks.findSetter(preference, "c", Void.TYPE, preference, boolean))
    }

    @Test
    open fun obfuscatedBooleanClickDoesNotReturnObjectMethodText() {
        val clicks = intArrayOf(0)
        val callback: HostCallbacksTest.Click? =
            HostCallbacks.create(
                javaClass.getClassLoader(),
                HostCallbacksTest.Click::class.java,
                InvocationHandler { p: Any?, m: Method?, args: Array<Any?>? ->
                    clicks[0]++
                    true
                },
            ) as HostCallbacksTest.Click?
        assertTrue(callback!!.b(Any()))
        assertEquals(1, clicks[0])
        assertTrue(callback == callback)
        assertFalse(callback == Any())
        assertEquals(System.identityHashCode(callback), callback.hashCode())
        assertNotNull(callback.toString())
        assertEquals(1, clicks[0])
    }

    @Test
    open fun nativeSwitchAndPreferenceValuesRetainTheirTypes() {
        val changed = booleanArrayOf(false)
        val toggle: HostCallbacksTest.Switch? =
            HostCallbacks.create(
                javaClass.getClassLoader(),
                HostCallbacksTest.Switch::class.java,
                InvocationHandler { p: Any?, m: Method?, args: Array<Any?>? ->
                    changed[0] = args!![1] as Boolean
                    null
                },
            ) as HostCallbacksTest.Switch?
        toggle!!.a(Any(), true)
        assertTrue(changed[0])
        val level: HostCallbacksTest.Change? =
            HostCallbacks.create(
                javaClass.getClassLoader(),
                HostCallbacksTest.Change::class.java,
                InvocationHandler { p: Any?, m: Method?, args: Array<Any?>? ->
                    args!![1] as Int == 25
                },
            ) as HostCallbacksTest.Change?
        assertTrue(level!!.onPreferenceChange(Any(), 25))
        assertFalse(level!!.onPreferenceChange(Any(), 30))
    }

    @Test
    open fun failedUiCallbackCannotCrashTheHostOrAcceptTheChange() {
        val callback: HostCallbacksTest.Click? =
            HostCallbacks.create(
                javaClass.getClassLoader(),
                HostCallbacksTest.Click::class.java,
                InvocationHandler { p: Any?, m: Method?, args: Array<Any?>? ->
                    throw IllegalStateException("Test callback failure")
                },
            ) as HostCallbacksTest.Click?
        assertFalse(callback!!.b(Any()))
    }
}

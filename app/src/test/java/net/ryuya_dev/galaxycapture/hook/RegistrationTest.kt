package net.ryuya_dev.galaxycapture.hook

import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.ExceptionMode
import io.github.libxposed.api.XposedInterface.HookBuilder
import io.github.libxposed.api.XposedInterface.HookHandle
import java.lang.reflect.Constructor
import java.lang.reflect.Executable
import java.lang.reflect.InvocationHandler
import java.lang.reflect.Method
import java.lang.reflect.Proxy
import java.util.ArrayList
import java.util.HashSet
import java.util.function.Consumer
import kotlin.jvm.JvmField
import org.junit.Assert.*
import org.junit.Test

open class RegistrationTest {
    open class Sample {
        constructor()

        constructor(n: Int)

        open fun selected() {}

        open fun selected(n: Int) {}

        open fun untouched() {}

        open fun label(): String = "original"
    }

    open class Framework {
        @JvmField val registered: MutableList<Executable?> = ArrayList<Executable?>()
        val hookers = mutableListOf<XposedInterface.Hooker>()
        val unhookedMembers = mutableListOf<Executable?>()
        val deoptimized = mutableListOf<Executable>()
        var allowDeopt = true
        @JvmField var unhooked: Int = 0
        @JvmField var failAt: Int = -1
        @JvmField val ids: MutableList<String?> = ArrayList<String?>()

        open fun api(version: Int): XposedInterface {
            return Proxy.newProxyInstance(
                javaClass.getClassLoader(),
                arrayOf<Class<*>>(XposedInterface::class.java),
                InvocationHandler { o: Any?, m: Method, a: Array<Any?>? ->
                    if (m!!.getName() == "getApiVersion") return@InvocationHandler version
                    if (m!!.getName() == "log") return@InvocationHandler null
                    if (m.name == "deoptimize") {
                        deoptimized.add(a!![0] as Executable)
                        return@InvocationHandler allowDeopt
                    }
                    if (m!!.getName() == "hook") {
                        val target: Executable? = a!![0] as Executable?
                        return@InvocationHandler Proxy.newProxyInstance(
                            javaClass.getClassLoader(),
                            arrayOf<Class<*>>(HookBuilder::class.java),
                            InvocationHandler { builder: Any?, method: Method, args: Array<Any?>? ->
                                if (method!!.getName() == "setExceptionMode") {
                                    assertEquals(ExceptionMode.PASSTHROUGH, args!![0])
                                    return@InvocationHandler builder
                                }
                                if (method!!.getName() == "setId") {
                                    ids.add(args!![0] as String?)
                                    return@InvocationHandler builder
                                }
                                if (method!!.getName() == "intercept") {
                                    check(registered.size != failAt) {
                                        "simulated registration failure"
                                    }
                                    registered.add(target)
                                    hookers.add(args!![0] as XposedInterface.Hooker)
                                    return@InvocationHandler Proxy.newProxyInstance(
                                        javaClass.getClassLoader(),
                                        arrayOf<Class<*>>(HookHandle::class.java),
                                        InvocationHandler {
                                            handle: Any?,
                                            operation: Method,
                                            arguments: Array<Any?>? ->
                                            if (operation!!.getName() == "unhook") {
                                                unhooked++
                                                unhookedMembers.add(target)
                                                return@InvocationHandler null
                                            }
                                            if (operation!!.getName() == "getExecutable")
                                                return@InvocationHandler target
                                            null
                                        },
                                    )
                                }
                                builder
                            },
                        )
                    }
                    throw UnsupportedOperationException(m!!.getName())
                },
            ) as XposedInterface
        }
    }

    @Test
    open fun registersOnlyNamedOverloadsAndUnhooksOnlyOwnHandles() {
        val f = RegistrationTest.Framework()
        Hooks.attach(f.api(102)!!)
        val handles =
            Hooks.hookAllMethods(
                RegistrationTest.Sample::class.java,
                "selected",
                object : HookCallback() {},
            )
        assertEquals(2, f.registered.size)
        assertEquals(2, handles.size)
        assertTrue(f.registered.stream().allMatch { m: Executable? -> m!!.getName() == "selected" })
        handles.forEach(Consumer { handle -> handle.unhook() })
        assertEquals(2, f.unhooked)
        assertEquals(2, HashSet<String?>(f.ids).size)
    }

    @Test
    open fun partialRegistrationFailureRollsBackInstalledMembers() {
        val f = RegistrationTest.Framework()
        f.failAt = 1
        Hooks.attach(f.api(102)!!)
        try {
            Hooks.hookAllMethods(
                RegistrationTest.Sample::class.java,
                "selected",
                object : HookCallback() {},
            )
            fail()
        } catch (expected: IllegalStateException) {}
        assertEquals(1, f.unhooked)
    }

    @Test
    fun failedBatchUnhooksMembersInReverseOrder() {
        val framework = Framework()
        framework.failAt = 2
        Hooks.attach(framework.api(102))
        val type = Sample::class.java
        val first = type.getDeclaredConstructor()
        val second = type.getDeclaredMethod("selected")
        val callback = object : HookCallback() {}
        assertThrows(IllegalStateException::class.java) {
            Hooks.registerHooks { register ->
                register(first, callback)
                register(second, callback)
                register(type.getDeclaredMethod("untouched"), callback)
            }
        }
        assertEquals(listOf(second, first), framework.unhookedMembers)
    }

    @Test
    fun declinedRetirementKeepsCallbacksAndSuccessfulRetirementBypassesThem() {
        val framework = Framework()
        Hooks.attach(framework.api(102))
        Hooks.trackForHotReload()
        val sample = Sample()
        val target = Sample::class.java.getDeclaredMethod("label")
        var callbacks = 0
        var originalCalls = 0
        var retiredDuringCallback = false
        val callback = object : HookCallback() {
            override fun beforeHookedMethod(param: MethodHookParam) {
                callbacks++
                retiredDuringCallback = Hooks.tryRetire { true }
                param.setResult("hooked")
            }
        }
        Hooks.hook(target, callback)
        val hooker = framework.hookers.single()
        val chain = Proxy.newProxyInstance(
            javaClass.classLoader,
            arrayOf(XposedInterface.Chain::class.java),
        ) { _, method, args ->
            when (method.name) {
                "getExecutable" -> target
                "getThisObject" -> sample
                "getArgs" -> emptyList<Any?>()
                "proceed" -> {
                    assertTrue(args.isNullOrEmpty())
                    originalCalls++
                    sample.label()
                }
                else -> error(method.name)
            }
        } as XposedInterface.Chain

        assertFalse(Hooks.tryRetire { false })
        assertEquals("hooked", hooker.intercept(chain))
        assertFalse(retiredDuringCallback)
        assertEquals(1, callbacks)
        assertEquals(0, originalCalls)

        val failure = IllegalStateException("save failed")
        assertSame(failure, assertThrows(IllegalStateException::class.java) {
            Hooks.tryRetire { throw failure }
        })
        assertEquals("hooked", hooker.intercept(chain))

        assertTrue(Hooks.tryRetire { true })
        assertEquals("original", hooker.intercept(chain))
        assertEquals(2, callbacks)
        assertEquals(1, originalCalls)

        val next = Framework()
        Hooks.attach(next.api(102))
        Hooks.trackForHotReload()
        Hooks.hook(target, callback)
        assertEquals("hooked", next.hookers.single().intercept(chain))
    }

    @Test
    open fun constructorRegistrationUsesModernHandles() {
        val f = RegistrationTest.Framework()
        Hooks.attach(f.api(102)!!)
        val handles =
            Hooks.hookAllConstructors(
                RegistrationTest.Sample::class.java,
                object : HookCallback() {},
            )
        assertEquals(2, handles.size)
        assertTrue(f.registered.stream().allMatch { m: Executable? -> m is Constructor<*> })
    }

    @Test
    fun appSessionRecordsOnlySuccessfullyHookedMethodsAndRetiresOnReplacement() {
        val framework = Framework()
        Hooks.attach(framework.api(102))
        val type = Sample::class.java
        val callback = object : HookCallback() {}
        val session = Hooks.beginDeoptSession(type.classLoader!!, "capture_sample")
        try {
            Hooks.hook(type.getDeclaredConstructor(), callback)
            Hooks.hook(type.getDeclaredMethod("selected"), callback)
            framework.failAt = framework.registered.size
            assertThrows(IllegalStateException::class.java) {
                Hooks.hook(type.getDeclaredMethod("untouched"), callback)
            }
            assertEquals(1, session.recordedMethodCount)
            val next = Hooks.beginDeoptSession(type.classLoader!!, "capture_next")
            session.record(type.getDeclaredMethod("untouched"))
            assertEquals(1, session.recordedMethodCount)
            assertEquals(0, next.recordedMethodCount)
        } finally {
            Hooks.retireDeoptSession()
        }
    }

    @Test
    fun appSessionDeduplicatesDeoptAndPreservesFailureChecks() {
        val framework = Framework()
        Hooks.attach(framework.api(102))
        val method = Sample::class.java.getDeclaredMethod("selected")
        Hooks.beginDeoptSession(Sample::class.java.classLoader!!, "capture_sample")
        try {
            Hooks.deoptimize(method)
            Hooks.deoptimize(method)
            assertEquals(listOf(method), framework.deoptimized)
            framework.allowDeopt = false
            assertThrows(IllegalStateException::class.java) {
                Hooks.deoptimize(Sample::class.java.getDeclaredMethod("untouched"))
            }
        } finally {
            Hooks.retireDeoptSession()
        }
        assertThrows(IllegalStateException::class.java) { Hooks.deoptimize(method) }
    }

    @Test
    fun layerOneCollectsDeclaringClassesOnlyDuringRegistration() {
        val framework = Framework()
        Hooks.attach(framework.api(102))
        val type = Sample::class.java
        val classes = Hooks.collectHookedClasses {
            Hooks.hookAllMethods(type, "selected", object : HookCallback() {})
            Hooks.hookAllConstructors(type, object : HookCallback() {})
        }
        assertEquals(setOf(type), classes)
        assertTrue(Hooks.collectHookedClasses {}.isEmpty())
        val count = Hooks.deoptimizeClassesLayer1(*classes.toTypedArray())
        assertTrue(count > 0)
        assertEquals(count, framework.deoptimized.size)
        assertTrue(framework.deoptimized.contains(type.getDeclaredMethod("untouched")))
        assertTrue(framework.deoptimized.contains(type.getDeclaredConstructor()))
    }

    @Test
    open fun olderModernApiIsRejected() {
        val f = RegistrationTest.Framework()
        try {
            Hooks.attach(f.api(101)!!)
            fail()
        } catch (expected: IllegalStateException) {}
    }
}

package net.ryuya_dev.galaxycapture.hook

import android.content.Context
import android.content.pm.ApplicationInfo
import dev.ryuya.xposedkit.AutoDeoptSession
import dev.ryuya.xposedkit.InlineDeoptimizer
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import net.ryuya_dev.galaxycapture.BuildConfig
import net.ryuya_dev.galaxycapture.compat.compatibleName
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.locks.ReentrantReadWriteLock

/** 現在接続している API 102 のフレームワークにフックと最適化解除の処理を紐付ける。 */
object Hooks {
    @Volatile private var framework: XposedInterface? = null
    @Volatile private var moduleInfo: ApplicationInfo? = null
    @Volatile private var deoptSession: AutoDeoptSession? = null
    private val hookedClasses = ThreadLocal<MutableSet<Class<*>>>()
    private val ids = AtomicLong()
    private val dispatch = ReentrantReadWriteLock()
    @Volatile private var managed = false
    @Volatile private var retired = false

    fun trackForHotReload() { managed = true }

    fun tryRetire(saveAndStop: () -> Boolean): Boolean {
        val write = dispatch.writeLock()
        if (!write.tryLock()) return false
        try {
            if (!saveAndStop()) return false
            retired = true
            return true
        } finally {
            write.unlock()
        }
    }

    @JvmStatic
    fun attach(api: XposedInterface) {
        check(api.apiVersion >= 102) { "libxposed API 102 required" }
        moduleInfo = (api as? XposedModule)?.moduleApplicationInfo
        framework = api
        api.log(4, "GalaxyModule", "libxposed API 102 attached")
    }

    @kotlin.jvm.JvmStatic
    private fun api(): XposedInterface =
        checkNotNull(framework) { "Modern hook framework not attached" }

    @Synchronized
    fun beginDeoptSession(loader: ClassLoader, feature: String): AutoDeoptSession {
        retireDeoptSession()
        return AutoDeoptSession(
            module = api(),
            loader = loader,
            moduleInfo = moduleInfo,
            moduleVersion = BuildConfig.VERSION_CODE,
            feature = feature,
            logTag = "GalaxyCapture",
            onDiagnostic = { _, msg -> log("AUTO_DEOPT $msg") },
            onError = { msg, err -> log("AUTO_DEOPT_ERR $msg: ${err.javaClass.simpleName}") },
        ).also { deoptSession = it }
    }

    fun scheduleDeopt(context: Context) {
        deoptSession?.scheduleCallGraph(context)
    }

    @Synchronized
    fun retireDeoptSession() {
        deoptSession?.retire()
        deoptSession = null
    }

    /** 同期登録中のスレッドだけで宣言クラスを収集し、登録に失敗した場合も参照を解放する。 */
    fun collectHookedClasses(install: () -> Unit): Set<Class<*>> {
        val classes = linkedSetOf<Class<*>>()
        hookedClasses.set(classes)
        try {
            install()
            return classes
        } finally {
            hookedClasses.remove()
        }
    }

    /** システムサーバーではリフレクションによる第1層に限定し、DexKit を読み込まない。 */
    fun deoptimizeClassesLayer1(vararg classes: Class<*>): Int =
        InlineDeoptimizer.deoptimizeClasses(api(), *classes)

    @JvmStatic
    fun hook(method: Executable, callback: HookCallback): HookCallback.Unhook =
        HookCallback.Unhook(
            api()
                .hook(method)
                .setExceptionMode(XposedInterface.ExceptionMode.PASSTHROUGH)
                .setId("galaxy-${ids.incrementAndGet()}")
                .intercept { chain ->
                    if (!managed) callback.intercept(chain)
                    else if (retired) chain.proceed()
                    else {
                        val read = dispatch.readLock()
                        read.lock()
                        try {
                            if (retired) chain.proceed() else callback.intercept(chain)
                        } finally {
                            read.unlock()
                        }
                    }
                }
        ).also {
            if (method is Method) deoptSession?.record(method)
            hookedClasses.get()?.add(method.declaringClass)
        }

    @JvmStatic
    fun hookAllMethods(
        type: Class<*>,
        name: String?,
        callback: HookCallback,
    ): MutableSet<HookCallback.Unhook> {
        val installed = linkedSetOf<HookCallback.Unhook>()
        try {
            for (method in type.declaredMethods) if (method.compatibleName() == name)
                installed += hook(method, callback)
            return installed
        } catch (error: Throwable) {
            installed.forEach { it.unhook() }
            throw error
        }
    }

    @JvmStatic
    fun hookAllConstructors(
        type: Class<*>,
        callback: HookCallback,
    ): MutableSet<HookCallback.Unhook> {
        val installed = linkedSetOf<HookCallback.Unhook>()
        try {
            for (constructor in type.declaredConstructors) installed += hook(constructor, callback)
            return installed
        } catch (error: Throwable) {
            installed.forEach { it.unhook() }
            throw error
        }
    }

    @JvmStatic
    fun deoptimize(method: Executable) {
        val session = deoptSession
        if (session == null) {
            check(api().deoptimize(method)) { "Could not deoptimize $method" }
            return
        }
        // 呼び出し元の解析前に既知の対象を処理する。試行済みの対象は成功件数に含まれない。
        synchronized(session) {
            val attempts = session.attemptedCount
            val successes = session.deoptimizeSync(listOf(method))
            check(successes > 0 || session.attemptedCount == attempts) { "Could not deoptimize $method" }
        }
    }

    @JvmStatic
    fun log(message: String) {
        framework?.log(4, "GalaxyModule", message)
    }

    @JvmStatic
    fun log(error: Throwable) {
        framework?.log(6, "GalaxyModule", error.toString(), error)
    }
}

package net.ryuya_dev.galaxycapture.hook

import android.content.Context
import android.content.pm.ApplicationInfo
import dev.ryuya.xposedkit.AutoDeoptSession
import dev.ryuya.xposedkit.HookTransaction
import dev.ryuya.xposedkit.HotReloadGate
import dev.ryuya.xposedkit.InlineDeoptimizer
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedModule
import net.ryuya_dev.galaxycapture.BuildConfig
import net.ryuya_dev.galaxycapture.compat.compatibleName
import java.lang.reflect.Executable
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicLong

/** 現在接続している API 102 のフレームワークにフックと最適化解除の処理を紐付ける。 */
object Hooks {
    @Volatile private var framework: XposedInterface? = null
    @Volatile private var moduleInfo: ApplicationInfo? = null
    @Volatile private var deoptSession: AutoDeoptSession? = null
    private val hookedClasses = ThreadLocal<MutableSet<Class<*>>>()
    private val ids = AtomicLong()
    @Volatile private var reloadGate = HotReloadGate()

    private object RetireDeclined : RuntimeException(null, null, false, false)

    fun trackForHotReload() = reloadGate.track()

    /** 保存を辞退した場合だけ稼働を継続して false を返し、実際の保存エラーは呼び出し元へ伝える。 */
    fun tryRetire(saveAndStop: () -> Boolean): Boolean = try {
        reloadGate.tryRetire {
            if (!saveAndStop()) throw RetireDeclined
        }
    } catch (_: RetireDeclined) {
        false
    }

    @JvmStatic
    fun attach(api: XposedInterface) {
        check(api.apiVersion >= 102) { "libxposed API 102 required" }
        moduleInfo = (api as? XposedModule)?.moduleApplicationInfo
        reloadGate = HotReloadGate()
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
                .intercept { chain -> reloadGate.invoke(chain) { callback.intercept(chain) } }
        ).also {
            if (method is Method) deoptSession?.record(method)
            hookedClasses.get()?.add(method.declaringClass)
        }

    /** 一括登録に失敗した場合は、登録済みのフックを逆順で解除する。 */
    internal fun registerHooks(
        install: (register: (Executable, HookCallback) -> Unit) -> Unit,
    ): MutableSet<HookCallback.Unhook> {
        val transaction = HookTransaction { error -> log(error) }
        val installed = linkedSetOf<HookCallback.Unhook>()
        try {
            install { method, callback ->
                val unhook = hook(method, callback)
                transaction.addCleanup { unhook.unhook() }
                installed += unhook
            }
            transaction.commit()
            return installed
        } catch (error: Throwable) {
            transaction.rollback()
            throw error
        }
    }

    /** 機能内の必須メソッドが一つでも欠けたら、その機能の登録だけを取り消す。 */
    internal fun registerGroup(install: HookGroup.() -> Unit) {
        registerHooks { register -> HookGroup(register).install() }
    }

    internal class HookGroup(private val register: (Executable, HookCallback) -> Unit) {
        fun methods(type: Class<*>, name: String, callback: HookCallback) {
            val targets = type.declaredMethods.filter { it.compatibleName() == name }
            check(targets.isNotEmpty()) { "Method unavailable: ${type.name}.$name" }
            targets.forEach { register(it, callback) }
        }

        fun constructors(type: Class<*>, callback: HookCallback) {
            val targets = type.declaredConstructors
            check(targets.isNotEmpty()) { "Constructor unavailable: ${type.name}" }
            targets.forEach { register(it, callback) }
        }
    }

    @JvmStatic
    fun hookAllMethods(
        type: Class<*>,
        name: String?,
        callback: HookCallback,
    ): MutableSet<HookCallback.Unhook> = registerHooks { register ->
        for (method in type.declaredMethods) {
            if (method.compatibleName() == name) register(method, callback)
        }
    }

    @JvmStatic
    fun hookAllConstructors(
        type: Class<*>,
        callback: HookCallback,
    ): MutableSet<HookCallback.Unhook> = registerHooks { register ->
        for (constructor in type.declaredConstructors) register(constructor, callback)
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

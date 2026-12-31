package net.ryuya_dev.galaxycapture

import android.app.Application
import android.content.Context
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.Process
import dev.ryuya.xposedkit.PendingOldHooks
import dev.ryuya.xposedkit.ProcessGuards
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface.HotReloadedParam
import io.github.libxposed.api.XposedModuleInterface.HotReloadingParam
import io.github.libxposed.api.XposedModuleInterface.ModuleLoadedParam
import io.github.libxposed.api.XposedModuleInterface.PackageReadyParam
import io.github.libxposed.api.XposedModuleInterface.SystemServerStartingParam
import net.ryuya_dev.galaxycapture.compat.DexRuntimeCache
import net.ryuya_dev.galaxycapture.compat.DexSymbols
import net.ryuya_dev.galaxycapture.hook.HookCallback
import net.ryuya_dev.galaxycapture.hook.HookCallback.MethodHookParam
import net.ryuya_dev.galaxycapture.hook.Hooks
import net.ryuya_dev.galaxycapture.hook.Reflect
import net.ryuya_dev.galaxycapture.startup.FirstUnlockGate
import java.lang.reflect.Method
import java.util.concurrent.CompletableFuture

class HookEntry : XposedModule() {
    private val firstUnlock = FirstUnlockGate()
    private val pendingOldHooks = PendingOldHooks { error ->
        Hooks.log("GalaxyCapture old hook cleanup: ${error.javaClass.simpleName}")
    }
    private val main = Handler(Looper.getMainLooper())
    private var samsungRuntime: HookRuntime? = null
    private var recorderOwners: SamsungRecorderOwners? = null
    private var systemUiRuntime: HookRuntime? = null
    private var earlyChips: RightRecordingIndicator.EarlyChips? = null
    private var recordingIndicator: RightRecordingIndicator? = null
    private var systemServer = false
    private var isHotReload = false
    private var appAttachMethod: Method? = null
    private var appRegistrationContext: Context? = null
    private var appBlocked = false
    private var appAttemptEpoch = 0L

    private fun startupEpoch() = CrashGuard.startupEpoch {
        getRemotePreferences(CrashGuard.REMOTE_GROUP).getLong(CrashGuard.RESET_EPOCH, CrashGuard.INITIAL_EPOCH)
    }

    @Volatile private var frameworkState: Array<*>? = null
    @Volatile private var frameworkRecovery: Array<*>? = null
    private var reconnectState: Array<*>? = null
    @Volatile private var workerState: Array<*>? = null
    @Volatile private var screenshotRuntime: HookRuntime? = null

    override fun onModuleLoaded(p: ModuleLoadedParam) {
        Hooks.attach(this)
        systemServer = p.isSystemServer
        if (!systemServer) DexRuntimeCache.configureModule(moduleApplicationInfo)
    }

    override fun onHotReloading(param: HotReloadingParam): Boolean {
        if (systemServer) return retireFramework(param)
        val process = Application.getProcessName()
        if (isProcessOf(process, SYSTEM_UI) && !SystemScreenshotStandby.isDedicatedScreenshotProcess())
            return retireSystemUi(param)
        if (isProcessOf(process, SAMSUNG_CAPTURE) && process != ScreenshotAnalysisQuota.WORKER_PROCESS)
            return retireSamsungHost(param)
        val state = workerState ?: return false
        val retired = when {
            process == ScreenshotAnalysisQuota.WORKER_PROCESS ->
                ScreenshotAnalysisQuota.tryRetireHook { param.setSavedInstanceState(state) }
            SystemScreenshotStandby.isDedicatedScreenshotProcess() -> {
                val runtime = screenshotRuntime ?: return false
                runtime.tryRetireStandby { param.setSavedInstanceState(state) }
            }
            else -> false
        }
        if (retired) Hooks.retireDeoptSession()
        return retired
    }

    override fun onHotReloaded(param: HotReloadedParam) {
        pendingOldHooks.track(param.oldHookHandles)
        pendingOldHooks.unhookAfter {
            val state = requireNotNull(param.savedInstanceState as? Array<*>)
            val context = requireNotNull(state.getOrNull(0) as? Context)
            val loader = requireNotNull(state.getOrNull(1) as? ClassLoader)
            isHotReload = true
            onModuleLoaded(param)
            if (param.isSystemServer) {
                frameworkRecovery = state
                installFrameworkHooks(loader)
                startFrameworkRuntime(context, loader)
                frameworkRecovery = null
                return@unhookAfter
            }
            check(param.processName == Application.getProcessName())
            when {
                param.processName == ScreenshotAnalysisQuota.WORKER_PROCESS -> check(installAnalysisWorker(context, loader))
                SystemScreenshotStandby.isDedicatedScreenshotProcess() -> installScreenshotWorker(context, loader)
                isProcessOf(param.processName, SYSTEM_UI) -> {
                    check(context.packageName == SYSTEM_UI)
                    reconnectAfterDiscovery(context, state) {
                        installSystemUi(context, context.classLoader, state.getOrNull(2))
                    }
                    return
                }
                isProcessOf(param.processName, SAMSUNG_CAPTURE) -> {
                    check(context.packageName == SAMSUNG_CAPTURE)
                    val process = param.processName
                    val olderHost = olderSamsungProcess(context.packageName, process)
                    val recordingProcess = process == SamsungRecorderOwners.PROCESS
                    reconnectAfterDiscovery(context, state, waitForDiscovery = !olderHost, beforeDiscovery = {
                        if (recordingProcess) {
                            check(beginAppHooks(context, loader))
                            check(trackRecorder(context, loader))
                        }
                    }) {
                        if (olderHost) {
                            installOlderSamsungHost(context, loader)
                        } else if (
                            !HookCompatibility.isCurrentSupported() &&
                                !DexSymbols.provenTarget(context.classLoader)
                        ) {
                            if (process == SAMSUNG_CAPTURE) {
                                installScreenshotIdleTrimOnly(context, context.classLoader)
                            } else if (recordingProcess) {
                                finishAppHooks(context, installed = recorderOwners != null)
                            }
                        } else {
                            if (!recordingProcess) check(samsungRecordingIsSeparate(context))
                            check(installSamsungHost(context, context.classLoader, recordingProcess))
                        }
                    }
                    return
                }
                else -> error("Unsupported capture host")
            }
        }
        reportHotUpdate()
    }

    private fun reconnectAfterDiscovery(
        context: Context,
        state: Array<*>,
        waitForDiscovery: Boolean = true,
        beforeDiscovery: () -> Unit = {},
        reconnect: () -> Unit,
    ) {
        check(MainThreadReload.run(main) {
            reconnectState = state
            pendingOldHooks.unhookAll()
            beforeDiscovery()
            val restore = restore@{
                if (reconnectState !== state) return@restore
                runCatching {
                    reconnect()
                    reconnectState = null
                    reportHotUpdate()
                }.onFailure { error -> Hooks.log("GalaxyCapture hot reload failed: $error") }
                Unit
            }
            if (waitForDiscovery) DexSymbols.whenPrepared(context, requireProof = true, action = restore)
            else restore()
            true
        }) { "Capture host main thread was unavailable" }
    }

    private fun reportHotUpdate() {
        Hooks.log("ONEUI_MODS_HOT_RELOAD package=${BuildConfig.APPLICATION_ID} " +
            "version=${BuildConfig.VERSION_CODE} pid=${Process.myPid()}")
    }

    /** 録画サービスの先行監視と、互換性の確認後に行う本登録で試行とセッションを共有する。 */
    private fun beginAppHooks(context: Context, loader: ClassLoader): Boolean {
        if (appBlocked) return false
        if (appRegistrationContext != null) return true
        val process = Application.getProcessName()
        if (!isHotReload) appAttemptEpoch = startupEpoch()
        if (!isHotReload && !CrashGuard.beginAppAttempt(context, resetEpoch = appAttemptEpoch)) {
            appBlocked = true
            Hooks.log("GalaxyCapture CrashGuard blocked hooks for $process")
            return false
        }
        val session = Hooks.beginDeoptSession(loader, "capture_${HostGuard.sanitizeProcessName(process)}")
        // ホストの Context を取得するために先行登録したフックも解析対象に含める。
        appAttachMethod?.let(session::record)
        appAttachMethod = null
        appRegistrationContext = context
        return true
    }

    private fun finishAppHooks(
        context: Context,
        installed: Boolean = true,
        idleTrim: CompletableFuture<Boolean>? = null,
    ) {
        val guardContext = checkNotNull(appRegistrationContext)
        val epoch = appAttemptEpoch
        appRegistrationContext = null
        fun finish(success: Boolean) {
            if (!success) {
                Hooks.retireDeoptSession()
                return
            }
            if (!isHotReload) CrashGuard.markAppHealthy(guardContext, resetEpoch = epoch)
            Hooks.scheduleDeopt(context)
        }
        // 待機時の GPU 解放は別スレッドで登録するため、その結果も揃ってから一度だけ解析する。
        if (idleTrim == null) finish(installed)
        else idleTrim.thenAccept { ready -> finish(installed || ready) }
    }

    private fun retireSamsungHost(param: HotReloadingParam): Boolean =
        MainThreadReload.run(main) retire@{
            val runtime = samsungRuntime
            val state = workerState ?: reconnectState ?: return@retire false
            val retired = Hooks.tryRetire {
                if (!SamsungSettingsUi.idleForHotReload()) return@tryRetire false
                val recordingProcess = Application.getProcessName() == SamsungRecorderOwners.PROCESS
                if (!SamsungRecorderOwners.canRetire(recordingProcess, recorderOwners?.idle())) return@tryRetire false
                if (runtime == null) {
                    param.setSavedInstanceState(state)
                    true
                } else {
                    !SamsungSelection.ownsRecordingState() &&
                        !SamsungRecordingUi.hasAttachedPopup() && runtime.tryPauseWorker {
                            if (runtime.guard.canRetire()) {
                                param.setSavedInstanceState(state)
                                true
                            } else {
                                false
                            }
                        }
                }
            }
            if (!retired) return@retire false
            Hooks.retireDeoptSession()
            if (runtime != null) {
                runtime.closeRetiredWorker()
                SamsungRecordingUi.retire()
            }
            DexSymbols.detachObserver()
            recorderOwners = null
            samsungRuntime = null
            workerState = null
            reconnectState = null
            true
        }

    private fun samsungRecordingIsSeparate(context: Context): Boolean {
        if (context.packageName != SAMSUNG_CAPTURE) return false
        val services = SamsungRecorderOwners.installedServices(context)
        return services.isNotEmpty() && services.all { it.processName == SamsungRecorderOwners.PROCESS }
    }

    private fun trackRecorder(context: Context, loader: ClassLoader): Boolean {
        Hooks.trackForHotReload()
        return try {
            recorderOwners = SamsungRecorderOwners.start(context, loader)
            recorderOwners != null
        } catch (error: Throwable) {
            Hooks.log("GalaxyCapture recorder lifetime unavailable: ${error.javaClass.simpleName}")
            false
        }
    }

    /** 登録が完了するまでワーカーの所有権を保ち、途中の例外では必ず解放する。 */
    private inline fun <T> installRuntime(
        context: Context,
        host: String,
        configureSymbols: Boolean = true,
        install: (HookRuntime) -> T,
    ): T {
        var runtime: HookRuntime? = null
        try {
            runtime = HookRuntime(context, host, configureSymbols)
            return install(runtime)
        } catch (error: Throwable) {
            runtime?.abortInitialization()
            if (appRegistrationContext != null) finishAppHooks(context, installed = false)
            throw error
        }
    }

    private fun finishSamsung(
        runtime: HookRuntime,
        ready: Boolean,
        idleTrim: CompletableFuture<Boolean>?,
        updatable: Boolean,
        loader: ClassLoader?,
    ): Boolean {
        if (updatable) {
            workerState = arrayOf(runtime.context, loader)
            samsungRuntime = runtime
        }
        finishAppHooks(runtime.context, ready, idleTrim)
        if (!ready) {
            if (idleTrim == null) runtime.abortInitialization()
            else idleTrim.thenAccept { installed -> if (!installed) runtime.abortInitialization() }
        }
        return ready || idleTrim != null
    }

    /** 録画側の契約が未解決でも独立して確認できた待機時の GPU 解放を有効にする。 */
    private fun installScreenshotIdleTrimOnly(context: Context, loader: ClassLoader) {
        if (!beginAppHooks(context, loader)) return
        Hooks.trackForHotReload()
        installRuntime(context, "samsung") { runtime ->
            finishSamsung(runtime, false, SamsungCaptureIdleTrim.install(runtime, loader), true, loader)
        }
    }

    private fun installSamsungHost(
        context: Context,
        loader: ClassLoader?,
        recordingProcess: Boolean,
        updatable: Boolean = true,
    ): Boolean {
        if (!beginAppHooks(context, loader ?: context.classLoader)) return false
        if (updatable) {
            if (recordingProcess) checkNotNull(recorderOwners)
            Hooks.trackForHotReload()
        }
        return installRuntime(context, "samsung") { runtime ->
            val idleTrim = if (!recordingProcess) SamsungCaptureIdleTrim.install(runtime, loader) else null
            val ready = try {
                val screenshotHooksReady = SamsungSelection.installRecorder(runtime, loader)
                recordingProcess || screenshotHooksReady
            } catch (error: Throwable) {
                if (idleTrim != null) {
                    Hooks.log("GalaxyCapture recorder hooks skipped: " + error.javaClass.simpleName)
                } else runtime.fail(error)
                false
            }
            finishSamsung(runtime, ready, idleTrim, updatable, loader)
        }
    }

    private fun projectionIdle(context: Context): Boolean = runCatching {
        val manager = requireNotNull(context.getSystemService(Context.MEDIA_PROJECTION_SERVICE))
        // 公開 API は通信失敗時にも null を返すため、サービスに直接問い合わせて誤判定を防ぐ。
        val service = requireNotNull(Reflect.getObjectField(manager, "mService"))
        Reflect.callMethod(service, "getActiveProjectionInfo") == null
    }.getOrDefault(false)

    private fun retireSystemUi(param: HotReloadingParam): Boolean {
        val state = workerState ?: reconnectState ?: return false
        val context = state.getOrNull(0) as? Context ?: return false
        if (!projectionIdle(context)) return false
        return MainThreadReload.run(main) retire@{
            val runtime = systemUiRuntime
            val indicator = recordingIndicator
            if (!Hooks.tryRetire {
                    if (runtime == null) {
                        param.setSavedInstanceState(state)
                        true
                    } else {
                        indicator?.canRetire() != false && AospRecordingUi.idleForHotReload() &&
                            runtime.tryPauseWorker {
                                if (!runtime.guard.canRetire()) false
                                else {
                                    param.setSavedInstanceState(arrayOf(context, state[1], indicator?.stateForReload()))
                                    true
                                }
                            }
                    }
                }) return@retire false
            Hooks.retireDeoptSession()
            runtime?.closeRetiredWorker()
            indicator?.close()
            DexSymbols.detachObserver()
            recordingIndicator = null
            systemUiRuntime = null
            workerState = null
            reconnectState = null
            true
        }
    }

    private fun installSystemUi(context: Context, loader: ClassLoader?, previous: Any?) {
        if (!beginAppHooks(context, loader ?: context.classLoader)) return
        val process = Application.getProcessName()
        val updatable = loader != null && context.packageName == SYSTEM_UI && isProcessOf(process, SYSTEM_UI)
        if (updatable) {
            Hooks.trackForHotReload()
            workerState = arrayOf(context, loader, previous)
        }
        val chips = earlyChips?.take() ?: previous
        earlyChips = null
        installRuntime(context, "systemui") { runtime ->
            val registration = SystemUiRegistration()
            // 待機処理が登録されない子プロセスでは、実際の録画フックだけで判定する。
            if (updatable && process == SYSTEM_UI) {
                registration.install("Samsung screenshot standby") { SamsungCaptureStandby.install(runtime) }
                registration.install("SystemUI screenshot standby") { SystemScreenshotStandby.install(runtime) }
            }
            val indicator = SamsungSelection.installSystemUi(runtime, loader, chips, registration)
            if (!registration.installed) {
                runtime.abortInitialization()
            } else if (updatable) {
                recordingIndicator = indicator
                systemUiRuntime = runtime
                workerState = arrayOf(context, loader)
            }
            finishAppHooks(context, installed = registration.installed)
        }
    }

    private fun retireFramework(param: HotReloadingParam): Boolean {
        val state = frameworkState ?: frameworkRecovery ?: return false
        val context = state.getOrNull(0) as? Context ?: return false
        // モジュールが管理していない純正の画面共有も確認する。
        if (!projectionIdle(context)) return false
        val runtime = FrameworkHooks.runtime
        if (!Hooks.tryRetire {
                if (runtime == null) {
                    param.setSavedInstanceState(state)
                    true
                } else {
                    FrameworkHooks.idleForHotReload() && runtime.tryPauseWorker {
                        if (runtime.guard.canRetire() && CaptureTargets.idleForHotReload()) {
                            param.setSavedInstanceState(state)
                            true
                        } else {
                            false
                        }
                    }
                }
            }) return false
        CrashGuard.cancelPendingSystemServerHealthy()
        runtime?.closeRetiredWorker()
        FrameworkHooks.runtime = null
        DexSymbols.detachObserver()
        frameworkState = null
        frameworkRecovery = null
        return true
    }

    private fun installFrameworkHooks(loader: ClassLoader) {
        Hooks.trackForHotReload()
        val classes = Hooks.collectHookedClasses {
            FrameworkHooks.install(loader)
            SecureCapture.installFramework(loader)
            try {
                CallAudioCapture.installFramework(loader)
            } catch (error: Throwable) {
                Hooks.log("GalaxyCapture call audio unavailable: " + error)
            }
            if (!isHotReload) installFrameworkStartupHook(loader)
        }
        // 共通の基盤クラスを除き、実際にフックしたサービスの宣言クラスだけを対象にする。
        val services = classes.filter { it.name.startsWith("com.android.server.") }
        Hooks.deoptimizeClassesLayer1(*services.toTypedArray())
    }

    private fun installFrameworkStartupHook(loader: ClassLoader) {
        val handles = Hooks.hookAllMethods(
            Reflect.findClass("com.android.server.SystemServer", loader),
            "startOtherServices",
            object : HookCallback() {
                override fun beforeHookedMethod(param: MethodHookParam) {
                    if (FrameworkHooks.runtime != null) return
                    try {
                        val context = Reflect.getObjectField(param.thisObject!!, "mSystemContext") as Context
                        startFrameworkRuntime(context, loader)
                    } catch (error: Throwable) {
                        Hooks.log("GalaxyCapture framework unavailable: $error")
                    }
                }
            },
        )
        check(handles.isNotEmpty()) { "SystemServer.startOtherServices unavailable" }
    }

    private fun startFrameworkRuntime(context: Context, loader: ClassLoader) {
        installRuntime(context, "framework", configureSymbols = false) { runtime ->
            CaptureTargets.install(runtime, loader)
            FrameworkHooks.runtime = runtime
            frameworkState = arrayOf(context, loader)
        }
    }

    override fun onPackageReady(p: PackageReadyParam) {
        if (!systemServer && ProcessGuards.isEligibleAppProcess(
                packageName = p.packageName,
                processName = Application.getProcessName(),
                isFirstPackage = p.isFirstPackage,
            )
        ) {
            loadPackage(p.packageName, p.classLoader, false)
        }
    }

    override fun onSystemServerStarting(p: SystemServerStartingParam) {
        loadPackage("android", p.getClassLoader(), true)
    }

    private fun loadPackage(packageName: String, classLoader: ClassLoader?, systemServer: Boolean) {
        val reviewed = HookCompatibility.isCurrentSupported()
        val olderSamsung = !systemServer && olderSamsungProcess(packageName, Application.getProcessName())
        // メーカー名縛りは撤廃し、SDK バージョンと対象パッケージ・クラス契約の一致で判定する。
        if (!olderSamsung && !reviewed && (systemServer || Build.VERSION.SDK_INT < 37)) return
        try {
            if (systemServer) {
                val loader = requireNotNull(classLoader)
                val epoch = startupEpoch()
                if (!CrashGuard.beginSystemServerAttempt(resetEpoch = epoch)) {
                    Hooks.log("GalaxyCapture CrashGuard blocked system_server hooks")
                    return
                }
                installFrameworkHooks(loader)
                CrashGuard.scheduleSystemServerHealthy(resetEpoch = epoch)
            } else if (
                packageName == "com.android.systemui" ||
                    packageName == "com.samsung.android.app.smartcapture"
            ) {
                val system: Boolean = packageName == "com.android.systemui"
                Reflect.findAndHookMethod(
                    Application::class.java,
                    "attach",
                    Context::class.java,
                    object : HookCallback() {
                        private var loaded: Boolean = false

                        override fun afterHookedMethod(param: MethodHookParam) {
                            if (loaded) return
                            loaded = true
                            appAttachMethod = param.method as? Method
                            val hostContext = param.args!![0] as Context
                            if (Application.getProcessName() == SamsungRecorderOwners.PROCESS && classLoader != null) {
                                // 録画サービスの生成を取りこぼさないよう、初回ロック解除前から監視する。
                                if (!beginAppHooks(hostContext, classLoader)) return
                                trackRecorder(hostContext, classLoader)
                            }
                            val observeChips = system && Application.getProcessName() == SYSTEM_UI && classLoader != null
                            if (observeChips && !beginAppHooks(hostContext, classLoader)) return
                            firstUnlock.run(hostContext, beforePreparation = {
                                if (observeChips) earlyChips = RightRecordingIndicator.EarlyChips.observe(classLoader)
                            }) {
                                if (olderSamsung) {
                                    if (classLoader != null && hostContext.packageName == SAMSUNG_CAPTURE)
                                        installOlderSamsungHost(hostContext, classLoader)
                                } else if (Application.getProcessName() == ScreenshotAnalysisQuota.WORKER_PROCESS) {
                                    if (classLoader != null) installAnalysisWorker(hostContext, classLoader)
                                } else {
                                    installHost(hostContext, classLoader, system)
                                }
                            }
                        }
                    },
                )
            }
        } catch (e: Throwable) {
            Hooks.log("GalaxyCapture hook initialization stopped: " + e)
        }
    }

    private fun installHost(hostContext: Context, classLoader: ClassLoader?, system: Boolean) {
        if (system && SystemScreenshotStandby.isDedicatedScreenshotProcess()) {
            if (classLoader != null) installScreenshotWorker(hostContext, classLoader)
            return
        }
        val reviewed = HookCompatibility.isCurrentSupported()
        DexSymbols.whenPrepared(hostContext, requireProof = !reviewed) {
            if (!reviewed && !DexSymbols.provenTarget(classLoader)) {
                if (!system && classLoader != null && Application.getProcessName() == SAMSUNG_CAPTURE) {
                    Hooks.log("GalaxyCapture full contract unavailable; enabling DexKit idle GPU trim")
                    installScreenshotIdleTrimOnly(hostContext, classLoader)
                    return@whenPrepared
                }
                Hooks.log("GalaxyCapture host contract unavailable: ${hostContext.packageName}")
                earlyChips?.take()
                earlyChips = null
                if (appRegistrationContext != null) finishAppHooks(hostContext, installed = recorderOwners != null)
                return@whenPrepared
            }
            val process = Application.getProcessName()
            val canUpdateRecorder = process == SamsungRecorderOwners.PROCESS && recorderOwners != null
            val canUpdateScreenshot = process != SamsungRecorderOwners.PROCESS &&
                isProcessOf(process, SAMSUNG_CAPTURE) && samsungRecordingIsSeparate(hostContext)
            if (!system && classLoader != null && (canUpdateRecorder || canUpdateScreenshot)) {
                installSamsungHost(hostContext, classLoader, canUpdateRecorder)
                return@whenPrepared
            }
            if (system) {
                runCatching { installSystemUi(hostContext, classLoader, null) }
                    .onFailure { Hooks.log("GalaxyCapture SystemUI install failed: $it") }
            } else {
                installSamsungHost(hostContext, classLoader, process == SamsungRecorderOwners.PROCESS, updatable = false)
            }
        }
    }

    private fun olderSamsungProcess(packageName: String, process: String): Boolean =
        packageName == SAMSUNG_CAPTURE && (process == SAMSUNG_CAPTURE || process == SETTINGS) &&
            HookCompatibility.usesScreenshotCompatibility()

    private fun installOlderSamsungHost(context: Context, loader: ClassLoader) {
        if (!beginAppHooks(context, loader)) return
        Hooks.trackForHotReload()
        workerState = arrayOf(context, loader)
        if (Application.getProcessName() == SETTINGS) {
            val settings = runCatching {
                SamsungSettingsUi.install(
                    loader,
                    CaptureSettings.OLDER_SCREENSHOT_TOGGLES.map { it.key }.toSet(),
                )
            }.onFailure { Hooks.log("GalaxyCapture settings hooks unavailable: ${it.javaClass.simpleName}") }
            finishAppHooks(context, settings.isSuccess)
            return
        }
        installRuntime(context, "samsung", configureSymbols = false) { runtime ->
            val toolbar = GameScreenshotToolbar.install(runtime, loader)
            val analysis = ScreenshotToolbarAnalysis.install(runtime, loader)
            if (toolbar || analysis) {
                samsungRuntime = runtime
                runtime.report("Screenshot controls: toolbar=$toolbar, analysis=$analysis")
            } else runtime.abortInitialization()
            finishAppHooks(context, toolbar || analysis)
        }
    }

    private fun installScreenshotWorker(context: Context, loader: ClassLoader) {
        if (!beginAppHooks(context, loader)) return
        // 専用プロセスではプラットフォームの描画準備だけを行う。
        installRuntime(context, "systemui", configureSymbols = false) { runtime ->
            SystemScreenshotStandby.install(runtime)
            screenshotRuntime = runtime
            workerState = arrayOf(context, loader)
            finishAppHooks(context)
        }
    }

    private fun installAnalysisWorker(context: Context, loader: ClassLoader): Boolean {
        if (!beginAppHooks(context, loader)) return false
        val installed = ScreenshotAnalysisQuota.installWorkerHook(context, loader)
        if (installed) workerState = arrayOf(context, loader)
        finishAppHooks(context, installed)
        return installed
    }

    private fun isProcessOf(process: String, name: String) =
        process == name || process.startsWith("$name:")

    private companion object {
        const val SYSTEM_UI = "com.android.systemui"
        const val SAMSUNG_CAPTURE = SamsungRecorderOwners.PACKAGE
        const val SETTINGS = "$SAMSUNG_CAPTURE:settings"
    }
}

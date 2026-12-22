package net.ryuya_dev.galaxycapture

import android.app.Application
import android.app.Service
import android.content.ComponentCallbacks2
import android.content.Intent
import android.os.Handler
import android.os.Looper
import java.lang.reflect.Method
import java.lang.reflect.Modifier
import java.util.concurrent.CompletableFuture
import net.ryuya_dev.galaxycapture.compat.DexRuntimeCache
import net.ryuya_dev.galaxycapture.hook.HookCallback
import net.ryuya_dev.galaxycapture.hook.Hooks

/**
 * Samsung CaptureのスクリーンショットUIサービスが終了して待機状態へ戻った後、
 * 常駐プロセスに残り続けるGPUコンテキストと描画キャッシュを遅延解放する。
 * 常駐サービスや定期ポーリングは追加せず、UI終了ごとに1回だけ実行する。
 */
internal object SamsungCaptureIdleTrim {
    const val RULE: String = "samsung-capture-idle-trim-v1"
    private const val SAMSUNG_CAPTURE: String = "com.samsung.android.app.smartcapture"
    private const val STOP_LOG_MARKER: String =
        "stopServiceWhenNoFragment : There is no remained fragment. Stopping the service.."
    private const val TRIM_DELAY_MS: Long = 4_000L

    /** 対象外なら null、対象ならワーカーで実際に登録を終えた時点で結果を返す。 */
    fun install(runtime: HookRuntime, loader: ClassLoader?): CompletableFuture<Boolean>? {
        if (loader == null || Application.getProcessName() != SAMSUNG_CAPTURE) return null
        val apk = runtime.context.applicationInfo.sourceDir
        val main = Handler(Looper.getMainLooper())
        val controller = TrimController(runtime, main)
        runtime.ownStandby { controller.retire() }

        // 初回のDexKit探索でメインスレッドをブロックしないよう、ランタイムの専用ワーカー上で解決する。
        val result = CompletableFuture<Boolean>()
        val queued = runtime.worker.post {
            var installed = false
            try {
                val bindings = DexRuntimeCache.query(apk, RULE) { bridge ->
                    val matched =
                        bridge
                            .findMethod { matcher { usingStrings(listOf(STOP_LOG_MARKER)) } }
                            .mapNotNull { it.declaredClass }
                            .distinctBy { it.name }
                            .filter { cls ->
                                cls.methods.any {
                                    it.name == "onCreate" &&
                                        it.paramTypeNames.isEmpty() &&
                                        !Modifier.isStatic(it.modifiers)
                                } &&
                                    cls.methods.any {
                                        it.name == "onStartCommand" &&
                                            it.paramTypeNames ==
                                                listOf("android.content.Intent", "int", "int") &&
                                            !Modifier.isStatic(it.modifiers)
                                    } &&
                                    cls.methods.any {
                                        it.name == "onDestroy" &&
                                            it.paramTypeNames.isEmpty() &&
                                            !Modifier.isStatic(it.modifiers)
                                    }
                            }
                    val serviceClass =
                        matched.singleOrNull()
                            ?: error("ScreenshotUiService could not be uniquely resolved")
                    mapOf("service" to serviceClass.name)
                }
                val serviceName = bindings["service"] ?: return@post
                val serviceClass = Class.forName(serviceName, false, loader)
                if (!Service::class.java.isAssignableFrom(serviceClass)) return@post
                val onCreate = serviceClass.getDeclaredMethod("onCreate")
                val onStartCommand =
                    serviceClass.getDeclaredMethod(
                        "onStartCommand",
                        Intent::class.java,
                        Int::class.javaPrimitiveType,
                        Int::class.javaPrimitiveType,
                    )
                val onDestroy = serviceClass.getDeclaredMethod("onDestroy")

                Hooks.hook(
                    onCreate,
                    object : HookCallback() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            controller.markActive()
                        }
                    },
                )
                Hooks.hook(
                    onStartCommand,
                    object : HookCallback() {
                        override fun beforeHookedMethod(param: MethodHookParam) {
                            controller.markActive()
                        }
                    },
                )
                Hooks.hook(
                    onDestroy,
                    object : HookCallback() {
                        override fun afterHookedMethod(param: MethodHookParam) {
                            controller.scheduleTrim()
                        }
                    },
                )
                runtime.onOptionsChanged(
                    Runnable {
                        val options = runtime.options
                        if (options?.enabled == true && options.samsungCaptureIdleTrim) {
                            controller.scheduleIfIdle()
                        } else {
                            controller.cancelPending()
                        }
                    },
                )
                // 起動時点でUIサービスが未稼働かつ設定ONなら、待機中GPUメモリも解放対象とする。
                Hooks.log("GalaxyCapture idle GPU trim ready: $serviceName")
                controller.scheduleIfIdle()
                installed = true
            } catch (error: Throwable) {
                Hooks.log(
                    "GalaxyCapture idle GPU trim unavailable: ${error.javaClass.simpleName}: ${error.message}"
                )
            } finally {
                result.complete(installed)
            }
        }
        return result.takeIf { queued }
    }

    /** UIサービスの稼働状態に応じて遅延GPUトリムを直列管理するコントローラ。 */
    private class TrimController(
        private val runtime: HookRuntime,
        private val main: Handler,
    ) {
        @Volatile private var active: Boolean = false
        @Volatile private var retired: Boolean = false

        private val trimTask = Runnable {
            if (retired || active) return@Runnable
            val options = runtime.options
            if (options?.enabled != true || !options.samsungCaptureIdleTrim) return@Runnable
            performGpuTrim()
        }

        fun markActive() {
            active = true
            main.removeCallbacks(trimTask)
        }

        fun scheduleTrim() {
            active = false
            if (retired) return
            val options = runtime.options
            if (options?.enabled != true || !options.samsungCaptureIdleTrim) return
            main.removeCallbacks(trimTask)
            main.postDelayed(trimTask, TRIM_DELAY_MS)
        }

        fun scheduleIfIdle() {
            if (retired || active) return
            val options = runtime.options
            if (options?.enabled != true || !options.samsungCaptureIdleTrim) return
            main.removeCallbacks(trimTask)
            main.postDelayed(trimTask, TRIM_DELAY_MS)
        }

        fun cancelPending() {
            main.removeCallbacks(trimTask)
        }

        fun retire() {
            retired = true
            active = false
            main.removeCallbacks(trimTask)
        }
    }

    /**
     * WindowManagerGlobalの標準トリム経路を優先して呼び出し、可視ウィンドウが無い場合のみ
     * GPUコンテキストとSkiaキャッシュを安全に解放する。
     */
    @android.annotation.SuppressLint(
        "BlockedPrivateApi",
        "DiscouragedPrivateApi",
        "SoonBlockedPrivateApi",
        "PrivateApi",
    )
    private fun performGpuTrim() {
        try {
            val wmgClass = Class.forName("android.view.WindowManagerGlobal")
            val getInstance: Method = wmgClass.getMethod("getInstance")
            val trimMemory: Method =
                wmgClass.getMethod("trimMemory", Int::class.javaPrimitiveType)
            val instance = getInstance.invoke(null)
            if (instance != null) {
                trimMemory.invoke(instance, ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
                Hooks.log("GalaxyCapture idle GPU trim executed (WindowManagerGlobal)")
                return
            }
        } catch (_: Throwable) {
            // WindowManagerGlobal経路が利用できない環境ではHardwareRendererへフォールバックする。
        }
        try {
            val hrClass = Class.forName("android.graphics.HardwareRenderer")
            val trimMemory: Method =
                hrClass.getDeclaredMethod("trimMemory", Int::class.javaPrimitiveType).apply {
                    isAccessible = true
                }
            trimMemory.invoke(null, ComponentCallbacks2.TRIM_MEMORY_COMPLETE)
            Hooks.log("GalaxyCapture idle GPU trim executed (HardwareRenderer)")
        } catch (error: Throwable) {
            Hooks.log("GalaxyCapture idle GPU trim failed: ${error.javaClass.simpleName}")
        }
    }
}

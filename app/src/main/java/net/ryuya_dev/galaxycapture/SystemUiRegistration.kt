package net.ryuya_dev.galaxycapture

import io.github.libxposed.api.error.HookFailedError
import net.ryuya_dev.galaxycapture.hook.Hooks

/** 同じ起動試行の中で、独立した機能の登録結果を CrashGuard 用に集約する。 */
internal class SystemUiRegistration {
    var installed = false
        private set

    fun <T : Any> install(feature: String, register: () -> T?): T? =
        try {
            register()?.also { installed = true }
        } catch (error: Throwable) {
            if (error !is Exception && error !is LinkageError && error !is HookFailedError) throw error
            Hooks.log("GalaxyCapture $feature unavailable: $error")
            null
        }
}

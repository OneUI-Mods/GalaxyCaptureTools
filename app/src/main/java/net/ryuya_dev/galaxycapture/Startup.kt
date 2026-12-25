package net.ryuya_dev.galaxycapture

import android.content.Context
import android.content.Intent
import android.os.UserManager
import kotlin.jvm.JvmStatic

/** 初回ロック解除後に限り、設定を変えずにホストへ再読み込みを通知する。 */
object Startup {
    @JvmStatic
    fun restore(context: Context, fromBoot: Boolean = true) {
        if (
            context.getSystemService<UserManager?>(UserManager::class.java)?.isUserUnlocked() !=
                true
        )
            return
        if (fromBoot && !BootSettings.enabled(context)) return
        FrameworkServiceConnection.publishReset(context)
        notifyHosts(context)
    }

    @JvmStatic
    fun notifyHosts(context: Context) {
        ScreenshotAnalysisQuota.syncEnabled(context)
        for (pkg in
            arrayOf<String>(
                "android",
                "com.android.systemui",
                "com.samsung.android.app.smartcapture",
            )) context.sendBroadcast(Intent(HookRuntime.CONFIG_CHANGED).setPackage(pkg))
    }
}

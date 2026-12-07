package net.ryuya_dev.galaxycapture

import java.util.Properties
import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmStatic

/* Pure restart accounting, shared with the durable host guard. */
object RestartLedger {
    /**
     * 記録済みの中断状態とモジュール／ホストバージョンを照合し、クラッシュ保護状態を更新する。
     * モジュールまたはホスト APK のバージョン変更時は過去のブロック状態を自動リセットする。
     */
    @JvmStatic
    @JvmOverloads
    fun observe(
        state: Properties,
        now: Long,
        pid: Int,
        currentModuleVersion: Int = 0,
        currentHostVersion: Long = 0L,
    ) {
        val savedModuleVersion = state.getProperty("module_version", "0").toIntOrNull() ?: 0
        val savedHostVersion = state.getProperty("host_version", "0").toLongOrNull() ?: 0L
        val versionChanged =
            (currentModuleVersion > 0 && savedModuleVersion != currentModuleVersion) ||
                (savedHostVersion > 0L && currentHostVersion > 0L && savedHostVersion != currentHostVersion)
        if (versionChanged) {
            state.setProperty("blocked", "false")
            state.setProperty("count", "0")
            state.setProperty("active", "false")
        }
        if (currentModuleVersion > 0) {
            state.setProperty("module_version", currentModuleVersion.toString())
        }
        if (currentHostVersion > 0L) {
            state.setProperty("host_version", currentHostVersion.toString())
        }
        val interrupted: Boolean =
            state.getProperty("active", "false").toBoolean() &&
                state.getProperty("pid", "") != pid.toString()
        if (interrupted) {
            val last = state.getProperty("time", "0").toLong()
            val count: Int =
                if (now >= last && now - last < 120000) state.getProperty("count", "0").toInt() + 1
                else 1
            state.setProperty("count", count.toString())
            if (count >= 3) state.setProperty("blocked", "true")
        }
        state.setProperty("active", "false")
        state.setProperty("pid", pid.toString())
    }
}

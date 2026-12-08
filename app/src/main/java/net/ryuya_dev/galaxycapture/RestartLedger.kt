package net.ryuya_dev.galaxycapture

import java.util.Properties
import kotlin.jvm.JvmOverloads
import kotlin.jvm.JvmStatic

/**
 * ホストプロセスの再起動・クラッシュ履歴を集計する純粋ロジック。
 *
 * `ApplicationExitInfo` が取得可能なアプリプロセスでは通常終了・低メモリ終了・ユーザー停止等を
 * 除外し、`REASON_CRASH` / `REASON_CRASH_NATIVE` / フォアグラウンド ANR のみを計上する。
 * `system_server` など終了理由が取得できない環境では従来の中断検出を維持する。
 */
object RestartLedger {
    /** `ApplicationExitInfo.REASON_CRASH` の定数値。 */
    const val REASON_CRASH: Int = 4

    /** `ApplicationExitInfo.REASON_CRASH_NATIVE` の定数値。 */
    const val REASON_CRASH_NATIVE: Int = 5

    /** `ApplicationExitInfo.REASON_ANR` の定数値。 */
    const val REASON_ANR: Int = 6

    /** `ActivityManager.RunningAppProcessInfo.IMPORTANCE_VISIBLE` の定数値。 */
    const val IMPORTANCE_VISIBLE: Int = 200

    /** プロセス終了理由の評価結果。 */
    enum class ExitVerdict {
        /** クラッシュまたはフォアグラウンド ANR と確定した終了。 */
        CRASH,

        /** 通常終了・ユーザー操作・低メモリ・バックグラウンド ANR など無害な終了。 */
        BENIGN,

        /** 終了理由を取得できない環境（`system_server` 等）。 */
        UNKNOWN,
    }

    /**
     * `ApplicationExitInfo` の終了理由をクラッシュ保護の計上対象かどうか分類する。
     */
    @JvmStatic
    fun classifyExitReason(reason: Int, importance: Int, description: String?): ExitVerdict {
        if (reason == REASON_CRASH || reason == REASON_CRASH_NATIVE) return ExitVerdict.CRASH
        if (reason == REASON_ANR) {
            val isBackgroundAnr =
                importance > IMPORTANCE_VISIBLE ||
                    description?.trimStart()?.startsWith("bg anr", ignoreCase = true) == true
            return if (isBackgroundAnr) ExitVerdict.BENIGN else ExitVerdict.CRASH
        }
        return ExitVerdict.BENIGN
    }

    /**
     * 記録済みの中断状態とモジュール／ホストバージョン・OS フィンガープリントを照合し、
     * クラッシュ保護状態を更新する。
     */
    @JvmStatic
    @JvmOverloads
    fun observe(
        state: Properties,
        now: Long,
        pid: Int,
        currentModuleVersion: Int = 0,
        currentHostVersion: Long = 0L,
        exitVerdict: ExitVerdict = ExitVerdict.UNKNOWN,
        exitTimestamp: Long = 0L,
        currentFingerprint: String = "",
    ) {
        val savedModuleVersion = state.getProperty("module_version", "0").toIntOrNull() ?: 0
        val savedHostVersion = state.getProperty("host_version", "0").toLongOrNull() ?: 0L
        val savedFingerprint = state.getProperty("fingerprint", "")
        val versionChanged =
            (currentModuleVersion > 0 && savedModuleVersion != currentModuleVersion) ||
                (savedHostVersion > 0L && currentHostVersion > 0L && savedHostVersion != currentHostVersion) ||
                (savedFingerprint.isNotEmpty() && currentFingerprint.isNotEmpty() && savedFingerprint != currentFingerprint)
        if (versionChanged) {
            state.setProperty("blocked", "false")
            state.setProperty("count", "0")
            state.setProperty("active", "false")
            state.remove("consumed")
        }
        if (currentModuleVersion > 0) {
            state.setProperty("module_version", currentModuleVersion.toString())
        }
        if (currentHostVersion > 0L) {
            state.setProperty("host_version", currentHostVersion.toString())
        }
        if (currentFingerprint.isNotEmpty()) {
            state.setProperty("fingerprint", currentFingerprint)
        }
        val interrupted: Boolean =
            state.getProperty("active", "false").toBoolean() &&
                state.getProperty("pid", "") != pid.toString()
        val consumed = state.getProperty("consumed", "0").toLongOrNull() ?: 0L
        val alreadyConsumed = exitTimestamp > 0L && exitTimestamp <= consumed
        if (interrupted && exitVerdict != ExitVerdict.BENIGN && !alreadyConsumed) {
            val last = state.getProperty("time", "0").toLongOrNull() ?: 0L
            val count: Int =
                if (now >= last && now - last < 120_000L) {
                    (state.getProperty("count", "0").toIntOrNull() ?: 0) + 1
                } else {
                    1
                }
            state.setProperty("count", count.toString())
            if (exitTimestamp > 0L) {
                state.setProperty("consumed", exitTimestamp.toString())
            }
            if (count >= 3) state.setProperty("blocked", "true")
        }
        state.setProperty("active", "false")
        state.setProperty("pid", pid.toString())
    }
}

package net.ryuya_dev.galaxycapture

import android.content.ContentProvider
import android.content.ContentValues
import android.database.Cursor
import android.net.Uri
import android.os.Binder
import android.os.Bundle
import android.provider.Settings.Global
import java.util.Arrays
import kotlin.jvm.JvmField
import kotlin.math.min

class ConfigProvider : ContentProvider() {
    override fun onCreate(): Boolean {
        return true
    }

    override fun call(method: String, arg: String?, data: Bundle?): Bundle? {
        if (method == "glass_export") {
            val app = requireNotNull(context)
            val pkg = "net.ryuya_dev.galaxyglass"
            val cert = "e19cfbca86a4988919d8eb58a9655518a126f3d2d96f03cf96285438364bad7e"
                .chunked(2).map { it.toInt(16).toByte() }.toByteArray()
            if (Binder.getCallingUid() / 100000 != 0 || callingPackage != pkg ||
                !app.packageManager.hasSigningCertificate(pkg, cert, android.content.pm.PackageManager.CERT_INPUT_SHA256)) {
                throw SecurityException("Galaxy Glass Tools only")
            }
            val prefs = app.getSharedPreferences("config", 0)
            return Bundle().apply {
                putBoolean("glass_capture_controls", prefs.getBoolean("enabled", false) &&
                    prefs.getBoolean("glass_capture_controls", true))
            }
        }
        val c = getContext()
        if (c == null) return Bundle.EMPTY
        val uid = Binder.getCallingUid()
        if (method == "config") {
            if (!StatusHostResolver.canReadConfig(uid, c.applicationInfo.uid, callingPackage,
                    c.packageManager.getPackagesForUid(uid))) {
                throw SecurityException("Unsupported configuration caller")
            }
            val p = c.getSharedPreferences("config", 0)
            val b = Bundle()
            for (setting in CaptureSettings.all()) b.putBoolean(
                setting!!.key,
                p.getBoolean(setting!!.key, setting!!.defaultValue),
            )
            for (k in arrayOf<String>("media_volume", "mic_volume")) b.putInt(
                k,
                AudioLevels.clamp(p.getInt(k, 100)),
            )
            b.putString("reset", p.getString("reset", ""))
            b.putLong(CrashGuard.RESET_EPOCH, p.getLong(CrashGuard.RESET_EPOCH, CrashGuard.INITIAL_EPOCH))
            val status = c.getSharedPreferences("status", 0)
            val boot =
                Global.getInt(
                    c.getContentResolver(),
                    Global.BOOT_COUNT,
                    -1,
                )
            val server = status.getString("framework", "")
            b.putBoolean(
                "framework_ready",
                boot >= 0 &&
                    status.getInt("framework_boot", -2) == boot &&
                    (server!!.startsWith("Ready") || server!!.startsWith("Recording")),
            )
            return b
        }
        if (method == ScreenshotAnalysisQuota.REQUEST) {
            val pid = Binder.getCallingPid()
            val applied = ScreenshotAnalysisQuota.applyToCaller(c, uid, pid)
            return Bundle().apply { putBoolean("applied", applied) }
        }
        val packages = c.getPackageManager().getPackagesForUid(uid)
        val host: Boolean =
            uid == 1000 ||
                (packages != null &&
                    (Arrays.asList<String?>(*packages).contains("com.android.systemui") ||
                        Arrays.asList<String?>(*packages)
                            .contains("com.samsung.android.app.smartcapture")))
        if (
            method == "native_settings" &&
                packages != null &&
                Arrays.asList<String?>(*packages)
                    .contains("com.samsung.android.app.smartcapture") &&
                data != null
        ) {
            // 純正設定画面にはユーザーが変更できる項目だけを許可する。
            val edit = c.getSharedPreferences("config", 0).edit()
            for (key in arrayOf<String>("media_volume", "mic_volume")) if (data.containsKey(key))
                edit.putInt(key, AudioLevels.clamp(data.getInt(key)))
            for (setting in CaptureSettings.all()) if (data.containsKey(setting!!.key))
                edit.putBoolean(setting!!.key, data.getBoolean(setting!!.key))
            edit.apply()
            if (data.getBoolean(CaptureSettings.SCREENSHOT_ANALYSIS_CPU_LIMIT.key, false)) {
                ScreenshotAnalysisQuota.requestRoot()
            }
            Startup.notifyHosts(c)
            return Bundle.EMPTY
        }
        if (method == "status" && host && arg != null) {
            val hostName =
                StatusHostResolver.resolveStatusHost(
                    uid = uid,
                    callingPackage = callingPackage,
                    packagesForUid = packages,
                    requestedHost = data?.getString("host"),
                ) ?: throw SecurityException("Unsupported status host")
            c.getSharedPreferences("status", 0)
                .edit()
                .putString(hostName, arg.substring(0, min(1500, arg.length)))
                .putInt(
                    hostName + "_boot",
                    Global.getInt(
                        c.getContentResolver(),
                        Global.BOOT_COUNT,
                        -1,
                    ),
                )
                .putLong(hostName + "_time", System.currentTimeMillis())
                .apply()
            return Bundle.EMPTY
        }
        throw SecurityException("Unsupported provider operation")
    }

    override fun query(
        u: Uri,
        p: Array<String?>?,
        s: String?,
        a: Array<String?>?,
        o: String?,
    ): Cursor? {
        throw UnsupportedOperationException()
    }

    override fun getType(u: Uri): String? {
        return null
    }

    override fun insert(u: Uri, v: ContentValues?): Uri? {
        throw UnsupportedOperationException()
    }

    override fun delete(u: Uri, s: String?, a: Array<String?>?): Int {
        throw UnsupportedOperationException()
    }

    override fun update(u: Uri, v: ContentValues?, s: String?, a: Array<String?>?): Int {
        throw UnsupportedOperationException()
    }

    companion object {
        @JvmField val URI: Uri? = Uri.parse("content://net.ryuya_dev.galaxycapture.config")
        const val PERMISSION: String = "net.ryuya_dev.galaxycapture.permission.CONFIG"
    }
}

/**
 * ステータス通知の呼び出し元 UID・callingPackage・UID 所属パッケージ・明示ホスト引数を照合し、
 * 記録先ホスト名 (`"framework"`, `"systemui"`, `"samsung"`) を厳密に決定する。
 *
 * One UI では `com.android.systemui` も UID 1000 で動作するため、
 * `uid == 1000` のみで `"framework"` と誤認しないよう分離する。
 */
internal object StatusHostResolver {
    private const val SYSTEM_UI_PACKAGE: String = "com.android.systemui"
    private const val SMART_CAPTURE_PACKAGE: String = "com.samsung.android.app.smartcapture"
    private const val FRAMEWORK_PACKAGE: String = "android"

    /** 共有 UID の別アプリからの呼び出しは拒否する。 */
    fun canReadConfig(uid: Int, ownUid: Int, callingPackage: String?, packagesForUid: Array<String>?): Boolean {
        if (uid == ownUid) return callingPackage == null || callingPackage == BuildConfig.APPLICATION_ID
        if (callingPackage == null || callingPackage !in packagesForUid.orEmpty()) return false
        return when (callingPackage) {
            FRAMEWORK_PACKAGE -> uid == 1000
            SYSTEM_UI_PACKAGE, SMART_CAPTURE_PACKAGE -> uid / 100000 == ownUid / 100000
            else -> false
        }
    }

    fun resolveStatusHost(
        uid: Int,
        callingPackage: String?,
        packagesForUid: Array<String>?,
        requestedHost: String?,
    ): String? {
        val pkgSet = packagesForUid.orEmpty().toSet()
        val hasSystemUi = SYSTEM_UI_PACKAGE in pkgSet || callingPackage == SYSTEM_UI_PACKAGE
        val hasSmartCapture = SMART_CAPTURE_PACKAGE in pkgSet || callingPackage == SMART_CAPTURE_PACKAGE

        if (!requestedHost.isNullOrEmpty()) {
            return when (requestedHost) {
                "framework" ->
                    if (uid == 1000 && callingPackage != SYSTEM_UI_PACKAGE && callingPackage != SMART_CAPTURE_PACKAGE) {
                        "framework"
                    } else {
                        null
                    }
                "systemui" ->
                    if (hasSystemUi && (callingPackage == null || callingPackage == SYSTEM_UI_PACKAGE)) {
                        "systemui"
                    } else {
                        null
                    }
                "samsung" ->
                    if (hasSmartCapture && (callingPackage == null || callingPackage == SMART_CAPTURE_PACKAGE)) {
                        "samsung"
                    } else {
                        null
                    }
                else -> null
            }
        }

        return when {
            callingPackage == SYSTEM_UI_PACKAGE && hasSystemUi -> "systemui"
            callingPackage == SMART_CAPTURE_PACKAGE && hasSmartCapture -> "samsung"
            callingPackage == FRAMEWORK_PACKAGE && uid == 1000 -> "framework"
            uid == 1000 -> "framework"
            SYSTEM_UI_PACKAGE in pkgSet -> "systemui"
            SMART_CAPTURE_PACKAGE in pkgSet -> "samsung"
            else -> null
        }
    }
}

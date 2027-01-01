package net.ryuya_dev.galaxycapture

import kotlin.jvm.JvmStatic

/** 撮影ごとに判定し、撮影元のウィンドウのフラグは変更しない。 */
object SecureCapturePolicy {
    // WindowManager.LayoutParams.TYPE_VOLUME_OVERLAY は公開 SDK に含まれない。
    internal const val TYPE_VOLUME_OVERLAY = 2020

    internal data class ScreenshotDecision(val allowSecure: Boolean, val excludeVolumeBar: Boolean)

    @JvmStatic
    fun recording(
        enabled: Boolean,
        option: Boolean,
        guard: Boolean,
        owner: String?,
        name: String?,
    ): Boolean {
        return enabled &&
            option &&
            guard &&
            (("com.android.systemui" == owner && "Recording Display" == name) ||
                ("com.samsung.android.app.smartcapture" == owner && "ScreenRecorder" == name))
    }

    internal fun screenshot(
        options: Options,
        guardAllowed: Boolean,
        packagesForUid: Array<out String>?,
        targetWindowType: Int?,
    ): ScreenshotDecision? {
        if (!options.enabled || !guardAllowed || packagesForUid == null) return null
        val systemUi = "com.android.systemui" in packagesForUid
        val allowSecure = options.secureScreenshot && systemUi
        // 音量パネル自身の背景撮影や、対象の種類が不明な要求には適用しない。
        val excludeVolumeBar = options.excludeVolumeBarInScreenshot &&
            (systemUi || SamsungRecorderOwners.PACKAGE in packagesForUid) &&
            targetWindowType != null && targetWindowType != TYPE_VOLUME_OVERLAY
        if (!allowSecure && !excludeVolumeBar) return null
        return ScreenshotDecision(allowSecure, excludeVolumeBar)
    }

    /** 純正の除外順を保ち、追加対象がない場合は元の配列をそのまま返す。 */
    internal inline fun <reified T : Any> mergeExcludeLayers(
        existing: Array<T>?,
        volumeLayers: List<T>,
    ): Array<T>? {
        if (volumeLayers.isEmpty()) return existing
        val layers = linkedSetOf<T>()
        if (existing != null) layers.addAll(existing)
        layers.addAll(volumeLayers)
        return layers.toTypedArray()
    }

    @JvmStatic
    fun onlySecureFlag(reasons: Int, sensitive: Boolean): Boolean {
        return reasons == 16 && !sensitive
    }
}

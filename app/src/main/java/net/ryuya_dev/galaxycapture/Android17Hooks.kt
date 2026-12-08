package net.ryuya_dev.galaxycapture

import kotlin.jvm.JvmStatic

/* Android 17 is reviewed independently; never fall back to Android 16 on a mismatch. */
object Android17Hooks {
    const val DIALOG_BUILDER: String = "androidx.recyclerview.widget.g2"
    const val DIALOG_CREATE: String = "h"
    const val BUILD: String = "CP2A.260605.016.S948QOPU1BZI9"
    const val RECORDER_VERSION: Long = 624429000L
    const val CANDIDATE_FIRMWARE: String = "S948QOPU1BZI9"
    const val BZJC_BUILD: String = "CP2A.260605.016.S948QOPU1BZJC"

    /** ビルド番号縛りは廃止し、空でないビルド表記をすべて許容する。 */
    fun matchesBuild(display: String?): Boolean = !display.isNullOrBlank()

    @JvmStatic
    fun supports(
        sdk: Int,
        manufacturer: String?,
        model: String?,
        device: String?,
        display: String?,
    ): Boolean {
        // メーカー名・機種名・ビルド番号縛りは廃止し、Android 17+ で各機能のランタイム／DexKit 契約検証を行う。
        return sdk >= 37
    }
}

package net.ryuya_dev.galaxycapture

import org.junit.Assert.*
import org.junit.Test

/** [ConfigProvider.resolveStatusHost] の UID 1000 共有環境におけるホスト分離を検証するテスト。 */
class ConfigProviderHostTest {
    @Test
    fun systemUiRunningAsUid1000IsNotMisclassifiedAsFramework() {
        val sharedUid1000Packages = arrayOf("android", "com.android.systemui", "com.android.settings")

        // 明示ホスト "systemui" 付きの場合
        assertEquals(
            "systemui",
            StatusHostResolver.resolveStatusHost(
                uid = 1000,
                callingPackage = "com.android.systemui",
                packagesForUid = sharedUid1000Packages,
                requestedHost = "systemui",
            ),
        )
        // 旧クライアント互換（明示ホスト無し・callingPackage あり）の場合
        assertEquals(
            "systemui",
            StatusHostResolver.resolveStatusHost(
                uid = 1000,
                callingPackage = "com.android.systemui",
                packagesForUid = sharedUid1000Packages,
                requestedHost = null,
            ),
        )
        // system_server (android) は framework として判定されること
        assertEquals(
            "framework",
            StatusHostResolver.resolveStatusHost(
                uid = 1000,
                callingPackage = "android",
                packagesForUid = sharedUid1000Packages,
                requestedHost = "framework",
            ),
        )
        assertEquals(
            "framework",
            StatusHostResolver.resolveStatusHost(
                uid = 1000,
                callingPackage = "android",
                packagesForUid = sharedUid1000Packages,
                requestedHost = null,
            ),
        )
    }

    @Test
    fun hostSpoofingAcrossPackagesIsRejected() {
        val sharedUid1000Packages = arrayOf("android", "com.android.systemui")

        // SystemUI が framework を名乗ることは拒否されること
        assertNull(
            StatusHostResolver.resolveStatusHost(
                uid = 1000,
                callingPackage = "com.android.systemui",
                packagesForUid = sharedUid1000Packages,
                requestedHost = "framework",
            ),
        )
        // SmartCapture が systemui や framework を名乗ることは拒否されること
        val capturePackages = arrayOf("com.samsung.android.app.smartcapture")
        assertEquals(
            "samsung",
            StatusHostResolver.resolveStatusHost(
                uid = 10234,
                callingPackage = "com.samsung.android.app.smartcapture",
                packagesForUid = capturePackages,
                requestedHost = "samsung",
            ),
        )
        assertNull(
            StatusHostResolver.resolveStatusHost(
                uid = 10234,
                callingPackage = "com.samsung.android.app.smartcapture",
                packagesForUid = capturePackages,
                requestedHost = "framework",
            ),
        )
        assertNull(
            StatusHostResolver.resolveStatusHost(
                uid = 10234,
                callingPackage = "com.samsung.android.app.smartcapture",
                packagesForUid = capturePackages,
                requestedHost = "systemui",
            ),
        )
    }
}

package net.ryuya_dev.galaxycapture.compat

import java.io.File
import java.io.FileOutputStream
import java.nio.file.Files
import java.util.zip.CRC32
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream
import org.junit.Assert.*
import org.junit.Test

/** [DexKitNative] の 3 段ロード候補解決と [DexKitProvider] の世代キー生成を検証するテスト。 */
class DexKitCompatTest {
    private fun withTempDir(block: (File) -> Unit) {
        val dir = Files.createTempDirectory("dexkit-compat-test").toFile()
        try {
            block(dir)
        } finally {
            dir.deleteRecursively()
        }
    }

    private fun createApkWithEntries(apk: File, entries: List<Pair<String, Int>>) {
        ZipOutputStream(FileOutputStream(apk)).use { zip ->
            for ((name, method) in entries) {
                val payload = "dummy-so-$name".toByteArray()
                val entry = ZipEntry(name).apply {
                    this.method = method
                    if (method == ZipEntry.STORED) {
                        size = payload.size.toLong()
                        compressedSize = payload.size.toLong()
                        crc = CRC32().apply { update(payload) }.value
                    }
                }
                zip.putNextEntry(entry)
                zip.write(payload)
                zip.closeEntry()
            }
        }
    }

    @Test
    fun nativeLoaderPrioritizesExtractedThenStoredZipEntryThenLoadLibrary() = withTempDir { dir ->
        val nativeDir = File(dir, "lib/arm64").apply { mkdirs() }
        val extracted = File(nativeDir, "libdexkit.so").apply { writeBytes(byteArrayOf(1, 2, 3)) }
        val apk = File(dir, "module.apk")
        createApkWithEntries(
            apk,
            listOf(
                "lib/arm64-v8a/libdexkit.so" to ZipEntry.STORED,
                "lib/armeabi-v7a/libdexkit.so" to ZipEntry.DEFLATED,
            ),
        )

        val candidates = DexKitNative.resolveCandidates(nativeDir, apk, arrayOf("arm64-v8a", "armeabi-v7a"))
        assertEquals(
            listOf(
                DexKitNative.LoadCandidate.AbsolutePath(extracted.absolutePath),
                DexKitNative.LoadCandidate.AbsolutePath("${apk.absolutePath}!/lib/arm64-v8a/libdexkit.so"),
                DexKitNative.LoadCandidate.LibraryName("dexkit"),
            ),
            candidates,
        )

        // 展開済み .so が無い場合は STORED エントリ → loadLibrary の 2 段になること（DEFLATED は除外）
        extracted.delete()
        val fallbackCandidates =
            DexKitNative.resolveCandidates(nativeDir, apk, arrayOf("arm64-v8a", "armeabi-v7a"))
        assertEquals(
            listOf(
                DexKitNative.LoadCandidate.AbsolutePath("${apk.absolutePath}!/lib/arm64-v8a/libdexkit.so"),
                DexKitNative.LoadCandidate.LibraryName("dexkit"),
            ),
            fallbackCandidates,
        )

        // DEFLATED のみしか無い ABI では loadLibrary にフォールバックすること
        val deflatedOnly = DexKitNative.resolveCandidates(nativeDir, apk, arrayOf("armeabi-v7a"))
        assertEquals(listOf(DexKitNative.LoadCandidate.LibraryName("dexkit")), deflatedOnly)
    }

    @Test
    fun identityKeyIncludesPipeDelimiterBetweenLastUpdateTimeAndApkPaths() {
        val key =
            DexKitProvider.buildIdentityKey(
                schema = 2,
                moduleVersion = 71L,
                profileHash = "hash123",
                sdkInt = 37,
                fingerprint = "fp/test",
                packageName = "com.android.systemui",
                hostVersionCode = 37L,
                lastUpdateTime = 1700000000000L,
                apkEntries = listOf("/system/base.apk:100:200", "/system/split.apk:50:200"),
            )
        assertTrue(key.contains("|1700000000000|/system/base.apk:100:200|/system/split.apk:50:200"))
        assertEquals(10, key.split("|").size)
    }
}

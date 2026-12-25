package net.ryuya_dev.galaxycapture.compat

import java.io.File
import java.util.concurrent.CountDownLatch
import java.util.concurrent.Executor
import java.util.concurrent.Executors
import java.util.concurrent.RejectedExecutionException
import java.util.concurrent.TimeUnit
import net.ryuya_dev.galaxycapture.compat.GenerationStore.Result
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class DiscoveryQueueTest {
    @get:Rule val folder = TemporaryFolder()

    @Test
    fun failedWriteCompletesAndNotifiesEvenWhenObserverThrows() {
        val dir = folder.newFolder()
        val store = GenerationStore(dir)
        val key = GenerationStore.digest("v1")
        // 一時ファイルと同じ名前のディレクトリで、権限に依存せず書き込みを失敗させる。
        File(dir, "$key.bin.tmp").mkdir()
        var notices = 0
        val queue = DiscoveryQueue(Executor { it.run() }, {
            notices++
            error("通知先が終了")
        })
        queue.request("pkg", "v1") { store.readOrExplore("v1") { emptyMap() } }
        assertEquals("idle", queue.status().first)
        assertEquals("failed", queue.status().second["pkg"]?.state)
        assertEquals(1, notices)
        queue.request("pkg", "v2") { store.readOrExplore("v2") { emptyMap() } }
        assertEquals("ready", queue.status().second["pkg"]?.state)
        assertEquals(2, notices)
    }

    @Test
    fun rejectedWorkDoesNotLeavePendingEntries() {
        var notices = 0
        val queue = DiscoveryQueue(Executor { throw RejectedExecutionException() }, { notices++ })
        queue.request("pkg", "v1") { error("実行されない") }
        assertEquals("failed", queue.status().second["pkg"]?.state)
        assertEquals("idle", queue.status().first)
        assertEquals(1, notices)
    }

    @Test
    fun resetDuringExplorationCannotPublishOldBindingsOrEraseNewWork() {
        val store = GenerationStore(folder.newFolder())
        val worker = Executors.newSingleThreadExecutor()
        val started = CountDownLatch(1)
        val release = CountDownLatch(1)
        val finished = CountDownLatch(1)
        val queue = DiscoveryQueue(worker, { })
        try {
            queue.request("pkg", "same") {
                store.readOrExplore("same") {
                    started.countDown()
                    check(release.await(5, TimeUnit.SECONDS))
                    mapOf("owner" to "old")
                }
            }
            assertTrue(started.await(5, TimeUnit.SECONDS))
            queue.reset(store::clear) {
                queue.request("pkg", "same") {
                    store.readOrExplore("same") { mapOf("owner" to "new") }
                }
                worker.execute { finished.countDown() }
            }
            assertEquals("preparing", queue.status().first)
            assertTrue(queue.status().second.isEmpty())
            assertNull(queue.request("pkg", "same") { error("リセット中は予約しない") })
            release.countDown()
            assertTrue(finished.await(5, TimeUnit.SECONDS))
            assertEquals("new", queue.status().second["pkg"]?.bindings?.get("owner"))
            assertEquals("new", store.readExisting("same")?.bindings?.get("owner"))
        } finally {
            release.countDown()
            worker.shutdownNow()
        }
    }

    @Test
    fun nativeLinkageFailureRetriesInSameProviderAndGeneration() {
        val store = GenerationStore(folder.newFolder())
        val queue = DiscoveryQueue(Executor { it.run() }, { })
        var attempts = 0
        fun request() = queue.request("pkg", "same") {
            store.readOrExplore("same") {
                if (++attempts == 1) throw UnsatisfiedLinkError()
                mapOf("class" to "found")
            }
        }
        request()
        assertEquals("native-unavailable", queue.status().second["pkg"]?.state)
        request()
        assertEquals("found", request()?.bindings?.get("class"))
        assertEquals(2, attempts)
    }

    @Test
    fun resetInvalidatesExternalClaimsButKeepsLockAndUnrelatedFiles() {
        val dir = folder.newFolder()
        val store = GenerationStore(dir)
        val old = store.beginExternal("generation").token!!
        val unrelated = File(dir, "other.tmp").apply { writeText("keep") }
        val lock = dir.listFiles()!!.single { it.name.endsWith(".lock") }
        val pending = File(dir, GenerationStore.digest("generation") + ".bin.tmp").apply { writeText("partial") }
        store.clear()
        assertTrue(lock.exists())
        assertTrue(unrelated.exists())
        assertFalse(pending.exists())
        val current = store.beginExternal("generation").token!!
        assertFalse(store.finishExternal("generation", old, Result("ready")))
        assertTrue(store.finishExternal("generation", current, Result("ready")))
    }

    @Test
    fun bundledProfileMatchesGenerationKey() {
        val bytes = javaClass.classLoader!!.getResourceAsStream("oneui-dexkit-profiles.json")!!.use { it.readBytes() }
        assertEquals(DexKitConfig.PROFILE_HASH, GenerationStore.digest(bytes.toString(Charsets.UTF_8)))
    }

    @Test
    fun optionalCastControllerFailureDoesNotRejectOtherProvenContracts() {
        val cast = "com.android.systemui.statusbar.phone.SamsungCastIconController"
        val recorder = "com.android.systemui.screenrecord.ScreenMediaRecorder"
        val optional = mapOf("C:$cast" to null, "F:$cast#slotName" to null)
        assertFalse(DexSymbols.requiredBindingsProven(optional))
        assertTrue(DexSymbols.requiredBindingsProven(optional + ("C:$recorder" to recorder)))
        assertFalse(DexSymbols.requiredBindingsProven(optional + ("C:$recorder" to null)))
    }

    @Test
    fun finalWriteFailureCannotExposeUnsavedBindings() {
        val dir = folder.newFolder()
        val store = GenerationStore(dir)
        var notices = 0
        val queue = DiscoveryQueue(Executor { it.run() }, { notices++ })
        queue.request("pkg", "same") {
            store.readOrExplore("same") {
                // 中断マーカーの保存後に書き込めない状態を作る。
                File(dir, GenerationStore.digest("same") + ".bin.tmp").mkdir()
                mapOf("owner" to "unsaved")
            }
        }
        val (state, results) = queue.status()
        assertEquals("idle", state)
        assertEquals(Result("failed"), results["pkg"])
        assertNull(store.readExisting("same"))
        assertEquals(1, notices)
    }

    @Test
    fun repeatedNativeFailuresBackOffAndRecoverWithoutReset() {
        var time = 1L
        val queue = DiscoveryQueue(Executor { it.run() }, { }, { time })
        var attempts = 0
        fun request() = queue.request("pkg", "native") {
            if (++attempts <= 2) Result("native-unavailable") else Result("ready")
        }
        repeat(10) { request() }
        assertEquals(2, attempts)
        time += TimeUnit.SECONDS.toNanos(6)
        request()
        assertEquals("ready", request()?.state)
        assertEquals(3, attempts)
    }
}

package net.ryuya_dev.galaxycapture.compat

import java.util.concurrent.Executor
import net.ryuya_dev.galaxycapture.BackgroundExecutors

/** 世代が変わった探索の結果を破棄し、ディスクのリセットも探索と同じ順序で実行する。 */
internal class DiscoveryQueue(
    private val worker: Executor,
    private val notifyReady: () -> Unit,
    private val now: () -> Long = System::nanoTime,
) {
    private class Entry(val generation: String) {
        var result: GenerationStore.Result? = null
        var retryAt = Long.MIN_VALUE
    }

    private val entries = mutableMapOf<String, Entry>()
    private var epoch = 0L
    private var resetting = false
    private var resetFailed = false

    @Synchronized
    fun status(): Pair<String, Map<String, GenerationStore.Result>> {
        val state = when {
            resetting || entries.values.any { it.result == null } -> "preparing"
            resetFailed -> "failed"
            else -> "idle"
        }
        return state to entries.mapNotNull { (key, entry) -> entry.result?.let { key to it } }.toMap()
    }

    @Synchronized
    fun <T> withFeatures(action: () -> T): T {
        check(!resetting && !resetFailed) { "Discovery reset pending" }
        return action()
    }

    @Synchronized
    fun reset(clear: () -> Unit, refresh: () -> Unit) {
        val ticket = ++epoch
        entries.clear()
        resetting = true
        resetFailed = false
        fun finish(failed: Boolean) {
            synchronized(this) {
                if (ticket != epoch) return
                resetting = false
                resetFailed = failed
            }
            runCatching(notifyReady)
        }
        BackgroundExecutors.executeSafely(worker, { finish(true) }) {
            clear()
            finish(false)
            refresh()
        }
    }

    /** 未完了は null。古い探索は同名の新しい予約も通知も変更できない。 */
    @Synchronized
    fun request(pkg: String, generation: String, explore: () -> GenerationStore.Result): GenerationStore.Result? {
        if (resetting) return null
        if (resetFailed) return GenerationStore.Result("failed")
        val previous = entries[pkg]?.takeIf { it.generation == generation }
        if (previous != null) {
            val result = previous.result ?: return null
            if (result.state != "native-unavailable" || now() < previous.retryAt) return result
        }
        val entry = Entry(generation)
        entries[pkg] = entry
        fun finish(result: GenerationStore.Result) {
            synchronized(this) {
                if (entries[pkg] !== entry) return
                // 通知直後に一度だけ再試行を許し、連続失敗時の通知ループを避ける。
                if (result.state == "native-unavailable" && previous != null) {
                    entry.retryAt = now() + 5_000_000_000L
                }
                entry.result = result
            }
            runCatching(notifyReady)
        }
        BackgroundExecutors.executeSafely(worker, { finish(GenerationStore.Result("failed")) }) {
            if (synchronized(this) { entries[pkg] === entry }) finish(explore())
        }
        return null
    }
}

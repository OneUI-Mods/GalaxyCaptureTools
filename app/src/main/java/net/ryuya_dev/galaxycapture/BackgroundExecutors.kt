package net.ryuya_dev.galaxycapture

import java.util.concurrent.Executor
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.ThreadPoolExecutor
import java.util.concurrent.TimeUnit

/** 処理順を保ち、待機が続いたスレッドを解放する。 */
internal object BackgroundExecutors {
    /** 受付拒否と実行中の失敗を同じ経路に集め、通知処理の例外もワーカーの外に出さない。 */
    fun executeSafely(executor: Executor, onFailure: (Throwable) -> Unit, task: () -> Unit) {
        fun failed(error: Throwable) {
            runCatching { onFailure(error) }
        }
        try {
            executor.execute {
                try {
                    task()
                } catch (error: Throwable) {
                    failed(error)
                }
            }
        } catch (error: Throwable) {
            failed(error)
        }
    }

    fun serial(
        name: String,
        daemon: Boolean = false,
        idleMillis: Long = 30_000,
    ): ThreadPoolExecutor =
        ThreadPoolExecutor(
                1,
                1,
                idleMillis,
                TimeUnit.MILLISECONDS,
                LinkedBlockingQueue<Runnable>(),
                { task -> Thread(task, name).apply { isDaemon = daemon } },
            )
            .apply { allowCoreThreadTimeOut(true) }
}

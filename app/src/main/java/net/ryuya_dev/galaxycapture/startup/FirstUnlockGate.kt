package net.ryuya_dev.galaxycapture.startup

import android.content.Context
import android.util.Log
import dev.ryuya.xposedkit.CancelHandle
import dev.ryuya.xposedkit.UnlockGate
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicReference

/** 初回ロック解除が必要な処理だけを保留し、その後の画面ロックでは停止しない。 */
internal class FirstUnlockGate {
    private val waiting = AtomicBoolean()
    private val subscription = AtomicReference<CancelHandle?>()

    fun run(context: Context, beforePreparation: () -> Unit = {}, ready: () -> Unit) {
        if (!waiting.compareAndSet(false, true)) return
        // 解除待ちとその後の非同期探索の両方で、先に作られたビューを追跡する。
        beforePreparation()
        val host = context.applicationContext ?: context
        if (UnlockGate.isUnlocked(host)) {
            ready()
            return
        }
        val handle = try {
            UnlockGate.whenUnlocked(host) {
                if (subscription.getAndSet(CancelHandle.NO_OP) === CancelHandle.NO_OP) return@whenUnlocked
                // ブロードキャストからの実行はフックの保護範囲外なので、ホストへの例外伝播を防ぐ。
                try {
                    ready()
                } catch (error: Throwable) {
                    Log.e("FirstUnlockGate", "Deferred initialization stopped", error)
                }
            }
        } catch (error: Throwable) {
            waiting.set(false)
            throw error
        }
        // 登録中に通知または取り消しが先行したときは、返されたハンドルを保持しない。
        if (!subscription.compareAndSet(null, handle)) handle.cancel()
    }

    fun cancel() {
        subscription.getAndSet(CancelHandle.NO_OP)?.cancel()
    }
}

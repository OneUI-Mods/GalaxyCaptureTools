package net.ryuya_dev.galaxycapture

import java.io.Closeable
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ScreenshotAnalysisQuotaTest {
    private class FakeProcess : Process(), Closeable {
        @Volatile private var readerThread: Thread? = null
        @Volatile var inputClosed = false
            private set
        var destroyedForcibly = false
            private set
        var bytesRead = 0
            private set

        private val pipe = object : PipedInputStream() {
            override fun read(buffer: ByteArray, offset: Int, length: Int): Int {
                readerThread = Thread.currentThread()
                val count = super.read(buffer, offset, length)
                if (count > 0) bytesRead += count
                return count
            }

            override fun close() {
                super.close()
                inputClosed = true
            }
        }
        val writer = PipedOutputStream(pipe)

        override fun getInputStream(): InputStream = pipe
        override fun getOutputStream(): OutputStream = error("標準入力は使用しない")
        override fun getErrorStream(): InputStream = error("標準エラーは標準出力に合流済み")
        override fun waitFor(): Int = error("プロセスの終了は待たない")
        override fun exitValue(): Int = error("終了コードは使用しない")
        override fun destroy() = Unit

        override fun destroyForcibly(): Process {
            // 子プロセスが書き込み側を保持している場合を再現する。
            destroyedForcibly = true
            return this
        }

        fun assertReaderStopped() {
            val reader = checkNotNull(readerThread)
            reader.join(1_500)
            assertEquals("CaptureQuotaOutput", reader.name)
            assertTrue(reader.isDaemon)
            assertFalse(reader.isAlive)
            assertTrue(inputClosed)
        }

        override fun close() {
            writer.close()
            pipe.close()
        }
    }

    @Test(timeout = 5_000)
    fun readyReturnsBeforeEofAndLaterOutputIsDrained() {
        FakeProcess().use { process ->
            val initial = "starting\nREADY 16000/20000\n".toByteArray()
            process.writer.write(initial)
            assertTrue(ScreenshotAnalysisQuota.awaitReadyAndDrain(process))
            assertFalse(process.inputClosed)

            // パイプの容量を超えて書き込み、通知後も読み取りが継続することを確かめる。
            val later = "diagnostic output\n".repeat(256).toByteArray()
            process.writer.write(later)
            process.writer.close()
            process.assertReaderStopped()
            assertEquals(initial.size + later.size, process.bytesRead)
            assertFalse(process.destroyedForcibly)
        }
    }

    @Test(timeout = 5_000)
    fun timeoutForcesShutdownAndStopsReaderEvenWithOpenWriter() {
        FakeProcess().use { process ->
            assertFalse(ScreenshotAnalysisQuota.awaitReadyAndDrain(process, timeoutMs = 250))
            assertTrue(process.destroyedForcibly)
            process.assertReaderStopped()
        }
    }

    @Test(timeout = 5_000)
    fun eofBeforeReadyForcesShutdownAndClosesInput() {
        FakeProcess().use { process ->
            process.writer.write("not READY 16000/20000\n".toByteArray())
            process.writer.close()
            assertFalse(ScreenshotAnalysisQuota.awaitReadyAndDrain(process, timeoutMs = 10_000))
            assertTrue(process.destroyedForcibly)
            process.assertReaderStopped()
        }
    }
}

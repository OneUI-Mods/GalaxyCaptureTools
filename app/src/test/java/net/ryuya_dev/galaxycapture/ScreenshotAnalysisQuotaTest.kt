package net.ryuya_dev.galaxycapture

import java.io.Closeable
import java.io.File
import java.io.InputStream
import java.io.OutputStream
import java.io.PipedInputStream
import java.io.PipedOutputStream
import java.util.concurrent.TimeUnit
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Assume.assumeTrue
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder

class ScreenshotAnalysisQuotaTest {
    @get:Rule val temporaryFolder = TemporaryFolder()

    private fun quotaScript(): String {
        val path = "src/main/assets/screenshot-analysis-quota.sh"
        return listOf(File(path), File("app", path)).first { it.isFile }.readText()
    }

    @Test
    fun monitoringAndCleanupAvoidCommandSubstitution() {
        val script = quotaScript()
        // 算術展開は許可し、コマンド置換は読み取り関数の中も含めて検出する。
        val substitution = Regex("""\$\((?!\()|`""")
        val loop = script.substringAfter("exec >/dev/null 2>&1", "")
        assertTrue(loop.contains("while "))
        assertFalse(substitution.containsMatchIn(loop))
        val functions = listOf(
            "read_process_start", "read_cpu_group", "worker_start_matches", "read_worker_group", "cleanup",
        )
        for (name in functions) {
            val body = script.substringAfter("\n$name() {", "").substringBefore("\n}", "")
            assertTrue(name, body.isNotBlank())
            assertFalse(name, substitution.containsMatchIn(body))
        }
    }

    @Test
    fun monitoringDoublesIntervalThenResetsOnGroupChangeAndRestoresLatestGroup() {
        assumeTrue(File("/bin/sh").canExecute())
        val script = quotaScript()
            .replace("/proc/", "proc/")
            .replace("/dev/cpuctl", "cpuctl")
            .replace("/sys/devices/system/cpu/online", "online")
        // Android 固有のコマンド行照合を省き、グループ移動と待機を一時ファイルで再現する。
        val environment = """
            timeout() { :; }
            realpath() { printf '%s\n' "$1"; }
            mkdir() {
                command mkdir "$1" || return 1
                printf '2:cpu:%s\n' "${'$'}{1#cpuctl}" > proc/42/cgroup
            }
            rmdir() { printf '%s\n' "$1" >> removed; }
            checks=0
            sleep() {
                printf '%s\n' "$1" >> intervals
                checks=$((checks + 1))
                case "${'$'}checks" in
                    22) printf '2:cpu:/background\n' > proc/42/cgroup ;;
                    44) rm enabled ;;
                    45) exit 1 ;;
                esac
            }
        """.trimIndent()
        for ((stable, relaxed) in listOf("0.5" to "1", "1" to "2")) {
            val root = temporaryFolder.newFolder()
            val worker = root.resolve("proc/42").apply { mkdirs() }
            worker.resolve("stat").writeText("42 (test ) worker) S ${"0 ".repeat(18)}12345 0\n")
            worker.resolve("status").writeText("Uid: 10001 10001 10001 10001\n")
            worker.resolve("cgroup").writeText("1:cpuset:/other\n2:cpu:/foreground\n")
            root.resolve("cpuctl/foreground").mkdirs()
            root.resolve("cpuctl/background").mkdirs()
            root.resolve("cpuctl/cpu.cfs_quota_us").createNewFile()
            root.resolve("online").writeText("0-7\n")
            root.resolve("enabled").createNewFile()

            val process = ProcessBuilder("/bin/sh", "-s", "--", "42", "10001", "enabled", stable)
                .directory(root).redirectErrorStream(true).start()
            try {
                process.outputStream.bufferedWriter().use { it.write("$environment\n$script") }
                assertTrue(process.waitFor(5, TimeUnit.SECONDS))
                val output = process.inputStream.bufferedReader().use { it.readText() }
                assertEquals(output, 0, process.exitValue())
                assertEquals("READY 16000/20000\n", output)
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
            val cycle = List(10) { "0.1" } + List(10) { stable } + List(2) { relaxed }
            assertEquals(cycle + cycle, root.resolve("intervals").readLines())
            val group = "gct-screenshot-analysis-42-12345"
            assertEquals(
                listOf("cpuctl/foreground/$group", "cpuctl/background/$group"),
                root.resolve("removed").readLines(),
            )
            assertEquals("42\n", root.resolve("cpuctl/background/cgroup.procs").readText())
        }
    }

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

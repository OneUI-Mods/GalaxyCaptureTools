package net.ryuya_dev.galaxycapture

import io.github.libxposed.api.XposedInterface.Chain
import org.junit.Assert.*
import org.junit.Test

class RecordingMixTest {
    private class Recorder(@JvmField val pRecorder: Any)
    private class Buffer {
        @JvmField val shortDataArr = arrayOf(shortArrayOf(80, 20), shortArrayOf(100, 50))
        @JvmField val readSize = intArrayOf(1, 2)
    }

    private class MixCall(val owner: Any, val original: () -> Any?) : Chain {
        val recorder = Recorder(owner)
        val input = Buffer()
        var calls = 0
        override fun getThisObject(): Any = recorder
        override fun getArg(index: Int): Any = if (index == 0) input else error("引数が不正")
        override fun getArgs(): MutableList<Any?> = error("引数配列の複製は禁止")
        override fun getExecutable(): java.lang.reflect.Executable = error("メソッドの照会は不要")
        override fun proceed(): Any? {
            calls++
            return original()
        }
        override fun proceed(args: Array<Any?>): Any? = error("純正の引数を使用する")
        override fun proceedWith(owner: Any): Any? = error("純正のレシーバーを使用する")
        override fun proceedWith(owner: Any, args: Array<out Any>): Any? = error("純正の呼び出しを使用する")
    }

    @Test
    fun singleMixAppliesBothFeaturesOnceAndRestoresNestedOwners() {
        val outer = Any()
        val inner = Any()
        val nested = MixCall(inner) {
            assertTrue(SpeakerMixContext.includePlayback(inner))
            assertFalse(RecordingVolume.usesIndependentLevels(inner))
            "inner"
        }
        val call = MixCall(outer) {
            assertTrue(SpeakerMixContext.includePlayback(outer))
            assertTrue(RecordingVolume.usesIndependentLevels(outer))
            assertEquals("inner", RecordingVolume.mix(nested, true, null) { throw it })
            assertTrue(SpeakerMixContext.includePlayback(outer))
            assertTrue(RecordingVolume.usesIndependentLevels(outer))
            "outer"
        }
        assertEquals("outer", RecordingVolume.mix(call, true, AudioLevels(true, 50, 25)) { throw it })
        assertEquals(1, call.calls)
        assertEquals(1, nested.calls)
        assertArrayEquals(shortArrayOf(20, 20), call.input.shortDataArr[0])
        assertArrayEquals(shortArrayOf(50, 25), call.input.shortDataArr[1])
        assertFalse(SpeakerMixContext.includePlayback(outer))
        assertFalse(RecordingVolume.usesIndependentLevels(outer))
    }

    @Test
    fun originalMixFailureIsPropagatedAfterCleanup() {
        val owner = Any()
        val failure = IllegalStateException()
        val call = MixCall(owner) { throw failure }
        val actual = assertThrows(IllegalStateException::class.java) {
            RecordingVolume.mix(call, true, AudioLevels(true, 100, 100)) { throw it }
        }
        assertSame(failure, actual)
        assertEquals(1, call.calls)
        assertFalse(SpeakerMixContext.includePlayback(owner))
        assertFalse(RecordingVolume.usesIndependentLevels(owner))
    }
}

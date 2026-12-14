package ai.gradium.phonon.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.sin

/** The rate stretcher: right length, steady pitch, no clicks. */
class StretchTest {
    private val rate = 24000

    private fun tone(seconds: Double, hz: Double = 220.0): FloatArray =
        FloatArray((rate * seconds).toInt()) { 0.3f * sin(2.0 * PI * hz * it / rate).toFloat() }

    private fun stretch(signal: FloatArray, speed: Float, chunk: Int = 2000): FloatArray {
        val stretcher = Stretch(speed)
        val out = ArrayList<Float>()
        var at = 0
        while (at < signal.size) {
            val piece = signal.copyOfRange(at, minOf(at + chunk, signal.size))
            for (v in stretcher.process(piece)) out += v
            at += chunk
        }
        for (v in stretcher.flush()) out += v
        return FloatArray(out.size) { out[it] }
    }

    /** The dominant frequency, from how often the signal crosses zero. */
    private fun pitch(signal: FloatArray): Double {
        var crossings = 0
        for (i in 1 until signal.size) {
            if (signal[i - 1] <= 0f && signal[i] > 0f) crossings++
        }
        return crossings / (signal.size.toDouble() / rate)
    }

    @Test
    fun lengthFollowsTheRate() {
        for (speed in floatArrayOf(0.75f, 1.5f, 2f, 3f)) {
            val input = tone(1.0)
            val out = stretch(input, speed)
            val expected = input.size / speed
            // The last frame is padded out and then faded, so the tail can be up to one frame
            // (1024 samples) long. That is 21 ms of fade, inaudible in a screen reader.
            val error = abs(out.size - expected) / expected.toDouble()
            assertTrue("speed $speed gave ${out.size} samples, expected about $expected", error < 0.15)
        }
    }

    @Test
    fun pitchIsUnchanged() {
        val out = stretch(tone(1.0), 1.5f)
        val hz = pitch(out)
        assertTrue("pitch came out at $hz Hz", abs(hz - 220.0) < 15.0)
    }

    @Test
    fun noClicksOrDropouts() {
        // A steady tone has no jumps: a discontinuity at a frame join shows up as a step much
        // larger than the tone's own per-sample movement.
        val input = tone(1.0)
        val out = stretch(input, 1.5f)
        var worst = 0f
        for (i in 1 until out.size) worst = maxOf(worst, abs(out[i] - out[i - 1]))
        val natural = (2.0 * PI * 220.0 / rate * 0.3).toFloat()
        assertTrue("worst step $worst, natural step $natural", worst < natural * 2.5f)
        // A dropout is a run of silence, not a zero crossing: a steady tone passes through zero
        // twice a cycle, and those are not gaps.
        var run = 0
        var longest = 0
        // The last frame is padded out and faded, so the tail is silence by construction: only
        // gaps inside the speech matter.
        for (v in out.copyOfRange(0, out.size - 1200)) {
            run = if (abs(v) < 0.001f) run + 1 else 0
            longest = maxOf(longest, run)
        }
        assertTrue("longest silent run $longest samples", longest < 96)
    }

    @Test
    fun unityIsPassedThrough() {
        // At 1.0 the engine does not build a stretcher at all; this holds the class honest anyway.
        val input = tone(0.5)
        val out = stretch(input, 1.0f)
        assertEquals(input.size.toDouble(), out.size.toDouble(), 1200.0)
    }
}

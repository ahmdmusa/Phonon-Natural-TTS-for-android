package ai.gradium.phonon.tts

import kotlin.math.PI
import kotlin.math.cos

/**
 * Changes how fast audio plays without changing its pitch, for the system's speech rate.
 *
 * WSOLA: the input is read in overlapping frames on a grid whose hop follows the rate, each frame
 * nudged within a small window so it lines up with the tail of the last one, and the frames are
 * cross-faded. It runs on the audio as it arrives, a frame at a time, so the first syllable is not
 * held back waiting for the end of the utterance.
 *
 * At 1.0 the engine skips this entirely; see [PhononService].
 */
class Stretch(rate: Float) {
    private val frame = 1024
    private val hop = frame / 2
    private val step = (hop * rate.coerceIn(0.25f, 4f)).toInt().coerceAtLeast(1)
    private val search = frame / 4
    private val window = FloatArray(frame) { 0.5f - 0.5f * cos(2.0 * PI * it / (frame - 1)).toFloat() }

    /** Input not yet consumed, from [base] onwards. */
    private var buffer = FloatArray(frame * 8)
    private var base = 0
    private var length = 0

    /** Where the next frame would sit on the rate's own grid, before it is nudged. */
    private var nominal = 0

    /** The previous frame, unwindowed, or null before the first one. */
    private var previous: FloatArray? = null

    /** Appends [pcm] and returns whatever can now be played. */
    fun process(pcm: FloatArray): FloatArray {
        append(pcm)
        return drain(last = false)
    }

    /** Returns the tail of the audio, after the last [process]. */
    fun flush(): FloatArray = drain(last = true)

    private fun append(pcm: FloatArray) {
        if (length + pcm.size > buffer.size) {
            val keep = maxOf(0, nominal - search - base)
            val kept = length - keep
            val next = FloatArray(maxOf(buffer.size * 2, kept + pcm.size))
            System.arraycopy(buffer, keep, next, 0, kept)
            buffer = next
            base += keep
            length = kept
        }
        System.arraycopy(pcm, 0, buffer, length, pcm.size)
        length += pcm.size
    }

    private fun drain(last: Boolean): FloatArray {
        val out = ArrayList<Float>()
        // Where the real audio ends, taken before any padding: the tail must stop there, or
        // padding would keep a frame in reach for ever.
        val end = base + length
        while (true) {
            if (last && nominal >= end) break
            // The search window and the frame both have to be there before a frame is made.
            val need = nominal + search - base + frame
            if (need > length) {
                if (!last) break
                val pad = need - length
                if (length + pad > buffer.size) {
                    val next = FloatArray(length + pad)
                    System.arraycopy(buffer, 0, next, 0, length)
                    buffer = next
                }
                length += pad
            }
            val prev = previous
            val at = if (prev == null) nominal else best(prev)
            val start = at - base
            for (j in 0 until hop) {
                val a = if (prev == null) 0f else prev[hop + j] * window[hop + j]
                out += a + buffer[start + j] * window[j]
            }
            previous = buffer.copyOfRange(start, start + frame)
            nominal += step
        }
        if (last) {
            val prev = previous
            if (prev != null) for (j in hop until frame) out += prev[j] * window[j]
            previous = null
        }
        val result = FloatArray(out.size)
        for (i in result.indices) result[i] = out[i]
        return result
    }

    /** The frame near [nominal] whose start best continues [previous], as an absolute index. */
    private fun best(previous: FloatArray): Int {
        var bestAt = nominal
        var bestScore = Float.NEGATIVE_INFINITY
        var shift = -search
        while (shift <= search) {
            val start = nominal + shift - base
            if (start >= 0 && start + frame <= length) {
                var score = 0f
                var j = 0
                while (j < hop) {
                    score += buffer[start + j] * previous[hop + j]
                    j += 1
                }
                if (score > bestScore) {
                    bestScore = score
                    bestAt = nominal + shift
                }
            }
            shift += 8
        }
        return bestAt
    }
}

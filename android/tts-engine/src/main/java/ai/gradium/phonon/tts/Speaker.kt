package ai.gradium.phonon.tts

import android.content.Context
import android.media.AudioAttributes
import android.media.AudioFormat
import android.media.AudioTrack
import android.util.Log
import kotlin.math.abs

/**
 * Plays text with the engine's own checkpoints, for the settings screen's test button: the same
 * split, voices and speed the system engine uses, without going through Android's speech service.
 */
object Speaker {
    private const val TAG = "PhononSpeaker"

    /**
     * Plays [text] now, blocking the calling thread. [voice] overrides the chosen voice for the
     * language it names, which is how the settings screen previews a voice before selecting it.
     * Returns how many pieces were spoken.
     */
    fun speak(context: Context, text: String, rate: Float, voice: Pair<String, String>? = null): Int {
        val track = AudioTrack.Builder()
            .setAudioAttributes(
                AudioAttributes.Builder()
                    .setUsage(AudioAttributes.USAGE_ASSISTANCE_ACCESSIBILITY)
                    .setContentType(AudioAttributes.CONTENT_TYPE_SPEECH)
                    .build(),
            )
            .setAudioFormat(
                AudioFormat.Builder()
                    .setEncoding(AudioFormat.ENCODING_PCM_FLOAT)
                    .setSampleRate(SAMPLE_RATE)
                    .setChannelMask(AudioFormat.CHANNEL_OUT_MONO)
                    .build(),
            )
            .setTransferMode(AudioTrack.MODE_STREAM)
            .build()
        val stretch = if (abs(rate - 1f) > 0.02f) Stretch(rate) else null
        val volume = Models.prefs(context).getFloat("volume", 1f).coerceIn(0f, 1f)
        var pieces = 0
        try {
            track.play()
            for (run in Splitter.runs(text)) {
                val spec = Models.spec(context, run.lang) ?: continue
                val model = Models.acquire(context, spec.code) ?: continue
                synchronized(model.lock) {
                    model.tts.setLanguage(spec.code)
                    val wanted = if (voice?.first == spec.code) voice.second else Models.voice(context, spec)
                    runCatching { model.tts.setVoice(wanted) }
                    val emit: (FloatArray) -> Boolean = { pcm ->
                        val out = if (stretch != null) stretch.process(pcm) else pcm
                        if (volume < 1f) for (i in out.indices) out[i] = out[i] * volume
                        track.write(out, 0, out.size, AudioTrack.WRITE_BLOCKING) >= 0
                    }
                    for (chunk in Splitter.chunks(run)) {
                        model.tts.speak(chunk, emit)
                        pieces++
                    }
                }
            }
            if (stretch != null) {
                val tail = stretch.flush()
                if (tail.isNotEmpty()) track.write(tail, 0, tail.size, AudioTrack.WRITE_BLOCKING)
            }
        } catch (t: Throwable) {
            Log.e(TAG, "speaking failed", t)
        } finally {
            runCatching { track.stop() }
            track.release()
        }
        return pieces
    }

    private const val SAMPLE_RATE = 24000
}

package ai.gradium.phonon.tts

import android.media.AudioFormat
import android.os.Handler
import android.os.Looper
import android.speech.tts.SynthesisCallback
import android.speech.tts.SynthesisRequest
import android.speech.tts.TextToSpeech
import android.speech.tts.TextToSpeechService
import android.speech.tts.Voice
import android.util.Log
import java.util.Locale
import kotlin.concurrent.thread
import kotlin.math.abs
import kotlin.math.roundToInt

/**
 * Phonon as the phone's text-to-speech engine. Android calls [onSynthesizeText] on one thread, one
 * request at a time, and [onStop] from another to cut the current one short.
 *
 * A request is spoken in pieces: mixed Arabic and English is split by script, each run goes to the
 * checkpoint for its language, and the audio is handed to Android as it is generated, so the first
 * clause starts playing while the rest is still being synthesised. Both checkpoints are loaded on
 * demand and freed once the engine has been idle, so nothing sits in memory between requests.
 *
 * Android voices are named `<language>-<speaker>`, such as `ar-Ammar`.
 */
class PhononService : TextToSpeechService() {
    @Volatile private var stopped = false
    @Volatile private var language: String? = null

    private val handler = Handler(Looper.getMainLooper())
    private val release = Runnable { Models.releaseAll() }

    @Volatile private var busy = false

    /** When the last request arrived, for spotting a screen reader's bursts. */
    @Volatile private var lastRequestAt = 0L

    override fun onIsLanguageAvailable(lang: String?, country: String?, variant: String?): Int {
        val code = Models.code(lang) ?: return TextToSpeech.LANG_NOT_SUPPORTED
        return if (Models.spec(this, code) != null) TextToSpeech.LANG_AVAILABLE else TextToSpeech.LANG_NOT_SUPPORTED
    }

    override fun onLoadLanguage(lang: String?, country: String?, variant: String?): Int {
        val result = onIsLanguageAvailable(lang, country, variant)
        if (result >= TextToSpeech.LANG_AVAILABLE) language = Models.code(lang)
        return result
    }

    override fun onGetLanguage(): Array<String> {
        val code = language ?: Models.codes(this).firstOrNull() ?: return arrayOf("", "", "")
        return arrayOf(Locale.forLanguageTag(code).isO3Language, "", "")
    }

    // Answered from the manifest, so the system can list voices without loading a model.
    override fun onGetVoices(): List<Voice> = Models.specs(this).flatMap { spec ->
        spec.voices.map { voice(spec.code, it.name) }
    }

    override fun onIsValidVoiceName(voiceName: String?): Int =
        if (parse(voiceName) != null) TextToSpeech.SUCCESS else TextToSpeech.ERROR

    override fun onLoadVoice(voiceName: String?): Int = onIsValidVoiceName(voiceName)

    override fun onGetDefaultVoiceNameFor(lang: String?, country: String?, variant: String?): String? {
        val code = Models.code(lang) ?: return null
        val spec = Models.spec(this, code) ?: return null
        return name(code, Models.voice(this, spec))
    }

    override fun onStop() {
        stopped = true
    }

    override fun onSynthesizeText(request: SynthesisRequest, callback: SynthesisCallback) {
        stopped = false
        busy = true
        handler.removeCallbacks(release)
        try {
            speak(request, callback)
        } finally {
            busy = false
            // Nothing stays loaded while the engine is idle: a screen reader speaks in bursts and
            // then sits silent for minutes.
            handler.removeCallbacks(release)
            handler.postDelayed(release, IDLE_MS)
        }
    }

    private fun speak(request: SynthesisRequest, callback: SynthesisCallback) {
        val text = request.charSequenceText?.toString().orEmpty()
        CrashLog.write(this, "request: ${text.length} chars, voice=${request.voiceName}, rate=${request.speechRate}")
        if (callback.start(SAMPLE_RATE, AudioFormat.ENCODING_PCM_16BIT, 1) != TextToSpeech.SUCCESS) return
        if (text.isBlank()) {
            callback.done()
            return
        }
        // The reader's own rate, times the extra speed set in the app: a screen reader sends its
        // slider, and the app's setting is what lifts that further for a voice that is easier to
        // follow when it is quick.
        // SynthesisRequest reports the reader's rate as a percentage: 100 is its slider at rest.
        val wanted = (request.speechRate.takeIf { it > 0 } ?: 100) / 100f
        val rate = (wanted * Models.prefs(this).getFloat("rate", 1f)).coerceIn(0.25f, 4f)
        val stretch = if (abs(rate - 1f) > 0.02f) Stretch(rate) else null
        val prefs = Models.prefs(this)
        val mode = prefs.getString("mode", MODE_AUTO) ?: MODE_AUTO
        val started = System.currentTimeMillis()
        val max = callback.maxBufferSize
        val volume = Models.prefs(this).getFloat("volume", 1f).coerceIn(0f, 1f)
        val runs = Splitter.runs(text)
        // Load the second checkpoint while the first speaks, so a mixed sentence does not pause
        // between its Arabic and its English half.
        if (runs.map { it.lang }.distinct().size > 1) {
            val other = runs.first().lang
            thread(name = "phonon-warm") {
                for (run in runs) if (run.lang != other) Models.acquire(this, run.lang)
            }
        }
        // A repeat of a short utterance is served from memory: a screen reader says the same
        // label, heading and error many times, and that should cost nothing.
        // What the engine can see for itself: how long the text is, and whether requests are
        // arriving in a burst the way a screen reader fires them. Both say "this is interface
        // speech" without needing to know which app is asking.
        val now = System.currentTimeMillis()
        val burst = lastRequestAt != 0L && now - lastRequestAt < BURST_MS
        lastRequestAt = now
        val fast = when (mode) {
            MODE_FAST -> true
            MODE_QUALITY -> false
            else -> text.length <= SHORT_CHARS || burst
        }
        CrashLog.write(this, "mode=$mode fast=$fast burst=$burst")
        val key = if (fast && text.length <= CACHE_CHARS) "${request.voiceName}|$rate|$text" else null
        if (key != null) {
            val cached = ClipCache.get(key)
            if (cached != null) {
                val bytes = ByteArray(cached.size * 2)
                for (i in cached.indices) {
                    val v = cached[i].toInt()
                    bytes[2 * i] = (v and 0xFF).toByte()
                    bytes[2 * i + 1] = ((v shr 8) and 0xFF).toByte()
                }
                var at = 0
                while (at < bytes.size) {
                    if (stopped) return
                    val n = minOf(max, bytes.size - at)
                    if (callback.audioAvailable(bytes, at, n) != TextToSpeech.SUCCESS) return
                    at += n
                }
                callback.done()
                Metrics.record(System.currentTimeMillis() - started, text.length, true)
                return
            }
        }
        // A plain growing ShortArray, not a list of boxed values: this is audio, and boxing a
        // quarter of a million samples is how a phone runs out of memory mid-sentence.
        var collected = if (key != null) ShortArray(4096) else null
        var collectedSize = 0
        var firstAt = 0L

        var spoken = 0
        var failure = TextToSpeech.ERROR_SYNTHESIS
        try {
            for (run in runs) {
                if (stopped) break
                val spec = Models.spec(this, run.lang) ?: continue
                CrashLog.write(this, "loading ${spec.code}")
                val model = Models.acquire(this, spec.code)
                CrashLog.write(this, if (model == null) "load failed for ${spec.code}" else "loaded ${spec.code}")
                if (model == null) {
                    failure = TextToSpeech.ERROR_NOT_INSTALLED_YET
                    continue
                }
                val speaker = speakerFor(spec, request.voiceName)
                var ok = true
                synchronized(model.lock) {
                    model.tts.setLanguage(spec.code)
                    runCatching { model.tts.setVoice(speaker) }
                    val emit: (FloatArray) -> Boolean = { pcm ->
                        val out = if (stretch != null) stretch.process(pcm) else pcm
                        if (volume < 1f) for (i in out.indices) out[i] = out[i] * volume
                        if (firstAt == 0L && out.isNotEmpty()) firstAt = System.currentTimeMillis()
                        val into = collected
                        if (into != null) {
                            if (collectedSize + out.size > into.size) {
                                var size = into.size
                                while (size < collectedSize + out.size) size *= 2
                                collected = into.copyOf(size)
                            }
                            val target = collected!!
                            for (v in out) {
                                target[collectedSize++] = (v.coerceIn(-1f, 1f) * 32767f).roundToInt().toShort()
                            }
                        }
                        ok = send(callback, out, max) && ok
                        ok
                    }
                    // A short run goes to the model in one call: the audio still streams out as
                    // it is generated, and each extra call costs a fixed start-up that a screen
                    // reader pays on every label it reads.
                    val pieces = if (fast && run.text.length <= FAST_CHARS) listOf(run.text)
                    else Splitter.chunks(run)
                    for (chunk in pieces) {
                        if (stopped) break
                        model.tts.speak(chunk, emit)
                        spoken++
                    }
                }
                if (!ok || stopped) break
            }
            if (stretch != null && !stopped) {
                val tail = stretch.flush()
                if (tail.isNotEmpty()) send(callback, tail, max)
            }
            if (spoken == 0 && !stopped) {
                fail(callback, failure)
                return
            }
            if (key != null && collectedSize > 0) {
                ClipCache.put(key, collected!!.copyOf(collectedSize))
            }
            callback.done()
            if (firstAt != 0L) Metrics.record(firstAt - started, text.length, false)
            CrashLog.write(this, "done: first audio ${if (firstAt == 0L) -1 else firstAt - started} ms, ${text.length} chars")
        } catch (t: Throwable) {
            Log.e(TAG, "synthesis failed", t)
            CrashLog.write(this, "synthesis failed: ${t.javaClass.name}: ${t.message}")
            CrashLog.write(this, t.stackTraceToString().take(2000))
            fail(callback, TextToSpeech.ERROR_SYNTHESIS)
        }
    }

    /** The voice to speak [spec]'s language with: the one the request names, else the saved one. */
    private fun speakerFor(spec: Spec, requested: String?): String {
        val named = parse(requested)?.takeIf { it.first == spec.code }?.second
        if (named != null && spec.voices.any { it.name == named }) return named
        return Models.voice(this, spec)
    }

    /** Hands [pcm] to Android in pieces no larger than its buffer. False once it stops taking it. */
    private fun send(callback: SynthesisCallback, pcm: FloatArray, max: Int): Boolean {
        if (pcm.isEmpty()) return true
        val bytes = pcm16(pcm)
        var at = 0
        while (at < bytes.size) {
            if (stopped) return false
            val n = minOf(max, bytes.size - at)
            if (callback.audioAvailable(bytes, at, n) != TextToSpeech.SUCCESS) return false
            at += n
        }
        return true
    }

    /** Android only tells the app about an error once the request is done. */
    private fun fail(callback: SynthesisCallback, code: Int) {
        callback.error(code)
        callback.done()
    }

    private fun name(code: String, speaker: String) = "$code-$speaker"

    private fun voice(code: String, speaker: String) = Voice(
        name(code, speaker),
        Locale.forLanguageTag(code),
        Voice.QUALITY_HIGH,
        Voice.LATENCY_LOW,
        false,
        emptySet(),
    )

    /** A voice name as [name] writes it, to its language and speaker, or null if it is not ours. */
    private fun parse(voiceName: String?): Pair<String, String>? {
        val parts = voiceName?.split('-', limit = 2)?.takeIf { it.size == 2 } ?: return null
        val spec = Models.spec(this, parts[0]) ?: return null
        if (spec.voices.none { it.name == parts[1] }) return null
        return parts[0] to parts[1]
    }

    override fun onDestroy() {
        handler.removeCallbacks(release)
        Models.releaseAll()
        super.onDestroy()
    }

    private companion object {
        const val TAG = "PhononService"

        /** What ptts.h hands out: 24 kHz mono. */
        const val SAMPLE_RATE = 24000

        /**
         * How long an idle engine keeps its checkpoints in memory. Loading a checkpoint costs a
         * read of the weights plus the voice conditioning, and a screen reader goes quiet for
         * minutes between paragraphs, so a short timeout would put that cost on the next
         * utterance instead of on the first. Ten minutes keeps the common case free, and the
         * system reclaims the memory anyway when the app is not in use.
         */
        const val IDLE_MS = 90_000L

        /** Longest text kept in the clip cache. Short strings are what a screen reader repeats. */
        const val CACHE_CHARS = 160

        /**
         * A run no longer than this is synthesised in one model call instead of in clauses. The
         * audio streams out during the call, so first audio is not delayed, and the fixed cost of
         * a call is paid once instead of once per clause.
         */
        const val FAST_CHARS = 220

        /** Text this short is interface speech, not prose. */
        const val SHORT_CHARS = 60

        /** Requests closer together than this are a burst, which is what a screen reader does. */
        const val BURST_MS = 2500L

        /** Speed modes: pick by what the request looks like, always fast, or always quality. */
        const val MODE_AUTO = "auto"
        const val MODE_FAST = "fast"
        const val MODE_QUALITY = "quality"

        /** Floats in [-1, 1] to little-endian 16-bit PCM. */
        fun pcm16(pcm: FloatArray): ByteArray {
            val out = ByteArray(pcm.size * 2)
            for (i in pcm.indices) {
                val s = (pcm[i].coerceIn(-1f, 1f) * 32767f).roundToInt()
                out[2 * i] = s.toByte()
                out[2 * i + 1] = (s shr 8).toByte()
            }
            return out
        }
    }
}

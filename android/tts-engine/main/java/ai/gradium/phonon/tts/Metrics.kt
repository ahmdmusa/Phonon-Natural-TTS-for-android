package ai.gradium.phonon.tts

import java.util.ArrayDeque

/**
 * How long the engine takes, measured on the phone it runs on.
 *
 * The only number that matters is time to first audio: the delay between Android asking for
 * speech and the first sample reaching it. It is recorded per utterance and kept in memory, so
 * the settings screen can show it and the user can copy a summary out. Nothing here is sent
 * anywhere.
 */
object Metrics {
    class Sample(val millis: Long, val chars: Int, val fromCache: Boolean)

    private const val KEEP = 40
    private val samples = ArrayDeque<Sample>()

    @Synchronized
    fun record(millis: Long, chars: Int, fromCache: Boolean) {
        samples.addFirst(Sample(millis, chars, fromCache))
        while (samples.size > KEEP) samples.removeLast()
    }

    @Synchronized
    fun last(): Sample? = samples.peekFirst()

    @Synchronized
    fun clear() = samples.clear()

    @Synchronized
    fun count(): Int = samples.size

    /** A plain-text summary, meant to be copied and sent on. */
    @Synchronized
    fun summary(): String {
        val all = samples.toList()
        if (all.isEmpty()) return ""
        val fresh = all.filter { !it.fromCache }
        val cached = all.size - fresh.size
        fun stats(list: List<Sample>): String {
            if (list.isEmpty()) return "-"
            val ms = list.map { it.millis }.sorted()
            return "${ms.average().toInt()} ms average, ${ms.first()} ms best, ${ms.last()} ms worst"
        }
        return buildString {
            appendLine("utterances measured: ${all.size}, served from cache: $cached")
            appendLine("first audio, all: ${stats(all)}")
            appendLine("first audio, synthesised: ${stats(fresh)}")
            val l = all.first()
            append("last: ${l.millis} ms for ${l.chars} characters")
        }
    }
}

/**
 * The last few short utterances, kept as 16-bit PCM, keyed by voice, rate and text.
 *
 * A screen reader repeats the same strings constantly: a row label, a heading, the same error.
 * Serving those from memory removes the model call entirely. Only short text is kept; a whole
 * paragraph rarely repeats word for word and would cost more memory than it saves.
 */
object ClipCache {
    private val map = object : LinkedHashMap<String, ShortArray>(64, 0.75f, true) {}
    private var bytes = 0L

    private const val MAX_BYTES = 6L * 1024 * 1024

    @Synchronized
    fun get(key: String): ShortArray? = map[key]

    @Synchronized
    fun put(key: String, pcm: ShortArray) {
        val size = pcm.size * 2L
        if (size > MAX_BYTES) return
        map.remove(key)?.let { bytes -= it.size * 2L }
        map[key] = pcm
        bytes += size
        val it = map.entries.iterator()
        while (bytes > MAX_BYTES && it.hasNext()) {
            val e = it.next()
            bytes -= e.value.size * 2L
            it.remove()
        }
    }

    @Synchronized
    fun clear() {
        map.clear()
        bytes = 0
    }

    @Synchronized
    fun count(): Int = map.size
}

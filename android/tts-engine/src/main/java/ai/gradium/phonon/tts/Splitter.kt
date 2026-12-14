package ai.gradium.phonon.tts

/**
 * Text for synthesis, cut into the pieces one engine call each: first by script, so Arabic goes to
 * the Arabic checkpoint and Latin to the English one, then into clauses, so the first audio comes
 * back before the rest of the sentence has been synthesised.
 *
 * A screen reader sends a fragment at a time and interrupts constantly, so the first piece is kept
 * short on purpose. Characters that carry no script of their own (spaces, digits, punctuation)
 * stay with the text around them: an Arabic sentence with "Wi-Fi" in it keeps the Latin word in one
 * English piece, and a number is read by the language it sits in.
 */
object Splitter {
    /** The language codes the checkpoints answer to. */
    const val ARABIC = "ar"
    const val ENGLISH = "en"

    /** Characters in one synthesis call: short for the first, longer after it. */
    private const val FIRST = 48
    private const val REST = 110

    /**
     * The same for Arabic, shorter: the Arabic checkpoint is about twice the work per second of
     * speech as the English one, so its first clause is kept smaller to start sooner.
     */
    private const val FIRST_ARABIC = 32

    /**
     * The first piece ends at the first word boundary after this many characters, so speech starts
     * on the first word instead of after a fixed run of them. Everything past the first word is
     * silence the user sits through.
     */
    private const val FIRST_MIN_ARABIC = 6
    private const val FIRST_MIN_ENGLISH = 8

    /** One stretch of text in one language. */
    class Run(val lang: String, val text: String)

    private const val NEUTRAL = 0
    private const val AR = 1
    private const val EN = 2

    /** The script of a character, or [NEUTRAL] when it has none of its own. */
    private fun script(c: Char): Int = when {
        c in '\u0600'..'\u06FF' || c in '\u0750'..'\u077F' || c in '\u08A0'..'\u08FF' ||
            c in '\uFB50'..'\uFDFF' || c in '\uFE70'..'\uFEFF' -> AR
        c in 'a'..'z' || c in 'A'..'Z' || c in '\u00C0'..'\u024F' || c in '\u1E00'..'\u1EFF' -> EN
        else -> NEUTRAL
    }

    /**
     * Whether a character is a pictograph rather than text: emoji, dingbats, the variation
     * selectors that join them. They carry no pronunciation in either language, so they are
     * dropped instead of being handed to a tokenizer that has no token for them.
     */
    private fun isPictograph(c: Char): Boolean =
        c in '\u2600'..'\u27BF' || c in '\u2B00'..'\u2BFF' || c == '\uFE0F' || c == '\u200D' ||
            c in '\uD83C'..'\uD83E'

    /** [text] as runs of one language each, in the order it is written. */
    fun runs(text: String): List<Run> {
        val out = ArrayList<Run>()
        val piece = StringBuilder()
        var current = NEUTRAL
        for (c in text) {
            if (isPictograph(c)) {
                piece.append(' ')
                continue
            }
            val s = script(c)
            if (s != NEUTRAL && current != NEUTRAL && s != current) {
                add(out, current, piece)
                current = NEUTRAL
            }
            if (s != NEUTRAL) current = s
            piece.append(c)
        }
        add(out, current, piece)
        val merged = ArrayList<Run>(out.size)
        for (run in out) {
            val last = merged.lastOrNull()
            if (last != null && last.lang == run.lang) {
                merged[merged.size - 1] = Run(last.lang, last.text + " " + run.text)
            } else {
                merged += run
            }
        }
        return merged.filter { it.text.isNotBlank() }
    }

    private fun add(out: MutableList<Run>, script: Int, piece: StringBuilder) {
        if (piece.isBlank()) {
            piece.setLength(0)
            return
        }
        val lang = when (script) {
            AR -> ARABIC
            EN -> ENGLISH
            else -> if (out.isEmpty()) ENGLISH else out.last().lang
        }
        out += Run(lang, piece.toString().trim())
        piece.setLength(0)
    }

    /**
     * [run] as the pieces to synthesise one at a time: clauses where the punctuation allows, and
     * longer stretches broken at a space when it does not.
     */
    fun chunks(run: Run): List<String> {
        val out = ArrayList<String>()
        val piece = StringBuilder()
        val ceiling = if (run.lang == ARABIC) FIRST_ARABIC else FIRST
        // Only a first clause longer than the ceiling is cut early: short text is spoken whole,
        // and splitting it would buy nothing and cost another model call.
        val firstClause = clauses(run.text).firstOrNull().orEmpty()
        val firstLimit = if (firstClause.length <= ceiling) ceiling else
            firstWordEnd(firstClause, if (run.lang == ARABIC) FIRST_MIN_ARABIC else FIRST_MIN_ENGLISH, ceiling)
                .let { if (it > 0) it else ceiling }
        for (clause in clauses(run.text)) {
            val limit = if (out.isNotEmpty()) REST else firstLimit
            if (piece.isNotEmpty() && piece.length + clause.length + 1 > limit) {
                out += piece.toString().trim()
                piece.setLength(0)
            }
            for (part in breakLong(clause, limit)) {
                if (piece.isNotEmpty() && piece.length + part.length + 1 > limit) {
                    out += piece.toString().trim()
                    piece.setLength(0)
                }
                if (piece.isNotEmpty()) piece.append(' ')
                piece.append(part)
            }
        }
        if (piece.isNotBlank()) out += piece.toString().trim()
        return out.filter { it.isNotBlank() }
    }

    /**
     * Where the first piece should end: the first space at or after [min] characters, and never
     * past [ceiling]. Zero when the text has no such space, so the caller uses [ceiling].
     */
    private fun firstWordEnd(text: String, min: Int, ceiling: Int): Int {
        if (text.length <= min) return text.length
        var at = min
        while (at < text.length && at < ceiling) {
            if (text[at] == ' ') return at
            at += 1
        }
        return 0
    }

    /** Sentences and clauses, punctuation kept with the words it follows. */
    private fun clauses(text: String): List<String> {
        val out = ArrayList<String>()
        val piece = StringBuilder()
        for (c in text) {
            piece.append(c)
            if (c in ".!?،؟؛;:\n…" || c == '。') {
                if (piece.isNotBlank()) out += piece.toString().trim()
                piece.setLength(0)
            }
        }
        if (piece.isNotBlank()) out += piece.toString().trim()
        return out
    }

    /** [clause] split at spaces into pieces no longer than [limit] characters. */
    private fun breakLong(clause: String, limit: Int): List<String> {
        if (clause.length <= limit) return listOf(clause)
        val out = ArrayList<String>()
        var start = 0
        while (start < clause.length) {
            var end = minOf(start + limit, clause.length)
            if (end < clause.length) {
                val space = clause.lastIndexOf(' ', end - 1)
                if (space > start) end = space
            }
            out += clause.substring(start, end).trim()
            start = end
        }
        return out.filter { it.isNotBlank() }
    }
}

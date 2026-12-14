package ai.gradium.phonon.tts

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test

/** The split a screen reader depends on: right language per piece, short first piece. */
class SplitterTest {
    private fun runs(text: String) = Splitter.runs(text).map { it.lang to it.text }

    @Test
    fun englishIsOneRun() {
        assertEquals(listOf("en" to "Hello there."), runs("Hello there."))
    }

    @Test
    fun arabicIsOneRun() {
        assertEquals(listOf("ar" to "مرحبا بك"), runs("مرحبا بك"))
    }

    @Test
    fun mixedTextAlternates() {
        assertEquals(
            listOf("ar" to "افتح الـ", "en" to "settings", "ar" to "الآن"),
            runs("افتح الـ settings الآن"),
        )
    }

    @Test
    fun digitsStayWithTheirLanguage() {
        assertEquals(listOf("ar" to "الساعة 3 الآن"), runs("الساعة 3 الآن"))
        assertEquals(listOf("en" to "Battery 80 percent"), runs("Battery 80 percent"))
    }

    @Test
    fun firstChunkIsShortAndOrderIsKept() {
        val text = "الإعدادات ثم الصوت ثم اللغة العربية ثم الإنجليزية ثم السرعة ثم الاختبار النهائي للجملة"
        val chunks = Splitter.chunks(Splitter.Run("ar", text))
        assertTrue("first chunk was ${chunks.first().length} chars", chunks.first().length <= 60)
        assertEquals(text.replace(" ", ""), chunks.joinToString("") { it.replace(" ", "") })
    }

    @Test
    fun shortClausesRideTogether() {
        // Fewer calls means less work per utterance, so short clauses are merged up to the limit.
        assertEquals(listOf("One. Two! Three?"), Splitter.chunks(Splitter.Run("en", "One. Two! Three?")))
    }

    @Test
    fun clausesSplitWhenTheyFillTheLimit() {
        val text = "One two three four five six seven eight. Nine ten eleven twelve thirteen fourteen."
        val chunks = Splitter.chunks(Splitter.Run("en", text))
        assertTrue("got $chunks", chunks.size >= 2)
        assertEquals(text.replace(" ", ""), chunks.joinToString("") { it.replace(" ", "") })
    }

    @Test
    fun longSentenceBreaksAtSpaces() {
        val text = (1..40).joinToString(" ") { "word$it" }
        val chunks = Splitter.chunks(Splitter.Run("en", text))
        assertTrue(chunks.all { it.length <= 110 })
        assertEquals(text.replace(" ", ""), chunks.joinToString("") { it.replace(" ", "") })
    }
}

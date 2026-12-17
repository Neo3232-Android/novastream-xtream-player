package com.neo.novastream

import com.neo.novastream.ui.episodeSummary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class EpisodeSummaryTest {

    @Test
    fun `short description stays whole and untrimmed`() {
        val plot = "Meredith starts her first day as an intern."
        val summary = episodeSummary(plot)
        assertEquals(plot, summary.text)
        assertFalse(summary.trimmed)
    }

    @Test
    fun `long description keeps first complete sentences only`() {
        val plot = "Meet Meredith Grey, daughter of a famous surgeon. " +
            "She shoos away her companion, saying she will be late " +
            "for her first day of work. Cristina Yang is a highly " +
            "competitive graduate who befriends Meredith on day one. " +
            "George is a quirky, warm-hearted man who learns a lesson " +
            "about himself. Izzie is a former model who does not get " +
            "any special treatment on her first day at the hospital."
        val summary = episodeSummary(plot)
        assertTrue(summary.trimmed)
        assertTrue(summary.text.length <= 195)
        // Ends at a complete sentence, never mid-word/mid-sentence.
        assertTrue(summary.text.endsWith("."))
        assertTrue(plot.startsWith(summary.text))
        assertFalse(summary.text.contains("George"))
    }

    @Test
    fun `abbreviations do not end a sentence early`() {
        val plot = "Dr. Bailey oversees the new interns on their first " +
            "shift at the hospital, and she is not impressed by any of " +
            "them yet. Meredith makes a decision that surprises " +
            "everyone in the operating room during a difficult surgery. " +
            "Later, the interns gather and talk about the long day."
        val summary = episodeSummary(plot)
        assertTrue(summary.trimmed)
        assertTrue(summary.text.startsWith("Dr. Bailey oversees"))
        assertTrue(summary.text.endsWith("."))
        assertTrue(plot.startsWith(summary.text))
    }

    @Test
    fun `one huge first sentence cuts at a word boundary`() {
        val plot = "word ".repeat(80).trim() + "."
        val summary = episodeSummary(plot)
        assertTrue(summary.trimmed)
        assertTrue(summary.text.endsWith("…"))
        // Head is whole words only: it is a prefix of the plot that
        // ends exactly where a space follows in the original.
        val head = summary.text.dropLast(1)
        assertTrue(plot.startsWith(head))
        assertEquals(' ', plot[head.length])
    }

    @Test
    fun `arabic sentences trim at a complete sentence`() {
        val plot = "تبدأ ميريديث أول يوم لها في المستشفى وتواجه " +
            "تحديات كبيرة مع زملائها الجدد في قسم الجراحة. " +
            "هل ستنجح في إثبات نفسها أمام الدكتورة بيلي الصارمة؟ " +
            "في نفس الوقت يحاول جورج التأقلم مع حياته الجديدة " +
            "كطبيب متدرب ويتعلم درسا مهما عن العمل الجماعي والثقة. " +
            "وفي نهاية اليوم يجتمع المتدربون ويتحدثون عن أول يوم " +
            "لهم في المستشفى وما تعلموه من هذه التجربة الصعبة."
        val summary = episodeSummary(plot)
        assertTrue(summary.trimmed)
        assertTrue(
            summary.text.endsWith(".") || summary.text.endsWith("؟"),
        )
        assertTrue(plot.replace(Regex("\\s+"), " ").startsWith(summary.text))
    }

    @Test
    fun `messy whitespace is collapsed`() {
        val summary = episodeSummary("  First   sentence here.\n\nSecond one.  ")
        assertEquals("First sentence here. Second one.", summary.text)
        assertFalse(summary.trimmed)
    }
}

package com.example.ielts.ui.vocabulary.passage

import com.example.ielts.data.datasource.VocabularyDataSource
import com.example.ielts.data.datasource.VocabularyWord
import com.example.ielts.data.local.StoryTargetWord
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class VocabularyPassageEngineTest {

    private fun word(id: String, topic: String, word: String, example: String) = VocabularyWord(
        id, topic, word, "", "verb", 6.5, "nghĩa", "", example, "dịch $id", "", "", ""
    )

    @Test
    fun `tim duoc dang bien doi cua tu`() {
        val find = VocabularyPassageEngine::findForm
        assertEquals("deteriorated", find("The air deteriorated fast.", "deteriorate"))
        assertEquals("bio-indicators", find("Nymphs are bio-indicators.", "bio-indicator"))
        assertEquals("hierarchical order", find("A feudal hierarchical order fell.", "hierarchical-order"))
        assertEquals("pulling your leg", find("He was pulling your leg.", "pull someone's leg"))
        assertEquals("kills two birds with one stone", find("It kills two birds with one stone.", "kill two birds with one stone"))
    }

    @Test
    fun `khong nhan nham tu nam trong tu khac`() {
        assertNull(VocabularyPassageEngine.findForm("The party was fun.", "art"))
        assertNull(VocabularyPassageEngine.findForm("Nothing here.", "mitigate"))
    }

    @Test
    fun `tim duoc tu trong hau het cau vi du cua kho`() {
        val missing = VocabularyDataSource.allWords.filter { VocabularyPassageEngine.findForm(it.example, it.word) == null }
        assertTrue("Không tìm thấy: ${missing.map { it.word }}", missing.size <= 3)
    }

    @Test
    fun `ghep cau vi du chia doan theo chu de va giu ten rieng`() {
        val result = VocabularyPassageEngine.composeFromExamples(
            listOf(
                word("1", "env", "mitigate", "Trees mitigate heat."),
                word("2", "env", "deteriorate", "The air can deteriorate."),
                word("3", "env", "assess", "IELTS examiners assess essays."),
                word("4", "edu", "syllabus", "The syllabus is clear.")
            )
        )
        assertEquals(
            "Trees mitigate heat. In addition, the air can deteriorate. IELTS examiners assess essays.\n\nThe syllabus is clear.",
            result.content
        )
        assertEquals("dịch 1 dịch 2 dịch 3\n\ndịch 4", result.translationVi)
        assertEquals(listOf("mitigate", "deteriorate", "assess", "syllabus"), result.targetWords.map { it.formInStory })
        assertFalse(result.isAiGenerated)
    }

    @Test
    fun `to dam moi lan xuat hien va khong chong vung`() {
        val text = "Order matters. The hierarchical order failed."
        val ranges = VocabularyPassageEngine.findRanges(
            text, listOf(StoryTargetWord(savedWordId = "a", word = "order", formInStory = "order"),
                StoryTargetWord(savedWordId = "b", word = "hierarchical-order", formInStory = "hierarchical order"))
        )
        assertEquals(listOf("Order" to "a", "hierarchical order" to "b"), ranges.map { text.substring(it.start, it.end) to it.word.savedWordId })
    }
}

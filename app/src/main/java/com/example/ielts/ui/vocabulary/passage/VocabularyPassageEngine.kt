package com.example.ielts.ui.vocabulary.passage

import com.example.ielts.data.datasource.VocabularyWord
import com.example.ielts.data.local.PassageSource
import com.example.ielts.data.local.PassageWordForm
import com.example.ielts.data.local.SavedPassage

/** Vị trí của một từ vựng trong đoạn văn, dùng để tô đậm và bắt sự kiện chạm. */
data class WordRange(val wordId: String, val start: Int, val end: Int)

/**
 * Phần xử lý chữ, không phụ thuộc Android nên kiểm thử được bằng unit test:
 * tìm từ vựng trong câu, ghép câu ví dụ thành đoạn, và tính vị trí cần tô đậm.
 */
object VocabularyPassageEngine {
    const val MIN_WORDS = 3
    const val MAX_WORDS = 8

    private val CONNECTORS = listOf("In addition, ", "Moreover, ", "At the same time, ", "Furthermore, ")

    /** Chỉ những từ mở đầu này mới chắc chắn viết thường được (không phải tên riêng như "IELTS"). */
    private val SAFE_FIRST_WORDS = setOf("The", "A", "An", "It", "This", "These", "Many", "Most", "Some")

    /**
     * Tìm dạng của [word] trong [text]. Thử lần lượt:
     * 1. Khớp nguyên từ (coi dấu gạch nối như khoảng trắng).
     * 2. Khớp phần gốc của từng từ, cho phép chen tối đa 2 từ ("the ball is now in the ... court").
     * 3. Với thành ngữ bắt đầu bằng động từ bất quy tắc ("give" -> "gave"): bỏ từ đầu rồi tìm lại.
     */
    fun findForm(text: String, word: String): String? {
        val parts = Regex("[A-Za-z']+").findAll(word).map { it.value }.toList()
        if (parts.isEmpty()) return null

        val exact = parts.joinToString("[\\s-]+") { Regex.escape(it) }
        firstMatch(text, exact)?.let { return it }

        firstMatch(text, parts.joinToString("[\\s-]+(?:[A-Za-z']+[\\s-]+){0,2}?") { stemPattern(it) })?.let { return it }

        return if (parts.size >= 4) firstMatch(text, parts.drop(1).joinToString("[\\s-]+") { stemPattern(it) }) else null
    }

    private fun firstMatch(text: String, pattern: String): String? =
        Regex("(?<![A-Za-z])$pattern(?![A-Za-z])", RegexOption.IGNORE_CASE).find(text)?.value

    private fun stemPattern(part: String): String = when {
        part.equals("someone's", true) || part.equals("one's", true) -> "[A-Za-z']+"
        part.length <= 3 -> Regex.escape(part)
        else -> Regex.escape(part.take(maxOf(3, part.length - 2))) + "[A-Za-z]*"
    }

    /** Ghép các câu ví dụ có sẵn thành đoạn văn. Mỗi chủ đề là một đoạn, không cần mạng hay AI. */
    fun composeFromExamples(words: List<VocabularyWord>, id: Long): SavedPassage {
        val groups = words.groupBy { it.topicId }.values
        val passage = groups.joinToString("\n\n") { group ->
            group.mapIndexed { index, word -> if (index == 0) word.example else connect(word.example, index) }
                .joinToString(" ")
        }
        val forms = words.mapNotNull { word -> findForm(word.example, word.word)?.let { PassageWordForm(word.id, it) } }
        val foundIds = forms.map { it.wordId }.toSet()
        return SavedPassage(
            id = id,
            title = "Ghép câu ví dụ: " + words.take(3).joinToString(", ") { it.word },
            passage = passage,
            translationVi = groups.joinToString("\n\n") { group -> group.joinToString(" ") { it.exampleVi } },
            wordForms = forms,
            missingWords = words.filter { it.id !in foundIds }.map { it.word },
            source = PassageSource.EXAMPLES
        )
    }

    private fun connect(sentence: String, index: Int): String {
        if (sentence.substringBefore(' ') !in SAFE_FIRST_WORDS) return sentence
        return CONNECTORS[(index - 1) % CONNECTORS.size] + sentence.replaceFirstChar { it.lowercase() }
    }

    /** Tìm mọi vị trí cần tô đậm; các vùng không chồng lên nhau và được xếp theo thứ tự trong bài. */
    fun findRanges(passage: String, forms: List<PassageWordForm>): List<WordRange> {
        val ranges = mutableListOf<WordRange>()
        // Cụm dài trước, để "hierarchical order" không bị cắt bởi "order".
        forms.filter { it.form.isNotBlank() }.sortedByDescending { it.form.length }.forEach { item ->
            Regex("(?<![A-Za-z])${Regex.escape(item.form)}(?![A-Za-z])", RegexOption.IGNORE_CASE)
                .findAll(passage)
                .map { WordRange(item.wordId, it.range.first, it.range.last + 1) }
                .filter { new -> ranges.none { new.start < it.end && it.start < new.end } }
                .forEach { ranges.add(it) }
        }
        return ranges.sortedBy { it.start }
    }
}

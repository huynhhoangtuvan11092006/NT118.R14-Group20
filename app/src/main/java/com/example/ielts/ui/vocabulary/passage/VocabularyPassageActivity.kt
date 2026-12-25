package com.example.ielts.ui.vocabulary.passage

import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.os.Bundle
import android.text.SpannableString
import android.text.Spanned
import android.text.TextPaint
import android.text.method.LinkMovementMethod
import android.text.style.ClickableSpan
import android.view.View
import android.widget.TextView
import android.widget.Toast
import androidx.activity.viewModels
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.ViewModelProvider
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import com.example.ielts.R
import com.example.ielts.data.datasource.VocabularyDataSource
import com.example.ielts.data.datasource.VocabularyWord
import com.example.ielts.data.local.SavedVocabStory
import com.example.ielts.data.local.StudyTimeTracker
import com.google.android.material.chip.ChipGroup
import kotlinx.coroutines.launch

/**
 * Màn hình "Đoạn văn từ vựng": chọn 3-8 từ đã học -> AI (hoặc ghép câu ví dụ) viết thành đoạn văn
 * -> đọc từ trong ngữ cảnh, chạm vào từ được tô đậm để xem lại nghĩa.
 */
class VocabularyPassageActivity : AppCompatActivity() {

    private val viewModel: VocabularyPassageViewModel by viewModels {
        // Truyền thẳng application để mỗi lần chạy test dùng đúng dữ liệu của nó
        ViewModelProvider.AndroidViewModelFactory(application)
    }
    private var isTranslationVisible = false
    private var shownPassageId: String? = null

    private lateinit var groupWords: ChipGroup
    private lateinit var tvSelectedCount: TextView
    private lateinit var btnGenerate: View
    private lateinit var btnCompose: View
    private lateinit var tvTranslation: TextView
    private lateinit var btnToggleTranslation: TextView

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_vocabulary_passage)

        groupWords = findViewById(R.id.groupWords)
        tvSelectedCount = findViewById(R.id.tvSelectedCount)
        btnGenerate = findViewById(R.id.btnGenerate)
        btnCompose = findViewById(R.id.btnCompose)
        tvTranslation = findViewById(R.id.tvTranslation)
        btnToggleTranslation = findViewById(R.id.btnToggleTranslation)

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnLearnFirst).setOnClickListener { finish() }
        btnGenerate.setOnClickListener { viewModel.generateWithAi() }
        btnCompose.setOnClickListener { viewModel.composeFromExamples() }
        btnToggleTranslation.setOnClickListener {
            isTranslationVisible = !isTranslationVisible
            renderTranslation()
        }

        viewModel.initialize(intent.getStringArrayExtra(EXTRA_WORD_IDS)?.toList().orEmpty())
        lifecycleScope.launch {
            repeatOnLifecycle(Lifecycle.State.STARTED) { viewModel.state.collect(::render) }
        }
    }

    private fun render(state: PassageUiState) {
        // Chưa học đủ từ thì hướng dẫn đi học flashcard trước.
        val hasEnoughWords = state.candidates.size >= VocabularyPassageEngine.MIN_WORDS
        findViewById<View>(R.id.layoutEmpty).isVisible = !hasEnoughWords
        findViewById<View>(R.id.layoutPicker).isVisible = hasEnoughWords

        renderWordChips(state)
        tvSelectedCount.text = getString(
            R.string.passage_selected_count, state.selectedIds.size,
            VocabularyPassageEngine.MIN_WORDS, VocabularyPassageEngine.MAX_WORDS
        )
        for (button in listOf(btnGenerate, btnCompose)) {
            button.isEnabled = state.canGenerate
            button.alpha = if (state.canGenerate) 1f else 0.5f
        }

        findViewById<View>(R.id.layoutLoading).isVisible = state.isLoading
        findViewById<View>(R.id.layoutError).isVisible = state.errorMessage != null
        findViewById<TextView>(R.id.tvError).text = state.errorMessage

        renderPassage(state.current)
        renderHistory(state.history)
    }

    private fun renderWordChips(state: PassageUiState) {
        if (groupWords.childCount != state.candidates.size) {
            groupWords.removeAllViews()
            state.candidates.forEach { word ->
                val chip = layoutInflater.inflate(R.layout.item_passage_word_chip, groupWords, false) as TextView
                chip.text = word.word
                chip.setOnClickListener {
                    if (!viewModel.toggleWord(word.id)) {
                        val message = getString(R.string.passage_max_words, VocabularyPassageEngine.MAX_WORDS)
                        Toast.makeText(this, message, Toast.LENGTH_SHORT).show()
                    }
                }
                groupWords.addView(chip)
            }
        }
        state.candidates.forEachIndexed { index, word ->
            val selected = word.id in state.selectedIds
            val chip = groupWords.getChildAt(index) as TextView
            chip.isSelected = selected
            chip.isEnabled = !state.isLoading
            chip.setBackgroundResource(if (selected) R.drawable.bg_chip_selected_pill_blue else R.drawable.bg_chip_unselected_pill)
            chip.setTextColor(getColor(if (selected) R.color.white else R.color.text_primary))
        }
    }

    private fun renderPassage(passage: SavedVocabStory?) {
        val card = findViewById<View>(R.id.cardPassage)
        card.isVisible = passage != null
        if (passage?.id == shownPassageId) return
        shownPassageId = passage?.id
        if (passage == null) return

        isTranslationVisible = false
        findViewById<TextView>(R.id.tvPassageSource).setText(
            if (passage.isAiGenerated) R.string.passage_source_ai else R.string.passage_source_examples
        )
        findViewById<TextView>(R.id.tvPassageTitle).text = passage.title
        findViewById<TextView>(R.id.tvPassage).apply {
            text = highlightWords(passage)
            movementMethod = LinkMovementMethod.getInstance()
        }
        findViewById<TextView>(R.id.tvMissingWords).apply {
            val missing = passage.targetWords.filter { it.formInStory.isBlank() }
            isVisible = missing.isNotEmpty()
            text = getString(R.string.passage_missing_words, missing.joinToString(", ") { it.word })
        }
        tvTranslation.text = passage.translationVi
        btnToggleTranslation.isVisible = passage.translationVi.isNotBlank()
        renderTranslation()
        card.post { card.requestRectangleOnScreen(android.graphics.Rect(0, 0, card.width, card.height)) }
    }

    private fun renderTranslation() {
        tvTranslation.isVisible = isTranslationVisible
        btnToggleTranslation.setText(if (isTranslationVisible) R.string.passage_hide_translation else R.string.passage_show_translation)
    }

    /** Biến mỗi từ vựng trong đoạn văn thành một vùng tô đậm có thể chạm. */
    private fun highlightWords(passage: SavedVocabStory): SpannableString {
        val text = SpannableString(passage.content)
        VocabularyPassageEngine.findRanges(passage.content, passage.targetWords).forEach { range ->
            val word = range.word.toVocabularyWord()
            text.setSpan(object : ClickableSpan() {
                override fun onClick(widget: View) = showWordDetail(word)
                override fun updateDrawState(paint: TextPaint) {
                    paint.color = Color.parseColor("#2563EB")
                    paint.typeface = Typeface.create(paint.typeface, Typeface.BOLD)
                }
            }, range.start, range.end, Spanned.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
        return text
    }

    private fun showWordDetail(word: VocabularyWord) {
        AlertDialog.Builder(this)
            .setTitle(word.word)
            .setMessage(
                "${word.phonetic}  •  ${VocabularyDataSource.formatPartOfSpeech(word.pos)}\n\n" +
                    "${word.meaningVi}\n${word.definition}\n\nVD: ${word.example}"
            )
            .setPositiveButton("Đóng", null)
            .show()
    }

    private fun renderHistory(history: List<SavedVocabStory>) {
        findViewById<View>(R.id.tvHistoryHeader).isVisible = history.isNotEmpty()
        val list = findViewById<android.widget.LinearLayout>(R.id.layoutHistory)
        list.removeAllViews()
        history.forEach { passage ->
            val row = layoutInflater.inflate(R.layout.item_passage_history, list, false)
            row.findViewById<TextView>(R.id.tvHistoryTitle).text = passage.title
            row.findViewById<TextView>(R.id.tvHistoryPreview).text = passage.content
            row.setOnClickListener { viewModel.open(passage) }
            row.findViewById<View>(R.id.btnDeletePassage).setOnClickListener { confirmDelete(passage) }
            list.addView(row)
        }
    }

    private fun confirmDelete(passage: SavedVocabStory) {
        AlertDialog.Builder(this)
            .setTitle("Xóa đoạn văn này?")
            .setMessage(passage.title)
            .setPositiveButton("Xóa") { _, _ -> viewModel.delete(passage) }
            .setNegativeButton("Hủy", null)
            .show()
    }

    override fun onResume() {
        super.onResume()
        StudyTimeTracker.startActiveSession()
    }

    override fun onPause() {
        super.onPause()
        StudyTimeTracker.endActiveSession(this)
    }

    companion object {
        private const val EXTRA_WORD_IDS = "extra_passage_word_ids"

        fun start(context: Context, wordIds: Array<String> = emptyArray()) {
            context.startActivity(
                Intent(context, VocabularyPassageActivity::class.java).putExtra(EXTRA_WORD_IDS, wordIds)
            )
        }
    }
}

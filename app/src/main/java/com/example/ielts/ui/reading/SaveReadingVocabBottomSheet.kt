package com.example.ielts.ui.reading

import android.content.Context
import android.os.Bundle
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ScrollView
import android.widget.TextView
import android.widget.Toast
import androidx.appcompat.widget.AppCompatButton
import androidx.lifecycle.lifecycleScope
import com.example.ielts.R
import com.example.ielts.data.local.SavedReadingWord
import com.example.ielts.data.local.SavedVocabularyManager
import com.example.ielts.data.local.SaveWordStatus
import com.example.ielts.data.remote.ApiClient
import com.example.ielts.data.remote.dto.VocabLookupRequest
import com.example.ielts.utils.Constants
import com.google.android.material.bottomsheet.BottomSheetDialogFragment
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

class SaveReadingVocabBottomSheet : BottomSheetDialogFragment() {

    private var targetWord: String = ""
    private var contextSentence: String = ""
    private var readingTestId: String = ""
    private var readingTestTitle: String = ""
    private var passageNumber: Int = 1

    // Loaded AI Data variables
    private var loadedIpa: String = ""
    private var loadedPos: String = ""
    private var loadedCefr: String = ""
    private var loadedBand: Double = 0.0
    private var loadedMeaningVi: String = ""
    private var loadedEnglishDefinition: String = ""
    private var loadedExampleVi: String = ""
    private var loadedCollocations: String = ""
    private var loadedSynonyms: String = ""
    private var loadedAntonyms: String = ""

    private lateinit var layoutLoading: View
    private lateinit var scrollViewContent: ScrollView
    private lateinit var tvWord: TextView
    private lateinit var tvPos: TextView
    private lateinit var tvPhonetic: TextView
    private lateinit var tvCefrBand: TextView
    private lateinit var tvMeaningVi: TextView
    private lateinit var tvDefinition: TextView
    private lateinit var tvOriginalSentence: TextView
    private lateinit var tvExampleVi: TextView
    private lateinit var tvSource: TextView
    private lateinit var layoutExtraInfo: View
    private lateinit var tvCollocations: TextView
    private lateinit var tvSynonyms: TextView
    private lateinit var tvAntonyms: TextView
    private lateinit var btnSaveWord: AppCompatButton
    private lateinit var btnCancel: AppCompatButton
    private lateinit var btnClose: View

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        arguments?.let {
            targetWord = it.getString(ARG_WORD, "")
            contextSentence = it.getString(ARG_CONTEXT, "")
            readingTestId = it.getString(ARG_TEST_ID, "")
            readingTestTitle = it.getString(ARG_TEST_TITLE, "")
            passageNumber = it.getInt(ARG_PASSAGE_NUM, 1)
        }
    }

    override fun onCreateView(
        inflater: LayoutInflater,
        container: ViewGroup?,
        savedInstanceState: Bundle?
    ): View? {
        return inflater.inflate(R.layout.bottom_sheet_save_reading_vocab, container, false)
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        super.onViewCreated(view, savedInstanceState)

        layoutLoading = view.findViewById(R.id.layoutLoading)
        scrollViewContent = view.findViewById(R.id.scrollViewContent)
        tvWord = view.findViewById(R.id.tvWord)
        tvPos = view.findViewById(R.id.tvPos)
        tvPhonetic = view.findViewById(R.id.tvPhonetic)
        tvCefrBand = view.findViewById(R.id.tvCefrBand)
        tvMeaningVi = view.findViewById(R.id.tvMeaningVi)
        tvDefinition = view.findViewById(R.id.tvDefinition)
        tvOriginalSentence = view.findViewById(R.id.tvOriginalSentence)
        tvExampleVi = view.findViewById(R.id.tvExampleVi)
        tvSource = view.findViewById(R.id.tvSource)
        layoutExtraInfo = view.findViewById(R.id.layoutExtraInfo)
        tvCollocations = view.findViewById(R.id.tvCollocations)
        tvSynonyms = view.findViewById(R.id.tvSynonyms)
        tvAntonyms = view.findViewById(R.id.tvAntonyms)
        btnSaveWord = view.findViewById(R.id.btnSaveWord)
        btnCancel = view.findViewById(R.id.btnCancel)
        btnClose = view.findViewById(R.id.btnClose)

        // Set initial raw data
        tvWord.text = targetWord
        tvOriginalSentence.text = contextSentence
        tvSource.text = buildString {
            append("Nguồn: ")
            if (readingTestTitle.isNotBlank()) append(readingTestTitle) else append("IELTS Reading Test")
            if (passageNumber > 0) append(" • Passage $passageNumber")
        }

        btnCancel.setOnClickListener { dismiss() }
        btnClose.setOnClickListener { dismiss() }

        btnSaveWord.setOnClickListener {
            saveVocabWord()
        }

        // Trigger AI Lookup
        fetchAiVocabularyLookup()
    }

    private fun fetchAiVocabularyLookup() {
        layoutLoading.visibility = View.VISIBLE
        scrollViewContent.visibility = View.GONE
        btnSaveWord.isEnabled = false

        viewLifecycleOwner.lifecycleScope.launch {
            try {
                val prefs = requireContext().getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
                val token = prefs.getString(Constants.KEY_AUTH_TOKEN, null)
                val authHeader = if (!token.isNullOrBlank()) "Bearer $token" else null

                val request = VocabLookupRequest(
                    word = targetWord,
                    contextSentence = contextSentence,
                    readingTitle = readingTestTitle
                )

                val response = withContext(Dispatchers.IO) {
                    ApiClient.apiService.lookupVocabulary(authHeader, request)
                }

                if (response.isSuccessful && response.body() != null) {
                    val body = response.body()!!
                    loadedIpa = body.phonetic
                    loadedPos = body.partOfSpeech
                    loadedCefr = body.cefrLevel
                    loadedBand = body.band ?: 0.0
                    loadedMeaningVi = body.meaningVi
                    loadedEnglishDefinition = body.englishDefinition
                    loadedExampleVi = body.exampleVi
                    loadedCollocations = body.collocations
                    loadedSynonyms = body.synonyms
                    loadedAntonyms = body.antonyms

                    populateAiDataIntoViews()
                } else {
                    // Fallback to raw data without crashing
                    applyFallbackData("Không thể kết nối AI (Mã lỗi: ${response.code()}). Bạn có thể lưu từ gốc.")
                }
            } catch (e: kotlinx.coroutines.CancellationException) {
                throw e
            } catch (e: Exception) {
                // Fallback gracefully on network error/timeout/offline
                applyFallbackData("Lỗi mạng / Không có kết nối. Bạn vẫn có thể lưu từ gốc.")
            }
        }
    }

    private fun populateAiDataIntoViews() {
        if (!isAdded) return

        if (loadedPos.isNotBlank()) {
            tvPos.text = loadedPos
            tvPos.visibility = View.VISIBLE
        } else {
            tvPos.visibility = View.GONE
        }

        if (loadedIpa.isNotBlank()) {
            tvPhonetic.text = loadedIpa
            tvPhonetic.visibility = View.VISIBLE
        } else {
            tvPhonetic.visibility = View.GONE
        }

        if (loadedCefr.isNotBlank() || loadedBand > 0.0) {
            val bandText = buildString {
                if (loadedCefr.isNotBlank()) append(loadedCefr)
                if (loadedBand > 0.0) {
                    if (isNotEmpty()) append(" • ")
                    append("Band $loadedBand+")
                }
            }
            tvCefrBand.text = bandText
            tvCefrBand.visibility = View.VISIBLE
        } else {
            tvCefrBand.visibility = View.GONE
        }

        tvMeaningVi.text = loadedMeaningVi.ifBlank { SavedVocabularyManager.NO_MEANING }

        if (loadedEnglishDefinition.isNotBlank()) {
            tvDefinition.text = loadedEnglishDefinition
            tvDefinition.visibility = View.VISIBLE
        } else {
            tvDefinition.visibility = View.GONE
        }

        if (loadedExampleVi.isNotBlank()) {
            tvExampleVi.text = "($loadedExampleVi)"
            tvExampleVi.visibility = View.VISIBLE
        } else {
            tvExampleVi.visibility = View.GONE
        }

        // Extra info block
        var hasExtra = false
        if (loadedCollocations.isNotBlank()) {
            tvCollocations.text = "Collocations: $loadedCollocations"
            tvCollocations.visibility = View.VISIBLE
            hasExtra = true
        } else {
            tvCollocations.visibility = View.GONE
        }

        if (loadedSynonyms.isNotBlank()) {
            tvSynonyms.text = "Đồng nghĩa: $loadedSynonyms"
            tvSynonyms.visibility = View.VISIBLE
            hasExtra = true
        } else {
            tvSynonyms.visibility = View.GONE
        }

        if (loadedAntonyms.isNotBlank()) {
            tvAntonyms.text = "Trái nghĩa: $loadedAntonyms"
            tvAntonyms.visibility = View.VISIBLE
            hasExtra = true
        } else {
            tvAntonyms.visibility = View.GONE
        }

        layoutExtraInfo.visibility = if (hasExtra) View.VISIBLE else View.GONE

        layoutLoading.visibility = View.GONE
        scrollViewContent.visibility = View.VISIBLE
        btnSaveWord.isEnabled = true
    }

    private fun applyFallbackData(message: String) {
        if (!isAdded) return
        tvPos.visibility = View.GONE
        tvPhonetic.visibility = View.GONE
        tvCefrBand.visibility = View.GONE
        tvMeaningVi.text = SavedVocabularyManager.NO_MEANING
        tvDefinition.text = message
        tvExampleVi.visibility = View.GONE
        layoutExtraInfo.visibility = View.GONE

        layoutLoading.visibility = View.GONE
        scrollViewContent.visibility = View.VISIBLE
        btnSaveWord.isEnabled = true
    }

    private fun saveVocabWord() {
        val savedWord = SavedReadingWord(
            word = targetWord,
            ipa = loadedIpa.trim(),
            accentLabel = "US • Anh-Mỹ",
            partOfSpeech = loadedPos.trim(),
            cefrLevel = loadedCefr.trim(),
            band = loadedBand,
            meaningVi = loadedMeaningVi.trim(),
            englishDefinition = loadedEnglishDefinition.trim(),
            originalSentence = contextSentence.trim(),
            exampleVi = loadedExampleVi.trim(),
            collocations = loadedCollocations.trim(),
            synonyms = loadedSynonyms.trim(),
            antonyms = loadedAntonyms.trim(),
            readingTestId = readingTestId.trim(),
            readingTestTitle = readingTestTitle.trim(),
            passageNumber = passageNumber
        )

        val result = SavedVocabularyManager.saveWord(requireContext(), savedWord)
        when (result.status) {
            SaveWordStatus.SAVED_NEW -> {
                Toast.makeText(requireContext(), "Đã lưu từ vựng thành công!", Toast.LENGTH_SHORT).show()
            }
            SaveWordStatus.UPDATED_EXISTING -> {
                Toast.makeText(requireContext(), "Đã cập nhật từ vựng đã lưu!", Toast.LENGTH_SHORT).show()
            }
            SaveWordStatus.SAVED_NEW_CONTEXT -> {
                Toast.makeText(requireContext(), "Đã lưu từ vựng với ngữ cảnh mới!", Toast.LENGTH_SHORT).show()
            }
            SaveWordStatus.INVALID_EMPTY_WORD -> {
                Toast.makeText(requireContext(), "Từ không hợp lệ, không thể lưu!", Toast.LENGTH_SHORT).show()
                return
            }
        }
        dismiss()
    }

    companion object {
        private const val ARG_WORD = "arg_word"
        private const val ARG_CONTEXT = "arg_context"
        private const val ARG_TEST_ID = "arg_test_id"
        private const val ARG_TEST_TITLE = "arg_test_title"
        private const val ARG_PASSAGE_NUM = "arg_passage_num"

        fun newInstance(
            word: String,
            contextSentence: String,
            readingTestId: String,
            readingTestTitle: String,
            passageNumber: Int
        ): SaveReadingVocabBottomSheet {
            return SaveReadingVocabBottomSheet().apply {
                arguments = Bundle().apply {
                    putString(ARG_WORD, word)
                    putString(ARG_CONTEXT, contextSentence)
                    putString(ARG_TEST_ID, readingTestId)
                    putString(ARG_TEST_TITLE, readingTestTitle)
                    putInt(ARG_PASSAGE_NUM, passageNumber)
                }
            }
        }
    }
}

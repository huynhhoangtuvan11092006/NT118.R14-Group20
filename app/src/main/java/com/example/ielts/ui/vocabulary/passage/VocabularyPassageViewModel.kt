package com.example.ielts.ui.vocabulary.passage

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ielts.data.datasource.VocabularyDataSource
import com.example.ielts.data.datasource.VocabularyWord
import com.example.ielts.data.local.SavedVocabStory
import com.example.ielts.data.local.SavedVocabularyManager
import com.example.ielts.data.local.StoryTargetWord
import com.example.ielts.data.local.VocabularyProgressManager
import com.example.ielts.data.remote.ApiClient
import com.example.ielts.data.remote.IeltsApiService
import com.example.ielts.data.remote.dto.StoryWordInput
import com.example.ielts.data.remote.dto.VocabStoryRequest
import com.example.ielts.data.remote.dto.VocabStoryResponse
import com.example.ielts.utils.Constants
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.io.IOException

/** Toàn bộ những gì màn hình cần để vẽ. Activity chỉ đọc state này, không tự xử lý dữ liệu. */
data class PassageUiState(
    val candidates: List<VocabularyWord> = emptyList(),
    val selectedIds: Set<String> = emptySet(),
    val isLoading: Boolean = false,
    val errorMessage: String? = null,
    val current: SavedVocabStory? = null,
    val history: List<SavedVocabStory> = emptyList()
) {
    val canGenerate: Boolean
        get() = !isLoading && selectedIds.size in VocabularyPassageEngine.MIN_WORDS..VocabularyPassageEngine.MAX_WORDS
}

/** ViewModel sống qua lần xoay màn hình, nên không mất kết quả khi đang chờ AI. */
class VocabularyPassageViewModel(application: Application) : AndroidViewModel(application) {

    // `internal var` để unit test thay bằng API giả, không gọi mạng thật.
    internal var api: IeltsApiService = ApiClient.apiService

    private val _state = MutableStateFlow(PassageUiState())
    val state: StateFlow<PassageUiState> = _state

    private var isInitialized = false

    /** [preferredIds]: các từ vừa học trong phiên flashcard; rỗng khi mở từ Kho từ vựng. */
    fun initialize(preferredIds: List<String>) {
        if (isInitialized) return
        isInitialized = true

        val preferred = preferredIds.mapNotNull { SavedVocabularyManager.findWord(getApplication(), it) }
        val saved = SavedVocabularyManager.toVocabularyWords(getApplication()).take(MAX_SAVED_CANDIDATES)
        val learned = VocabularyProgressManager.recentlyLearnedWords(getApplication(), VocabularyDataSource.allWords)
        // Kho từ có vài từ trùng ở nhiều chủ đề (vd: mitigate), chỉ giữ một.
        val candidates = (preferred + saved + learned).distinctBy { it.word.lowercase() }.take(MAX_CANDIDATES)
        _state.value = PassageUiState(
            candidates = candidates,
            selectedIds = candidates.take(DEFAULT_SELECTED).map { it.id }.toSet(),
            history = SavedVocabularyManager.getAllStories(getApplication())
        )
    }

    /** Trả về false nếu đã chọn đủ số từ tối đa. */
    fun toggleWord(id: String): Boolean {
        val selected = _state.value.selectedIds
        if (id !in selected && selected.size >= VocabularyPassageEngine.MAX_WORDS) return false
        _state.update { it.copy(selectedIds = if (id in selected) selected - id else selected + id) }
        return true
    }

    fun generateWithAi() {
        if (!_state.value.canGenerate) return
        val words = selectedWords()
        _state.update { it.copy(isLoading = true, errorMessage = null) }

        viewModelScope.launch {
            try {
                val prefs = getApplication<Application>().getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
                val token = prefs.getString(Constants.KEY_AUTH_TOKEN, null)?.takeIf { it.isNotBlank() }
                val targetBand = prefs.getFloat(Constants.KEY_TARGET_BAND, 6.5f).coerceIn(4f, 9f)
                val request = VocabStoryRequest(
                    targetWords = words.map { word ->
                        val target = StoryTargetWord.fromVocabularyWord(word)
                        StoryWordInput(word.id, word.word, word.pos, target.meaningVi, word.example)
                    },
                    targetBand = targetBand.toString(),
                    length = "SHORT"
                )
                val response = api.generateVocabularyStory(token?.let { "Bearer $it" }, request)
                val body = response.body()
                if (response.isSuccessful && body != null && body.content.isNotBlank()) {
                    showAndSave(toStory(body, words))
                } else {
                    showError(messageForStatus(response.code()))
                }
            } catch (e: CancellationException) {
                throw e
            } catch (_: IOException) {
                showError("Không kết nối được máy chủ. Hãy kiểm tra mạng rồi thử lại.")
            } catch (_: Exception) {
                showError("Có lỗi khi đọc kết quả từ máy chủ. Hãy thử lại.")
            }
        }
    }

    /** Phương án không cần mạng: ghép nguyên các câu ví dụ có sẵn trong flashcard. */
    fun composeFromExamples() {
        if (!_state.value.canGenerate) return
        showAndSave(VocabularyPassageEngine.composeFromExamples(selectedWords()))
    }

    fun open(passage: SavedVocabStory) = _state.update { it.copy(current = passage, errorMessage = null) }

    fun delete(passage: SavedVocabStory) {
        SavedVocabularyManager.removeStory(getApplication(), passage.id)
        _state.update { state ->
            state.copy(
                history = SavedVocabularyManager.getAllStories(getApplication()),
                current = state.current?.takeIf { it.id != passage.id }
            )
        }
    }

    private fun selectedWords(): List<VocabularyWord> =
        _state.value.let { state -> state.candidates.filter { it.id in state.selectedIds } }

    /** Gộp dữ liệu flashcard với kết quả AI. Nghĩa trong flashcard được ưu tiên hơn nghĩa AI trả về. */
    private fun toStory(body: VocabStoryResponse, words: List<VocabularyWord>) = SavedVocabStory(
        title = body.title,
        topic = body.topic,
        targetBand = body.targetBand,
        lengthLabel = body.lengthLabel,
        wordCount = body.wordCount,
        readingTimeMinutes = body.readingTimeMinutes,
        content = body.content,
        translationVi = body.translationVi,
        targetWords = words.map { word ->
            val target = StoryTargetWord.fromVocabularyWord(word)
            val generated = body.targetWords.find { it.word.equals(word.word, ignoreCase = true) } ?: return@map target
            val first = generated.occurrences.firstOrNull()
            target.copy(
                meaningVi = target.meaningVi.ifBlank { generated.meaningVi },
                exampleInStory = generated.exampleInStory,
                exampleInStoryVi = generated.exampleInStoryVi,
                formInStory = if (first != null) body.content.substring(first.start, first.end) else ""
            )
        }
    )

    private fun showAndSave(passage: SavedVocabStory) {
        SavedVocabularyManager.saveStory(getApplication(), passage)
        _state.update {
            it.copy(
                isLoading = false,
                errorMessage = null,
                current = passage,
                history = SavedVocabularyManager.getAllStories(getApplication())
            )
        }
    }

    private fun showError(message: String) = _state.update { it.copy(isLoading = false, errorMessage = message) }

    private fun messageForStatus(code: Int): String = when (code) {
        404 -> "Máy chủ chưa được cập nhật tính năng này (404)."
        429 -> "AI đang quá tải hoặc hết lượt miễn phí. Hãy thử lại sau ít phút."
        503 -> "Máy chủ chưa sẵn sàng hoặc chưa cấu hình AI (503)."
        504 -> "AI phản hồi quá lâu. Hãy thử lại."
        else -> "AI chưa viết được đoạn văn (mã lỗi $code). Hãy thử lại."
    }

    companion object {
        private const val MAX_CANDIDATES = 30
        private const val MAX_SAVED_CANDIDATES = 10
        private const val DEFAULT_SELECTED = 5
    }
}

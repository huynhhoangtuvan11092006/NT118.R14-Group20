package com.example.ielts.ui.vocabulary.passage

import android.app.Application
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.ielts.data.datasource.VocabularyDataSource
import com.example.ielts.data.datasource.VocabularyWord
import com.example.ielts.data.local.PassageSource
import com.example.ielts.data.local.PassageWordForm
import com.example.ielts.data.local.SavedPassage
import com.example.ielts.data.local.VocabularyPassageStore
import com.example.ielts.data.local.VocabularyProgressManager
import com.example.ielts.data.remote.ApiClient
import com.example.ielts.data.remote.IeltsApiService
import com.example.ielts.data.remote.dto.PassageWordRequest
import com.example.ielts.data.remote.dto.VocabularyPassageRequest
import com.example.ielts.data.remote.dto.VocabularyPassageResponse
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
    val current: SavedPassage? = null,
    val history: List<SavedPassage> = emptyList()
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

        val preferred = preferredIds.mapNotNull { VocabularyDataSource.getWord(it) }
        val learned = VocabularyProgressManager.recentlyLearnedWords(getApplication(), VocabularyDataSource.allWords)
        // Kho từ có vài từ trùng ở nhiều chủ đề (vd: mitigate), chỉ giữ một.
        val candidates = (preferred + learned).distinctBy { it.word.lowercase() }.take(MAX_CANDIDATES)
        _state.value = PassageUiState(
            candidates = candidates,
            selectedIds = candidates.take(DEFAULT_SELECTED).map { it.id }.toSet(),
            history = VocabularyPassageStore.getAll(getApplication())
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
                val targetBand = prefs.getFloat(Constants.KEY_TARGET_BAND, 6.5f).toDouble().coerceIn(4.0, 9.0)
                val request = VocabularyPassageRequest(
                    words = words.map { PassageWordRequest(it.word, it.meaningVi, it.example) },
                    targetBand = targetBand
                )
                val response = api.generateVocabularyPassage(token?.let { "Bearer $it" }, request)
                val body = response.body()
                if (response.isSuccessful && body != null && body.passage.isNotBlank()) {
                    showAndSave(toSavedPassage(body, words))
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
        showAndSave(VocabularyPassageEngine.composeFromExamples(selectedWords(), System.currentTimeMillis()))
    }

    fun open(passage: SavedPassage) = _state.update { it.copy(current = passage, errorMessage = null) }

    fun delete(passage: SavedPassage) {
        VocabularyPassageStore.delete(getApplication(), passage.id)
        _state.update { state ->
            state.copy(
                history = VocabularyPassageStore.getAll(getApplication()),
                current = state.current?.takeIf { it.id != passage.id }
            )
        }
    }

    private fun selectedWords(): List<VocabularyWord> =
        _state.value.let { state -> state.candidates.filter { it.id in state.selectedIds } }

    private fun toSavedPassage(body: VocabularyPassageResponse, words: List<VocabularyWord>) = SavedPassage(
        id = System.currentTimeMillis(),
        title = body.title,
        passage = body.passage,
        translationVi = body.translationVi,
        wordForms = body.usedWords.mapNotNull { used ->
            words.find { it.word.equals(used.word, ignoreCase = true) }?.let { PassageWordForm(it.id, used.form) }
        },
        missingWords = body.missingWords,
        source = PassageSource.AI
    )

    private fun showAndSave(passage: SavedPassage) {
        VocabularyPassageStore.add(getApplication(), passage)
        _state.update {
            it.copy(
                isLoading = false,
                errorMessage = null,
                current = passage,
                history = VocabularyPassageStore.getAll(getApplication())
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
        private const val DEFAULT_SELECTED = 5
    }
}

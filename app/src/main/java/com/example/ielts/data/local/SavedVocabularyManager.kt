package com.example.ielts.data.local

import android.content.Context
import android.content.SharedPreferences
import com.example.ielts.data.datasource.VocabularyDataSource
import com.example.ielts.data.datasource.VocabularyWord
import com.example.ielts.utils.Constants
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken
import java.security.MessageDigest
import java.util.Locale
import java.util.UUID

/**
 * Kết quả thao tác lưu từ vựng từ Reading.
 */
enum class SaveWordStatus {
    /** Lưu thành công một bản ghi mới hoàn toàn. */
    SAVED_NEW,

    /** Đã tồn tại cùng từ + cùng ngữ cảnh Reading, cập nhật lại bản ghi cũ. */
    UPDATED_EXISTING,

    /** Trùng từ (không phân biệt hoa/thường) nhưng khác bài đọc hoặc câu ngữ cảnh; vẫn lưu bản ghi mới để giữ ngữ cảnh. */
    SAVED_NEW_CONTEXT,

    /** Từ không hợp lệ (rỗng hoặc chỉ chứa khoảng trắng), không lưu vào SharedPreferences. */
    INVALID_EMPTY_WORD
}

data class SaveWordResult(
    val status: SaveWordStatus,
    val savedWord: SavedReadingWord,
    val duplicateWordsCount: Int
) {
    val isSuccess: Boolean get() = status != SaveWordStatus.INVALID_EMPTY_WORD
}

/**
 * Bản ghi từ vựng người dùng lưu từ bài đọc Reading.
 */
data class SavedReadingWord(
    val id: String = "",
    val word: String,
    val normalizedWord: String = "",
    val ipa: String = "",
    val accentLabel: String = "US • Anh-Mỹ",
    val partOfSpeech: String = "",
    val cefrLevel: String = "",
    val band: Double = 0.0,
    val meaningVi: String = "",
    val englishDefinition: String = "",
    val originalSentence: String = "",
    val exampleVi: String = "",
    val collocations: String = "",
    val synonyms: String = "",
    val antonyms: String = "",
    val readingTestId: String = "",
    val readingTestTitle: String = "",
    val passageNumber: Int = 0,
    val paragraphNumber: Int = 0,
    val savedAtMillis: Long = System.currentTimeMillis(),
    val updatedAtMillis: Long = System.currentTimeMillis()
) {
    val sourceLabel: String
        get() = buildString {
            if (readingTestTitle.isNotBlank()) append(readingTestTitle.trim())
            if (passageNumber > 0) {
                if (isNotEmpty()) append(" • ")
                append("Passage $passageNumber")
            }
            if (paragraphNumber > 0) {
                if (isNotEmpty()) append(" • ")
                append("Đoạn $paragraphNumber")
            }
        }

    /**
     * Ánh xạ trung thực sang [VocabularyWord] để tái sử dụng [com.example.ielts.ui.vocabulary.FlashcardActivity].
     * Không tự bịa POS, không gán meaningVi sang definition, không gán sourceLabel sang collocations.
     */
    fun toVocabularyWord(): VocabularyWord {
        val cleanSentence = originalSentence.trim()
        val safeExampleVi = exampleVi.trim().ifBlank {
            if (cleanSentence.isNotBlank()) "Chưa có bản dịch câu ngữ cảnh"
            else "Chưa có câu ngữ cảnh"
        }
        return VocabularyWord(
            id = id,
            topicId = SavedVocabularyManager.TOPIC_READING_SAVED,
            word = word.trim(),
            phonetic = ipa.trim(),
            pos = partOfSpeech.trim(),
            band = band,
            meaningVi = meaningVi.trim().ifBlank { SavedVocabularyManager.NO_MEANING },
            definition = englishDefinition.trim(),
            example = cleanSentence,
            exampleVi = safeExampleVi,
            collocations = collocations.trim(),
            synonyms = synonyms.trim(),
            antonyms = antonyms.trim()
        )
    }
}

/**
 * Snapshot đầy đủ của từng từ mục tiêu trong một AI Vocabulary Story.
 * Tự chứa dữ liệu để Story Reader và Flashcard vẫn hoạt động độc lập ngay cả khi từ gốc bị xóa khỏi My Vocabulary.
 */
data class StoryTargetWord(
    val savedWordId: String = "",
    val word: String,
    val ipa: String = "",
    val partOfSpeech: String = "",
    val cefrLevel: String = "",
    val band: Double = 0.0,
    val meaningVi: String = "",
    val englishDefinition: String = "",
    val exampleInStory: String = "",
    val exampleInStoryVi: String = "",
    val originalSentence: String = "",
    val originalSentenceVi: String = "",
    val collocations: String = "",
    val synonyms: String = "",
    val antonyms: String = "",
    val readingTestId: String = "",
    val readingTestTitle: String = "",
    val passageNumber: Int = 0,
    val paragraphNumber: Int = 0,
    /** Dạng chữ xuất hiện thật trong đoạn văn (deteriorate -> deteriorated); rỗng nếu từ không có trong đoạn. */
    val formInStory: String = ""
) {
    fun toVocabularyWord(): VocabularyWord {
        val stableId = savedWordId.trim().ifBlank {
            SavedVocabularyManager.buildStoryFallbackWordId(
                word = word,
                readingTestId = readingTestId,
                passageNumber = passageNumber,
                originalSentence = originalSentence,
                readingTestTitle = readingTestTitle,
                paragraphNumber = paragraphNumber
            )
        }
        val cleanStoryExample = exampleInStory.trim()
        val cleanOriginalExample = originalSentence.trim()
        val preferredExample = cleanStoryExample.ifBlank { cleanOriginalExample }
        val preferredExampleVi = when {
            cleanStoryExample.isNotBlank() && exampleInStoryVi.isNotBlank() -> exampleInStoryVi.trim()
            cleanStoryExample.isBlank() && originalSentenceVi.isNotBlank() -> originalSentenceVi.trim()
            preferredExample.isNotBlank() -> "Chưa có bản dịch câu ngữ cảnh"
            else -> "Chưa có câu ngữ cảnh"
        }
        return VocabularyWord(
            id = stableId,
            topicId = SavedVocabularyManager.TOPIC_READING_SAVED,
            word = word.trim(),
            phonetic = ipa.trim(),
            pos = partOfSpeech.trim(),
            band = band,
            meaningVi = meaningVi.trim().ifBlank { SavedVocabularyManager.NO_MEANING },
            definition = englishDefinition.trim(),
            example = preferredExample,
            exampleVi = preferredExampleVi,
            collocations = collocations.trim(),
            synonyms = synonyms.trim(),
            antonyms = antonyms.trim()
        )
    }

    companion object {
        /** Tạo snapshot từ một thẻ flashcard, dùng cho cả từ có sẵn trong kho lẫn từ lưu từ Reading. */
        fun fromVocabularyWord(word: VocabularyWord): StoryTargetWord = StoryTargetWord(
            savedWordId = word.id,
            word = word.word,
            ipa = word.phonetic,
            partOfSpeech = word.pos,
            band = word.band,
            meaningVi = word.meaningVi.takeIf { it != SavedVocabularyManager.NO_MEANING }.orEmpty(),
            englishDefinition = word.definition,
            originalSentence = word.example,
            originalSentenceVi = word.exampleVi,
            collocations = word.collocations,
            synonyms = word.synonyms,
            antonyms = word.antonyms
        )

        fun fromSavedWord(
            savedWord: SavedReadingWord,
            exampleInStory: String = "",
            exampleInStoryVi: String = ""
        ): StoryTargetWord {
            return StoryTargetWord(
                savedWordId = savedWord.id,
                word = savedWord.word,
                ipa = savedWord.ipa,
                partOfSpeech = savedWord.partOfSpeech,
                cefrLevel = savedWord.cefrLevel,
                band = savedWord.band,
                meaningVi = savedWord.meaningVi,
                englishDefinition = savedWord.englishDefinition,
                exampleInStory = exampleInStory.trim(),
                exampleInStoryVi = exampleInStoryVi.trim(),
                originalSentence = savedWord.originalSentence,
                originalSentenceVi = savedWord.exampleVi,
                collocations = savedWord.collocations,
                synonyms = savedWord.synonyms,
                antonyms = savedWord.antonyms,
                readingTestId = savedWord.readingTestId,
                readingTestTitle = savedWord.readingTestTitle,
                passageNumber = savedWord.passageNumber,
                paragraphNumber = savedWord.paragraphNumber
            )
        }
    }
}

/**
 * Câu chuyện từ vựng do AI tạo từ các từ đã lưu.
 */
data class SavedVocabStory(
    val id: String = SavedVocabularyManager.buildUniqueStoryId(),
    val title: String,
    val topic: String,
    val targetBand: String,
    val lengthLabel: String,
    val wordCount: Int,
    val readingTimeMinutes: Int,
    val content: String,
    val targetWords: List<StoryTargetWord> = emptyList(),
    val createdAtMillis: Long = System.currentTimeMillis(),
    val translationVi: String = "",
    /** false: ghép nguyên các câu ví dụ có sẵn, không dùng AI. */
    val isAiGenerated: Boolean = true
)

/**
 * Quản lý lưu trữ cục bộ (SharedPreferences + Gson) cho Từ vựng Reading đã lưu và Câu chuyện AI.
 *
 * Đặc điểm:
 * - Phân tách dữ liệu theo từng tài khoản đăng nhập dựa trên `KEY_AUTH_TOKEN` + `KEY_USER_EMAIL` trong `Constants.PREF_NAME`.
 * - Khi đăng xuất (`KEY_AUTH_TOKEN` bị xóa), chuyển ngay về kho `guest`, không dùng email cũ hay `last_synced_user_email`.
 * - Đọc/ghi đồng bộ hóa qua lock nội bộ + `commit()` để tránh mất dữ liệu khi lưu liên tiếp.
 */
object SavedVocabularyManager {

    const val TOPIC_READING_SAVED = "reading_saved"
    const val SCOPE_READING_SAVED = "reading_saved"
    const val NO_MEANING = "Chưa có nghĩa tiếng Việt"

    private const val PREF_PREFIX = "reading_saved_vocab_pref_"
    private const val ACCOUNT_GUEST = "guest"
    private const val ACCOUNT_USER_PREFIX = "user_"
    private const val WORD_ID_PREFIX = "rvocab_"
    private const val STORY_WORD_ID_PREFIX = "story_word_"
    private const val STORY_ID_PREFIX = "story_"

    private const val KEY_SAVED_WORDS = "key_reading_saved_words_v1"
    private const val KEY_SAVED_STORIES = "key_reading_vocab_stories_v1"

    private val gson = Gson()
    private val lock = Any()
    private val whitespaceRegex = Regex("\\s+")

    /**
     * Xác định khóa tài khoản hiện tại một cách an toàn:
     * - Chỉ coi là đã đăng nhập khi `KEY_AUTH_TOKEN` trong `Constants.PREF_NAME` tồn tại và khác rỗng.
     * - Khi đã đăng xuất (`MainActivity` xóa `KEY_AUTH_TOKEN`, dù vẫn còn `KEY_USER_EMAIL`), luôn trả về `guest`.
     */
    fun resolveAccountKey(context: Context): String {
        val appCtx = context.applicationContext
        val userPrefs = appCtx.getSharedPreferences(Constants.PREF_NAME, Context.MODE_PRIVATE)
        val token = userPrefs.getString(Constants.KEY_AUTH_TOKEN, null)
        if (token.isNullOrBlank()) {
            return ACCOUNT_GUEST
        }
        val normalizedEmail = userPrefs.getString(Constants.KEY_USER_EMAIL, null)
            ?.trim()
            ?.lowercase(Locale.US)
        if (normalizedEmail.isNullOrEmpty()) {
            return ACCOUNT_GUEST
        }
        return ACCOUNT_USER_PREFIX + sha256Hex(normalizedEmail).take(32)
    }

    private fun prefsForCurrentAccount(context: Context): SharedPreferences {
        val appCtx = context.applicationContext
        val accountKey = resolveAccountKey(appCtx)
        return appCtx.getSharedPreferences(PREF_PREFIX + accountKey, Context.MODE_PRIVATE)
    }

    fun normalizeWord(word: String): String =
        word.trim().lowercase(Locale.US).replace(whitespaceRegex, " ")

    private fun normalizeContextText(text: String): String =
        text.trim().lowercase(Locale.US).replace(whitespaceRegex, " ")

    /**
     * Tạo ID 128-bit (32 ký tự hex SHA-256) ổn định theo từ + ngữ cảnh Reading.
     *
     * Quy tắc xử lý khi thiếu `readingTestId` hoặc `originalSentence`:
     * - Nếu `readingTestId` rỗng nhưng có `readingTestTitle`, dùng `title:<normalizedTitle>` để phân biệt bài đọc.
     * - Nếu `originalSentence` rỗng nhưng có `paragraphNumber > 0`, dùng `para:<paragraphNumber>` để tránh trùng giữa các đoạn.
     * - Nếu CẢ thông tin bài đọc (`readingTestId` & `readingTestTitle`) VÀ ngữ cảnh câu/đoạn đều rỗng,
     *   bổ sung UUID ngẫu nhiên để mỗi lần lưu không ngữ cảnh tạo một ID riêng, không ghi đè ngoài ý muốn.
     */
    fun buildStableWordId(
        word: String,
        readingTestId: String,
        passageNumber: Int,
        originalSentence: String,
        readingTestTitle: String = "",
        paragraphNumber: Int = 0
    ): String {
        val normWord = normalizeWord(word)
        val cleanTestId = readingTestId.trim().lowercase(Locale.US)
        val cleanTestTitle = normalizeContextText(readingTestTitle)
        val cleanSentence = normalizeContextText(originalSentence)

        val testScope = when {
            cleanTestId.isNotEmpty() -> "id:$cleanTestId"
            cleanTestTitle.isNotEmpty() -> "title:$cleanTestTitle"
            else -> ""
        }

        val sentenceScope = when {
            cleanSentence.isNotEmpty() -> "sent:$cleanSentence"
            paragraphNumber > 0 -> "para:$paragraphNumber"
            else -> ""
        }

        val rawKey = if (testScope.isEmpty() && sentenceScope.isEmpty()) {
            "$normWord|unlinked|${UUID.randomUUID()}"
        } else {
            "$normWord|$testScope|$passageNumber|$sentenceScope"
        }
        return WORD_ID_PREFIX + sha256Hex(rawKey).take(32)
    }

    /**
     * Tạo ID dự phòng 128-bit cho [StoryTargetWord] trong trường hợp snapshot thiếu `savedWordId`.
     */
    fun buildStoryFallbackWordId(
        word: String,
        readingTestId: String = "",
        passageNumber: Int = 0,
        originalSentence: String = "",
        readingTestTitle: String = "",
        paragraphNumber: Int = 0
    ): String {
        val normWord = normalizeWord(word)
        val cleanTestId = readingTestId.trim().lowercase(Locale.US)
        val cleanTestTitle = normalizeContextText(readingTestTitle)
        val cleanSentence = normalizeContextText(originalSentence)
        val testScope = when {
            cleanTestId.isNotEmpty() -> "id:$cleanTestId"
            cleanTestTitle.isNotEmpty() -> "title:$cleanTestTitle"
            else -> ""
        }
        val sentenceScope = when {
            cleanSentence.isNotEmpty() -> "sent:$cleanSentence"
            paragraphNumber > 0 -> "para:$paragraphNumber"
            else -> ""
        }
        val rawKey = if (testScope.isEmpty() && sentenceScope.isEmpty()) {
            "$normWord|story_unlinked|${UUID.randomUUID()}"
        } else {
            "$normWord|$testScope|$passageNumber|$sentenceScope"
        }
        return STORY_WORD_ID_PREFIX + sha256Hex(rawKey).take(32)
    }

    /**
     * Tạo ID duy nhất cho mỗi [SavedVocabStory] bằng UUID 128-bit để không bao giờ trùng
     * ngay cả khi người dùng tạo nhiều câu chuyện liên tiếp từ cùng một bộ từ.
     */
    fun buildUniqueStoryId(): String =
        STORY_ID_PREFIX + UUID.randomUUID().toString().replace("-", "")

    /**
     * Tìm tất cả các bản ghi trùng từ (không phân biệt hoa/thường) trong kho của tài khoản hiện tại.
     */
    fun findDuplicatesByWord(context: Context, word: String): List<SavedReadingWord> {
        val norm = normalizeWord(word)
        if (norm.isEmpty()) return emptyList()
        return getAllWords(context).filter { it.normalizedWord == norm }
    }

    fun isWordSavedInContext(
        context: Context,
        word: String,
        readingTestId: String,
        passageNumber: Int,
        originalSentence: String,
        readingTestTitle: String = "",
        paragraphNumber: Int = 0
    ): Boolean {
        val normWord = normalizeWord(word)
        if (normWord.isEmpty()) return false
        val hasContext = readingTestId.isNotBlank() ||
            readingTestTitle.isNotBlank() ||
            originalSentence.isNotBlank() ||
            paragraphNumber > 0
        if (!hasContext) return false

        val expectedId = buildStableWordId(
            word = word,
            readingTestId = readingTestId,
            passageNumber = passageNumber,
            originalSentence = originalSentence,
            readingTestTitle = readingTestTitle,
            paragraphNumber = paragraphNumber
        )
        return getWordById(context, expectedId) != null
    }

    /**
     * Lưu hoặc cập nhật một từ vựng từ Reading.
     * - Từ chối lưu nếu `word` rỗng hoặc chỉ gồm khoảng trắng ([SaveWordStatus.INVALID_EMPTY_WORD]).
     * - Nếu trùng cả từ và ngữ cảnh (cùng `id`), cập nhật bản ghi cũ và giữ nguyên `savedAtMillis`.
     * - Nếu trùng từ (case-insensitive) nhưng khác ngữ cảnh/bài đọc, lưu bản ghi mới và trả về [SaveWordStatus.SAVED_NEW_CONTEXT].
     */
    fun saveWord(context: Context, input: SavedReadingWord): SaveWordResult {
        val cleanedWord = input.word.trim().replace(whitespaceRegex, " ")
        val normWord = normalizeWord(cleanedWord)
        if (normWord.isEmpty()) {
            return SaveWordResult(
                status = SaveWordStatus.INVALID_EMPTY_WORD,
                savedWord = input.copy(word = cleanedWord, normalizedWord = ""),
                duplicateWordsCount = 0
            )
        }

        val now = System.currentTimeMillis()
        synchronized(lock) {
            val prefs = prefsForCurrentAccount(context)
            val currentList = readWordsLocked(prefs).toMutableList()

            val candidateExistingById = if (input.id.isNotBlank()) {
                currentList.indexOfFirst { it.id == input.id && it.normalizedWord == normWord }
            } else {
                -1
            }

            val targetId = if (candidateExistingById >= 0) {
                input.id
            } else {
                buildStableWordId(
                    word = cleanedWord,
                    readingTestId = input.readingTestId,
                    passageNumber = input.passageNumber,
                    originalSentence = input.originalSentence,
                    readingTestTitle = input.readingTestTitle,
                    paragraphNumber = input.paragraphNumber
                )
            }

            val existingIdx = if (candidateExistingById >= 0) {
                candidateExistingById
            } else {
                currentList.indexOfFirst { it.id == targetId }
            }

            val sameWordCountBefore = currentList.count { it.normalizedWord == normWord }

            val status: SaveWordStatus
            val persistedRecord: SavedReadingWord

            if (existingIdx >= 0) {
                val old = currentList[existingIdx]
                persistedRecord = input.copy(
                    id = old.id,
                    word = cleanedWord,
                    normalizedWord = normWord,
                    ipa = input.ipa.trim().ifBlank { old.ipa },
                    accentLabel = input.accentLabel.trim().ifBlank { old.accentLabel },
                    partOfSpeech = input.partOfSpeech.trim().ifBlank { old.partOfSpeech },
                    cefrLevel = input.cefrLevel.trim().ifBlank { old.cefrLevel },
                    band = if (input.band > 0.0) input.band else old.band,
                    meaningVi = input.meaningVi.trim().ifBlank { old.meaningVi },
                    englishDefinition = input.englishDefinition.trim().ifBlank { old.englishDefinition },
                    originalSentence = input.originalSentence.trim().ifBlank { old.originalSentence },
                    exampleVi = input.exampleVi.trim().ifBlank { old.exampleVi },
                    collocations = input.collocations.trim().ifBlank { old.collocations },
                    synonyms = input.synonyms.trim().ifBlank { old.synonyms },
                    antonyms = input.antonyms.trim().ifBlank { old.antonyms },
                    readingTestId = input.readingTestId.trim().ifBlank { old.readingTestId },
                    readingTestTitle = input.readingTestTitle.trim().ifBlank { old.readingTestTitle },
                    passageNumber = if (input.passageNumber > 0) input.passageNumber else old.passageNumber,
                    paragraphNumber = if (input.paragraphNumber > 0) input.paragraphNumber else old.paragraphNumber,
                    savedAtMillis = old.savedAtMillis,
                    updatedAtMillis = now
                )
                currentList[existingIdx] = persistedRecord
                status = SaveWordStatus.UPDATED_EXISTING
            } else {
                persistedRecord = input.copy(
                    id = targetId,
                    word = cleanedWord,
                    normalizedWord = normWord,
                    ipa = input.ipa.trim(),
                    accentLabel = input.accentLabel.trim().ifBlank { "US • Anh-Mỹ" },
                    partOfSpeech = input.partOfSpeech.trim(),
                    cefrLevel = input.cefrLevel.trim(),
                    band = input.band.coerceAtLeast(0.0),
                    meaningVi = input.meaningVi.trim(),
                    englishDefinition = input.englishDefinition.trim(),
                    originalSentence = input.originalSentence.trim(),
                    exampleVi = input.exampleVi.trim(),
                    collocations = input.collocations.trim(),
                    synonyms = input.synonyms.trim(),
                    antonyms = input.antonyms.trim(),
                    readingTestId = input.readingTestId.trim(),
                    readingTestTitle = input.readingTestTitle.trim(),
                    savedAtMillis = if (input.savedAtMillis > 0L) input.savedAtMillis else now,
                    updatedAtMillis = now
                )
                currentList.add(0, persistedRecord)
                status = if (sameWordCountBefore > 0) {
                    SaveWordStatus.SAVED_NEW_CONTEXT
                } else {
                    SaveWordStatus.SAVED_NEW
                }
            }

            writeWordsLocked(prefs, currentList)
            val totalSameWordAfter = currentList.count { it.normalizedWord == normWord }
            return SaveWordResult(
                status = status,
                savedWord = persistedRecord,
                duplicateWordsCount = totalSameWordAfter
            )
        }
    }

    fun getAllWords(context: Context): List<SavedReadingWord> {
        synchronized(lock) {
            val prefs = prefsForCurrentAccount(context)
            return readWordsLocked(prefs)
                .sortedByDescending { it.savedAtMillis }
        }
    }

    fun getWordById(context: Context, wordId: String): SavedReadingWord? {
        if (wordId.isBlank()) return null
        synchronized(lock) {
            val prefs = prefsForCurrentAccount(context)
            return readWordsLocked(prefs).firstOrNull { it.id == wordId }
        }
    }

    fun getWordsByIds(context: Context, ids: Collection<String>): List<SavedReadingWord> {
        if (ids.isEmpty()) return emptyList()
        val idSet = ids.toSet()
        synchronized(lock) {
            val prefs = prefsForCurrentAccount(context)
            val byId = readWordsLocked(prefs).associateBy { it.id }
            return ids.mapNotNull { id -> if (id in idSet) byId[id] else null }
        }
    }

    fun searchWords(context: Context, query: String): List<SavedReadingWord> {
        val q = normalizeContextText(query)
        val all = getAllWords(context)
        if (q.isEmpty()) return all
        return all.filter { item ->
            item.normalizedWord.contains(q) ||
                item.meaningVi.lowercase(Locale.US).contains(q) ||
                item.englishDefinition.lowercase(Locale.US).contains(q) ||
                item.readingTestTitle.lowercase(Locale.US).contains(q) ||
                item.originalSentence.lowercase(Locale.US).contains(q)
        }
    }

    fun removeWord(context: Context, wordId: String): Boolean {
        if (wordId.isBlank()) return false
        synchronized(lock) {
            val prefs = prefsForCurrentAccount(context)
            val current = readWordsLocked(prefs).toMutableList()
            val removed = current.removeAll { it.id == wordId }
            if (removed) {
                writeWordsLocked(prefs, current)
            }
            return removed
        }
    }

    fun getTotalSavedCount(context: Context): Int = getAllWords(context).size

    /**
     * Chuyển đổi danh sách từ đã lưu thành [VocabularyWord] để chạy trực tiếp với [com.example.ielts.ui.vocabulary.FlashcardActivity].
     */
    fun toVocabularyWords(context: Context, wordIds: Collection<String>? = null): List<VocabularyWord> {
        val source = if (wordIds == null) getAllWords(context) else getWordsByIds(context, wordIds)
        return source.map { it.toVocabularyWord() }
    }

    /**
     * Nhóm từ của một phiên flashcard, gồm cả từ lưu từ Reading.
     * "Tất cả" = kho có sẵn + từ đã lưu, nên từ đã lưu cũng được nhắc ôn tập.
     */
    fun resolveScope(context: Context, type: String, id: String?): List<VocabularyWord> = when (type) {
        SCOPE_READING_SAVED -> toVocabularyWords(context)
        VocabularyDataSource.SCOPE_ALL -> VocabularyDataSource.allWords + toVocabularyWords(context)
        else -> VocabularyDataSource.resolveScope(type, id)
    }

    /** Tìm một từ theo id trong kho có sẵn, sau đó trong các từ đã lưu từ Reading. */
    fun findWord(context: Context, id: String): VocabularyWord? =
        VocabularyDataSource.getWord(id) ?: getWordById(context, id)?.toVocabularyWord()

    /**
     * Lưu một câu chuyện AI mới hoặc cập nhật theo ID.
     * Nếu `story.id` rỗng, tự động sinh ID duy nhất bằng [buildUniqueStoryId].
     */
    fun saveStory(context: Context, story: SavedVocabStory): SavedVocabStory {
        val now = System.currentTimeMillis()
        synchronized(lock) {
            val prefs = prefsForCurrentAccount(context)
            val current = readStoriesLocked(prefs).toMutableList()
            val resolvedId = story.id.trim().ifBlank { buildUniqueStoryId() }
            val normalizedStory = story.copy(
                id = resolvedId,
                title = story.title.trim(),
                topic = story.topic.trim(),
                targetBand = story.targetBand.trim(),
                lengthLabel = story.lengthLabel.trim(),
                content = story.content.trim(),
                createdAtMillis = if (story.createdAtMillis > 0L) story.createdAtMillis else now
            )

            val existingIdx = current.indexOfFirst { it.id == resolvedId }
            if (existingIdx >= 0) {
                current[existingIdx] = normalizedStory
            } else {
                current.add(0, normalizedStory)
            }
            writeStoriesLocked(prefs, current)
            return normalizedStory
        }
    }

    fun getAllStories(context: Context): List<SavedVocabStory> {
        synchronized(lock) {
            val prefs = prefsForCurrentAccount(context)
            return readStoriesLocked(prefs)
                .sortedByDescending { it.createdAtMillis }
        }
    }

    fun getStoryById(context: Context, storyId: String): SavedVocabStory? {
        if (storyId.isBlank()) return null
        synchronized(lock) {
            val prefs = prefsForCurrentAccount(context)
            return readStoriesLocked(prefs).firstOrNull { it.id == storyId }
        }
    }

    fun removeStory(context: Context, storyId: String): Boolean {
        if (storyId.isBlank()) return false
        synchronized(lock) {
            val prefs = prefsForCurrentAccount(context)
            val current = readStoriesLocked(prefs).toMutableList()
            val removed = current.removeAll { it.id == storyId }
            if (removed) {
                writeStoriesLocked(prefs, current)
            }
            return removed
        }
    }

    /**
     * Khôi phục danh sách [VocabularyWord] từ một [SavedVocabStory] để học bằng Flashcard.
     * - Nếu từ gốc vẫn còn trong My Vocabulary, dùng bản hiện tại (giữ nguyên ID để đồng bộ SRS) và bổ sung fallback từ snapshot nếu thiếu.
     * - Nếu người dùng đã xóa từ gốc khỏi My Vocabulary, khôi phục trực tiếp từ snapshot [StoryTargetWord].
     */
    fun resolveVocabularyWordsForStory(
        context: Context,
        story: SavedVocabStory
    ): List<VocabularyWord> {
        if (story.targetWords.isEmpty()) return emptyList()
        synchronized(lock) {
            val prefs = prefsForCurrentAccount(context)
            val savedById = readWordsLocked(prefs).associateBy { it.id }

            return story.targetWords.map { target ->
                val liveWord = if (target.savedWordId.isNotBlank()) {
                    savedById[target.savedWordId]
                } else {
                    null
                }
                if (liveWord != null) {
                    val snapshotWord = target.toVocabularyWord()
                    val liveMapped = liveWord.toVocabularyWord()
                    liveMapped.copy(
                        phonetic = liveMapped.phonetic.ifBlank { snapshotWord.phonetic },
                        pos = liveMapped.pos.ifBlank { snapshotWord.pos },
                        band = if (liveMapped.band > 0.0) liveMapped.band else snapshotWord.band,
                        meaningVi = liveWord.meaningVi.trim().ifBlank { snapshotWord.meaningVi },
                        definition = liveMapped.definition.ifBlank { snapshotWord.definition },
                        example = liveMapped.example.ifBlank { snapshotWord.example },
                        exampleVi = if (liveWord.exampleVi.isNotBlank()) liveWord.exampleVi.trim() else snapshotWord.exampleVi,
                        collocations = liveMapped.collocations.ifBlank { snapshotWord.collocations },
                        synonyms = liveMapped.synonyms.ifBlank { snapshotWord.synonyms },
                        antonyms = liveMapped.antonyms.ifBlank { snapshotWord.antonyms }
                    )
                } else {
                    target.toVocabularyWord()
                }
            }
        }
    }

    private fun readWordsLocked(prefs: SharedPreferences): List<SavedReadingWord> {
        val json = prefs.getString(KEY_SAVED_WORDS, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<SavedReadingWord>>() {}.type
            gson.fromJson<List<SavedReadingWord>>(json, type)?.filterNotNull() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeWordsLocked(prefs: SharedPreferences, words: List<SavedReadingWord>) {
        prefs.edit().putString(KEY_SAVED_WORDS, gson.toJson(words)).commit()
    }

    private fun readStoriesLocked(prefs: SharedPreferences): List<SavedVocabStory> {
        val json = prefs.getString(KEY_SAVED_STORIES, null) ?: return emptyList()
        return try {
            val type = object : TypeToken<List<SavedVocabStory>>() {}.type
            gson.fromJson<List<SavedVocabStory>>(json, type)?.filterNotNull() ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    private fun writeStoriesLocked(prefs: SharedPreferences, stories: List<SavedVocabStory>) {
        prefs.edit().putString(KEY_SAVED_STORIES, gson.toJson(stories)).commit()
    }

    private fun sha256Hex(input: String): String {
        val digest = MessageDigest.getInstance("SHA-256").digest(input.toByteArray(Charsets.UTF_8))
        return digest.joinToString(separator = "") { byte ->
            "%02x".format(Locale.US, byte)
        }
    }
}

package com.example.ielts.data.remote.dto

import com.google.gson.annotations.SerializedName

/**
 * Request gửi lên Backend AI để tra cứu & bổ sung thông tin từ vựng tiếng Anh.
 */
data class VocabLookupRequest(
    @SerializedName("word")
    val word: String,
    @SerializedName("contextSentence")
    val contextSentence: String = "",
    @SerializedName("readingTitle")
    val readingTitle: String = ""
)

/**
 * Response trả về từ API `POST api/v1/ai/vocabulary/lookup`.
 */
data class VocabLookupResponse(
    @SerializedName("word")
    val word: String = "",
    @SerializedName("phonetic")
    val phonetic: String = "",
    @SerializedName("partOfSpeech")
    val partOfSpeech: String = "",
    @SerializedName("cefrLevel")
    val cefrLevel: String = "",
    @SerializedName("band")
    val band: Double? = null,
    @SerializedName("meaningVi")
    val meaningVi: String = "",
    @SerializedName("englishDefinition")
    val englishDefinition: String = "",
    @SerializedName("example")
    val example: String = "",
    @SerializedName("exampleVi")
    val exampleVi: String = "",
    @SerializedName("collocations")
    val collocations: String = "",
    @SerializedName("synonyms")
    val synonyms: String = "",
    @SerializedName("antonyms")
    val antonyms: String = "",
    @SerializedName("model")
    val model: String = "",
    @SerializedName("latencyMs")
    val latencyMs: Long = 0L
)

/**
 * Từng từ mục tiêu Android gửi lên API tạo Vocabulary Story.
 */
data class StoryWordInput(
    @SerializedName("savedWordId")
    val savedWordId: String = "",
    @SerializedName("word")
    val word: String,
    @SerializedName("partOfSpeech")
    val partOfSpeech: String = "",
    @SerializedName("meaningVi")
    val meaningVi: String = "",
    @SerializedName("example")
    val example: String = ""
)

/**
 * Request gửi lên API `POST api/v1/ai/vocabulary/story`.
 * `length` hợp lệ: "SHORT", "MEDIUM", "LONG".
 */
data class VocabStoryRequest(
    @SerializedName("targetWords")
    val targetWords: List<StoryWordInput>,
    @SerializedName("targetBand")
    val targetBand: String = "6.5 - 7.5",
    @SerializedName("length")
    val length: String = "MEDIUM",
    @SerializedName("topic")
    val topic: String = "General"
)

data class StoryWordOccurrenceDto(
    @SerializedName("start")
    val start: Int = 0,
    @SerializedName("end")
    val end: Int = 0
)

data class GeneratedStoryWordDto(
    @SerializedName("savedWordId")
    val savedWordId: String = "",
    @SerializedName("word")
    val word: String = "",
    @SerializedName("partOfSpeech")
    val partOfSpeech: String = "",
    @SerializedName("ipa")
    val ipa: String = "",
    @SerializedName("cefrLevel")
    val cefrLevel: String = "",
    @SerializedName("band")
    val band: Double? = null,
    @SerializedName("meaningVi")
    val meaningVi: String = "",
    @SerializedName("englishDefinition")
    val englishDefinition: String = "",
    @SerializedName("exampleInStory")
    val exampleInStory: String = "",
    @SerializedName("exampleInStoryVi")
    val exampleInStoryVi: String = "",
    @SerializedName("occurrences")
    val occurrences: List<StoryWordOccurrenceDto> = emptyList()
)

/**
 * Response trả về từ API `POST api/v1/ai/vocabulary/story`.
 */
data class VocabStoryResponse(
    @SerializedName("title")
    val title: String = "",
    @SerializedName("topic")
    val topic: String = "",
    @SerializedName("targetBand")
    val targetBand: String = "",
    @SerializedName("length")
    val length: String = "MEDIUM",
    @SerializedName("lengthLabel")
    val lengthLabel: String = "",
    @SerializedName("content")
    val content: String = "",
    @SerializedName("translationVi")
    val translationVi: String = "",
    @SerializedName("targetWords")
    val targetWords: List<GeneratedStoryWordDto> = emptyList(),
    @SerializedName("readingTimeMinutes")
    val readingTimeMinutes: Int = 1,
    @SerializedName("wordCount")
    val wordCount: Int = 0,
    @SerializedName("model")
    val model: String = "",
    @SerializedName("latencyMs")
    val latencyMs: Long = 0L
)

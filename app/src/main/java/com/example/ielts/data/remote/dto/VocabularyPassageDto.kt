package com.example.ielts.data.remote.dto

import com.google.gson.annotations.SerializedName

/** Một từ gửi lên Backend, kèm nghĩa và câu ví dụ có sẵn trong flashcard. */
data class PassageWordRequest(
    @SerializedName("word") val word: String,
    @SerializedName("meaningVi") val meaningVi: String,
    @SerializedName("example") val example: String
)

data class VocabularyPassageRequest(
    @SerializedName("words") val words: List<PassageWordRequest>,
    @SerializedName("targetBand") val targetBand: Double?
)

/** `form` là dạng từ xuất hiện thật trong đoạn văn, ví dụ: deteriorate -> deteriorated. */
data class UsedWordDto(
    @SerializedName("word") val word: String = "",
    @SerializedName("form") val form: String = ""
)

data class VocabularyPassageResponse(
    @SerializedName("title") val title: String = "",
    @SerializedName("passage") val passage: String = "",
    @SerializedName("translationVi") val translationVi: String = "",
    @SerializedName("usedWords") val usedWords: List<UsedWordDto> = emptyList(),
    @SerializedName("missingWords") val missingWords: List<String> = emptyList()
)

package com.example.ielts.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

enum class PassageSource { AI, EXAMPLES }

/** Liên kết một từ trong flashcard (wordId) với dạng chữ của nó trong đoạn văn (form). */
data class PassageWordForm(val wordId: String, val form: String)

data class SavedPassage(
    val id: Long,
    val title: String,
    val passage: String,
    val translationVi: String,
    val wordForms: List<PassageWordForm>,
    val missingWords: List<String>,
    val source: PassageSource
)

/** Lưu các đoạn văn đã tạo vào SharedPreferences (dạng JSON) để ôn lại cả khi không có mạng. */
object VocabularyPassageStore {
    const val PREFS_NAME = "vocabulary_passage_pref"
    private const val KEY_PASSAGES = "key_passages"
    private const val MAX_SAVED = 30

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun getAll(context: Context): List<SavedPassage> {
        val json = prefs(context).getString(KEY_PASSAGES, null) ?: return emptyList()
        return try {
            Gson().fromJson(json, object : TypeToken<List<SavedPassage>>() {}.type) ?: emptyList()
        } catch (_: Exception) {
            emptyList()
        }
    }

    /** Đoạn mới nhất đứng đầu danh sách. */
    fun add(context: Context, passage: SavedPassage) = write(context, (listOf(passage) + getAll(context)).take(MAX_SAVED))

    fun delete(context: Context, id: Long) = write(context, getAll(context).filter { it.id != id })

    private fun write(context: Context, passages: List<SavedPassage>) {
        prefs(context).edit().putString(KEY_PASSAGES, Gson().toJson(passages)).apply()
    }
}

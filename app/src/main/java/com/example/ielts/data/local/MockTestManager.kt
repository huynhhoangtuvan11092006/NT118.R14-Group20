package com.example.ielts.data.local

import android.content.Context
import com.google.gson.Gson
import com.google.gson.reflect.TypeToken

/** Các phần của bài thi, theo đúng thứ tự thi thật. */
enum class MockSection(val title: String, val minutes: Int) {
    LISTENING("Listening", 35),
    READING("Reading", 60),
    WRITING_TASK_1("Writing Task 1", 20),
    WRITING_TASK_2("Writing Task 2", 40),
    SPEAKING("Speaking (tự luyện)", 11)
}

/** [band] = null nghĩa là phần này đã làm nhưng chưa có điểm; [note] ghi lý do. */
data class MockSectionResult(val section: MockSection, val band: Double?, val note: String? = null)

data class MockTestSession(
    val id: Long,
    val testNumber: Int,
    val results: List<MockSectionResult> = emptyList()
) {
    val nextSection: MockSection? get() = MockSection.entries.getOrNull(results.size)
    val isFinished: Boolean get() = nextSection == null

    fun bandOf(section: MockSection): Double? = results.find { it.section == section }?.band
}

/** Điểm tổng kết. [scoredSkills] cho biết điểm được tính từ mấy kỹ năng (đủ 4 mới là điểm tổng thật). */
data class MockTestScore(val writing: Double?, val overall: Double?, val scoredSkills: Int)

object MockTestScoring {
    /** Làm tròn theo IELTS: .25 lên .5 và .75 lên band chẵn tiếp theo. */
    fun roundBand(value: Double): Double = Math.round(value * 2) / 2.0

    fun score(session: MockTestSession): MockTestScore {
        val task1 = session.bandOf(MockSection.WRITING_TASK_1)
        val task2 = session.bandOf(MockSection.WRITING_TASK_2)
        // Writing Task 2 có trọng số gấp đôi Task 1.
        val writing = if (task1 != null && task2 != null) roundBand((task1 + task2 * 2) / 3) else null
        val skills = listOfNotNull(
            session.bandOf(MockSection.LISTENING),
            session.bandOf(MockSection.READING),
            writing,
            session.bandOf(MockSection.SPEAKING)
        )
        return MockTestScore(writing, if (skills.isEmpty()) null else roundBand(skills.average()), skills.size)
    }
}

/**
 * Lưu tiến độ bài thi thử vào SharedPreferences, nên tắt app giữa chừng vẫn thi tiếp được phần kế tiếp.
 * Các màn thi báo kết quả qua [completeSection]; MockTestActivity đọc lại bằng [current].
 */
object MockTestManager {
    const val PREFS_NAME = "mock_test_pref"
    const val EXTRA_IS_MOCK_TEST = "EXTRA_IS_MOCK_TEST"
    private const val KEY_CURRENT = "key_current"
    private const val KEY_HISTORY = "key_history"
    private const val KEY_DRAFT_PREFIX = "draft_"
    private const val MAX_HISTORY = 20

    private fun prefs(context: Context) = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    fun current(context: Context): MockTestSession? = read(context, KEY_CURRENT)

    fun history(context: Context): List<MockTestSession> = read(context, KEY_HISTORY) ?: emptyList()

    fun start(context: Context, testNumber: Int) {
        closeCurrent(context)
        saveCurrent(context, MockTestSession(id = System.currentTimeMillis(), testNumber = testNumber))
    }

    /** Chỉ nhận đúng phần đang tới lượt, để nộp trùng hai lần không làm lệch kết quả. */
    fun completeSection(context: Context, section: MockSection, band: Double?, note: String? = null) {
        val session = current(context) ?: return
        if (session.nextSection != section) return
        val updated = session.copy(results = session.results + MockSectionResult(section, band, note))
        saveCurrent(context, updated)
        if (updated.isFinished) {
            val history = (listOf(updated) + history(context)).take(MAX_HISTORY)
            prefs(context).edit().putString(KEY_HISTORY, Gson().toJson(history)).commit()
        }
    }

    /** Đóng bài hiện tại (hủy giữa chừng hoặc đã xem xong kết quả) và xóa bản nháp Writing của nó. */
    fun closeCurrent(context: Context) {
        val editor = prefs(context).edit().remove(KEY_CURRENT)
        prefs(context).all.keys.filter { it.startsWith(KEY_DRAFT_PREFIX) }.forEach { editor.remove(it) }
        editor.commit()
    }

    fun getDraft(context: Context, testId: String): String? = prefs(context).getString(KEY_DRAFT_PREFIX + testId, null)

    fun saveDraft(context: Context, testId: String, text: String) =
        prefs(context).edit().putString(KEY_DRAFT_PREFIX + testId, text).apply()

    // commit() ghi ngay: màn thi đóng liền sau đó và MockTestActivity phải đọc được kết quả mới.
    private fun saveCurrent(context: Context, session: MockTestSession) {
        prefs(context).edit().putString(KEY_CURRENT, Gson().toJson(session)).commit()
    }

    private inline fun <reified T> read(context: Context, key: String): T? {
        val json = prefs(context).getString(key, null) ?: return null
        return try {
            Gson().fromJson<T>(json, object : TypeToken<T>() {}.type)
        } catch (_: Exception) {
            null
        }
    }
}

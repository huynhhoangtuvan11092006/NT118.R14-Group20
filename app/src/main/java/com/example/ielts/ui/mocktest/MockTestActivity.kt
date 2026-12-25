package com.example.ielts.ui.mocktest

import android.content.Intent
import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.Button
import android.widget.LinearLayout
import android.widget.TextView
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import androidx.core.view.isVisible
import com.example.ielts.R
import com.example.ielts.data.local.MockSection
import com.example.ielts.data.local.MockTestManager
import com.example.ielts.data.local.MockTestScoring
import com.example.ielts.data.local.MockTestSession
import com.example.ielts.ui.listening.ListeningPracticeActivity
import com.example.ielts.ui.reading.ReadingPracticeActivity
import com.example.ielts.ui.writing.WritingEditorActivity
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * Màn hình điều phối bài thi thử. Nó không tự chấm bài mà lần lượt mở các màn thi có sẵn:
 * Listening -> Reading -> Writing Task 1 -> Writing Task 2 -> Speaking.
 * Mỗi màn thi nộp xong sẽ lưu kết quả vào MockTestManager rồi đóng lại, và màn hình này mở phần kế tiếp.
 */
class MockTestActivity : AppCompatActivity() {

    private var openedSection: MockSection? = null
    private var breakTimer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mock_test)
        openedSection = savedInstanceState?.getString(STATE_OPENED)?.let { MockSection.valueOf(it) }

        findViewById<View>(R.id.btnBack).setOnClickListener { finish() }
        findViewById<View>(R.id.btnStartTest1).setOnClickListener { startTest(1) }
        findViewById<View>(R.id.btnStartTest2).setOnClickListener { startTest(2) }
        findViewById<View>(R.id.btnCancelMock).setOnClickListener { confirmCancel() }
        findViewById<View>(R.id.btnMockDone).setOnClickListener {
            MockTestManager.closeCurrent(this)
            render()
        }
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putString(STATE_OPENED, openedSection?.name)
    }

    /** Được gọi cả khi mở lần đầu lẫn khi một màn thi vừa đóng lại. */
    override fun onResume() {
        super.onResume()
        render()
        val session = MockTestManager.current(this)
        val justCompleted = openedSection != null && session?.results?.lastOrNull()?.section == openedSection
        openedSection = null
        // Chỉ tự chuyển phần khi vừa nộp bài; nếu người dùng thoát giữa chừng thì chờ họ bấm nút.
        if (justCompleted) session?.nextSection?.let { startBreak(session, it) }
    }

    override fun onPause() {
        super.onPause()
        breakTimer?.cancel()
    }

    private fun startTest(testNumber: Int) {
        MockTestManager.start(this, testNumber)
        openSection(MockSection.LISTENING, testNumber)
    }

    private fun openSection(section: MockSection, testNumber: Int) {
        breakTimer?.cancel()
        openedSection = section
        val intent = when (section) {
            MockSection.LISTENING -> Intent(this, ListeningPracticeActivity::class.java)
                .putExtra("EXTRA_TEST_ID", "cam18-listening-test$testNumber")
                .putExtra("EXTRA_TEST_TITLE", "Cambridge IELTS 18 - Listening Test $testNumber")
            MockSection.READING -> Intent(this, ReadingPracticeActivity::class.java)
                .putExtra("TEST_ID", "cam18-test$testNumber")
                .putExtra("TEST_TITLE", "Cambridge IELTS 18 - Test $testNumber")
                .putExtra("TEST_DURATION", section.minutes)
            MockSection.WRITING_TASK_1 -> writingIntent(testNumber, task = 1)
            MockSection.WRITING_TASK_2 -> writingIntent(testNumber, task = 2)
            MockSection.SPEAKING -> Intent(this, MockSpeakingActivity::class.java)
                .putExtra(MockSpeakingActivity.EXTRA_TEST_NUMBER, testNumber)
        }
        startActivity(intent.putExtra(MockTestManager.EXTRA_IS_MOCK_TEST, true))
    }

    private fun writingIntent(testNumber: Int, task: Int) =
        Intent(this, WritingEditorActivity::class.java).putExtra("EXTRA_TEST_ID", "cam18-test$testNumber-task$task")

    /** Nghỉ 30 giây rồi tự mở phần tiếp theo, để bài thi diễn ra liên tục. */
    private fun startBreak(session: MockTestSession, next: MockSection) {
        val tvBreak = findViewById<TextView>(R.id.tvBreakCountdown)
        tvBreak.isVisible = true
        breakTimer?.cancel()
        breakTimer = object : CountDownTimer(BREAK_SECONDS * 1000L, 1000) {
            override fun onTick(millisUntilFinished: Long) {
                tvBreak.text = getString(R.string.mock_break, next.title, (millisUntilFinished + 999) / 1000)
            }

            override fun onFinish() = openSection(next, session.testNumber)
        }.start()
    }

    private fun render() {
        val session = MockTestManager.current(this)
        findViewById<View>(R.id.layoutChooseTest).isVisible = session == null
        findViewById<View>(R.id.layoutSession).isVisible = session != null
        findViewById<View>(R.id.tvBreakCountdown).isVisible = false
        renderHistory()
        if (session == null) return

        val next = session.nextSection
        findViewById<TextView>(R.id.tvSessionTitle).text = getString(R.string.mock_session_title, session.testNumber)

        val list = findViewById<LinearLayout>(R.id.layoutSections)
        list.removeAllViews()
        MockSection.entries.forEach { section ->
            val result = session.results.find { it.section == section }
            val row = layoutInflater.inflate(R.layout.item_mock_section, list, false)
            row.findViewById<TextView>(R.id.tvSectionName).text = section.title
            row.findViewById<TextView>(R.id.tvSectionInfo).text = result?.note ?: "${section.minutes} phút"
            row.findViewById<TextView>(R.id.tvSectionStatus).text = when {
                result?.band != null -> formatBand(result.band)
                result != null -> "Đã làm"
                section == next -> "Tiếp theo"
                else -> "Chờ"
            }
            list.addView(row)
        }

        findViewById<Button>(R.id.btnNextSection).apply {
            isVisible = next != null
            if (next != null) {
                text = getString(R.string.mock_start_section, next.title)
                setOnClickListener { openSection(next, session.testNumber) }
            }
        }
        findViewById<View>(R.id.btnCancelMock).isVisible = next != null
        findViewById<View>(R.id.btnMockDone).isVisible = next == null
        findViewById<View>(R.id.layoutScore).isVisible = next == null
        if (next == null) {
            findViewById<TextView>(R.id.tvOverallBand).text = overallText(session)
            findViewById<TextView>(R.id.tvOverallNote).text = scoreNote(session)
        }
    }

    private fun overallText(session: MockTestSession): String =
        MockTestScoring.score(session).overall?.let { formatBand(it) } ?: "Chưa có điểm"

    /** Nói rõ điểm tính từ mấy kỹ năng, để người học không hiểu nhầm là điểm IELTS đầy đủ. */
    private fun scoreNote(session: MockTestSession): String {
        val score = MockTestScoring.score(session)
        val writing = score.writing?.let { "Writing: ${formatBand(it)}. " }.orEmpty()
        return writing + if (score.scoredSkills == 4) getString(R.string.mock_score_full)
        else getString(R.string.mock_score_partial, score.scoredSkills)
    }

    private fun renderHistory() {
        val history = MockTestManager.history(this)
        findViewById<View>(R.id.tvMockHistoryHeader).isVisible = history.isNotEmpty()
        val list = findViewById<LinearLayout>(R.id.layoutMockHistory)
        list.removeAllViews()
        val dateFormat = SimpleDateFormat("dd/MM/yyyy HH:mm", Locale.US)
        history.forEach { session ->
            val row = layoutInflater.inflate(R.layout.item_mock_section, list, false)
            row.findViewById<TextView>(R.id.tvSectionName).text = getString(R.string.mock_session_title, session.testNumber)
            row.findViewById<TextView>(R.id.tvSectionInfo).text =
                "${dateFormat.format(Date(session.id))} • ${MockTestScoring.score(session).scoredSkills}/4 kỹ năng có điểm"
            row.findViewById<TextView>(R.id.tvSectionStatus).text = overallText(session)
            list.addView(row)
        }
    }

    private fun confirmCancel() {
        AlertDialog.Builder(this)
            .setTitle("Hủy bài thi thử?")
            .setMessage("Bài thi này sẽ không được lưu vào lịch sử thi thử.")
            .setPositiveButton("Hủy bài thi") { _, _ ->
                breakTimer?.cancel()
                MockTestManager.closeCurrent(this)
                render()
            }
            .setNegativeButton("Thi tiếp", null)
            .show()
    }

    private fun formatBand(band: Double) = String.format(Locale.US, "Band %.1f", band)

    companion object {
        private const val STATE_OPENED = "state_opened_section"
        private const val BREAK_SECONDS = 30
    }
}

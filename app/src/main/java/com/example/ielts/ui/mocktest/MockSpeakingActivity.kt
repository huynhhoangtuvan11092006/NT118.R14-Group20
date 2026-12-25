package com.example.ielts.ui.mocktest

import android.os.Bundle
import android.os.CountDownTimer
import android.view.View
import android.widget.Button
import android.widget.TextView
import androidx.activity.addCallback
import androidx.appcompat.app.AlertDialog
import androidx.appcompat.app.AppCompatActivity
import com.example.ielts.R
import com.example.ielts.data.datasource.MockSpeakingDataSource
import com.example.ielts.data.datasource.SpeakingStep
import com.example.ielts.data.local.MockSection
import com.example.ielts.data.local.MockTestManager
import java.util.Locale

/**
 * Phần Speaking của bài thi thử: hiện câu hỏi và đếm giờ để người học tự nói.
 * Chưa ghi âm và chưa chấm điểm; khi module Speaking AI hoàn thành có thể thay màn hình này.
 */
class MockSpeakingActivity : AppCompatActivity() {

    private lateinit var steps: List<SpeakingStep>
    private var stepIndex = 0
    private var secondsLeft = 0
    private var timer: CountDownTimer? = null

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContentView(R.layout.activity_mock_speaking)
        steps = MockSpeakingDataSource.getSteps(intent.getIntExtra(EXTRA_TEST_NUMBER, 1))
        stepIndex = savedInstanceState?.getInt(STATE_STEP) ?: 0
        secondsLeft = savedInstanceState?.getInt(STATE_SECONDS) ?: steps[0].seconds

        findViewById<View>(R.id.btnBack).setOnClickListener { confirmExit() }
        findViewById<View>(R.id.btnNextQuestion).setOnClickListener { goToNextStep() }
        onBackPressedDispatcher.addCallback(this) { confirmExit() }
        renderStep()
    }

    // Đồng hồ chỉ chạy khi màn hình đang mở; quay lại sẽ đếm tiếp từ số giây còn lại.
    override fun onStart() {
        super.onStart()
        startTimer()
    }

    override fun onStop() {
        super.onStop()
        timer?.cancel()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)
        outState.putInt(STATE_STEP, stepIndex)
        outState.putInt(STATE_SECONDS, secondsLeft)
    }

    private fun renderStep() {
        val step = steps[stepIndex]
        findViewById<TextView>(R.id.tvSpeakingPart).text = step.part
        findViewById<TextView>(R.id.tvSpeakingPrompt).text = step.prompt
        findViewById<TextView>(R.id.tvSpeakingProgress).text =
            getString(R.string.mock_speaking_progress, stepIndex + 1, steps.size)
        findViewById<Button>(R.id.btnNextQuestion).setText(
            if (stepIndex == steps.lastIndex) R.string.mock_speaking_finish else R.string.mock_speaking_next
        )
    }

    private fun startTimer() {
        timer?.cancel()
        val tvTimer = findViewById<TextView>(R.id.tvSpeakingTimer)
        timer = object : CountDownTimer(secondsLeft * 1000L, 250) {
            override fun onTick(millisUntilFinished: Long) {
                secondsLeft = ((millisUntilFinished + 999) / 1000).toInt()
                tvTimer.text = String.format(Locale.US, "%02d:%02d", secondsLeft / 60, secondsLeft % 60)
            }

            override fun onFinish() = goToNextStep()
        }.start()
    }

    private fun goToNextStep() {
        timer?.cancel()
        if (stepIndex == steps.lastIndex) {
            MockTestManager.completeSection(this, MockSection.SPEAKING, null, getString(R.string.mock_speaking_note))
            finish()
            return
        }
        stepIndex++
        secondsLeft = steps[stepIndex].seconds
        renderStep()
        startTimer()
    }

    private fun confirmExit() {
        AlertDialog.Builder(this)
            .setTitle("Thoát phần Speaking?")
            .setMessage("Phần Speaking sẽ phải làm lại từ đầu. Kết quả các phần trước vẫn được giữ.")
            .setPositiveButton("Thoát") { _, _ -> finish() }
            .setNegativeButton("Làm tiếp", null)
            .show()
    }

    companion object {
        const val EXTRA_TEST_NUMBER = "EXTRA_TEST_NUMBER"
        private const val STATE_STEP = "state_step"
        private const val STATE_SECONDS = "state_seconds"
    }
}

package com.example.ielts.ui.mocktest

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.ielts.R
import com.example.ielts.data.local.MockSection
import com.example.ielts.data.local.MockTestManager
import com.example.ielts.ui.listening.ListeningPracticeActivity
import com.example.ielts.ui.reading.ReadingPracticeActivity
import com.example.ielts.ui.writing.WritingEditorActivity
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI
import java.util.concurrent.TimeUnit

@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class MockTestFlowTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    /** Chặn mọi kết nối mạng: test không được gửi bài lên máy chủ thật của nhóm. */
    @Before
    fun blockNetwork() = ProxySelector.setDefault(object : ProxySelector() {
        override fun select(uri: URI) = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 1)))
        override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) = Unit
    })

    private fun idle(seconds: Long = 0) = shadowOf(app.mainLooper).idleFor(seconds, TimeUnit.SECONDS)

    private fun AppCompatActivity.screenshot(name: String) {
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        val view = window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    private fun nextActivity(): Intent? = shadowOf(app).nextStartedActivity

    private fun complete(section: MockSection, band: Double?) = MockTestManager.completeSection(app, section, band)

    @Test
    fun `chi nhan dung phan toi luot va luu lich su khi xong`() {
        MockTestManager.start(app, 1)
        complete(MockSection.READING, 9.0)
        assertTrue(MockTestManager.current(app)!!.results.isEmpty())
        complete(MockSection.LISTENING, 7.0)
        complete(MockSection.LISTENING, 9.0)
        assertEquals(7.0, MockTestManager.current(app)!!.bandOf(MockSection.LISTENING)!!, 0.0)
        MockSection.entries.drop(1).forEach { complete(it, 6.0) }
        assertEquals(1, MockTestManager.history(app).size)
        MockTestManager.closeCurrent(app)
        assertNull(MockTestManager.current(app))
        assertEquals(1, MockTestManager.history(app).size)
    }

    @Test
    fun `nop xong mot phan thi tu mo phan ke tiep sau 30 giay`() {
        ActivityScenario.launch(MockTestActivity::class.java).use { scenario ->
            scenario.onActivity {
                it.screenshot("mock_1_choose")
                it.findViewById<View>(R.id.btnStartTest2).performClick()
            }
            val listening = nextActivity()!!
            assertEquals(ListeningPracticeActivity::class.java.name, listening.component!!.className)
            assertEquals("cam18-listening-test2", listening.getStringExtra("EXTRA_TEST_ID"))
            assertTrue(listening.getBooleanExtra(MockTestManager.EXTRA_IS_MOCK_TEST, false))

            scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
            complete(MockSection.LISTENING, 6.5)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            idle(1)
            scenario.onActivity { it.screenshot("mock_2_break") }
            assertNull(nextActivity())
            idle(31)
            assertEquals(ReadingPracticeActivity::class.java.name, nextActivity()!!.component!!.className)

            // Thoát giữa chừng: không tự mở lại
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.STARTED)
            scenario.moveToState(androidx.lifecycle.Lifecycle.State.RESUMED)
            idle(60)
            assertNull(nextActivity())
        }
    }

    @Test
    fun `ket qua ghi ro khi chua du 4 ky nang`() {
        MockTestManager.start(app, 1)
        listOf(7.0, 6.5, 6.0, 6.0, null).forEachIndexed { i, band -> complete(MockSection.entries[i], band) }
        ActivityScenario.launch(MockTestActivity::class.java).use { scenario ->
            scenario.onActivity {
                assertEquals("Band 6.5", it.findViewById<TextView>(R.id.tvOverallBand).text.toString())
                assertTrue(it.findViewById<TextView>(R.id.tvOverallNote).text.contains("3/4"))
                it.screenshot("mock_3_result")
            }
        }
    }

    @Test
    fun `speaking tu chuyen cau va hoan thanh sau 11 phut`() {
        MockTestManager.start(app, 1)
        MockSection.entries.dropLast(1).forEach { complete(it, 6.0) }
        ActivityScenario.launch(MockSpeakingActivity::class.java).use { scenario ->
            scenario.onActivity { it.screenshot("mock_4_speaking") }
            idle(41)
            scenario.onActivity { assertTrue(it.findViewById<TextView>(R.id.tvSpeakingProgress).text.contains("2/")) }
            idle(11 * 60)
            assertTrue(MockTestManager.current(app)!!.isFinished)
        }
    }

    @Test
    fun `reading het gio thi tu nop va khong mo man ket qua rieng`() {
        MockTestManager.start(app, 1)
        complete(MockSection.LISTENING, 7.0)
        val intent = Intent(app, ReadingPracticeActivity::class.java)
            .putExtra("TEST_ID", "cam18-test1").putExtra("TEST_DURATION", 60)
            .putExtra(MockTestManager.EXTRA_IS_MOCK_TEST, true)
        ActivityScenario.launch<ReadingPracticeActivity>(intent).use {
            idle(3601)
            waitUntil { MockTestManager.current(app)!!.nextSection == MockSection.WRITING_TASK_1 }
            assertNull(nextActivity())
        }
    }

    @Test
    fun `listening het gio thi tu nop`() {
        MockTestManager.start(app, 1)
        val intent = Intent(app, ListeningPracticeActivity::class.java)
            .putExtra("EXTRA_TEST_ID", "cam18-listening-test1").putExtra(MockTestManager.EXTRA_IS_MOCK_TEST, true)
        ActivityScenario.launch<ListeningPracticeActivity>(intent).use { scenario ->
            waitUntil {
                var loaded = false
                scenario.onActivity { loaded = it.findViewById<TextView>(R.id.tvCountdownTimer).text.startsWith("3") }
                loaded
            }
            idle(45 * 60)
            assertEquals(MockSection.READING, MockTestManager.current(app)!!.nextSection)
            assertNull(nextActivity())
        }
    }

    @Test
    fun `writing qua ngan van sang phan tiep theo va nhap duoc giu khi thoat`() {
        MockTestManager.start(app, 1)
        complete(MockSection.LISTENING, 7.0)
        complete(MockSection.READING, 7.0)
        val intent = Intent(app, WritingEditorActivity::class.java)
            .putExtra("EXTRA_TEST_ID", "cam18-test1-task1").putExtra(MockTestManager.EXTRA_IS_MOCK_TEST, true)
        ActivityScenario.launch<WritingEditorActivity>(intent).use { scenario ->
            scenario.onActivity { it.findViewById<TextView>(R.id.edtEssayContent).text = "My draft" }
        }
        assertEquals("My draft", MockTestManager.getDraft(app, "cam18-test1-task1"))
        ActivityScenario.launch<WritingEditorActivity>(intent).use { scenario ->
            scenario.onActivity { assertEquals("My draft", it.findViewById<TextView>(R.id.edtEssayContent).text.toString()) }
            idle(20 * 60 + 1)
            val session = MockTestManager.current(app)!!
            assertEquals(MockSection.WRITING_TASK_2, session.nextSection)
            assertNull(session.bandOf(MockSection.WRITING_TASK_1))
        }
    }

    /** Chờ phần gọi mạng (luôn thất bại trong test) kết thúc ở luồng nền. */
    private fun waitUntil(condition: () -> Boolean) {
        val deadline = System.currentTimeMillis() + 30_000
        while (!condition()) {
            check(System.currentTimeMillis() < deadline) { "Hết thời gian chờ" }
            Thread.sleep(50)
            idle()
        }
    }
}

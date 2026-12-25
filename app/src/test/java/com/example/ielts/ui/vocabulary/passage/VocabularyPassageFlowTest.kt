package com.example.ielts.ui.vocabulary.passage

import android.app.Application
import android.graphics.Bitmap
import android.graphics.Canvas
import android.text.Spanned
import android.text.style.ClickableSpan
import android.view.View
import android.widget.TextView
import androidx.lifecycle.ViewModelProvider
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.ielts.R
import com.example.ielts.data.local.SrsGrade
import com.example.ielts.data.local.SavedReadingWord
import com.example.ielts.data.local.SavedVocabularyManager
import com.example.ielts.data.local.VocabularyProgressManager
import com.example.ielts.data.remote.IeltsApiService
import com.example.ielts.data.remote.dto.GeneratedStoryWordDto
import com.example.ielts.data.remote.dto.StoryWordOccurrenceDto
import com.example.ielts.data.remote.dto.VocabStoryRequest
import com.example.ielts.data.remote.dto.VocabStoryResponse
import okhttp3.ResponseBody.Companion.toResponseBody
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import retrofit2.Response
import java.io.File
import java.io.IOException
import java.lang.reflect.Proxy
import kotlin.coroutines.Continuation
import kotlin.coroutines.intrinsics.COROUTINE_SUSPENDED
import kotlin.coroutines.resumeWithException

/** Chạy màn hình thật bằng Robolectric với API giả, không gọi mạng. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class VocabularyPassageFlowTest {

    private val app: Application = ApplicationProvider.getApplicationContext()
    private var lastRequest: VocabStoryRequest? = null

    private fun fakeApi(answer: () -> Response<VocabStoryResponse>): IeltsApiService =
        Proxy.newProxyInstance(javaClass.classLoader, arrayOf(IeltsApiService::class.java)) { _, method, args ->
            check(method.name == "generateVocabularyStory")
            lastRequest = args[1] as VocabStoryRequest
            try {
                answer()
            } catch (e: IOException) {
                // Hàm suspend báo lỗi qua Continuation (tham số cuối), giống Retrofit thật
                @Suppress("UNCHECKED_CAST")
                (args.last() as Continuation<Any?>).resumeWithException(e)
                COROUTINE_SUSPENDED
            }
        } as IeltsApiService

    private fun learn(vararg ids: String) = ids.forEach { VocabularyProgressManager.grade(app, it, SrsGrade.HARD) }

    private fun launch(api: IeltsApiService?, check: (VocabularyPassageActivity, VocabularyPassageViewModel) -> Unit) {
        ActivityScenario.launch(VocabularyPassageActivity::class.java).use { scenario ->
            scenario.onActivity { activity ->
                val viewModel = ViewModelProvider(activity)[VocabularyPassageViewModel::class.java]
                api?.let { viewModel.api = it }
                idle()
                check(activity, viewModel)
            }
        }
    }

    private fun idle() = shadowOf(app.mainLooper).idle()

    private fun VocabularyPassageActivity.click(id: Int) { findViewById<View>(id).performClick(); idle() }

    /** Lưu ảnh màn hình khi chạy với biến môi trường SCREENSHOT_DIR. */
    private fun VocabularyPassageActivity.screenshot(name: String) {
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        val view = window.decorView
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `chua hoc tu nao thi huong dan di hoc`() = launch(null) { activity, _ ->
        assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.layoutEmpty).visibility)
        assertEquals(View.GONE, activity.findViewById<View>(R.id.layoutPicker).visibility)
    }

    @Test
    fun `AI viet doan van, to dam tu va luu lai`() {
        learn("env_001", "env_002", "env_003")
        launch(fakeApi {
            val words = lastRequest!!.targetWords.map { it.word }
            val content = "The city used ${words[0]}, ${words[1]} and ${words[2]}."
            Response.success(
                VocabStoryResponse(
                    title = "A Changing City", content = content, translationVi = "Bản dịch",
                    targetWords = words.map {
                        val start = content.indexOf(it)
                        GeneratedStoryWordDto(word = it, occurrences = listOf(StoryWordOccurrenceDto(start, start + it.length)))
                    }
                )
            )
        }) { activity, viewModel ->
            activity.screenshot("passage_1_pick")
            activity.click(R.id.btnGenerate)

            assertEquals(3, lastRequest!!.targetWords.size)
            assertTrue(lastRequest!!.targetWords.all { it.example.isNotBlank() })
            val text = activity.findViewById<TextView>(R.id.tvPassage).text as Spanned
            assertEquals(3, text.getSpans(0, text.length, ClickableSpan::class.java).size)
            assertEquals(1, SavedVocabularyManager.getAllStories(app).size)

            assertEquals(View.GONE, activity.findViewById<View>(R.id.tvTranslation).visibility)
            activity.click(R.id.btnToggleTranslation)
            assertEquals(View.VISIBLE, activity.findViewById<View>(R.id.tvTranslation).visibility)
            activity.screenshot("passage_2_ai")

            viewModel.delete(viewModel.state.value.current!!)
            idle()
            assertEquals(View.GONE, activity.findViewById<View>(R.id.cardPassage).visibility)
            assertTrue(SavedVocabularyManager.getAllStories(app).isEmpty())
        }
    }

    @Test
    fun `loi may chu thi bao loi va van ghep duoc cau vi du`() {
        learn("env_001", "env_002", "env_003", "edu_001")
        launch(fakeApi { Response.error(503, "".toResponseBody()) }) { activity, viewModel ->
            activity.click(R.id.btnGenerate)
            assertTrue(viewModel.state.value.errorMessage!!.contains("503"))
            assertFalse(viewModel.state.value.isLoading)
            activity.screenshot("passage_3_error")

            activity.click(R.id.btnCompose)
            assertNull(viewModel.state.value.errorMessage)
            assertFalse(viewModel.state.value.current!!.isAiGenerated)
            activity.screenshot("passage_4_examples")
        }
    }

    @Test
    fun `mat mang thi bao loi ket noi`() {
        learn("env_001", "env_002", "env_003")
        launch(fakeApi { throw IOException("offline") }) { activity, viewModel ->
            activity.click(R.id.btnGenerate)
            assertTrue(viewModel.state.value.errorMessage!!.contains("kết nối"))
        }
    }

    @Test
    fun `tu luu tu Reading dung duoc de viet doan van`() {
        listOf("rooftop", "exhibition", "aubergines").forEach {
            SavedVocabularyManager.saveWord(app, SavedReadingWord(word = it, originalSentence = "They saw the $it there."))
        }
        launch(null) { activity, viewModel ->
            activity.click(R.id.btnCompose)
            val story = viewModel.state.value.current!!
            assertEquals(3, story.targetWords.count { it.formInStory.isNotBlank() })
            assertEquals(story, SavedVocabularyManager.getAllStories(app).single())
        }
    }

    @Test
    fun `gioi han so tu duoc chon`() {
        learn(*Array(9) { "env_00${it + 1}" })
        launch(null) { activity, viewModel ->
            val candidates = viewModel.state.value.candidates
            assertEquals(9, candidates.size)
            candidates.drop(5).take(3).forEach { assertTrue(viewModel.toggleWord(it.id)) }
            assertFalse(viewModel.toggleWord(candidates[8].id))
            candidates.take(6).forEach { viewModel.toggleWord(it.id) }
            idle()
            assertFalse(activity.findViewById<View>(R.id.btnGenerate).isEnabled)
        }
    }
}

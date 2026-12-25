package com.example.ielts.ui.vocabulary

import android.app.Application
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.Canvas
import android.view.View
import android.widget.TextView
import androidx.recyclerview.widget.RecyclerView
import androidx.test.core.app.ActivityScenario
import androidx.test.core.app.ApplicationProvider
import com.example.ielts.R
import com.example.ielts.data.datasource.VocabularyDataSource
import com.example.ielts.data.local.SavedReadingWord
import com.example.ielts.data.local.SavedVocabularyManager
import com.example.ielts.data.local.SrsGrade
import com.example.ielts.data.local.VocabularyProgressManager
import com.example.ielts.ui.reading.SaveReadingVocabBottomSheet
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.Config
import org.robolectric.annotation.GraphicsMode
import org.robolectric.shadows.ShadowDialog
import java.io.File
import java.io.IOException
import java.net.InetSocketAddress
import java.net.Proxy
import java.net.ProxySelector
import java.net.SocketAddress
import java.net.URI

/** Từ lưu khi đọc Reading phải xem lại được, học flashcard được và được nhắc ôn. */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [34], qualifiers = "w411dp-h891dp-xhdpi")
class SavedWordsFlowTest {

    private val app: Application = ApplicationProvider.getApplicationContext()

    private fun idle() = shadowOf(app.mainLooper).idle()

    private fun save(word: String, meaning: String = "") = SavedVocabularyManager.saveWord(
        app, SavedReadingWord(word = word, meaningVi = meaning, originalSentence = "A $word was built in Paris.")
    ).savedWord

    private fun View.screenshot(name: String) {
        val dir = System.getenv("SCREENSHOT_DIR") ?: return
        val bitmap = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        draw(Canvas(bitmap))
        File(dir, "$name.png").outputStream().use { bitmap.compress(Bitmap.CompressFormat.PNG, 100, it) }
    }

    @Test
    fun `mo danh sach tu da luu, tim kiem va hoc flashcard`() {
        save("rooftop", "Mái nhà, sân thượng")
        save("exhibition", "Cuộc triển lãm")
        ActivityScenario.launch(VocabularyHubActivity::class.java).use { scenario ->
            scenario.onActivity { hub ->
                assertTrue(hub.findViewById<TextView>(R.id.tvSavedWordsCount).text.startsWith("2 từ"))
                hub.window.decorView.screenshot("saved_1_hub")
                hub.findViewById<View>(R.id.bannerSavedWords).performClick()
                idle()

                val sheet = ShadowDialog.getLatestDialog()
                val list = sheet.findViewById<RecyclerView>(R.id.rvSearchResults)
                assertEquals(2, list.adapter!!.itemCount)
                sheet.window!!.decorView.screenshot("saved_2_list")
                sheet.findViewById<TextView>(R.id.etSearchWord).text = "roof"
                assertEquals(1, list.adapter!!.itemCount)

                sheet.findViewById<View>(R.id.btnStudySaved).performClick()
                val next = shadowOf(app).nextStartedActivity
                assertEquals(FlashcardActivity::class.java.name, next.component!!.className)
                assertEquals(SavedVocabularyManager.SCOPE_READING_SAVED, next.getStringExtra(FlashcardActivity.EXTRA_SCOPE_TYPE))
            }
        }
    }

    @Test
    fun `flashcard hien tu da luu va khong bia nghia`() {
        save("rooftop")
        val intent = Intent(app, FlashcardActivity::class.java)
            .putExtra(FlashcardActivity.EXTRA_SCOPE_TYPE, SavedVocabularyManager.SCOPE_READING_SAVED)
        ActivityScenario.launch<FlashcardActivity>(intent).use { scenario ->
            scenario.onActivity {
                assertEquals("Rooftop", it.findViewById<TextView>(R.id.tvWord).text.toString())
                assertEquals(SavedVocabularyManager.NO_MEANING, it.findViewById<TextView>(R.id.tvMeaningVi).text.toString())
                it.window.decorView.screenshot("saved_3_flashcard")
            }
        }
    }

    @Test
    fun `tu da luu duoc tinh vao thong ke va on tap`() {
        val word = save("rooftop", "Mái nhà")
        VocabularyProgressManager.grade(app, word.id, SrsGrade.HARD)
        val all = SavedVocabularyManager.resolveScope(app, VocabularyDataSource.SCOPE_ALL, null)
        assertEquals(1, VocabularyProgressManager.summaryStats(app, all).learning)
        assertEquals(word.id, VocabularyProgressManager.buildQueue(app, all, isReviewMode = true).single().id)
    }

    @Test
    fun `khong tra duoc nghia thi van luu tu nhung khong bia nghia`() {
        // Chặn mạng để mô phỏng máy chủ không phản hồi
        ProxySelector.setDefault(object : ProxySelector() {
            override fun select(uri: URI) = listOf(Proxy(Proxy.Type.HTTP, InetSocketAddress("127.0.0.1", 1)))
            override fun connectFailed(uri: URI, address: SocketAddress, error: IOException) = Unit
        })
        ActivityScenario.launch(VocabularyHubActivity::class.java).use { scenario ->
            scenario.onActivity { hub ->
                val sheet = SaveReadingVocabBottomSheet.newInstance("rooftop", "The rooftop farm is in Paris.", "t1", "Test 1", 1)
                sheet.show(hub.supportFragmentManager, "save")
                idle()
                val save = sheet.requireView().findViewById<View>(R.id.btnSaveWord)
                val deadline = System.currentTimeMillis() + 30_000
                while (!save.isEnabled && System.currentTimeMillis() < deadline) {
                    Thread.sleep(50)
                    idle()
                }
                assertEquals(
                    SavedVocabularyManager.NO_MEANING,
                    sheet.requireView().findViewById<TextView>(R.id.tvMeaningVi).text.toString()
                )
                save.performClick()
            }
        }
        val saved = SavedVocabularyManager.getAllWords(app).single()
        assertEquals("rooftop", saved.word)
        assertEquals("", saved.meaningVi)
    }
}

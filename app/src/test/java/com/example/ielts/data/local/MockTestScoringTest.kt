package com.example.ielts.data.local

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MockTestScoringTest {

    private fun session(vararg bands: Double?) = MockTestSession(
        1, 1, MockSection.entries.zip(bands.toList()).map { (section, band) -> MockSectionResult(section, band) }
    )

    @Test
    fun `lam tron theo quy tac IELTS`() {
        assertEquals(6.5, MockTestScoring.roundBand(6.25), 0.0)
        assertEquals(7.0, MockTestScoring.roundBand(6.75), 0.0)
        assertEquals(6.0, MockTestScoring.roundBand(6.125), 0.0)
    }

    @Test
    fun `writing task 2 nang gap doi task 1`() {
        val score = MockTestScoring.score(session(7.0, 6.0, 5.0, 6.5, null))
        assertEquals(6.0, score.writing!!, 0.0)
        assertEquals(6.5, score.overall!!, 0.0) // (7 + 6 + 6) / 3 = 6.33
        assertEquals(3, score.scoredSkills)
    }

    @Test
    fun `thieu mot bai writing thi khong tinh diem writing`() {
        val score = MockTestScoring.score(session(7.0, 6.0, null, 6.5, null))
        assertNull(score.writing)
        assertEquals(2, score.scoredSkills)
    }

    @Test
    fun `khong co diem nao thi overall de trong`() = assertNull(MockTestScoring.score(session()).overall)
}

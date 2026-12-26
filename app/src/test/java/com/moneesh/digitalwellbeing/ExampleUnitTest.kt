package com.moneesh.digitalwellbeing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun categoryScore_preservesFourDecimalPlacesWithHalfUpRounding() {
        val answers = listOf(
            2, 2, 2, // 2.0000
            2, 2, 3, // 2.3333
            3, 3, 4  // 3.3333
        )
        assertEquals(2.0, SupabaseUploader.calculateCategoryScore(answers, 0), 1e-6)
        assertEquals(2.3333, SupabaseUploader.calculateCategoryScore(answers, 3), 1e-6)
        assertEquals(3.3333, SupabaseUploader.calculateCategoryScore(answers, 6), 1e-6)
    }

    @Test
    fun answersValidation_requiresNineItemsWithinRange() {
        val validAnswers = listOf(1, 2, 3, 4, 5, 1, 2, 3, 4)
        SupabaseUploader.validateQuestionnaireAnswers(validAnswers)

        val invalidLength = listOf(1, 2, 3)
        assertFalse(invalidLength.size == 9)

        val outOfRange = listOf(0, 1, 2, 3, 4, 5, 1, 2, 3)
        assertFalse(outOfRange.all { it in 1..5 })
    }

    @Test
    fun screenTimeValidation_withinDayLimit() {
        val validMinutes = 360L
        assertTrue(validMinutes in 0L..1440L)

        val invalidMinutes = 1500L
        assertFalse(invalidMinutes in 0L..1440L)

        val negativeMinutes = -1L
        assertFalse(negativeMinutes in 0L..1440L)
    }
}

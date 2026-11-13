package com.moneesh.digitalwellbeing

import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Test
import kotlin.math.roundToInt

class ExampleUnitTest {
    @Test
    fun addition_isCorrect() {
        assertEquals(4, 2 + 2)
    }

    @Test
    fun categoryScore_roundsCorrectly() {
        val answers1 = listOf(1, 2, 2)
        assertEquals(2, answers1.average().roundToInt())

        val answers2 = listOf(1, 1, 2) // 1.333 -> 1
        assertEquals(1, answers2.average().roundToInt())

        val answers3 = listOf(4, 5, 5) // 4.666 -> 5
        assertEquals(5, answers3.average().roundToInt())

        val answers4 = listOf(5, 5, 5) // 5.0 -> 5
        assertEquals(5, answers4.average().roundToInt().coerceIn(1, 5))
    }

    @Test
    fun answersValidation_requiresNineItemsWithinRange() {
        val validAnswers = listOf(1, 2, 3, 4, 5, 1, 2, 3, 4)
        assertEquals(9, validAnswers.size)
        assertTrue(validAnswers.all { it in 1..5 })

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

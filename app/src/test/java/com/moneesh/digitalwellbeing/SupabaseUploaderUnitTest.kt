package com.moneesh.digitalwellbeing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Test

class SupabaseUploaderUnitTest {

    @Test
    fun calculateCategoryScore_verifiesExactFourDecimalScores() {
        // [2,2,2] -> 2.0000, [2,2,3] -> 2.3333, [3,3,4] -> 3.3333
        val setA = listOf(2, 2, 2, 2, 2, 3, 3, 3, 4)
        assertEquals(2.0, SupabaseUploader.calculateCategoryScore(setA, 0), 1e-9)
        assertEquals(2.3333, SupabaseUploader.calculateCategoryScore(setA, 3), 1e-9)
        assertEquals(3.3333, SupabaseUploader.calculateCategoryScore(setA, 6), 1e-9)

        // [3,4,4] -> 3.6667, [4,5,5] -> 4.6667
        val setB = listOf(3, 4, 4, 4, 5, 5, 1, 1, 1)
        assertEquals(3.6667, SupabaseUploader.calculateCategoryScore(setB, 0), 1e-9)
        assertEquals(4.6667, SupabaseUploader.calculateCategoryScore(setB, 3), 1e-9)
        assertEquals(1.0, SupabaseUploader.calculateCategoryScore(setB, 6), 1e-9)
    }

    @Test
    fun calculateCategoryScore_verifiesBoundaries() {
        val minAll = List(9) { 1 }
        assertEquals(1.0, SupabaseUploader.calculateCategoryScore(minAll, 0), 1e-9)
        assertEquals(1.0, SupabaseUploader.calculateCategoryScore(minAll, 3), 1e-9)
        assertEquals(1.0, SupabaseUploader.calculateCategoryScore(minAll, 6), 1e-9)

        val maxAll = List(9) { 5 }
        assertEquals(5.0, SupabaseUploader.calculateCategoryScore(maxAll, 0), 1e-9)
        assertEquals(5.0, SupabaseUploader.calculateCategoryScore(maxAll, 3), 1e-9)
        assertEquals(5.0, SupabaseUploader.calculateCategoryScore(maxAll, 6), 1e-9)
    }

    @Test
    fun calculateCategoryScore_rejectsInvalidOrIncompleteAnswersWithoutClamping() {
        val invalidCases = listOf(
            listOf(1, 2, 3),                      // incomplete count
            listOf(0, 2, 3, 2, 2, 3, 3, 3, 4),    // below 1
            listOf(6, 5, 5, 5, 5, 5, 5, 5, 5),    // above 5 (must not clamp to 5.0)
            listOf(-2, 1, 1, 1, 1, 1, 1, 1, 1)    // negative (must not clamp to 1.0)
        )
        for (badAnswers in invalidCases) {
            try {
                SupabaseUploader.calculateCategoryScore(badAnswers, 0)
                fail("Expected IllegalArgumentException for invalid answers: $badAnswers")
            } catch (_: IllegalArgumentException) {
                // expected
            }
        }
    }

    @Test
    fun buildUploadPayloadJson_preservesDecimalScoresAndFeatures() {
        val answers = listOf(2, 2, 2, 2, 2, 3, 3, 3, 4)
        val features = BehaviouralFeatures(
            totalScreenMinutes = 125L,
            unlockCount = 20,
            appOpenCount = 45,
            appSwitchCount = 30,
            uniqueAppsUsed = 7,
            appUsageMinutes = mapOf("com.example.reader" to 65),
            sessionCount = 9,
            averageSessionSeconds = 833.33,
            longestSessionSeconds = 1800L,
            shortSessionCount = 2,
            averageSessionGapSeconds = 420.5,
            nightUsageMinutes = 15L
        )

        val json = SupabaseUploader.buildUploadPayloadJson(
            localDate = "2026-12-25",
            timezoneId = "Asia/Kolkata",
            answers = answers,
            effectiveScreenMinutes = 125L,
            appUsage = features.appUsageMinutes,
            features = features
        )

        assertTrue(json.contains("\"habitual_checking_score\":2.0,"))
        assertTrue(json.contains("\"perceived_overuse_score\":2.3333,"))
        assertTrue(json.contains("\"state_fomo_score\":3.3333,"))
        assertTrue(json.contains("\"total_screen_minutes\":125,"))
        assertTrue(json.contains("\"com.example.reader\":65"))
    }
}

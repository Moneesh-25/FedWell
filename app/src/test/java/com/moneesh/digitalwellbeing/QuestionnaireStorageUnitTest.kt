package com.moneesh.digitalwellbeing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

private class InMemoryQuestionnaireStore(
    private var shouldFailWrites: Boolean = false
) : QuestionnairePrefsStore {
    val backing = mutableMapOf<String, String>()

    fun setFailWrites(fail: Boolean) {
        shouldFailWrites = fail
    }

    override fun getString(key: String): String? = backing[key]

    override fun writeAndCommit(entries: Map<String, String>): Boolean {
        if (shouldFailWrites) return false
        backing.putAll(entries)
        return true
    }
}

class QuestionnaireStorageUnitTest {

    private val participantA = "11111111-1111-4111-8111-111111111111"
    private val participantB = "22222222-2222-4222-8222-222222222222"
    private val today = "2026-12-25"
    private val validAnswers = listOf(1, 2, 3, 4, 5, 3, 2, 4, 1)

    @Test
    fun saveSubmission_persistsImmediatelyAndTriggersUploadOnce() {
        val store = InMemoryQuestionnaireStore()
        var uploadTriggerCount = 0
        var uploadedAnswers: List<Int>? = null

        val result = QuestionnaireStorage.submitAndPersist(
            store = store,
            participantId = participantA,
            answers = validAnswers,
            alreadySubmitted = false,
            today = today
        ) { answersToUpload ->
            uploadTriggerCount++
            uploadedAnswers = answersToUpload
        }

        assertTrue(result is QuestionnaireSaveResult.Saved)
        assertEquals(1, uploadTriggerCount)
        assertEquals(validAnswers, uploadedAnswers)
        assertEquals(validAnswers, QuestionnaireStorage.loadToday(store, participantA, today))
    }

    @Test
    fun saveSubmission_failurePreventsCompletionAndDoesNotTriggerUpload() {
        val store = InMemoryQuestionnaireStore(shouldFailWrites = true)
        var uploadTriggered = false

        val result = QuestionnaireStorage.submitAndPersist(
            store = store,
            participantId = participantA,
            answers = validAnswers,
            alreadySubmitted = false,
            today = today
        ) {
            uploadTriggered = true
        }

        assertTrue(result is QuestionnaireSaveResult.Failed)
        assertFalse(uploadTriggered)
        assertNull(QuestionnaireStorage.loadToday(store, participantA, today))
        val restored = QuestionnaireStorage.restoreDashboardState(store, participantA, today)
        assertFalse(restored.submitted)
    }

    @Test
    fun saveSubmission_preventsDuplicateSameDayOverwrite() {
        val store = InMemoryQuestionnaireStore()
        var uploadTriggerCount = 0

        val first = QuestionnaireStorage.submitAndPersist(
            store = store,
            participantId = participantA,
            answers = validAnswers,
            alreadySubmitted = false,
            today = today
        ) {
            uploadTriggerCount++
        }
        assertTrue(first is QuestionnaireSaveResult.Saved)

        val editedAnswers = listOf(5, 5, 5, 5, 5, 5, 5, 5, 5)
        val second = QuestionnaireStorage.submitAndPersist(
            store = store,
            participantId = participantA,
            answers = editedAnswers,
            alreadySubmitted = false,
            today = today
        ) {
            uploadTriggerCount++
        }

        assertTrue(second is QuestionnaireSaveResult.AlreadySubmitted)
        assertEquals(
            validAnswers,
            (second as QuestionnaireSaveResult.AlreadySubmitted).existingAnswers
        )
        assertEquals(1, uploadTriggerCount)
        assertEquals(validAnswers, QuestionnaireStorage.loadToday(store, participantA, today))
    }

    @Test
    fun saveSubmission_rejectsIncompleteAnswers() {
        val store = InMemoryQuestionnaireStore()
        val incomplete = listOf(1, 2, 3, 4, 0, 2, 3, 4, 5)
        val result = QuestionnaireStorage.saveSubmission(store, participantA, incomplete, today)
        assertTrue(result is QuestionnaireSaveResult.InvalidInput)
        assertNull(QuestionnaireStorage.loadToday(store, participantA, today))
    }

    @Test
    fun storage_isolatesParticipantsAcrossAnswersAndUploadStatus() {
        val store = InMemoryQuestionnaireStore()
        QuestionnaireStorage.saveSubmission(store, participantA, validAnswers, today)
        QuestionnaireStorage.saveUploadStatus(
            store = store,
            participantId = participantA,
            status = "SYNCED",
            message = "Upload successful.",
            today = today
        )

        assertEquals(validAnswers, QuestionnaireStorage.loadToday(store, participantA, today))
        assertNull(QuestionnaireStorage.loadToday(store, participantB, today))

        val statusB = QuestionnaireStorage.loadUploadStatus(store, participantB, today)
        assertEquals(Pair("IDLE", ""), statusB)

        val stateB = QuestionnaireStorage.restoreDashboardState(store, participantB, today)
        assertFalse(stateB.submitted)
        assertEquals(List(9) { 0 }, stateB.answers)
    }

    @Test
    fun restoreDashboardState_restoresCompletedCheckInAndSyncStatusOnRestartOrBackNav() {
        val store = InMemoryQuestionnaireStore()
        assertTrue(
            QuestionnaireStorage.saveSubmission(store, participantA, validAnswers, today)
                is QuestionnaireSaveResult.Saved
        )
        assertTrue(
            QuestionnaireStorage.saveUploadStatus(
                store = store,
                participantId = participantA,
                status = "FAILED",
                message = "Upload timed out. Check internet connection.",
                today = today
            )
        )

        val restored = QuestionnaireStorage.restoreDashboardState(store, participantA, today)
        assertTrue(restored.submitted)
        assertEquals(validAnswers, restored.answers)
        assertEquals("FAILED", restored.uploadStatus)
        assertTrue(restored.uploadMessage.contains("timed out"))
        assertTrue(QuestionnaireStorage.canRetryUpload(restored, isUploading = false))
        assertFalse(QuestionnaireStorage.canRetryUpload(restored, isUploading = true))
    }

    @Test
    fun decodeAnswers_remainsBackwardCompatibleWithLegacyJsonArrayFormat() {
        val store = InMemoryQuestionnaireStore()
        store.backing[QuestionnaireStorage.KEY_PARTICIPANT_ID] = participantA
        store.backing[QuestionnaireStorage.KEY_DATE] = today
        store.backing[QuestionnaireStorage.KEY_ANSWERS] = "[2,3,4,2,3,4,1,2,3]"

        val loaded = QuestionnaireStorage.loadToday(store, participantA, today)
        assertEquals(listOf(2, 3, 4, 2, 3, 4, 1, 2, 3), loaded)
    }
}

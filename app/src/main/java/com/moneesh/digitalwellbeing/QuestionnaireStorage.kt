package com.moneesh.digitalwellbeing

import android.content.Context
import android.util.Log
import java.time.LocalDate
import java.time.ZoneId

internal interface QuestionnairePrefsStore {
    fun getString(key: String): String?
    fun writeAndCommit(entries: Map<String, String>): Boolean
}

internal class SharedPreferencesQuestionnaireStore(
    context: Context
) : QuestionnairePrefsStore {
    private val prefs = context.applicationContext.getSharedPreferences(
        QuestionnaireStorage.PREFS,
        Context.MODE_PRIVATE
    )

    override fun getString(key: String): String? = prefs.getString(key, null)

    override fun writeAndCommit(entries: Map<String, String>): Boolean {
        return try {
            val editor = prefs.edit()
            entries.forEach { (key, value) -> editor.putString(key, value) }
            editor.commit()
        } catch (e: Exception) {
            Log.e("QuestionnaireStorage", "SharedPreferences commit failed: ${e.javaClass.simpleName}")
            false
        }
    }
}

internal sealed class QuestionnaireSaveResult {
    data object Saved : QuestionnaireSaveResult()
    data class AlreadySubmitted(val existingAnswers: List<Int>) : QuestionnaireSaveResult()
    data class InvalidInput(val reason: String) : QuestionnaireSaveResult()
    data class Failed(val reason: String) : QuestionnaireSaveResult()
}

internal data class QuestionnaireDashboardState(
    val answers: List<Int>,
    val submitted: Boolean,
    val uploadStatus: String,
    val uploadMessage: String
)

internal object QuestionnaireStorage {
    internal const val PREFS = "digital_wellbeing_prefs"
    internal const val KEY_ANSWERS = "daily_answers"
    internal const val KEY_DATE = "submission_date"
    internal const val KEY_PARTICIPANT_ID = "submission_participant_id"
    internal const val KEY_UPLOAD_STATUS = "daily_upload_status"
    internal const val KEY_UPLOAD_MESSAGE = "daily_upload_message"
    internal const val KEY_UPLOAD_DATE = "daily_upload_date"
    internal const val KEY_UPLOAD_PARTICIPANT_ID = "daily_upload_participant_id"

    const val QUESTION_COUNT = 9
    private val lock = Any()

    internal fun currentLocalDate(): String = LocalDate.now(ZoneId.systemDefault()).toString()

    internal fun isValidAnswers(answers: List<Int>): Boolean {
        return answers.size == QUESTION_COUNT && answers.all { it in 1..5 }
    }

    internal fun encodeAnswers(answers: List<Int>): String {
        return "[${answers.joinToString(",")}]"
    }

    internal fun decodeAnswers(raw: String?): List<Int>? {
        if (raw.isNullOrBlank()) return null
        val trimmed = raw.trim()
        if (!trimmed.startsWith("[") || !trimmed.endsWith("]")) return null
        val inner = trimmed.substring(1, trimmed.length - 1).trim()
        if (inner.isEmpty()) return null
        val parsed = inner.split(",").map { token -> token.trim().toIntOrNull() ?: return null }
        return parsed.takeIf { isValidAnswers(it) }
    }

    fun saveSubmission(
        context: Context,
        participantId: String,
        answers: List<Int>,
        today: String = currentLocalDate()
    ): QuestionnaireSaveResult {
        return saveSubmission(
            store = SharedPreferencesQuestionnaireStore(context),
            participantId = participantId,
            answers = answers,
            today = today
        )
    }

    internal fun saveSubmission(
        store: QuestionnairePrefsStore,
        participantId: String,
        answers: List<Int>,
        today: String = currentLocalDate()
    ): QuestionnaireSaveResult {
        val cleanParticipantId = participantId.trim()
        if (cleanParticipantId.isEmpty()) {
            return QuestionnaireSaveResult.InvalidInput("Participant identity is unavailable.")
        }
        val snapshot = answers.toList()
        if (!isValidAnswers(snapshot)) {
            return QuestionnaireSaveResult.InvalidInput("Please answer all nine questions before submitting.")
        }

        synchronized(lock) {
            val existing = loadToday(store, cleanParticipantId, today)
            if (existing != null) {
                return QuestionnaireSaveResult.AlreadySubmitted(existing)
            }

            val committed = try {
                store.writeAndCommit(
                    mapOf(
                        KEY_ANSWERS to encodeAnswers(snapshot),
                        KEY_DATE to today,
                        KEY_PARTICIPANT_ID to cleanParticipantId
                    )
                )
            } catch (_: Exception) {
                false
            }

            if (!committed) {
                return QuestionnaireSaveResult.Failed(
                    "Unable to save check-in responses locally. Please try again."
                )
            }

            val verified = loadToday(store, cleanParticipantId, today)
            return if (verified == snapshot) {
                QuestionnaireSaveResult.Saved
            } else {
                QuestionnaireSaveResult.Failed(
                    "Saved check-in verification failed. Please try submitting again."
                )
            }
        }
    }

    fun loadToday(
        context: Context,
        participantId: String,
        today: String = currentLocalDate()
    ): List<Int>? {
        return loadToday(SharedPreferencesQuestionnaireStore(context), participantId, today)
    }

    internal fun loadToday(
        store: QuestionnairePrefsStore,
        participantId: String,
        today: String = currentLocalDate()
    ): List<Int>? {
        val cleanParticipantId = participantId.trim()
        if (cleanParticipantId.isEmpty()) return null
        if (store.getString(KEY_PARTICIPANT_ID) != cleanParticipantId) return null
        if (store.getString(KEY_DATE) != today) return null
        return decodeAnswers(store.getString(KEY_ANSWERS))
    }

    fun saveUploadStatus(
        context: Context,
        participantId: String,
        status: String,
        message: String,
        today: String = currentLocalDate()
    ): Boolean {
        return saveUploadStatus(
            store = SharedPreferencesQuestionnaireStore(context),
            participantId = participantId,
            status = status,
            message = message,
            today = today
        )
    }

    internal fun saveUploadStatus(
        store: QuestionnairePrefsStore,
        participantId: String,
        status: String,
        message: String,
        today: String = currentLocalDate()
    ): Boolean {
        val cleanParticipantId = participantId.trim()
        if (cleanParticipantId.isEmpty()) return false
        synchronized(lock) {
            return try {
                store.writeAndCommit(
                    mapOf(
                        KEY_UPLOAD_STATUS to status,
                        KEY_UPLOAD_MESSAGE to message,
                        KEY_UPLOAD_DATE to today,
                        KEY_UPLOAD_PARTICIPANT_ID to cleanParticipantId
                    )
                )
            } catch (_: Exception) {
                false
            }
        }
    }

    fun loadUploadStatus(
        context: Context,
        participantId: String,
        today: String = currentLocalDate()
    ): Pair<String, String> {
        return loadUploadStatus(SharedPreferencesQuestionnaireStore(context), participantId, today)
    }

    internal fun loadUploadStatus(
        store: QuestionnairePrefsStore,
        participantId: String,
        today: String = currentLocalDate()
    ): Pair<String, String> {
        val cleanParticipantId = participantId.trim()
        if (cleanParticipantId.isEmpty()) return Pair("IDLE", "")
        if (store.getString(KEY_UPLOAD_PARTICIPANT_ID) != cleanParticipantId ||
            store.getString(KEY_UPLOAD_DATE) != today
        ) {
            return Pair("IDLE", "")
        }

        val status = store.getString(KEY_UPLOAD_STATUS) ?: "IDLE"
        val message = store.getString(KEY_UPLOAD_MESSAGE) ?: ""
        return Pair(status, message)
    }

    internal fun restoreDashboardState(
        store: QuestionnairePrefsStore,
        participantId: String?,
        today: String = currentLocalDate()
    ): QuestionnaireDashboardState {
        val emptyAnswers = List(QUESTION_COUNT) { 0 }
        if (participantId.isNullOrBlank()) {
            return QuestionnaireDashboardState(emptyAnswers, false, "IDLE", "")
        }
        val saved = loadToday(store, participantId, today)
        val statusPair = loadUploadStatus(store, participantId, today)
        return QuestionnaireDashboardState(
            answers = saved ?: emptyAnswers,
            submitted = saved != null,
            uploadStatus = statusPair.first,
            uploadMessage = statusPair.second
        )
    }

    internal fun submitAndPersist(
        store: QuestionnairePrefsStore,
        participantId: String?,
        answers: List<Int>,
        alreadySubmitted: Boolean,
        today: String = currentLocalDate(),
        onTriggerUpload: (List<Int>) -> Unit = {}
    ): QuestionnaireSaveResult {
        if (alreadySubmitted) {
            val existing = participantId?.let { loadToday(store, it, today) } ?: answers
            return QuestionnaireSaveResult.AlreadySubmitted(existing)
        }
        val cleanId = participantId?.trim().orEmpty()
        if (cleanId.isEmpty()) {
            return QuestionnaireSaveResult.InvalidInput("Participant identity is unavailable.")
        }
        val result = saveSubmission(store, cleanId, answers, today)
        if (result is QuestionnaireSaveResult.Saved) {
            onTriggerUpload(answers.toList())
        }
        return result
    }

    internal fun canRetryUpload(state: QuestionnaireDashboardState, isUploading: Boolean): Boolean {
        return state.submitted && state.uploadStatus != "SYNCED" && !isUploading &&
            isValidAnswers(state.answers)
    }
}

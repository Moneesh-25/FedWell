package com.moneesh.digitalwellbeing

import android.content.Context
import android.os.Handler
import android.util.Log
import org.json.JSONObject
import java.math.BigDecimal
import java.math.RoundingMode
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors

object SupabaseUploader {

    private const val TAG = "SupabaseUploader"

    private const val FUNCTION_URL =
        "https://hcqbyyjyviphxhijhtwd.supabase.co/functions/v1/upload-records"

    private val executor = Executors.newSingleThreadExecutor()

    internal fun validateQuestionnaireAnswers(answers: List<Int>) {
        require(answers.size == 9 && answers.all { it in 1..5 }) {
            "Please complete all nine questions first."
        }
    }

    internal fun calculateCategoryScore(answers: List<Int>, startIndex: Int): Double {
        validateQuestionnaireAnswers(answers)
        require(startIndex in 0..6) {
            "Invalid questionnaire subscale start index: $startIndex"
        }
        val slice = answers.subList(startIndex, startIndex + 3)
        val sum = BigDecimal.valueOf(slice.sum().toLong())
        return sum.divide(BigDecimal.valueOf(3L), 4, RoundingMode.HALF_UP).toDouble()
    }

    internal fun buildUploadPayloadJson(
        localDate: String,
        timezoneId: String,
        answers: List<Int>,
        effectiveScreenMinutes: Long,
        appUsage: Map<String, Int>,
        features: BehaviouralFeatures?
    ): String {
        validateQuestionnaireAnswers(answers)
        require(effectiveScreenMinutes in 0L..1440L) {
            "Screen-time data is unavailable or invalid."
        }

        val habitualScore = calculateCategoryScore(answers, 0)
        val overuseScore = calculateCategoryScore(answers, 3)
        val fomoScore = calculateCategoryScore(answers, 6)

        return buildString {
            append("{\"records\":[{")
            append("\"record_key\":")
            appendJsonString("daily-$localDate")
            append(",\"local_date\":")
            appendJsonString(localDate)
            append(",\"timezone\":")
            appendJsonString(timezoneId)
            append(",\"total_screen_minutes\":")
            append(effectiveScreenMinutes.toInt())
            append(",\"app_usage\":{")
            var firstApp = true
            appUsage.forEach { (pkg, minutes) ->
                if (!firstApp) append(',')
                firstApp = false
                appendJsonString(pkg)
                append(':')
                append(minutes)
            }
            append('}')
            append(",\"habitual_checking_score\":")
            append(habitualScore)
            append(",\"perceived_overuse_score\":")
            append(overuseScore)
            append(",\"state_fomo_score\":")
            append(fomoScore)
            append(",\"intervention_type\":null")
            append(",\"intervention_followed\":null")

            if (features != null) {
                append(",\"unlock_count\":")
                append(features.unlockCount)
                append(",\"app_open_count\":")
                append(features.appOpenCount)
                append(",\"app_switch_count\":")
                append(features.appSwitchCount)
                append(",\"unique_apps_used\":")
                append(features.uniqueAppsUsed)
                append(",\"session_count\":")
                append(features.sessionCount)
                append(",\"average_session_seconds\":")
                append(finiteOrZero(features.averageSessionSeconds))
                append(",\"longest_session_seconds\":")
                append(features.longestSessionSeconds)
                append(",\"short_session_count\":")
                append(features.shortSessionCount)
                append(",\"average_session_gap_seconds\":")
                append(finiteOrZero(features.averageSessionGapSeconds))
                append(",\"night_usage_minutes\":")
                append(features.nightUsageMinutes)
            }
            append("}]}")
        }
    }

    private fun finiteOrZero(value: Double): Double = if (value.isFinite()) value else 0.0

    private fun StringBuilder.appendJsonString(value: String) {
        append('"')
        for (ch in value) {
            when (ch) {
                '\\' -> append("\\\\")
                '"' -> append("\\\"")
                '\b' -> append("\\b")
                '\u000C' -> append("\\f")
                '\n' -> append("\\n")
                '\r' -> append("\\r")
                '\t' -> append("\\t")
                else -> {
                    if (ch.code < 0x20) {
                        append("\\u")
                        append(ch.code.toString(16).padStart(4, '0'))
                    } else {
                        append(ch)
                    }
                }
            }
        }
        append('"')
    }

    fun uploadToday(
        context: Context,
        answers: List<Int>,
        screenMinutes: Long,
        appUsage: Map<String, Int> = emptyMap(),
        features: BehaviouralFeatures? = null,
        callback: (Boolean, String) -> Unit
    ) {
        val appContext = context.applicationContext
        val deviceToken = when (val credentialState = SecureCredentialStorage.loadCredentials(appContext)) {
            is CredentialLoadResult.Registered -> credentialState.credentials.deviceToken
            is CredentialLoadResult.Unregistered -> {
                callback(false, "Device is not registered. Complete participant registration first.")
                return
            }
            is CredentialLoadResult.Corrupted -> {
                callback(false, credentialState.reason)
                return
            }
        }

        if (deviceToken.length !in 32..256) {
            callback(false, "Participant device token is invalid. Please contact the study administrator.")
            return
        }

        if (answers.size != 9 || answers.any { it !in 1..5 }) {
            callback(false, "Please complete all nine questions first.")
            return
        }

        val effectiveScreenMinutes =
            features?.totalScreenMinutes ?: screenMinutes

        val effectiveAppUsage =
            features?.appUsageMinutes ?: appUsage

        if (effectiveScreenMinutes !in 0L..1440L) {
            callback(false, "Screen-time data is unavailable or invalid.")
            return
        }

        val zone = ZoneId.systemDefault()
        val today = LocalDate.now(zone).toString()
        val savedAnswers = answers.toList()
        val savedAppUsage = effectiveAppUsage.toMap()

        executor.execute {

            var connection: HttpURLConnection? = null

            try {
                val payloadJson = buildUploadPayloadJson(
                    localDate = today,
                    timezoneId = zone.id,
                    answers = savedAnswers,
                    effectiveScreenMinutes = effectiveScreenMinutes,
                    appUsage = savedAppUsage,
                    features = features
                )

                connection =
                    (URL(FUNCTION_URL).openConnection()
                            as HttpURLConnection).apply {

                        requestMethod = "POST"
                        connectTimeout = 15000
                        readTimeout = 15000
                        doOutput = true

                        setRequestProperty(
                            "Content-Type",
                            "application/json"
                        )

                        setRequestProperty(
                            "x-device-token",
                            deviceToken
                        )
                    }

                connection.outputStream.use { output ->
                    output.write(payloadJson.toByteArray(Charsets.UTF_8))
                }

                val status = connection.responseCode

                val responseStream =
                    if (status in 200..299) {
                        connection.inputStream
                    } else {
                        connection.errorStream
                    }

                val responseBody =
                    responseStream?.bufferedReader()?.use {
                        it.readText()
                    }.orEmpty()

                val jsonResponse = try {
                    JSONObject(responseBody)
                } catch (_: Exception) {
                    JSONObject()
                }

                val success =
                    status in 200..299 &&
                            jsonResponse.optBoolean("ok", false) &&
                            jsonResponse.optInt("accepted", 0) == 1

                val serverError =
                    jsonResponse.optString("error", "").ifBlank {
                        jsonResponse.optString("message", "")
                    }

                val message = when {

                    success ->
                        "Upload successful."

                    serverError.isNotBlank() ->
                        "Upload failed (HTTP $status): $serverError"

                    else ->
                        "Upload failed (HTTP $status)."
                }

                Log.d(
                    TAG,
                    "Upload finished: status=$status, " +
                            "success=$success, " +
                            "featuresIncluded=${features != null}"
                )

                Handler(appContext.mainLooper).post {
                    callback(success, message)
                }

            } catch (e: UnknownHostException) {

                Log.e(TAG, "Supabase host unreachable")

                Handler(appContext.mainLooper).post {
                    callback(
                        false,
                        "Upload failed: Supabase host unreachable."
                    )
                }

            } catch (e: SocketTimeoutException) {

                Log.e(TAG, "Connection timed out")

                Handler(appContext.mainLooper).post {
                    callback(
                        false,
                        "Upload timed out. Check internet connection."
                    )
                }

            } catch (e: Exception) {

                Log.e(
                    TAG,
                    "Upload exception: ${e.javaClass.simpleName}"
                )

                Handler(appContext.mainLooper).post {
                    callback(
                        false,
                        "Upload failed. Local answers retained."
                    )
                }

            } finally {
                connection?.disconnect()
            }
        }
    }
}

package com.moneesh.digitalwellbeing

import android.content.Context
import android.os.Handler
import android.util.Log
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.time.LocalDate
import java.time.ZoneId
import java.util.concurrent.Executors
import kotlin.math.roundToInt

object SupabaseUploader {

    private const val TAG = "SupabaseUploader"

    private const val FUNCTION_URL =
        "https://hcqbyyjyviphxhijhtwd.supabase.co/functions/v1/upload-records"

    private val executor = Executors.newSingleThreadExecutor()

    fun uploadToday(
        context: Context,
        answers: List<Int>,
        screenMinutes: Long,
        appUsage: Map<String, Int> = emptyMap(),
        features: BehaviouralFeatures? = null,
        callback: (Boolean, String) -> Unit
    ) {
        val deviceToken = when (val credentialState = SecureCredentialStorage.loadCredentials(context)) {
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

        executor.execute {

            var connection: HttpURLConnection? = null

            try {

                fun categoryScore(startIndex: Int): Int {
                    return savedAnswers
                        .subList(startIndex, startIndex + 3)
                        .average()
                        .roundToInt()
                        .coerceIn(1, 5)
                }

                val appUsageJson = JSONObject()

                effectiveAppUsage.forEach { (pkg, minutes) ->
                    appUsageJson.put(pkg, minutes)
                }

                val record = JSONObject().apply {

                    // Existing daily record fields
                    put("record_key", "daily-$today")
                    put("local_date", today)
                    put("timezone", zone.id)

                    put(
                        "total_screen_minutes",
                        effectiveScreenMinutes.toInt()
                    )

                    put("app_usage", appUsageJson)

                    // Questionnaire scores
                    put(
                        "habitual_checking_score",
                        categoryScore(0)
                    )

                    put(
                        "perceived_overuse_score",
                        categoryScore(3)
                    )

                    put(
                        "state_fomo_score",
                        categoryScore(6)
                    )

                    put("intervention_type", JSONObject.NULL)
                    put("intervention_followed", JSONObject.NULL)

                    // New behavioural and session features
                    if (features != null) {

                        put("unlock_count", features.unlockCount)

                        put("app_open_count", features.appOpenCount)

                        put("app_switch_count", features.appSwitchCount)

                        put("unique_apps_used", features.uniqueAppsUsed)

                        put("session_count", features.sessionCount)

                        put(
                            "average_session_seconds",
                            features.averageSessionSeconds
                        )

                        put(
                            "longest_session_seconds",
                            features.longestSessionSeconds
                        )

                        put(
                            "short_session_count",
                            features.shortSessionCount
                        )

                        put(
                            "average_session_gap_seconds",
                            features.averageSessionGapSeconds
                        )

                        put(
                            "night_usage_minutes",
                            features.nightUsageMinutes
                        )
                    }
                }

                val payload = JSONObject().apply {
                    put("records", JSONArray().put(record))
                }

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
                    output.write(
                        payload.toString()
                            .toByteArray(Charsets.UTF_8)
                    )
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

                Handler(context.mainLooper).post {
                    callback(success, message)
                }

            } catch (e: UnknownHostException) {

                Log.e(TAG, "Supabase host unreachable")

                Handler(context.mainLooper).post {
                    callback(
                        false,
                        "Upload failed: Supabase host unreachable."
                    )
                }

            } catch (e: SocketTimeoutException) {

                Log.e(TAG, "Connection timed out")

                Handler(context.mainLooper).post {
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

                Handler(context.mainLooper).post {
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
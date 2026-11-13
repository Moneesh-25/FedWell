package com.moneesh.digitalwellbeing

import android.content.Context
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
        deviceToken: String,
        answers: List<Int>,
        screenMinutes: Long,
        appUsage: Map<String, Int> = emptyMap(),
        callback: (Boolean, String) -> Unit
    ) {
        if (deviceToken.length < 32 || deviceToken.length > 256) {
            callback(false, "Device token is not configured correctly.")
            return
        }

        if (answers.size != 9 || answers.any { it !in 1..5 }) {
            callback(false, "Please complete all nine questions first.")
            return
        }

        if (screenMinutes !in 0L..1440L) {
            callback(false, "Screen-time data is unavailable or invalid.")
            return
        }

        executor.execute {
            var connection: HttpURLConnection? = null

            try {
                val zone = ZoneId.systemDefault()
                val today = LocalDate.now(zone).toString()

                fun categoryScore(startIndex: Int): Int {
                    return answers.subList(startIndex, startIndex + 3)
                        .average()
                        .roundToInt()
                        .coerceIn(1, 5)
                }

                val appUsageJson = JSONObject()
                appUsage.forEach { (pkg, minutes) ->
                    appUsageJson.put(pkg, minutes)
                }

                val record = JSONObject().apply {
                    put("record_key", "daily-$today")
                    put("local_date", today)
                    put("timezone", zone.id)
                    put("total_screen_minutes", screenMinutes.toInt())
                    put("app_usage", appUsageJson)
                    put("habitual_checking_score", categoryScore(0))
                    put("perceived_overuse_score", categoryScore(3))
                    put("state_fomo_score", categoryScore(6))
                    put("intervention_type", JSONObject.NULL)
                    put("intervention_followed", JSONObject.NULL)
                }

                val payload = JSONObject().apply {
                    put("records", JSONArray().put(record))
                }

                connection = (URL(FUNCTION_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
                    setRequestProperty("x-device-token", deviceToken)
                }

                connection.outputStream.use { output ->
                    output.write(payload.toString().toByteArray(Charsets.UTF_8))
                }

                val status = connection.responseCode
                val responseStream = if (status in 200..299) {
                    connection.inputStream
                } else {
                    connection.errorStream
                }

                val responseBody = responseStream?.bufferedReader()?.use {
                    it.readText()
                }.orEmpty()

                val jsonResponse = try {
                    JSONObject(responseBody)
                } catch (_: Exception) {
                    JSONObject()
                }

                val success = status in 200..299 &&
                        jsonResponse.optBoolean("ok", false) &&
                        jsonResponse.optInt("accepted", 0) == 1

                val serverError = jsonResponse.optString("error", "").ifBlank {
                    jsonResponse.optString("message", "")
                }

                val message = when {
                    success -> "Upload successful."
                    serverError.isNotBlank() -> "Upload failed (HTTP $status): $serverError"
                    else -> "Upload failed (HTTP $status). Check configuration and connection."
                }

                Log.d(TAG, "Upload finished: status=$status, success=$success, detail=$serverError")

                android.os.Handler(context.mainLooper).post {
                    callback(success, message)
                }
            } catch (e: UnknownHostException) {
                Log.e(TAG, "Cannot resolve Supabase host: ${e.message}")
                android.os.Handler(context.mainLooper).post {
                    callback(
                        false,
                        "Upload failed: Supabase host unreachable. Project may be paused."
                    )
                }
            } catch (e: SocketTimeoutException) {
                Log.e(TAG, "Connection timed out: ${e.message}")
                android.os.Handler(context.mainLooper).post {
                    callback(false, "Upload timed out. Check internet connection.")
                }
            } catch (e: Exception) {
                Log.e(TAG, "Upload exception: ${e.javaClass.simpleName} - ${e.message}")
                android.os.Handler(context.mainLooper).post {
                    callback(
                        false,
                        "Upload failed (${e.message ?: "Network error"}). Local answers retained."
                    )
                }
            } finally {
                connection?.disconnect()
            }
        }
    }
}

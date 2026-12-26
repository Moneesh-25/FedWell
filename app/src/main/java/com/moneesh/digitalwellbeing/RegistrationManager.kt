package com.moneesh.digitalwellbeing

import android.content.Context
import android.os.Handler
import android.util.Log
import org.json.JSONObject
import java.net.ConnectException
import java.net.HttpURLConnection
import java.net.SocketTimeoutException
import java.net.URL
import java.net.UnknownHostException
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

sealed class RegistrationResult {
    data class Success(val credentials: ParticipantCredentials) : RegistrationResult()
    data class Failure(
        val message: String,
        val isAmbiguous: Boolean = false
    ) : RegistrationResult()
}

internal sealed class ParsedRegistrationResponse {
    data class Valid(val credentials: ParticipantCredentials) : ParsedRegistrationResponse()
    data class Rejected(val message: String) : ParsedRegistrationResponse()
    data class Ambiguous(val message: String) : ParsedRegistrationResponse()
}

/**
 * Handles one-time participant enrollment using single-use 64-character
 * hexadecimal invitation codes against the Supabase registration Edge Function.
 */
object RegistrationManager {

    private const val TAG = "RegistrationManager"
    private const val REGISTER_URL =
        "https://hcqbyyjyviphxhijhtwd.supabase.co/functions/v1/register-participant"

    private val INVITE_CODE_REGEX = Regex("^[0-9a-f]{64}$")
    private val DEVICE_TOKEN_REGEX = Regex("^[0-9a-fA-F]{64}$")

    private val executor = Executors.newSingleThreadExecutor()
    private val registrationInFlight = AtomicBoolean(false)

    fun normalizeInviteCode(rawCode: String): String = rawCode.trim().lowercase(Locale.ROOT)

    fun isValidInviteCode(rawCode: String): Boolean {
        val normalized = normalizeInviteCode(rawCode)
        return INVITE_CODE_REGEX.matches(normalized)
    }

    fun isRegistrationInProgress(): Boolean = registrationInFlight.get()

    fun registerDevice(
        context: Context,
        rawInviteCode: String,
        callback: (RegistrationResult) -> Unit
    ) {
        val inviteCode = normalizeInviteCode(rawInviteCode)
        if (!INVITE_CODE_REGEX.matches(inviteCode)) {
            callback(
                RegistrationResult.Failure(
                    message = "Enter a valid 64-character hexadecimal invitation code.",
                    isAmbiguous = false
                )
            )
            return
        }

        if (!registrationInFlight.compareAndSet(false, true)) {
            callback(
                RegistrationResult.Failure(
                    message = "Registration is already in progress. Please wait.",
                    isAmbiguous = false
                )
            )
            return
        }

        val appContext = context.applicationContext
        val mainHandler = Handler(appContext.mainLooper)

        executor.execute {
            var connection: HttpURLConnection? = null
            var result: RegistrationResult = RegistrationResult.Failure(
                message = "Registration could not be verified. Please contact the study administrator.",
                isAmbiguous = true
            )

            try {
                // Prevent silent identity replacement before hitting the single-use endpoint.
                when (val existing = SecureCredentialStorage.loadCredentials(appContext)) {
                    is CredentialLoadResult.Registered -> {
                        result = RegistrationResult.Failure(
                            message = "This device is already registered as ${existing.credentials.participantCode}.",
                            isAmbiguous = false
                        )
                        return@execute
                    }
                    is CredentialLoadResult.Corrupted -> {
                        result = RegistrationResult.Failure(
                            message = existing.reason,
                            isAmbiguous = true
                        )
                        return@execute
                    }
                    is CredentialLoadResult.Unregistered -> Unit
                }

                val payload = JSONObject().apply {
                    put("invite_code", inviteCode)
                }

                connection = (URL(REGISTER_URL).openConnection() as HttpURLConnection).apply {
                    requestMethod = "POST"
                    connectTimeout = 15000
                    readTimeout = 15000
                    doOutput = true
                    setRequestProperty("Content-Type", "application/json")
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

                Log.d(TAG, "Registration HTTP completed: status=$status")

                when (val parsed = parseRegistrationResponse(status, responseBody)) {
                    is ParsedRegistrationResponse.Valid -> {
                        when (val saveResult = SecureCredentialStorage.saveCredentials(appContext, parsed.credentials)) {
                            is CredentialSaveResult.Saved -> {
                                result = RegistrationResult.Success(parsed.credentials)
                            }
                            is CredentialSaveResult.AlreadyRegistered -> {
                                result = RegistrationResult.Failure(
                                    message = "A participant identity already exists on this device. Please contact the study administrator.",
                                    isAmbiguous = true
                                )
                            }
                            is CredentialSaveResult.Failed -> {
                                // Server likely consumed the single-use invitation, so do not allow blind retry.
                                result = RegistrationResult.Failure(
                                    message = "${saveResult.reason} Because invitations are single-use, please contact the study administrator.",
                                    isAmbiguous = true
                                )
                            }
                        }
                    }
                    is ParsedRegistrationResponse.Rejected -> {
                        result = RegistrationResult.Failure(
                            message = parsed.message,
                            isAmbiguous = false
                        )
                    }
                    is ParsedRegistrationResponse.Ambiguous -> {
                        result = RegistrationResult.Failure(
                            message = parsed.message,
                            isAmbiguous = true
                        )
                    }
                }
            } catch (e: UnknownHostException) {
                Log.e(TAG, "Registration DNS/host error: ${e.javaClass.simpleName}")
                result = RegistrationResult.Failure(
                    message = "No internet connection or server unreachable. Check your connection and try again.",
                    isAmbiguous = false
                )
            } catch (e: ConnectException) {
                Log.e(TAG, "Registration connection error: ${e.javaClass.simpleName}")
                result = RegistrationResult.Failure(
                    message = "Unable to connect to the registration server. Check your internet connection and try again.",
                    isAmbiguous = false
                )
            } catch (e: SocketTimeoutException) {
                Log.e(TAG, "Registration timeout: ${e.javaClass.simpleName}")
                result = RegistrationResult.Failure(
                    message = "The registration request timed out before a response was received. Because invitations are single-use, please contact the study administrator before trying another code.",
                    isAmbiguous = true
                )
            } catch (e: Exception) {
                Log.e(TAG, "Registration failed: ${e.javaClass.simpleName}")
                result = RegistrationResult.Failure(
                    message = "Registration could not be confirmed due to a network or device error. Because invitations are single-use, please contact the study administrator.",
                    isAmbiguous = true
                )
            } finally {
                connection?.disconnect()
                registrationInFlight.set(false)
                mainHandler.post {
                    callback(result)
                }
            }
        }
    }

    internal fun parseRegistrationResponse(
        statusCode: Int,
        responseBody: String
    ): ParsedRegistrationResponse {
        val json = try {
            if (responseBody.isBlank()) null else JSONObject(responseBody)
        } catch (_: Exception) {
            null
        }

        if (statusCode in 200..299 && json == null) {
            return ParsedRegistrationResponse.Ambiguous(
                "Received an invalid response after registration. Because invitations are single-use, please contact the study administrator."
            )
        }

        return try {
            val ok = if (json != null && json.has("ok")) json.optBoolean("ok", false) else null
            val participantId = json?.optString("participant_id", "")?.trim().orEmpty()
            val participantCode = json?.optString("participant_code", "")?.trim().orEmpty()
            val deviceToken = json?.optString("device_token", "")?.trim().orEmpty()
            val serverError = json?.optString("error", "")?.trim().orEmpty()
                .ifBlank { json?.optString("message", "")?.trim().orEmpty() }

            evaluateRegistrationPayload(
                statusCode = statusCode,
                ok = ok,
                participantId = participantId,
                participantCode = participantCode,
                deviceToken = deviceToken,
                serverError = serverError
            )
        } catch (_: Exception) {
            if (statusCode in 200..299 || statusCode == 408 || statusCode >= 500) {
                ParsedRegistrationResponse.Ambiguous(
                    "Received an unreadable server response. Because invitations are single-use, please contact the study administrator."
                )
            } else {
                ParsedRegistrationResponse.Rejected(
                    "Invitation could not be accepted (HTTP $statusCode). Please verify the code or contact the study administrator."
                )
            }
        }
    }

    internal fun evaluateRegistrationPayload(
        statusCode: Int,
        ok: Boolean?,
        participantId: String,
        participantCode: String,
        deviceToken: String,
        serverError: String
    ): ParsedRegistrationResponse {
        if (statusCode in 200..299) {
            if (ok != true) {
                return if (serverError.isNotBlank()) {
                    ParsedRegistrationResponse.Rejected(serverError)
                } else {
                    ParsedRegistrationResponse.Ambiguous(
                        "Registration confirmation was incomplete. Please contact the study administrator."
                    )
                }
            }

            val trimmedId = participantId.trim()
            val trimmedCode = participantCode.trim()
            val trimmedToken = deviceToken.trim()

            if (!isValidUuid(trimmedId) ||
                trimmedCode.isBlank() ||
                trimmedCode.length > 64 ||
                !DEVICE_TOKEN_REGEX.matches(trimmedToken)
            ) {
                return ParsedRegistrationResponse.Ambiguous(
                    "Server response had invalid or incomplete credential fields. Because invitations are single-use, please contact the study administrator."
                )
            }

            return ParsedRegistrationResponse.Valid(
                ParticipantCredentials(
                    participantId = trimmedId,
                    participantCode = trimmedCode,
                    deviceToken = trimmedToken
                )
            )
        }

        if (statusCode in 400..499 && statusCode != 408) {
            val friendlyMessage = if (serverError.isNotBlank()) {
                "$serverError If you already attempted registration or the app restarted mid-registration, contact the study administrator."
            } else {
                "Invitation could not be accepted (HTTP $statusCode). Please verify the code or contact the study administrator."
            }
            return ParsedRegistrationResponse.Rejected(friendlyMessage)
        }

        return ParsedRegistrationResponse.Ambiguous(
            "Server error (HTTP $statusCode) occurred during registration. Because invitations are single-use, please contact the study administrator."
        )
    }

    private fun isValidUuid(value: String): Boolean {
        if (value.isBlank()) return false
        return try {
            UUID.fromString(value)
            true
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}

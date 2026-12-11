package com.moneesh.digitalwellbeing

import android.content.Context
import android.security.keystore.KeyGenParameterSpec
import android.security.keystore.KeyProperties
import android.util.Base64
import android.util.Log
import org.json.JSONObject
import java.security.KeyStore
import java.util.UUID
import javax.crypto.Cipher
import javax.crypto.KeyGenerator
import javax.crypto.SecretKey
import javax.crypto.spec.GCMParameterSpec

data class ParticipantCredentials(
    val participantId: String,
    val participantCode: String,
    val deviceToken: String
)

sealed class CredentialLoadResult {
    data class Registered(val credentials: ParticipantCredentials) : CredentialLoadResult()
    data object Unregistered : CredentialLoadResult()
    data class Corrupted(val reason: String) : CredentialLoadResult()
}

sealed class CredentialSaveResult {
    data object Saved : CredentialSaveResult()
    data object AlreadyRegistered : CredentialSaveResult()
    data class Failed(val reason: String) : CredentialSaveResult()
}

/**
 * Stores participant credentials encrypted at rest using an Android Keystore
 * AES-256-GCM key with unique randomized IVs per encryption operation.
 */
object SecureCredentialStorage {

    private const val TAG = "SecureCredentialStorage"
    private const val ANDROID_KEYSTORE = "AndroidKeyStore"
    private const val KEY_ALIAS = "fedwell_participant_credentials_key_v1"
    private const val TRANSFORMATION = "AES/GCM/NoPadding"
    private const val GCM_TAG_LENGTH_BITS = 128

    internal const val PREFS_NAME = "fedwell_secure_credentials"
    private const val KEY_ENCRYPTED_PAYLOAD = "encrypted_payload_v1"
    private const val KEY_HAS_CREDENTIALS = "has_credentials_v1"

    private val DEVICE_TOKEN_REGEX = Regex("^[0-9a-fA-F]{32,256}$")
    private val lock = Any()

    fun isRegistered(context: Context): Boolean {
        return loadCredentials(context) is CredentialLoadResult.Registered
    }

    fun loadCredentials(context: Context): CredentialLoadResult {
        synchronized(lock) {
            val prefs = try {
                context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
            } catch (e: Exception) {
                Log.e(TAG, "Failed to open credential preferences: ${e.javaClass.simpleName}")
                return CredentialLoadResult.Corrupted(
                    "Unable to access secure credential storage. Please contact the study administrator."
                )
            }

            val hasCredentials = prefs.getBoolean(KEY_HAS_CREDENTIALS, false)
            val encodedPayload = prefs.getString(KEY_ENCRYPTED_PAYLOAD, null)

            if (!hasCredentials && encodedPayload.isNullOrBlank()) {
                return CredentialLoadResult.Unregistered
            }

            if (encodedPayload.isNullOrBlank()) {
                Log.e(TAG, "Credential marker set without encrypted payload")
                return CredentialLoadResult.Corrupted(
                    "Stored participant credentials are missing or damaged. Please contact the study administrator."
                )
            }

            return try {
                val decryptedJson = decrypt(encodedPayload)
                val credentials = decodeCredentialsPayload(decryptedJson)
                if (credentials != null) {
                    CredentialLoadResult.Registered(credentials)
                } else {
                    Log.e(TAG, "Decrypted credential payload failed validation")
                    CredentialLoadResult.Corrupted(
                        "Stored participant credentials are invalid. Please contact the study administrator."
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Credential decryption failed: ${e.javaClass.simpleName}")
                CredentialLoadResult.Corrupted(
                    "Stored participant credentials could not be decrypted. Please contact the study administrator."
                )
            }
        }
    }

    fun saveCredentials(
        context: Context,
        credentials: ParticipantCredentials
    ): CredentialSaveResult {
        synchronized(lock) {
            if (!isValidCredentials(credentials)) {
                return CredentialSaveResult.Failed(
                    "Invalid participant credentials received from server."
                )
            }

            when (val existing = loadCredentials(context)) {
                is CredentialLoadResult.Registered -> {
                    return if (existing.credentials == credentials) {
                        CredentialSaveResult.Saved
                    } else {
                        Log.w(TAG, "Refused attempt to overwrite existing participant identity")
                        CredentialSaveResult.AlreadyRegistered
                    }
                }
                is CredentialLoadResult.Corrupted -> {
                    Log.w(TAG, "Refused save while existing credential state is corrupted")
                    return CredentialSaveResult.Failed(existing.reason)
                }
                is CredentialLoadResult.Unregistered -> Unit
            }

            return try {
                val plaintext = encodeCredentialsPayload(credentials)
                val encryptedPayload = encrypt(plaintext)

                val prefs = context.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)
                val committed = prefs.edit()
                    .putString(KEY_ENCRYPTED_PAYLOAD, encryptedPayload)
                    .putBoolean(KEY_HAS_CREDENTIALS, true)
                    .commit()

                if (committed) {
                    CredentialSaveResult.Saved
                } else {
                    Log.e(TAG, "SharedPreferences commit returned false")
                    CredentialSaveResult.Failed(
                        "Failed to persist credentials locally. Please contact the study administrator."
                    )
                }
            } catch (e: Exception) {
                Log.e(TAG, "Credential encryption failed: ${e.javaClass.simpleName}")
                CredentialSaveResult.Failed(
                    "Failed to secure participant credentials on this device. Please contact the study administrator."
                )
            }
        }
    }

    private fun getOrCreateSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val existingEntry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
        if (existingEntry != null) {
            return existingEntry.secretKey
        }

        val keyGenerator = KeyGenerator.getInstance(
            KeyProperties.KEY_ALGORITHM_AES,
            ANDROID_KEYSTORE
        )
        val spec = KeyGenParameterSpec.Builder(
            KEY_ALIAS,
            KeyProperties.PURPOSE_ENCRYPT or KeyProperties.PURPOSE_DECRYPT
        )
            .setBlockModes(KeyProperties.BLOCK_MODE_GCM)
            .setEncryptionPaddings(KeyProperties.ENCRYPTION_PADDING_NONE)
            .setKeySize(256)
            .setRandomizedEncryptionRequired(true)
            .build()

        keyGenerator.init(spec)
        return keyGenerator.generateKey()
    }

    private fun getExistingSecretKey(): SecretKey {
        val keyStore = KeyStore.getInstance(ANDROID_KEYSTORE).apply { load(null) }
        val entry = keyStore.getEntry(KEY_ALIAS, null) as? KeyStore.SecretKeyEntry
            ?: throw IllegalStateException("Keystore key unavailable")
        return entry.secretKey
    }

    private fun encrypt(plaintext: String): String {
        val secretKey = getOrCreateSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        cipher.init(Cipher.ENCRYPT_MODE, secretKey)
        val iv = cipher.iv
        val ciphertext = cipher.doFinal(plaintext.toByteArray(Charsets.UTF_8))

        val ivBase64 = Base64.encodeToString(iv, Base64.NO_WRAP)
        val ciphertextBase64 = Base64.encodeToString(ciphertext, Base64.NO_WRAP)
        return "$ivBase64:$ciphertextBase64"
    }

    private fun decrypt(encodedPayload: String): String {
        val parts = encodedPayload.split(":")
        require(parts.size == 2) { "Invalid encrypted payload structure" }

        val iv = Base64.decode(parts[0], Base64.NO_WRAP)
        val ciphertext = Base64.decode(parts[1], Base64.NO_WRAP)
        require(iv.isNotEmpty() && ciphertext.isNotEmpty()) { "Empty cipher components" }

        val secretKey = getExistingSecretKey()
        val cipher = Cipher.getInstance(TRANSFORMATION)
        val spec = GCMParameterSpec(GCM_TAG_LENGTH_BITS, iv)
        cipher.init(Cipher.DECRYPT_MODE, secretKey, spec)
        val plaintextBytes = cipher.doFinal(ciphertext)
        return String(plaintextBytes, Charsets.UTF_8)
    }

    internal fun isValidCredentials(credentials: ParticipantCredentials): Boolean {
        return isValidUuid(credentials.participantId) &&
            credentials.participantCode.isNotBlank() &&
            credentials.participantCode.length <= 64 &&
            DEVICE_TOKEN_REGEX.matches(credentials.deviceToken)
    }

    internal fun encodeCredentialsPayload(credentials: ParticipantCredentials): String {
        return JSONObject().apply {
            put("is_registered", true)
            put("participant_id", credentials.participantId.trim())
            put("participant_code", credentials.participantCode.trim())
            put("device_token", credentials.deviceToken.trim())
        }.toString()
    }

    internal fun decodeCredentialsPayload(jsonString: String): ParticipantCredentials? {
        return try {
            val json = JSONObject(jsonString)
            if (!json.optBoolean("is_registered", false)) return null

            val participantId = json.optString("participant_id", "").trim()
            val participantCode = json.optString("participant_code", "").trim()
            val deviceToken = json.optString("device_token", "").trim()

            val credentials = ParticipantCredentials(
                participantId = participantId,
                participantCode = participantCode,
                deviceToken = deviceToken
            )
            credentials.takeIf { isValidCredentials(it) }
        } catch (_: Exception) {
            null
        }
    }

    private fun isValidUuid(value: String): Boolean {
        if (value.isBlank()) return false
        return try {
            UUID.fromString(value.trim())
            true
        } catch (_: IllegalArgumentException) {
            false
        }
    }
}

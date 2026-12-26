package com.moneesh.digitalwellbeing

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class RegistrationUnitTest {

    private val validHex64 = "a1b2c3d4e5f60718293a4b5c6d7e8f90a1b2c3d4e5f60718293a4b5c6d7e8f90"
    private val validUuid = "550e8400-e29b-41d4-a716-446655440000"

    @Test
    fun normalizeInviteCode_trimsWhitespaceAndLowercasesHex() {
        val mixedCase = "  A1b2C3d4" + "0".repeat(56) + "\n\t "
        val normalized = RegistrationManager.normalizeInviteCode(mixedCase)
        assertEquals(64, normalized.length)
        assertEquals(normalized.lowercase(), normalized)
        assertTrue(normalized.startsWith("a1b2c3d4"))
    }

    @Test
    fun isValidInviteCode_acceptsLowerUpperAndMixedCaseHexWithWhitespace() {
        assertTrue(RegistrationManager.isValidInviteCode(validHex64))
        assertTrue(RegistrationManager.isValidInviteCode(validHex64.uppercase()))
        assertTrue(RegistrationManager.isValidInviteCode("  ${validHex64.uppercase()}  "))
        val mixedCase = "A1b2C3d4E5f60718" + validHex64.substring(16)
        assertTrue(RegistrationManager.isValidInviteCode(" $mixedCase\t"))
        assertEquals(validHex64, RegistrationManager.normalizeInviteCode("  ${validHex64.uppercase()}  "))
        assertEquals(validHex64, RegistrationManager.normalizeInviteCode(" $mixedCase "))
    }

    @Test
    fun isValidInviteCode_rejectsInvalidLengthsAndCharacters() {
        assertFalse(RegistrationManager.isValidInviteCode(""))
        assertFalse(RegistrationManager.isValidInviteCode("   "))
        assertFalse(RegistrationManager.isValidInviteCode(validHex64.drop(1)))
        assertFalse(RegistrationManager.isValidInviteCode(validHex64 + "a"))
        assertFalse(RegistrationManager.isValidInviteCode("g" + validHex64.drop(1)))
        assertFalse(RegistrationManager.isValidInviteCode(validHex64.dropLast(1) + "-"))
    }

    @Test
    fun isValidCredentials_validatesUuidCodeAndToken() {
        val valid = ParticipantCredentials(
            participantId = validUuid,
            participantCode = "FW-TEST-002",
            deviceToken = validHex64
        )
        assertTrue(SecureCredentialStorage.isValidCredentials(valid))

        assertFalse(
            SecureCredentialStorage.isValidCredentials(
                valid.copy(participantId = "not-a-uuid")
            )
        )
        assertFalse(
            SecureCredentialStorage.isValidCredentials(
                valid.copy(participantCode = "   ")
            )
        )
        assertFalse(
            SecureCredentialStorage.isValidCredentials(
                valid.copy(deviceToken = "short-token")
            )
        )
        assertFalse(
            SecureCredentialStorage.isValidCredentials(
                valid.copy(deviceToken = "z".repeat(64))
            )
        )
    }

    @Test
    fun evaluateRegistrationPayload_acceptsValid201Credentials() {
        val outcome = RegistrationManager.evaluateRegistrationPayload(
            statusCode = 201,
            ok = true,
            participantId = validUuid,
            participantCode = "FW-TEST-002",
            deviceToken = validHex64,
            serverError = ""
        )
        assertTrue(outcome is ParsedRegistrationResponse.Valid)
        val creds = (outcome as ParsedRegistrationResponse.Valid).credentials
        assertEquals(validUuid, creds.participantId)
        assertEquals("FW-TEST-002", creds.participantCode)
        assertEquals(validHex64, creds.deviceToken)
    }

    @Test
    fun evaluateRegistrationPayload_rejectsInvalidFieldsOn201AsAmbiguous() {
        val badUuid = RegistrationManager.evaluateRegistrationPayload(
            statusCode = 201,
            ok = true,
            participantId = "invalid",
            participantCode = "FW-TEST-002",
            deviceToken = validHex64,
            serverError = ""
        )
        assertTrue(badUuid is ParsedRegistrationResponse.Ambiguous)

        val badToken = RegistrationManager.evaluateRegistrationPayload(
            statusCode = 201,
            ok = true,
            participantId = validUuid,
            participantCode = "FW-TEST-002",
            deviceToken = "too-short",
            serverError = ""
        )
        assertTrue(badToken is ParsedRegistrationResponse.Ambiguous)

        val blankCode = RegistrationManager.evaluateRegistrationPayload(
            statusCode = 201,
            ok = true,
            participantId = validUuid,
            participantCode = " ",
            deviceToken = validHex64,
            serverError = ""
        )
        assertTrue(blankCode is ParsedRegistrationResponse.Ambiguous)
    }

    @Test
    fun parseRegistrationResponse_handlesHttp500AndEmptySuccessAsAmbiguous() {
        val serverError = RegistrationManager.parseRegistrationResponse(500, "")
        assertTrue(serverError is ParsedRegistrationResponse.Ambiguous)

        val timeoutError = RegistrationManager.parseRegistrationResponse(408, "")
        assertTrue(timeoutError is ParsedRegistrationResponse.Ambiguous)

        val empty201 = RegistrationManager.parseRegistrationResponse(201, "")
        assertTrue(empty201 is ParsedRegistrationResponse.Ambiguous)
    }

    @Test
    fun evaluateRegistrationPayload_handlesHttp400AsRejected() {
        val rejected = RegistrationManager.evaluateRegistrationPayload(
            statusCode = 400,
            ok = false,
            participantId = "",
            participantCode = "",
            deviceToken = "",
            serverError = "Invitation invalid, expired or already used"
        )
        assertTrue(rejected is ParsedRegistrationResponse.Rejected)
        assertTrue(
            (rejected as ParsedRegistrationResponse.Rejected)
                .message.contains("Invitation invalid, expired or already used")
        )
    }
}

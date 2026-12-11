package com.moneesh.digitalwellbeing

import android.content.ClipboardManager
import android.content.Context
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Clear
import androidx.compose.material.icons.filled.ContentPaste
import androidx.compose.material.icons.filled.ErrorOutline
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.VerifiedUser
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CheckboxDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneesh.digitalwellbeing.ui.theme.FedWellBackground
import com.moneesh.digitalwellbeing.ui.theme.FedWellBlue
import com.moneesh.digitalwellbeing.ui.theme.FedWellNavy
import com.moneesh.digitalwellbeing.ui.theme.FedWellSecondaryText
import com.moneesh.digitalwellbeing.ui.theme.FedWellSurface
import com.moneesh.digitalwellbeing.ui.theme.FedWellTeal
import com.moneesh.digitalwellbeing.ui.theme.FedWellText

@Composable
fun RegistrationScreen(
    storageError: String? = null,
    onRegistrationSuccess: (ParticipantCredentials) -> Unit
) {
    val context = LocalContext.current
    val focusManager = LocalFocusManager.current

    var inviteInput by rememberSaveable { mutableStateOf("") }
    var consentChecked by rememberSaveable { mutableStateOf(false) }
    var isSubmitting by rememberSaveable { mutableStateOf(false) }
    var errorMessage by rememberSaveable { mutableStateOf<String?>(null) }
    var isAmbiguousError by rememberSaveable { mutableStateOf(false) }

    val normalizedCode = RegistrationManager.normalizeInviteCode(inviteInput)
    val isCodeValid = RegistrationManager.isValidInviteCode(normalizedCode)
    val hasHexMismatch = normalizedCode.isNotEmpty() && !normalizedCode.all {
        it in '0'..'9' || it in 'a'..'f' || it in 'A'..'F'
    }

    val canSubmit = storageError == null && isCodeValid && consentChecked && !isSubmitting

    fun submitRegistration() {
        if (!canSubmit) return
        focusManager.clearFocus()
        isSubmitting = true
        errorMessage = null
        isAmbiguousError = false

        RegistrationManager.registerDevice(
            context = context,
            rawInviteCode = normalizedCode
        ) { result ->
            isSubmitting = false
            when (result) {
                is RegistrationResult.Success -> {
                    onRegistrationSuccess(result.credentials)
                }
                is RegistrationResult.Failure -> {
                    errorMessage = result.message
                    isAmbiguousError = result.isAmbiguous
                }
            }
        }
    }

    fun pasteFromClipboard() {
        val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        val pastedText = clipboard?.primaryClip
            ?.takeIf { it.itemCount > 0 }
            ?.getItemAt(0)
            ?.coerceToText(context)
            ?.toString()
            ?.trim()
            .orEmpty()

        if (pastedText.isNotEmpty()) {
            inviteInput = pastedText
            errorMessage = null
            isAmbiguousError = false
        } else {
            errorMessage = "Clipboard is empty. Copy your 64-character invitation code first."
            isAmbiguousError = false
        }
    }

    Column(
        modifier = Modifier
            .fillMaxSize()
            .background(FedWellBackground)
            .imePadding()
            .verticalScroll(rememberScrollState())
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .background(
                    Brush.linearGradient(listOf(FedWellNavy, FedWellBlue, FedWellTeal)),
                    RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp)
                )
                .padding(horizontal = 24.dp, vertical = 28.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Image(
                        painter = painterResource(id = R.drawable.fedwell_logo),
                        contentDescription = "FedWell logo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )
                    Spacer(Modifier.width(14.dp))
                    Column {
                        Text(
                            text = "FedWell",
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold
                        )
                        Text(
                            text = "Federated Wellbeing Research",
                            color = Color.White.copy(alpha = 0.88f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }

                Text(
                    text = "Welcome to FedWell",
                    color = Color.White,
                    fontSize = 24.sp,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.semantics { heading() }
                )

                Text(
                    text = "Enroll this device with your single-use study invitation code to record daily screen-time patterns and wellbeing check-ins.",
                    color = Color.White.copy(alpha = 0.9f),
                    fontSize = 14.sp,
                    lineHeight = 20.sp
                )
            }
        }

        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 20.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            val activeError = storageError ?: errorMessage
            if (!activeError.isNullOrBlank()) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEE2E2)),
                    border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.padding(14.dp),
                        verticalAlignment = Alignment.Top
                    ) {
                        Icon(
                            imageVector = Icons.Default.ErrorOutline,
                            contentDescription = "Registration error",
                            tint = Color(0xFFB91C1C),
                            modifier = Modifier.size(22.dp)
                        )
                        Spacer(Modifier.width(10.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(
                                text = when {
                                    storageError != null -> "Credential Storage Error"
                                    isAmbiguousError -> "Registration Confirmation Needed"
                                    else -> "Registration Failed"
                                },
                                color = Color(0xFF7F1D1D),
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            Text(
                                text = activeError,
                                color = Color(0xFF991B1B),
                                fontSize = 13.sp,
                                lineHeight = 18.sp
                            )
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = FedWellSurface),
                shape = RoundedCornerShape(20.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Text(
                        text = "Participant Invitation Code",
                        color = FedWellText,
                        fontWeight = FontWeight.Bold,
                        fontSize = 16.sp,
                        modifier = Modifier.semantics { heading() }
                    )
                    Text(
                        text = "Enter or paste the 64-character hexadecimal invitation code provided by your study coordinator.",
                        color = FedWellSecondaryText,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )

                    OutlinedTextField(
                        value = inviteInput,
                        onValueChange = { updated ->
                            inviteInput = updated
                            if (errorMessage != null) {
                                errorMessage = null
                                isAmbiguousError = false
                            }
                        },
                        modifier = Modifier.fillMaxWidth(),
                        enabled = !isSubmitting && storageError == null,
                        label = { Text("64-character invitation code") },
                        placeholder = { Text("Paste hexadecimal invitation code") },
                        textStyle = TextStyle(
                            fontFamily = FontFamily.Monospace,
                            fontSize = 13.sp,
                            color = FedWellText
                        ),
                        minLines = 2,
                        maxLines = 3,
                        isError = hasHexMismatch || (normalizedCode.isNotEmpty() && !isCodeValid && normalizedCode.length > 64),
                        trailingIcon = {
                            if (inviteInput.isNotEmpty() && !isSubmitting) {
                                IconButton(onClick = {
                                    inviteInput = ""
                                    errorMessage = null
                                    isAmbiguousError = false
                                }) {
                                    Icon(
                                        imageVector = Icons.Default.Clear,
                                        contentDescription = "Clear invitation code"
                                    )
                                }
                            }
                        },
                        keyboardOptions = KeyboardOptions(
                            keyboardType = KeyboardType.Ascii,
                            autoCorrectEnabled = false,
                            imeAction = ImeAction.Done
                        ),
                        keyboardActions = KeyboardActions(
                            onDone = {
                                focusManager.clearFocus()
                                submitRegistration()
                            }
                        ),
                        colors = OutlinedTextFieldDefaults.colors(
                            focusedBorderColor = FedWellBlue,
                            unfocusedBorderColor = Color(0xFFCBD5E1),
                            focusedLabelColor = FedWellBlue
                        ),
                        shape = RoundedCornerShape(14.dp)
                    )

                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            text = when {
                                hasHexMismatch -> "Only hexadecimal characters (0–9, a–f) are valid."
                                isCodeValid -> "Invitation format valid (64 / 64)"
                                else -> "${normalizedCode.length} / 64 hex characters"
                            },
                            color = when {
                                hasHexMismatch -> Color(0xFFDC2626)
                                isCodeValid -> Color(0xFF0F9D78)
                                else -> FedWellSecondaryText
                            },
                            fontSize = 12.sp,
                            fontWeight = if (isCodeValid || hasHexMismatch) FontWeight.SemiBold else FontWeight.Normal,
                            modifier = Modifier.weight(1f)
                        )

                        Spacer(Modifier.width(8.dp))

                        OutlinedButton(
                            onClick = { pasteFromClipboard() },
                            enabled = !isSubmitting && storageError == null,
                            shape = RoundedCornerShape(12.dp),
                            modifier = Modifier.heightIn(min = 40.dp)
                        ) {
                            Icon(
                                imageVector = Icons.Default.ContentPaste,
                                contentDescription = "Paste invitation code",
                                modifier = Modifier.size(16.dp)
                            )
                            Spacer(Modifier.width(6.dp))
                            Text("Paste", fontSize = 13.sp)
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = FedWellSurface),
                shape = RoundedCornerShape(20.dp),
                elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
            ) {
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(18.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            imageVector = Icons.Default.Info,
                            contentDescription = null,
                            tint = FedWellBlue,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            text = "Study Information & Data Collection",
                            color = FedWellText,
                            fontWeight = FontWeight.Bold,
                            fontSize = 15.sp,
                            modifier = Modifier.semantics { heading() }
                        )
                    }

                    Text(
                        text = "This research prototype collects daily smartphone usage metrics (screen time, unlocks, app opens, app switches, and session statistics), per-app usage durations, and your nine-question daily wellbeing responses.",
                        color = FedWellText,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )

                    Text(
                        text = "Collected records are uploaded over HTTPS to a centralized Supabase database using a device-specific participant token stored encrypted on your phone.",
                        color = FedWellSecondaryText,
                        fontSize = 13.sp,
                        lineHeight = 19.sp
                    )

                    Surface(
                        color = Color(0xFFEFF6FF),
                        shape = RoundedCornerShape(12.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Text(
                            text = "Provisional development draft: Federated learning, differential privacy, clinical diagnosis, and fully anonymous data collection are not implemented in this prototype. Final participant consent wording requires faculty and ethics review prior to formal study enrollment.",
                            color = FedWellNavy,
                            fontSize = 12.sp,
                            lineHeight = 17.sp,
                            modifier = Modifier.padding(12.dp)
                        )
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(containerColor = FedWellSurface),
                shape = RoundedCornerShape(18.dp),
                border = BorderStroke(
                    1.dp,
                    if (consentChecked) FedWellBlue else Color(0xFFE2E8F0)
                )
            ) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .toggleable(
                            value = consentChecked,
                            enabled = !isSubmitting && storageError == null,
                            role = Role.Checkbox,
                            onValueChange = { consentChecked = it }
                        )
                        .padding(horizontal = 14.dp, vertical = 12.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(
                        checked = consentChecked,
                        onCheckedChange = null,
                        enabled = !isSubmitting && storageError == null,
                        colors = CheckboxDefaults.colors(
                            checkedColor = FedWellBlue,
                            uncheckedColor = FedWellSecondaryText
                        )
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "I acknowledge this provisional study information and consent to smartphone usage metrics, app usage durations, and questionnaire responses being uploaded to the centralized Supabase database.",
                        color = FedWellText,
                        fontSize = 13.sp,
                        lineHeight = 18.sp
                    )
                }
            }

            Button(
                onClick = { submitRegistration() },
                enabled = canSubmit,
                modifier = Modifier
                    .fillMaxWidth()
                    .height(54.dp),
                shape = RoundedCornerShape(16.dp),
                colors = ButtonDefaults.buttonColors(
                    containerColor = FedWellBlue,
                    contentColor = Color.White
                )
            ) {
                if (isSubmitting) {
                    CircularProgressIndicator(
                        color = Color.White,
                        strokeWidth = 2.5.dp,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(10.dp))
                    Text(
                        text = "Registering device...",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                } else {
                    Icon(
                        imageVector = Icons.Default.VerifiedUser,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp)
                    )
                    Spacer(Modifier.width(8.dp))
                    Text(
                        text = "Register Device",
                        fontWeight = FontWeight.SemiBold,
                        fontSize = 15.sp
                    )
                }
            }

            Text(
                text = "Invitations are single-use. If registration is interrupted or fails unexpectedly, contact your study administrator before retrying.",
                color = FedWellSecondaryText,
                fontSize = 12.sp,
                lineHeight = 17.sp,
                modifier = Modifier.padding(bottom = 16.dp)
            )
        }
    }
}

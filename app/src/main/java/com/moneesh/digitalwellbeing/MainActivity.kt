package com.moneesh.digitalwellbeing

import android.content.Context
import androidx.activity.compose.BackHandler
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.ArrowForward
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.Assignment
import androidx.compose.material.icons.filled.CloudDone
import androidx.compose.material.icons.filled.CloudOff
import androidx.compose.material.icons.filled.CloudQueue
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Smartphone
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.moneesh.digitalwellbeing.ui.theme.DigitalWellbeingTheme
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.atomic.AtomicBoolean
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

private val Navy = Color(0xFF172554)
private val Blue = Color(0xFF4169E1)
private val Purple = Color(0xFF7656E8)
private val Background = Color(0xFFF5F7FC)
private val Muted = Color(0xFF64748B)
private val Green = Color(0xFF0F9D78)

private data class Question(
    val section: String,
    val title: String,
    val subtitle: String,
    val options: List<String>
)

private val frequencyOptions = listOf(
    "Never", "Rarely", "Sometimes", "Often", "Very often"
)

private val intensityOptions = listOf(
    "Not at all", "A little", "Moderately", "Quite a lot", "Extremely"
)

private val agreementOptions = listOf(
    "Strongly disagree", "Disagree", "Neither agree nor disagree",
    "Agree", "Strongly agree"
)

private val questions = listOf(
    Question("HABITUAL CHECKING",
        "How often did you check your phone automatically today?",
        "Think about moments when you checked without consciously deciding to.",
        frequencyOptions),
    Question("HABITUAL CHECKING",
        "How often did you unlock your phone without a specific reason today?",
        "Consider times when you picked up your phone without intending to do anything.",
        frequencyOptions),
    Question("HABITUAL CHECKING",
        "How often did you check your phone during breaks or while waiting today?",
        "Think about automatic checking during otherwise unoccupied moments.",
        frequencyOptions),
    Question("PERCEIVED OVERUSE",
        "Did you spend more time on your phone than you intended today?",
        "Consider your own intention, not what other people think is excessive.",
        intensityOptions),
    Question("PERCEIVED OVERUSE",
        "Did phone use interfere with something you needed to do today?",
        "Consider study, work, sleep, conversations, or other activities.",
        intensityOptions),
    Question("PERCEIVED OVERUSE",
        "Was it difficult to stop using your phone when you wanted to today?",
        "Think about whether you could stop when you intended to.",
        intensityOptions),
    Question("STATE FoMO",
        "Right now, do you feel you might be missing something important among friends?",
        "Answer based on how you feel at this moment.",
        agreementOptions),
    Question("STATE FoMO",
        "Right now, do you feel an urge to check what others are doing or sharing?",
        "Choose the response that best describes your current feeling.",
        agreementOptions),
    Question("STATE FoMO",
        "Right now, do you feel uneasy about not knowing what is happening online?",
        "Answer based on how you feel at this moment.",
        agreementOptions)
)

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        installSplashScreen()
        super.onCreate(savedInstanceState)
        setContent {
            DigitalWellbeingTheme {
                DigitalWellbeingApp()
            }
        }
    }
    fun openUsageAccessSettings() {
        val intent = android.content.Intent(
            android.provider.Settings.ACTION_USAGE_ACCESS_SETTINGS
        )
        startActivity(intent)
    }
}

@Composable
private fun DigitalWellbeingApp() {
    val context = LocalContext.current
    val appContext = context.applicationContext
    val coroutineScope = rememberCoroutineScope()

    val initialCredentialState = remember {
        SecureCredentialStorage.loadCredentials(appContext)
    }

    var registeredCredentials by remember {
        mutableStateOf((initialCredentialState as? CredentialLoadResult.Registered)?.credentials)
    }
    var storageError by remember {
        mutableStateOf((initialCredentialState as? CredentialLoadResult.Corrupted)?.reason)
    }

    var page by remember {
        mutableStateOf(if (registeredCredentials != null) "Home" else "Registration")
    }
    var selectedTab by remember { mutableStateOf("Home") }
    var questionIndex by remember { mutableIntStateOf(0) }
    var currentDateKey by remember { mutableStateOf(QuestionnaireStorage.currentLocalDate()) }

    val initialDashboardState = remember(registeredCredentials?.participantId, currentDateKey) {
        QuestionnaireStorage.restoreDashboardState(
            store = SharedPreferencesQuestionnaireStore(appContext),
            participantId = registeredCredentials?.participantId,
            today = currentDateKey
        )
    }

    var answers by remember {
        mutableStateOf(initialDashboardState.answers)
    }
    var submitted by remember {
        mutableStateOf(initialDashboardState.submitted)
    }
    var uploadStatus by remember { mutableStateOf(initialDashboardState.uploadStatus) }
    var uploadMessage by remember { mutableStateOf(initialDashboardState.uploadMessage) }
    var isUploading by remember { mutableStateOf(false) }
    var isSubmittingCheckIn by remember { mutableStateOf(false) }
    var submissionError by remember { mutableStateOf<String?>(null) }

    val uploadInFlightGuard = remember { AtomicBoolean(false) }
    val submitInFlightGuard = remember { AtomicBoolean(false) }

    var screenTimeData by remember {
        mutableStateOf(ScreenTimeData(-1L, emptyMap()))
    }

    var behaviouralFeatures by remember { mutableStateOf<BehaviouralFeatures?>(null) }
    var refreshVersion by remember { mutableIntStateOf(0) }
    var metricsLoading by remember { mutableStateOf(true) }

    fun refreshScreenTime() {
        refreshVersion++
    }

    LaunchedEffect(registeredCredentials, page, refreshVersion) {
        if (registeredCredentials == null) {
            metricsLoading = false
            return@LaunchedEffect
        }
        metricsLoading = true
        val features = withContext(Dispatchers.IO) {
            BehaviouralFeatureExtractor.extractToday(appContext)
        }
        behaviouralFeatures = features
        screenTimeData = if (features != null) {
            ScreenTimeData(features.totalScreenMinutes, features.appUsageMinutes)
        } else {
            withContext(Dispatchers.IO) {
                ScreenTimeHelper.getTodayScreenTimeData(appContext)
            }
        }
        metricsLoading = false
    }

    fun persistUploadStatusAsync(participantId: String, status: String, message: String) {
        coroutineScope.launch(Dispatchers.IO) {
            QuestionnaireStorage.saveUploadStatus(
                context = appContext,
                participantId = participantId,
                status = status,
                message = message
            )
        }
    }

    fun triggerUpload(currentAnswers: List<Int>) {
        if (!uploadInFlightGuard.compareAndSet(false, true)) return
        val activeCredentials = registeredCredentials
        if (activeCredentials == null) {
            uploadInFlightGuard.set(false)
            uploadStatus = "FAILED"
            uploadMessage = "Device is not registered. Complete participant registration before uploading."
            return
        }

        if (!QuestionnaireStorage.isValidAnswers(currentAnswers)) {
            uploadInFlightGuard.set(false)
            uploadStatus = "FAILED"
            uploadMessage = "Please complete all nine questions before syncing."
            return
        }

        isUploading = true
        uploadStatus = "UPLOADING"
        uploadMessage = "Preparing usage metrics and syncing with FedWell cloud..."

        coroutineScope.launch {
            var handedOffToUploader = false
            try {
                val (extractedFeatures, currentScreenData) = withContext(Dispatchers.IO) {
                    val features = BehaviouralFeatureExtractor.extractToday(appContext)
                    val screenData = if (features != null) {
                        ScreenTimeData(features.totalScreenMinutes, features.appUsageMinutes)
                    } else {
                        ScreenTimeHelper.getTodayScreenTimeData(appContext)
                    }
                    Pair(features, screenData)
                }

                behaviouralFeatures = extractedFeatures
                screenTimeData = currentScreenData

                if (currentScreenData.totalMinutes < 0L) {
                    uploadInFlightGuard.set(false)
                    isUploading = false
                    uploadStatus = "FAILED"
                    uploadMessage = "Usage access permission required before cloud sync"
                    persistUploadStatusAsync(
                        activeCredentials.participantId,
                        uploadStatus,
                        uploadMessage
                    )
                    return@launch
                }

                handedOffToUploader = true
                SupabaseUploader.uploadToday(
                    context = appContext,
                    answers = currentAnswers.toList(),
                    screenMinutes = currentScreenData.totalMinutes,
                    appUsage = currentScreenData.appUsageMinutes,
                    features = extractedFeatures
                ) { success, msg ->
                    uploadInFlightGuard.set(false)
                    isUploading = false
                    uploadStatus = if (success) "SYNCED" else "FAILED"
                    uploadMessage = msg

                    persistUploadStatusAsync(
                        activeCredentials.participantId,
                        uploadStatus,
                        msg
                    )
                }
            } catch (ce: CancellationException) {
                if (!handedOffToUploader) {
                    uploadInFlightGuard.set(false)
                    isUploading = false
                }
                throw ce
            } catch (_: Exception) {
                if (!handedOffToUploader) {
                    uploadInFlightGuard.set(false)
                    isUploading = false
                    uploadStatus = "FAILED"
                    uploadMessage = "Failed to extract usage metrics. Local answers retained."
                    persistUploadStatusAsync(
                        activeCredentials.participantId,
                        uploadStatus,
                        uploadMessage
                    )
                }
            }
        }
    }

    fun submitCheckIn() {
        if (submitted || isSubmittingCheckIn) return
        val activeCredentials = registeredCredentials
        if (activeCredentials == null) {
            page = "Registration"
            return
        }
        val answersSnapshot = answers.toList()
        if (!QuestionnaireStorage.isValidAnswers(answersSnapshot)) {
            submissionError = "Please answer all nine questions before submitting."
            return
        }
        if (!submitInFlightGuard.compareAndSet(false, true)) return

        isSubmittingCheckIn = true
        submissionError = null

        coroutineScope.launch {
            try {
                val saveResult = withContext(Dispatchers.IO) {
                    QuestionnaireStorage.saveSubmission(
                        context = appContext,
                        participantId = activeCredentials.participantId,
                        answers = answersSnapshot
                    )
                }

                when (saveResult) {
                    is QuestionnaireSaveResult.Saved -> {
                        submitted = true
                        submissionError = null
                        triggerUpload(answersSnapshot)
                    }
                    is QuestionnaireSaveResult.AlreadySubmitted -> {
                        answers = saveResult.existingAnswers
                        submitted = true
                        submissionError = null
                    }
                    is QuestionnaireSaveResult.InvalidInput -> {
                        submissionError = saveResult.reason
                    }
                    is QuestionnaireSaveResult.Failed -> {
                        submissionError = saveResult.reason
                    }
                }
            } catch (ce: CancellationException) {
                throw ce
            } catch (_: Exception) {
                submissionError = "Unable to save check-in responses locally. Please try again."
            } finally {
                isSubmittingCheckIn = false
                submitInFlightGuard.set(false)
            }
        }
    }

    fun openQuestionnaire() {
        submissionError = null
        if (!submitted) {
            questionIndex = questionIndex.coerceIn(0, questions.lastIndex)
        }
        page = "Questionnaire"
        selectedTab = "Check-in"
    }

    fun navigateHomePreservingState() {
        submissionError = null
        page = "Home"
        selectedTab = "Home"
    }

    // Automatically refresh screen-time and reload if local calendar date rolled over
    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                val resumedDate = QuestionnaireStorage.currentLocalDate()
                if (resumedDate != currentDateKey && !isSubmittingCheckIn) {
                    currentDateKey = resumedDate
                    val restored = QuestionnaireStorage.restoreDashboardState(
                        store = SharedPreferencesQuestionnaireStore(appContext),
                        participantId = registeredCredentials?.participantId,
                        today = resumedDate
                    )
                    answers = restored.answers
                    submitted = restored.submitted
                    uploadStatus = restored.uploadStatus
                    uploadMessage = restored.uploadMessage
                    questionIndex = 0
                    submissionError = null
                }
                refreshScreenTime()
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    BackHandler(enabled = page == "Questionnaire" || page == "Insights") {
        when (page) {
            "Insights" -> navigateHomePreservingState()
            "Questionnaire" -> {
                if (submitted || questionIndex <= 0) {
                    navigateHomePreservingState()
                } else {
                    questionIndex--
                }
            }
        }
    }

    MaterialTheme {
        Scaffold(
            containerColor = Background,
            bottomBar = {
                if (registeredCredentials != null && (page == "Home" || page == "Insights")) {
                    NavigationBar(containerColor = Color.White) {
                        NavigationBarItem(
                            selected = selectedTab == "Home",
                            onClick = { navigateHomePreservingState() },
                            icon = { Icon(Icons.Default.Home, contentDescription = "Home") },
                            label = { Text("Home") }
                        )
                        NavigationBarItem(
                            selected = selectedTab == "Insights",
                            onClick = { selectedTab = "Insights"; page = "Insights" },
                            icon = { Icon(Icons.Default.Insights, contentDescription = "Insights") },
                            label = { Text("Insights") }
                        )
                        NavigationBarItem(
                            selected = false,
                            onClick = { openQuestionnaire() },
                            icon = {
                                Icon(Icons.Default.Assignment, contentDescription = "Check-in")
                            },
                            label = { Text("Check-in") }
                        )
                    }
                }
            }
        ) { padding ->
            AnimatedContent(
                targetState = page,
                modifier = Modifier.padding(padding).fillMaxSize(),
                transitionSpec = { fadeIn() togetherWith fadeOut() },
                label = "pageTransition"
            ) { currentPage ->
                when (currentPage) {
                    "Registration" -> RegistrationScreen(
                        storageError = storageError,
                        onRegistrationSuccess = { creds ->
                            registeredCredentials = creds
                            storageError = null
                            val today = QuestionnaireStorage.currentLocalDate()
                            currentDateKey = today
                            val restored = QuestionnaireStorage.restoreDashboardState(
                                store = SharedPreferencesQuestionnaireStore(appContext),
                                participantId = creds.participantId,
                                today = today
                            )
                            answers = restored.answers
                            submitted = restored.submitted
                            uploadStatus = restored.uploadStatus
                            uploadMessage = restored.uploadMessage
                            questionIndex = 0
                            submissionError = null
                            navigateHomePreservingState()
                        }
                    )
                    "Questionnaire" -> QuestionnaireScreen(
                        questionIndex = questionIndex,
                        answers = answers,
                        submitted = submitted,
                        isSubmitting = isSubmittingCheckIn,
                        submissionError = submissionError,
                        uploadStatus = uploadStatus,
                        uploadMessage = uploadMessage,
                        isUploading = isUploading,
                        onRetryUpload = { triggerUpload(answers) },
                        onAnswer = { value ->
                            if (!submitted && !isSubmittingCheckIn) {
                                submissionError = null
                                answers = answers.toMutableList().also {
                                    it[questionIndex] = value
                                }
                            }
                        },
                        onBack = {
                            if (submitted || questionIndex <= 0) {
                                navigateHomePreservingState()
                            } else {
                                submissionError = null
                                questionIndex--
                            }
                        },
                        onNext = {
                            if (!submitted && !isSubmittingCheckIn) {
                                if (questionIndex < questions.lastIndex) {
                                    questionIndex++
                                } else {
                                    submitCheckIn()
                                }
                            }
                        },
                        onBackToDashboard = {
                            // Persistence and upload already completed on Submit; navigation only.
                            navigateHomePreservingState()
                        }
                    )
                    "Insights" -> InsightsScreen(
                        participantCode = registeredCredentials?.participantCode.orEmpty(),
                        answers = answers,
                        submitted = submitted,
                        screenTimeMinutes = screenTimeData.totalMinutes,
                        appUsage = screenTimeData.appUsageMinutes,
                        behaviouralFeatures = behaviouralFeatures,
                        metricsLoading = metricsLoading,
                        onStart = { openQuestionnaire() }
                    )
                    else -> HomeScreen(
                        participantCode = registeredCredentials?.participantCode.orEmpty(),
                        submitted = submitted,
                        answers = answers,
                        screenTimeMinutes = screenTimeData.totalMinutes,
                        uploadStatus = uploadStatus,
                        uploadMessage = uploadMessage,
                        isUploading = isUploading,
                        onRetryUpload = { triggerUpload(answers) },
                        onStart = { openQuestionnaire() },
                        onInsights = {
                            page = "Insights"
                            selectedTab = "Insights"
                        },
                        onUsageAccess = {
                            (context as? MainActivity)?.openUsageAccessSettings()
                        }
                    )
                }
            }
        }
    }
}

@Composable
private fun HomeScreen(
    participantCode: String,
    submitted: Boolean,
    answers: List<Int>,
    screenTimeMinutes: Long,
    uploadStatus: String,
    uploadMessage: String,
    isUploading: Boolean,
    onRetryUpload: () -> Unit,
    onStart: () -> Unit,
    onInsights: () -> Unit,
    onUsageAccess: () -> Unit
) {
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().background(
                Brush.linearGradient(listOf(Navy, Blue, Purple)),
                RoundedCornerShape(bottomStart = 32.dp, bottomEnd = 32.dp)
            ).padding(horizontal = 24.dp, vertical = 28.dp)
        ) {
            Column(verticalArrangement = Arrangement.spacedBy(14.dp)) {
                Row(
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Image(
                        painter = painterResource(
                            id = R.drawable.fedwell_logo
                        ),
                        contentDescription = "FedWell logo",
                        contentScale = ContentScale.Fit,
                        modifier = Modifier
                            .size(64.dp)
                            .clip(RoundedCornerShape(16.dp))
                    )

                    Spacer(Modifier.width(14.dp))

                    Column(Modifier.weight(1f)) {
                        Text(
                            text = "FedWell",
                            color = Color.White,
                            fontSize = 30.sp,
                            fontWeight = FontWeight.Bold
                        )

                        Text(
                            text = "Federated Wellbeing",
                            color = Color.White.copy(alpha = 0.85f),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Medium
                        )
                    }

                    if (participantCode.isNotBlank()) {
                        Surface(
                            color = Color.White.copy(alpha = 0.18f),
                            shape = RoundedCornerShape(12.dp)
                        ) {
                            Text(
                                text = participantCode,
                                color = Color.White,
                                fontSize = 12.sp,
                                fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp)
                            )
                        }
                    }
                }
                Text(
                    "Make space for what matters.",
                    color = Color.White,
                    fontSize = 25.sp,
                    fontWeight = FontWeight.Bold,
                    lineHeight = 31.sp
                )
                Text(
                    SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(Date()),
                    color = Color.White.copy(alpha = .8f),
                    fontSize = 14.sp
                )
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color.White.copy(alpha = .14f)),
                    shape = RoundedCornerShape(22.dp)
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(18.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Column(Modifier.weight(1f)) {
                            Text("TODAY'S SCREEN TIME", color = Color.White.copy(alpha = .8f),
                                fontSize = 11.sp, fontWeight = FontWeight.Bold)
                            Spacer(Modifier.height(8.dp))

                            Text(
                                text = when {
                                    screenTimeMinutes < 0 -> "Permission needed"
                                    else -> "${screenTimeMinutes / 60} h ${screenTimeMinutes % 60} min"
                                },
                                color = Color.White,
                                fontSize = 30.sp,
                                fontWeight = FontWeight.Bold
                            )
                            Spacer(Modifier.height(6.dp))
                            Text(
                                text = if (screenTimeMinutes < 0) "Connect your phone usage data" else "Usage tracking active",
                                color = Color.White.copy(alpha = .8f),
                                fontSize = 12.sp
                            )
                            if (screenTimeMinutes < 0) {
                                Spacer(Modifier.height(12.dp))
                                Button(
                                    onClick = onUsageAccess,
                                    colors = ButtonDefaults.buttonColors(
                                        containerColor = Color.White,
                                        contentColor = Navy
                                    ),
                                    shape = RoundedCornerShape(12.dp)
                                ) {
                                    Icon(
                                        Icons.Default.Smartphone,
                                        contentDescription = null,
                                        modifier = Modifier.size(18.dp)
                                    )
                                    Spacer(Modifier.width(8.dp))
                                    Text("Enable screen-time access")
                                }
                            }
                        }
                        Icon(Icons.Default.Smartphone, null,
                            tint = Color.White, modifier = Modifier.size(42.dp))
                    }
                }
            }
        }

        Column(
            modifier = Modifier.padding(horizontal = 20.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            // Cloud Sync Status Card
            if (submitted) {
                Card(
                    colors = CardDefaults.cardColors(
                        containerColor = when (uploadStatus) {
                            "SYNCED" -> Color(0xFFE8F5E9)
                            "FAILED" -> Color(0xFFFFEBEE)
                            else -> Color(0xFFE8EEF8)
                        }
                    ),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(16.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        if (isUploading) {
                            CircularProgressIndicator(
                                modifier = Modifier.size(24.dp),
                                strokeWidth = 2.dp,
                                color = Blue
                            )
                        } else {
                            Icon(
                                imageVector = when (uploadStatus) {
                                    "SYNCED" -> Icons.Default.CloudDone
                                    "FAILED" -> Icons.Default.CloudOff
                                    else -> Icons.Default.CloudQueue
                                },
                                contentDescription = null,
                                tint = when (uploadStatus) {
                                    "SYNCED" -> Green
                                    "FAILED" -> Color(0xFFD32F2F)
                                    else -> Blue
                                },
                                modifier = Modifier.size(24.dp)
                            )
                        }
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(
                                text = when {
                                    isUploading -> "Syncing with FedWell cloud..."
                                    uploadStatus == "SYNCED" -> "Daily record synced"
                                    uploadStatus == "FAILED" -> "Cloud sync failed"
                                    else -> "Daily record ready to sync"
                                },
                                color = Navy,
                                fontWeight = FontWeight.Bold,
                                fontSize = 14.sp
                            )
                            if (uploadMessage.isNotBlank()) {
                                Spacer(Modifier.height(2.dp))
                                Text(
                                    text = uploadMessage,
                                    color = Muted,
                                    fontSize = 12.sp,
                                    maxLines = 2
                                )
                            }
                        }
                        if (uploadStatus != "SYNCED" && !isUploading) {
                            Spacer(Modifier.width(8.dp))
                            TextButton(
                                onClick = onRetryUpload,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text(
                                    text = if (uploadStatus == "FAILED") "Retry" else "Sync",
                                    fontWeight = FontWeight.Bold,
                                    color = Blue
                                )
                            }
                        }
                    }
                }
            }

            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Your daily check-in", fontSize = 21.sp, fontWeight = FontWeight.Bold,
                        color = Navy)
                    Text("A small pause to understand your habits", color = Muted, fontSize = 13.sp)
                }
                Surface(shape = CircleShape, color = Color(0xFFE0E7FF)) {
                    Text("3", modifier = Modifier.padding(horizontal = 13.dp, vertical = 9.dp),
                        color = Blue, fontWeight = FontWeight.Bold)
                }
            }

            MeasureTile("Habitual checking", "Notice your automatic phone checks",
                if (submitted) "${score(answers, 0)} / 5" else "Not recorded", Color(0xFFE7EEFF))
            MeasureTile("Perceived overuse", "Reflect on time spent beyond your intention",
                if (submitted) "${score(answers, 3)} / 5" else "Not recorded", Color(0xFFE1F7EF))
            MeasureTile("State FoMO", "Check in with how you feel right now",
                if (submitted) "${score(answers, 6)} / 5" else "Not recorded", Color(0xFFF0E8FF))

            Button(
                onClick = onStart,
                modifier = Modifier.fillMaxWidth().height(56.dp),
                shape = RoundedCornerShape(17.dp),
                colors = ButtonDefaults.buttonColors(containerColor = Blue)
            ) {
                Icon(Icons.Default.Assignment, null)
                Spacer(Modifier.width(10.dp))
                Text(if (submitted) "Review daily check-in" else "Complete daily check-in",
                    fontWeight = FontWeight.SemiBold)
                Spacer(Modifier.weight(1f))
                Icon(Icons.Default.ArrowForward, null)
            }

            OutlinedButton(
                onClick = onInsights,
                modifier = Modifier.fillMaxWidth().height(52.dp),
                shape = RoundedCornerShape(17.dp)
            ) {
                Icon(Icons.Default.Insights, null)
                Spacer(Modifier.width(8.dp))
                Text("Explore insights")
            }

            Text(
                "Research prototype • Your responses are voluntary.",
                color = Muted, fontSize = 12.sp,
                modifier = Modifier.padding(bottom = 14.dp)
            )
        }
    }
}

@Composable
private fun MeasureTile(title: String, description: String, value: String, tint: Color) {
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(20.dp),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(Modifier.size(44.dp).background(tint, RoundedCornerShape(14.dp)),
                contentAlignment = Alignment.Center) {
                Icon(Icons.Default.Insights, null, tint = Blue)
            }
            Spacer(Modifier.width(13.dp))
            Column(Modifier.weight(1f)) {
                Text(title, color = Navy, fontWeight = FontWeight.Bold, fontSize = 15.sp)
                Spacer(Modifier.height(4.dp))
                Text(description, color = Muted, fontSize = 12.sp)
            }
            Spacer(Modifier.width(8.dp))
            Text(value, color = Blue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
        }
    }
}

@Composable
private fun QuestionnaireScreen(
    questionIndex: Int,
    answers: List<Int>,
    submitted: Boolean,
    isSubmitting: Boolean,
    submissionError: String?,
    uploadStatus: String,
    uploadMessage: String,
    isUploading: Boolean,
    onRetryUpload: () -> Unit,
    onAnswer: (Int) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onBackToDashboard: () -> Unit
) {
    if (submitted) {
        val habitual = score(answers, 0)
        val overuse = score(answers, 3)
        val fomo = score(answers, 6)
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(24.dp),
            verticalArrangement = Arrangement.Center,
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Surface(shape = CircleShape, color = Color(0xFFDDF8EC)) {
                Icon(Icons.Default.CheckCircle, null, tint = Green,
                    modifier = Modifier.padding(22.dp).size(54.dp))
            }
            Spacer(Modifier.height(20.dp))
            Text("Check-in complete!", fontSize = 27.sp, fontWeight = FontWeight.Bold, color = Navy)
            Spacer(Modifier.height(8.dp))
            Text(
                "Saved on this device. Today's check-in is read-only.",
                color = Muted
            )
            Spacer(Modifier.height(20.dp))
            ScoreTile("Habitual checking", habitual)
            ScoreTile("Perceived overuse", overuse)
            ScoreTile("State FoMO", fomo)
            Spacer(Modifier.height(14.dp))
            Card(
                colors = CardDefaults.cardColors(
                    containerColor = when (uploadStatus) {
                        "SYNCED" -> Color(0xFFE8F5E9)
                        "FAILED" -> Color(0xFFFFEBEE)
                        else -> Color(0xFFE8EEF8)
                    }
                ),
                shape = RoundedCornerShape(14.dp),
                modifier = Modifier.fillMaxWidth()
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth().padding(14.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    if (isUploading) {
                        CircularProgressIndicator(
                            modifier = Modifier.size(20.dp),
                            strokeWidth = 2.dp,
                            color = Blue
                        )
                    } else {
                        Icon(
                            imageVector = when (uploadStatus) {
                                "SYNCED" -> Icons.Default.CloudDone
                                "FAILED" -> Icons.Default.CloudOff
                                else -> Icons.Default.CloudQueue
                            },
                            contentDescription = null,
                            tint = when (uploadStatus) {
                                "SYNCED" -> Green
                                "FAILED" -> Color(0xFFD32F2F)
                                else -> Blue
                            },
                            modifier = Modifier.size(20.dp)
                        )
                    }
                    Spacer(Modifier.width(10.dp))
                    Column(Modifier.weight(1f)) {
                        Text(
                            text = when {
                                isUploading -> "Syncing with FedWell cloud..."
                                uploadStatus == "SYNCED" -> "Daily record synced"
                                uploadStatus == "FAILED" -> "Cloud sync failed (local copy saved)"
                                else -> "Saved locally; pending sync"
                            },
                            color = Navy,
                            fontWeight = FontWeight.SemiBold,
                            fontSize = 13.sp
                        )
                        if (uploadMessage.isNotBlank()) {
                            Text(uploadMessage, color = Muted, fontSize = 12.sp)
                        }
                    }
                    if (uploadStatus != "SYNCED" && !isUploading) {
                        TextButton(onClick = onRetryUpload) {
                            Text(
                                text = if (uploadStatus == "FAILED") "Retry" else "Sync",
                                fontWeight = FontWeight.Bold,
                                color = Blue
                            )
                        }
                    }
                }
            }
            Spacer(Modifier.height(16.dp))
            Text(
                "These are exploratory scores from this draft questionnaire, not a clinical assessment.",
                color = Muted, fontSize = 12.sp
            )
            Spacer(Modifier.height(22.dp))
            Button(onClick = onBackToDashboard, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                Text("Back to dashboard")
            }
        }
    } else {
        val q = questions[questionIndex]
        val answeredCount = answers.count { it > 0 }
        val isLastQuestion = questionIndex == questions.lastIndex
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack, enabled = !isSubmitting) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Back")
                }
                Spacer(Modifier.width(6.dp))
                Column(Modifier.weight(1f)) {
                    Text("DAILY CHECK-IN", color = Blue, fontSize = 11.sp,
                        fontWeight = FontWeight.Bold)
                    Text("Question ${questionIndex + 1} of ${questions.size}",
                        color = Navy, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                }
                Text("${(questionIndex + 1) * 100 / questions.size}%",
                    color = Blue, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(16.dp))
            LinearProgressIndicator(
                progress = { (questionIndex + 1f) / questions.size },
                modifier = Modifier.fillMaxWidth().height(7.dp),
                color = Blue,
                trackColor = Color(0xFFE1E7F0)
            )
            if (!submissionError.isNullOrBlank()) {
                Spacer(Modifier.height(16.dp))
                Card(
                    colors = CardDefaults.cardColors(containerColor = Color(0xFFFEE2E2)),
                    border = BorderStroke(1.dp, Color(0xFFFCA5A5)),
                    shape = RoundedCornerShape(14.dp),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Text(
                        text = submissionError,
                        color = Color(0xFF991B1B),
                        fontSize = 13.sp,
                        modifier = Modifier.padding(14.dp)
                    )
                }
            }
            Spacer(Modifier.height(26.dp))
            Text(q.section, color = Purple, fontSize = 12.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(12.dp))
            Text(q.title, color = Navy, fontSize = 27.sp, fontWeight = FontWeight.Bold,
                lineHeight = 34.sp)
            Spacer(Modifier.height(12.dp))
            Text(q.subtitle, color = Muted, fontSize = 15.sp, lineHeight = 22.sp)
            Spacer(Modifier.height(28.dp))
            Text("Choose one response", color = Navy, fontWeight = FontWeight.SemiBold)
            Spacer(Modifier.height(12.dp))
            q.options.forEachIndexed { index, option ->
                val value = index + 1
                val selected = answers[questionIndex] == value
                Card(
                    modifier = Modifier.fillMaxWidth().padding(bottom = 10.dp)
                        .clickable(enabled = !isSubmitting) { onAnswer(value) },
                    shape = RoundedCornerShape(17.dp),
                    colors = CardDefaults.cardColors(
                        containerColor = if (selected) Color(0xFFE8EDFF) else Color.White
                    ),
                    border = if (selected) androidx.compose.foundation.BorderStroke(2.dp, Blue)
                    else androidx.compose.foundation.BorderStroke(1.dp, Color(0xFFE2E8F0))
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth().padding(15.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Box(
                            modifier = Modifier.size(34.dp).background(
                                if (selected) Blue else Background, CircleShape
                            ),
                            contentAlignment = Alignment.Center
                        ) {
                            Text("$value", color = if (selected) Color.White else Navy,
                                fontWeight = FontWeight.Bold)
                        }
                        Spacer(Modifier.width(14.dp))
                        Text(option, modifier = Modifier.weight(1f),
                            color = if (selected) Navy else Color(0xFF334155),
                            fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal)
                        if (selected) Icon(Icons.Default.CheckCircle, null, tint = Blue)
                    }
                }
            }
            Spacer(Modifier.height(14.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (questionIndex > 0) {
                    OutlinedButton(
                        onClick = onBack,
                        enabled = !isSubmitting,
                        modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(15.dp)
                    ) { Text("Back") }
                }
                val canAdvance = if (isLastQuestion) {
                    QuestionnaireStorage.isValidAnswers(answers) && !isSubmitting
                } else {
                    answers[questionIndex] > 0 && !isSubmitting
                }
                Button(
                    onClick = onNext,
                    enabled = canAdvance,
                    modifier = Modifier.weight(1.5f).height(52.dp),
                    shape = RoundedCornerShape(15.dp)
                ) {
                    if (isSubmitting && isLastQuestion) {
                        CircularProgressIndicator(
                            color = Color.White,
                            strokeWidth = 2.dp,
                            modifier = Modifier.size(18.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text("Saving...")
                    } else {
                        Text(if (isLastQuestion) "Submit" else "Next")
                        Spacer(Modifier.width(6.dp))
                        Icon(Icons.Default.ArrowForward, null)
                    }
                }
            }
            Spacer(Modifier.height(12.dp))
            Text("$answeredCount of ${questions.size} answered",
                color = Muted, fontSize = 12.sp)
        }
    }
}

@Composable
private fun ScoreTile(title: String, value: String) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(vertical = 5.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(16.dp)
    ) {
        Row(Modifier.fillMaxWidth().padding(17.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text(title, modifier = Modifier.weight(1f), color = Navy, fontWeight = FontWeight.SemiBold)
            Text("$value / 5", color = Blue, fontWeight = FontWeight.Bold, fontSize = 18.sp)
        }
    }
}

@Composable
private fun InsightsScreen(
    participantCode: String,
    answers: List<Int>,
    submitted: Boolean,
    screenTimeMinutes: Long,
    appUsage: Map<String, Int>,
    behaviouralFeatures: BehaviouralFeatures?,
    metricsLoading: Boolean,
    onStart: () -> Unit
) {
    val context = LocalContext.current
    Column(
        modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(22.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("Your insights", color = Navy, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            if (participantCode.isNotBlank()) {
                Surface(
                    color = Color(0xFFE0E7FF),
                    shape = RoundedCornerShape(10.dp)
                ) {
                    Text(
                        text = participantCode,
                        color = Blue,
                        fontSize = 12.sp,
                        fontWeight = FontWeight.SemiBold,
                        modifier = Modifier.padding(horizontal = 10.dp, vertical = 5.dp)
                    )
                }
            }
        }
        Text("A clear view of your digital wellbeing data.", color = Muted)
        Card(
            colors = CardDefaults.cardColors(containerColor = Color.White),
            shape = RoundedCornerShape(22.dp)
        ) {
            Column(Modifier.padding(20.dp)) {
                Text("TODAY'S SCREEN TIME", color = Blue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                Spacer(Modifier.height(10.dp))
                Text(
                    text = if (screenTimeMinutes < 0) "Permission needed" else "${screenTimeMinutes / 60} h ${screenTimeMinutes % 60} min",
                    color = Navy,
                    fontWeight = FontWeight.Bold,
                    fontSize = 24.sp
                )
                Spacer(Modifier.height(4.dp))
                Text(
                    text = if (screenTimeMinutes < 0) "Usage access permission required to display statistics." else "Calculated from active foreground app usage today.",
                    color = Muted,
                    fontSize = 13.sp
                )

                if (appUsage.isNotEmpty()) {
                    Spacer(Modifier.height(14.dp))
                    Text("TOP APPS TODAY", color = Muted, fontWeight = FontWeight.Bold, fontSize = 11.sp)
                    Spacer(Modifier.height(8.dp))
                    appUsage.entries.sortedByDescending { it.value }.take(5).forEach { (pkg, mins) ->
                        val appName = remember(context, pkg) {
                            val pm = context.packageManager
                            try {
                                pm.getApplicationLabel(pm.getApplicationInfo(pkg, 0))
                                    .toString().ifBlank { pkg }
                            } catch (_: android.content.pm.PackageManager.NameNotFoundException) {
                                pkg
                            } catch (_: SecurityException) {
                                pkg
                            }
                        }
                        Row(
                            modifier = Modifier.fillMaxWidth().padding(vertical = 3.dp),
                            horizontalArrangement = Arrangement.SpaceBetween
                        ) {
                            Text(appName, modifier = Modifier.weight(1f).padding(end = 12.dp), color = Navy, fontSize = 13.sp, fontWeight = FontWeight.Medium)
                            Text("$mins min", color = Blue, fontSize = 13.sp, fontWeight = FontWeight.SemiBold)
                        }
                    }
                }
            }
        }
        Text("Behavioural insights", color = Navy, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (metricsLoading) {
            CircularProgressIndicator(color = Blue, modifier = Modifier.size(24.dp))
        } else if (behaviouralFeatures == null) {
            Text("Usage metrics unavailable. Check usage access and try again.", color = Muted)
        } else {
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BehaviourMetric("Phone unlocks", behaviouralFeatures.unlockCount, Modifier.weight(1f))
                BehaviourMetric("App openings", behaviouralFeatures.appOpenCount, Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                BehaviourMetric("App switches", behaviouralFeatures.appSwitchCount, Modifier.weight(1f))
                BehaviourMetric("Unique apps", behaviouralFeatures.uniqueAppsUsed, Modifier.weight(1f))
            }
            Text("Experimental event-based metrics; counts may differ from system statistics.", color = Muted, fontSize = 12.sp)

            Text("Session analytics", color = Navy, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            Text("Daily unlocked, interactive phone usage.", color = Muted, fontSize = 13.sp)
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SessionMetric("Total sessions", behaviouralFeatures.sessionCount.toString(), Modifier.weight(1f))
                SessionMetric("Average session", if (behaviouralFeatures.sessionCount > 0) formatSessionDuration(behaviouralFeatures.averageSessionSeconds.toLong()) else "—", Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SessionMetric("Longest session", if (behaviouralFeatures.sessionCount > 0) formatSessionDuration(behaviouralFeatures.longestSessionSeconds) else "—", Modifier.weight(1f))
                SessionMetric("Short sessions", behaviouralFeatures.shortSessionCount.toString(), Modifier.weight(1f))
            }
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                SessionMetric("Average session gap", if (behaviouralFeatures.sessionCount > 1) formatSessionDuration(behaviouralFeatures.averageSessionGapSeconds.toLong()) else "—", Modifier.weight(1f))
                SessionMetric("Night-time usage", "${behaviouralFeatures.nightUsageMinutes / 60}h ${behaviouralFeatures.nightUsageMinutes % 60}m", Modifier.weight(1f))
            }
            Text("Short sessions: under 60 seconds. Night-time: 11 PM–6 AM, local time. Partial sessions are included; missing events may affect estimates.", color = Muted, fontSize = 12.sp)

        }
        Text("Questionnaire summary", color = Navy, fontSize = 20.sp, fontWeight = FontWeight.Bold)
        if (submitted) {
            ScoreTile("Habitual checking", score(answers, 0))
            ScoreTile("Perceived overuse", score(answers, 3))
            ScoreTile("State FoMO", score(answers, 6))
        } else {
            Text("Complete your daily check-in to see your scores here.", color = Muted)
            Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                Text("Start check-in")
            }
        }
        Text(
            "Scores are exploratory draft metrics and should not be interpreted as a clinical diagnosis.",
            color = Muted, fontSize = 12.sp
        )
    }
}

private fun score(answers: List<Int>, start: Int): String {
    val values = answers.drop(start).take(3).filter { it > 0 }
    if (values.size < 3) return "—"
    return String.format(Locale.US, "%.2f", values.average())
}

@Composable
private fun BehaviourMetric(label: String, value: Int, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(value.toString(), color = Blue, fontSize = 26.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(label, color = Navy, fontSize = 13.sp)
        }
    }
}

private fun formatSessionDuration(seconds: Long): String {
    val safe = seconds.coerceAtLeast(0L)
    val hours = safe / 3600
    val minutes = (safe % 3600) / 60
    val remaining = safe % 60
    return when {
        hours > 0 -> "${hours}h ${minutes}m ${remaining}s"
        minutes > 0 -> "${minutes}m ${remaining}s"
        else -> "${remaining}s"
    }
}

@Composable
private fun SessionMetric(label: String, value: String, modifier: Modifier = Modifier) {
    Card(
        modifier = modifier,
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(18.dp)
    ) {
        Column(Modifier.padding(16.dp)) {
            Text(value, color = Blue, fontSize = 21.sp, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(label, color = Navy, fontSize = 13.sp)
        }
    }
}

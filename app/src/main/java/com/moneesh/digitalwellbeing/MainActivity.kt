package com.moneesh.digitalwellbeing

import android.content.Context
import androidx.compose.foundation.Image
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.draw.clip
import androidx.core.splashscreen.SplashScreen.Companion.installSplashScreen
import org.json.JSONArray
import org.json.JSONObject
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
import kotlinx.coroutines.Dispatchers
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
    val initialCredentialState = remember {
        SecureCredentialStorage.loadCredentials(context)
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
    var questionIndex by remember { mutableIntStateOf(0) }

    val initialAnswers = remember(registeredCredentials?.participantId) {
        registeredCredentials?.let { creds ->
            QuestionnaireStorage.loadToday(context, creds.participantId)
        }
    }

    var answers by remember {
        mutableStateOf(initialAnswers ?: List(questions.size) { 0 })
    }

    var submitted by remember {
        mutableStateOf(initialAnswers != null)
    }

    val initialUploadInfo = remember(registeredCredentials?.participantId) {
        registeredCredentials?.let { creds ->
            QuestionnaireStorage.loadUploadStatus(context, creds.participantId)
        } ?: Pair("IDLE", "")
    }
    var uploadStatus by remember { mutableStateOf(initialUploadInfo.first) }
    var uploadMessage by remember { mutableStateOf(initialUploadInfo.second) }
    var isUploading by remember { mutableStateOf(false) }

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
            BehaviouralFeatureExtractor.extractToday(context)
        }
        behaviouralFeatures = features
        screenTimeData = if (features != null) {
            ScreenTimeData(features.totalScreenMinutes, features.appUsageMinutes)
        } else {
            withContext(Dispatchers.IO) {
                ScreenTimeHelper.getTodayScreenTimeData(context)
            }
        }
        metricsLoading = false
    }

    // Automatically refresh screen-time when returning from Settings to app
    DisposableEffect(context) {
        val activity = context as? ComponentActivity
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                refreshScreenTime()
            }
        }
        activity?.lifecycle?.addObserver(observer)
        onDispose {
            activity?.lifecycle?.removeObserver(observer)
        }
    }

    fun triggerUpload(currentAnswers: List<Int>) {
        if (isUploading) return
        val activeCredentials = registeredCredentials
        if (activeCredentials == null) {
            uploadStatus = "FAILED"
            uploadMessage = "Device is not registered. Complete participant registration before uploading."
            return
        }

        val currentScreenData = ScreenTimeHelper.getTodayScreenTimeData(context)

        if (currentScreenData.totalMinutes < 0L) {
            uploadStatus = "FAILED"
            uploadMessage = "Usage access permission required before cloud sync"
            QuestionnaireStorage.saveUploadStatus(
                context,
                activeCredentials.participantId,
                uploadStatus,
                uploadMessage
            )
            return
        }

        isUploading = true
        uploadStatus = "UPLOADING"
        uploadMessage = "Syncing daily record with FedWell cloud..."

        val behaviouralFeatures =
            BehaviouralFeatureExtractor.extractToday(context)

        SupabaseUploader.uploadToday(
            context = context,
            answers = currentAnswers,
            screenMinutes = currentScreenData.totalMinutes,
            appUsage = currentScreenData.appUsageMinutes,
            features = behaviouralFeatures
        ) { success, msg ->
            isUploading = false
            uploadStatus = if (success) "SYNCED" else "FAILED"
            uploadMessage = msg

            QuestionnaireStorage.saveUploadStatus(
                context,
                activeCredentials.participantId,
                uploadStatus,
                msg
            )
        }
    }

    var selectedTab by remember { mutableStateOf("Home") }

    MaterialTheme {
        Scaffold(
            containerColor = Background,
            bottomBar = {
                if (registeredCredentials != null && (page == "Home" || page == "Insights")) {
                    NavigationBar(containerColor = Color.White) {
                        NavigationBarItem(
                            selected = selectedTab == "Home",
                            onClick = { selectedTab = "Home"; page = "Home" },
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
                            onClick = {
                                selectedTab = "Check-in"
                                questionIndex = 0
                                submitted = false
                                page = "Questionnaire"
                            },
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
                            val savedForParticipant = QuestionnaireStorage.loadToday(
                                context,
                                creds.participantId
                            )
                            answers = savedForParticipant ?: List(questions.size) { 0 }
                            submitted = savedForParticipant != null
                            val statusForParticipant = QuestionnaireStorage.loadUploadStatus(
                                context,
                                creds.participantId
                            )
                            uploadStatus = statusForParticipant.first
                            uploadMessage = statusForParticipant.second
                            selectedTab = "Home"
                            page = "Home"
                        }
                    )
                    "Questionnaire" -> QuestionnaireScreen(
                        questionIndex = questionIndex,
                        answers = answers,
                        submitted = submitted,
                        onAnswer = { value ->
                            answers = answers.toMutableList().also {
                                it[questionIndex] = value
                            }
                        },
                        onBack = {
                            if (questionIndex > 0) questionIndex--
                            else page = "Home"
                        },
                        onNext = {
                            if (questionIndex < questions.lastIndex) questionIndex++
                            else submitted = true
                        },
                        onFinish = {
                            val participantId = registeredCredentials?.participantId
                            if (participantId == null) {
                                page = "Registration"
                                return@QuestionnaireScreen
                            }
                            // Always preserve the answers locally first.
                            QuestionnaireStorage.save(
                                context = context,
                                participantId = participantId,
                                answers = answers
                            )
                            submitted = true
                            triggerUpload(answers)
                            page = "Home"
                            selectedTab = "Home"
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
                        onStart = {
                            questionIndex = 0
                            submitted = false
                            page = "Questionnaire"
                        }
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
                        onStart = {
                            questionIndex = 0
                            submitted = false
                            page = "Questionnaire"
                            selectedTab = "Check-in"
                        },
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
                        if (uploadStatus == "FAILED" && !isUploading) {
                            Spacer(Modifier.width(8.dp))
                            TextButton(
                                onClick = onRetryUpload,
                                shape = RoundedCornerShape(10.dp)
                            ) {
                                Text("Retry", fontWeight = FontWeight.Bold, color = Blue)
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
    onAnswer: (Int) -> Unit,
    onBack: () -> Unit,
    onNext: () -> Unit,
    onFinish: () -> Unit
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
            Text("Thank you for contributing to the research.", color = Muted)
            Spacer(Modifier.height(24.dp))
            ScoreTile("Habitual checking", habitual)
            ScoreTile("Perceived overuse", overuse)
            ScoreTile("State FoMO", fomo)
            Spacer(Modifier.height(20.dp))
            Text(
                "These are exploratory scores from this draft questionnaire, not a clinical assessment.",
                color = Muted, fontSize = 12.sp
            )
            Spacer(Modifier.height(24.dp))
            Button(onClick = onFinish, modifier = Modifier.fillMaxWidth().height(54.dp)) {
                Text("Back to dashboard")
            }
        }
    } else {
        val q = questions[questionIndex]
        val answeredCount = answers.count { it > 0 }
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(horizontal = 22.dp, vertical = 20.dp)
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBack) {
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
                        .clickable { onAnswer(value) },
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
                        onClick = onBack, modifier = Modifier.weight(1f).height(52.dp),
                        shape = RoundedCornerShape(15.dp)
                    ) { Text("Back") }
                }
                Button(
                    onClick = onNext,
                    enabled = answers[questionIndex] > 0,
                    modifier = Modifier.weight(1.5f).height(52.dp),
                    shape = RoundedCornerShape(15.dp)
                ) {
                    Text(if (questionIndex == questions.lastIndex) "Submit" else "Next")
                    Spacer(Modifier.width(6.dp))
                    Icon(Icons.Default.ArrowForward, null)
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
private object QuestionnaireStorage {
    private const val PREFS = "digital_wellbeing_prefs"
    private const val KEY_ANSWERS = "daily_answers"
    private const val KEY_DATE = "submission_date"
    private const val KEY_PARTICIPANT_ID = "submission_participant_id"
    private const val KEY_UPLOAD_STATUS = "daily_upload_status"
    private const val KEY_UPLOAD_MESSAGE = "daily_upload_message"
    private const val KEY_UPLOAD_DATE = "daily_upload_date"
    private const val KEY_UPLOAD_PARTICIPANT_ID = "daily_upload_participant_id"

    fun save(context: Context, participantId: String, answers: List<Int>) {
        val today = java.text.SimpleDateFormat(
            "yyyy-MM-dd",
            java.util.Locale.US
        ).format(java.util.Date())

        val json = JSONArray()
        answers.forEach { json.put(it) }

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_ANSWERS, json.toString())
            .putString(KEY_DATE, today)
            .putString(KEY_PARTICIPANT_ID, participantId)
            .apply()
    }

    fun loadToday(context: Context, participantId: String): List<Int>? {
        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        val today = java.text.SimpleDateFormat(
            "yyyy-MM-dd",
            java.util.Locale.US
        ).format(java.util.Date())

        if (prefs.getString(KEY_PARTICIPANT_ID, null) != participantId) return null
        if (prefs.getString(KEY_DATE, null) != today) return null

        val raw = prefs.getString(KEY_ANSWERS, null) ?: return null

        return try {
            val json = JSONArray(raw)
            if (json.length() != 9) return null

            List(9) { index -> json.getInt(index) }
                .takeIf { values -> values.all { it in 1..5 } }
        } catch (_: Exception) {
            null
        }
    }

    fun saveUploadStatus(
        context: Context,
        participantId: String,
        status: String,
        message: String
    ) {
        val today = java.text.SimpleDateFormat(
            "yyyy-MM-dd",
            java.util.Locale.US
        ).format(java.util.Date())

        context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
            .edit()
            .putString(KEY_UPLOAD_STATUS, status)
            .putString(KEY_UPLOAD_MESSAGE, message)
            .putString(KEY_UPLOAD_DATE, today)
            .putString(KEY_UPLOAD_PARTICIPANT_ID, participantId)
            .apply()
    }

    fun loadUploadStatus(context: Context, participantId: String): Pair<String, String> {
        val prefs = context.getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val today = java.text.SimpleDateFormat(
            "yyyy-MM-dd",
            java.util.Locale.US
        ).format(java.util.Date())

        if (prefs.getString(KEY_UPLOAD_PARTICIPANT_ID, null) != participantId ||
            prefs.getString(KEY_UPLOAD_DATE, null) != today
        ) {
            return Pair("IDLE", "")
        }

        val status = prefs.getString(KEY_UPLOAD_STATUS, "IDLE") ?: "IDLE"
        val message = prefs.getString(KEY_UPLOAD_MESSAGE, "") ?: ""
        return Pair(status, message)
    }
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

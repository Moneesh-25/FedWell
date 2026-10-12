
package com.moneesh.digitalwellbeing

import android.content.Context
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
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Insights
import androidx.compose.material.icons.filled.Smartphone
import androidx.compose.material.icons.filled.WaterDrop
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
    var page by remember { mutableStateOf("Home") }
    var questionIndex by remember { mutableIntStateOf(0) }

    val savedAnswers = remember {
        QuestionnaireStorage.loadToday(context)
    }

    var answers by remember {
        mutableStateOf(savedAnswers ?: List(questions.size) { 0 })
    }

    var submitted by remember {
        mutableStateOf(savedAnswers != null)
    }

    var selectedTab by remember { mutableStateOf("Home") }

    MaterialTheme {
        Scaffold(
            containerColor = Background,
            bottomBar = {
                if (page == "Home" || page == "Insights") {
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
                                    QuestionnaireStorage.save(
                                        context = context,
                                        answers = answers
                                    )
                                    page = "Home"
                                    selectedTab = "Home"
                                }

                            )
                            "Insights" -> InsightsScreen(
                                answers = answers,
                                submitted = submitted,
                                onStart = {
                                    questionIndex = 0
                                    submitted = false
                                    page = "Questionnaire"
                                }
                            )

                else -> HomeScreen(
                    submitted = submitted,
                    answers = answers,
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
        submitted: Boolean,
        answers: List<Int>,
        onStart: () -> Unit,
        onInsights: () -> Unit,
        onUsageAccess: () -> Unit
    ) {
        val context = LocalContext.current

        var screenTimeMinutes by remember {
            mutableStateOf(-1L)
        }

        LaunchedEffect(Unit) {
            screenTimeMinutes =
                ScreenTimeHelper.getTodayScreenTimeMinutes(context)
        }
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
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Surface(shape = RoundedCornerShape(14.dp), color = Color.White.copy(alpha = 0.16f)) {
                            Icon(
                                Icons.Default.WaterDrop,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.padding(10.dp).size(25.dp)
                            )
                        }
                        Spacer(Modifier.width(10.dp))
                        Column {
                            Text("DIGITAL WELLBEING", color = Color.White.copy(alpha = .8f),
                                fontSize = 12.sp, fontWeight = FontWeight.Bold)
                            Text("Daily balance", color = Color.White, fontSize = 22.sp,
                                fontWeight = FontWeight.Bold)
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
                                    "Connect your phone usage data",
                                    color = Color.White.copy(alpha = .8f),
                                    fontSize = 12.sp
                                )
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
        answers: List<Int>,
        submitted: Boolean,
        onStart: () -> Unit
    ) {
        Column(
            modifier = Modifier.fillMaxSize().verticalScroll(rememberScrollState())
                .padding(22.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text("Your insights", color = Navy, fontSize = 28.sp, fontWeight = FontWeight.Bold)
            Text("A clear view of your digital wellbeing data.", color = Muted)
            Card(colors = CardDefaults.cardColors(containerColor = Color.White),
                shape = RoundedCornerShape(22.dp)) {
                Column(Modifier.padding(20.dp)) {
                    Text("SCREEN TIME", color = Blue, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                    Spacer(Modifier.height(10.dp))
                    Text("Not available yet", color = Navy, fontWeight = FontWeight.Bold, fontSize = 22.sp)
                    Text("We'll connect Android usage statistics next.", color = Muted, fontSize = 13.sp)
                }
            }
            Text("Questionnaire summary", color = Navy, fontSize = 20.sp, fontWeight = FontWeight.Bold)
            if (submitted) {
                ScoreTile("Habitual checking", score(answers, 0))
                ScoreTile("Perceived overuse", score(answers, 3))
                ScoreTile("State FoMO", score(answers, 6))
            } else {
                Text("Complete your first check-in to see your scores here.", color = Muted)
                Button(onClick = onStart, modifier = Modifier.fillMaxWidth()) {
                    Text("Start check-in")
                }
            }
            Text(
                "Scores are exploratory and should not be interpreted as a diagnosis.",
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

    fun save(context: Context, answers: List<Int>) {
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
            .apply()
    }

    fun loadToday(context: Context): List<Int>? {
        val prefs = context.getSharedPreferences(
            PREFS,
            Context.MODE_PRIVATE
        )

        val today = java.text.SimpleDateFormat(
            "yyyy-MM-dd",
            java.util.Locale.US
        ).format(java.util.Date())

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
}
package lt.romeo.visualtimer

import android.Manifest
import android.app.Activity
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.WindowManager
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Edit
import androidx.compose.material.icons.filled.Keyboard
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.TouchApp
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.delay
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        TimerStore.init(this)
        AlarmScheduler.rescheduleAll(this)
        setContent { VisualTimerApp() }
    }
}

private sealed interface Screen {
    data object List : Screen
    data object Create : Screen
    data class Detail(val id: Long) : Screen
    data class Edit(val id: Long) : Screen
}

/* ------------------------------ Theme ------------------------------ */

private val DarkScheme = darkColorScheme(
    primary = Color(0xFFE5484D),
    onPrimary = Color.White,
    primaryContainer = Color(0xFF4A1E22),
    onPrimaryContainer = Color(0xFFFFD3D3),
    secondary = Color(0xFF7DD3C8),
    background = Color(0xFF0F1319),
    onBackground = Color(0xFFF2F4F8),
    surface = Color(0xFF171D27),
    onSurface = Color(0xFFF2F4F8),
    surfaceVariant = Color(0xFF232C3C),
    onSurfaceVariant = Color(0xFFB7C0CF),
    error = Color(0xFFFF8A80),
    errorContainer = Color(0xFF4A1E1E),
)

private val LightScheme = lightColorScheme(
    primary = Color(0xFFC62828),
    onPrimary = Color.White,
    primaryContainer = Color(0xFFFFDAD4),
    onPrimaryContainer = Color(0xFF5C1410),
    secondary = Color(0xFF006A60),
    background = Color(0xFFF7F3EC),
    onBackground = Color(0xFF1A1C1E),
    surface = Color.White,
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFEEE7D9),
    onSurfaceVariant = Color(0xFF5B6169),
    error = Color(0xFFBA1A1A),
    errorContainer = Color(0xFFFFDAD6),
)

@Composable
private fun VisualTimerApp() {
    val context = LocalContext.current
    MaterialTheme(colorScheme = if (isSystemInDarkTheme()) DarkScheme else LightScheme) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) { AppContent() }
    }
    val notifLauncher = rememberLauncherForActivityResult(ActivityResultContracts.RequestPermission()) {}
    LaunchedEffect(Unit) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            notifLauncher.launch(Manifest.permission.POST_NOTIFICATIONS)
        }
        // Expired timers are removed by AlarmReceiver when their alarm fires;
        // never silently drop them here (device may have been off past the end).
    }
}

@Composable
private fun AppContent() {
    val context = LocalContext.current
    val timers by TimerStore.timers.collectAsState()
    val ringingAlerts by AlertState.alerts.collectAsState()
    val ringingAlert = ringingAlerts.lastOrNull()
    var now by remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) {
        while (true) {
            // Fast tick only while some timer is in its final minute (millisecond display).
            val now0 = System.currentTimeMillis()
            val soon = TimerStore.all().any { t ->
                !t.isPaused && t.endAtMillis - now0 in 1..60_000L
            }
            delay(if (soon) 16 else 200)
            now = System.currentTimeMillis()
        }
    }
    var screen by remember { mutableStateOf<Screen>(Screen.List) }

    fun cancelTimer(t: TimerItem) {
        AlarmScheduler.cancel(context, t)
        TimerStore.remove(context, t.id)
        TimerNotifier.refresh(context)
    }

    fun pauseTimer(t: TimerItem) {
        AlarmScheduler.cancel(context, t)
        TimerStore.upsert(context, t.copy(pausedRemainingMillis = t.remainingAt(System.currentTimeMillis())))
        TimerNotifier.refresh(context)
    }

    fun resumeTimer(t: TimerItem) {
        val rem = t.pausedRemainingMillis ?: return
        val resumed = t.copy(endAtMillis = System.currentTimeMillis() + rem, pausedRemainingMillis = null)
        TimerStore.upsert(context, resumed)
        AlarmScheduler.schedule(context, resumed)
        TimerNotifier.refresh(context)
    }

    when (val s = screen) {
        is Screen.List -> TimerListScreen(
            timers = timers, now = now,
            ringingAlert = ringingAlert,
            onStopRinging = { AlertService.stopAll(context) },
            onSnoozeRinging = { a -> AlertService.snooze(context, a) },
            onOpen = { screen = Screen.Detail(it) },
            onCreate = { screen = Screen.Create },
            onEdit = { screen = Screen.Edit(it) },
            onPauseResume = { t -> if (t.isPaused) resumeTimer(t) else pauseTimer(t) },
            onCancel = { cancelTimer(it) },
        )
        is Screen.Create -> CreateTimerScreen(
            onBack = { screen = Screen.List },
            onCreated = { timer ->
                TimerStore.upsert(context, timer)
                AlarmScheduler.schedule(context, timer)
                TimerNotifier.refresh(context)
                screen = Screen.List
            },
        )
        is Screen.Detail -> {
            val timer = timers.firstOrNull { it.id == s.id }
            if (timer == null) {
                LaunchedEffect(s.id) { screen = Screen.List }
            } else {
                TimerDetailScreen(
                    timer = timer, now = now,
                    onBack = { screen = Screen.List },
                    onEdit = { screen = Screen.Edit(timer.id) },
                    onPauseResume = { if (timer.isPaused) resumeTimer(timer) else pauseTimer(timer) },
                    onAdd5Min = {
                        val updated = if (timer.isPaused) {
                            timer.copy(
                                pausedRemainingMillis = (timer.pausedRemainingMillis ?: 0L) + 300_000L,
                                totalMillis = timer.totalMillis + 300_000L,
                            )
                        } else {
                            timer.copy(
                                endAtMillis = timer.endAtMillis + 300_000L,
                                totalMillis = timer.totalMillis + 300_000L,
                            )
                        }
                        TimerStore.upsert(context, updated)
                        if (!updated.isPaused) AlarmScheduler.schedule(context, updated)
                        TimerNotifier.refresh(context)
                        Toast.makeText(context, "Pridėta 5 min", Toast.LENGTH_SHORT).show()
                    },
                    onCancel = {
                        cancelTimer(timer)
                        screen = Screen.List
                    },
                )
            }
        }
        is Screen.Edit -> {
            val timer = timers.firstOrNull { it.id == s.id }
            if (timer == null) {
                LaunchedEffect(s.id) { screen = Screen.List }
            } else {
                EditTimerScreen(
                    timer = timer,
                    onBack = { screen = Screen.Detail(timer.id) },
                    onSave = { updated ->
                        TimerStore.upsert(context, updated)
                        if (!updated.isPaused) AlarmScheduler.schedule(context, updated)
                        TimerNotifier.refresh(context)
                        screen = Screen.Detail(timer.id)
                    },
                )
            }
        }
    }
}

/* ------------------------------- List ------------------------------- */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimerListScreen(
    timers: List<TimerItem>,
    now: Long,
    ringingAlert: RingingAlert?,
    onStopRinging: () -> Unit,
    onSnoozeRinging: (RingingAlert) -> Unit,
    onOpen: (Long) -> Unit,
    onCreate: () -> Unit,
    onEdit: (Long) -> Unit,
    onPauseResume: (TimerItem) -> Unit,
    onCancel: (TimerItem) -> Unit,
) {
    val context = LocalContext.current
    val exactAllowed = remember { AlarmScheduler.canExactAlarm(context) }
    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Text("Laikmačiai", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.background
                ),
            )
        },
        floatingActionButton = {
            if (timers.isNotEmpty()) {
                ExtendedFloatingActionButton(
                    onClick = onCreate,
                    containerColor = MaterialTheme.colorScheme.primary,
                    contentColor = MaterialTheme.colorScheme.onPrimary,
                    icon = { Icon(Icons.Filled.Add, contentDescription = null) },
                    text = { Text("Naujas", fontWeight = FontWeight.SemiBold) },
                )
            }
        },
    ) { padding ->
        Column(Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)) {
            if (!exactAllowed) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text(
                            "Tiksliam suveikimui uždarius programą reikia leidimo „Tikslūs žadintuvai“.",
                            style = MaterialTheme.typography.titleSmall,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        Text(
                            "Be jo signalas gali vėluoti.",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onErrorContainer,
                        )
                        TextButton(onClick = {
                            val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                                .setData(Uri.parse("package:${context.packageName}"))
                            try { context.startActivity(intent) } catch (_: Exception) { }
                        }) { Text("Atidaryti nustatymus") }
                    }
                }
            }
            if (ringingAlert != null) {
                Card(
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.primary),
                    shape = RoundedCornerShape(16.dp),
                    modifier = Modifier.fillMaxWidth().padding(bottom = 12.dp),
                ) {
                    Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text(
                            "🔔 Skamba: ${ringingAlert.label.ifBlank { "Laikmatis" }}",
                            style = MaterialTheme.typography.titleMedium,
                            fontWeight = FontWeight.Bold,
                            color = MaterialTheme.colorScheme.onPrimary,
                        )
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Button(
                                onClick = onStopRinging,
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.buttonColors(
                                    containerColor = MaterialTheme.colorScheme.onPrimary,
                                    contentColor = MaterialTheme.colorScheme.primary,
                                ),
                            ) { Text("Sustabdyti", fontWeight = FontWeight.Bold) }
                            OutlinedButton(
                                onClick = { onSnoozeRinging(ringingAlert) },
                                modifier = Modifier.weight(1f),
                                colors = ButtonDefaults.outlinedButtonColors(
                                    contentColor = MaterialTheme.colorScheme.onPrimary,
                                ),
                            ) { Text("Atidėti 5 min.") }
                        }
                    }
                }
            }
            if (timers.isEmpty()) {
                Column(
                    Modifier.fillMaxSize().padding(bottom = 90.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.Center,
                ) {
                    TimerDisc(fraction = 0.72f, paused = false, size = 110.dp)
                    Spacer(Modifier.height(20.dp))
                    Text(
                        "Nėra aktyvių laikmačių",
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                    )
                    Spacer(Modifier.height(6.dp))
                    Text(
                        "Nustatyk trukmę arba tikslų laiką.",
                        textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Spacer(Modifier.height(18.dp))
                    Button(onClick = onCreate) {
                        Icon(Icons.Filled.Add, contentDescription = null)
                        Spacer(Modifier.width(6.dp))
                        Text("Sukurti laikmatį")
                    }
                }
            } else {
                LazyColumn(
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(bottom = 96.dp),
                ) {
                    items(timers, key = { it.id }) { t ->
                        Card(
                            onClick = { onOpen(t.id) },
                            shape = RoundedCornerShape(20.dp),
                            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                            elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(14.dp)) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    TimerDisc(fraction = t.fractionAt(now), paused = t.isPaused, size = 58.dp)
                                    Spacer(Modifier.width(14.dp))
                                    Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                                        Text(
                                            t.label.ifBlank { "Laikmatis" },
                                            style = MaterialTheme.typography.titleMedium,
                                            fontWeight = FontWeight.SemiBold,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                        Text(
                                            if (t.isPaused) "Pristabdyta"
                                            else "Iki " + TimeCalc.formatTarget(t.endAtMillis, now),
                                            style = MaterialTheme.typography.bodySmall,
                                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                                            maxLines = 1,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    FittedText(
                                        text = TimeCalc.formatRemaining(t.remainingAt(now), showMillis = true) +
                                            if (t.isPaused) "  • pristabdyta" else "",
                                        modifier = Modifier.weight(1f),
                                        baseSize = if (t.remainingAt(now) < 60_000)
                                            MaterialTheme.typography.titleMedium.fontSize
                                        else MaterialTheme.typography.titleLarge.fontSize,
                                        color = if (t.isPaused) MaterialTheme.colorScheme.onSurfaceVariant
                                        else MaterialTheme.colorScheme.onSurface,
                                    )
                                    IconButton(onClick = { onEdit(t.id) }) {
                                        Icon(
                                            Icons.Filled.Edit,
                                            contentDescription = "Redaguoti",
                                            tint = MaterialTheme.colorScheme.onSurfaceVariant,
                                        )
                                    }
                                    FilledTonalIconButton(onClick = { onPauseResume(t) }) {
                                        Icon(
                                            if (t.isPaused) Icons.Filled.PlayArrow else Icons.Filled.Pause,
                                            contentDescription = if (t.isPaused) "Tęsti" else "Pristabdyti",
                                        )
                                    }
                                    IconButton(onClick = { onCancel(t) }) {
                                        Icon(
                                            Icons.Filled.Delete,
                                            contentDescription = "Atšaukti",
                                            tint = MaterialTheme.colorScheme.error,
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }
}

/* ------------------------------ Create ------------------------------ */

private enum class CreateMode(val title: String) { Duration("Trukmė"), Until("Iki laiko") }

/** Standard duration presets in minutes (1, 2, 3, 5, 10, 15, 20, 30). */
private val DURATION_PRESETS_MIN = listOf(1L, 2L, 3L, 5L, 10L, 15L, 20L, 30L)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun DurationPresets(selectedMinutes: Long?, onSelect: (Long) -> Unit) {
    Row(
        horizontalArrangement = Arrangement.spacedBy(8.dp),
        modifier = Modifier.horizontalScroll(rememberScrollState()),
    ) {
        DURATION_PRESETS_MIN.forEach { minutes ->
            val selected = selectedMinutes == minutes
            FilterChip(
                selected = selected,
                onClick = { onSelect(minutes) },
                label = {
                    Text(
                        "$minutes min.",
                        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
                    )
                },
            )
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun CreateTimerScreen(
    onBack: () -> Unit,
    onCreated: (TimerItem) -> Unit,
) {
    val context = LocalContext.current
    var mode by remember { mutableStateOf(CreateMode.Duration) }
    var label by remember { mutableStateOf("") }

    var dDays by remember { mutableStateOf("0") }
    var dHours by remember { mutableStateOf("0") }
    var dMin by remember { mutableStateOf("5") }
    var dSec by remember { mutableStateOf("0") }

    val nowLocal = remember { TimeCalc.toLocalDateTime(System.currentTimeMillis()) }
    var selectedDate by remember { mutableStateOf(nowLocal.toLocalDate()) }
    val defaultTime = remember { nowLocal.toLocalTime().plusHours(1) }
    var tHour by remember { mutableStateOf(defaultTime.hour.toString().padStart(2, '0')) }
    var tMin by remember { mutableStateOf(defaultTime.minute.toString().padStart(2, '0')) }
    var tSec by remember { mutableStateOf("00") }
    var showDatePicker by remember { mutableStateOf(false) }
    var showPastDialog by remember { mutableStateOf(false) }
    var pendingTimer by remember { mutableStateOf<TimerItem?>(null) }
    var pendingIsDuration by remember { mutableStateOf(false) }
    var showExactDialog by remember { mutableStateOf(false) }
    // Quick digit entry: duration as DDHHMM (000115 -> 0 d 1 v 15 min),
    // target time as HHMMSS (001350 -> 00:13:50).
    var quick by remember { mutableStateOf(false) }
    var qDur by remember { mutableStateOf("") }
    var qTime by remember { mutableStateOf("") }

    fun parseTime(): LocalTime? {
        val h = tHour.toIntOrNull() ?: return null
        val m = tMin.toIntOrNull() ?: return null
        val s = tSec.toIntOrNull() ?: return null
        if (h !in 0..23 || m !in 0..59 || s !in 0..59) return null
        return LocalTime.of(h, m, s)
    }

    /** Quick duration (microwave style): digits fill seconds, minutes, hours, days from the right. */
    fun parseQuickDuration(digits: String = qDur): LongArray? {
        val d = digits.filter(Char::isDigit).take(8)
        if (d.isEmpty() || d.all { it == '0' }) return null
        val ss = d.takeLast(2).toInt()
        val mm = d.dropLast(2).takeLast(2).ifEmpty { "0" }.toInt()
        val hh = d.dropLast(4).takeLast(2).ifEmpty { "0" }.toInt()
        val dd = d.dropLast(6).ifEmpty { "0" }.toLong()
        if (ss > 59 || mm > 59) return null
        return longArrayOf(dd, hh.toLong(), mm.toLong(), ss.toLong())
    }

    /** Quick target time: digits fill seconds, minutes, hours from the right. */
    fun parseQuickTime(digits: String = qTime): LocalTime? {
        val d = digits.filter(Char::isDigit).take(6)
        if (d.isEmpty()) return null
        val ss = d.takeLast(2).padStart(2, '0').toInt()
        val mm = d.dropLast(2).takeLast(2).ifEmpty { "0" }.toInt()
        val hh = d.dropLast(4).ifEmpty { "0" }.toInt()
        if (hh !in 0..23 || mm !in 0..59 || ss !in 0..59) return null
        return LocalTime.of(hh, mm, ss)
    }

    /** Push parsed quick digits into the stepper fields of the active mode (live while typing). */
    fun syncQuickToSteppers(forDuration: Boolean) {
        if (forDuration) {
            parseQuickDuration()?.let { d ->
                dDays = d[0].toString(); dHours = d[1].toString()
                dMin = d[2].toString(); dSec = d[3].toString()
            }
        } else {
            parseQuickTime()?.let { t ->
                tHour = t.hour.toString().padStart(2, '0')
                tMin = t.minute.toString().padStart(2, '0')
                tSec = t.second.toString().padStart(2, '0')
            }
        }
    }

    fun onQuickDurInput(v: String) {
        qDur = v.filter(Char::isDigit).take(8)
        if (qDur.isEmpty()) {
            dDays = "0"; dHours = "0"; dMin = "0"; dSec = "0"
        } else {
            parseQuickDuration(qDur)?.let { d ->
                dDays = d[0].toString(); dHours = d[1].toString()
                dMin = d[2].toString(); dSec = d[3].toString()
            }
        }
    }

    fun onQuickTimeInput(v: String) {
        qTime = v.filter(Char::isDigit).take(6)
        if (qTime.isNotEmpty()) {
            parseQuickTime(qTime)?.let { t ->
                tHour = t.hour.toString().padStart(2, '0')
                tMin = t.minute.toString().padStart(2, '0')
                tSec = t.second.toString().padStart(2, '0')
            }
        }
    }

    /** Build microwave digit string from stepper values, e.g. 0d 0v 5min 0s -> "500". */
    fun digitsFromSteppers(): String {
        val raw = "%d%02d%02d%02d".format(
            dDays.toLongOrNull() ?: 0, dHours.toLongOrNull() ?: 0,
            dMin.toLongOrNull() ?: 0, dSec.toLongOrNull() ?: 0,
        )
        return raw.trimStart('0')
    }

    fun digitsFromTimeSteppers(): String {
        val raw = "%02d%02d%02d".format(
            tHour.toIntOrNull() ?: 0, tMin.toIntOrNull() ?: 0, tSec.toIntOrNull() ?: 0,
        )
        return raw.trimStart('0')
    }

    /** Effective duration (days, hours, minutes, seconds) from steppers or quick entry. */
    fun effDuration(): LongArray {
        if (quick) return parseQuickDuration() ?: longArrayOf(0, 0, 0, 0)
        return longArrayOf(
            dDays.toLongOrNull() ?: 0, dHours.toLongOrNull() ?: 0,
            dMin.toLongOrNull() ?: 0, dSec.toLongOrNull() ?: 0,
        )
    }

    fun effTime(): LocalTime? = if (quick) parseQuickTime() else parseTime()

    fun applyDurationPreset(minutes: Long) {
        dDays = "0"; dHours = "0"; dMin = minutes.toString(); dSec = "0"
        qDur = "${minutes}00" // microwave digits, e.g. 5 min -> "500"
    }

    fun selectedPresetMinutes(): Long? {
        val d = effDuration()
        val total = TimeCalc.durationMillis(d[0], d[1], d[2], d[3])
        return DURATION_PRESETS_MIN.firstOrNull { total == it * 60_000L }
    }

    fun buildTimer(endAt: Long): TimerItem {
        val now = System.currentTimeMillis()
        return TimerItem(
            id = now * 1000 + (0..999).random(),
            label = label.trim(),
            endAtMillis = endAt,
            totalMillis = (endAt - now).coerceAtLeast(0L),
            createdAtMillis = now,
        )
    }

    fun startWith(timer: TimerItem, isDuration: Boolean = false) {
        if (!AlarmScheduler.canExactAlarm(context)) {
            pendingTimer = timer
            pendingIsDuration = isDuration
            showExactDialog = true
        } else {
            onCreated(timer)
        }
    }

    fun confirmPending() {
        val t = pendingTimer ?: return
        pendingTimer = null
        onCreated(
            if (pendingIsDuration) t.copy(endAtMillis = System.currentTimeMillis() + t.totalMillis) else t
        )
    }

    fun onStartPressed() {
        when (mode) {
            CreateMode.Duration -> {
                val d = effDuration()
                val total = TimeCalc.durationMillis(d[0], d[1], d[2], d[3])
                if (total <= 0) {
                    Toast.makeText(context, "Įvesk trukmę, didesnę nei 0", Toast.LENGTH_SHORT).show()
                    return
                }
                startWith(buildTimer(System.currentTimeMillis() + total), isDuration = true)
            }
            CreateMode.Until -> {
                val time = effTime() ?: run {
                    Toast.makeText(context, "Netinkamas laikas", Toast.LENGTH_SHORT).show()
                    return
                }
                val target = TimeCalc.atDateTime(selectedDate, time)
                val now = System.currentTimeMillis()
                val today = TimeCalc.toLocalDateTime(now).toLocalDate()
                if (target <= now && selectedDate == today) {
                    showPastDialog = true
                } else if (target <= now) {
                    Toast.makeText(context, "Pasirinktas laikas jau praėjo", Toast.LENGTH_SHORT).show()
                } else {
                    startWith(buildTimer(target))
                }
            }
        }
    }

    val nowTick = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(500); nowTick.value = System.currentTimeMillis() } }

    data class Preview(val headline: String, val subline: String, val isWarning: Boolean)
    val preview: Preview = when (mode) {
        CreateMode.Duration -> {
            val d = effDuration()
            val total = TimeCalc.durationMillis(d[0], d[1], d[2], d[3])
            if (total <= 0) Preview("Įvesk trukmę", "Trukmė turi būti didesnė nei 0", true)
            else Preview(
                "Liko ${TimeCalc.formatRemaining(total)}",
                "Tikslas: ${TimeCalc.formatTarget(System.currentTimeMillis() + total, nowTick.value)}",
                false,
            )
        }
        CreateMode.Until -> {
            val time = effTime()
            if (time == null) Preview("Netinkamas laikas", "Patikrink valandas, minutes ir sekundes", true)
            else {
                val target = TimeCalc.atDateTime(selectedDate, time)
                if (target <= nowTick.value) Preview(
                    "Šis laikas jau praėjo",
                    "Paleidžiant paklausiu: rytoj ar kita data",
                    true,
                )
                else Preview(
                    "Liko ${TimeCalc.formatRemaining(target - nowTick.value)}",
                    "Tikslas: ${TimeCalc.formatTarget(target, nowTick.value)}",
                    false,
                )
            }
        }
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Naujas laikmatis", fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Atgal")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                CreateMode.entries.forEachIndexed { idx, m ->
                    SegmentedButton(
                        selected = mode == m, onClick = { mode = m },
                        shape = SegmentedButtonDefaults.itemShape(idx, CreateMode.entries.size),
                    ) { Text(m.title, fontWeight = if (mode == m) FontWeight.Bold else FontWeight.Normal) }
                }
            }

            OutlinedTextField(
                value = label, onValueChange = { label = it },
                label = { Text("Pavadinimas, pvz. Traukinys") },
                placeholder = { Text("Neprivaloma") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
            )

            SectionCard(
                title = if (mode == CreateMode.Duration) "⏳ Trukmė" else "🎯 Tikslas iki",
                action = {
                    FilledTonalButton(
                        onClick = {
                            if (!quick) {
                                // Steppers -> digits: 0d 0v 5min 0s becomes "500".
                                qDur = digitsFromSteppers()
                                qTime = digitsFromTimeSteppers()
                            } else {
                                // Digits -> steppers: "1504" becomes 15 min 04 s.
                                syncQuickToSteppers(forDuration = mode == CreateMode.Duration)
                            }
                            quick = !quick
                        },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(38.dp),
                    ) {
                        Icon(
                            if (quick) Icons.Filled.TouchApp else Icons.Filled.Keyboard,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (quick) "Mygtukai" else "Skaitmenys",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
            ) {
                if (mode == CreateMode.Duration) {
                    DurationPresets(selectedPresetMinutes()) { applyDurationPreset(it) }
                    Spacer(Modifier.height(10.dp))
                    if (quick) {
                        QuickDigitField(
                            value = qDur,
                            onValue = { onQuickDurInput(it) },
                            placeholder = "pvz. 300",
                            maxLen = 8,
                            parsed = parseQuickDuration()?.let { d ->
                                "${d[0]} d. ${d[1]} val. ${d[2]} min. ${d[3]} sek."
                            },
                            hint = "3 → 3 s, 300 → 3 min, 3001500 → 3 d 15 min",
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            NumberStepper("dienos", dDays, { dDays = it }, Modifier.weight(1f))
                            NumberStepper("valandos", dHours, { dHours = it }, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            NumberStepper("minutės", dMin, { dMin = it }, Modifier.weight(1f))
                            NumberStepper("sekundės", dSec, { dSec = it }, Modifier.weight(1f))
                        }
                    }
                } else {
                    val today = LocalDate.now(ZoneId.systemDefault())
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(0, 1, 2, 3, 7).forEach { off ->
                            val date = today.plusDays(off.toLong())
                            FilterChip(
                                selected = selectedDate == date,
                                onClick = { selectedDate = date },
                                label = {
                                    Text(
                                        when (off) {
                                            0 -> "Šiandien"; 1 -> "Rytoj"; else -> "+$off d."
                                        },
                                        fontWeight = if (selectedDate == date) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            "📅 " + selectedDate.format(
                                DateTimeFormatter.ofPattern("yyyy-MM-dd (EEEE)", Locale("lt"))
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (quick) {
                        QuickDigitField(
                            value = qTime,
                            onValue = { onQuickTimeInput(it) },
                            placeholder = "pvz. 001350",
                            maxLen = 6,
                            parsed = parseQuickTime()?.format(
                                DateTimeFormatter.ofPattern("HH:mm:ss")
                            ),
                            hint = "001350 → 00:13:50",
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                            NumberStepper("valandos", tHour, { tHour = it }, Modifier.weight(1f), maxLen = 2)
                            NumberStepper("minutės", tMin, { tMin = it }, Modifier.weight(1f), maxLen = 2)
                            NumberStepper("sekundės", tSec, { tSec = it }, Modifier.weight(1f), maxLen = 2)
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (preview.isWarning) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.primaryContainer
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (preview.isWarning) "⚠️" else "🔔", fontSize = 28.sp)
                    Spacer(Modifier.width(12.dp))
                    Column {
                        Text(
                            preview.headline,
                            style = MaterialTheme.typography.titleLarge,
                            fontWeight = FontWeight.Bold,
                            color = if (preview.isWarning) MaterialTheme.colorScheme.onErrorContainer
                            else MaterialTheme.colorScheme.onPrimaryContainer,
                        )
                        Text(
                            preview.subline,
                            style = MaterialTheme.typography.bodyMedium,
                            color = (if (preview.isWarning) MaterialTheme.colorScheme.onErrorContainer
                            else MaterialTheme.colorScheme.onPrimaryContainer).copy(alpha = 0.8f),
                        )
                    }
                }
            }

            Button(
                onClick = { onStartPressed() },
                modifier = Modifier.fillMaxWidth().height(58.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                Text("▶  Paleisti laikmatį", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = state.selectedDateMillis
                    if (ms != null) {
                        selectedDate = java.time.Instant.ofEpochMilli(ms)
                            .atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    showDatePicker = false
                }) { Text("Gerai") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Atšaukti") } },
        ) { DatePicker(state = state) }
    }

    if (showPastDialog) {
        AlertDialog(
            onDismissRequest = { showPastDialog = false },
            title = { Text("Laikas šiandien jau praėjo") },
            text = { Text("Skaičiuoti iki to paties laiko rytoj, ar pasirinkti kitą datą?") },
            confirmButton = {
                TextButton(onClick = {
                    showPastDialog = false
                    val time = parseTime() ?: return@TextButton
                    val tomorrow = LocalDate.now(ZoneId.systemDefault()).plusDays(1)
                    startWith(buildTimer(TimeCalc.atDateTime(tomorrow, time)))
                }) { Text("Rytoj tuo laiku") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { showPastDialog = false; showDatePicker = true }) { Text("Kita data") }
                    TextButton(onClick = { showPastDialog = false }) { Text("Atšaukti") }
                }
            },
        )
    }

    if (showExactDialog) {
        AlertDialog(
            onDismissRequest = { showExactDialog = false },
            title = { Text("Tikslūs žadintuvai neleidžiami") },
            text = { Text("Be šio leidimo signalas, esant uždarytai programai, gali vėluoti. Paleisti vis tiek, ar atidaryti nustatymus ir leisti?") },
            confirmButton = {
                TextButton(onClick = {
                    showExactDialog = false
                    val intent = Intent(Settings.ACTION_REQUEST_SCHEDULE_EXACT_ALARM)
                        .setData(Uri.parse("package:${context.packageName}"))
                    try { context.startActivity(intent) } catch (_: Exception) { }
                    confirmPending()
                }) { Text("Atidaryti nustatymus") }
            },
            dismissButton = {
                TextButton(onClick = {
                    showExactDialog = false
                    confirmPending()
                }) { Text("Paleisti vis tiek") }
            },
        )
    }
}

@Composable
private fun SectionCard(
    title: String,
    action: @Composable (() -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    Card(
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp),
        modifier = Modifier.fillMaxWidth(),
    ) {
        Column(Modifier.padding(16.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(
                    title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    modifier = Modifier.weight(1f),
                )
                action?.invoke()
            }
            Spacer(Modifier.height(12.dp))
            content()
        }
    }
}

/* ------------------------------- Edit ------------------------------- */

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
private fun EditTimerScreen(
    timer: TimerItem,
    onBack: () -> Unit,
    onSave: (TimerItem) -> Unit,
) {
    val context = LocalContext.current
    val now0 = System.currentTimeMillis()
    val remaining0 = timer.remainingAt(now0)
    val totalSec0 = remaining0 / 1000
    var mode by remember { mutableStateOf(CreateMode.Duration) }
    var label by remember { mutableStateOf(timer.label) }
    var quick by remember { mutableStateOf(false) }

    var dDays by remember { mutableStateOf((totalSec0 / 86_400).toString()) }
    var dHours by remember { mutableStateOf(((totalSec0 % 86_400) / 3_600).toString()) }
    var dMin by remember { mutableStateOf(((totalSec0 % 3_600) / 60).toString()) }
    var dSec by remember { mutableStateOf((totalSec0 % 60).toString()) }

    val targetDt = remember(timer.id) { TimeCalc.toLocalDateTime(timer.endAtMillis) }
    var selectedDate by remember { mutableStateOf(targetDt.toLocalDate()) }
    var tHour by remember { mutableStateOf(targetDt.hour.toString().padStart(2, '0')) }
    var tMin by remember { mutableStateOf(targetDt.minute.toString().padStart(2, '0')) }
    var tSec by remember { mutableStateOf(targetDt.second.toString().padStart(2, '0')) }

    fun durDigitsInit(): String =
        "%d%02d%02d%02d".format(
            dDays.toLongOrNull() ?: 0, dHours.toLongOrNull() ?: 0,
            dMin.toLongOrNull() ?: 0, dSec.toLongOrNull() ?: 0,
        ).trimStart('0')

    fun timeDigitsInit(): String =
        "%02d%02d%02d".format(
            tHour.toIntOrNull() ?: 0, tMin.toIntOrNull() ?: 0, tSec.toIntOrNull() ?: 0,
        ).trimStart('0')

    var qDur by remember { mutableStateOf(durDigitsInit()) }
    var qTime by remember { mutableStateOf(timeDigitsInit()) }
    var showDatePicker by remember { mutableStateOf(false) }

    // Snapshots of the initial field values: edited-by-user detection.
    // A label-only edit must keep the absolute end time byte-for-byte identical.
    val originalEnd = remember(timer.id) { timer.endAtMillis }
    val durSnapshot = remember { listOf(dDays, dHours, dMin, dSec) }
    val qDurInit = remember { qDur }

    fun parseDur(digits: String): LongArray? {
        val d = digits.filter(Char::isDigit).take(8)
        if (d.isEmpty() || d.all { it == '0' }) return null
        val ss = d.takeLast(2).toInt()
        val mm = d.dropLast(2).takeLast(2).ifEmpty { "0" }.toInt()
        val hh = d.dropLast(4).takeLast(2).ifEmpty { "0" }.toInt()
        val dd = d.dropLast(6).ifEmpty { "0" }.toLong()
        if (ss > 59 || mm > 59) return null
        return longArrayOf(dd, hh.toLong(), mm.toLong(), ss.toLong())
    }

    fun parseTimeQ(digits: String): LocalTime? {
        val d = digits.filter(Char::isDigit).take(6)
        if (d.isEmpty()) return null
        val ss = d.takeLast(2).padStart(2, '0').toInt()
        val mm = d.dropLast(2).takeLast(2).ifEmpty { "0" }.toInt()
        val hh = d.dropLast(4).ifEmpty { "0" }.toInt()
        if (hh !in 0..23 || mm !in 0..59 || ss !in 0..59) return null
        return LocalTime.of(hh, mm, ss)
    }

    fun effRemaining(): Long? {
        return when (mode) {
            CreateMode.Duration -> {
                val parts = if (quick) {
                    parseDur(qDur) ?: return null
                } else longArrayOf(
                    dDays.toLongOrNull() ?: 0, dHours.toLongOrNull() ?: 0,
                    dMin.toLongOrNull() ?: 0, dSec.toLongOrNull() ?: 0,
                )
                TimeCalc.durationMillis(parts[0], parts[1], parts[2], parts[3])
                    .takeIf { it > 0 }
            }
            CreateMode.Until -> {
                val time = if (quick) {
                    parseTimeQ(qTime) ?: return null
                } else {
                    val h = tHour.toIntOrNull() ?: return null
                    val m = tMin.toIntOrNull() ?: return null
                    val s = tSec.toIntOrNull() ?: return null
                    if (h !in 0..23 || m !in 0..59 || s !in 0..59) return null
                    LocalTime.of(h, m, s)
                }
                (TimeCalc.atDateTime(selectedDate, time) - System.currentTimeMillis())
                    .takeIf { it > 0 }
            }
        }
    }

    fun applyDurationPreset(minutes: Long) {
        dDays = "0"; dHours = "0"; dMin = minutes.toString(); dSec = "0"
        qDur = "${minutes}00"
    }

    fun selectedEditPresetMinutes(): Long? {
        val total = effRemaining() ?: return null
        return DURATION_PRESETS_MIN.firstOrNull { total == it * 60_000L }
    }

    fun toggleQuick() {
        if (!quick) {
            qDur = durDigitsInit()
            qTime = timeDigitsInit()
        } else if (mode == CreateMode.Duration) {
            parseDur(qDur)?.let { d ->
                dDays = d[0].toString(); dHours = d[1].toString()
                dMin = d[2].toString(); dSec = d[3].toString()
            }
        } else {
            parseTimeQ(qTime)?.let { t ->
                tHour = t.hour.toString().padStart(2, '0')
                tMin = t.minute.toString().padStart(2, '0')
                tSec = t.second.toString().padStart(2, '0')
            }
        }
        quick = !quick
    }

    val durationDirty = if (quick) qDur != qDurInit
    else listOf(dDays, dHours, dMin, dSec) != durSnapshot

    fun onSavePressed() {
        val now = System.currentTimeMillis()
        if (mode == CreateMode.Duration && !durationDirty) {
            // Label-only edit: keep end time (and frozen remaining, if paused) exactly as-is.
            onSave(timer.copy(label = label.trim()))
            return
        }
        val newRemaining = effRemaining() ?: run {
            Toast.makeText(context, "Netinkama reikšmė", Toast.LENGTH_SHORT).show()
            return
        }
        val elapsed = (timer.totalMillis - timer.remainingAt(now)).coerceAtLeast(0L)
        onSave(
            timer.copy(
                label = label.trim(),
                endAtMillis = now + newRemaining,
                totalMillis = elapsed + newRemaining,
                pausedRemainingMillis = if (timer.isPaused) newRemaining else null,
            )
        )
    }

    val nowTick = remember { mutableLongStateOf(System.currentTimeMillis()) }
    LaunchedEffect(Unit) { while (true) { delay(500); nowTick.value = System.currentTimeMillis() } }
    val previewRemaining = effRemaining()
    val previewInvalid = when {
        mode == CreateMode.Duration && !durationDirty -> false
        else -> previewRemaining == null
    }
    val previewText = when {
        mode == CreateMode.Duration && !timer.isPaused && !durationDirty ->
            "Liko ${TimeCalc.formatRemaining((originalEnd - nowTick.value).coerceAtLeast(0L))}\n" +
                "Tikslas: ${TimeCalc.formatTarget(originalEnd, nowTick.value)}"
        mode == CreateMode.Duration && timer.isPaused && !durationDirty ->
            "Likęs laikas: ${TimeCalc.formatRemaining(timer.remainingAt(nowTick.value))}"
        previewRemaining == null -> "Netinkama reikšmė"
        mode == CreateMode.Duration ->
            "Liko ${TimeCalc.formatRemaining(previewRemaining)}\n" +
                "Tikslas: ${TimeCalc.formatTarget(nowTick.value + previewRemaining, nowTick.value)}"
        else -> "Liko ${TimeCalc.formatRemaining(previewRemaining)}\nTikslas: " +
            TimeCalc.formatTarget(nowTick.value + previewRemaining, nowTick.value)
    }

    Scaffold(topBar = {
        TopAppBar(
            title = { Text("Redaguoti laikmatį", fontWeight = FontWeight.Bold) },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Atgal")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 16.dp)
                .verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(16.dp),
        ) {
            OutlinedTextField(
                value = label, onValueChange = { label = it },
                label = { Text("Pavadinimas") },
                placeholder = { Text("pvz. Traukinys") },
                singleLine = true, modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(16.dp),
                trailingIcon = {
                    if (label.isNotEmpty()) {
                        IconButton(onClick = { label = "" }) {
                            Icon(Icons.Filled.Close, contentDescription = "Valyti pavadinimą")
                        }
                    }
                },
            )

            SingleChoiceSegmentedButtonRow(Modifier.fillMaxWidth()) {
                CreateMode.entries.forEachIndexed { idx, m ->
                    SegmentedButton(
                        selected = mode == m, onClick = { mode = m },
                        shape = SegmentedButtonDefaults.itemShape(idx, CreateMode.entries.size),
                    ) { Text(m.title, fontWeight = if (mode == m) FontWeight.Bold else FontWeight.Normal) }
                }
            }

            SectionCard(
                title = if (mode == CreateMode.Duration) "⏳ Trukmė" else "🎯 Tikslas iki",
                action = {
                    FilledTonalButton(
                        onClick = { toggleQuick() },
                        shape = RoundedCornerShape(12.dp),
                        contentPadding = PaddingValues(horizontal = 12.dp, vertical = 0.dp),
                        modifier = Modifier.height(38.dp),
                    ) {
                        Icon(
                            if (quick) Icons.Filled.TouchApp else Icons.Filled.Keyboard,
                            contentDescription = null,
                            modifier = Modifier.size(18.dp),
                        )
                        Spacer(Modifier.width(6.dp))
                        Text(
                            if (quick) "Mygtukai" else "Skaitmenys",
                            fontWeight = FontWeight.SemiBold,
                        )
                    }
                },
            ) {
                if (mode == CreateMode.Duration) {
                    DurationPresets(selectedEditPresetMinutes()) { applyDurationPreset(it) }
                    Spacer(Modifier.height(10.dp))
                    if (quick) {
                        QuickDigitField(
                            value = qDur,
                            onValue = { qDur = it.filter(Char::isDigit).take(8) },
                            placeholder = "pvz. 1504",
                            maxLen = 8,
                            parsed = parseDur(qDur)?.let { d ->
                                "${d[0]} d. ${d[1]} val. ${d[2]} min. ${d[3]} sek."
                            },
                            hint = "1504 → 15 min 4 s",
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            NumberStepper("dienos", dDays, { dDays = it }, Modifier.weight(1f))
                            NumberStepper("valandos", dHours, { dHours = it }, Modifier.weight(1f))
                        }
                        Spacer(Modifier.height(10.dp))
                        Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
                            NumberStepper("minutės", dMin, { dMin = it }, Modifier.weight(1f))
                            NumberStepper("sekundės", dSec, { dSec = it }, Modifier.weight(1f))
                        }
                    }
                } else {
                    val today = LocalDate.now(ZoneId.systemDefault())
                    FlowRow(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        listOf(0, 1, 2, 3, 7).forEach { off ->
                            val date = today.plusDays(off.toLong())
                            FilterChip(
                                selected = selectedDate == date,
                                onClick = { selectedDate = date },
                                label = {
                                    Text(
                                        when (off) {
                                            0 -> "Šiandien"; 1 -> "Rytoj"; else -> "+$off d."
                                        },
                                        fontWeight = if (selectedDate == date) FontWeight.Bold else FontWeight.Normal,
                                    )
                                },
                            )
                        }
                    }
                    Spacer(Modifier.height(10.dp))
                    FilledTonalButton(
                        onClick = { showDatePicker = true },
                        modifier = Modifier.fillMaxWidth(),
                        shape = RoundedCornerShape(14.dp),
                    ) {
                        Text(
                            "📅 " + selectedDate.format(
                                DateTimeFormatter.ofPattern("yyyy-MM-dd (EEEE)", Locale("lt"))
                            ),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                    Spacer(Modifier.height(10.dp))
                    if (quick) {
                        QuickDigitField(
                            value = qTime,
                            onValue = { qTime = it.filter(Char::isDigit).take(6) },
                            placeholder = "pvz. 152300",
                            maxLen = 6,
                            parsed = parseTimeQ(qTime)?.format(
                                DateTimeFormatter.ofPattern("HH:mm:ss")
                            ),
                            hint = "Laikas HH:mm:ss",
                        )
                    } else {
                        Row(horizontalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.fillMaxWidth()) {
                            NumberStepper("valandos", tHour, { tHour = it }, Modifier.weight(1f), maxLen = 2)
                            NumberStepper("minutės", tMin, { tMin = it }, Modifier.weight(1f), maxLen = 2)
                            NumberStepper("sekundės", tSec, { tSec = it }, Modifier.weight(1f), maxLen = 2)
                        }
                    }
                }
            }

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = if (previewInvalid) MaterialTheme.colorScheme.errorContainer
                    else MaterialTheme.colorScheme.primaryContainer
                ),
                shape = RoundedCornerShape(18.dp),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (previewInvalid) "⚠️" else "🔔", fontSize = 28.sp)
                    Spacer(Modifier.width(12.dp))
                    Text(
                        previewText,
                        style = MaterialTheme.typography.titleLarge,
                        fontWeight = FontWeight.Bold,
                        color = if (previewInvalid) MaterialTheme.colorScheme.onErrorContainer
                        else MaterialTheme.colorScheme.onPrimaryContainer,
                    )
                }
            }

            Button(
                onClick = { onSavePressed() },
                modifier = Modifier.fillMaxWidth().height(58.dp),
                shape = RoundedCornerShape(18.dp),
            ) {
                Text("💾  Išsaugoti", fontSize = 18.sp, fontWeight = FontWeight.Bold)
            }
            Spacer(Modifier.height(24.dp))
        }
    }

    if (showDatePicker) {
        val state = rememberDatePickerState(
            initialSelectedDateMillis = selectedDate.atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()
        )
        DatePickerDialog(
            onDismissRequest = { showDatePicker = false },
            confirmButton = {
                TextButton(onClick = {
                    val ms = state.selectedDateMillis
                    if (ms != null) {
                        selectedDate = java.time.Instant.ofEpochMilli(ms)
                            .atZone(ZoneOffset.UTC).toLocalDate()
                    }
                    showDatePicker = false
                }) { Text("Gerai") }
            },
            dismissButton = { TextButton(onClick = { showDatePicker = false }) { Text("Atšaukti") } },
        ) { DatePicker(state = state) }
    }
}

@Composable
private fun QuickDigitField(
    value: String,
    onValue: (String) -> Unit,
    placeholder: String,
    parsed: String?,
    hint: String,
    maxLen: Int = 8,
) {
    OutlinedTextField(
        value = value,
        onValueChange = { onValue(it.filter(Char::isDigit).take(maxLen)) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        trailingIcon = {
            if (value.isNotEmpty()) {
                IconButton(onClick = { onValue("") }) {
                    Icon(Icons.Filled.Close, contentDescription = "Valyti")
                }
            }
        },
        shape = RoundedCornerShape(16.dp),
        modifier = Modifier.fillMaxWidth(),
        textStyle = MaterialTheme.typography.headlineSmall.copy(
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            letterSpacing = 4.sp,
        ),
    )
    Spacer(Modifier.height(6.dp))
    val invalid = value.isNotEmpty() && parsed == null
    Text(
        if (invalid) "Netinkami skaitmenys" else (parsed ?: hint),
        style = if (parsed == null && !invalid) MaterialTheme.typography.bodyMedium
        else MaterialTheme.typography.titleMedium,
        fontWeight = if (parsed == null && !invalid) FontWeight.Normal else FontWeight.Bold,
        color = if (invalid) MaterialTheme.colorScheme.error
        else if (parsed == null) MaterialTheme.colorScheme.onSurfaceVariant
        else MaterialTheme.colorScheme.primary,
    )
}

@Composable
private fun NumberStepper(
    label: String,
    value: String,
    onChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    maxLen: Int = 5,
) {
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(
            label,
            style = MaterialTheme.typography.labelLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(6.dp))
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center) {
            StepBtn("−") {
                val v = (value.toLongOrNull() ?: 0L) - 1
                if (v >= 0) onChange(v.toString())
            }
            Box(
                modifier = Modifier
                    .padding(horizontal = 2.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(MaterialTheme.colorScheme.surfaceVariant)
                    .widthIn(min = 38.dp)
                    .height(42.dp),
                contentAlignment = Alignment.Center,
            ) {
                BasicTextFieldValue(value, onChange, maxLen)
            }
            StepBtn("+") {
                val v = (value.toLongOrNull() ?: 0L) + 1
                onChange(v.toString().take(maxLen))
            }
        }
    }
}

@Composable
private fun StepBtn(text: String, onClick: () -> Unit) {
    Box(
        modifier = Modifier
            .size(28.dp)
            .clip(CircleShape)
            .background(MaterialTheme.colorScheme.surfaceVariant)
            .clickable(onClick = onClick),
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text,
            fontSize = 17.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun BasicTextFieldValue(value: String, onChange: (String) -> Unit, maxLen: Int) {
    androidx.compose.foundation.text.BasicTextField(
        value = value,
        onValueChange = { onChange(it.filter(Char::isDigit).take(maxLen)) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
        textStyle = MaterialTheme.typography.titleLarge.copy(
            textAlign = TextAlign.Center,
            fontSize = 16.sp,
            fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onSurface,
        ),
        modifier = Modifier.width(38.dp),
    )
}

/* ------------------------------ Detail ------------------------------ */

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TimerDetailScreen(
    timer: TimerItem,
    now: Long,
    onBack: () -> Unit,
    onEdit: () -> Unit,
    onPauseResume: () -> Unit,
    onAdd5Min: () -> Unit,
    onCancel: () -> Unit,
) {
    val context = LocalContext.current
    DisposableEffect(Unit) {
        val activity = context as? Activity
        activity?.window?.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        onDispose { activity?.window?.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON) }
    }
    Scaffold(topBar = {
        TopAppBar(
            title = { },
            navigationIcon = {
                IconButton(onClick = onBack) {
                    Icon(Icons.Filled.ArrowBack, contentDescription = "Atgal į sąrašą")
                }
            },
            actions = {
                IconButton(onClick = onEdit) {
                    Icon(Icons.Filled.Edit, contentDescription = "Redaguoti")
                }
            },
            colors = TopAppBarDefaults.topAppBarColors(
                containerColor = MaterialTheme.colorScheme.background
            ),
        )
    }) { padding ->
        Column(
            Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp)
                .verticalScroll(rememberScrollState()),
            horizontalAlignment = Alignment.CenterHorizontally,
        ) {
            Text(
                timer.label.ifBlank { "Laikmatis" },
                style = MaterialTheme.typography.headlineSmall,
                fontWeight = FontWeight.Bold,
                textAlign = TextAlign.Center,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (timer.isPaused) {
                Spacer(Modifier.height(8.dp))
                AssistChip(onClick = {}, label = { Text("Pristabdyta") })
            }
            Spacer(Modifier.height(16.dp))
            TimerDisc(fraction = timer.fractionAt(now), paused = timer.isPaused, size = 240.dp)
            Spacer(Modifier.height(16.dp))
            FittedText(
                text = TimeCalc.formatRemaining(timer.remainingAt(now), showMillis = true),
                modifier = Modifier.fillMaxWidth(),
                baseSize = if (timer.remainingAt(now) < 60_000)
                    MaterialTheme.typography.displaySmall.fontSize
                else MaterialTheme.typography.displayMedium.fontSize,
                minSize = 20.sp,
                textAlign = TextAlign.Center,
            )
            Spacer(Modifier.height(12.dp))
            Card(
                shape = RoundedCornerShape(18.dp),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    DetailRow("🎯", "Tikslas", TimeCalc.formatTarget(timer.endAtMillis, now))
                    HorizontalDivider(color = MaterialTheme.colorScheme.surfaceVariant)
                    DetailRow(
                        "🕐", "Dabar",
                        TimeCalc.toLocalDateTime(now)
                            .format(DateTimeFormatter.ofPattern("HH:mm:ss", Locale("lt"))),
                    )
                }
            }
            Spacer(Modifier.weight(1f))
            Spacer(Modifier.height(16.dp))
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp), modifier = Modifier.fillMaxWidth()) {
                FilledTonalButton(
                    onClick = onPauseResume,
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(15.dp),
                ) {
                    Text(
                        if (timer.isPaused) "Tęsti" else "Pauzė",
                        maxLines = 1, fontWeight = FontWeight.SemiBold,
                    )
                }
                OutlinedButton(
                    onClick = onAdd5Min,
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(15.dp),
                ) {
                    Text("+5 min", maxLines = 1, fontWeight = FontWeight.SemiBold)
                }
                TextButton(
                    onClick = onCancel,
                    modifier = Modifier.weight(1f).height(52.dp),
                    shape = RoundedCornerShape(15.dp),
                    colors = ButtonDefaults.textButtonColors(contentColor = MaterialTheme.colorScheme.error),
                ) {
                    Text("Atšaukti", maxLines = 1, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.height(20.dp))
        }
    }
}

@Composable
private fun DetailRow(emoji: String, caption: String, value: String) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(emoji, fontSize = 22.sp)
        Spacer(Modifier.width(12.dp))
        Column {
            Text(
                caption,
                style = MaterialTheme.typography.labelMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Text(
                value,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
            )
        }
    }
}

/* --------------------------- Fitted text --------------------------- */

/** Text that shrinks its font size until it fits one line (e.g. "999 d. 23 val. 59 min."). */
@Composable
private fun FittedText(
    text: String,
    modifier: Modifier = Modifier,
    baseSize: androidx.compose.ui.unit.TextUnit,
    minSize: androidx.compose.ui.unit.TextUnit = 11.sp,
    color: Color = Color.Unspecified,
    fontWeight: FontWeight = FontWeight.Bold,
    textAlign: TextAlign = TextAlign.Start,
) {
    val measurer = rememberTextMeasurer()
    BoxWithConstraints(modifier) {
        val maxWidthPx = with(LocalDensity.current) { maxWidth.toPx() }.toInt()
        var fontSize = baseSize
        fun styleFor(size: androidx.compose.ui.unit.TextUnit) =
            TextStyle(fontSize = size, fontWeight = fontWeight)
        // Measure unconstrained: constrained measure clips the width and hides overflow.
        var measured = measurer.measure(
            text, styleFor(fontSize),
            maxLines = 1, softWrap = false,
            constraints = Constraints(maxWidth = Int.MAX_VALUE),
        )
        while (measured.size.width > maxWidthPx && fontSize > minSize) {
            fontSize = (fontSize.value - 1f).sp
            measured = measurer.measure(
                text, styleFor(fontSize),
                maxLines = 1, softWrap = false,
                constraints = Constraints(maxWidth = Int.MAX_VALUE),
            )
        }
        Text(
            text,
            style = styleFor(fontSize),
            color = color,
            maxLines = 1,
            softWrap = false,
            textAlign = textAlign,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/* ------------------------------- Disc ------------------------------- */

@Composable
private fun TimerDisc(fraction: Float, paused: Boolean, size: Dp) {
    val scheme = MaterialTheme.colorScheme
    val track = scheme.surfaceVariant
    val fill = if (paused) Color(0xFF8A94A6) else scheme.primary
    Canvas(Modifier.size(size)) {
        val r = this.size.minDimension / 2f
        val c = Offset(this.size.width / 2f, this.size.height / 2f)
        // Shadow base + track
        drawCircle(color = track.copy(alpha = 0.55f), radius = r, center = c)
        drawCircle(color = track, radius = r * 0.97f, center = c)
        // Pie wedge: remaining fraction, swept clockwise from 12 o'clock.
        val f = fraction.coerceIn(0f, 1f)
        if (f > 0f) {
            val pr = r * 0.97f
            drawArc(
                color = fill,
                startAngle = -90f,
                sweepAngle = 360f * f,
                useCenter = true,
                topLeft = Offset(c.x - pr, c.y - pr),
                size = Size(pr * 2f, pr * 2f),
            )
        }
        // Crisp outer edge
        drawCircle(color = fill, radius = r, center = c, style = Stroke(width = 2.5.dp.toPx()))
    }
}

// Keep Context import used on older API paths
@Suppress("unused")
private fun useContextRef(c: Context) = c

package lt.romeo.visualtimer

import android.os.Build
import android.os.Bundle
import android.view.KeyEvent
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/**
 * Full-screen ringing screen shown over the lock screen when a timer ends.
 * Big stop button, snooze, and volume keys stop the sound immediately.
 */
class AlarmActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O_MR1) {
            setShowWhenLocked(true)
            setTurnScreenOn(true)
        }
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)

        val initialId = intent.getLongExtra(AlarmScheduler.EXTRA_TIMER_ID, -1L)
        val initialLabel = intent.getStringExtra(AlarmScheduler.EXTRA_LABEL).orEmpty()
        if (!AlertState.isRinging && initialId >= 0) {
            AlertState.add(RingingAlert(initialId, initialLabel, 0L, System.currentTimeMillis()))
        }
        if (!AlertState.isRinging) {
            finish()
            return
        }

        setContent {
            val alerts by AlertState.alerts.collectAsState()
            val alert = alerts.lastOrNull()
            MaterialTheme(colorScheme = if (darkTheme()) AlarmDark else AlarmLight) {
                Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                    if (alert == null) {
                        LaunchedEffect(Unit) { finish() }
                    } else {
                        AlarmScreen(
                            label = alert.label,
                            onStop = {
                                AlertService.stopAll(this@AlarmActivity)
                                finish()
                            },
                            onSnooze = {
                                AlertService.snooze(this@AlarmActivity, alert)
                                finish()
                            },
                        )
                    }
                }
            }
        }
    }

    @androidx.compose.runtime.Composable
    private fun darkTheme(): Boolean =
        androidx.compose.foundation.isSystemInDarkTheme()

    override fun onKeyDown(keyCode: Int, event: KeyEvent?): Boolean {
        if (keyCode == KeyEvent.KEYCODE_VOLUME_DOWN || keyCode == KeyEvent.KEYCODE_VOLUME_UP) {
            AlertService.stopAll(this)
            finish()
            return true
        }
        return super.onKeyDown(keyCode, event)
    }
}

private val AlarmDark = darkColorScheme(
    primary = Color(0xFFE5484D),
    onPrimary = Color.White,
    background = Color(0xFF0F1319),
    onBackground = Color(0xFFF2F4F8),
    surface = Color(0xFF171D27),
    onSurface = Color(0xFFF2F4F8),
    surfaceVariant = Color(0xFF232C3C),
    onSurfaceVariant = Color(0xFFB7C0CF),
    secondary = Color(0xFF7DD3C8),
)

private val AlarmLight = lightColorScheme(
    primary = Color(0xFFC62828),
    onPrimary = Color.White,
    background = Color(0xFFF7F3EC),
    onBackground = Color(0xFF1A1C1E),
    surface = Color.White,
    onSurface = Color(0xFF1A1C1E),
    surfaceVariant = Color(0xFFEEE7D9),
    onSurfaceVariant = Color(0xFF5B6169),
    secondary = Color(0xFF006A60),
)

@Composable
private fun AlarmScreen(label: String, onStop: () -> Unit, onSnooze: () -> Unit) {
    Column(
        Modifier.fillMaxSize().padding(24.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Box(
            Modifier.size(96.dp).clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary),
            contentAlignment = Alignment.Center,
        ) {
            Text("🔔", fontSize = 48.sp)
        }
        Spacer(Modifier.height(20.dp))
        Text(
            label.ifBlank { "Laikmatis" },
            style = MaterialTheme.typography.headlineLarge,
            fontWeight = FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 3,
        )
        Spacer(Modifier.height(8.dp))
        Text(
            "Laikas baigėsi",
            style = MaterialTheme.typography.titleLarge,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
        Spacer(Modifier.height(36.dp))
        Button(
            onClick = onStop,
            modifier = Modifier.fillMaxWidth().height(76.dp),
            shape = RoundedCornerShape(20.dp),
        ) {
            Text("■  SUSTABDYTI", fontSize = 22.sp, fontWeight = FontWeight.Bold)
        }
        Spacer(Modifier.height(14.dp))
        OutlinedButton(
            onClick = onSnooze,
            modifier = Modifier.fillMaxWidth().height(60.dp),
            shape = RoundedCornerShape(18.dp),
        ) {
            Text("Atidėti 5 min.", fontSize = 18.sp, fontWeight = FontWeight.SemiBold)
        }
        Spacer(Modifier.height(16.dp))
        Text(
            "Garso stiprinimo / silpninimo mygtukai taip pat sustabdo",
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            textAlign = TextAlign.Center,
        )
    }
}

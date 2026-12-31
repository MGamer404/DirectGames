package com.directgames.ui

import androidx.compose.ui.text.font.FontWeight
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.BatteryManager
import android.text.format.DateFormat
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import androidx.core.content.ContextCompat
import com.directgames.R
import com.directgames.core.Words
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** The pages by their number, with what stands for them in the XMB's bar. */
private val MARKS = listOf("Home" to R.drawable.home, "Stores" to R.drawable.bag, "Recomps" to R.drawable.puzzle, "Retro" to R.drawable.gamepad, "Saves" to R.drawable.floppy, "Settings" to R.drawable.cog)

/** The XMB's bar over every page: a small picture for each, the chosen one with its name and a line below; [status] stands at the far end. */
@Composable
internal fun XmbTopBar(now: Int, onPick: (Int) -> Unit, status: @Composable RowScope.() -> Unit) {
    val m = measure()
    // The controller never comes here: it turns these pages with L1 and R1. A finger taps them.
    Row(Modifier.focusProperties { canFocus = false }.fillMaxWidth().padding(start = m.dp(135), end = m.dp(85), top = m.dp(11)), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Row(horizontalArrangement = Arrangement.spacedBy(m.dp(17)), verticalAlignment = Alignment.CenterVertically) {
            XmbKey("L1")
            for (i in XMB_BAR) {
                val (name, picture) = MARKS[i]
                // The pages below Home are part of it.
                val on = i == now || i == 0 && now in XMB_PULL
                val ink = Color.White.copy(alpha = if (on) 1f else 0.55f)
                Column(
                    Modifier.choice(RoundedCornerShape(12.dp), wait = true) { onPick(i) }.semantics { contentDescription = name }.height(m.dp(62)).padding(horizontal = m.dp(10)).width(IntrinsicSize.Max),
                    Arrangement.Center, Alignment.CenterHorizontally,
                ) {
                    Row(horizontalArrangement = Arrangement.spacedBy(m.dp(10)), verticalAlignment = Alignment.CenterVertically) {
                        Image(painterResource(picture), null, Modifier.size(m.dp(28)), colorFilter = ColorFilter.tint(ink))
                        if (on) Text(Words.of(name), color = ink, maxLines = 1, fontSize = m.sp(28), style = MaterialTheme.typography.titleMedium)
                    }
                    Spacer(Modifier.height(m.dp(6)))
                    Box(Modifier.fillMaxWidth().height(m.dp(4)).background(if (on) Cyan else Color.Transparent))
                }
            }
            XmbKey("R1")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(m.dp(18)), verticalAlignment = Alignment.CenterVertically) {
            status()
            Clock()
            Battery()
        }
    }
}

/** A controller's button by its name, in a box. */
@Composable
internal fun XmbKey(name: String) {
    val m = measure()
    Box(Modifier.size(m.dp(55), m.dp(50)).border(m.dp(3), Color.White.copy(alpha = 0.35f), RoundedCornerShape(m.dp(13))), contentAlignment = Alignment.Center) {
        Text(name, color = Color.White.copy(alpha = 0.7f), maxLines = 1, fontWeight = FontWeight.ExtraBold, fontSize = m.sp(22))
    }
}

/** Whether Steam is connected, as a dot and a word. */
@Composable
internal fun XmbOnline(state: String, onClick: () -> Unit) {
    val shape = RoundedCornerShape(50)
    val m = measure()
    val colour = when (state) { "online" -> Color(0xFF34D399); "game" -> Color(0xFF90BA3C); "connecting" -> Color(0xFFFFD04D); else -> Color(0xFF8A94A6) }
    Row(
        Modifier.choice(shape, onClick = onClick).border(m.dp(2), colour.copy(alpha = 0.35f), shape).background(Color.White.copy(alpha = 0.06f), shape).height(m.dp(60)).padding(horizontal = m.dp(20)),
        Arrangement.spacedBy(m.dp(9)), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(m.dp(13)).background(colour, CircleShape))
        Text(Words.of(when (state) { "online" -> "Online"; "game" -> "In a game"; "connecting" -> "Connecting"; else -> "Offline" }), color = Color.White, maxLines = 1, fontSize = m.sp(22), style = MaterialTheme.typography.labelLarge)
    }
}

@Composable
private fun Clock() {
    val context = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    // It turns over with the minute.
    LaunchedEffect(Unit) { while (true) { now = Date(); delay(60_000 - System.currentTimeMillis() % 60_000) } }
    val form = remember { SimpleDateFormat(if (DateFormat.is24HourFormat(context)) "HH:mm" else "h:mm a", Locale.ENGLISH) }
    Text(form.format(now), color = Color.White, maxLines = 1, fontSize = measure().sp(28), style = MaterialTheme.typography.titleMedium)
}

@Composable
private fun Battery() {
    val context = LocalContext.current
    var level by remember { mutableStateOf<Int?>(null) }
    DisposableEffect(Unit) {
        val heard = object : BroadcastReceiver() {
            override fun onReceive(c: Context, i: Intent) {
                val of = i.getIntExtra(BatteryManager.EXTRA_SCALE, 0)
                if (of > 0) level = i.getIntExtra(BatteryManager.EXTRA_LEVEL, 0) * 100 / of
            }
        }
        // The last news of the battery comes at once.
        ContextCompat.registerReceiver(context, heard, IntentFilter(Intent.ACTION_BATTERY_CHANGED), ContextCompat.RECEIVER_NOT_EXPORTED)?.let { heard.onReceive(context, it) }
        onDispose { context.unregisterReceiver(heard) }
    }
    val part = level ?: return
    val m = measure()
    Row(horizontalArrangement = Arrangement.spacedBy(m.dp(8)), verticalAlignment = Alignment.CenterVertically) {
        Canvas(Modifier.size(m.dp(30), m.dp(17))) {
            val edge = 1.5.dp.toPx()
            val body = size.width - 3.dp.toPx()
            drawRoundRect(Color.White.copy(alpha = 0.7f), Offset(edge / 2, edge / 2), Size(body - edge, size.height - edge), CornerRadius(2.dp.toPx()), style = Stroke(edge))
            drawRect(Color.White.copy(alpha = 0.7f), Offset(body, size.height * 0.3f), Size(2.dp.toPx(), size.height * 0.4f))
            drawRect(if (part <= 15) Color(0xFFFF8A8A) else Color.White, Offset(edge * 1.8f, edge * 1.8f), Size((body - edge * 3.6f) * part / 100f, size.height - edge * 3.6f))
        }
        Text("$part%", color = Color.White.copy(alpha = 0.8f), maxLines = 1, fontSize = m.sp(24), style = MaterialTheme.typography.labelLarge)
    }
}

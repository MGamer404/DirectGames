package com.directgames.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.directgames.R
import com.directgames.core.MacImage
import com.directgames.core.Updates
import com.directgames.core.Words
import com.directgames.ports.Ports
import com.directgames.stores.Downloads
import com.directgames.stores.Shelf

/** What is loading, a card each: its cover, how far it is, and what can be done with it right there. */
@Composable
internal fun XmbDownloadCards(onUpdate: () -> Unit) {
    val many = Ports.jobs.size + MacImage.jobs.size + Downloads.items.size
    if (many == 0 && !Updates.shown) Text("Nothing is loading", Modifier.padding(12.dp), color = Color.White)
    UpdateRow(onUpdate)
    if (many > 0) Text(
        Words.of("Downloading").uppercase() + "  " + many, Modifier.padding(start = 6.dp, top = 6.dp), color = Color(0xFFB0B0B0), fontWeight = FontWeight.ExtraBold,
        style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.5.sp),
    )
    for (j in Ports.jobs) DownloadCard({ Drawn(R.drawable.android_game, 28) }, j.title, portWork(j), j.state == Ports.State.FAILED, j.part.takeIf { j.total > 0 || j.state == Ports.State.LOADING }) {
        CardButton("Stop", warn = true) { Ports.stop(j) }
    }
    for (m in MacImage.jobs) DownloadCard({ Drawn(R.drawable.program, 28) }, m.title, imageSays(m), m.state == MacImage.State.FAILED, m.part.takeIf { m.total > 0 || m.state == MacImage.State.LOADING }) {
        if (m.state == MacImage.State.LOADING || m.state == MacImage.State.WAITING) CardButton("Pause") { m.pause() }
        if (m.state == MacImage.State.PAUSED) CardButton("Go on") { m.resume() }
        CardButton("Stop and delete", warn = true) { m.remove() }
    }
    for (i in Downloads.items) key(i.id) {
        val game = remember(i.id) { Shelf.entry(i.game) }
        DownloadCard(
            { Box(Modifier.fillMaxSize()) { HomeCard(game, false, mark = false) } }, i.game.title, downloadSays(i), i.state == Downloads.State.FAILED,
            i.part.takeIf { i.total > 0 || i.state == Downloads.State.LOADING },
            { Image(painterResource(i.game.store.picture), null, Modifier.size(20.dp)) },
        ) {
            if (i.state == Downloads.State.LOADING || i.state == Downloads.State.WAITING) CardButton("Pause") { Downloads.pause(i) } else CardButton("Go on") { Downloads.resume(i) }
            if (Downloads.items.indexOf(i) > 0) CardButton("Load first") { Downloads.first(i) }
            CardButton(if (Downloads.part(i)) "Stop and delete" else "Take off the list", warn = true) { Downloads.remove(i) }
        }
    }
}

@Composable
private fun DownloadCard(
    cover: @Composable () -> Unit, title: String, says: String, wrong: Boolean, part: Float?, sign: @Composable () -> Unit = {}, buttons: @Composable () -> Unit,
) {
    val m = measure()
    val shape = RoundedCornerShape(14.dp)
    Row(
        Modifier.fillMaxWidth().clip(shape).background(Color(0xFF2C2C2C)).border(1.dp, Color(0xFF4A4A4A), shape).padding(m.dp(20)),
        Arrangement.spacedBy(m.dp(24)),
    ) {
        Box(Modifier.size(m.dp(150), m.dp(200)).clip(RoundedCornerShape(8.dp)).background(Color.White.copy(alpha = 0.06f)), contentAlignment = Alignment.Center) { cover() }
        Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(m.dp(14))) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(title, Modifier.weight(1f), color = Color.White, fontWeight = FontWeight.ExtraBold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                sign()
            }
            Text(
                says + if (part != null && part > 0) "  ·  ${(part * 100).toInt()} %" else "", color = if (wrong) MaterialTheme.colorScheme.error else Cyan,
                maxLines = 2, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium,
            )
            if (part != null) LinearProgressIndicator({ part }, Modifier.fillMaxWidth().height(5.dp), gapSize = 0.dp, drawStopIndicator = {})
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) { buttons() }
        }
    }
}

@Composable
private fun CardButton(text: String, warn: Boolean = false, onClick: () -> Unit) {
    val shape = RoundedCornerShape(12.dp)
    Box(
        Modifier.choice(shape, onClick = onClick).background(Color.White.copy(alpha = 0.10f)).heightIn(min = 40.dp).padding(horizontal = 14.dp),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = if (warn) MaterialTheme.colorScheme.error else Color.White, fontWeight = FontWeight.Bold, maxLines = 1, style = MaterialTheme.typography.bodyMedium) }
}

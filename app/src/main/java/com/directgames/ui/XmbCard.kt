package com.directgames.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlin.math.abs

// Settings in Bannerlator's look: rows under a heading share one card, and what is on or off is a switch.
//
// A card is not one box around its rows: the menu comes to rest on whole rows (see ListPlace), so every row stays a line of
// its own and draws its piece of the card, down over the gap to the next one. Which row is the first and which the last it
// sees from two marks, of no height, above and below them.

/** Where a card's marks stand in the menu. */
internal class CardMarks {
    var top by mutableFloatStateOf(-1f)
    var end by mutableFloatStateOf(-1f)
}

/** The card a line is in; [body]: the line draws its piece of it, else a line around it has done so. */
internal class Card(val marks: CardMarks, val body: Boolean)

internal val LocalCard = compositionLocalOf<Card?> { null }

private val FILL = Color(0xFF2C2C2C)
private val EDGE = Color(0xFF4A4A4A)
private val RULE = Color(0xFF3E3E3E)
/** Between two lines of a menu. */
private val GAP = 6.dp
private val ROUND = 14.dp

/** A line's piece of the card: rounded where the card ends, else with the rule under it. */
@Composable
internal fun Modifier.cardRow(card: Card?): Modifier {
    if (card?.body != true) return this
    var y by remember { mutableFloatStateOf(0f) }
    return onPlaced { y = it.positionInParent().y }.drawBehind {
        val gap = GAP.toPx()
        val round = ROUND.toPx()
        val w = 1.dp.toPx()
        // Places are whole pixels.
        val first = abs(y - gap - card.marks.top) <= 2f
        val last = abs(y + size.height + gap - card.marks.end) <= 2f
        val to = if (last) size.height else size.height + gap
        // An end that is not the card's lies beyond what is shown.
        val from = if (first) 0f else -round * 2
        val long = (if (last) to else to + round * 2) - from
        clipRect(0f, 0f, size.width, to) {
            drawRoundRect(FILL, Offset(0f, from), Size(size.width, long), CornerRadius(round))
            drawRoundRect(EDGE, Offset(w / 2, from + w / 2), Size(size.width - w, long - w), CornerRadius(round), Stroke(w))
        }
        if (!last) drawRect(RULE, Offset(w, size.height + (gap - w) / 2), Size(size.width - 2 * w, w))
    }
}

/** Settings that belong together, under [title]. In the other look they stand as they are. */
@Composable
internal fun Group(title: String, content: @Composable () -> Unit) {
    if (!Xmb.on) { content(); return }
    Text(
        title.uppercase(), Modifier.padding(start = 6.dp, top = 10.dp), color = Color(0xFFD0D0D0), fontWeight = FontWeight.ExtraBold,
        style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.5.sp),
    )
    val marks = remember { CardMarks() }
    Spacer(Modifier.fillMaxWidth().onPlaced { marks.top = it.positionInParent().y })
    CompositionLocalProvider(LocalCard provides remember(marks) { Card(marks, true) }) { content() }
    Spacer(Modifier.fillMaxWidth().onPlaced { marks.end = it.positionInParent().y })
}

/** On or off. It only shows: the line around it is what is pressed. */
@Composable
internal fun XmbSwitch(on: Boolean) {
    val m = measure()
    Box(
        Modifier.semantics { contentDescription = if (on) "On" else "Off" }.size(m.dp(96), m.dp(58))
            .background(if (on) Cyan else Color(0xFF4C4C4C), CircleShape).padding(m.dp(7)),
        contentAlignment = if (on) Alignment.CenterEnd else Alignment.CenterStart,
    ) { Box(Modifier.size(m.dp(44)).background(if (on) Xmb.palette.onAccent else Color(0xFFD0D0D0), CircleShape)) }
}

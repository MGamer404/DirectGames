package com.directgames.ui

import androidx.compose.animation.core.animate
import androidx.compose.animation.core.tween
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.layout.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.input.pointer.util.VelocityTracker
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.ui.unit.dp

/** Home and the pages below it are one sheet: the word row rides from under the games to below the bar, and the page follows it. */
internal class XmbSlide(start: Float) {
    /** How far the sheet has been pushed up: 0 shows Home, 1 the page. */
    var at by mutableFloatStateOf(start)
    /** A finger has it. */
    var dragged by mutableStateOf(false)
    /** The pixels a finger travels from one end to the other; known once the sheet is laid out. A state: what is drawn by it follows it. */
    var way by mutableFloatStateOf(0f)
    // Of the finger that is down: where it came down, whether a list has moved under it, whether the sheet has.
    var from = 0f
    var scrolled = false
    var moved = false

    /** Moves the sheet under a finger that went [dy] pixels down; gives what of it was used. */
    fun drag(dy: Float): Float {
        if (way <= 0f) return 0f
        val to = (at - dy / way).coerceIn(0f, 1f)
        val used = (at - to) * way
        if (to != at) { dragged = true; moved = true; at = to }
        return used
    }
}

/** The sheet, which glides to where [page] is whenever no finger has it. */
@Composable
internal fun rememberXmbSlide(page: Int): XmbSlide {
    val slide = remember { XmbSlide(if (page in XMB_PULL) 1f else 0f) }
    val glides = moving()
    LaunchedEffect(page, slide.dragged) {
        if (slide.dragged) return@LaunchedEffect
        val to = if (page in XMB_PULL) 1f else 0f
        // To and from the bar's other pages there is nothing to slide.
        if (page != 0 && page !in XMB_PULL || !glides) slide.at = to
        else animate(slide.at, to, animationSpec = tween(260)) { v, _ -> slide.at = v }
    }
    return slide
}

/**
 * The fingers that move [slide]; [on] while Home or a page below it is shown. [held]: Home's options are open, and it stays.
 * A list that has been scrolled goes back to its start first. What starts at the very top edge is for Android's notifications.
 */
@Composable
internal fun Modifier.slides(slide: XmbSlide, on: Boolean, page: Int, below: Int, held: Boolean, onPage: (Int) -> Unit): Modifier {
    val now by rememberUpdatedState(page)
    val under by rememberUpdatedState(below)
    val stays by rememberUpdatedState(held)
    val go by rememberUpdatedState(onPage)
    val edge = with(LocalDensity.current) { 40.dp.toPx() }
    val flick = with(LocalDensity.current) { 600.dp.toPx() }
    fun free() = slide.from > edge && !(now == 0 && stays)
    /** [speed]: downwards, in pixels a second. A flick decides; else a fifth of the way. */
    fun letGo(speed: Float) {
        if (!slide.dragged) return
        val up = when { speed < -flick -> true; speed > flick -> false; now == 0 -> slide.at > 0.2f; else -> slide.at > 0.8f }
        go(if (!up) 0 else if (now == 0) under else now)
        slide.dragged = false
    }
    val lists = remember(slide, edge) {
        object : NestedScrollConnection {
            // A finger that turns around brings the sheet back before the list moves again.
            override fun onPreScroll(available: Offset, source: NestedScrollSource) =
                if (source == NestedScrollSource.UserInput && slide.dragged) Offset(0f, slide.drag(available.y)) else Offset.Zero
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source != NestedScrollSource.UserInput) return Offset.Zero
                if (consumed.y != 0f) slide.scrolled = true
                else if (!slide.scrolled && now != 0 && available.y > 0f && free()) return Offset(0f, slide.drag(available.y))
                return Offset.Zero
            }
            // What threw the sheet throws no list.
            override suspend fun onPreFling(available: Velocity) = if (slide.moved) available else Velocity.Zero
        }
    }
    if (!on) return this
    return nestedScroll(lists)
        .pointerInput(slide, edge) {
            awaitEachGesture {
                val down = awaitFirstDown(false, PointerEventPass.Initial)
                slide.from = down.position.y; slide.scrolled = false; slide.moved = false
                val speed = VelocityTracker().apply { addPosition(down.uptimeMillis, down.position) }
                var lifted = false
                try {
                    do {
                        val e = awaitPointerEvent(PointerEventPass.Final)
                        e.changes.firstOrNull { it.id == down.id }?.let { speed.addPosition(it.uptimeMillis, it.position) }
                    } while (e.changes.any { it.pressed })
                    lifted = true
                } finally {
                    letGo(if (lifted) speed.calculateVelocity().y else 0f)
                }
            }
        }
        // Where there is no list under the finger.
        .pointerInput(slide, edge) { detectVerticalDragGestures { change, dy -> if (free()) { slide.drag(dy); change.consume() } } }
}

/** How far the word row stands above the lower edge on Home. */
private const val FOOT = 8

/** What the sheet carries: [home] on top, the word row, and the [pulled] page under it; each only while it can be seen. */
@Composable
internal fun XmbSheet(slide: XmbSlide, page: Int, below: Int, held: Boolean, onPage: (Int) -> Unit, home: @Composable () -> Unit, pulled: @Composable (Int) -> Unit) {
    val m = measure()
    val pull = if (page in XMB_PULL) page else below
    val atHome by remember(slide) { derivedStateOf { slide.at < 1f } }
    val atPage by remember(slide) { derivedStateOf { slide.at > 0f } }
    val half by remember(slide) { derivedStateOf { slide.at >= 0.5f } }
    BoxWithConstraints(Modifier.fillMaxSize().clipToBounds()) {
        // The words stand [FOOT] pixels above the lower edge on Home, level with the button hints and clear of the chosen
        // game's name; over a page, 7 below the bar.
        val way = with(LocalDensity.current) { (maxHeight - m.dp(FOOT) - m.dp(66) - m.dp(7)).toPx() }
        SideEffect { slide.way = way }
        if (page == 0 || atHome) Box(Modifier.fillMaxSize().graphicsLayer { translationY = -slide.at * slide.way }) {
            CompositionLocalProvider(LocalBystander provides (page != 0)) { home() }
        }
        if (page != 0 || atPage) Box(Modifier.fillMaxSize().padding(top = m.dp(73)).graphicsLayer { translationY = (1f - slide.at) * slide.way; alpha = (slide.at * 6f).coerceAtMost(1f) }) {
            CompositionLocalProvider(LocalBystander provides (page == 0)) { pulled(pull) }
        }
        // Laid out from the foot, where Home has it: nothing measured is needed to stand right there.
        if (page != 0 || !held) XmbRail(if (half) pull else null, below, Modifier.align(Alignment.BottomCenter).fillMaxWidth().padding(bottom = m.dp(FOOT)).graphicsLayer { translationY = -slide.at * slide.way }, onPage)
    }
}

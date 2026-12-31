package com.directgames.ui

import androidx.activity.compose.BackHandler
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.animateDpAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.snap
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.blur
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.lerp
import com.directgames.R
import com.directgames.core.GameEntry
import com.directgames.core.Settings
import com.directgames.core.Words
import com.directgames.stores.Downloads
import com.directgames.stores.Shelf

/** What the XMB Home can ask for. */
internal class HomeDoes(
    val front: (GameEntry) -> Unit, val play: (GameEntry) -> Unit, val details: (GameEntry) -> Unit, val options: (GameEntry) -> Unit,
    val artwork: (GameEntry) -> Unit, val remove: (GameEntry) -> Unit, val add: () -> Unit, val search: () -> Unit, val noSearch: () -> Unit,
)

private val CORNER = RoundedCornerShape(2.dp)
private val NAVY = Color(0xFF060B16)
private val OVER_ART = Shadow(Color.Black.copy(alpha = 0.7f), Offset(0f, 2f), 6f)

/** The chosen game's background over the whole screen; blurred and darker while its options are [open]. */
@Composable
internal fun XmbHomeBackdrop(game: GameEntry?, open: Boolean) {
    val lift by animateFloatAsState(if (open) 1f else 0f, if (moving()) tween(300) else snap(), label = "lift")
    // A store's picture may just have arrived.
    Shelf.pictures
    Box(Modifier.fillMaxSize().background(Night)) {
        Crossfade(game.takeIf { Settings.art != "off" }, Modifier.fillMaxSize(), if (moving()) tween(500) else snap(), label = "backdrop") { g ->
            if (g != null) {
                val art = g.art.takeIf { it.isFile }
                val picture = rememberPicture(art ?: g.picture(), if (art != null) 1920 else 480, g.artDate)
                // Without a background of its own, the cover stands in, too soft to show its edges.
                if (picture != null) Image(picture, null, Modifier.fillMaxSize().blur(if (art == null) 36.dp else 24.dp * lift), alignment = Alignment.TopCenter, contentScale = ContentScale.Crop, alpha = if (art == null) 0.6f else 1f)
            }
        }
        Box(Modifier.fillMaxSize().background(Brush.verticalGradient(0f to Color.Black.copy(alpha = 0.55f), 0.2f to Color.Transparent, 0.62f to NAVY.copy(alpha = 0f), 0.81f to NAVY.copy(alpha = 0.47f), 1f to NAVY.copy(alpha = 0.88f))))
        if (lift > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f * lift)))
    }
}

/** A row of the games one has, the last played first as a wide card; on the chosen one, A brings its options below it. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun XmbHome(games: List<GameEntry>, front: GameEntry?, search: String, open: Boolean, onOpen: (Boolean) -> Unit, /** The page below that was seen last. */ below: Int, onBelow: (Int) -> Unit, does: HomeDoes) {
    BackHandler(open) { onOpen(false) }
    BackHandler(!open && search.isNotEmpty()) { does.noSearch() }
    var drag by remember { mutableFloatStateOf(0f) }
    BoxWithConstraints(
        Modifier.fillMaxSize()
            // A finger pushing up brings the pages below, as Down does.
            .pointerInput(open, below) { detectVerticalDragGestures(onDragStart = { drag = 0f }, onDragEnd = { if (!open && drag < -60.dp.toPx()) onBelow(below) }) { _, d -> drag += d } }
            .onPreviewKeyEvent { e ->
            val g = front
            when {
                !open && e.key == Key.DirectionDown -> { if (e.type == KeyEventType.KeyDown && e.nativeKeyEvent.repeatCount == 0) onBelow(below); true }
                e.key == Key.ButtonStart -> { if (e.type == KeyEventType.KeyUp) does.add(); true }
                e.key == Key.ButtonX && g != null && g.here -> { if (e.type == KeyEventType.KeyUp) does.options(g); true }
                else -> false
            }
        },
    ) {
        val tall = maxHeight
        val across = maxWidth
        val cover = tall * 0.36f
        val edge = across * 0.048f
        val under = 44.dp
        val floor by animateDpAsState(if (open) tall * 0.47f else tall * 0.20f - under, if (moving()) tween(300) else snap(), label = "floor")
        val lift by animateFloatAsState(if (open) 1f else 0f, if (moving()) tween(300) else snap(), label = "lift")
        val list = rememberLazyListState()
        val card = remember { FocusRequester() }
        val first = remember { FocusRequester() }
        val at = games.indexOfFirst { it.id == front?.id }.coerceAtLeast(0)
        FocusFirst(card, games.isEmpty())
        var was by remember { mutableStateOf(false) }
        LaunchedEffect(open) {
            if (!open && !was) return@LaunchedEffect
            was = open
            if (open) list.animateScrollToItem(at)
            // What has just appeared can be chosen a moment later.
            repeat(12) { withFrameNanos { }; if (runCatching { (if (open) first else card).requestFocus() }.getOrDefault(false)) return@LaunchedEffect }
        }

        if (games.isEmpty()) Column(Modifier.align(Alignment.Center), Arrangement.spacedBy(16.dp), Alignment.CenterHorizontally) {
            Text(if (search.isEmpty()) "Add your first game" else "No games found", color = Color.White, style = MaterialTheme.typography.headlineMedium)
            PillButton("Add game", main = true, focus = card) { does.add() }
        } else LazyRow(
            Modifier.align(Alignment.BottomStart).fillMaxWidth().padding(bottom = floor), list,
            PaddingValues(start = edge, end = if (open) across - edge else edge),
            horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.Bottom, userScrollEnabled = !open,
        ) {
            itemsIndexed(games, key = { _, g -> g.id }) { i, g ->
                val chosen = g.id == front?.id
                val size by animateFloatAsState(if (!chosen) 1f else if (open) 1.14f else 1.06f, if (moving()) tween(160) else snap(), label = "size")
                val wide = i == 0
                val width = cover * (if (wide) 460f / 215f else 2f / 3f) * size
                Column(Modifier.width(width)) {
                    Box(
                        Modifier.size(width, cover * size).then(if (chosen) Modifier.focusRequester(card) else Modifier).focusProperties { canFocus = !open }
                            .onFocusChanged { if (it.isFocused) does.front(g) }.clip(CORNER)
                            .combinedClickable(onLongClick = { does.front(g); onOpen(true) }) { if (!chosen) { does.front(g); onOpen(false) } else onOpen(!open) }
                            .semantics { contentDescription = g.name }.background(Xmb.palette.tile)
                            .then(if (chosen) Modifier.border(2.dp, Color.White.copy(alpha = 0.85f), CORNER) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        HomeCard(g, wide)
                        if (!chosen && lift > 0f) Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.45f * lift)))
                    }
                    Box(Modifier.height(under)) {
                        if (chosen && !open) Column(Modifier.wrapContentWidth(Alignment.Start, unbounded = true).padding(start = 8.dp, top = 4.dp)) {
                            Text(g.name, color = Color.White, maxLines = 1, style = MaterialTheme.typography.titleMedium.copy(shadow = OVER_ART))
                            Text(played(g), color = Color.White.copy(alpha = 0.9f), maxLines = 1, style = MaterialTheme.typography.labelMedium.copy(shadow = OVER_ART))
                        }
                    }
                }
            }
        }

        val g = front
        if (open && g != null) Row(Modifier.align(Alignment.BottomStart).fillMaxWidth().height(tall * 0.45f).padding(start = edge), Arrangement.spacedBy(24.dp)) {
            Column(Modifier.width(240.dp).verticalScroll(rememberScrollState()), Arrangement.spacedBy(2.dp)) {
                HomeLine(R.drawable.play, g.main, first) { does.play(g) }
                HomeLine(R.drawable.pencil, "Details") { does.details(g) }
                if (g.here) {
                    HomeLine(R.drawable.cog, "Options") { does.options(g) }
                    HomeLine(R.drawable.image, "Artwork") { does.artwork(g) }
                    HomeLine(R.drawable.bin, if (remember(g.id) { Downloads.ours(g) != null }) "Uninstall" else "Remove", warn = true) { does.remove(g) }
                }
            }
            Column(Modifier.padding(top = 4.dp), Arrangement.spacedBy(10.dp)) {
                val kind = g.origin?.store?.short ?: if (g.app != null) "Android" else "Windows"
                Text(kind.uppercase(), Modifier.background(if (g.app != null && g.origin == null) Color(0xFF34D399) else Color.White.copy(alpha = 0.16f), RoundedCornerShape(5.dp)).padding(horizontal = 9.dp, vertical = 3.dp),
                    color = if (g.app != null && g.origin == null) Color(0xFF07240F) else Color.White, style = MaterialTheme.typography.labelLarge)
                Text(played(g), color = Color.White, style = MaterialTheme.typography.bodyLarge.copy(shadow = OVER_ART))
            }
        }

        if (!open) XmbRail(null, below, Modifier.align(Alignment.BottomCenter).padding(bottom = 10.dp), onBelow)

        Row(Modifier.align(Alignment.BottomEnd).padding(end = 20.dp, bottom = 10.dp), Arrangement.spacedBy(14.dp)) {
            if (open) Hint("B", "Back") { onOpen(false) }
            else {
                if (search.isNotEmpty()) Hint("B", search) { does.noSearch() }
                Hint("≡", "Add Game") { does.add() }
                Hint("Y", "Search") { does.search() }
            }
        }
    }
}

/** "▶ Yesterday", or that it has not been played. */
@Composable
private fun played(g: GameEntry): String = remember(g.lastPlayed) { if (g.lastPlayed > 0) ago(g.lastPlayed)?.let { "▶  $it" } else null } ?: Words.of("Not played yet")

@Composable
private fun BoxScope.HomeCard(g: GameEntry, wide: Boolean) {
    Shelf.pictures
    val landscape = if (wide) g.capsule.takeIf { it.isFile } ?: g.art.takeIf { it.isFile } else null
    val picture = rememberPicture(landscape ?: g.picture(), if (wide) 920 else 420, g.artDate)
    if (picture != null && (landscape != null || g.cover.isFile)) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop)
    else Column(Modifier.padding(10.dp), Arrangement.spacedBy(8.dp), Alignment.CenterHorizontally) {
        if (picture != null) Image(picture, null, Modifier.size(56.dp))
        Text(g.name, color = Color.White, textAlign = TextAlign.Center, maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
    }
    val mark = Modifier.align(Alignment.BottomEnd).padding(7.dp).size(20.dp)
    when {
        g.origin != null -> Image(painterResource(g.origin.store.picture), null, mark)
        g.app != null -> Image(painterResource(R.drawable.android_head), null, mark, colorFilter = ColorFilter.tint(Color(0xFF3DDC84)))
        else -> Image(painterResource(R.drawable.program), null, mark, colorFilter = ColorFilter.tint(Color.White))
    }
}

/** One of a game's options: its picture in a box that is ringed while the controller is on it, and its name. */
@Composable
private fun HomeLine(picture: Int, name: String, focus: FocusRequester? = null, warn: Boolean = false, onClick: () -> Unit) {
    val source = remember { MutableInteractionSource() }
    val focused by source.collectIsFocusedAsState()
    val ink = (if (warn) Color(0xFFFF8A8A) else Color.White).copy(alpha = if (focused) 1f else 0.7f)
    Row(
        Modifier.fillMaxWidth().then(if (focus != null) Modifier.focusRequester(focus) else Modifier).clickable(source, null, onClick = onClick).heightIn(min = 36.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        Box(Modifier.size(34.dp).then(if (focused) Modifier.marked(RoundedCornerShape(10.dp)) else Modifier), contentAlignment = Alignment.Center) {
            Image(painterResource(picture), null, Modifier.size(18.dp), colorFilter = ColorFilter.tint(ink))
        }
        Text(name, color = ink, maxLines = 1, style = if (focused) MaterialTheme.typography.titleMedium else MaterialTheme.typography.bodyLarge)
    }
}

/** A controller's button and what it does; a finger can press it, too. */
@Composable
private fun Hint(key: String, does: String, onClick: () -> Unit) = Row(
    Modifier.focusProperties { canFocus = false }.clip(RoundedCornerShape(50)).clickable(onClick = onClick).padding(4.dp),
    Arrangement.spacedBy(6.dp), Alignment.CenterVertically,
) {
    Box(Modifier.size(24.dp).border(1.5.dp, Color.White.copy(alpha = 0.55f), CircleShape), contentAlignment = Alignment.Center) { Text(key, color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium) }
    Text(does, color = Color.White.copy(alpha = 0.85f), maxLines = 1, style = MaterialTheme.typography.labelLarge)
}

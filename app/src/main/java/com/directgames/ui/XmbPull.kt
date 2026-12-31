package com.directgames.ui

import androidx.compose.ui.text.font.FontWeight
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.detectVerticalDragGestures
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.input.nestedscroll.NestedScrollConnection
import androidx.compose.ui.input.nestedscroll.NestedScrollSource
import androidx.compose.ui.input.nestedscroll.nestedScroll
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Velocity
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.min
import androidx.compose.ui.unit.sp
import com.directgames.core.Words
import com.directgames.stores.Engine
import com.directgames.stores.Shelf
import com.directgames.stores.StoreId
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.repeatOnLifecycle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

/** The pages on the XMB's bar; the others rise from below Home. */
internal val XMB_BAR = listOf(0, 2, 4, 5)

/** The pages below Home, by their number, in their order: Stores, Downloads, Friends, Retro. */
internal val XMB_PULL = listOf(1, 6, 7, 3)
internal const val DOWNLOADS = 6
internal const val FRIENDS = 7
private val NAMES = mapOf(1 to "Stores", DOWNLOADS to "Downloads", FRIENDS to "Friends", 3 to "Retro")

/** The words of the pages below Home. [now] ringed: the page that is shown; null: they only peek out under the games. */
/** How many friends on Steam are online, as last heard; it stays while the row is drawn anew. */
private var friendsOnline by mutableIntStateOf(0)

/** Asked when Steam says something about a friend, and every half minute while the app is in front. */
@Composable
private fun CountFriends() {
    val steam = Shelf.steam
    var news by remember { mutableIntStateOf(0) }
    DisposableEffect(Unit) {
        val l = { s: StoreId, what: String, _: JSONObject -> if (s == StoreId.STEAM && what == "friend") news++ }
        Engine.listeners += l
        onDispose { Engine.listeners -= l }
    }
    val life = LocalLifecycleOwner.current
    val who = Shelf.accounts[StoreId.STEAM]
    // Another account has other friends.
    LaunchedEffect(who) { friendsOnline = 0 }
    LaunchedEffect(steam, news, life, who) {
        if (steam != "online" && steam != "game") { if (steam != "connecting") friendsOnline = 0; return@LaunchedEffect }
        life.repeatOnLifecycle(Lifecycle.State.STARTED) {
            while (true) {
                withContext(Dispatchers.IO) { runCatching { askStore(StoreId.STEAM, "friends", JSONObject()) as JSONArray } }
                    .onSuccess { all -> friendsOnline = (0 until all.length()).count { all.getJSONObject(it).optString("state") in setOf("game", "online", "away") } }
                delay(30_000)
            }
        }
    }
}

/**
 * A finger pushing down on a page below Home brings Home back. A list that has been scrolled goes back to its start first;
 * the next push leaves. What starts at the very top edge is for Android's notifications.
 */
@Composable
internal fun Modifier.pullHome(on: Boolean, home: () -> Unit): Modifier {
    val go by rememberUpdatedState(home)
    val pull = remember { Pull() }
    if (!on) return this
    val edge = with(LocalDensity.current) { 40.dp.toPx() }
    val far = with(LocalDensity.current) { 60.dp.toPx() }
    val lists = remember(edge, far) {
        // What a list under the finger does not take.
        object : NestedScrollConnection {
            override fun onPostScroll(consumed: Offset, available: Offset, source: NestedScrollSource): Offset {
                if (source == NestedScrollSource.UserInput) { if (consumed.y != 0f) pull.scrolled = true else pull.left += available.y }
                return Offset.Zero
            }
            override suspend fun onPreFling(available: Velocity): Velocity {
                if (!pull.scrolled && pull.from > edge && pull.left > far) { pull.left = 0f; go() }
                return Velocity.Zero
            }
        }
    }
    return nestedScroll(lists)
        .pointerInput(Unit) { awaitEachGesture { pull.from = awaitFirstDown(false, PointerEventPass.Initial).position.y; pull.left = 0f; pull.scrolled = false } }
        // Where there is no list under the finger.
        .pointerInput(edge, far) {
            var down = 0f
            detectVerticalDragGestures(onDragStart = { down = 0f }, onDragEnd = { if (pull.from > edge && down > far) go() }) { _, d -> down += d }
        }
}

/** What one finger has done so far: where it went down, how far no list took it, and whether one has moved. */
private class Pull { var from = 0f; var left = 0f; var scrolled = false }

@Composable
internal fun XmbRail(now: Int?, last: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    val m = measure()
    CountFriends()
    Row(modifier, Arrangement.spacedBy(m.dp(8), Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (now != null) XmbKey("L2")
        for (page in XMB_PULL) {
            val shape = RoundedCornerShape(50)
            val on = page == now
            Box(
                Modifier.then(if (now == null) Modifier.focusProperties { canFocus = false }.clickable { onPick(page) } else Modifier.choice(shape, wait = true) { onPick(page) })
                    .then(if (on) Modifier.border(m.dp(3), Color.White.copy(alpha = 0.85f), shape) else Modifier).height(m.dp(66)).padding(horizontal = m.dp(21)),
                contentAlignment = Alignment.Center,
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(m.dp(8))) {
                    Text(Words.of(NAMES.getValue(page)).uppercase(), color = Color.White.copy(alpha = if (on || now == null && page == last) 1f else 0.8f), maxLines = 1,
                        fontSize = m.sp(19), style = MaterialTheme.typography.labelLarge.copy(letterSpacing = m.sp(1.5)))
                    if (page == FRIENDS && friendsOnline > 0) Box(
                        Modifier.semantics { contentDescription = "$friendsOnline friends online" }.background(Color(0xFF3DDC84), CircleShape)
                            .height(m.dp(27)).widthIn(min = m.dp(34)).padding(horizontal = m.dp(7)),
                        contentAlignment = Alignment.Center,
                    ) { Text("$friendsOnline", color = Color(0xFF06230F), maxLines = 1, fontSize = m.sp(17), lineHeight = m.sp(19), fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelLarge) }
                }
            }
        }
        if (now != null) XmbKey("R2")
    }
}

/** A store's own colour, for its tile. */
private val StoreId.shade get() = when (this) {
    StoreId.STEAM -> Color(0xFF1B2838); StoreId.EPIC -> Color(0xFF232323); StoreId.GOG -> Color(0xFF5C2D91); StoreId.AMAZON -> Color(0xFF232F3E)
    StoreId.XBOX -> Color(0xFF107C10); StoreId.EA -> Color(0xFF7A2430); StoreId.UBISOFT -> Color(0xFF223F8F); StoreId.ROCKSTAR -> Color(0xFF7A5E0A)
}

/** All stores as large tiles, four in a row. */
@Composable
internal fun XmbStoreTiles(onPick: (StoreId) -> Unit) {
    val first = remember { FocusRequester() }
    FocusFirst(first, Unit)
    val m = measure()
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.TopCenter) {
        val gap = m.dp(23)
        val wide = min((maxWidth - gap * 5) / 4, m.dp(326))
        val high = wide
        // Room for the chosen tile to grow.
        Column(Modifier.verticalScroll(rememberScrollState()).padding(top = m.dp(18), bottom = gap), Arrangement.spacedBy(gap), Alignment.CenterHorizontally) {
            for (row in StoreId.entries.chunked(4)) Row(horizontalArrangement = Arrangement.spacedBy(gap)) {
                for (s in row) {
                    val account = Shelf.accounts[s]
                    val shape = RoundedCornerShape(10.dp)
                    val says = when {
                        account == null -> "Sign in"
                        Shelf.problems[s] != null -> Shelf.problems[s]!!
                        !s.sells -> account
                        Shelf.reading[s] == true -> "Looking…"
                        else -> (Shelf.owned[s]?.size ?: 0).let { if (it == 1) "1 game" else "$it games" }
                    }
                    Column(
                        Modifier.size(wide, high).choice(shape, 1.04f, first.takeIf { s == StoreId.STEAM }) { onPick(s) }
                            .background(Brush.verticalGradient(listOf(s.shade, s.shade.copy(alpha = 0.72f)))).border(1.dp, Color.White.copy(alpha = 0.13f), shape).padding(8.dp),
                        Arrangement.spacedBy(6.dp, Alignment.CenterVertically), Alignment.CenterHorizontally,
                    ) {
                        // Xbox's own green would vanish on its tile.
                        Image(painterResource(s.picture), null, Modifier.size(high * 0.4f), colorFilter = if (s == StoreId.XBOX) ColorFilter.tint(Color.White) else null)
                        Text(s.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = m.sp(36), lineHeight = m.sp(46), fontWeight = FontWeight.ExtraBold, style = MaterialTheme.typography.labelLarge)
                        Text(says, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = m.sp(29), lineHeight = m.sp(36), style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

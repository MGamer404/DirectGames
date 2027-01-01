package com.directgames.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import com.directgames.core.GameEntry
import com.directgames.core.Settings
import com.directgames.core.Words
import com.directgames.play.whole
import com.directgames.stores.GameServer
import com.directgames.stores.KeptServers
import com.directgames.stores.Launch
import com.directgames.stores.ServerFilter
import com.directgames.stores.ServerList
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.withContext

private val GREEN = Color(0xFF4ADE80)
private val AMBER = Color(0xFFFACC15)
private val RED = Color(0xFFF87171)

/** The servers players run for a game; choosing one starts the game on it. */
@Composable
fun ServersPage(game: GameEntry, onClose: () -> Unit, list: ServerList = remember(game.id) { ServerList(game) }, onJoin: (GameServer) -> Unit) {
    var filter by remember { mutableStateOf(ServerFilter.ALL) }
    var room by remember { mutableStateOf(Settings.serverRoom) }
    var people by remember { mutableStateOf(Settings.serverPeople) }
    var map by remember { mutableStateOf<String?>(null) }
    var maps by remember { mutableStateOf(false) }
    var turn by remember { mutableIntStateOf(0) }
    var starred by remember { mutableStateOf(Settings.servers) }
    val own = remember(starred) { starred.filter { it.startsWith("${game.id}|") }.map { it.substringAfter('|') }.toSet() }
    fun star(s: GameServer) { val k = "${game.id}|${s.join}"; starred = starred.let { if (k in it) it - k else it + k }; Settings.servers = starred; KeptServers.keep(game.id, s) }
    val played = remember { KeptServers.played(game.id) }
    LaunchedEffect(game.id, turn) { withContext(Dispatchers.IO) { list.load { isActive } } }
    val all = list.all
    val shown = remember(all, filter, own, map, room, people) { ServerList.order(all.orEmpty(), filter, own, map, room, people, played) }
    var at by remember { mutableStateOf<String?>(null) }
    // The controller is on its star, not on the server itself.
    var onStar by remember { mutableStateOf(false) }
    Dialog(onClose, DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false)) { SameSize {
        val view = LocalView.current
        SideEffect { (view.parent as? DialogWindowProvider)?.window?.whole() }
        val first = remember { FocusRequester() }
        val rows = rememberLazyListState()
        // Until there is a server to stand on; not anew with every time that comes in.
        FocusFirst(first, listOf(filter, map, shown.isEmpty()))
        BoxWithConstraints(Modifier.fillMaxSize().background(Night).onPreviewKeyEvent { e ->
            val step = shoulder(e)
            val on = shown.firstOrNull { it.at == at }
            when {
                step != 0 -> { if (e.type == KeyEventType.KeyDown) filter = ServerFilter.entries.let { it[(it.indexOf(filter) + step).mod(it.size)] }; true }
                e.key == Key.ButtonX -> { if (e.type == KeyEventType.KeyUp) turn++; true }
                e.key == Key.ButtonY && on != null -> { if (e.type == KeyEventType.KeyUp) star(on); true }
                else -> false
            }
        }) {
            val wide = maxWidth > maxHeight
            Backdrop(if (Settings.art == "off") null else game.picture())
            Column(Modifier.fillMaxSize().safeDrawingPadding()) {
                Row(Modifier.fillMaxWidth().padding(start = 16.dp, end = 16.dp, top = 12.dp), Arrangement.spacedBy(12.dp), Alignment.CenterVertically) {
                    Back(Modifier, onClose)
                    Column(Modifier.weight(1f)) {
                        Text("Servers", color = Color.White, fontWeight = FontWeight.Black, style = MaterialTheme.typography.titleLarge)
                        Name(game.name, color = Color.White.copy(alpha = 0.6f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.labelMedium)
                    }
                    if (wide) Chips(filter, map, list, { filter = it }, { maps = true }, { turn++ }, room, people, { room = !room; Settings.serverRoom = room }, { people = !people; Settings.serverPeople = people })
                }
                if (!wide) Box(Modifier.padding(start = 12.dp, top = 8.dp)) { Chips(filter, map, list, { filter = it }, { maps = true }, { turn++ }, room, people, { room = !room; Settings.serverRoom = room }, { people = !people; Settings.serverPeople = people }) }
                if (list.loading) LinearProgressIndicator(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 6.dp).height(3.dp)) else Spacer(Modifier.height(15.dp))
                Box(Modifier.weight(1f).fillMaxWidth()) {
                    when {
                        all == null && list.wrong == null -> {}
                        all == null -> Column(Modifier.align(Alignment.Center).padding(24.dp), Arrangement.spacedBy(14.dp), Alignment.CenterHorizontally) { Text(list.wrong!!, color = Color.White); PillButton("Try again", focus = first) { turn++ } }
                        shown.isEmpty() -> Text(if (filter == ServerFilter.STARRED && own.isEmpty()) "No favorites yet" else "No servers found", Modifier.align(Alignment.Center).padding(24.dp), color = Color.White)
                        else -> LazyColumn(Modifier.fillMaxSize(), rows, PaddingValues(start = 10.dp, end = 16.dp, top = 2.dp, bottom = 16.dp), verticalArrangement = Arrangement.spacedBy(7.dp)) {
                            itemsIndexed(shown, key = { _, s -> s.at }) { i, s -> Server(game, s, wide, s.join in own, s.at == at && !onStar, if (i == 0) first else null, { at = s.at; onStar = it }, { star(s) }) { KeptServers.keep(game.id, s, System.currentTimeMillis()); onJoin(s) } }
                        }
                    }
                }
            }
        }
        if (maps) MapsSheet(ServerList.order(all.orEmpty(), filter, own, null, room, people, played), map, { maps = false }) { map = it; maps = false }
    } }
}

@Composable
private fun Chips(filter: ServerFilter, map: String?, list: ServerList, onFilter: (ServerFilter) -> Unit, onMaps: () -> Unit, onAgain: () -> Unit, room: Boolean, people: Boolean, onRoom: () -> Unit, onPeople: () -> Unit) =
    LazyRow(contentPadding = PaddingValues(vertical = 3.dp, horizontal = 3.dp), horizontalArrangement = Arrangement.spacedBy(5.dp), verticalAlignment = Alignment.CenterVertically) {
        items(ServerFilter.entries, key = { it.name }) { f -> Chip(f.title, f == filter) { onFilter(f) } }
        item(key = "room") { Chip("Not full", mark = room, onClick = onRoom) }
        item(key = "people") { Chip("Not empty", mark = people, onClick = onPeople) }
        item(key = "map") { Chip(map?.let { ServerList.mapName(it) } ?: "Map", map != null, onClick = onMaps) }
        item(key = "again") { Chip("Refresh") { if (!list.loading) onAgain() } }
    }

/** [on]: chosen instead of the others. [mark]: switched on or off beside them. */
@Composable
private fun Chip(name: String, on: Boolean = false, mark: Boolean? = null, onClick: () -> Unit) = Row(
    Modifier.choice(RoundedCornerShape(50), onClick = onClick).background(if (on) Cyan else if (mark == true) Cyan.copy(alpha = 0.22f) else Color(0xA8101A2C)).height(31.dp).padding(horizontal = 10.dp),
    Arrangement.spacedBy(5.dp), Alignment.CenterVertically,
) {
    val style = MaterialTheme.typography.labelMedium
    if (mark != null) Name(if (mark) "✓" else "○", color = if (mark) Cyan else Color.White.copy(alpha = 0.45f), fontWeight = FontWeight.Bold, style = style)
    Text(name, color = if (on) Color(0xFF00252C) else if (mark == true) Cyan else Color.White, fontWeight = if (on) FontWeight.Bold else FontWeight.Medium, maxLines = 1, style = style)
}

@Composable
private fun MapsSheet(all: List<GameServer>, now: String?, onClose: () -> Unit, onPick: (String?) -> Unit) = Sheet("Map", onClose) {
    Line("All maps", "${all.size}", now == null) { onPick(null) }
    for ((m, n) in remember(all) { all.groupingBy { it.map }.eachCount().filterKeys { it.isNotEmpty() }.entries.sortedWith(compareByDescending<Map.Entry<String, Int>> { it.value }.thenBy { it.key }).take(60).map { it.key to it.value } }) Line(ServerList.mapName(m), "$n", now == m, id = m) { onPick(m) }
}

/** The star stands left of the server, so that left and right of a controller go from one to the other. */
@Composable
private fun Server(game: GameEntry, s: GameServer, wide: Boolean, star: Boolean, on: Boolean, focus: FocusRequester?, onFocus: (Boolean) -> Unit, onStar: () -> Unit, onJoin: () -> Unit) = Row(Modifier.fillMaxWidth(), Arrangement.spacedBy(6.dp), Alignment.CenterVertically) {
    val small = MaterialTheme.typography.labelMedium
    val name = Words.of("Favorites")
    Box(Modifier.size(42.dp).choice(CircleShape, 1.08f, onFocus = { onFocus(true) }, onClick = onStar).semantics { contentDescription = name }, contentAlignment = Alignment.Center) { Name(if (star) "★" else "☆", color = if (star) AMBER else Color.White.copy(alpha = 0.45f), style = MaterialTheme.typography.titleLarge) }
    Row(
        Modifier.weight(1f).choice(RoundedCornerShape(16.dp), 1.01f, focus, { onFocus(false) }, onLong = onStar, onClick = onJoin).background(Color.White.copy(alpha = 0.08f)).padding(start = 8.dp, end = 12.dp, top = 7.dp, bottom = 7.dp),
        Arrangement.spacedBy(12.dp), Alignment.CenterVertically,
    ) {
        val picture = rememberPicture(remember(s.map) { ServerList.picture(Launch.place(game), s.map) }, 320)
        Box(Modifier.size(if (wide) 92.dp else 76.dp, 52.dp).clip(RoundedCornerShape(10.dp)).background(Brush.linearGradient(listOf(Indigo.copy(alpha = 0.35f), Cyan.copy(alpha = 0.18f))))) { if (picture != null) Image(picture, null, Modifier.fillMaxSize(), contentScale = ContentScale.Crop) }
        Column(Modifier.weight(1f), Arrangement.spacedBy(3.dp)) {
            Name(s.name, color = Color.White, fontWeight = FontWeight.Bold, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyLarge)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalAlignment = Alignment.CenterVertically) {
                Name(ServerList.mapName(s.map), Modifier.weight(1f, fill = false), color = Color.White.copy(alpha = 0.65f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = small)
                if (s.secure) Text("Protected", Modifier.background(GREEN.copy(alpha = 0.16f), RoundedCornerShape(50)).padding(horizontal = 8.dp, vertical = 1.dp), color = GREEN, fontWeight = FontWeight.SemiBold, maxLines = 1, style = small)
            }
            if (!wide) Row(Modifier.padding(top = 2.dp), Arrangement.spacedBy(14.dp), Alignment.CenterVertically) { People(s, Modifier.width(96.dp)); Time(s) }
        }
        if (wide) {
            People(s, Modifier.width(112.dp))
            Box(Modifier.width(92.dp)) { Time(s) }
            Text("Join", Modifier.background(if (on) Brush.horizontalGradient(listOf(Cyan, Color(0xFF38BDF8))) else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.12f), Color.White.copy(alpha = 0.12f))), RoundedCornerShape(50)).padding(horizontal = 20.dp, vertical = 9.dp), color = if (on) Color(0xFF00252C) else Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1)
        }
    }
}

@Composable
private fun People(s: GameServer, modifier: Modifier) = Column(modifier, Arrangement.spacedBy(5.dp)) {
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
        Name(Words.of("{} of {}", "${s.people}", "${s.max}"), color = Color.White, fontWeight = FontWeight.SemiBold, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
        if (s.people == 0 && s.bots > 0) Text("Bots", color = Color.White.copy(alpha = 0.55f), maxLines = 1, style = MaterialTheme.typography.labelSmall)
    }
    Canvas(Modifier.fillMaxWidth().height(4.dp)) {
        val round = CornerRadius(size.height / 2)
        drawRoundRect(Color.White.copy(alpha = 0.16f), cornerRadius = round)
        if (s.max > 0 && s.people > 0) drawRoundRect(Brush.horizontalGradient(listOf(Cyan, Indigo)), size = Size((size.width * s.people / s.max).coerceIn(size.height, size.width), size.height), cornerRadius = round)
    }
}

@Composable
private fun Time(s: GameServer) {
    val (colour, bars) = when { s.ms <= 0 -> Color.White.copy(alpha = 0.4f) to 0; s.ms < 60 -> GREEN to 4; s.ms < 100 -> GREEN to 3; s.ms < 140 -> AMBER to 2; else -> RED to 1 }
    Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        Canvas(Modifier.size(19.dp, 16.dp).padding(bottom = 2.dp)) {
            val w = size.width / 5.5f
            for (i in 0..3) { val h = size.height * (i + 1) / 4; drawRoundRect(if (i < bars) colour else Color.White.copy(alpha = 0.18f), Offset(i * w * 1.5f, size.height - h), Size(w, h), CornerRadius(w / 2)) }
        }
        Name(if (s.ms > 0) "${s.ms} ms" else "…", color = colour, fontWeight = FontWeight.SemiBold, maxLines = 1, style = MaterialTheme.typography.bodyMedium)
    }
}

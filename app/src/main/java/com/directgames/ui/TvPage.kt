package com.directgames.ui

import android.widget.Toast
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.directgames.MainActivity
import com.directgames.beam.ToTv
import com.directgames.beam.Wire
import com.directgames.core.GameEntry
import com.directgames.core.Settings
import com.directgames.core.Tvs
import com.directgames.core.Words
import com.directgames.play.GuestActivity
import com.directgames.play.PlayScreen

private val READY = Color(0xFF34D399)
private val AWAY = Color(0xFF78829A)

/** What a television does, in one word and a colour. */
private fun state(t: Tvs.Tv, here: ToTv.Found?, chosen: Boolean): Pair<String, Color> = when {
    here == null -> "Off" to AWAY
    chosen -> "Connected" to READY
    here.state == Wire.READY_FOR_MORE -> "Ready" to Cyan
    else -> "In use" to Color(0xFFF7B955)
}

/** The televisions in the home: which one shows the games, and what each is to do. */
@Composable
internal fun TvPage(activity: MainActivity, games: List<GameEntry>, onPlay: () -> Unit) {
    DisposableEffect(Unit) { ToTv.look(); onDispose { ToTv.rest() } }
    Settings.changes
    val all = Tvs.all
    val found = ToTv.found
    val chosen = Tvs.chosen
    var settings by remember { mutableStateOf<String?>(null) }
    /** What to do on which television: play along, or only watch. */
    var joins by remember { mutableStateOf<Boolean?>(null) }
    val first = remember { FocusRequester() }
    // Once more when the one on top is found: its first button is another one then.
    val top = all.sortedWith(compareByDescending<Tvs.Tv> { it.id == chosen }.thenByDescending { t -> found.any { it.id == t.id } }).firstOrNull()?.id
    FocusFirst(first, top to found.any { it.id == top })
    fun join(id: String, watch: Boolean) { ToTv.here(id)?.let { GuestActivity.open(activity, it, Tvs.of(id)?.title ?: it.name, watch) } }
    fun ask(watch: Boolean) {
        val l = found.filter { !watch || it.state != Wire.READY_FOR_MORE }
        when (l.size) { 0 -> Toast.makeText(activity, Words.of(if (watch) "No TV plays anything" else "No TV found"), Toast.LENGTH_LONG).show(); 1 -> join(l[0].id, watch); else -> joins = watch }
    }
    Column(Modifier.fillMaxSize()) {
        LazyRow(Modifier.fillMaxWidth(), contentPadding = PaddingValues(horizontal = 14.dp, vertical = 8.dp), horizontalArrangement = Arrangement.spacedBy(5.dp)) {
            item { PortChip("Play a game on a TV", null, true) { if (chosen == null) (found.firstOrNull { it.state == Wire.READY_FOR_MORE } ?: found.firstOrNull())?.let { Tvs.chosen = it.id }; if (Tvs.chosen == null) ask(false) else onPlay() } }
            item { PortChip("Join as a controller", null, false) { ask(false) } }
            item { PortChip("Watch along", null, false) { ask(true) } }
        }
        LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(start = 14.dp, end = 14.dp, top = 4.dp, bottom = 20.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            itemsIndexed(all.sortedWith(compareByDescending<Tvs.Tv> { it.id == chosen }.thenByDescending { t -> found.any { it.id == t.id } }.thenBy { it.title.lowercase() }), key = { _, t -> t.id }) { i, t ->
                TvCard(t, found.firstOrNull { it.id == t.id }, t.id == chosen, games, if (i == 0) first else null, { ToTv.connect(t.id) }, { ToTv.disconnect() }, { join(t.id, true) }, { settings = t.id }) { Tvs.forget(t.id) }
            }
            item { Text("Open DirectGames-TV on a television in the same Wi-Fi and it appears here", Modifier.fillMaxWidth().padding(18.dp), color = Color.White.copy(alpha = 0.6f), textAlign = TextAlign.Center, style = MaterialTheme.typography.bodyMedium) }
        }
    }
    joins?.let { watch -> Sheet("TV", { joins = null }) { for (f in found.filter { !watch || it.state != Wire.READY_FOR_MORE }) Line(Tvs.of(f.id)?.title ?: f.name, id = f.id) { joins = null; join(f.id, watch) } } }
    settings?.let { id -> Tvs.of(id)?.let { t -> Sheet(t.title, { settings = null }) { TvSettings(t) } } ?: SideEffect { settings = null } }
}

@Composable
private fun TvCard(t: Tvs.Tv, here: ToTv.Found?, chosen: Boolean, games: List<GameEntry>, first: FocusRequester?, onConnect: () -> Unit, onDisconnect: () -> Unit, onWatch: () -> Unit, onSettings: () -> Unit, onForget: () -> Unit) {
    val (word, colour) = if (chosen && here != null && ToTv.said == ToTv.ALLOW) ToTv.ALLOW to Color(0xFFF7B955) else state(t, here, chosen)
    val shape = RoundedCornerShape(22.dp)
    val game = here?.game?.ifEmpty { null }
    val art = remember(game, games) { game?.let { n -> (games.firstOrNull { it.name == n }?.let { g -> g.art.takeIf { it.isFile } ?: g.picture() } ?: com.directgames.retro.RetroGames.games.firstOrNull { it.name == n }?.cover?.takeIf { it.isFile }) } }
    val live = ToTv.looks[t.id]?.let { b -> remember(b) { b.asImageBitmap() } }.takeIf { here != null && t.live }
    val look: () -> Unit = { Tvs.change(t.id) { it.copy(live = !it.live) } }
    val large = chosen || live != null
    BoxWithConstraints(Modifier.fillMaxWidth().then(if (chosen) Modifier.border(2.5.dp, Brush.linearGradient(listOf(Cyan, Indigo)), shape) else Modifier).clip(shape).background(Color.White.copy(alpha = 0.07f)).padding(14.dp)) {
        val wide = maxWidth > 620.dp
        val buttons: @Composable () -> Unit = {
            @OptIn(ExperimentalLayoutApi::class)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (here != null && here.state != Wire.READY_FOR_MORE) PillButton("Watch", onClick = onWatch)
                if (chosen) PillButton("Disconnect", focus = first, onClick = onDisconnect) else if (here != null) PillButton("Connect", main = true, focus = first, onClick = onConnect)
                PillButton("Settings", focus = if (here == null && !chosen) first else null, onClick = onSettings)
                if (here == null && !chosen) PillButton("Forget", onClick = onForget)
            }
        }
        val words: @Composable (Modifier) -> Unit = { m ->
            Column(m, Arrangement.spacedBy(3.dp)) {
                Name(t.title, color = Color.White, fontWeight = FontWeight.Black, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleLarge)
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(Modifier.size(9.dp).background(colour, RoundedCornerShape(50)))
                    Name(Words.of(word) + (game?.let { "  ·  $it" } ?: ""), color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        if (wide) Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(20.dp)) { Television(Modifier.width(if (large) 200.dp else 112.dp), colour, art, live, look); words(Modifier.weight(1f)); buttons() }
        else Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
            if (live != null || chosen && art != null) { Television(Modifier.fillMaxWidth(0.74f).align(Alignment.CenterHorizontally), colour, art, live, look); words(Modifier.fillMaxWidth()) }
            else Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(16.dp)) { Television(Modifier.width(96.dp), colour, art, live, look); words(Modifier.weight(1f)) }
            buttons()
        }
    }
}

/** A television, with what it shows. */
@Composable
private fun Television(modifier: Modifier, colour: Color, art: java.io.File?, live: ImageBitmap?, /** Live or not. */ onTouch: () -> Unit) = Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
    val shape = RoundedCornerShape(7.dp)
    Box(Modifier.fillMaxWidth().aspectRatio(16f / 9f).clip(shape).clickable(onClick = onTouch).focusProperties { canFocus = false }.background(Color(0xFF06090F)).border(2.dp, colour, shape)) { (live ?: rememberPicture(art, 400))?.let { Image(it, null, Modifier.fillMaxSize().padding(3.dp).clip(RoundedCornerShape(5.dp)), contentScale = if (live != null) ContentScale.Fit else ContentScale.Crop) } }
    Canvas(Modifier.padding(top = 3.dp).fillMaxWidth(0.24f).height(3.dp)) { drawRoundRect(colour, cornerRadius = CornerRadius(3f)) }
}

/** What one television is to do. The same lines in the app and in a game's menu. */
@Composable
internal fun TvSettings(t: Tvs.Tv, a: PlayScreen? = null) {
    var naming by remember { mutableStateOf(false) }
    fun set(again: Boolean = false, how: (Tvs.Tv) -> Tvs.Tv) { Tvs.change(t.id, how); if (again && ToTv.now == t.id) ToTv.again() }
    if (a == null) Line("Name", t.title) { naming = true }
    Pick("The TV shows", listOf(Option("The game", false), Option("The same as this device", true)), t.same) { v -> set(true) { it.copy(same = v) } }
    Pick("Picture size", listOf(Option("720p", 720), Option("1080p", 1080)), t.size) { v -> set(true) { it.copy(size = v) } }
    Pick("Picture quality", listOf(Option("Automatic", 0)) + listOf(8, 15, 25, 40).map { Option("$it Mbit/s", it) }, t.most) { v -> set(true) { it.copy(most = v) } }
    Pick("Sound", listOf(Option("On the TV", "tv"), Option("On this device", "here"), Option("On both", "both")), t.sound) { v -> set { it.copy(sound = v) }; a?.let { ToTv.sound(it, v) } }
    if (a != null) PlayerLines(a)
    Pick("Controllers at the TV", listOf(Option("Same player as here", false), Option("Players of their own", true)), t.apart) { v -> set { it.copy(apart = v) } }
    if (!t.same) Pick("This device's screen", listOf(Option("Touch controller", "pad"), Option("Numbers", "numbers"), Option("Menu", "menu")), t.panel) { v -> set { it.copy(panel = v) }; a?.panelAt(v) }
    Line("Numbers on the TV", onOff(t.numbers)) { set { it.copy(numbers = !t.numbers) }; ToTv.numbers(!t.numbers) }
    if (a == null) Line("Live picture", onOff(t.live)) { set { it.copy(live = !t.live) } }
    Line("Stays connected", onOff(t.auto)) { set { it.copy(auto = !t.auto) } }
    if (naming) TextSheet("Name", t.title, { naming = false }) { n -> naming = false; set { it.copy(own = n.trim()) } }
}

/** Who plays as whom: every controller here and at a television, and every device that has joined. */
@Composable
internal fun PlayerLines(a: PlayScreen) {
    var seats by remember { mutableStateOf(a.pads()?.seats().orEmpty()) }
    LaunchedEffect(Unit) { while (true) { seats = a.pads()?.seats().orEmpty(); kotlinx.coroutines.delay(150) } }
    if (seats.isEmpty()) return
    val playing = seats.map { it.player }.filter { it >= 0 }.distinct().size
    Fold("Players", "$playing") {
        Column(Modifier.onPreviewKeyEvent { e -> a.pads()?.note(e.nativeKeyEvent.deviceId); false }, Arrangement.spacedBy(6.dp)) {
            for (s in seats) Pick(s.name, (0..3).map { Option(Words.of("Player {#}", "${it + 1}"), it) } + Option(Words.of("Off"), -1), s.player, (if (s.busy) "●  " else "") + if (s.player < 0) Words.of("Off") else Words.of("Player {#}", "${s.player + 1}"), note = s.where.ifEmpty { null }.takeIf { it != s.name }) { a.pads()?.assign(s.key, it) }
        }
    }
}

/** The tab in a game's menu. */
@Composable
internal fun TvLines(a: PlayScreen) {
    Settings.changes
    val now = ToTv.now
    for (t in Tvs.all.filter { t -> t.id == now || t.id == Tvs.chosen || ToTv.here(t.id) != null }) {
        val (word, colour) = state(t, ToTv.here(t.id), t.id == now)
        Line(t.title, word, chosen = t.id == now, id = t.id, tint = colour, note = ToTv.times.ifEmpty { null }.takeIf { t.id == now }) { if (t.id == now || t.id == Tvs.chosen) ToTv.disconnect() else ToTv.connect(t.id) }
    }
    ToTv.said?.let { Text(it, Modifier.fillMaxWidth().padding(6.dp), color = Color(0xFFF7B955), textAlign = TextAlign.Center) }
    Tvs.of(now)?.let { TvSettings(it, a) }
}
/** Whether that tab is worth showing. */
@Composable internal fun tvThere(): Boolean { Settings.changes; return ToTv.found.isNotEmpty() || Tvs.chosen != null }

package com.directgames.ui

import androidx.activity.compose.BackHandler
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.grid.GridCells
import androidx.compose.foundation.lazy.grid.LazyVerticalGrid
import androidx.compose.foundation.lazy.grid.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.directgames.core.GameEntry
import com.directgames.core.Words
import com.directgames.stores.Shelf
import com.directgames.stores.StoreId
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

/**
 * Everything the account owns at [store], in a grid over the chosen game's background, A to Z. [library]: what is here already,
 * so that an installed game is shown as itself. [covered]: something lies over the grid and has the controller.
 */
@Composable
internal fun XmbStoreGrid(store: StoreId, library: List<GameEntry>, covered: Boolean, onOpen: (GameEntry) -> Unit, onClose: () -> Unit) {
    val m = measure()
    var search by rememberSaveable(store) { mutableStateOf("") }
    var searching by remember { mutableStateOf(false) }
    var managing by remember { mutableStateOf(false) }
    val owned = Shelf.owned[store].orEmpty()
    val games = remember(owned, library, search) {
        val here = library.associateBy { it.id }
        owned.map { o -> here[Shelf.id(o)] ?: Shelf.entry(o) }.distinctBy { it.id }
            .filter { search.isBlank() || it.name.contains(search.trim(), true) }.sortedBy { it.name.lowercase() }
    }
    var shown by rememberSaveable(store) { mutableStateOf<String?>(null) }
    val front = games.firstOrNull { it.id == shown } ?: games.firstOrNull()
    // The large picture comes when one stays with a game.
    LaunchedEffect(front?.id) { val g = front ?: return@LaunchedEffect; delay(300); if (!g.art.isFile) withContext(Shelf.few) { Shelf.fetch(g, true) } }
    val card = remember { FocusRequester() }
    if (!covered && !managing && !searching) FocusFirst(card, Pair(store, games.isEmpty()))
    BackHandler(onBack = onClose)

    Box(
        Modifier.fillMaxSize().background(Night).pointerInput(Unit) { detectTapGestures { } }.onPreviewKeyEvent { e ->
            when (e.key) {
                // They turn the pages underneath, which are not to be seen now.
                Key.ButtonL1, Key.ButtonR1, Key.ButtonL2, Key.ButtonR2 -> true
                Key.ButtonY -> { if (e.type == KeyEventType.KeyUp) searching = true; true }
                Key.ButtonX -> { if (e.type == KeyEventType.KeyUp) managing = true; true }
                else -> false
            }
        },
    ) {
        XmbHomeBackdrop(front, false)
        Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.35f)))
        Column(Modifier.fillMaxSize()) {
            // Search in the middle with the account switch beside it; the two sides are as wide as each other, so nothing lies on anything.
            Row(Modifier.fillMaxWidth().height(m.dp(150)).padding(horizontal = m.dp(95)), Arrangement.spacedBy(m.dp(20)), Alignment.CenterVertically) {
                Box(Modifier.weight(1f), contentAlignment = Alignment.CenterStart) { Chip(Modifier, "‹  " + Words.of("Back"), onClick = onClose) }
                Chip(Modifier.width(m.dp(480)), if (search.isEmpty()) Words.of("Search") else "$search  ✕", faint = search.isEmpty()) {
                    if (search.isEmpty()) searching = true else search = ""
                }
                if (store == StoreId.STEAM) Chip(Modifier.widthIn(max = m.dp(280)), "⇄  " + (Shelf.accounts[store] ?: ""), onClick = { steamSwitcher = true })
                Row(Modifier.weight(1f), Arrangement.spacedBy(m.dp(20), Alignment.End), Alignment.CenterVertically) {
                    Text("${store.short} · ${games.size}", color = Color.White, maxLines = 1, fontSize = m.sp(28), style = MaterialTheme.typography.titleMedium)
                    Chip(Modifier, Words.of("Options"), onClick = { managing = true })
                }
            }
            if (games.isEmpty()) Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text(if (Shelf.reading[store] == true) "Looking…" else "No games found", color = Color.White, fontSize = m.sp(36), style = MaterialTheme.typography.headlineMedium)
            } else LazyVerticalGrid(
                GridCells.Fixed(6), Modifier.weight(1f).fillMaxWidth(),
                contentPadding = PaddingValues(start = m.dp(95), end = m.dp(95), top = m.dp(14), bottom = m.dp(30)),
                horizontalArrangement = Arrangement.spacedBy(m.dp(23)), verticalArrangement = Arrangement.spacedBy(m.dp(23)),
            ) {
                items(games, key = { it.id }) { g ->
                    val chosen = g.id == front?.id
                    val shape = RoundedCornerShape(m.dp(4))
                    LaunchedEffect(g.id) { if (!g.cover.isFile) { delay(150); withContext(Shelf.few) { Shelf.fetch(g, false) } } }
                    Box(
                        Modifier.aspectRatio(2f / 3f).then(if (chosen) Modifier.focusRequester(card) else Modifier)
                            .choice(shape, 1.05f, onFocus = { shown = g.id }) { shown = g.id; onOpen(g) }.semantics { contentDescription = g.name }
                            .background(Xmb.palette.tile).then(if (chosen) Modifier.border(m.dp(4), Color.White.copy(alpha = 0.85f), shape) else Modifier),
                        contentAlignment = Alignment.Center,
                    ) {
                        HomeCard(g, wide = false, mark = false)
                        if (g.here) Text(
                            Words.of("Installed"), Modifier.align(Alignment.TopStart).padding(m.dp(10)).background(Color.Black.copy(alpha = 0.75f), RoundedCornerShape(m.dp(8))).padding(horizontal = m.dp(12), vertical = m.dp(4)),
                            color = Color.White, fontSize = m.sp(18), maxLines = 1, style = MaterialTheme.typography.labelMedium,
                        )
                    }
                }
            }
            // The chosen game's name stands below the grid.
            Box(Modifier.fillMaxWidth().height(m.dp(90)).background(Brush.verticalGradient(listOf(Color.Transparent, Color.Black.copy(alpha = 0.55f)))).padding(horizontal = m.dp(95)), contentAlignment = Alignment.CenterStart) {
                if (front != null) Text(front.name, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = m.sp(32), style = MaterialTheme.typography.titleLarge)
            }
        }
    }
    if (searching) TextSheet("Search", search, { searching = false }) { search = it; shown = null; searching = false }
    if (managing) StoreAccount(store, { managing = false }, onSignedOut = onClose)
}

/** A button of the grid's top line. */
@Composable
private fun Chip(modifier: Modifier, text: String, faint: Boolean = false, onClick: () -> Unit) {
    val m = measure()
    val shape = RoundedCornerShape(50)
    Box(
        modifier.choice(shape, 1.04f, onClick = onClick).clip(shape).frost(shape).height(m.dp(72)).padding(horizontal = m.dp(34)),
        contentAlignment = Alignment.Center,
    ) { Text(text, color = Color.White.copy(alpha = if (faint) 0.6f else 1f), maxLines = 1, overflow = TextOverflow.Ellipsis, fontSize = m.sp(28), style = MaterialTheme.typography.labelLarge) }
}

/** What can be done with the signed-in account of [store]. */
@Composable
private fun StoreAccount(store: StoreId, onClose: () -> Unit, onSignedOut: () -> Unit) {
    val scope = rememberCoroutineScope()
    var friends by remember { mutableStateOf(false) }
    var connection by remember { mutableStateOf(false) }
    if (friends) { FriendsSheet(store, onClose); return }
    if (connection) { ConnectionSheet(onClose); return }
    Sheet(store.title, onClose) {
        Shelf.accounts[store]?.let { Line(it) {} }
        if (store == StoreId.STEAM || store == StoreId.GOG) Line("Friends") { friends = true }
        if (store == StoreId.STEAM) Line("Connection") { connection = true }
        if (store == StoreId.STEAM) Line("Change account") { onClose(); steamSwitcher = true }
        if (store == StoreId.STEAM) Line("Library folders") { onClose(); steamLibraries = true }
        Line("Refresh") { onClose(); scope.launch(Dispatchers.IO) { Shelf.refresh(store) } }
        Line("Sign out", warn = true) { onClose(); onSignedOut(); scope.launch(Dispatchers.IO) { Shelf.signOut(store) } }
    }
}

package com.directgames.ui

import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.directgames.core.GameEntry
import com.directgames.core.Slot
import com.directgames.retro.RetroGame
import com.directgames.retro.RetroHome
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

/** A retro game's pictures, chosen the way a PC game's are: cover, wide cover and background, from the sites or the phone. */
@Composable
internal fun RetroArtSheet(game: RetroGame, onClose: () -> Unit) {
    var entry by remember(game.id) { mutableStateOf<GameEntry?>(null) }
    var open by remember { mutableStateOf("") }
    LaunchedEffect(game.id) { entry = withContext(Dispatchers.IO) { RetroHome.found(RetroHome.entry(game)) } }
    val e = entry
    val slot = Slot.entries.firstOrNull { it.name == open }
    when {
        e == null -> Sheet("Artwork", onClose) { LinearProgressIndicator(Modifier.fillMaxWidth().padding(16.dp)) }
        slot != null -> ArtChooser(e, slot, { open = "" }) { entry = it; if (slot == Slot.COVER) RetroHome.coverChanged(it) }
        open == "match" -> MatchChooser(e, { open = "" }) { entry = it; RetroHome.coverChanged(it) }
        else -> Sheet("Artwork", onClose) { ArtLines(e) { open = it } }
    }
}

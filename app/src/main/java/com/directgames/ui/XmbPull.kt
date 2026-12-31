package com.directgames.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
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
import com.directgames.stores.Shelf
import com.directgames.stores.StoreId

/** The pages on the XMB's bar; the others rise from below Home. */
internal val XMB_BAR = listOf(0, 2, 4, 5)

/** The pages below Home, by their number, in their order: Stores, Downloads, Friends, Retro. */
internal val XMB_PULL = listOf(1, 6, 7, 3)
internal const val DOWNLOADS = 6
internal const val FRIENDS = 7
private val NAMES = mapOf(1 to "Stores", DOWNLOADS to "Downloads", FRIENDS to "Friends", 3 to "Retro")

/** The words of the pages below Home. [now] ringed: the page that is shown; null: they only peek out under the games. */
@Composable
internal fun XmbRail(now: Int?, last: Int, modifier: Modifier = Modifier, onPick: (Int) -> Unit) {
    Row(modifier, Arrangement.spacedBy(10.dp, Alignment.CenterHorizontally), Alignment.CenterVertically) {
        if (now != null && showsKeys()) KeySign("L2")
        for (page in XMB_PULL) {
            val shape = RoundedCornerShape(50)
            val on = page == now
            Box(
                Modifier.then(if (now == null) Modifier.focusProperties { canFocus = false }.clickable { onPick(page) } else Modifier.choice(shape, wait = true) { onPick(page) })
                    .then(if (on) Modifier.border(2.dp, Color.White.copy(alpha = 0.85f), shape) else Modifier).heightIn(min = 32.dp).padding(horizontal = 14.dp),
                contentAlignment = Alignment.Center,
            ) {
                Text(Words.of(NAMES.getValue(page)).uppercase(), color = Color.White.copy(alpha = if (on || now == null && page == last) 1f else 0.8f), maxLines = 1,
                    style = MaterialTheme.typography.labelLarge.copy(letterSpacing = 1.sp))
            }
        }
        if (now != null && showsKeys()) KeySign("R2")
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
    BoxWithConstraints(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 10.dp), contentAlignment = Alignment.TopCenter) {
        val gap = 14.dp
        val wide = min((maxWidth - gap * 3) / 4, 210.dp)
        val high = min((maxHeight - gap - 10.dp) / 2, wide)
        // Room for the chosen tile to grow.
        Column(Modifier.verticalScroll(rememberScrollState()).padding(vertical = 5.dp), Arrangement.spacedBy(gap), Alignment.CenterHorizontally) {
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
                        Image(painterResource(s.picture), null, Modifier.size(min(high * 0.36f, 56.dp)), colorFilter = if (s == StoreId.XBOX) ColorFilter.tint(Color.White) else null)
                        Text(s.title, color = Color.White, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.titleMedium)
                        Text(says, color = Color.White.copy(alpha = 0.75f), maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodyMedium)
                    }
                }
            }
        }
    }
}

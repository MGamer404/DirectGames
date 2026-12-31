package com.directgames.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/** One choice of a pop-up, as a tile: its picture, its name and a line about it. */
internal class XmbTile(@DrawableRes val picture: Int, val name: String, val says: String, val onClick: () -> Unit)

/** Choices side by side, two in a row. */
@Composable
internal fun XmbTiles(tiles: List<XmbTile>) {
    val m = measure()
    val shape = RoundedCornerShape(14.dp)
    for (row in tiles.chunked(2)) Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), Arrangement.spacedBy(m.dp(18))) {
        for (t in row) Row(
            Modifier.weight(1f).fillMaxHeight().choice(shape, 1.015f, onClick = t.onClick).background(Color.White.copy(alpha = 0.06f)).border(1.dp, Color.White.copy(alpha = 0.14f), shape)
                .heightIn(min = 72.dp).padding(horizontal = m.dp(26), vertical = m.dp(18)),
            Arrangement.spacedBy(m.dp(28)), Alignment.CenterVertically,
        ) {
            Box(Modifier.size(m.dp(84)).background(Cyan.copy(alpha = 0.22f), RoundedCornerShape(12.dp)), contentAlignment = Alignment.Center) {
                Image(painterResource(t.picture), null, Modifier.size(m.dp(44)), colorFilter = ColorFilter.tint(Cyan))
            }
            Column {
                Text(t.name, color = Color.White, fontWeight = FontWeight.ExtraBold, maxLines = 2, style = MaterialTheme.typography.bodyLarge)
                Text(t.says, color = Color.White.copy(alpha = 0.7f), maxLines = 3, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
            }
        }
        if (row.size == 1) Spacer(Modifier.weight(1f))
    }
}

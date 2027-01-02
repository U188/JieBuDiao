package com.iduanju.jiebudiao.ui.components

import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.material3.LocalTextStyle
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.TextUnit
import com.iduanju.jiebudiao.ui.theme.LocalHomeWallpaper
import com.iduanju.jiebudiao.ui.theme.WallRole

@Composable
internal fun TextStyle.withWallEdge(role: WallRole?): TextStyle {
    val edge = role?.let { LocalHomeWallpaper.current?.lighting?.captionEdges?.get(it) } ?: return this
    return copy(shadow = edge)
}

@Composable
internal fun WallCaption(
    text: String, modifier: Modifier = Modifier, color: Color, style: TextStyle = LocalTextStyle.current,
    role: WallRole? = WallRole.Detail, fontSize: TextUnit = TextUnit.Unspecified, fontWeight: FontWeight? = null,
    lineHeight: TextUnit = TextUnit.Unspecified, textAlign: TextAlign? = null,
    maxLines: Int = Int.MAX_VALUE, overflow: TextOverflow = TextOverflow.Clip, start: Boolean = false,
) {
    val lighting = LocalHomeWallpaper.current?.lighting
    val ink = role?.let { lighting?.ink?.color(it) }
    val aligned = if (start && ink != null) modifier.wrapContentWidth(Alignment.Start) else modifier
    Text(text, aligned, color = ink ?: color, style = style.withWallEdge(role),
        fontSize = fontSize, fontWeight = fontWeight, lineHeight = lineHeight, textAlign = textAlign,
        maxLines = maxLines, overflow = overflow)
}

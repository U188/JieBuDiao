package com.iduanju.jiebudiao.ui.components

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.layout
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

private val LocalScrollingHeader = compositionLocalOf<@Composable () -> Unit> { {} }

@Composable
internal fun WithScrollingHeader(
    header: @Composable ColumnScope.() -> Unit,
    modifier: Modifier = Modifier,
    content: @Composable () -> Unit,
) {
    val parent = LocalScrollingHeader.current
    val combined: @Composable () -> Unit = {
        parent()
        Column(modifier.fillMaxWidth(), content = header)
    }
    CompositionLocalProvider(LocalScrollingHeader provides combined, content = content)
}

@Composable
internal fun ScrollingHeader(
    inset: Dp = 0.dp, after: Dp = 0.dp, start: Dp = inset,
    content: @Composable ColumnScope.() -> Unit = {},
) {
    val header = LocalScrollingHeader.current
    Column(Modifier.fillMaxWidth().layout { measurable, constraints ->
        val margin = start.roundToPx()
        val width = constraints.maxWidth + margin + inset.roundToPx()
        val title = measurable.measure(constraints.copy(minWidth = width, maxWidth = width))
        layout(constraints.maxWidth, (title.height + after.roundToPx()).coerceAtLeast(0)) {
            title.placeRelative(-margin, 0)
        }
    }) {
        header()
        content()
    }
}

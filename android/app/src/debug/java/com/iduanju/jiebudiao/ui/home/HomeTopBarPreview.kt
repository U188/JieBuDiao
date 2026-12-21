package com.iduanju.jiebudiao.ui.home

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.tooling.preview.Preview
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.data.HomeFolder
import com.iduanju.jiebudiao.ui.LocalChromeCollapseProgress
import com.iduanju.jiebudiao.ui.components.EditorialTextTabs
import com.iduanju.jiebudiao.ui.components.Hairline
import com.iduanju.jiebudiao.ui.theme.IdjTheme
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

/**
 * Three-state preview of the reference home header (debug source set only,
 * never in release): p = 0 expanded, p = 0.5 header half rolled away with
 * the category strip half-way to sticky, p = 1 header fully rolled away
 * and the category strip stuck under the status bar. There is no
 * shrink-to-centre small title any more: the whole 91dp header block
 * (big bold serif title with the baseline-aligned 4K / 直播 side small
 * titles beside it + two hand-drawn gold strands tight under the title
 * + kicker + search/filter icons) translates up and fades as one piece,
 * and the 48dp category strip below it translates up to the top and
 * stays clickable. Tapping a side small title size-swaps it with the
 * big title (the demoted title takes its slot); the screenshot test's
 * renderSwappedTitle frame drives that real tap on the 4K small title
 * and captures the settled post-swap state (big 4K, small 红果短剧 +
 * 直播).
 *
 * Everything rendered is the production composable: [HomeTopBar] for the
 * header block and [ChromeCollapsingOverlayStrip] +
 * [EditorialTextTabs] for the sticky category strip, driven by the
 * same [LocalChromeCollapseProgress] state Root provides on device. Only
 * the entries / sub-tabs are samples: the active channel is the 红果短剧
 * source (a single source carries no member strip, so the 91dp header
 * block is the whole reserve — FolderMemberStrip reads IdjApp.instance
 * and cannot render offscreen), flanked by a real-shaped 4K folder entry
 * (6 members; name "4K" is what earns the side small title, exactly as
 * a manifest homeGroup uhd folder does), the 直播 aggregate group
 * (type live, the other side small title) and the 漫画 group (no side
 * title, dropdown only) so the header shows the same big + 4K/直播
 * small-title arrangement production offers, overlayLabel 红果短剧.
 * Sub-tab labels are HomeSource.hongguo's real subs （全部榜单 / 真人剧 /
 * 漫剧 / 剧星榜）. The sample content rows under the strip are scaffolding
 * only: they ride up with progress the way the feed list scrolls under
 * the sticky strip, so p = 1 shows content clear below the strip and no
 * centred title anywhere.
 *
 * What to check per state: p = 0 big bold serif 红果短剧 (40sp
 * four-char baseline, tight -1.2sp tracking) with the 4K / 直播 small
 * titles baseline-aligned to its right, the two hand-drawn gold
 * strands tight under it (wave exactly the title width, tail clear
 * of the 4K side title), HONGGUO SHORT DRAMA kicker + rule and the
 * search/filter icons at the row's end, serif
 * category text tabs (gold selected + dot, hairline under the strip)
 * below; p = 0.5 the same single
 * header half off the top at half alpha (no second label, no shrink),
 * strip half-way up; p = 1 header gone entirely, strip stuck at the top
 * fully opaque, content below it.
 *
 * Rendering: Android Studio preview, or the CLI offscreen renderer — the
 * Robolectric native-graphics screenshot test
 * HomeTopBarPreviewScreenshotTest (src/test) renders this same composable
 * at p = 0 / 0.5 / 1 and writes home-topbar-p{0,05,1}.png to
 * workspace/your_files/ (override with -Didj.preview.out=<dir>):
 *   ./gradlew :app:testDebugUnitTest --tests "*HomeTopBarPreviewScreenshotTest*" -Pidj.python=false
 * Do not package an APK just to view them.
 */

private fun previewPage(key: String, label: String) =
    HomePageRef(key = key, rawLabel = label, target = Unit, kind = HomePageKind.PLUGIN)

// Sample entries in production shape: 红果短剧 source active
// (overlayLabel below), a 4K folder with 6 members and the 直播 group
// (the two side small titles), plus the 漫画 group (dropdown only).
private val previewEntries: List<HomeTopEntry> = listOf(
    HomeTopEntry.Source(previewPage("preview-hongguo", "红果短剧")),
    HomeTopEntry.Folder(
        folder = HomeFolder(id = "preview-4k", name = "4K", icon = "film"),
        members = (1..6).map { previewPage("preview-4k-$it", "4K片源$it") },
    ),
    HomeTopEntry.Group(
        group = HomeTypeGroup.LIVE,
        members = listOf(
            previewPage("preview-live-1", "直播一"),
            previewPage("preview-live-2", "直播二"),
        ),
    ),
    HomeTopEntry.Group(
        group = HomeTypeGroup.COMIC,
        members = listOf(
            previewPage("preview-comic-1", "漫画一"),
            previewPage("preview-comic-2", "漫画二"),
        ),
    ),
)

private const val PREVIEW_ACTIVE_KEY = "preview-hongguo"
private const val PREVIEW_OVERLAY_LABEL = "红果短剧"

/** Expanded header block height (HomeScreen's learnedRowHeight default
 *  at the preview title: 3 top + 52 title box + 17 wave canvas
 *  (wave width = the ~156dp title width, canvas height floored at
 *  17dp) + 2 gap + 13 kicker + 4 bottom). */
private val PreviewHeaderHeight = 91.dp

/** Category strip reserve: exactly the 48dp EditorialTextTabs row, no
 *  extra bottom gap (FeedPage's stripHeight estimate / height budget). */
private val PreviewStripHeight = 48.dp

private const val PREVIEW_LONG_LABEL = "超长频道名称示例影院"
private const val PREVIEW_LONG_KEY = "preview-long-name"

/**
 * Long channel name state: the same production header and the same
 * measured fit ladder as 红果短剧 (30sp long-name baseline, shrunk
 * stepwise beside the 4K/直播 side small titles and the icons,
 * ellipsis only at the 24sp floor) — the full name must stay readable
 * at 390dp. Sample entries keep the real-shaped 4K folder and 直播
 * group so both side small titles occupy their measured width.
 */
@Composable
internal fun HomeTopBarLongNamePreviewState(dark: Boolean = false) {
    HomeTopBarPreviewState(
        progress = 0f,
        dark = dark,
        overlayLabel = PREVIEW_LONG_LABEL,
        activeKey = PREVIEW_LONG_KEY,
        entries = listOf(
            HomeTopEntry.Source(previewPage(PREVIEW_LONG_KEY, PREVIEW_LONG_LABEL)),
        ) + previewEntries.drop(1),
    )
}

/** Internal (not private) so the CLI screenshot test can render it offscreen. */
@Composable
internal fun HomeTopBarPreviewState(
    progress: Float,
    dark: Boolean = false,
    showSampleCaption: Boolean = true,
    overlayLabel: String = PREVIEW_OVERLAY_LABEL,
    activeKey: String = PREVIEW_ACTIVE_KEY,
    entries: List<HomeTopEntry> = previewEntries,
) {
    val p = progress.coerceIn(0f, 1f)
    // Same progress wiring as RootScreen: one State<Float> provided via
    // LocalChromeCollapseProgress, read deferred by the strip's layer.
    val progressState = remember(p) { mutableFloatStateOf(p) }
    IdjTheme(dark = dark) {
        val c = IdjThemeColors
        CompositionLocalProvider(LocalChromeCollapseProgress provides progressState) {
            // The solid header plate stays in HomeScreen; paint the same bg
            // here so the roll-away reads against the production surface.
            Box(
                Modifier.fillMaxWidth()
                    .then(if (showSampleCaption) Modifier.height(176.dp) else Modifier.height(PreviewHeaderHeight + PreviewStripHeight))
                    .background(c.bg),
            ) {
                // Sample feed content (scaffolding): rides up under the
                // strip as progress grows, like the real list scrolling.
                if (showSampleCaption) {
                    Column(
                        Modifier.fillMaxWidth()
                            .padding(top = PreviewHeaderHeight + PreviewStripHeight + 6.dp - PreviewHeaderHeight * p)
                            .padding(horizontal = 16.dp),
                    ) {
                        Text("内容区（样本）", color = c.tertiary, fontSize = 12.sp)
                        Spacer(Modifier.height(8.dp))
                        Hairline()
                        Spacer(Modifier.height(10.dp))
                        Text("内容区（样本）", color = c.tertiary, fontSize = 12.sp)
                    }
                }
                // Production sticky category strip: solid plate + hairline,
                // translates up by the header height to stick under the
                // status bar (status inset is 0 in the offscreen render).
                val subs = remember { HomeSource.hongguo.subs() }
                // Same editorial margin line as FeedPage:
                // LayoutMetrics.pagePadding at Compact width = 22dp; the
                // tabs' contentPadding backs off their own 14dp label
                // padding so the first label sits on that line.
                val margin = 22.dp
                ChromeCollapsingOverlayStrip(
                    solidBackground = true,
                    headerHeight = PreviewHeaderHeight,
                    modifier = Modifier.align(Alignment.TopStart).padding(top = PreviewHeaderHeight),
                ) { _ ->
                    // trailingArrow is always resident now (explicit this
                    // round, replacing the while-overflowing gate): the
                    // › shows even though these few subs fit without
                    // scrolling, and stays inert until the row overflows.
                    EditorialTextTabs(
                        items = subs.map { it.subLabel },
                        selectedIndex = 0,
                        onSelect = {},
                        // No bottom gap: production FeedPage passes the
                        // strip bare (48dp row is the whole reserve).
                        trailingArrow = true,
                        contentPadding = PaddingValues(
                            horizontal = (margin - 14.dp).coerceAtLeast(0.dp),
                        ),
                    )
                }
                // Production header block; rolls up + fades by progress.
                // Over half rolled away its controls stop taking taps,
                // exactly as HomeScreen gates them.
                HomeTopBar(
                    modifier = Modifier.align(Alignment.TopCenter),
                    entries = entries,
                    activeKey = activeKey,
                    overlayLabel = overlayLabel,
                    progress = { p },
                    // Explicit 22dp: production passes
                    // metrics.pagePadding (22dp Compact); the preview
                    // must not fall back to HomeTopBar's 16dp default.
                    pagePadding = 22.dp,
                    interactive = p <= 0.5f,
                )
            }
        }
    }
}

@Preview(name = "HomeTopBar p=0 展开", widthDp = 390, heightDp = 176, showBackground = true)
@Composable
private fun HomeTopBarExpandedPreview() = HomeTopBarPreviewState(progress = 0f)

@Preview(name = "HomeTopBar p=0.5 标头半滚走", widthDp = 390, heightDp = 176, showBackground = true)
@Composable
private fun HomeTopBarMidMorphPreview() = HomeTopBarPreviewState(progress = 0.5f)

@Preview(name = "HomeTopBar p=1 分类条吸顶", widthDp = 390, heightDp = 176, showBackground = true)
@Composable
private fun HomeTopBarCollapsedPreview() = HomeTopBarPreviewState(progress = 1f)

@Preview(name = "HomeTopBar 长频道名自适应", widthDp = 390, heightDp = 176, showBackground = true)
@Composable
private fun HomeTopBarLongNamePreview() = HomeTopBarLongNamePreviewState()

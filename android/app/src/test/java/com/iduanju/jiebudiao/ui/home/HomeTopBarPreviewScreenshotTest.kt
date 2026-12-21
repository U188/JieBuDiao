package com.iduanju.jiebudiao.ui.home

import android.graphics.Bitmap
import android.graphics.Canvas
import android.os.Looper
import androidx.activity.ComponentActivity
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.unit.dp
import java.io.File
import java.io.FileOutputStream
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import org.robolectric.Shadows.shadowOf
import org.robolectric.annotation.GraphicsMode
import com.iduanju.jiebudiao.ui.preview.EditorialPagePreview

/**
 * CLI offscreen renderer for the reference home header: renders the
 * debug-source-set [HomeTopBarPreviewState] (production HomeTopBar +
 * ChromeCollapsingOverlayStrip category strip, sample entries) at
 * p = 0 / 0.5 / 1 under Robolectric native graphics and writes one PNG
 * per state, so the three states can be eyeballed without Android
 * Studio, an emulator, or packaging an APK. Semantics: p0 expanded
 * (big bold serif title with the baseline-aligned 4K / 直播 side
 * small titles beside it + double-strand offset-crossing hand-drawn
 * gold line （双股偏移交叉手绘线） tight under the title + kicker +
 * search/filter icons, category strip below),
 * p0.5 header half rolled away with the strip half-way to sticky,
 * p1 header gone and the strip stuck at the top — no
 * shrink-to-centre small title in any state. renderSwappedTitle /
 * renderSwappedTitleDark additionally tap the real 4K side small
 * title, let the size-swap morph settle, and capture the post-swap
 * frame in light and dark (big 4K, small 红果短剧 + 直播) so the
 * swapped layout can be checked for overlap or truncation in both
 * themes.
 *
 * Run: ./gradlew :app:testDebugUnitTest \
 *        --tests "*HomeTopBarPreviewScreenshotTest*" -Pidj.python=false
 * Output: workspace/your_files/home-topbar-p{0,05,1}.png, beside the
 * editorial page renders (same idj.editorial.out directory; override
 * with -Didj.preview.out=<dir>).
 *
 * Editorial six-page previews (render{Home,Category,Detail,Search,Profile,
 * Player}{Dark,Light}) write by default, with no caller parameters, to
 * workspace/your_files/editorial-{home,category,detail,search,profile,
 * player}-{dark,light}.png: build.gradle.kts forwards that absolute
 * directory as the idj.editorial.out system property, and the fallback
 * below (relative to the app module working directory) resolves to the
 * same place. -Didj.editorial.out=<dir> / -Pidj.editorial.out=<dir>
 * only overrides the directory; the editorial- filename prefix is fixed.
 */
@RunWith(RobolectricTestRunner::class)
@GraphicsMode(GraphicsMode.Mode.NATIVE)
@Config(sdk = [35], qualifiers = "w390dp-h176dp")
class HomeTopBarPreviewScreenshotTest {

    @get:Rule
    val compose = createAndroidComposeRule<ComponentActivity>()

    @Test
    fun renderExpanded() = renderState(progress = 0f, name = "home-topbar-p0.png")

    @Test
    fun renderMidMorph() = renderState(progress = 0.5f, name = "home-topbar-p05.png")

    @Test
    fun renderCollapsed() = renderState(progress = 1f, name = "home-topbar-p1.png")

    // Long channel name through the same measured title fit: full name
    // readable at 390dp, no ellipsis (eyeball home-topbar-longname.png).
    @Test
    fun renderLongName() {
        compose.setContent {
            Box(Modifier.size(390.dp, 176.dp)) {
                HomeTopBarLongNamePreviewState()
            }
        }
        compose.waitForIdle()
        val bitmap = captureDecorView()
        assertTrue("rendered bitmap must be non-empty", bitmap.width > 0 && bitmap.height > 0)
        val outDir = File(
            System.getProperty("idj.preview.out")
                ?: System.getProperty("idj.editorial.out")
                ?: "../../../your_files",
        ).apply { mkdirs() }
        val outFile = File(outDir, "home-topbar-longname.png")
        FileOutputStream(outFile).use { stream ->
            assertTrue(
                "PNG encode failed for $outFile",
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream),
            )
        }
        assertTrue("PNG must be written: $outFile", outFile.length() > 0)
        println("HomeTopBar long-name preview -> ${outFile.absolutePath} (${bitmap.width}x${bitmap.height})")
    }

    // Post-swap frames, light + dark: tap the production 4K side small
    // title in the expanded header, advance past the size-swap spring,
    // and capture the settled state — big title 4K, side small titles
    // 红果短剧 (demoted original) and 直播, no overlap/truncation
    // (eyeball home-topbar-swapped.png / home-topbar-swapped-dark.png).
    // The sample 4K folder's testTag is
    // home.sideTitle.folder:preview-4k (entry token folder:<id>).
    // Both themes run the identical tap/clock/assertions via
    // renderSwappedTitleState; only the preview's dark flag and the
    // output filename differ.
    @Test
    fun renderSwappedTitle() =
        renderSwappedTitleState(dark = false, name = "home-topbar-swapped.png")

    @Test
    fun renderSwappedTitleDark() =
        renderSwappedTitleState(dark = true, name = "home-topbar-swapped-dark.png")

    private fun renderSwappedTitleState(dark: Boolean, name: String) {
        compose.setContent {
            Box(Modifier.size(390.dp, 176.dp)) {
                HomeTopBarPreviewState(progress = 0f, dark = dark)
            }
        }
        compose.waitForIdle()
        compose.onNodeWithTag("home.sideTitle.folder:preview-4k").performClick()
        // Settle spring (damping 1, chrome stiffness) + wave redraw
        // (460ms) + the 70% commit point: advance well past all three,
        // then idle so the rest geometry (not a morph frame) renders.
        compose.mainClock.advanceTimeBy(2_000)
        compose.waitForIdle()
        // Swapped identities all present and displayed: big 4K plus the
        // demoted 红果短剧 and the untouched 直播 small titles.
        compose.onNodeWithText("4K").assertIsDisplayed()
        compose.onNodeWithText("红果短剧").assertIsDisplayed()
        compose.onNodeWithText("直播").assertIsDisplayed()
        val bitmap = captureDecorView()
        assertTrue("rendered bitmap must be non-empty", bitmap.width > 0 && bitmap.height > 0)
        val outDir = File(
            System.getProperty("idj.preview.out")
                ?: System.getProperty("idj.editorial.out")
                ?: "../../../your_files",
        ).apply { mkdirs() }
        val outFile = File(outDir, name)
        FileOutputStream(outFile).use { stream ->
            assertTrue(
                "PNG encode failed for $outFile",
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream),
            )
        }
        assertTrue("PNG must be written: $outFile", outFile.length() > 0)
        println("HomeTopBar swapped-title preview dark=$dark -> ${outFile.absolutePath} (${bitmap.width}x${bitmap.height})")
    }

    /**
     * Title fit beside the side small titles and icons, with synthetic
     * measured widths. Production geometry behind the numbers: bold
     * serif masthead, letterSpacing -1.2sp (already inside the real
     * measured title widths the pure function receives), baseline by
     * label length (<=2 chars 44sp, 3 chars 42sp, 4 chars 40sp,
     * 5 chars 34sp, longer 30sp), 17sp bold side small titles
     * (letterSpacing -0.5sp), search+filter icons 60px, breathing gap
     * 8px, side group = 10px lead + slot widths (measured label + 8px
     * touch padding, capped 110px) + 6px between slots. Synthetic
     * title measure is 5px per sp, so the 40sp four-char baseline
     * （红果短剧） measures 200px and the 24sp floor 120px; the
     * synthetic side group is 88px = 10 + (26+8) + (30+8) + 6.
     */
    @Test
    fun titleFitLadder() {
        fun decide(rowWidthPx: Int, baseSizeSp: Float = 40f, sideTitlesPx: Int = 88) =
            decideHomeTitleFit(
                rowWidthPx = rowWidthPx,
                gapPx = 8,
                iconsPx = 60,
                baseSizeSp = baseSizeSp,
                sideTitlesPx = sideTitlesPx,
                measureTitlePx = { size -> (size * 5).toInt() },
            )
        // 1) 390dp row inside 16dp page padding (358px): available
        //    358-8-60-88=202px >= 200px, baseline 40sp fits beside
        //    4K/直播 and the icons, no ellipsis.
        decide(358).let {
            assertEquals(40f, it.titleSizeSp, 0f)
            assertFalse(it.ellipsize)
        }
        // 2) Exact boundary: 356-156=200px still fits at baseline.
        decide(356).let {
            assertEquals(40f, it.titleSizeSp, 0f)
            assertFalse(it.ellipsize)
        }
        // 3) Stepwise shrink beside the side titles: 340-156=184px
        //    fits 36sp (180px); 37sp would need 185px.
        decide(340).let {
            assertEquals(36f, it.titleSizeSp, 0f)
            assertFalse(it.ellipsize)
        }
        // 4) Short-name baseline (<=2 chars, 44sp = 220px): exact fit
        //    at 376-156=220px; in the 358px row it shrinks to 40sp
        //    (202px available) rather than pushing the side titles.
        decide(376, baseSizeSp = 44f).let {
            assertEquals(44f, it.titleSizeSp, 0f)
            assertFalse(it.ellipsize)
        }
        decide(358, baseSizeSp = 44f).let {
            assertEquals(40f, it.titleSizeSp, 0f)
            assertFalse(it.ellipsize)
        }
        // 5) No side-title entries: the big title reclaims the side
        //    group width — 268-68=200px fits the 40sp baseline in a
        //    row where the side titles would have forced a shrink.
        decide(268, sideTitlesPx = 0).let {
            assertEquals(40f, it.titleSizeSp, 0f)
            assertFalse(it.ellipsize)
        }
        decide(268).let {
            assertEquals(24f, it.titleSizeSp, 0f)
            assertTrue(it.ellipsize)
        }
        // 6) Floor: 276-156=120px fits exactly at the 24sp floor with
        //    no ellipsis; 1px less and ellipsis is allowed, at 24sp.
        decide(276).let {
            assertEquals(24f, it.titleSizeSp, 0f)
            assertFalse(it.ellipsize)
        }
        decide(275).let {
            assertEquals(24f, it.titleSizeSp, 0f)
            assertTrue(it.ellipsize)
        }
    }

    // Six-page Editorial/Porcelain previews (debug EditorialPagePreview):
    // home/category/detail/search/profile/player x dark/light at 390x844.
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderHomeDark() = renderPage("home", dark = true, advanceClockMs = 2_000)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderHomeLight() = renderPage("home", dark = false, advanceClockMs = 2_000)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderCategoryDark() = renderPage("category", dark = true)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderCategoryLight() = renderPage("category", dark = false)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderDetailDark() = renderPage("detail", dark = true)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderDetailLight() = renderPage("detail", dark = false)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderSearchDark() = renderPage("search", dark = true)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderSearchLight() = renderPage("search", dark = false)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderProfileDark() = renderPage("profile", dark = true)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderProfileLight() = renderPage("profile", dark = false)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderPlayerDark() = renderPage("player", dark = true)
    @Test @Config(qualifiers = "w390dp-h844dp")
    fun renderPlayerLight() = renderPage("player", dark = false)

    private fun renderPage(page: String, dark: Boolean, advanceClockMs: Long = 0) {
        compose.setContent {
            Box(Modifier.size(390.dp, 844.dp)) {
                EditorialPagePreview(page = page, dark = dark)
            }
        }
        compose.waitForIdle()
        // Home only (advanceClockMs > 0): the masthead gold line draws
        // itself in over 460ms (waveDrawn 0 -> 1), so a screenshot taken
        // at first idle can miss it entirely. Advance the main clock
        // well past the draw-in, like renderSwappedTitle, then idle so
        // the settled frame (line fully drawn) is captured. Other pages
        // pass 0 and keep their existing capture timing unchanged.
        if (advanceClockMs > 0) {
            compose.mainClock.advanceTimeBy(advanceClockMs)
            compose.waitForIdle()
        }
        val bitmap = captureDecorView()
        assertTrue("rendered bitmap must be non-empty", bitmap.width > 0 && bitmap.height > 0)
        // Default deliverable location: workspace/your_files (the app module
        // working directory is workspace/JieBuDiao/android/app). Gradle
        // normally supplies the same directory as an absolute path via the
        // idj.editorial.out system property; see build.gradle.kts.
        val outDir = File(
            System.getProperty("idj.editorial.out") ?: "../../../your_files",
        ).apply { mkdirs() }
        val outFile = File(outDir, "editorial-$page-${if (dark) "dark" else "light"}.png")
        FileOutputStream(outFile).use { stream ->
            assertTrue(
                "PNG encode failed for $outFile",
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream),
            )
        }
        assertTrue("PNG must be written: $outFile", outFile.length() > 0)
        println("Editorial preview $page dark=$dark -> ${outFile.absolutePath} (${bitmap.width}x${bitmap.height})")
    }

    // captureToImage()/WindowCapture times out under Robolectric native
    // graphics (forceRedraw never observes a draw), so draw the decor view
    // directly onto a bitmap after idling the main looper.
    private fun captureDecorView(): Bitmap {
        shadowOf(Looper.getMainLooper()).idle()
        val view = compose.activity.window.decorView
        if (view.width <= 0 || view.height <= 0) {
            val w = android.view.View.MeasureSpec.makeMeasureSpec(0, android.view.View.MeasureSpec.UNSPECIFIED)
            view.measure(w, w)
            view.layout(0, 0, view.measuredWidth, view.measuredHeight)
        }
        val bitmap = Bitmap.createBitmap(view.width, view.height, Bitmap.Config.ARGB_8888)
        view.draw(Canvas(bitmap))
        return bitmap
    }

    private fun renderState(progress: Float, name: String) {
        compose.setContent {
            Box(Modifier.size(390.dp, 176.dp)) {
                HomeTopBarPreviewState(progress = progress)
            }
        }
        compose.waitForIdle()
        val bitmap = captureDecorView()
        assertTrue("rendered bitmap must be non-empty", bitmap.width > 0 && bitmap.height > 0)
        // Same deliverable directory as the editorial renders
        // (workspace/your_files via idj.editorial.out, see renderPage);
        // idj.preview.out still overrides for ad-hoc runs.
        val outDir = File(
            System.getProperty("idj.preview.out")
                ?: System.getProperty("idj.editorial.out")
                ?: "../../../your_files",
        ).apply { mkdirs() }
        val outFile = File(outDir, name)
        FileOutputStream(outFile).use { stream ->
            assertTrue(
                "PNG encode failed for $outFile",
                bitmap.compress(Bitmap.CompressFormat.PNG, 100, stream),
            )
        }
        assertTrue("PNG must be written: $outFile", outFile.length() > 0)
        println("HomeTopBar preview p=$progress -> ${outFile.absolutePath} (${bitmap.width}x${bitmap.height})")
    }
}

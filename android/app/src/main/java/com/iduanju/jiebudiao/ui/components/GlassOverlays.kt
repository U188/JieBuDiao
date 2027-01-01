package com.iduanju.jiebudiao.ui.components

import android.os.Build
import android.view.Window
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.MutableTransitionState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.SheetState
import androidx.compose.material3.Text
import androidx.compose.material3.rememberModalBottomSheetState
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalAccessibilityManager
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.selected
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.DpOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.window.DialogWindowProvider
import androidx.core.view.WindowCompat
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors
import com.iduanju.jiebudiao.ui.theme.SharedOverlay
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

// Dialogs, sheets, menus and toasts of the app. They are real windows (focus, back, IME and TalkBack behave like the
// platform's), with the glass look on top: the content behind is blurred by the window manager on API 31+, and the
// panel gets the same fill / rim as every other glass surface. No glass on glass: controls inside are plain wells.

val SheetShape = RoundedCornerShape(topStart = DesignTokens.Radii.lg, topEnd = DesignTokens.Radii.lg)
val DialogShape = RoundedCornerShape(DesignTokens.Radii.lg)
val MenuShape = RoundedCornerShape(DesignTokens.Radii.md)

@Composable
internal fun SystemBarIcons(window: Window?, dark: Boolean) {
    if (window == null) return
    DisposableEffect(window, dark) {
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        val status = controller.isAppearanceLightStatusBars
        val navigation = controller.isAppearanceLightNavigationBars
        controller.isAppearanceLightStatusBars = !dark
        controller.isAppearanceLightNavigationBars = !dark
        onDispose {
            controller.isAppearanceLightStatusBars = status
            controller.isAppearanceLightNavigationBars = navigation
        }
    }
}

private fun Window.glassBehind(radiusPx: Int, dim: Float?) {
    runCatching {
        if (dim != null) setDimAmount(dim)
        if (GlassRenderSafety.canUseWindowBlur && Build.VERSION.SDK_INT >= Build.VERSION_CODES.S && windowManager.isCrossWindowBlurEnabled) {
            addFlags(WindowManager.LayoutParams.FLAG_BLUR_BEHIND)
            attributes = attributes.apply { blurBehindRadius = radiusPx }
        }
    }.onFailure { GlassRenderSafety.tripHardwareBlur("Window.glassBehind", it) }
}

/** Blur what is behind the dialog / sheet window this is composed in. */
@Composable
private fun WindowGlass(radius: Dp, dim: Float? = null) {
    val view = LocalView.current
    val px = with(LocalDensity.current) { radius.roundToPx() }
    LaunchedEffect(view, px, dim, GlassRenderSafety.hardwareBlurDisabled) {
        (view.parent as? DialogWindowProvider)?.window?.glassBehind(px, dim)
    }
}

@Composable
private fun rememberWindowBlur(): Boolean {
    if (!GlassRenderSafety.canUseWindowBlur) return false
    val ctx = LocalContext.current
    return remember(ctx) {
        // 泛型 getSystemService(Class) 是 API 23 才有的，Android 5 上要用字符串版本
        runCatching { windowBlurSupported(ctx.getSystemService(android.content.Context.WINDOW_SERVICE) as WindowManager) }.getOrDefault(false)
    }
}

/** Panel fill for overlay windows: translucent over a real window blur, dense where the platform cannot blur. */
@Composable
fun Modifier.overlaySurface(shape: Shape): Modifier {
    val c = IdjThemeColors
    val blur = rememberWindowBlur()
    return clip(shape).background(if (blur) c.sheet.copy(alpha = c.textVeil) else c.sheet)
        .border(1.dp, if (blur) c.glassBorder else c.hairline, shape)
}

// MARK: dialog

/** Bare glass dialog: centred panel, scrolling body. Prefer [GlassAlert] for question / notice dialogs. */
@Composable
fun GlassDialog(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    dismissible: Boolean = true,
    maxWidth: Dp = 400.dp,
    title: String? = null,
    contentPadding: PaddingValues = PaddingValues(20.dp),
    content: @Composable ColumnScope.() -> Unit,
) = SharedOverlay {
    Dialog(onDismissRequest, DialogProperties(dismissOnBackPress = dismissible, dismissOnClickOutside = dismissible, usePlatformDefaultWidth = false)) {
        WindowGlass(DesignTokens.Editorial.glassBlur, if (IdjThemeColors.dark) 0.42f else 0.26f)
        val cfg = LocalConfiguration.current
        val reduceMotion = LocalReduceMotion.current
        val width = minOf(cfg.screenWidthDp.dp - 48.dp, maxWidth)
        val shown = remember { MutableTransitionState(false).apply { targetState = true } }
        AnimatedVisibility(shown, enter = Motion.modalEnter(reduceMotion), exit = Motion.modalExit(reduceMotion)) {
            Column(
                modifier.width(width).heightIn(max = cfg.screenHeightDp.dp * 0.86f).overlaySurface(DialogShape)
                    .semantics { if (title != null) paneTitle = title }
                    .padding(contentPadding),
                content = content,
            )
        }
    }
}

/** One dialog action. */
@Immutable
class DialogAction(val text: String, val tone: ButtonTone = ButtonTone.Glass, val enabled: Boolean = true, val loading: Boolean = false, val onClick: () -> Unit)

/**
 * Title · message · body · actions. Two actions sit side by side and stack when the font is large or a label is long;
 * three or more always stack.
 */
@Composable
fun GlassAlert(
    onDismissRequest: () -> Unit,
    title: String,
    actions: List<DialogAction>,
    modifier: Modifier = Modifier,
    message: String? = null,
    icon: ImageVector? = null,
    dismissible: Boolean = true,
    maxWidth: Dp = 400.dp,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) {
    val c = IdjThemeColors
    GlassDialog(onDismissRequest, modifier, dismissible, maxWidth, title) {
        BoxWithConstraints(Modifier.fillMaxWidth()) {
            val scrollAll = maxHeight < 320.dp * LocalDensity.current.fontScale
            val scroll = Modifier.verticalScroll(rememberScrollState())
            Column(if (scrollAll) scroll else Modifier) {
                if (icon != null) {
                    IconWell(icon, 44.dp)
                    Spacer(Modifier.height(12.dp))
                }
                Text(title, color = c.text, fontSize = 18.sp, lineHeight = 24.sp, fontWeight = FontWeight.Bold, modifier = Modifier.semantics { heading() })
                Column(if (scrollAll) Modifier else Modifier.weight(1f, fill = false).then(scroll)) {
                    if (!message.isNullOrEmpty()) Text(message, color = c.secondary, fontSize = 14.sp, lineHeight = 21.sp, modifier = Modifier.padding(top = 8.dp))
                    if (content != null) {
                        Spacer(Modifier.height(12.dp))
                        content()
                    }
                }
                if (actions.isNotEmpty()) {
                    Spacer(Modifier.height(18.dp))
                    DialogActions(actions)
                }
            }
        }
    }
}

@Composable
private fun DialogActions(actions: List<DialogAction>) {
    val large = LocalDensity.current.fontScale > 1.25f
    val sideBySide = actions.size == 2 && !large && actions.all { it.text.length <= 8 }
    if (sideBySide) Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
        actions.forEach { a -> GlassButton(a.text, Modifier.weight(1f), a.tone, ButtonSize.Regular, enabled = a.enabled, loading = a.loading, shape = RoundedCornerShape(14.dp), onClick = a.onClick) }
    } else Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        // The confirming action is listed last, so it comes first when stacked.
        (if (actions.size == 2) actions.reversed() else actions).forEach { a ->
            GlassButton(a.text, Modifier.fillMaxWidth(), a.tone, ButtonSize.Regular, enabled = a.enabled, loading = a.loading, shape = RoundedCornerShape(14.dp), onClick = a.onClick)
        }
    }
}

/** Question dialog with 取消 and one confirming action; runs [onConfirm] (which closes it). */
@Composable
fun GlassConfirm(
    onDismissRequest: () -> Unit, title: String, confirmText: String, onConfirm: () -> Unit, modifier: Modifier = Modifier, message: String? = null,
    dismissText: String = "取消", destructive: Boolean = false, confirmEnabled: Boolean = true, icon: ImageVector? = null,
    content: (@Composable ColumnScope.() -> Unit)? = null,
) = GlassAlert(
    onDismissRequest, title,
    listOf(
        DialogAction(dismissText, onClick = onDismissRequest),
        DialogAction(confirmText, if (destructive) ButtonTone.Danger else ButtonTone.Primary, confirmEnabled, onClick = onConfirm),
    ),
    modifier, message, icon, content = content,
)

// MARK: bottom sheet

/**
 * Bottom sheet with the app's glass panel: 28 dp top corners, grabber, optional centred title with 完成. [scroll] wraps
 * the body in a vertical scroll; pass false when it already is a lazy list.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun GlassBottomSheet(
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    doneText: String? = null,
    onDone: () -> Unit = onDismissRequest,
    skipPartiallyExpanded: Boolean = true,
    scroll: Boolean = false,
    maxWidth: Dp = 640.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
    leading: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = GlassBottomSheet(
    onDismissRequest, rememberModalBottomSheetState(skipPartiallyExpanded = skipPartiallyExpanded), modifier, title, doneText, onDone,
    scroll, maxWidth, contentPadding, leading, content,
)

/** [GlassBottomSheet] with a caller-owned [SheetState] (to hide it with an animation first). */
@ExperimentalMaterial3Api
@Composable
fun GlassBottomSheet(
    onDismissRequest: () -> Unit,
    sheetState: SheetState,
    modifier: Modifier = Modifier,
    title: String? = null,
    doneText: String? = null,
    onDone: () -> Unit = onDismissRequest,
    scroll: Boolean = false,
    maxWidth: Dp = 640.dp,
    contentPadding: PaddingValues = PaddingValues(horizontal = 20.dp),
    leading: (@Composable () -> Unit)? = null,
    content: @Composable ColumnScope.() -> Unit,
) = SharedOverlay {
    val c = IdjThemeColors
    val scope = rememberCoroutineScope()
    ModalBottomSheet(
        onDismissRequest = onDismissRequest,
        sheetState = sheetState,
        sheetMaxWidth = maxWidth,
        shape = SheetShape,
        containerColor = Color.Transparent,
        contentColor = c.text,
        tonalElevation = 0.dp,
        scrimColor = Color.Black.copy(alpha = if (c.dark) 0.46f else 0.28f),
        dragHandle = null,
        contentWindowInsets = { WindowInsets(0, 0, 0, 0) },
    ) {
        WindowGlass(DesignTokens.Editorial.glassBlur)
        Column(modifier.fillMaxWidth().overlaySurface(SheetShape).navigationBarsPadding().imePadding()) {
            Box(Modifier.fillMaxWidth().padding(top = 9.dp, bottom = 4.dp), contentAlignment = Alignment.Center) {
                Box(Modifier.size(36.dp, 4.dp).clip(CircleShape).background(c.text.copy(0.22f)))
            }
            // 完成 slides the sheet away before it leaves composition.
            if (title != null) SheetHeader(title, doneText, { scope.launch { sheetState.hide() }.invokeOnCompletion { onDone() } }, leading)
            Column(
                Modifier.fillMaxWidth().weight(1f, fill = false)
                    .then(if (scroll) Modifier.verticalScroll(rememberScrollState()) else Modifier)
                    .padding(contentPadding),
                content = content,
            )
            Spacer(Modifier.height(14.dp))
        }
    }
}

@Composable
private fun SheetHeader(title: String, doneText: String?, onDone: () -> Unit, leading: (@Composable () -> Unit)?) {
    NavigationRow(title, Modifier.padding(horizontal = 14.dp), 1f, maxTitleLines = 2,
        leading = { leading?.invoke() }, trailing = {
            if (doneText != null) GlassTextButton(doneText, fontWeight = FontWeight.SemiBold, fontSize = 16.sp, onClick = onDone)
        })
}

// MARK: menu

private val LocalMenuStaggerActive = compositionLocalOf { false }

/**
 * Mode f — Corner-origin anchored popup menu; expands from [origin] with transform-only scaling
 * and triggers 25ms staggered item fade-in after half-open. Fill it with [GlassMenuItem]s.
 */
@Composable
fun GlassMenu(
    expanded: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    offset: DpOffset = DpOffset(0.dp, 6.dp),
    origin: TransformOrigin = TransformOrigin(1f, 0f),
    content: @Composable ColumnScope.() -> Unit,
) = SharedOverlay {
    val c = IdjThemeColors
    val reduceMotion = LocalReduceMotion.current
    val expandProgress = remember { Animatable(0f) }
    val reducedAlpha = if (reduceMotion) animateFloatAsState(if (expanded) 1f else 0f,
        tween(Motion.REDUCED_FADE), label = "menuFade").value else 1f
    LaunchedEffect(expanded, reduceMotion) {
        if (expanded && !reduceMotion) {
            expandProgress.snapTo(0f)
            expandProgress.animateTo(
                targetValue = 1f,
                animationSpec = tween(
                    durationMillis = Motion.MENU_DRAWER,
                    easing = Motion.ContinuityEase,
                ),
            )
        }
    }
    val menuWidth = minOf(320.dp, LocalLayoutMetrics.current.contentWidth())
    DropdownMenu(
        expanded = expanded,
        onDismissRequest = onDismissRequest,
        modifier = modifier
            .widthIn(min = minOf(192.dp, menuWidth), max = menuWidth)
            .graphicsLayer {
                if (reduceMotion) {
                    alpha = reducedAlpha
                } else {
                    val p = expandProgress.value
                    transformOrigin = origin
                    val s = 0.86f + 0.14f * p
                    scaleX = s
                    scaleY = s
                    alpha = p.coerceIn(0f, 1f)
                }
            }
            .padding(horizontal = 6.dp),
        offset = offset,
        shape = MenuShape,
        containerColor = c.elevated,
        tonalElevation = 0.dp,
        shadowElevation = DesignTokens.Editorial.glassShadow,
        border = androidx.compose.foundation.BorderStroke(1.dp, c.hairline),
    ) {
        CompositionLocalProvider(LocalMenuStaggerActive provides expanded) {
            content()
        }
    }
}

@Composable
fun GlassMenuItem(
    text: String,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    selected: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
    detail: String? = null,
    staggerIndex: Int = 0,
    onClick: () -> Unit,
) {
    val c = IdjThemeColors
    val reduceMotion = LocalReduceMotion.current
    val inMenu = LocalMenuStaggerActive.current
    val itemAlpha = remember { Animatable(if (inMenu && !reduceMotion) 0f else 1f) }
    LaunchedEffect(inMenu, staggerIndex, reduceMotion) {
        if (!inMenu) return@LaunchedEffect
        if (reduceMotion) {
            itemAlpha.animateTo(1f, tween(Motion.REDUCED_FADE))
        } else {
            itemAlpha.snapTo(0f)
            val halfOpenMs = (Motion.MENU_DRAWER * 0.45f).toLong()
            delay(halfOpenMs + (staggerIndex.coerceAtLeast(0) * Motion.STAGGER_STEP).toLong())
            itemAlpha.animateTo(1f, tween((Motion.MENU_DRAWER * 0.45f).toInt(), easing = Motion.ContinuityEase))
        }
    }
    val src = remember { MutableInteractionSource() }
    val ink = when { !enabled -> c.disabled; destructive -> c.danger; selected -> c.accent; else -> c.text }
    Row(
        modifier
            .fillMaxWidth()
            .graphicsLayer {
                alpha = itemAlpha.value
                if (!reduceMotion && inMenu) {
                    translationY = (1f - itemAlpha.value) * 6f
                }
            }
            .pressScale(src, 0.98f)
            .clip(RoundedCornerShape(12.dp))
            .background(if (selected) c.selectionFill else Color.Transparent)
            .clickable(src, null, enabled = enabled, role = Role.Button, onClick = onClick)
            .semantics { if (selected) this.selected = true }
            .heightIn(min = 48.dp)
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        if (icon != null) Icon(icon, null, Modifier.size(19.dp), tint = ink)
        Text(text, color = ink, fontSize = 15.sp, fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal, modifier = Modifier.weight(1f))
        if (detail != null) Text(detail, color = when { !enabled -> c.disabled; selected -> c.text; else -> c.secondary }, fontSize = 12.sp, maxLines = 1)
        if (selected) Icon(Icons.Rounded.Check, null, Modifier.size(17.dp), tint = ink)
    }
}

@Composable
fun GlassMenuDivider() = Box(Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 4.dp).height(1.dp).background(IdjThemeColors.hairline))

// MARK: toast

/** App-wide short notices. [GlassToastHost] (root) draws them; without a host the system toast is used. */
object GlassToast {
    internal class Message(val text: String, val icon: ImageVector?, val durationMs: Long, val onUndo: (suspend () -> Unit)? = null)

    internal var current by mutableStateOf<Message?>(null)
    internal var hosts = 0

    fun show(text: String, icon: ImageVector? = null, long: Boolean = false, onUndo: (suspend () -> Unit)? = null) {
        if (text.isBlank()) return
        if (hosts <= 0) {
            runCatching { android.widget.Toast.makeText(com.iduanju.jiebudiao.IdjApp.instance, text, if (long) android.widget.Toast.LENGTH_LONG else android.widget.Toast.LENGTH_SHORT).show() }
            return
        }
        current = Message(text, icon, if (onUndo != null) 6000L else if (long) 3500L else 2200L, onUndo)
    }
}

@Composable
fun GlassToastHost(modifier: Modifier = Modifier, backdrop: GlassBackdropState? = null) {
    DisposableEffect(Unit) {
        GlassToast.hosts++
        onDispose { GlassToast.hosts-- }
    }
    val msg = GlassToast.current
    val scope = rememberCoroutineScope()
    val accessibility = LocalAccessibilityManager.current
    LaunchedEffect(msg, accessibility) {
        if (msg != null) {
            delay(accessibility?.calculateRecommendedTimeoutMillis(msg.durationMs, containsIcons = msg.icon != null,
                containsText = true, containsControls = msg.onUndo != null) ?: msg.durationMs)
            if (GlassToast.current === msg) GlassToast.current = null
        }
    }
    val reduceMotion = LocalReduceMotion.current
    AnimatedVisibility(msg != null, modifier, enter = Motion.riseEnter(reduceMotion), exit = Motion.riseExit(reduceMotion)) {
        val last = remember { arrayOfNulls<GlassToast.Message>(1) }
        if (msg != null) last[0] = msg
        val m = last[0] ?: return@AnimatedVisibility
        val c = IdjThemeColors
        Row(
            Modifier.widthIn(max = 420.dp).glassSurface(CircleShapeCorner, backdrop = backdrop, shadowRadius = 16.dp, veil = c.textVeil)
                .semantics { liveRegion = LiveRegionMode.Polite }
                .padding(horizontal = 18.dp, vertical = if (m.onUndo == null) 11.dp else 4.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            if (m.icon != null) Icon(m.icon, null, Modifier.size(18.dp), tint = c.accent)
            val textBounds = if (m.onUndo != null) Modifier.weight(1f, fill = false) else Modifier
            Text(m.text, textBounds, color = c.text, fontSize = 14.sp, lineHeight = 19.sp, fontWeight = FontWeight.Medium, maxLines = 4)
            if (m.onUndo != null) GlassTextButton("撤销") {
                if (GlassToast.current === m) {
                    GlassToast.current = null
                    scope.launch {
                        try { m.onUndo.invoke() }
                        catch (error: CancellationException) { throw error }
                        catch (error: Exception) { GlassToast.show(error.message ?: "撤销失败") }
                    }
                }
            }
        }
    }
}

private val CircleShapeCorner = RoundedCornerShape(22.dp)

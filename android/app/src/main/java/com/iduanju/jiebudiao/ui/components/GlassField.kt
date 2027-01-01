package com.iduanju.jiebudiao.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Cancel
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.Visibility
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.semantics
import com.iduanju.jiebudiao.ui.theme.IdjType
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.TextFieldValue
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.iduanju.jiebudiao.ui.theme.IdjColors
import com.iduanju.jiebudiao.ui.theme.IdjThemeColors

/**
 * Text field of the design kit: 48 dp glass well (grows with the text), hairline that turns accent on focus and red on
 * [error], optional caption above. [capsule] = search style. [fieldModifier] goes on the editable node itself (test
 * tags, focus requesters); [modifier] on the whole block including caption and footnote.
 */
@Composable
fun GlassTextField(
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    label: String? = null,
    icon: ImageVector? = null,
    singleLine: Boolean = true,
    minLines: Int = 1,
    maxLines: Int = if (singleLine) 1 else 8,
    enabled: Boolean = true,
    readOnly: Boolean = false,
    secure: Boolean = false,
    clearable: Boolean = singleLine,
    error: String? = null,
    supporting: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    fontSize: TextUnit = 15.sp,
    capsule: Boolean = false,
    minHeight: Dp = 48.dp,
    colors: IdjColors = IdjThemeColors,
    fieldModifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null,
) {
    val c = colors
    val src = remember { MutableInteractionSource() }
    val hasFocus by src.collectIsFocusedAsState()
    val focused = enabled && hasFocus
    var reveal by remember { mutableStateOf(false) }
    val line by animateColorAsState(
        when { error != null -> c.danger; focused -> c.accent; else -> c.hairline }, tween(Motion.SHORT), label = "fieldLine")
    val shape: Shape = RoundedCornerShape(if (capsule) DesignTokens.Radii.control else DesignTokens.Radii.md)
    val showClear = clearable && value.isNotEmpty() && enabled && !readOnly
    val edge = if (showClear || secure || trailing != null) 4.dp else 16.dp
    val style = IdjType.body.copy(fontSize = fontSize, lineHeight = fontSize * (23f / 15f))
    Column(modifier) {
        if (label != null) Text(label, color = c.secondary, fontSize = 13.sp, modifier = Modifier.padding(start = 4.dp, bottom = 6.dp))
        BasicTextField(
            value = value,
            onValueChange = onValueChange,
            modifier = fieldModifier.fillMaxWidth()
                .semantics {
                    if (label != null) contentDescription = label
                    if (error != null) error(error)
                },
            enabled = enabled,
            readOnly = readOnly,
            singleLine = singleLine,
            minLines = minLines,
            maxLines = maxLines,
            textStyle = style.copy(color = if (enabled) c.text else c.disabled),
            cursorBrush = SolidColor(c.accent),
            visualTransformation = if (secure && !reveal) PasswordVisualTransformation() else VisualTransformation.None,
            keyboardOptions = keyboardOptions,
            keyboardActions = keyboardActions,
            interactionSource = src,
            decorationBox = { inner ->
                GlassFieldFrame(value.isEmpty(), placeholder, icon, style, enabled, focused, line, shape, edge, minHeight, singleLine, c, inner) {
                    if (secure && enabled) FieldIcon(if (reveal) Icons.Outlined.VisibilityOff else Icons.Outlined.Visibility, if (reveal) "隐藏" else "显示", c) { reveal = !reveal }
                    if (showClear) FieldIcon(Icons.Outlined.Cancel, "清除", c) { onValueChange("") }
                    trailing?.invoke(this)
                }
            },
        )
        val foot = error ?: supporting
        if (foot != null) Text(foot, color = if (error != null) c.danger else c.secondary, style = IdjType.meta, modifier = Modifier.padding(start = 4.dp, top = 5.dp))
    }
}

@Composable
private fun GlassFieldFrame(
    empty: Boolean, placeholder: String, icon: ImageVector?, style: TextStyle,
    enabled: Boolean, focused: Boolean, line: Color, shape: Shape, edge: Dp, minHeight: Dp,
    singleLine: Boolean, c: IdjColors, inner: @Composable () -> Unit, trailing: @Composable RowScope.() -> Unit,
) {
    Row(
        Modifier.fillMaxWidth().clip(shape).background(c.surface).border(if (focused) 1.5.dp else 1.dp, line, shape)
            .heightIn(min = maxOf(48.dp, minHeight))
            .padding(start = 16.dp, end = edge, top = if (singleLine) 0.dp else 11.dp, bottom = if (singleLine) 0.dp else 11.dp),
        verticalAlignment = if (singleLine) Alignment.CenterVertically else Alignment.Top,
    ) {
        if (icon != null) { Icon(icon, null, Modifier.size(20.dp), tint = if (enabled) c.secondary else c.disabled); Spacer(Modifier.width(10.dp)) }
        Box(Modifier.weight(1f), contentAlignment = if (singleLine) Alignment.CenterStart else Alignment.TopStart) {
            if (empty && placeholder.isNotEmpty()) {
                Text(placeholder, color = if (enabled) c.tertiary else c.disabled, style = style, maxLines = if (singleLine) 1 else 4)
            }
            inner()
        }
        trailing()
    }
}

@Composable
fun GlassSearchField(
    value: TextFieldValue, onValueChange: (TextFieldValue) -> Unit, placeholder: String,
    fieldModifier: Modifier = Modifier, trailing: @Composable RowScope.() -> Unit = {}, onSearch: () -> Unit,
) {
    val colors = IdjThemeColors
    val interactions = remember { MutableInteractionSource() }
    val focused by interactions.collectIsFocusedAsState()
    val style = IdjType.body.copy(color = colors.text)
    BasicTextField(value, onValueChange, fieldModifier.fillMaxWidth(), singleLine = true, textStyle = style,
        cursorBrush = SolidColor(colors.accent), interactionSource = interactions,
        keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSearch() }),
        decorationBox = { inner ->
            GlassFieldFrame(value.text.isEmpty(), placeholder, Icons.Outlined.Search, style, true, focused,
                if (focused) colors.accent else colors.hairline, RoundedCornerShape(DesignTokens.Radii.control),
                4.dp, 48.dp, true, colors, inner) {
                if (value.text.isNotEmpty()) FieldIcon(Icons.Outlined.Cancel, "清除", colors) { onValueChange(TextFieldValue()) }
                trailing()
            }
        })
}

/** Capsule search field with a magnifier and the search IME action. */
@Composable
fun GlassSearchField(
    value: String, onValueChange: (String) -> Unit, modifier: Modifier = Modifier, placeholder: String = "搜索", colors: IdjColors = IdjThemeColors,
    minHeight: Dp = 48.dp, fieldModifier: Modifier = Modifier,
    trailing: (@Composable RowScope.() -> Unit)? = null, onSearch: () -> Unit = {},
) = GlassTextField(
    value, onValueChange, modifier, placeholder = placeholder, icon = Icons.Outlined.Search, capsule = true, colors = colors, minHeight = minHeight,
    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search), keyboardActions = KeyboardActions(onSearch = { onSearch() }), fieldModifier = fieldModifier, trailing = trailing,
)

@Composable
private fun FieldIcon(icon: ImageVector, label: String, c: IdjColors, onClick: () -> Unit) {
    Box(Modifier.size(DesignTokens.Icons.target).clickable(remember { MutableInteractionSource() }, null, role = Role.Button, onClick = onClick), contentAlignment = Alignment.Center) {
        Icon(icon, label, Modifier.size(18.dp), tint = c.secondary)
    }
}

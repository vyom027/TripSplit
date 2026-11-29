package com.ljku.tripsplit.ui.design

import android.os.Build
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.LocalIndication
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowDownward
import androidx.compose.material.icons.rounded.ArrowUpward
import androidx.compose.material.icons.rounded.Check
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.layout.onPlaced
import androidx.compose.ui.layout.positionInParent
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.error
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.OffsetMapping
import androidx.compose.ui.text.input.TransformedText
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import com.ljku.tripsplit.domain.Member
import com.ljku.tripsplit.domain.Money
import java.util.Locale
import kotlin.math.max

/*
 * Content layer: calm, solid surfaces. Glass is reserved for navigation and controls
 * (see LiquidGlass.kt). Use these for lists, cards, forms and anything people read.
 */

private val SoftShadowColor = Color(0xFF2B3045)

// ---------------------------------------------------------------------------------------------
// Cards and grouped lists
// ---------------------------------------------------------------------------------------------

/** Solid rounded card (radius 24). Clickable cards get a gentle press-in and Role.Button. */
@OptIn(ExperimentalFoundationApi::class)
@Composable
fun SurfaceCard(
    modifier: Modifier = Modifier,
    onClick: (() -> Unit)? = null,
    onLongClick: (() -> Unit)? = null,
    contentPadding: PaddingValues = PaddingValues(Spacing.lg),
    color: Color = Ts.colors.surface,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Ts.colors
    val reducedMotion = Ts.reducedMotion
    val shape = RoundedCornerShape(Radius.xl)
    val isClickable = onClick != null || onLongClick != null
    val interactionSource = remember { MutableInteractionSource() }
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (isClickable && pressed && !reducedMotion) 0.98f else 1f,
        animationSpec = Motion.pressSpring(),
        label = "surfaceCardPress",
    )

    val pressModifier = if (isClickable) {
        Modifier.graphicsLayer {
            scaleX = scale
            scaleY = scale
        }
    } else {
        Modifier
    }
    val shadowModifier = if (!colors.isDark) {
        Modifier.shadow(
            elevation = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) 6.dp else 1.dp,
            shape = shape,
            clip = false,
            ambientColor = SoftShadowColor.copy(alpha = 0.5f),
            spotColor = SoftShadowColor.copy(alpha = 0.35f),
        )
    } else {
        Modifier
    }
    val clickModifier = if (isClickable) {
        Modifier.combinedClickable(
            interactionSource = interactionSource,
            indication = LocalIndication.current,
            role = Role.Button,
            onLongClick = onLongClick,
            onClick = onClick ?: {},
        )
    } else {
        Modifier
    }

    Column(
        modifier = modifier
            .then(pressModifier)
            .then(shadowModifier)
            .clip(shape)
            .background(color)
            .then(clickModifier)
            .padding(contentPadding),
        content = content,
    )
}

/** True inside glass sheets and dialogs: grouped lists there use a faint see-through panel. */
val LocalOnGlass = compositionLocalOf { false }

/** iOS inset grouped list container. Put [ListRow]s inside. */
@Composable
fun ListGroup(
    modifier: Modifier = Modifier,
    header: String? = null,
    footer: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Ts.colors
    Column(modifier.fillMaxWidth()) {
        if (header != null) {
            Text(
                text = header,
                style = Ts.type.footnote,
                color = colors.textSecondary,
                modifier = Modifier
                    .padding(start = Spacing.lg, end = Spacing.lg, bottom = Spacing.sm)
                    .semantics { heading() },
            )
        }
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(Radius.xl))
                .background(
                    when {
                        !LocalOnGlass.current -> colors.surface
                        colors.isDark -> Color.White.copy(alpha = 0.06f)
                        else -> Color.Black.copy(alpha = 0.04f)
                    },
                ),
            content = content,
        )
        if (footer != null) {
            Text(
                text = footer,
                style = Ts.type.footnote,
                color = colors.textSecondary,
                modifier = Modifier.padding(start = Spacing.lg, end = Spacing.lg, top = Spacing.sm),
            )
        }
    }
}

/** A row in a [ListGroup]. Min height 56dp; the divider is inset to line up with the title. */
@Composable
fun ListRow(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
    onClick: (() -> Unit)? = null,
    showDivider: Boolean = true,
    titleColor: Color = Ts.colors.textPrimary,
) {
    val colors = Ts.colors
    var textStart by remember { mutableFloatStateOf(0f) }
    var textEnd by remember { mutableFloatStateOf(0f) }
    val clickModifier = if (onClick != null) {
        Modifier.clickable(role = Role.Button, onClick = onClick)
    } else {
        Modifier
    }
    Row(
        modifier = modifier
            .fillMaxWidth()
            .then(clickModifier)
            .heightIn(min = 56.dp)
            .padding(horizontal = Spacing.lg, vertical = Spacing.md)
            .drawBehind {
                if (showDivider) {
                    // Drawn in the padded content space; extend to the row's real edge.
                    val stroke = max(1f, 0.5.dp.toPx())
                    val y = size.height + Spacing.md.toPx() - stroke / 2f
                    val edge = Spacing.lg.toPx()
                    val startX: Float
                    val endX: Float
                    if (layoutDirection == LayoutDirection.Ltr) {
                        startX = textStart
                        endX = size.width + edge
                    } else {
                        startX = -edge
                        endX = textEnd
                    }
                    drawLine(
                        color = colors.separator,
                        start = Offset(startX, y),
                        end = Offset(endX, y),
                        strokeWidth = stroke,
                    )
                }
            },
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        if (leading != null) leading()
        Column(
            modifier = Modifier
                .weight(1f)
                .onPlaced { coordinates ->
                    val x = coordinates.positionInParent().x
                    textStart = x
                    textEnd = x + coordinates.size.width
                },
        ) {
            Text(
                text = title,
                style = Ts.type.body,
                color = titleColor,
                maxLines = 2,
                overflow = TextOverflow.Ellipsis,
            )
            if (subtitle != null) {
                Text(
                    text = subtitle,
                    style = Ts.type.subheadline,
                    color = colors.textSecondary,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        if (trailing != null) trailing()
    }
}

/** Section title with an optional text action ("See all"). */
@Composable
fun SectionHeader(
    title: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = Ts.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = title,
            style = Ts.type.title3,
            color = colors.textPrimary,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .semantics { heading() },
        )
        if (actionText != null && onAction != null) {
            Box(
                modifier = Modifier
                    .heightIn(min = MinTouchTarget)
                    .clip(CapsuleShape)
                    .clickable(role = Role.Button, onClick = onAction)
                    .padding(horizontal = Spacing.sm),
                contentAlignment = Alignment.Center,
            ) {
                Text(text = actionText, style = Ts.type.callout, color = colors.accent)
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// People and money
// ---------------------------------------------------------------------------------------------

/**
 * Eight calm, non-purple hues. White initials on each are at least 4.9:1, and the fills are the
 * same in light and dark mode, so the initials read in both.
 */
private val AvatarPalette = listOf(
    Color(0xFF2B6CB0), // blue
    Color(0xFF0F766E), // teal
    Color(0xFF2E7D32), // green
    Color(0xFF4D7C0F), // olive
    Color(0xFF9A5B13), // brown
    Color(0xFFB3471D), // rust
    Color(0xFFB42318), // red
    Color(0xFF4B5563), // slate
)

/**
 * The one key an avatar colour is hashed from: the device that claimed the member ([claimedBy],
 * an anonymous uid) when known, otherwise the normalised clean name. The same person then has the
 * same colour in every trip and on Insights. Display only: never use it for identity or money.
 */
fun avatarKey(name: String, claimedBy: String? = null): String =
    if (!claimedBy.isNullOrBlank()) "uid:$claimedBy" else "name:${normalisedName(name)}"

/** [avatarKey] for a trip member. */
fun Member.avatarKey(): String = avatarKey(cleanName, claimedBy)

/** Lower case, single spaces, without a trailing "(you)". */
private fun normalisedName(name: String): String =
    name.replace(YouSuffix, "").trim().split(Whitespace).joinToString(" ").lowercase(Locale.ROOT)

private val YouSuffix = Regex("\\s*\\([Yy]ou\\)$")
private val Whitespace = Regex("\\s+")

/**
 * Rounded-square avatar with initials. The colour comes from a stable hash of [key] (see
 * [avatarKey]); pass the member's key wherever the member is known so a claimed person keeps one
 * colour. Decorative by default (the name is usually shown next to it); pass
 * [contentDescription] when it stands alone.
 */
@Composable
fun Avatar(
    name: String,
    modifier: Modifier = Modifier,
    key: String = avatarKey(name),
    size: Dp = 40.dp,
    contentDescription: String? = null,
) {
    val background = AvatarPalette[stableIndex(key, AvatarPalette.size)]
    val initials = remember(name) { initialsOf(name) }
    // Sized in dp so initials never overflow the tile at large font scales.
    val fontSize = with(LocalDensity.current) { (size * 0.38f).toSp() }
    Box(
        modifier = modifier
            .size(size)
            .clip(RoundedCornerShape(percent = 35))
            .background(background)
            .clearAndSetSemantics {
                if (contentDescription != null) this.contentDescription = contentDescription
            },
        contentAlignment = Alignment.Center,
    ) {
        Text(
            text = initials,
            color = Color.White,
            maxLines = 1,
            style = TextStyle(
                fontFamily = Manrope,
                fontWeight = FontWeight.SemiBold,
                fontSize = fontSize,
                lineHeight = fontSize,
            ),
        )
    }
}

private fun initialsOf(name: String): String {
    val words = name.trim().split(Regex("\\s+")).filter { word -> word.any { it.isLetterOrDigit() } }
    if (words.isEmpty()) return "?"
    val first = words.first().first { it.isLetterOrDigit() }
    val last = if (words.size > 1) words.last().first { it.isLetterOrDigit() } else null
    return buildString {
        append(first.uppercaseChar())
        if (last != null) append(last.uppercaseChar())
    }
}

/**
 * Whole-rupee amount with tabular figures. [colored] uses positive / negative, and
 * textSecondary for zero. An explicit [color] wins over everything.
 */
@Composable
fun AmountText(
    paise: Long,
    modifier: Modifier = Modifier,
    style: TextStyle = Ts.type.amount,
    signed: Boolean = false,
    colored: Boolean = false,
    color: Color = Color.Unspecified,
) {
    val colors = Ts.colors
    val text = if (signed) Money.formatSigned(paise) else Money.format(paise)
    val resolvedColor = when {
        color.isSpecified -> color
        colored -> {
            val rupees = Money.toRupees(paise)
            when {
                rupees > 0 -> colors.positive
                rupees < 0 -> colors.negative
                else -> colors.textSecondary
            }
        }
        style.color.isSpecified -> style.color
        else -> colors.textPrimary
    }
    Text(
        text = text,
        modifier = modifier,
        style = style.copy(fontFeatureSettings = style.fontFeatureSettings ?: "tnum"),
        color = resolvedColor,
        maxLines = 1,
    )
}

/**
 * Balance status pill: "Gets back ₹500", "Owes ₹200" or "Settled". Meaning is carried by the
 * icon and the words, never by colour alone.
 */
@Composable
fun BalanceBadge(
    balancePaise: Long,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val settled = Money.isSettled(balancePaise)
    val icon: ImageVector
    val label: String
    val baseColor: Color
    when {
        settled -> {
            icon = Icons.Rounded.Check
            label = "Settled"
            baseColor = colors.textSecondary
        }
        balancePaise > 0 -> {
            icon = Icons.Rounded.ArrowDownward
            label = "Gets back ${Money.format(balancePaise)}"
            baseColor = colors.positive
        }
        else -> {
            icon = Icons.Rounded.ArrowUpward
            label = "Owes ${Money.format(-balancePaise)}"
            baseColor = colors.negative
        }
    }
    // On the light tinted pill the raw semantic colours dip under 4.5:1, so deepen them slightly.
    val contentColor = if (colors.isDark) baseColor else lerp(baseColor, Color.Black, 0.2f)
    Row(
        modifier = modifier
            .clip(CapsuleShape)
            .background(baseColor.copy(alpha = if (colors.isDark) 0.16f else 0.12f))
            .padding(horizontal = Spacing.sm, vertical = Spacing.xs)
            .semantics(mergeDescendants = true) {},
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            tint = contentColor,
            modifier = Modifier.size(16.dp),
        )
        Text(
            text = label,
            style = Ts.type.footnote.copy(fontFeatureSettings = "tnum"),
            color = contentColor,
            maxLines = 1,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// States
// ---------------------------------------------------------------------------------------------

@Composable
fun EmptyState(
    icon: ImageVector,
    title: String,
    message: String,
    modifier: Modifier = Modifier,
    actionText: String? = null,
    onAction: (() -> Unit)? = null,
) {
    val colors = Ts.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.xxl, vertical = Spacing.xxxl),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        Box(
            modifier = Modifier
                .size(Spacing.giant)
                .clip(RoundedCornerShape(Radius.xl))
                .background(colors.accent.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center,
        ) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = colors.accent,
                modifier = Modifier.size(Spacing.xxl),
            )
        }
        Text(
            text = title,
            style = Ts.type.title3,
            color = colors.textPrimary,
            textAlign = TextAlign.Center,
            modifier = Modifier.semantics { heading() },
        )
        Text(
            text = message,
            style = Ts.type.subheadline,
            color = colors.textSecondary,
            textAlign = TextAlign.Center,
        )
        if (actionText != null && onAction != null) {
            Spacer(Modifier.height(Spacing.sm))
            GlassButton(text = actionText, onClick = onAction, prominent = true)
        }
    }
}

/** Placeholder block with a gentle opacity pulse (static when reduced motion is on). */
@Composable
fun SkeletonBlock(
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(Radius.md),
) {
    val colors = Ts.colors
    val reducedMotion = Ts.reducedMotion
    val base = if (colors.isDark) colors.surfaceHigh else colors.separator
    val alpha: State<Float> = if (reducedMotion) {
        remember { mutableFloatStateOf(0.7f) }
    } else {
        rememberInfiniteTransition(label = "skeleton").animateFloat(
            initialValue = 0.45f,
            targetValue = 0.9f,
            animationSpec = infiniteRepeatable(
                animation = tween(durationMillis = 900, easing = Motion.Easing),
                repeatMode = RepeatMode.Reverse,
            ),
            label = "skeletonAlpha",
        )
    }
    Box(
        modifier = modifier
            .graphicsLayer { this.alpha = alpha.value }
            .clip(shape)
            .background(base)
            .clearAndSetSemantics { },
    )
}

/** List-shaped loading placeholder: avatar + two text lines per row, on a solid surface. */
@Composable
fun SkeletonList(
    rows: Int = 5,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(Radius.xl))
            .background(colors.surface)
            .clearAndSetSemantics { contentDescription = "Loading" }
            .padding(vertical = Spacing.sm),
    ) {
        repeat(rows.coerceAtLeast(0)) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .heightIn(min = 56.dp)
                    .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                SkeletonBlock(
                    modifier = Modifier.size(40.dp),
                    shape = RoundedCornerShape(percent = 35),
                )
                Column(
                    modifier = Modifier.weight(1f),
                    verticalArrangement = Arrangement.spacedBy(Spacing.sm),
                ) {
                    SkeletonBlock(
                        modifier = Modifier
                            .fillMaxWidth(0.6f)
                            .height(Spacing.md),
                        shape = RoundedCornerShape(Radius.xs),
                    )
                    SkeletonBlock(
                        modifier = Modifier
                            .fillMaxWidth(0.35f)
                            .height(Spacing.md),
                        shape = RoundedCornerShape(Radius.xs),
                    )
                }
                SkeletonBlock(
                    modifier = Modifier.size(width = 56.dp, height = Spacing.lg),
                    shape = RoundedCornerShape(Radius.xs),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Inputs
// ---------------------------------------------------------------------------------------------

/**
 * Filled text field (radius 16, surfaceSecondary) with the label above and the supporting or
 * error text below. Everything sits in the field's decoration so screen readers read the label
 * with the field.
 */
@Composable
fun TsTextField(
    value: String,
    onValueChange: (String) -> Unit,
    label: String,
    modifier: Modifier = Modifier,
    placeholder: String? = null,
    singleLine: Boolean = true,
    isError: Boolean = false,
    supportingText: String? = null,
    keyboardOptions: KeyboardOptions = KeyboardOptions.Default,
    keyboardActions: KeyboardActions = KeyboardActions.Default,
    leadingIcon: ImageVector? = null,
    trailing: (@Composable () -> Unit)? = null,
    enabled: Boolean = true,
    maxLines: Int = if (singleLine) 1 else 4,
) {
    val colors = Ts.colors
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> colors.negative
            focused -> colors.accent
            else -> colors.separator
        },
        animationSpec = Motion.fade(),
        label = "textFieldBorder",
    )
    val fieldShape = RoundedCornerShape(Radius.lg)
    val errorMessage = supportingText ?: "Invalid value"

    BasicTextField(
        value = value,
        onValueChange = onValueChange,
        modifier = modifier
            .fillMaxWidth()
            .semantics { if (isError) error(errorMessage) },
        enabled = enabled,
        textStyle = Ts.type.body.copy(color = if (enabled) colors.textPrimary else colors.textSecondary),
        keyboardOptions = keyboardOptions,
        keyboardActions = keyboardActions,
        singleLine = singleLine,
        maxLines = maxLines,
        interactionSource = interactionSource,
        cursorBrush = SolidColor(colors.accent),
        decorationBox = { innerTextField ->
            Column(Modifier.fillMaxWidth()) {
                Text(
                    text = label,
                    style = Ts.type.footnote,
                    color = if (isError) colors.negative else colors.textSecondary,
                    modifier = Modifier.padding(start = Spacing.xs, bottom = Spacing.sm),
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .heightIn(min = 56.dp)
                        .clip(fieldShape)
                        .background(colors.surfaceSecondary)
                        .border(
                            width = if (focused || isError) 2.dp else 1.dp,
                            color = borderColor,
                            shape = fieldShape,
                        )
                        .padding(horizontal = Spacing.lg, vertical = Spacing.md),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                ) {
                    if (leadingIcon != null) {
                        Icon(
                            imageVector = leadingIcon,
                            contentDescription = null,
                            tint = colors.textSecondary,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                    Box(modifier = Modifier.weight(1f)) {
                        if (value.isEmpty() && placeholder != null) {
                            Text(
                                text = placeholder,
                                style = Ts.type.body,
                                color = colors.textTertiary,
                                maxLines = maxLines,
                                overflow = TextOverflow.Ellipsis,
                            )
                        }
                        innerTextField()
                    }
                    if (trailing != null) trailing()
                }
                if (supportingText != null) {
                    Text(
                        text = supportingText,
                        style = Ts.type.footnote,
                        color = if (isError) colors.negative else colors.textSecondary,
                        modifier = Modifier.padding(start = Spacing.xs, top = Spacing.xs),
                    )
                }
            }
        },
    )
}

/**
 * Big rupee amount field. Digits only (no decimals): input passes through Money.sanitizeInput and
 * is shown with Indian grouping ("1,23,456") while the value stays plain digits ("123456").
 * Default IME behaviour (move focus on Next, close keyboard on Done) still runs after [onImeAction].
 */
@Composable
fun AmountInput(
    rupeesText: String,
    onRupeesTextChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    label: String = "Amount",
    isError: Boolean = false,
    supportingText: String? = null,
    imeAction: ImeAction = ImeAction.Next,
    onImeAction: () -> Unit = {},
    autoFocus: Boolean = false,
) {
    val colors = Ts.colors
    val focusRequester = remember { FocusRequester() }
    val interactionSource = remember { MutableInteractionSource() }
    val focused by interactionSource.collectIsFocusedAsState()
    val borderColor by animateColorAsState(
        targetValue = when {
            isError -> colors.negative
            focused -> colors.accent
            else -> colors.separator
        },
        animationSpec = Motion.fade(),
        label = "amountBorder",
    )
    val shape = RoundedCornerShape(Radius.xl)
    val errorMessage = supportingText ?: "Invalid amount"
    val heroStyle = Ts.type.amountHero

    LaunchedEffect(autoFocus) {
        if (autoFocus) runCatching { focusRequester.requestFocus() }
    }

    BasicTextField(
        value = rupeesText,
        onValueChange = { raw -> onRupeesTextChange(Money.sanitizeInput(raw)) },
        modifier = modifier
            .fillMaxWidth()
            .focusRequester(focusRequester)
            .semantics { if (isError) error(errorMessage) },
        textStyle = heroStyle.copy(color = colors.textPrimary),
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = imeAction),
        keyboardActions = KeyboardActions(
            onDone = {
                onImeAction()
                defaultKeyboardAction(ImeAction.Done)
            },
            onNext = {
                onImeAction()
                defaultKeyboardAction(ImeAction.Next)
            },
            onGo = { onImeAction() },
            onSearch = { onImeAction() },
            onSend = { onImeAction() },
        ),
        singleLine = true,
        visualTransformation = IndianGroupingTransformation,
        interactionSource = interactionSource,
        cursorBrush = SolidColor(colors.accent),
        decorationBox = { innerTextField ->
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(shape)
                    .background(colors.surfaceSecondary)
                    .border(width = if (focused || isError) 2.dp else 1.dp, color = borderColor, shape = shape)
                    .padding(Spacing.lg),
            ) {
                Text(
                    text = label,
                    style = Ts.type.footnote,
                    color = if (isError) colors.negative else colors.textSecondary,
                )
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(top = Spacing.xs),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
                ) {
                    Text(
                        text = "₹",
                        style = heroStyle,
                        color = if (rupeesText.isEmpty()) colors.textTertiary else colors.textPrimary,
                    )
                    Box(modifier = Modifier.weight(1f)) {
                        if (rupeesText.isEmpty()) {
                            Text(text = "0", style = heroStyle, color = colors.textTertiary)
                        }
                        innerTextField()
                    }
                }
                if (supportingText != null) {
                    Text(
                        text = supportingText,
                        style = Ts.type.footnote,
                        color = if (isError) colors.negative else colors.textSecondary,
                        modifier = Modifier.padding(top = Spacing.xs),
                    )
                }
            }
        },
    )
}

/** Shows plain digits with Indian grouping (via Money.group) and maps the cursor across commas. */
private object IndianGroupingTransformation : VisualTransformation {
    override fun filter(text: AnnotatedString): TransformedText {
        val raw = text.text
        val canGroup = raw.length > 3 && raw.all { it.isDigit() } && raw.first() != '0'
        val value = if (canGroup) raw.toLongOrNull() else null
        if (value == null) return TransformedText(text, OffsetMapping.Identity)
        val grouped = Money.group(value)
        val mapping = object : OffsetMapping {
            override fun originalToTransformed(offset: Int): Int {
                if (offset <= 0) return 0
                var digits = 0
                for (i in grouped.indices) {
                    if (grouped[i].isDigit()) {
                        digits++
                        if (digits == offset) return i + 1
                    }
                }
                return grouped.length
            }

            override fun transformedToOriginal(offset: Int): Int {
                val end = offset.coerceIn(0, grouped.length)
                var digits = 0
                for (i in 0 until end) {
                    if (grouped[i].isDigit()) digits++
                }
                return digits.coerceAtMost(raw.length)
            }
        }
        return TransformedText(AnnotatedString(grouped), mapping)
    }
}

package com.ljku.tripsplit.ui.design

import androidx.activity.compose.BackHandler
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.AnimatedVisibilityScope
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.VisibilityThreshold
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.scaleIn
import androidx.compose.animation.scaleOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.Orientation
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.draggable
import androidx.compose.foundation.gestures.rememberDraggableState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.selection.selectableGroup
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.ArrowBackIosNew
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.SnackbarData
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.geometry.Rect
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.EnterExitState
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.ClipOp
import androidx.compose.ui.geometry.RoundRect
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.geometry.Offset
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.RectangleShape
import androidx.compose.ui.graphics.TransformOrigin
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.SubcomposeLayout
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.paneTitle
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Constraints
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.launch
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt

// ---------------------------------------------------------------------------------------------
// Scaffold
// ---------------------------------------------------------------------------------------------

private enum class ScaffoldSlot { Content, TopBar, BottomBar, Fab, Snackbar, Overlay }

/**
 * Where the last touch went down in this scaffold (root pixels), so a sheet or menu opened by that
 * touch can grow out of the button that was tapped. Read only when an overlay opens.
 */
@Stable
class GlassTapTracker internal constructor() {
    internal var lastDownInRoot: Offset = Offset.Unspecified
}

val LocalGlassTapTracker = staticCompositionLocalOf<GlassTapTracker?> { null }

/** Space already taken by an enclosing GlassScaffold's floating bars. */
@Immutable
data class GlassScaffoldInsets(val top: Dp = 0.dp, val bottom: Dp = 0.dp)

/**
 * Provided by GlassScaffold to its content. A nested GlassScaffold adds these to its own
 * PaddingValues so its lists also clear the outer bars (e.g. an outer tab bar).
 */
val LocalGlassScaffoldInsets = staticCompositionLocalOf { GlassScaffoldInsets() }

/**
 * Set by navigation around a top-level page: the next GlassScaffold animates only its content
 * (not its bars) in with [enter], so the tab bar stays put while the page changes.
 */
@Immutable
class GlassPageTransition(val scope: AnimatedVisibilityScope, val enter: EnterTransition)

val LocalGlassPageTransition = compositionLocalOf<GlassPageTransition?> { null }

/**
 * Full-screen scaffold whose bars FLOAT over the content so they can refract it.
 *
 * - [content] is recorded as the backdrop and receives PaddingValues: top = status bar / top bar
 *   height, bottom = nav bar / bottom bar height (+ FAB area). Apply them as LazyColumn
 *   contentPadding so items start clear of the bars but still scroll underneath them.
 * - [topBar], [bottomBar], [floatingActionButton], the snackbar and [overlay] get LocalBackdrop
 *   and refract the content directly: nothing opaque is drawn between the content and the glass.
 *   Legibility comes from the glass itself (light blur, contrast, label halo). The scroll-edge
 *   effect (a soft blur and a light wash of the content under the top controls and the bottom bar,
 *   never opaque) is drawn INTO the backdrop, so the glass refracts the softened content too.
 * - Inside [content] LocalBackdrop is null (content cannot refract itself), so glass controls
 *   placed there use the solid fallback look.
 * - Put [GlassSheet] / [GlassDialog] in [overlay] so they draw above the bars and refract the
 *   content. They also work inside [content] (drawn last in its root Box) without refraction.
 *   The snackbar draws above the overlay so errors stay visible while a sheet is open.
 * - Prefer ONE scaffold per screen (top-level tab screens pass GlassTabBar as [bottomBar]).
 *   Nesting works (see [LocalGlassScaffoldInsets]) but an outer scaffold's bars always draw
 *   above an inner scaffold's overlay.
 */
@Composable
fun GlassScaffold(
    modifier: Modifier = Modifier,
    topBar: @Composable () -> Unit = {},
    bottomBar: @Composable () -> Unit = {},
    floatingActionButton: @Composable () -> Unit = {},
    snackbarHostState: SnackbarHostState? = null,
    overlay: @Composable () -> Unit = {},
    content: @Composable (PaddingValues) -> Unit,
) {
    val colors = Ts.colors
    val backdrop = rememberBackdrop()
    val statusBars = WindowInsets.statusBars
    val navigationBars = WindowInsets.navigationBars
    val outerInsets = LocalGlassScaffoldInsets.current
    val tapTracker = remember { GlassTapTracker() }
    var originInRoot by remember { mutableStateOf(Offset.Zero) }

    SubcomposeLayout(
        modifier = modifier
            .fillMaxSize()
            .background(colors.background)
            .onGloballyPositioned { originInRoot = it.positionInRoot() }
            // Remember where touches go down (never consumes), for sheets that grow from their button.
            .pointerInput(tapTracker) {
                awaitEachGesture {
                    val down = awaitFirstDown(requireUnconsumed = false, pass = PointerEventPass.Initial)
                    tapTracker.lastDownInRoot = originInRoot + down.position
                }
            },
    ) { constraints ->
        val width = constraints.maxWidth
        val height = constraints.maxHeight
        val loose = constraints.copy(minWidth = 0, minHeight = 0)
        val gap = Spacing.lg.roundToPx()
        val statusTop = max(statusBars.getTop(this), outerInsets.top.roundToPx())
        val navBottom = max(navigationBars.getBottom(this), outerInsets.bottom.roundToPx())

        val topPlaceables = subcompose(ScaffoldSlot.TopBar) {
            CompositionLocalProvider(LocalBackdrop provides backdrop, content = topBar)
        }.map { it.measure(loose) }
        val topBarHeight = topPlaceables.maxOfOrNull { it.height } ?: 0
        val topInset = max(statusTop, topBarHeight)

        val bottomPlaceables = subcompose(ScaffoldSlot.BottomBar) {
            CompositionLocalProvider(LocalBackdrop provides backdrop, content = bottomBar)
        }.map { it.measure(loose) }
        val bottomBarHeight = bottomPlaceables.maxOfOrNull { it.height } ?: 0
        val bottomInset = max(navBottom, bottomBarHeight)

        val fabPlaceables = subcompose(ScaffoldSlot.Fab) {
            CompositionLocalProvider(LocalBackdrop provides backdrop, content = floatingActionButton)
        }.map { it.measure(loose) }
        val fabHeight = fabPlaceables.maxOfOrNull { it.height } ?: 0
        val fabArea = if (fabHeight > 0) fabHeight + gap else 0

        val contentPadding = PaddingValues(
            top = topInset.toDp(),
            bottom = (bottomInset + fabArea).toDp(),
        )
        val innerInsets = GlassScaffoldInsets(top = topInset.toDp(), bottom = (bottomInset + fabArea).toDp())
        val contentPlaceables = subcompose(ScaffoldSlot.Content) {
            val pageTransition = LocalGlassPageTransition.current
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .backdropSource(backdrop)
                    .background(colors.background),
            ) {
                CompositionLocalProvider(
                    LocalBackdrop provides null,
                    LocalGlassScaffoldInsets provides innerInsets,
                    LocalGlassPageTransition provides null,
                ) {
                    val pageModifier = if (pageTransition != null) {
                        with(pageTransition.scope) {
                            Modifier.animateEnterExit(
                                enter = pageTransition.enter,
                                exit = ExitTransition.None,
                                label = "glassPage",
                            )
                        }
                    } else {
                        Modifier
                    }
                    Box(modifier = Modifier.fillMaxSize().then(pageModifier)) {
                        content(contentPadding)
                    }
                }
            }
        }.map { it.measure(Constraints.fixed(width, height)) }

        val snackbarPlaceables = if (snackbarHostState != null) {
            subcompose(ScaffoldSlot.Snackbar) {
                CompositionLocalProvider(LocalBackdrop provides backdrop) {
                    GlassSnackbarHost(hostState = snackbarHostState)
                }
            }.map { it.measure(loose) }
        } else {
            emptyList()
        }

        val overlayPlaceables = subcompose(ScaffoldSlot.Overlay) {
            CompositionLocalProvider(
                LocalBackdrop provides backdrop,
                LocalGlassTapTracker provides tapTracker,
                content = overlay,
            )
        }.map { it.measure(loose) }

        layout(width, height) {
            // Placement order is drawing (and touch) order: content, bars, FAB, overlay, snackbar.
            // The snackbar goes last so a message is never hidden behind an open sheet.
            contentPlaceables.forEach { it.place(0, 0) }
            topPlaceables.forEach { it.placeRelative(0, 0) }
            bottomPlaceables.forEach { it.placeRelative((width - it.width) / 2, height - it.height) }
            fabPlaceables.forEach {
                it.placeRelative(width - it.width - gap, height - bottomInset - gap - it.height)
            }
            overlayPlaceables.forEach { it.place(0, 0) }
            snackbarPlaceables.forEach {
                it.placeRelative(
                    (width - it.width) / 2,
                    height - bottomInset - fabArea - it.height - Spacing.sm.roundToPx(),
                )
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Top bar and titles
// ---------------------------------------------------------------------------------------------

/**
 * Floating top bar, iOS 26 style: no strip behind it. A circular glass back button, the title in a
 * glass pill (lightly blurred so it reads over any content) and trailing glass icon buttons.
 */
@Composable
fun GlassTopBar(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
    onBack: (() -> Unit)? = null,
    actions: @Composable RowScope.() -> Unit = {},
) {
    val colors = Ts.colors
    Row(
        modifier = modifier
            .fillMaxWidth()
            .statusBarsPadding()
            .heightIn(min = Spacing.giant)
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
    ) {
        if (onBack != null) {
            GlassIconButton(
                icon = Icons.Rounded.ArrowBackIosNew,
                contentDescription = "Back",
                onClick = onBack,
                mirrorInRtl = true,
            )
        }
        Box(modifier = Modifier.weight(1f)) {
            if (title.isNotEmpty()) {
                Column(
                    modifier = Modifier
                        .heightIn(min = MinTouchTarget)
                        .liquidGlass(CapsuleShape, GlassDefaults.titlePill())
                        .padding(horizontal = Spacing.lg, vertical = Spacing.xs)
                        .semantics(mergeDescendants = true) { heading() },
                    verticalArrangement = Arrangement.Center,
                ) {
                    Text(
                        text = title,
                        style = Ts.type.headline.onGlass(colors),
                        color = colors.textPrimary,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                    if (subtitle != null) {
                        Text(
                            text = subtitle,
                            style = Ts.type.caption.onGlass(colors),
                            // Slightly stronger than textSecondary: it sits on moving content.
                            color = colors.textPrimary.copy(alpha = 0.72f),
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
            }
        }
        Row(
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
            verticalAlignment = Alignment.CenterVertically,
            content = actions,
        )
    }
}

/** iOS-style large title for the top of scrolling content (not glass). */
@Composable
fun GlassLargeTitle(
    title: String,
    modifier: Modifier = Modifier,
    subtitle: String? = null,
) {
    val colors = Ts.colors
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = Spacing.lg, vertical = Spacing.sm),
    ) {
        Text(
            text = title,
            style = Ts.type.largeTitle,
            color = colors.textPrimary,
            modifier = Modifier.semantics { heading() },
        )
        if (subtitle != null) {
            Text(
                text = subtitle,
                style = Ts.type.subheadline,
                color = colors.textSecondary,
                modifier = Modifier.padding(top = Spacing.xs),
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Buttons
// ---------------------------------------------------------------------------------------------

/** 48dp circular glass button with an icon. Disabled: dimmed icon; a custom [style] turns grey. */
@Composable
fun GlassIconButton(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    tint: Color = Ts.colors.textPrimary,
    style: GlassStyle? = null,
    mirrorInRtl: Boolean = false,
) {
    val interactionSource = remember { MutableInteractionSource() }
    val press = rememberGlassPressState()
    val resolvedStyle = when {
        !enabled && style != null -> GlassDefaults.disabled()
        else -> style ?: GlassDefaults.icon()
    }
    val iconTint = if (enabled) tint else Ts.colors.textTertiary
    val mirror = mirrorInRtl && LocalLayoutDirection.current == LayoutDirection.Rtl
    Box(
        modifier = modifier
            .size(MinTouchTarget)
            .glassPress(press, swell = 6.dp, reducedMotion = Ts.reducedMotion)
            .liquidGlass(CircleShape, resolvedStyle, press)
            .clip(CircleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled,
                role = Role.Button,
                onClick = onClick,
            ),
        contentAlignment = Alignment.Center,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = contentDescription,
            tint = iconTint,
            modifier = Modifier
                .size(20.dp)
                .graphicsLayer { if (mirror) scaleX = -1f },
        )
    }
}

/**
 * Capsule glass button, min height 52dp. [prominent] = accent glass with onAccent text;
 * [destructive] = negative text (or negative glass when prominent). [loading] shows a spinner
 * and blocks clicks; disabled is an opaque grey capsule with a readable secondary label.
 * On a coloured surface pass [GlassDefaults.onColor] as [style] and that surface's content colour
 * as [contentColor].
 */
@Composable
fun GlassButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: ImageVector? = null,
    prominent: Boolean = false,
    destructive: Boolean = false,
    enabled: Boolean = true,
    loading: Boolean = false,
    style: GlassStyle? = null,
    contentColor: Color = Color.Unspecified,
) {
    val colors = Ts.colors
    val interactionSource = remember { MutableInteractionSource() }
    val press = rememberGlassPressState()
    val style = when {
        !enabled -> GlassDefaults.disabled()
        style != null -> style
        prominent && destructive -> GlassDefaults.prominent(colors.negative)
        prominent -> GlassDefaults.prominent()
        else -> GlassDefaults.regular()
    }
    val contentColor = when {
        !enabled -> colors.textSecondary
        contentColor.isSpecified -> contentColor
        prominent -> colors.onAccent
        destructive -> colors.negative
        else -> colors.textPrimary
    }
    Row(
        modifier = modifier
            .heightIn(min = 52.dp)
            .glassPress(press, swell = 4.dp, reducedMotion = Ts.reducedMotion || !enabled)
            .liquidGlass(CapsuleShape, style, if (enabled) press else null)
            .clip(CapsuleShape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                enabled = enabled && !loading,
                role = Role.Button,
                onClick = onClick,
            )
            .semantics { if (loading) stateDescription = "Loading" }
            .padding(horizontal = Spacing.xl, vertical = Spacing.md),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (loading) {
            CircularProgressIndicator(
                modifier = Modifier.size(20.dp),
                color = contentColor,
                strokeWidth = 2.dp,
                trackColor = Color.Transparent,
            )
        } else if (icon != null) {
            Icon(
                imageVector = icon,
                contentDescription = null,
                tint = contentColor,
                modifier = Modifier.size(20.dp),
            )
        }
        // Two lines so labels still fit at large font scales instead of being cut off.
        Text(
            text = text,
            style = if (enabled) Ts.type.headline.withHalo(contentColor) else Ts.type.headline,
            color = contentColor,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            textAlign = TextAlign.Center,
        )
    }
}

/** 56dp accent glass FAB; becomes a capsule with a label when [text] is given. */
@Composable
fun GlassFab(
    icon: ImageVector,
    contentDescription: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    text: String? = null,
) {
    val colors = Ts.colors
    val interactionSource = remember { MutableInteractionSource() }
    val press = rememberGlassPressState()
    val style = GlassDefaults.fab()
    val shape = if (text == null) CircleShape else CapsuleShape
    val sizeModifier = if (text == null) Modifier.size(56.dp) else Modifier.heightIn(min = 56.dp)
    Row(
        modifier = modifier
            .then(sizeModifier)
            .glassPress(press, swell = 6.dp, reducedMotion = Ts.reducedMotion)
            .liquidGlass(shape, style, press)
            .clip(shape)
            .clickable(
                interactionSource = interactionSource,
                indication = null,
                role = Role.Button,
                onClick = onClick,
            )
            .padding(
                start = if (text == null) 0.dp else Spacing.lg,
                end = if (text == null) 0.dp else Spacing.xl,
            ),
        horizontalArrangement = Arrangement.spacedBy(Spacing.sm, Alignment.CenterHorizontally),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            // With a visible label the label is read instead, so the icon stays silent.
            contentDescription = if (text == null) contentDescription else null,
            tint = colors.onAccent,
            modifier = Modifier.size(24.dp),
        )
        if (text != null) {
            Text(
                text = text,
                style = Ts.type.headline,
                color = colors.onAccent,
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Tab bar
// ---------------------------------------------------------------------------------------------

data class GlassTabItem(
    val route: String,
    val label: String,
    val icon: ImageVector,
    val selectedIcon: ImageVector = icon,
)

/**
 * The tab bar's selection droplet: its position in tabs (0 = first), how far it is swollen
 * ([pressProgress], 0 at rest) and its speed. It springs to the selected tab and keeps its place
 * while the selection is -1 (a pushed detail screen). Hoist it above the NavHost so the droplet
 * keeps moving while the pages change.
 */
@Stable
class GlassTabIndicator internal constructor(initial: Float) {
    private val positionState = mutableFloatStateOf(initial)
    private val velocityState = mutableFloatStateOf(0f)
    internal val press = Animatable(0f)

    val value: Float get() = positionState.floatValue
    val pressProgress: Float get() = press.value

    /** Tabs per second. */
    val velocity: Float get() = velocityState.floatValue

    internal fun set(value: Float, velocity: Float) {
        positionState.floatValue = value
        velocityState.floatValue = velocity
    }
}

@Composable
fun rememberGlassTabIndicator(selectedIndex: Int): GlassTabIndicator {
    val reducedMotion = Ts.reducedMotion
    val state = remember { GlassTabIndicator(selectedIndex.coerceAtLeast(0).toFloat()) }
    LaunchedEffect(selectedIndex, reducedMotion) {
        if (selectedIndex < 0) return@LaunchedEffect
        val target = selectedIndex.toFloat()
        if (reducedMotion) {
            state.press.snapTo(0f)
            state.set(target, 0f)
            return@LaunchedEffect
        }
        if (state.value == target) {
            state.set(target, 0f)
            if (state.press.value != 0f) state.press.animateTo(0f, DropletReleaseSpring)
            return@LaunchedEffect
        }
        // Swell into a clear lens, travel, and settle back into the quiet pill just before landing.
        // The travel ignores stalled frames (the new page composing), so it is always visible.
        coroutineScope {
            launch { state.press.animateTo(1f, DropletPressSpring) }
            var released = false
            animateStallTolerant(state.value, target, state.velocity, dropletMoveSpring()) { value, velocity ->
                state.set(value, velocity)
                if (!released && abs(value - target) < DROPLET_RELEASE_DISTANCE) {
                    released = true
                    launch { state.press.animateTo(0f, DropletReleaseSpring) }
                }
            }
            if (!released) state.press.animateTo(0f, DropletReleaseSpring)
        }
    }
    return state
}

private const val DROPLET_RELEASE_DISTANCE = 0.08f
private const val DROPLET_SCALE = 1.3f
private const val DROPLET_MAGNIFY = 0.12f
private val TabBarGrow = 12.dp

/**
 * Floating liquid glass capsule tab bar. The selection is a quiet pill at rest; when the
 * selection changes it swells into a clear glass droplet that refracts the page, magnifies the
 * icons under it (drawn in the accent colour), stretches in the direction it moves and settles on
 * the new tab. Pass [indicator] from [rememberGlassTabIndicator] when the bar is recreated per page.
 */
@Composable
fun GlassTabBar(
    items: List<GlassTabItem>,
    selectedRoute: String?,
    onSelect: (String) -> Unit,
    modifier: Modifier = Modifier,
    indicator: GlassTabIndicator? = null,
) {
    val density = LocalDensity.current
    val selectedIndex = items.indexOfFirst { it.route == selectedRoute }
    val count = max(items.size, 1)
    val state = indicator ?: rememberGlassTabIndicator(selectedIndex)
    var trackWidthPx by remember { mutableIntStateOf(0) }
    val growPx = with(density) { TabBarGrow.toPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .navigationBarsPadding()
            .padding(start = Spacing.xl, end = Spacing.xl, bottom = Spacing.sm),
    ) {
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .height(Spacing.giant)
                .graphicsLayer {
                    // The bar swells a little while the droplet moves.
                    val p = state.pressProgress.coerceIn(0f, 1f)
                    if (size.width > 0f && p > 0f) {
                        val s = 1f + growPx / size.width * p
                        scaleX = s
                        scaleY = s
                    }
                },
        ) {
            Box(
                modifier = Modifier
                    .matchParentSize()
                    .liquidGlass(CapsuleShape, GlassDefaults.tabBar()),
            )
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .padding(Spacing.xs)
                    .onSizeChanged { trackWidthPx = it.width },
            ) {
                if (selectedIndex >= 0 && trackWidthPx > 0) {
                    TabDropletRest(state = state, itemWidthPx = trackWidthPx / count.toFloat())
                }
                val itemWidthPx = if (trackWidthPx > 0) trackWidthPx / count.toFloat() else 0f
                Row(
                    modifier = Modifier
                        .fillMaxSize()
                        .hideUnderDroplet(state, itemWidthPx)
                        .selectableGroup(),
                ) {
                    items.forEachIndexed { index, item ->
                        TabBarItem(
                            item = item,
                            selected = index == selectedIndex,
                            onClick = { onSelect(item.route) },
                            modifier = Modifier
                                .weight(1f)
                                .fillMaxHeight(),
                        )
                    }
                }
                // The moving droplet is drawn above the row: it covers the row with refracted page
                // content and a magnified accent copy of the icons beneath it.
                if (selectedIndex >= 0 && trackWidthPx > 0) {
                    TabDropletGlass(
                        state = state,
                        items = items,
                        itemWidthPx = trackWidthPx / count.toFloat(),
                        trackWidthPx = trackWidthPx,
                    )
                }
            }
        }
    }
}

/** The droplet's scale (swell, plus squash and stretch along the direction of travel). */
private fun dropletScale(state: GlassTabIndicator): Pair<Float, Float> {
    val p = state.pressProgress.coerceAtLeast(0f)
    val s = 1f + (DROPLET_SCALE - 1f) * p
    val (sx, sy) = dropletStretch(state.velocity)
    val q = p.coerceAtMost(1f)
    return s * (1f + (sx - 1f) * q) to s * (1f + (sy - 1f) * q)
}

/** The droplet's transform: placed over its tab, scaled about its centre. */
private fun Modifier.dropletTransform(state: GlassTabIndicator, itemWidthPx: Float): Modifier = this
    .offset { IntOffset((state.value * itemWidthPx).roundToInt(), 0) }
    .graphicsLayer {
        val (sx, sy) = dropletScale(state)
        scaleX = sx
        scaleY = sy
    }

/** Above this press progress the droplet is opaque and the tab row under it is hidden. */
private const val DROPLET_OPAQUE_AT = 0.4f

/**
 * Hides the tab row where the moving droplet covers it, so only the droplet's accent copy shows
 * there (no doubled labels). The droplet is a capsule over the item slot, scaled about its centre.
 */
private fun Modifier.hideUnderDroplet(state: GlassTabIndicator, itemWidthPx: Float): Modifier {
    val path = Path()
    return drawWithContent {
        val p = state.pressProgress
        if (p < DROPLET_OPAQUE_AT || itemWidthPx <= 0f) {
            drawContent()
            return@drawWithContent
        }
        val (sx, sy) = dropletScale(state)
        val cx = state.value * itemWidthPx + itemWidthPx / 2f
        val cy = size.height / 2f
        val w = itemWidthPx * sx
        val h = size.height * sy
        val r = min(w, h) / 2f
        path.reset()
        path.addRoundRect(RoundRect(cx - w / 2f, cy - h / 2f, cx + w / 2f, cy + h / 2f, CornerRadius(r, r)))
        clipPath(path, clipOp = ClipOp.Difference) { this@drawWithContent.drawContent() }
    }
}

/** The selection at rest: a quiet pill under the selected tab. Fades out while the droplet moves. */
@Composable
private fun TabDropletRest(state: GlassTabIndicator, itemWidthPx: Float) {
    val colors = Ts.colors
    val density = LocalDensity.current
    val fill = if (colors.isDark) Color.White.copy(alpha = 0.12f) else Color.Black.copy(alpha = 0.06f)
    Box(
        modifier = Modifier
            .dropletTransform(state, itemWidthPx)
            .width(with(density) { itemWidthPx.toDp() })
            .fillMaxHeight()
            .graphicsLayer { alpha = (1f - state.pressProgress * 2.5f).coerceIn(0f, 1f) }
            .background(fill, CapsuleShape),
    )
}

/**
 * The droplet while it moves: clear glass over the page (nothing drawn at rest since its alpha is
 * 0) with an accent copy of the tab row under it. The copy lines up exactly with the hidden row
 * beneath and each item is magnified a little about its own centre, like a lens over it.
 */
@Composable
private fun TabDropletGlass(
    state: GlassTabIndicator,
    items: List<GlassTabItem>,
    itemWidthPx: Float,
    trackWidthPx: Int,
) {
    val colors = Ts.colors
    val density = LocalDensity.current
    // The droplet only exists for about half a second per switch, so it refracts on the Lens
    // tier too (it is a third of the bar's width).
    val backdrop = if (GlassQuality.tier != GlassTier.Frosted) LocalBackdrop.current else null
    Box(
        modifier = Modifier
            .dropletTransform(state, itemWidthPx)
            .width(with(density) { itemWidthPx.toDp() })
            .fillMaxHeight()
            .graphicsLayer {
                alpha = (state.pressProgress / DROPLET_OPAQUE_AT).coerceIn(0f, 1f)
                compositingStrategy = CompositingStrategy.ModulateAlpha
            }
            .liquidGlass(CapsuleShape, GlassDefaults.droplet(), backdrop)
            .clip(CapsuleShape)
            .clearAndSetSemantics { },
    ) {
        Row(
            modifier = Modifier
                .wrapContentWidth(Alignment.Start, unbounded = true)
                .width(with(density) { trackWidthPx.toDp() })
                .fillMaxHeight()
                .offset { IntOffset(-(state.value * itemWidthPx).roundToInt(), 0) }
                .graphicsLayer {
                    // Undo the droplet's own scale about its centre, so the copy is registered
                    // with the row underneath.
                    val (sx, sy) = dropletScale(state)
                    scaleX = 1f / sx
                    scaleY = 1f / sy
                    val pivot = state.value * itemWidthPx + itemWidthPx / 2f
                    transformOrigin = TransformOrigin(if (size.width > 0f) pivot / size.width else 0.5f, 0.5f)
                },
        ) {
            items.forEach { item ->
                TabItemContent(
                    item = item,
                    selected = true,
                    color = colors.accent,
                    modifier = Modifier
                        .weight(1f)
                        .fillMaxHeight()
                        .graphicsLayer {
                            // Lens magnification, about the item's own centre; 1 when the copy
                            // first fully covers the row, so nothing jumps.
                            val m = ((state.pressProgress - DROPLET_OPAQUE_AT) / (1f - DROPLET_OPAQUE_AT)).coerceIn(0f, 1.2f)
                            val z = 1f + DROPLET_MAGNIFY * m
                            scaleX = z
                            scaleY = z
                        },
                )
            }
        }
    }
}

@Composable
private fun TabBarItem(
    item: GlassTabItem,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val interactionSource = remember { MutableInteractionSource() }
    val contentColor by animateColorAsState(
        targetValue = if (selected) colors.accent else colors.textPrimary,
        animationSpec = Motion.fade(),
        label = "tabContent",
    )
    TabItemContent(
        item = item,
        selected = selected,
        color = contentColor,
        modifier = modifier
            .clip(CapsuleShape)
            .selectable(
                selected = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Tab,
                onClick = onClick,
            )
            .pressScale(interactionSource, pressedScale = 1.08f),
    )
}

@Composable
private fun TabItemContent(
    item: GlassTabItem,
    selected: Boolean,
    color: Color,
    modifier: Modifier = Modifier,
) {
    Column(
        modifier = modifier,
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Icon(
            imageVector = if (selected) item.selectedIcon else item.icon,
            contentDescription = null,
            tint = color,
            modifier = Modifier.size(24.dp),
        )
        Text(
            text = item.label,
            style = Ts.type.footnote.onGlass(Ts.colors),
            color = color,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

// ---------------------------------------------------------------------------------------------
// Segmented control and chips
// ---------------------------------------------------------------------------------------------

/**
 * Glass track with a sliding thumb; each segment is a Role.Tab target at least 48dp tall. Labels
 * wrap to two lines at large font scales and the track grows with them.
 */
@Composable
fun GlassSegmentedControl(
    options: List<String>,
    selectedIndex: Int,
    onSelect: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val colors = Ts.colors
    val reducedMotion = Ts.reducedMotion
    val density = LocalDensity.current
    val count = max(options.size, 1)
    val hasSelection = selectedIndex in options.indices
    var trackWidthPx by remember { mutableIntStateOf(0) }
    var lastTrackWidth by remember { mutableIntStateOf(0) }
    var thumbReady by remember { mutableStateOf(false) }
    var thumbX by remember { mutableFloatStateOf(0f) }
    var thumbVelocity by remember { mutableFloatStateOf(0f) }
    val thumbPress = remember { Animatable(0f) }

    LaunchedEffect(selectedIndex, trackWidthPx, count) {
        if (trackWidthPx <= 0 || !hasSelection) return@LaunchedEffect
        val segment = trackWidthPx / count.toFloat()
        val target = selectedIndex * segment
        val snapInstead = !thumbReady || lastTrackWidth != trackWidthPx || reducedMotion
        lastTrackWidth = trackWidthPx
        if (snapInstead) {
            thumbX = target
            thumbVelocity = 0f
            thumbPress.snapTo(0f)
            thumbReady = true
        } else if (thumbX != target) {
            // Droplet: swell, travel with a squash and stretch, settle just before landing.
            coroutineScope {
                launch { thumbPress.animateTo(1f, DropletPressSpring) }
                var released = false
                animateStallTolerant(thumbX, target, thumbVelocity, dropletMoveSpring()) { value, velocity ->
                    thumbX = value
                    thumbVelocity = velocity
                    if (!released && abs(value - target) < segment * DROPLET_RELEASE_DISTANCE) {
                        released = true
                        launch { thumbPress.animateTo(0f, DropletReleaseSpring) }
                    }
                }
                if (!released) thumbPress.animateTo(0f, DropletReleaseSpring)
            }
        }
    }

    val trackFill = Color(0xFF767680).copy(alpha = if (colors.isDark) 0.24f else 0.12f)
    val trackStyle = GlassDefaults.regular().copy(
        fallbackFill = trackFill,
        surface = trackFill,
        specular = Specular(alpha = if (colors.isDark) 0.30f else 0.35f),
        shadow = GlassShadow.None,
    )
    val thumbColor = if (colors.isDark) Color(0xFF636366) else Color.White
    val thumbStyle = GlassDefaults.regular().copy(
        fallbackFill = thumbColor,
        surface = thumbColor.copy(alpha = 0.5f),
        specular = Specular(alpha = if (colors.isDark) 0.40f else 0.50f),
        shadow = if (colors.isDark) GlassShadow.None else GlassShadow(elevation = 4.dp, spotAlpha = 0.35f, ambientAlpha = 0.15f),
    )

    // Heights follow the tallest label (one line: 48dp control, 40dp track, 32dp thumb).
    Box(
        modifier = modifier
            .fillMaxWidth()
            .heightIn(min = MinTouchTarget)
            .selectableGroup(),
        contentAlignment = Alignment.Center,
    ) {
        Box(
            modifier = Modifier
                .matchParentSize()
                .padding(vertical = Spacing.xs)
                .liquidGlass(CapsuleShape, trackStyle),
        )
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = Spacing.xs)
                .onSizeChanged { trackWidthPx = it.width },
        ) {
            if (thumbReady && hasSelection && trackWidthPx > 0) {
                val segmentWidth = with(density) { (trackWidthPx / count.toFloat()).toDp() }
                Box(
                    modifier = Modifier
                        .matchParentSize()
                        .padding(vertical = Spacing.sm),
                ) {
                    Box(
                        modifier = Modifier
                            .offset { IntOffset(thumbX.roundToInt(), 0) }
                            .width(segmentWidth)
                            .fillMaxHeight()
                            .graphicsLayer {
                                val p = thumbPress.value.coerceAtLeast(0f)
                                val s = 1f + 0.15f * p
                                val segmentPx = trackWidthPx / count.toFloat()
                                val (sx, sy) = dropletStretch(if (segmentPx > 0f) thumbVelocity / segmentPx else 0f)
                                val q = p.coerceAtMost(1f)
                                scaleX = s * (1f + (sx - 1f) * q)
                                scaleY = s * (1f + (sy - 1f) * q)
                            }
                            .liquidGlass(CapsuleShape, thumbStyle),
                    )
                }
            }
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(IntrinsicSize.Min),
            ) {
                options.forEachIndexed { index, label ->
                    val selected = index == selectedIndex
                    Box(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight()
                            .heightIn(min = MinTouchTarget)
                            .selectable(
                                selected = selected,
                                interactionSource = remember { MutableInteractionSource() },
                                indication = null,
                                role = Role.Tab,
                                onClick = { onSelect(index) },
                            ),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = label,
                            style = Ts.type.callout,
                            color = if (selected) colors.textPrimary else colors.textSecondary,
                            maxLines = 2,
                            overflow = TextOverflow.Ellipsis,
                            textAlign = TextAlign.Center,
                            modifier = Modifier.padding(horizontal = Spacing.sm, vertical = Spacing.sm),
                        )
                    }
                }
            }
        }
    }
}

/** Capsule filter chip: 40dp visual, 48dp touch target. Selected = accent glass. */
@Composable
fun GlassChip(
    text: String,
    selected: Boolean,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    leadingIcon: ImageVector? = null,
) {
    val colors = Ts.colors
    val interactionSource = remember { MutableInteractionSource() }
    val press = rememberGlassPressState()
    val base = GlassDefaults.chip(selected)
    val fallback by animateColorAsState(
        targetValue = base.fallbackFill,
        animationSpec = Motion.fade(),
        label = "chipFallback",
    )
    val contentColor by animateColorAsState(
        targetValue = if (selected) colors.onAccent else colors.textPrimary,
        animationSpec = Motion.fade(),
        label = "chipContent",
    )
    val style = base.copy(fallbackFill = fallback)
    Box(
        modifier = modifier
            .heightIn(min = MinTouchTarget)
            .toggleable(
                value = selected,
                interactionSource = interactionSource,
                indication = null,
                role = Role.Checkbox,
                onValueChange = { onClick() },
            ),
        contentAlignment = Alignment.Center,
    ) {
        Row(
            modifier = Modifier
                .height(40.dp)
                .glassPress(press, swell = 3.dp, reducedMotion = Ts.reducedMotion)
                .liquidGlass(CapsuleShape, style, press)
                .padding(horizontal = Spacing.lg),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(Spacing.sm),
        ) {
            if (leadingIcon != null) {
                Icon(
                    imageVector = leadingIcon,
                    contentDescription = null,
                    tint = contentColor,
                    modifier = Modifier.size(18.dp),
                )
            }
            Text(
                text = text,
                style = Ts.type.callout,
                color = contentColor,
                maxLines = 1,
            )
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Sheet and dialog (in-window so they can refract this window's content)
// ---------------------------------------------------------------------------------------------

/** Floating sheet: inset from the screen edges, fully rounded (iOS 26 partial detent). */
private val SheetShape = RoundedCornerShape(36.dp)
private val SheetInset = Spacing.sm

/** Sheets grow out of the tapped button from this scale. */
private const val SHEET_START_SCALE = 0.55f

/** Sheets and dialogs grow in with this spring. */
private val GrowSpring = spring<Float>(dampingRatio = 0.82f, stiffness = 380f)
private val GrowOffsetSpring = spring(dampingRatio = 0.82f, stiffness = 380f, visibilityThreshold = IntOffset.VisibilityThreshold)

/**
 * Back handling for sheets and dialogs. The back dispatcher asks the most recently added callback
 * first, and a BackHandler that only toggles `enabled` keeps the place it got when it was first
 * composed, so a screen's own BackHandler could win over an open sheet. Composing the handler only
 * while the overlay is visible registers it when the overlay opens, after the screen's handlers,
 * so the visible overlay always gets the back press first (a dialog opened over a sheet wins too).
 */
@Composable
private fun OverlayBackHandler(visible: Boolean, onBack: () -> Unit) {
    if (visible) BackHandler(onBack = onBack)
}

/**
 * In-window bottom sheet (not a Dialog window: a separate window cannot refract this one).
 *
 * Call it LAST in the screen's root Box so it draws on top, ideally via
 * `GlassScaffold(overlay = { GlassSheet(...) })` which gives it LocalBackdrop for refraction.
 * It floats 8dp in from the sides and bottom. Scrim fades (300ms); the sheet grows out of the
 * button that opened it (the scaffold remembers the last touch) with a soft spring, glass first
 * and its content just after, and shrinks back into it on close (fade only with reduced motion).
 * Drag the handle down or press back to dismiss. Content scrolls, capped at 90% of the height.
 */
@Composable
fun GlassSheet(
    visible: Boolean,
    onDismissRequest: () -> Unit,
    modifier: Modifier = Modifier,
    title: String? = null,
    content: @Composable ColumnScope.() -> Unit,
) {
    val colors = Ts.colors
    val reducedMotion = Ts.reducedMotion
    val density = LocalDensity.current
    val dismissThresholdPx = with(density) { 120.dp.toPx() }
    var dragOffset by remember { mutableFloatStateOf(0f) }

    LaunchedEffect(visible) {
        if (visible) dragOffset = 0f
    }
    OverlayBackHandler(visible = visible, onBack = onDismissRequest)

    BoxWithConstraints(modifier = Modifier.fillMaxSize()) {
        val maxSheetHeight = maxHeight * 0.9f

        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = Motion.fade()),
            exit = fadeOut(animationSpec = Motion.fade()),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = "Close",
                        onClick = onDismissRequest,
                    ),
            )
        }

        val tapTracker = LocalGlassTapTracker.current
        // Captured when the sheet opens: the touch that opened it (read only while drawing).
        val growFrom = remember { arrayOf(Offset.Unspecified) }
        remember(visible) {
            if (visible) growFrom[0] = tapTracker?.lastDownInRoot ?: Offset.Unspecified
            visible
        }
        AnimatedVisibility(
            visible = visible,
            modifier = Modifier.align(Alignment.BottomCenter),
            enter = EnterTransition.None,
            exit = ExitTransition.None,
        ) {
            val progress by transition.animateFloat(
                transitionSpec = {
                    when {
                        reducedMotion -> tween(Motion.FADE_MS)
                        targetState == EnterExitState.Visible -> GrowSpring
                        else -> tween(Motion.MIN_MS)
                    }
                },
                label = "sheetGrow",
            ) { if (it == EnterExitState.Visible) 1f else 0f }
            var bounds by remember { mutableStateOf(Rect.Zero) }
            val dragState = rememberDraggableState { delta ->
                dragOffset = (dragOffset + delta).coerceAtLeast(0f)
            }
            Column(
                modifier = modifier
                    .navigationBarsPadding()
                    .imePadding()
                    .padding(start = SheetInset, end = SheetInset, bottom = SheetInset)
                    .widthIn(max = 640.dp)
                    .fillMaxWidth()
                    .heightIn(max = maxSheetHeight)
                    .onGloballyPositioned { bounds = it.boundsInRoot() }
                    .offset { IntOffset(0, dragOffset.roundToInt()) }
                    .graphicsLayer {
                        val p = progress
                        alpha = (p / 0.45f).coerceIn(0f, 1f)
                        if (!reducedMotion) {
                            val sc = SHEET_START_SCALE + (1f - SHEET_START_SCALE) * p
                            scaleX = sc
                            scaleY = sc
                            transformOrigin = growOrigin(growFrom[0], bounds)
                        }
                    }
                    .liquidGlass(SheetShape, GlassDefaults.sheet())
                    // Swallow taps so they never fall through to the scrim.
                    .pointerInput(Unit) { detectTapGestures { } }
                    .semantics { paneTitle = title ?: "Sheet" },
            ) {
                // The glass appears first; its content follows, so labels never show without it.
                val contentAlpha = Modifier.graphicsLayer { alpha = ((progress - 0.35f) / 0.5f).coerceIn(0f, 1f) }
                Column(
                    modifier = Modifier
                        .fillMaxWidth()
                        .then(contentAlpha)
                        .draggable(
                            state = dragState,
                            orientation = Orientation.Vertical,
                            onDragStopped = { velocity ->
                                if (dragOffset > dismissThresholdPx || velocity > 1800f) {
                                    onDismissRequest()
                                } else if (reducedMotion) {
                                    dragOffset = 0f
                                } else {
                                    animate(
                                        initialValue = dragOffset,
                                        targetValue = 0f,
                                        animationSpec = Motion.move(),
                                    ) { value, _ -> dragOffset = value }
                                }
                            },
                        ),
                ) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(vertical = Spacing.md),
                        contentAlignment = Alignment.Center,
                    ) {
                        Box(
                            modifier = Modifier
                                .size(width = 36.dp, height = 4.dp)
                                .clip(CapsuleShape)
                                .background(colors.textTertiary.copy(alpha = 0.6f)),
                        )
                    }
                    if (title != null) {
                        Text(
                            text = title,
                            style = Ts.type.title3,
                            color = colors.textPrimary,
                            modifier = Modifier
                                .fillMaxWidth()
                                .padding(horizontal = Spacing.xl)
                                .semantics { heading() },
                        )
                    }
                }
                // Controls inside the sheet must not refract the content behind the sheet.
                CompositionLocalProvider(LocalBackdrop provides null, LocalOnGlass provides true) {
                    Column(
                        modifier = Modifier
                            .fillMaxWidth()
                            .weight(1f, fill = false)
                            .then(contentAlpha)
                            .verticalScroll(rememberScrollState())
                            .padding(
                                start = Spacing.xl,
                                end = Spacing.xl,
                                top = Spacing.md,
                                bottom = Spacing.xl,
                            ),
                        content = content,
                    )
                }
            }
        }
    }
}

/**
 * Transform origin that makes a sheet with [bounds] (root pixels) grow from [from], the touch that
 * opened it. Kept near the sheet so a far-away button does not fling it across the screen.
 */
private fun growOrigin(from: Offset, bounds: Rect): TransformOrigin {
    if (!from.isSpecified || bounds.width <= 0f || bounds.height <= 0f) return TransformOrigin(0.5f, 1f)
    val x = ((from.x - bounds.left) / bounds.width).coerceIn(0f, 1f)
    val y = ((from.y - bounds.top) / bounds.height).coerceIn(-0.5f, 1f)
    return TransformOrigin(x, y)
}

/** In-window centred glass alert with scrim, back handling and two buttons. */
@Composable
fun GlassDialog(
    visible: Boolean,
    title: String,
    message: String,
    confirmText: String,
    onConfirm: () -> Unit,
    onDismiss: () -> Unit,
    dismissText: String = "Cancel",
    destructive: Boolean = false,
) {
    val colors = Ts.colors
    val reducedMotion = Ts.reducedMotion
    OverlayBackHandler(visible = visible, onBack = onDismiss)

    Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        AnimatedVisibility(
            visible = visible,
            enter = fadeIn(animationSpec = Motion.fade()),
            exit = fadeOut(animationSpec = Motion.fade()),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxSize()
                    .background(colors.scrim)
                    .clickable(
                        interactionSource = remember { MutableInteractionSource() },
                        indication = null,
                        onClickLabel = dismissText,
                        onClick = onDismiss,
                    ),
            )
        }
        AnimatedVisibility(
            visible = visible,
            enter = if (reducedMotion) {
                fadeIn(animationSpec = Motion.fade())
            } else {
                fadeIn(animationSpec = Motion.fade()) +
                    scaleIn(animationSpec = GrowSpring, initialScale = 0.86f)
            },
            exit = if (reducedMotion) {
                fadeOut(animationSpec = Motion.fade())
            } else {
                fadeOut(animationSpec = tween(Motion.MIN_MS)) +
                    scaleOut(animationSpec = tween(Motion.MIN_MS), targetScale = 0.94f)
            },
        ) {
            Column(
                modifier = Modifier
                    .padding(horizontal = Spacing.xxl)
                    .widthIn(max = 400.dp)
                    .fillMaxWidth()
                    .liquidGlass(RoundedCornerShape(32.dp), GlassDefaults.dialog())
                    .pointerInput(Unit) { detectTapGestures { } }
                    .semantics { paneTitle = title }
                    .padding(Spacing.xl),
                verticalArrangement = Arrangement.spacedBy(Spacing.md),
            ) {
                Text(
                    text = title,
                    style = Ts.type.title3,
                    color = colors.textPrimary,
                    modifier = Modifier.semantics { heading() },
                )
                Text(
                    text = message,
                    style = Ts.type.body,
                    color = colors.textSecondary,
                )
                Spacer(modifier = Modifier.height(Spacing.sm))
                CompositionLocalProvider(LocalBackdrop provides null, LocalOnGlass provides true) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(Spacing.md),
                    ) {
                        GlassButton(
                            text = dismissText,
                            onClick = onDismiss,
                            modifier = Modifier.weight(1f),
                        )
                        GlassButton(
                            text = confirmText,
                            onClick = onConfirm,
                            modifier = Modifier.weight(1f),
                            prominent = true,
                            destructive = destructive,
                        )
                    }
                }
            }
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Snackbar
// ---------------------------------------------------------------------------------------------

/** Glass capsule snackbar host. GlassScaffold shows it above the bottom bar automatically. */
@Composable
fun GlassSnackbarHost(
    hostState: SnackbarHostState,
    modifier: Modifier = Modifier,
) {
    SnackbarHost(hostState = hostState, modifier = modifier) { data ->
        GlassSnackbar(data)
    }
}

@Composable
private fun GlassSnackbar(data: SnackbarData) {
    val colors = Ts.colors
    val visuals = data.visuals
    Row(
        modifier = Modifier
            .padding(horizontal = Spacing.lg)
            .widthIn(max = 560.dp)
            .fillMaxWidth()
            .heightIn(min = 52.dp)
            .liquidGlass(CapsuleShape, GlassDefaults.snackbar())
            .padding(start = Spacing.xl, end = Spacing.xs),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(Spacing.xs),
    ) {
        Text(
            text = visuals.message,
            style = Ts.type.callout.onGlass(colors),
            color = colors.textPrimary,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier
                .weight(1f)
                .padding(vertical = Spacing.md),
        )
        val actionLabel = visuals.actionLabel
        if (actionLabel != null) {
            Box(
                modifier = Modifier
                    .heightIn(min = MinTouchTarget)
                    .clip(CapsuleShape)
                    .clickable(role = Role.Button) { data.performAction() }
                    .padding(horizontal = Spacing.md),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = actionLabel,
                    style = Ts.type.headline,
                    color = colors.accent,
                    maxLines = 1,
                )
            }
        }
        if (visuals.withDismissAction) {
            Box(
                modifier = Modifier
                    .size(MinTouchTarget)
                    .clip(CircleShape)
                    .clickable(role = Role.Button) { data.dismiss() },
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = Icons.Rounded.Close,
                    contentDescription = "Dismiss",
                    tint = colors.textSecondary,
                    modifier = Modifier.size(20.dp),
                )
            }
        }
    }
}

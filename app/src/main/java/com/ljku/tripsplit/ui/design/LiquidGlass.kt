/*
 * Portions adapted from Backdrop (https://github.com/Kyant0/AndroidLiquidGlass), Copyright 2025 Kyant,
 * Apache License 2.0. Modified for TripSplit: one RenderEffect per element (blur + a single lens
 * shader that also does vibrancy, colour controls and inner shade), downsampled backdrops, quality
 * tiers, a stroke-band specular in its own layer, and hardware shadows instead of blurred layers.
 *
 * LIQUID GLASS: READ THIS BEFORE USING IT ON A SCREEN
 *
 * Layering rule (same as iOS 26):
 *  - Glass is ONLY for the navigation / controls layer that floats above content: top bars,
 *    the tab bar, FABs, buttons, chips, segmented controls, sheets, dialogs, snackbars and small
 *    floating badges over colourful hero cards.
 *  - Content (lists, cards, forms) uses calm solid surfaces: SurfaceCard, ListGroup, ListRow.
 *    Never put glass on glass on glass, and never make whole cards out of glass.
 *
 * How the effect works:
 *  - GlassScaffold records its scrolling content into a GraphicsLayer (Modifier.backdropSource)
 *    and provides it as LocalBackdrop to the bars, FAB, snackbar and overlay slot.
 *  - Modifier.liquidGlass draws that layer again inside the element, offset to the element's
 *    position and DOWNSAMPLED (GlassStyle.backdropScale), through ONE RenderEffect: an optional
 *    light blur, then an AGSL lens (thick convex rim, slight centre magnification, colour
 *    dispersion, vibrancy, contrast / brightness, inner shade) on API 33+, or a colour matrix on
 *    API 31/32. The glass is clear: there is no tint fill, only an optional faint surface.
 *  - On top, in its own small layer, a specular rim (crisp line + inner glow) that is brightest
 *    on the edge facing the light ([GlassLight], follows the phone's tilt) and fainter opposite,
 *    plus the press glow. Gyro and finger updates only re-record that layer.
 *  - A wide, faint hardware shadow lifts the glass above the content.
 *  - Nothing opaque is ever drawn between the content and the glass: no scrims or header strips
 *    in the backdrop, so the glass always refracts the real content.
 *  - Screens MUST use GlassScaffold so the bars refract the content scrolling under them. Lists
 *    should use the PaddingValues it passes so they start below the top bar but scroll beneath it.
 *  - Inside the scaffold content LocalBackdrop is null on purpose (a layer cannot refract itself),
 *    so glass controls placed in content (chips, segmented controls, buttons in forms) draw the
 *    fallback look: a translucent light lift (what they sit on shows through) with the same rim,
 *    far-side shade and shadow. On a coloured surface use GlassDefaults.onColor().
 *  - Sheets and dialogs refract only when placed in GlassScaffold(overlay = { ... }).
 *  - Below API 31, or without a backdrop, glass is the fallback fill + rim + shadow.
 */
package com.ljku.tripsplit.ui.design

import android.graphics.ColorMatrixColorFilter
import android.graphics.Shader
import android.os.Build
import androidx.annotation.RequiresApi
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.Stable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlendMode
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.GraphicsContext
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.ShaderBrush
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.isSpecified
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.LayoutCoordinates
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInRoot
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.GlobalPositionAwareModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.node.requireGraphicsContext
import androidx.compose.ui.platform.InspectorInfo
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.isSpecified
import kotlin.math.abs
import kotlin.math.ceil
import kotlin.math.max
import kotlin.math.min
import android.graphics.ColorMatrix as AndroidColorMatrix
import android.graphics.RenderEffect as AndroidRenderEffect

// ---------------------------------------------------------------------------------------------
// Backdrop capture
// ---------------------------------------------------------------------------------------------

/** A recorded copy of the content that glass elements refract. Create with [rememberBackdrop]. */
@Stable
class Backdrop internal constructor(val layer: GraphicsLayer) {
    internal var originInRoot by mutableStateOf(Offset.Zero)
}

@Composable
fun rememberBackdrop(): Backdrop {
    val layer = rememberGraphicsLayer()
    return remember(layer) { Backdrop(layer) }
}

/** The backdrop glass controls should refract, or null when there is nothing to refract. */
val LocalBackdrop = compositionLocalOf<Backdrop?> { null }

/**
 * Records this element's drawing into [backdrop] (and still draws it normally). Apply it to the
 * content layer only, never to an ancestor of a glass element that reads the same backdrop.
 */
fun Modifier.backdropSource(backdrop: Backdrop): Modifier = this
    .onGloballyPositioned { backdrop.originInRoot = it.positionInRoot() }
    .drawWithContent {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            backdrop.layer.record { this@drawWithContent.drawContent() }
            drawLayer(backdrop.layer)
        } else {
            // Nothing reads the layer below API 31, so skip the extra recording.
            drawContent()
        }
    }

// ---------------------------------------------------------------------------------------------
// Style
// ---------------------------------------------------------------------------------------------

/**
 * The light on the glass, drawn in its own layer over the content:
 *  - a bright pass (BlendMode.Plus): a crisp line just inside the edge plus a soft inner glow,
 *    brightest on the arc facing the light, fainter on the opposite arc;
 *  - a dark pass (normal blend): a thin darker edge and a soft inner shade on the side away from
 *    the light, so the shape still reads over white content where adding light shows nothing.
 */
@Immutable
data class Specular(
    val color: Color = Color.White,
    /** Strength of the lit arc. */
    val alpha: Float = 0.9f,
    /** Width of the crisp line just inside the edge. */
    val rimWidth: Dp = 1.dp,
    /** Width of the soft inner glow band; Unspecified = 20% of the short side, 7 to 12dp. */
    val glowWidth: Dp = Dp.Unspecified,
    /** Glow strength relative to the rim. */
    val glow: Float = 0.35f,
    /** Angular tightness of the glint (higher = shorter, brighter-looking arcs). */
    val falloff: Float = 3f,
    /** Opposite arc relative to the lit arc. */
    val backFactor: Float = 0.25f,
    /** Uniform rim, for big surfaces (sheets, dialogs). */
    val plain: Boolean = false,
    /** Black alpha of the thin far-side edge (normal blend). */
    val edgeAlpha: Float = 0.14f,
    /** Black alpha of the soft far-side inner shade band (normal blend). */
    val shade: Float = 0.10f,
    /** Press: even lift over the whole glass (Plus). */
    val pressLift: Float = 0.08f,
    /** Press: radial glow at the finger (Plus) and its radius as a multiple of the short side. */
    val pressGlow: Float = 0.15f,
    val pressGlowRadius: Float = 1.5f,
    /** Press: extra rim strength. */
    val pressRim: Float = 0.3f,
)

/**
 * Wide, faint hardware shadow. The alphas are the shadow colours' alpha, which Android further
 * multiplies by the theme's (small) shadow alpha, so they are larger than the visible result.
 */
@Immutable
data class GlassShadow(
    val elevation: Dp = 16.dp,
    val spotAlpha: Float = 0.5f,
    val ambientAlpha: Float = 0.3f,
) {
    companion object {
        val None = GlassShadow(elevation = 0.dp, spotAlpha = 0f, ambientAlpha = 0f)
    }
}

@Immutable
data class GlassStyle(
    /**
     * Fill used when nothing can be refracted (API < 31, or glass placed in content). It is
     * translucent, so whatever the control sits on (a hero colour, a card) still shows through.
     */
    val fallbackFill: Color,
    /** Blur before refraction (halved on the Lens tier). */
    val blurRadius: Dp = 0.dp,
    /** Width of the bent rim; clamped to half the short side. */
    val refractionHeight: Dp = 12.dp,
    /** How far inward the rim samples (how strongly it bends). */
    val refractionAmount: Dp = 24.dp,
    /** 0..1: bends the rim toward the centre as well (dome look). */
    val depthEffect: Float = 0f,
    /** Centre magnification, >= 1. */
    val magnify: Float = 1f,
    /** Colour dispersion at the rim (reduced on the Lens tier). */
    val chroma: Float = 0.08f,
    /** Vibrancy: colours behind the glass come out more vivid than outside it. */
    val saturation: Float = 1.7f,
    /** Colour controls in 0..1 colour space; < 1 contrast flattens what is behind (legibility). */
    val brightness: Float = 0f,
    val contrast: Float = 1f,
    /** Colour controls on the Lens tier, which has less blur. */
    val lensBrightness: Float = brightness,
    val lensContrast: Float = contrast,
    /** Faint layer over the refracted backdrop (never a dense tint). */
    val surface: Color = Color.Transparent,
    /** Recolours the backdrop's hue, API 29+ (kept for custom styles; presets use [tint]). */
    val hueTint: Color = Color.Unspecified,
    /**
     * Prominent glass: inside the lens the backdrop becomes [tint], lighter or darker with what is
     * behind (`tint * (tintBase + tintGain * (luma - 0.5))`), mixed in by [tintAmount].
     */
    val tint: Color = Color.Unspecified,
    val tintAmount: Float = 0f,
    val tintBase: Float = 0.9f,
    val tintGain: Float = 0.2f,
    val specular: Specular = Specular(),
    /** Darkening inside the rim on the side away from the light (lens shader). */
    val innerShade: Float = 0f,
    val shadow: GlassShadow = GlassShadow(),
    /** Resolution the backdrop is refracted at (1 = full). Fewer pixels is the main GPU saving. */
    val backdropScale: Float = 0.5f,
    val lensBackdropScale: Float = backdropScale,
)

/*
 * Parameters per component. Glass is clear: content behind it stays visible and comes out more
 * vivid (saturation 1.7+), legibility comes from a little blur, a light contrast reduction and
 * the label's halo, never from a dense tint. The light comes from the upper left: a bright glint
 * there, a darker edge and soft shade opposite. Values are light / dark.
 */
object GlassDefaults {
    private fun shadow(c: TsColors, elevation: Dp, light: Float = 0.45f, dark: Float = 0.9f) = GlassShadow(
        elevation = elevation,
        spotAlpha = if (c.isDark) dark else light,
        ambientAlpha = if (c.isDark) dark * 0.7f else light * 0.45f,
    )

    /**
     * Glass placed in content (no backdrop): a translucent light lift, so what it sits on shows
     * through. Light: white at 0.62. Dark: white 0.12 over a black 0.22 base, as one colour.
     */
    internal fun controlFallback(c: TsColors): Color =
        if (c.isDark) Color(0xFF626262).copy(alpha = 0.31f) else Color.White.copy(alpha = 0.62f)

    private fun spec(
        c: TsColors,
        light: Float = 0.9f,
        dark: Float = 0.95f,
        falloff: Float = 3f,
        back: Float = 0.25f,
    ) = Specular(
        alpha = if (c.isDark) dark else light,
        glow = if (c.isDark) 0.40f else 0.35f,
        falloff = falloff,
        backFactor = back,
        edgeAlpha = if (c.isDark) 0.22f else 0.14f,
        shade = if (c.isDark) 0.18f else 0.09f,
    )

    /** Standard capsule glass for buttons and small controls. */
    @Composable
    fun regular(): GlassStyle {
        val c = Ts.colors
        return GlassStyle(
            fallbackFill = controlFallback(c),
            magnify = 1.08f,
            depthEffect = 0.45f,
            blurRadius = 0.dp, // clear glass: content stays sharp, only the lens bends it
            refractionHeight = 10.dp,
            refractionAmount = 26.dp,
            chroma = 0.10f,
            saturation = 1.7f,
            brightness = if (c.isDark) 0f else 0.03f,
            contrast = 0.96f,
            surface = Color.White.copy(alpha = if (c.isDark) 0.05f else 0.08f),
            specular = spec(c),
            shadow = shadow(c, 14.dp),
            backdropScale = 1f,
        )
    }

    /**
     * Round icon buttons (back, menu, share): the clearest glass. The bending stays in a thin outer
     * band, so the middle shows what is behind almost undistorted, slightly magnified.
     */
    @Composable
    fun icon(): GlassStyle {
        val c = Ts.colors
        return GlassStyle(
            fallbackFill = controlFallback(c),
            blurRadius = 0.dp, // clear glass: content stays sharp, only the lens bends it
            refractionHeight = 7.dp,
            refractionAmount = 22.dp,
            depthEffect = 0.45f,
            magnify = 1.08f,
            chroma = 0.10f,
            saturation = 1.7f,
            surface = Color.White.copy(alpha = 0.05f),
            specular = spec(c).copy(rimWidth = 0.9.dp),
            shadow = shadow(c, 16.dp),
            backdropScale = 1f,
        )
    }

    /** Clearer glass for controls over colourful content (photos, hero cards). */
    @Composable
    fun clear(): GlassStyle = icon().copy(blurRadius = 0.dp, surface = Color.Transparent, saturation = 1.9f)

    /**
     * Glass that sits on a coloured surface in content (a hero card): a translucent white lift, so
     * the colour shows through. Pair it with that surface's own content colour for the label.
     */
    @Composable
    fun onColor(): GlassStyle = regular().copy(
        fallbackFill = Color.White.copy(alpha = 0.13f),
        specular = spec(Ts.colors).copy(edgeAlpha = 0.10f, shade = 0.08f),
        shadow = shadow(Ts.colors, 10.dp, light = 0.35f, dark = 0.5f),
    )

    /**
     * Accent glass for the primary action: the lens turns what is behind into the accent colour,
     * lighter or darker with it, so the colour stays vivid and the label keeps >= 4.5:1, while the
     * content still moves through it and bends at the rim.
     */
    @Composable
    fun prominent(color: Color = Ts.colors.accent): GlassStyle {
        val c = Ts.colors
        return GlassStyle(
            fallbackFill = color,
            magnify = 1.05f,
            depthEffect = 0.35f,
            blurRadius = 0.dp, // clear glass: content stays sharp, only the lens bends it
            refractionHeight = 12.dp,
            refractionAmount = 22.dp,
            chroma = 0.06f,
            saturation = 1.6f,
            contrast = 1f,
            tint = color,
            tintAmount = 0.92f,
            // Light: white label, so the body never gets lighter than the accent. Dark: dark label,
            // so it never gets darker.
            tintBase = if (c.isDark) 0.95f else 0.88f,
            tintGain = if (c.isDark) 0.20f else 0.25f,
            specular = spec(c, light = 0.95f, dark = 0.9f).copy(
                edgeAlpha = 0.18f,
                shade = 0.16f,
                // Keep the fill fixed on press: only a small glow at the finger and a brighter rim.
                pressLift = 0f,
                pressGlow = 0.06f,
                pressGlowRadius = 0.5f,
                pressRim = 0.4f,
            ),
            shadow = shadow(c, 14.dp, light = 0.55f),
            backdropScale = 1f,
        )
    }

    /** The floating action button: a domed accent lens. */
    @Composable
    fun fab(color: Color = Ts.colors.accent): GlassStyle = prominent(color).copy(
        refractionHeight = 14.dp,
        refractionAmount = 26.dp,
        depthEffect = 0.6f,
        magnify = 1.05f,
        chroma = 0.08f,
        shadow = shadow(Ts.colors, 20.dp, light = 0.6f),
    )

    /** Disabled buttons: calm grey glass; the dimmed label stays readable. */
    @Composable
    fun disabled(): GlassStyle {
        val c = Ts.colors
        val fill = if (c.isDark) Color(0xFF3A3A3C) else Color(0xFFE5E5EA)
        return regular().copy(
            fallbackFill = fill,
            blurRadius = 0.dp, // clear glass: content stays sharp, only the lens bends it
            saturation = 0.6f,
            contrast = 0.6f,
            lensContrast = 0.5f,
            surface = fill.copy(alpha = 0.65f),
            specular = spec(c, 0.35f, 0.3f).copy(edgeAlpha = 0.08f, shade = 0.05f),
            shadow = GlassShadow.None,
            backdropScale = 0.33f,
            lensBackdropScale = 0.25f,
        )
    }

    /** The title pill in the top bar: carries text, so a little blur and a light contrast reduction. */
    @Composable
    fun titlePill(): GlassStyle {
        val c = Ts.colors
        return GlassStyle(
            fallbackFill = if (c.isDark) Color(0xFF1C1C1E).copy(alpha = 0.9f) else Color(0xFFFAFAFA).copy(alpha = 0.9f),
            magnify = 1.05f,
            depthEffect = 0.4f,
            blurRadius = 0.dp, // clear glass: content stays sharp, only the lens bends it
            refractionHeight = 14.dp,
            refractionAmount = 28.dp,
            chroma = 0.10f,
            saturation = 1.7f,
            brightness = if (c.isDark) -0.03f else 0.05f,
            contrast = 0.88f,
            lensBrightness = if (c.isDark) -0.04f else 0.07f,
            lensContrast = 0.84f,
            surface = if (c.isDark) Color.Black.copy(alpha = 0.10f) else Color.White.copy(alpha = 0.16f),
            specular = spec(c),
            shadow = shadow(c, 14.dp),
            backdropScale = 1f,
            lensBackdropScale = 1f,
        )
    }

    /** Glass that carries short labels: hints and small badges. */
    @Composable
    fun bar(): GlassStyle = titlePill()

    /** The floating tab bar: clear glass, a faint lift, no dark fill in dark mode. */
    @Composable
    fun tabBar(): GlassStyle {
        val c = Ts.colors
        return GlassStyle(
            fallbackFill = if (c.isDark) Color(0xFF1C1C1E).copy(alpha = 0.9f) else Color(0xFFFAFAFA).copy(alpha = 0.9f),
            magnify = 1.06f,
            depthEffect = 0.5f,
            blurRadius = 0.dp, // clear glass: content stays sharp, only the lens bends it
            refractionHeight = 26.dp,
            refractionAmount = 40.dp,
            chroma = 0.10f,
            saturation = 1.7f,
            brightness = if (c.isDark) 0.02f else 0.04f,
            contrast = 0.96f,
            lensBrightness = if (c.isDark) 0.02f else 0.05f,
            lensContrast = 0.96f,
            surface = if (c.isDark) Color.White.copy(alpha = 0.03f) else Color.White.copy(alpha = 0.12f),
            // Long capsule: a tighter glint keeps the straight edges quiet and the ends bright.
            specular = spec(c, falloff = 3.5f),
            shadow = shadow(c, 20.dp),
            backdropScale = 1f,
            lensBackdropScale = 1f,
        )
    }

    /** The tab bar's selection droplet while it moves (it is a quiet pill at rest). */
    @Composable
    fun droplet(): GlassStyle {
        val c = Ts.colors
        return GlassStyle(
            fallbackFill = if (c.isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.35f),
            refractionHeight = 10.dp,
            refractionAmount = 14.dp,
            depthEffect = 1f,
            magnify = 1.12f,
            chroma = 0.10f,
            saturation = 1.8f,
            surface = if (c.isDark) Color.White.copy(alpha = 0.04f) else Color.White.copy(alpha = 0.06f),
            specular = spec(c, falloff = 2f, back = 0.35f),
            shadow = shadow(c, 12.dp),
            backdropScale = 0.5f,
        )
    }

    /** Sheets and dialogs: they carry paragraphs, so more blur and lower contrast, a plain rim. */
    @Composable
    fun sheet(): GlassStyle {
        val c = Ts.colors
        return GlassStyle(
            fallbackFill = if (c.isDark) Color(0xFF1C1C1E).copy(alpha = 0.96f) else Color(0xFFFAFAFA).copy(alpha = 0.96f),
            blurRadius = 0.dp, // clear glass like the bars; a light tint keeps text readable
            refractionHeight = 24.dp,
            refractionAmount = 40.dp,
            depthEffect = 1f,
            chroma = 0.06f,
            saturation = 1.7f,
            brightness = if (c.isDark) -0.03f else 0.12f,
            contrast = if (c.isDark) 0.88f else 0.86f,
            lensBrightness = if (c.isDark) -0.06f else 0.16f,
            lensContrast = if (c.isDark) 0.80f else 0.78f,
            surface = if (c.isDark) Color(0xFF121212).copy(alpha = 0.58f) else Color(0xFFFAFAFA).copy(alpha = 0.66f),
            specular = Specular(
                alpha = if (c.isDark) 0.55f else 0.5f,
                glow = 0.25f,
                plain = true,
                edgeAlpha = if (c.isDark) 0f else 0.06f,
                shade = 0f,
            ),
            shadow = shadow(c, 24.dp),
            backdropScale = 1f,
            lensBackdropScale = 1f,
        )
    }

    @Composable
    fun dialog(): GlassStyle = sheet().copy(shadow = shadow(Ts.colors, 24.dp, light = 0.55f))

    /** Snackbars and small text capsules over content (reason pills). */
    @Composable
    fun snackbar(): GlassStyle {
        val c = Ts.colors
        return titlePill().copy(
            brightness = if (c.isDark) -0.06f else 0.08f,
            contrast = 0.80f,
            lensBrightness = if (c.isDark) -0.08f else 0.10f,
            lensContrast = 0.76f,
            surface = if (c.isDark) Color(0xFF121212).copy(alpha = 0.28f) else Color.White.copy(alpha = 0.26f),
            chroma = 0f,
            shadow = shadow(c, 16.dp, light = 0.55f),
        )
    }

    /** Chips sit in content (no backdrop): a translucent lift, selected = accent. */
    @Composable
    fun chip(selected: Boolean, accent: Color = Ts.colors.accent): GlassStyle {
        val c = Ts.colors
        return regular().copy(
            fallbackFill = if (selected) accent else controlFallback(c),
            specular = spec(c, 0.8f, 0.85f).copy(
                edgeAlpha = if (selected) 0.16f else if (c.isDark) 0.2f else 0.12f,
                pressLift = if (selected) 0f else 0.08f,
                pressGlow = if (selected) 0.06f else 0.15f,
            ),
            shadow = shadow(c, 6.dp, light = 0.3f, dark = 0.6f),
        )
    }
}

/**
 * Text on glass: a soft halo in the opposite tone, so a label stays legible whatever colourful
 * content moves behind the glass (iOS adapts the label instead; this costs nothing per frame).
 */
fun TextStyle.onGlass(colors: TsColors): TextStyle = withHalo(colors.textPrimary)

/** A soft halo in the tone opposite to [textColor] (light halo behind dark text and vice versa). */
fun TextStyle.withHalo(textColor: Color): TextStyle = copy(
    shadow = Shadow(
        color = if (textColor.luminance() > 0.5f) Color.Black.copy(alpha = 0.55f) else Color.White.copy(alpha = 0.9f),
        offset = Offset.Zero,
        blurRadius = 10f,
    ),
)

// ---------------------------------------------------------------------------------------------
// Modifier.liquidGlass
// ---------------------------------------------------------------------------------------------

/**
 * Draws liquid glass behind this element's content: a wide faint shadow, the refracted [backdrop]
 * (one RenderEffect), an optional faint surface, then (in its own layer) the content, the specular
 * rim and the press glow of [press]. Pass null [backdrop] (or run below API 31) for the fallback.
 */
fun Modifier.liquidGlass(
    shape: Shape,
    style: GlassStyle,
    backdrop: Backdrop?,
    press: GlassPressState? = null,
): Modifier {
    val s = style.shadow
    val shadow = if (s.elevation > 0.dp && (s.spotAlpha > 0f || s.ambientAlpha > 0f)) {
        Modifier.shadow(
            elevation = s.elevation,
            shape = shape,
            clip = false,
            ambientColor = Color.Black.copy(alpha = s.ambientAlpha.coerceIn(0f, 1f)),
            spotColor = Color.Black.copy(alpha = s.spotAlpha.coerceIn(0f, 1f)),
        )
    } else {
        Modifier
    }
    return this
        .then(shadow)
        .then(LiquidGlassElement(shape, style, backdrop))
        // Layer boundary: light and press updates re-record only the specular layer below,
        // never the refraction above.
        .graphicsLayer()
        .then(GlassSpecularElement(shape, style.specular, press))
}

/** Convenience overload: uses [LocalBackdrop] and [GlassDefaults.regular] when [style] is null. */
@Composable
fun Modifier.liquidGlass(shape: Shape, style: GlassStyle? = null, press: GlassPressState? = null): Modifier {
    val backdrop = LocalBackdrop.current
    val resolved = style ?: GlassDefaults.regular()
    return this.liquidGlass(shape, resolved, backdrop, press)
}

private data class LiquidGlassElement(
    val shape: Shape,
    val style: GlassStyle,
    val backdrop: Backdrop?,
) : ModifierNodeElement<LiquidGlassNode>() {
    override fun create(): LiquidGlassNode = LiquidGlassNode(shape, style, backdrop)

    override fun update(node: LiquidGlassNode) {
        node.update(shape, style, backdrop)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "liquidGlass"
        properties["shape"] = shape
        properties["style"] = style
    }
}

private class LiquidGlassNode(
    private var shape: Shape,
    private var style: GlassStyle,
    private var backdrop: Backdrop?,
) : Modifier.Node(), DrawModifierNode, GlobalPositionAwareModifierNode {

    /**
     * Where the backdrop under this element starts, in root coordinates. When an ancestor scales
     * the element (press swell, droplet) this is the visual centre minus half the unscaled size,
     * so the refracted content stays centred and is magnified like a real lens.
     */
    private var sampleOrigin: Offset = Offset.Unspecified
    private var lensLayer: GraphicsLayer? = null
    private var graphicsContext: GraphicsContext? = null

    // Size-dependent cache, rebuilt only when size / shape / style / density / tier change.
    private var cacheValid = false
    private var cachedSize = Size.Zero
    private var cachedLayoutDirection = LayoutDirection.Ltr
    private var cachedDensity = 0f
    private var cachedTier = GlassTier.Full
    private val outlinePath = Path()
    private var renderEffect: RenderEffect? = null
    private var lensLayerSize = IntSize(1, 1)

    fun update(shape: Shape, style: GlassStyle, backdrop: Backdrop?) {
        if (this.shape != shape || this.style != style || (this.backdrop == null) != (backdrop == null)) {
            cacheValid = false
        }
        this.shape = shape
        this.style = style
        this.backdrop = backdrop
        invalidateDraw()
    }

    override fun onGloballyPositioned(coordinates: LayoutCoordinates) {
        val w = coordinates.size.width.toFloat()
        val h = coordinates.size.height.toFloat()
        val topLeft = coordinates.localToRoot(Offset.Zero)
        val bottomRight = coordinates.localToRoot(Offset(w, h))
        val centre = (topLeft + bottomRight) / 2f
        val origin = Offset(centre.x - w / 2f, centre.y - h / 2f)
        if (origin != sampleOrigin) {
            sampleOrigin = origin
            if (backdrop != null) invalidateDraw()
        }
    }

    override fun onDetach() {
        val layer = lensLayer
        if (layer != null) graphicsContext?.releaseGraphicsLayer(layer)
        lensLayer = null
        graphicsContext = null
        sampleOrigin = Offset.Unspecified
    }

    override fun ContentDrawScope.draw() {
        if (size.width <= 0f || size.height <= 0f) {
            drawContent()
            return
        }
        // Reading the tier (a snapshot state) while drawing redraws the glass when it changes.
        val tier = GlassQuality.tier
        ensureCache(tier)

        val bd = backdrop
        val canRefract = bd != null &&
            tier != GlassTier.Frosted &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            sampleOrigin.isSpecified &&
            !bd.layer.isReleased

        clipPath(outlinePath) {
            if (bd != null && canRefract) {
                drawRefractedBackdrop(bd)
                val hue = style.hueTint
                if (hue.isSpecified && Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                    drawRect(hue, blendMode = BlendMode.Hue)
                }
                if (style.surface.alpha > 0f) drawRect(style.surface)
            } else {
                drawRect(style.fallbackFill)
            }
        }
        drawContent()
    }

    /**
     * Records the backdrop under this element into a small layer ([GlassStyle.backdropScale] of
     * the element's size), runs the effect there and draws the result scaled back up. The GPU
     * work (replaying the content, blur, lens) scales with the small layer's pixels.
     */
    private fun DrawScope.drawRefractedBackdrop(bd: Backdrop) {
        val layer = lensLayer ?: run {
            val context = this@LiquidGlassNode.requireGraphicsContext()
            graphicsContext = context
            context.createGraphicsLayer().also {
                it.pivotOffset = Offset.Zero
                lensLayer = it
            }
        }
        if (layer.renderEffect != renderEffect) layer.renderEffect = renderEffect
        val target = lensLayerSize
        val sx = target.width / size.width
        val sy = target.height / size.height
        layer.scaleX = 1f / sx
        layer.scaleY = 1f / sy
        val origin = bd.originInRoot
        val dx = sampleOrigin.x - origin.x
        val dy = sampleOrigin.y - origin.y
        layer.record(target) {
            scale(scaleX = sx, scaleY = sy, pivot = Offset.Zero) {
                translate(left = -dx, top = -dy) {
                    drawLayer(bd.layer)
                }
            }
        }
        drawLayer(layer)
    }

    private fun DrawScope.ensureCache(tier: GlassTier) {
        if (cacheValid && cachedSize == size && cachedLayoutDirection == layoutDirection &&
            cachedDensity == density && cachedTier == tier
        ) {
            return
        }
        cacheValid = true
        cachedSize = size
        cachedLayoutDirection = layoutDirection
        cachedDensity = density
        cachedTier = tier

        val outline = shape.createOutline(size, layoutDirection, this)
        outlinePath.reset()
        outlinePath.addOutline(outline)
        val radii = outline.cornerRadii(size, Radius.lg.toPx())

        val full = tier == GlassTier.Full
        val scale = (if (full) style.backdropScale else style.lensBackdropScale).coerceIn(0.1f, 1f)
        lensLayerSize = IntSize(
            max(1, ceil(size.width * scale).toInt()),
            max(1, ceil(size.height * scale).toInt()),
        )
        val k = lensLayerSize.width / size.width
        val halfMin = size.minDimension / 2f
        renderEffect = if (backdrop != null && tier != GlassTier.Frosted &&
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        ) {
            GlassEffects.create(
                LensParams(
                    width = lensLayerSize.width.toFloat(),
                    height = lensLayerSize.height.toFloat(),
                    radii = FloatArray(4) { radii[it] * k },
                    // Lens tier: half the blur, on the small layer it costs little and it smooths
                    // the content squeezed into the rim and the upscaled text behind labels.
                    blurPx = style.blurRadius.toPx() * k * (if (full) 1f else 0.5f),
                    refractionHeightPx = min(style.refractionHeight.toPx(), halfMin) * k,
                    refractionAmountPx = style.refractionAmount.toPx() * k,
                    depthEffect = style.depthEffect,
                    magnify = max(1f, style.magnify),
                    // Lens tier: lighter dispersion (3 taps on rim pixels of a small layer only).
                    chroma = if (full) style.chroma else style.chroma * 0.6f,
                    saturation = style.saturation,
                    brightness = if (full) style.brightness else style.lensBrightness,
                    contrast = if (full) style.contrast else style.lensContrast,
                    shadeWidthPx = glowWidthPx(style.specular, size) * k,
                    innerShade = style.innerShade,
                    tint = style.tint,
                    tintAmount = if (style.tint.isSpecified) style.tintAmount else 0f,
                    tintBase = style.tintBase,
                    tintGain = style.tintGain,
                ),
            )
        } else {
            null
        }
    }
}

private fun Path.addOutline(outline: Outline) {
    when (outline) {
        is Outline.Rectangle -> addRect(outline.rect)
        is Outline.Rounded -> addRoundRect(outline.roundRect)
        is Outline.Generic -> addPath(outline.path)
    }
}

/** Corner radii (top left, top right, bottom right, bottom left), each at most half the short side. */
private fun Outline.cornerRadii(size: Size, genericRadius: Float): FloatArray {
    val halfMin = size.minDimension / 2f
    return when (this) {
        is Outline.Rectangle -> FloatArray(4)
        is Outline.Rounded -> with(roundRect) {
            floatArrayOf(
                topLeftCornerRadius.x,
                topRightCornerRadius.x,
                bottomRightCornerRadius.x,
                bottomLeftCornerRadius.x,
            )
        }
        is Outline.Generic -> FloatArray(4) { genericRadius }
    }.also { r -> for (i in r.indices) r[i] = r[i].coerceIn(0f, halfMin) }
}

private fun DrawScope.glowWidthPx(specular: Specular, size: Size): Float =
    if (specular.glowWidth.isSpecified) {
        specular.glowWidth.toPx()
    } else {
        (size.minDimension * 0.20f).coerceIn(7.dp.toPx(), 12.dp.toPx())
    }

// ---------------------------------------------------------------------------------------------
// Render effects per API level
// ---------------------------------------------------------------------------------------------

private class LensParams(
    val width: Float,
    val height: Float,
    val radii: FloatArray,
    val blurPx: Float,
    val refractionHeightPx: Float,
    val refractionAmountPx: Float,
    val depthEffect: Float,
    val magnify: Float,
    val chroma: Float,
    val saturation: Float,
    val brightness: Float,
    val contrast: Float,
    val shadeWidthPx: Float,
    val innerShade: Float,
    val tint: Color,
    val tintAmount: Float,
    val tintBase: Float,
    val tintGain: Float,
)

/** Static shade direction: away from a light at the upper left. Not gyro driven (no rebuilds). */
private const val SHADE_X = 0.6f
private const val SHADE_Y = 0.8f

private fun LensParams.withTint(tint: Color, amount: Float) = LensParams(
    width, height, radii, blurPx, refractionHeightPx, refractionAmountPx, depthEffect, magnify, chroma,
    saturation, brightness, contrast, shadeWidthPx, innerShade, tint, amount, tintBase, tintGain,
)

private object GlassEffects {
    fun create(p: LensParams): RenderEffect? = try {
        when {
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU -> GlassEffectsApi33.create(p)
            Build.VERSION.SDK_INT >= Build.VERSION_CODES.S -> GlassEffectsApi31.create(p)
            else -> null
        }
    } catch (t: Throwable) {
        // A visual nicety must never crash the app (e.g. layoutlib previews, odd drivers).
        null
    }
}

/**
 * Colour controls as an Android colour matrix (same maths as the lens shader):
 * `out = contrast * mix(luma, rgb, saturation) + (0.5 - 0.5 * contrast + brightness)`.
 */
internal fun colorControlsMatrix(saturation: Float, brightness: Float, contrast: Float): FloatArray {
    val lr = 0.213f
    val lg = 0.715f
    val lb = 0.072f
    val inv = 1f - saturation
    val t = (0.5f - 0.5f * contrast + brightness) * 255f
    return floatArrayOf(
        contrast * (inv * lr + saturation), contrast * inv * lg, contrast * inv * lb, 0f, t,
        contrast * inv * lr, contrast * (inv * lg + saturation), contrast * inv * lb, 0f, t,
        contrast * inv * lr, contrast * inv * lg, contrast * (inv * lb + saturation), 0f, t,
        0f, 0f, 0f, 1f, 0f,
    )
}

/**
 * The lens shader's tint step as a colour matrix (it is linear):
 * `out = (1 - a) * rgb + a * tint * (base + gain * (luma(rgb) - 0.5))`.
 */
internal fun tintMatrix(r: Float, g: Float, b: Float, amount: Float, base: Float, gain: Float): FloatArray {
    val w = floatArrayOf(0.213f, 0.715f, 0.072f)
    val t = floatArrayOf(r, g, b)
    val keep = 1f - amount
    val m = FloatArray(20)
    for (i in 0 until 3) {
        for (j in 0 until 3) {
            m[i * 5 + j] = (if (i == j) keep else 0f) + amount * gain * t[i] * w[j]
        }
        m[i * 5 + 4] = amount * t[i] * (base - 0.5f * gain) * 255f
    }
    m[18] = 1f
    return m
}

@RequiresApi(Build.VERSION_CODES.S)
private object GlassEffectsApi31 {
    fun blur(radiusPx: Float): AndroidRenderEffect? =
        if (radiusPx >= 0.5f) {
            AndroidRenderEffect.createBlurEffect(radiusPx, radiusPx, Shader.TileMode.CLAMP)
        } else {
            null
        }

    fun create(p: LensParams): RenderEffect? {
        val blur = blur(p.blurPx)
        val tinted = p.tintAmount > 0f
        val identity = !tinted && abs(p.saturation - 1f) < 0.01f && abs(p.contrast - 1f) < 0.01f && abs(p.brightness) < 0.005f
        val filter = if (identity) {
            null
        } else {
            val m = AndroidColorMatrix(colorControlsMatrix(p.saturation, p.brightness, p.contrast))
            if (tinted) {
                m.postConcat(
                    AndroidColorMatrix(
                        tintMatrix(p.tint.red, p.tint.green, p.tint.blue, p.tintAmount, p.tintBase, p.tintGain),
                    ),
                )
            }
            ColorMatrixColorFilter(m)
        }
        val effect = when {
            filter != null && blur != null -> AndroidRenderEffect.createColorFilterEffect(filter, blur)
            filter != null -> AndroidRenderEffect.createColorFilterEffect(filter)
            else -> blur
        }
        return effect?.asComposeRenderEffect()
    }
}

@RequiresApi(Build.VERSION_CODES.TIRAMISU)
private object GlassEffectsApi33 {
    fun create(p: LensParams): RenderEffect? {
        // No refraction requested: colour controls and blur only, one pass fewer.
        if (p.refractionAmountPx <= 0f) return GlassEffectsApi31.create(p)
        // Unspecified tint colours have no components to pass.
        if (p.tintAmount <= 0f && !p.tint.isSpecified) return create(p.withTint(Color.Black, 0f))
        // One shader is shared: a RenderEffect snapshots the uniforms when it is created, so each
        // element sets its own uniforms right before building its effect (main thread only).
        val lens = GlassShaders.lens() ?: return GlassEffectsApi31.create(p)
        return try {
            lens.setFloatUniform("size", p.width, p.height)
            lens.setFloatUniform("radii", p.radii[0], p.radii[1], p.radii[2], p.radii[3])
            lens.setFloatUniform("refractionHeight", max(p.refractionHeightPx, 1f))
            lens.setFloatUniform("refractionAmount", p.refractionAmountPx)
            lens.setFloatUniform("depthEffect", p.depthEffect)
            lens.setFloatUniform("magnify", p.magnify)
            lens.setFloatUniform("chroma", p.chroma)
            lens.setFloatUniform("saturation", p.saturation)
            lens.setFloatUniform("brightness", p.brightness)
            lens.setFloatUniform("contrast", p.contrast)
            lens.setFloatUniform("shadeDir", SHADE_X, SHADE_Y)
            lens.setFloatUniform("shadeWidth", max(p.shadeWidthPx, 1f))
            lens.setFloatUniform("innerShade", p.innerShade)
            lens.setFloatUniform("tint", p.tint.red, p.tint.green, p.tint.blue)
            lens.setFloatUniform("tintAmount", p.tintAmount)
            lens.setFloatUniform("tintBase", p.tintBase)
            lens.setFloatUniform("tintGain", p.tintGain)
            val lensEffect = AndroidRenderEffect.createRuntimeShaderEffect(lens, "content")
            val blur = GlassEffectsApi31.blur(p.blurPx)
            // Chain: blur first (inner), then the lens (outer) samples the blurred image.
            val effect = if (blur != null) AndroidRenderEffect.createChainEffect(lensEffect, blur) else lensEffect
            effect.asComposeRenderEffect()
        } catch (t: Throwable) {
            GlassShaders.markLensFailed()
            GlassEffectsApi31.create(p)
        }
    }
}

// ---------------------------------------------------------------------------------------------
// Specular rim and press glow (own layer)
// ---------------------------------------------------------------------------------------------

private data class GlassSpecularElement(
    val shape: Shape,
    val specular: Specular,
    val press: GlassPressState?,
) : ModifierNodeElement<GlassSpecularNode>() {
    override fun create(): GlassSpecularNode = GlassSpecularNode(shape, specular, press)

    override fun update(node: GlassSpecularNode) {
        node.update(shape, specular, press)
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "glassSpecular"
    }
}

private class GlassSpecularNode(
    private var shape: Shape,
    private var specular: Specular,
    private var press: GlassPressState?,
) : Modifier.Node(), DrawModifierNode {
    private var cacheValid = false
    private var cachedSize = Size.Zero
    private var cachedLayoutDirection = LayoutDirection.Ltr
    private var cachedDensity = 0f
    private val outlinePath = Path()
    private var radii = FloatArray(4)
    private var rimPx = 0f
    private var glowPx = 0f
    private var glowStroke = Stroke(1f)
    private var rimStroke = Stroke(1f)

    // API 33+: brush over the shared specular shader.
    private var shaderBrush: ShaderBrush? = null

    // Below 33: sweep gradients around the centre, rebuilt when the light angle changes.
    private var sweepAngle = Float.NaN
    private var sweepBrush: Brush? = null
    private var farSweepAngle = Float.NaN
    private var farSweepBrush: Brush? = null

    fun update(shape: Shape, specular: Specular, press: GlassPressState?) {
        if (this.shape != shape || this.specular != specular) cacheValid = false
        this.shape = shape
        this.specular = specular
        this.press = press
        invalidateDraw()
    }

    override fun ContentDrawScope.draw() {
        drawContent()
        if (size.width <= 0f || size.height <= 0f) return
        ensureCache()
        val p = press?.progress ?: 0f
        val angle = GlassLight.angleDeg
        val sp = specular
        clipPath(outlinePath) {
            // Dark pass first (normal blend): thin edge + soft inner shade on the far side.
            if (sp.edgeAlpha > 0.001f || sp.shade > 0.001f) drawFarSide(angle)
            if (p > 0.001f) drawPressGlow(p)
            val alpha = (sp.alpha + sp.pressRim * p.coerceIn(0f, 1f)) * sp.color.alpha
            if (alpha > 0.001f) drawSpecular(angle, alpha.coerceAtMost(1f))
        }
    }

    private fun DrawScope.drawPressGlow(p: Float) {
        val q = p.coerceIn(0f, 1.2f)
        val sp = specular
        if (sp.pressLift > 0f) {
            drawRect(Color.White.copy(alpha = (sp.pressLift * q).coerceAtMost(1f)), blendMode = BlendMode.Plus)
        }
        if (sp.pressGlow <= 0f) return
        val finger = press?.finger ?: return
        if (!finger.isSpecified) return
        val centre = Offset(finger.x.coerceIn(0f, size.width), finger.y.coerceIn(0f, size.height))
        val r = sp.pressGlowRadius * size.minDimension
        val a = (sp.pressGlow * q).coerceAtMost(1f)
        drawCircle(
            brush = Brush.radialGradient(
                0f to Color.White.copy(alpha = a),
                0.5f to Color.White.copy(alpha = a),
                1f to Color.Transparent,
                center = centre,
                radius = r,
            ),
            radius = r,
            center = centre,
            blendMode = BlendMode.Plus,
        )
    }

    /** Edge and inner shade facing away from the light: the same band shader, light reversed, in black. */
    private fun DrawScope.drawFarSide(angle: Float) {
        val sp = specular
        val edge = sp.edgeAlpha.coerceIn(0f, 1f)
        val shade = sp.shade.coerceIn(0f, 1f)
        val far = angle + 180f
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            // The crisp term carries the edge, the glow term the shade (relative to the edge).
            val strength = max(edge, shade)
            val brush = bandShaderBrush(
                angle = far,
                color = Color.Black,
                alpha = strength,
                rim = rimPx * 0.75f,
                glow = if (strength > 0f) shade / strength else 0f,
                falloff = FAR_FALLOFF,
                back = FAR_BACK,
                plain = false,
            )
            if (brush != null) {
                drawPath(outlinePath, brush = brush, style = glowStroke)
                return
            }
        }
        val brush = farBrush(far)
        if (edge > 0f) drawPath(outlinePath, brush = brush, alpha = edge, style = rimStroke)
        if (shade > 0f) drawPath(outlinePath, brush = brush, alpha = shade * 0.5f, style = glowStroke)
    }

    private fun DrawScope.drawSpecular(angle: Float, alpha: Float) {
        val sp = specular
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            val brush = bandShaderBrush(
                angle = angle,
                color = sp.color,
                alpha = alpha,
                rim = rimPx,
                glow = sp.glow,
                falloff = sp.falloff,
                back = sp.backFactor,
                plain = sp.plain,
            )
            if (brush != null) {
                drawPath(outlinePath, brush = brush, style = glowStroke, blendMode = BlendMode.Plus)
                return
            }
        }
        // Fallback: the angle term from a sweep gradient around the centre (good for capsules).
        if (angle != sweepAngle || sweepBrush == null) {
            sweepAngle = angle
            sweepBrush = sweepSpecularBrush(angle, size, sp.falloff, sp.backFactor, sp.plain, sp.color)
        }
        val brush = sweepBrush ?: return
        // Sweep stops hold the angular intensity as alpha; the strength is applied here.
        drawPath(outlinePath, brush = brush, alpha = alpha, style = rimStroke, blendMode = BlendMode.Plus)
        if (sp.glow > 0f) {
            drawPath(
                outlinePath,
                brush = brush,
                alpha = alpha * sp.glow * 0.5f,
                style = glowStroke,
                blendMode = BlendMode.Plus,
            )
        }
    }

    private fun farBrush(farAngle: Float): Brush {
        val cached = farSweepBrush
        if (farAngle == farSweepAngle && cached != null) return cached
        farSweepAngle = farAngle
        return sweepSpecularBrush(farAngle, cachedSize, FAR_FALLOFF, FAR_BACK, false, Color.Black)
            .also { farSweepBrush = it }
    }

    private fun sweepSpecularBrush(
        angle: Float,
        size: Size,
        falloff: Float,
        back: Float,
        plain: Boolean,
        color: Color,
    ): Brush {
        val stops = Array(SWEEP_STOPS) { i ->
            val t = i / (SWEEP_STOPS - 1f)
            val intensity = if (plain) 1f else specularIntensity(t * 360f, angle, falloff, back)
            t to color.copy(alpha = intensity.coerceIn(0f, 1f))
        }
        return Brush.sweepGradient(*stops, center = Offset(size.width / 2f, size.height / 2f))
    }

    /**
     * The rim band shader with this element's uniforms. The shader is shared by all glass; a
     * drawing records its uniforms at the time of the draw call, so every uniform is set right
     * before each draw (the bright and the dark pass use different values).
     */
    private fun bandShaderBrush(
        angle: Float,
        color: Color,
        alpha: Float,
        rim: Float,
        glow: Float,
        falloff: Float,
        back: Float,
        plain: Boolean,
    ): ShaderBrush? {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return null
        val rs = GlassShaders.specular() ?: return null
        return try {
            val (lx, ly) = lightVector(angle)
            rs.setFloatUniform("size", cachedSize.width, cachedSize.height)
            rs.setFloatUniform("radii", radii[0], radii[1], radii[2], radii[3])
            rs.setFloatUniform("lightDir", lx, ly)
            rs.setFloatUniform("rimWidth", rim)
            rs.setFloatUniform("glowWidth", glowPx)
            rs.setFloatUniform("glow", glow)
            rs.setFloatUniform("falloff", falloff)
            rs.setFloatUniform("backFactor", back)
            rs.setFloatUniform("plain", if (plain) 1f else 0f)
            // Premultiplied colour, alpha applied.
            rs.setFloatUniform("color", color.red * alpha, color.green * alpha, color.blue * alpha, alpha)
            shaderBrush ?: object : ShaderBrush() {
                override fun createShader(size: Size): Shader = rs
            }.also { shaderBrush = it }
        } catch (t: Throwable) {
            GlassShaders.markSpecularFailed()
            shaderBrush = null
            null
        }
    }

    private fun DrawScope.ensureCache() {
        if (cacheValid && cachedSize == size && cachedLayoutDirection == layoutDirection && cachedDensity == density) {
            return
        }
        cachedSize = size
        cachedLayoutDirection = layoutDirection
        cachedDensity = density
        val outline = shape.createOutline(size, layoutDirection, this)
        outlinePath.reset()
        outlinePath.addOutline(outline)
        radii = outline.cornerRadii(size, Radius.lg.toPx())
        rimPx = specular.rimWidth.toPx()
        glowPx = max(glowWidthPx(specular, size), rimPx * 2f)
        // Strokes are centred on the outline and clipped to it, so 2x width gives the inner band.
        glowStroke = Stroke(width = glowPx * 2f)
        rimStroke = Stroke(width = rimPx * 2f)
        sweepBrush = null
        farSweepBrush = null
        cacheValid = true
    }

    private companion object {
        const val SWEEP_STOPS = 13

        /** The far side's dark edge and shade: broad, and a little on the lit side too. */
        const val FAR_FALLOFF = 1.2f
        const val FAR_BACK = 0.3f
    }
}

// ---------------------------------------------------------------------------------------------
// Press feedback
// ---------------------------------------------------------------------------------------------

/**
 * Simple grow while pressed (for items that are not glass themselves, like tab items). Glass
 * elements use [glassPress] instead. No-op with reduced motion.
 */
fun Modifier.pressScale(
    interactionSource: MutableInteractionSource,
    pressedScale: Float = 1.04f,
): Modifier = composed {
    val reducedMotion = Ts.reducedMotion
    val pressed by interactionSource.collectIsPressedAsState()
    val scale by animateFloatAsState(
        targetValue = if (pressed && !reducedMotion) pressedScale else 1f,
        animationSpec = Motion.pressSpring(),
        label = "pressScale",
    )
    this.graphicsLayer {
        scaleX = scale
        scaleY = scale
    }
}

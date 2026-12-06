package net.ssync.app.player

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.ButtonElevation
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.LocalRippleConfiguration
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.ui.Modifier
import androidx.compose.ui.focus.FocusEventModifierNode
import androidx.compose.ui.focus.FocusState
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawOutline
import androidx.compose.ui.graphics.drawscope.ContentDrawScope
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.node.CompositionLocalConsumerModifierNode
import androidx.compose.ui.node.DrawModifierNode
import androidx.compose.ui.node.ModifierNodeElement
import androidx.compose.ui.node.TraversableNode
import androidx.compose.ui.node.currentValueOf
import androidx.compose.ui.node.invalidateDraw
import androidx.compose.ui.platform.InspectorInfo
import net.ssync.pairing.theme.SoulSyncColors
import net.ssync.pairing.ui.LocalIsTv
import net.ssync.pairing.ui.LocalTvSolidFocus
import net.ssync.pairing.ui.TV_SOLID_FOCUS_KEY

/**
 * on a tv, white means focused. only the focused control is white (with dark
 * words); nothing rests white. a main action rests in the accent, the rest
 * stay quiet. a phone has no focus and keeps its own look.
 */
internal object TvFocusLook {
    val Focus = Color.White
    val OnFocus = SoulSyncColors.Ink
    val PrimaryRest: Color get() = SoulSyncColors.Accent
    val QuietRest = Color.White.copy(alpha = 0.12f)

    /** a fill that would read as focused on a tv */
    fun isLight(c: Color): Boolean = c.alpha > 0.5f && c.luminance() > 0.8f

    /** what a control resting in [c] rests in on a tv: white becomes the accent */
    fun rest(c: Color): Color = if (isLight(c)) PrimaryRest else c
}

/**
 * the control's fill: on a tv [restFill] at rest, white with its content
 * drawn dark ([TvFocusLook.OnFocus]) while focused; [restContent] recolours the
 * content at rest (white words on the accent where they were black on white).
 * a phone gets [phoneFill] and its content as it is.
 */
internal fun Modifier.tvFocusFill(
    shape: Shape,
    phoneFill: Color = Color.Transparent,
    restFill: Color = Color.Transparent,
    restContent: Color? = null,
): Modifier = this then TvFocusFillElement(shape, phoneFill, restFill, restContent)

private data class TvFocusFillElement(
    val shape: Shape,
    val phoneFill: Color,
    val restFill: Color,
    val restContent: Color?,
) : ModifierNodeElement<TvFocusFillNode>() {
    override fun create() = TvFocusFillNode(shape, phoneFill, restFill, restContent)

    override fun update(node: TvFocusFillNode) {
        node.shape = shape
        node.phoneFill = phoneFill
        node.restFill = restFill
        node.restContent = restContent
        node.invalidateDraw()
    }

    override fun InspectorInfo.inspectableProperties() {
        name = "tvFocusFill"
    }
}

private class TvFocusFillNode(
    var shape: Shape,
    var phoneFill: Color,
    var restFill: Color,
    var restContent: Color?,
) : Modifier.Node(), FocusEventModifierNode, DrawModifierNode, CompositionLocalConsumerModifierNode, TraversableNode {
    // dpadFocusable above finds this and leaves its wash off
    override val traverseKey: Any = TV_SOLID_FOCUS_KEY
    private var focused = false
    private val paint = Paint()

    override fun onFocusEvent(focusState: FocusState) {
        val now = focusState.isFocused || focusState.hasFocus
        if (now != focused) {
            focused = now
            invalidateDraw()
        }
    }

    override fun ContentDrawScope.draw() {
        val outline = shape.createOutline(size, layoutDirection, this)
        if (!currentValueOf(LocalIsTv)) {
            if (phoneFill.alpha > 0f) drawOutline(outline, phoneFill)
            drawContent()
            return
        }
        val fill = if (focused) TvFocusLook.Focus else restFill
        if (fill.alpha > 0f) drawOutline(outline, fill)
        val tint = if (focused) TvFocusLook.OnFocus else restContent
        if (tint == null) {
            drawContent()
            return
        }
        // the words and icons in one colour, whatever they were drawn in; faint
        // layers (a ripple's focus tint) drop out so focused stays pure white
        paint.colorFilter = ColorFilter.colorMatrix(solidTint(tint))
        drawIntoCanvas { canvas ->
            canvas.saveLayer(Rect(Offset.Zero, size), paint)
            drawContent()
            canvas.restore()
        }
    }
}

/** the player's round buttons (back 10, forward 10, start over): quiet at rest, white while focused */
private val HudQuiet = Color.White.copy(alpha = 0.14f)

internal fun Modifier.hudRoundFill(): Modifier =
    tvFocusFill(androidx.compose.foundation.shape.CircleShape, HudQuiet, HudQuiet)

/** a round icon button on a tv: [rest] at rest (a phone keeps it too), white while focused */
internal fun Modifier.tvRoundFocus(rest: Color = Color.Transparent): Modifier =
    tvFocusFill(androidx.compose.foundation.shape.CircleShape, rest, rest)

/** the player's play button: white on a phone; on a tv the accent at rest, white while focused */
internal fun Modifier.hudPlayFill(): Modifier =
    tvFocusFill(androidx.compose.foundation.shape.CircleShape, Color.White, TvFocusLook.PrimaryRest, Color.White)

/** every pixel in [c]; alpha under ~0.15 dropped, edges kept */
private fun solidTint(c: Color): ColorMatrix = ColorMatrix(
    floatArrayOf(
        0f, 0f, 0f, 0f, c.red * 255f,
        0f, 0f, 0f, 0f, c.green * 255f,
        0f, 0f, 0f, 0f, c.blue * 255f,
        0f, 0f, 0f, 3f, -0.45f * 255f,
    ),
)

/** (the ripple's focus tint would grey the white, so a tv button has none) */
/** a tv button's colours: its own fill is drawn by [tvFocusFill], so the material one is clear */
private fun tvColors(c: ButtonColors): ButtonColors {
    val light = TvFocusLook.isLight(c.containerColor)
    return ButtonColors(
        containerColor = Color.Transparent,
        contentColor = if (light) Color.White else c.contentColor,
        disabledContainerColor = Color.Transparent,
        disabledContentColor = c.disabledContentColor,
    )
}

private fun Modifier.tvButtonFill(c: ButtonColors, shape: Shape, enabled: Boolean): Modifier {
    val light = TvFocusLook.isLight(c.containerColor)
    return tvFocusFill(
        shape = shape,
        restFill = if (enabled) TvFocusLook.rest(c.containerColor) else c.disabledContainerColor,
        restContent = if (light && enabled) Color.White else null,
    )
}

/** [Button] that follows white-means-focused on a tv; the same button on a phone */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TvAwareButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.shape,
    colors: ButtonColors = ButtonDefaults.buttonColors(),
    elevation: ButtonElevation? = ButtonDefaults.buttonElevation(),
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    if (!LocalIsTv.current) {
        Button(onClick, modifier, enabled, shape, colors, elevation, border, contentPadding, interactionSource, content)
        return
    }
    CompositionLocalProvider(LocalTvSolidFocus provides true, LocalRippleConfiguration provides null) {
        Button(
            onClick = onClick,
            modifier = modifier.tvButtonFill(colors, shape, enabled),
            enabled = enabled,
            shape = shape,
            colors = tvColors(colors),
            elevation = null,
            border = border,
            contentPadding = contentPadding,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

/** [OutlinedButton] that follows white-means-focused on a tv; the same button on a phone */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TvAwareOutlinedButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.outlinedShape,
    colors: ButtonColors = ButtonDefaults.outlinedButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = ButtonDefaults.outlinedButtonBorder(enabled),
    contentPadding: PaddingValues = ButtonDefaults.ContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    if (!LocalIsTv.current) {
        OutlinedButton(onClick, modifier, enabled, shape, colors, elevation, border, contentPadding, interactionSource, content)
        return
    }
    CompositionLocalProvider(LocalTvSolidFocus provides true, LocalRippleConfiguration provides null) {
        OutlinedButton(
            onClick = onClick,
            modifier = modifier.tvButtonFill(colors, shape, enabled),
            enabled = enabled,
            shape = shape,
            colors = tvColors(colors),
            elevation = null,
            border = border,
            contentPadding = contentPadding,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

/** [TextButton] that follows white-means-focused on a tv; the same button on a phone */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
internal fun TvAwareTextButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    shape: Shape = ButtonDefaults.textShape,
    colors: ButtonColors = ButtonDefaults.textButtonColors(),
    elevation: ButtonElevation? = null,
    border: BorderStroke? = null,
    contentPadding: PaddingValues = ButtonDefaults.TextButtonContentPadding,
    interactionSource: MutableInteractionSource? = null,
    content: @Composable RowScope.() -> Unit,
) {
    if (!LocalIsTv.current) {
        TextButton(onClick, modifier, enabled, shape, colors, elevation, border, contentPadding, interactionSource, content)
        return
    }
    CompositionLocalProvider(LocalTvSolidFocus provides true, LocalRippleConfiguration provides null) {
        TextButton(
            onClick = onClick,
            modifier = modifier.tvButtonFill(colors, shape, enabled),
            enabled = enabled,
            shape = shape,
            colors = tvColors(colors),
            elevation = null,
            border = border,
            contentPadding = contentPadding,
            interactionSource = interactionSource,
            content = content,
        )
    }
}

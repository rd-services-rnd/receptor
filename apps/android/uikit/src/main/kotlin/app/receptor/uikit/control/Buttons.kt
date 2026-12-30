package app.receptor.uikit.control

import app.receptor.uikit.theme.ANSWER_ARMING_GUARD_MS
import app.receptor.uikit.theme.Dimens
import app.receptor.uikit.theme.Icon
import app.receptor.uikit.theme.ReceptorShapes
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.measureWidestText
import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsFocusedAsState
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.width
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonColors
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LocalContentColor
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithContent
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Paint
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch

const val DISABLED_ALPHA = 0.38f

internal fun toEnabledAlpha(isEnabled: Boolean): Float = if (isEnabled) 1f else DISABLED_ALPHA

val LocalArmFrom = androidx.compose.runtime.staticCompositionLocalOf<suspend () -> Unit> { {} }

val LocalOnArmed = androidx.compose.runtime.staticCompositionLocalOf<(Any?) -> Unit> { {} }

private const val ARMING_ALPHA = 0.4f

private val QUIET_NUDGE = Dimens.inset - Dimens.unit

@Composable
internal fun Modifier.focusRing(interaction: MutableInteractionSource, shape: Shape): Modifier {
    val focused by interaction.collectIsFocusedAsState()
    return if (focused) border(2.dp, ReceptorTheme.colors.text, shape) else this
}

internal fun swallowsTaps(isEnabled: Boolean): Boolean = !isEnabled

internal fun Modifier.swallowTapsUnless(isEnabled: Boolean): Modifier =
    if (swallowsTaps(isEnabled)) pointerInput(Unit) { detectTapGestures(onTap = {}) } else this

private suspend fun awaitNextFrame() {
    androidx.compose.runtime.withFrameNanos { }
}

private enum class ButtonKind { Filled, Tonal, Outlined, Destructive, Quiet }

@Composable
private fun KitButton(
    kind: ButtonKind,
    text: String,
    onClick: () -> Unit,
    modifier: Modifier,
    icon: Int?,
    enabled: Boolean,
    arming: Boolean,
    armKey: Any?,
) {
    val reduce = ReceptorTheme.reduceMotion

    var armed by remember(armKey, arming) { mutableStateOf(!arming) }
    val fill = remember(armKey, arming) { Animatable(if (arming) 0f else 1f) }
    val firstFrameDrawn = remember(armKey, arming) { kotlinx.coroutines.CompletableDeferred<Unit>() }
    val awaitScreenEntranceFinished = LocalArmFrom.current
    val onArmed by rememberUpdatedState(LocalOnArmed.current)
    LaunchedEffect(armKey, arming) {
        if (!arming) return@LaunchedEffect
        firstFrameDrawn.await()
        awaitScreenEntranceFinished()
        awaitNextFrame()
        if (!reduce) launch { fill.animateTo(1f, tween(ANSWER_ARMING_GUARD_MS.toInt(), easing = LinearEasing)) }
        delay(ANSWER_ARMING_GUARD_MS)
        fill.snapTo(1f)
        armed = true
        onArmed(armKey)
    }

    val interaction = remember { MutableInteractionSource() }
    val height = ButtonDefaults.MediumContainerHeight
    val isUsable = enabled && armed
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapesFor(height),
        modifier = modifier
            .heightIn(min = height)
            .drawWithContent {
                if (!firstFrameDrawn.isCompleted) firstFrameDrawn.complete(Unit)
                val p = if (armed) 1f else fill.value
                if (p >= 1f) {
                    drawContent()
                } else {
                    val layer = Paint().apply { alpha = ARMING_ALPHA }
                    drawIntoCanvas { it.saveLayer(Rect(0f, 0f, size.width, size.height), layer) }
                    drawContent()
                    drawIntoCanvas { it.restore() }
                    clipRect(right = size.width * p) { this@drawWithContent.drawContent() }
                }
            }
            .focusRing(interaction, ReceptorShapes.full)
            .swallowTapsUnless(isUsable),
        enabled = isUsable,
        colors = kind.toColours().withFullColourWhileDisabledIf(enabled),
        elevation = null,
        border = kind.toBorder(enabled),
        contentPadding = ButtonDefaults.contentPaddingFor(height),
        interactionSource = interaction,
    ) {
        if (icon != null) {
            Icon(icon, tint = LocalContentColor.current, size = ButtonDefaults.iconSizeFor(height))
            Spacer(Modifier.width(ButtonDefaults.iconSpacingFor(height)))
        }
        Text(text, style = ButtonDefaults.textStyleFor(height), textAlign = TextAlign.Center)
    }
}

@Composable
private fun ButtonKind.toColours(): ButtonColors = when (this) {
    ButtonKind.Filled -> ButtonDefaults.buttonColors()
    ButtonKind.Tonal -> ButtonDefaults.filledTonalButtonColors()
    ButtonKind.Outlined -> ButtonDefaults.outlinedButtonColors()
    ButtonKind.Destructive -> ButtonDefaults.outlinedButtonColors(contentColor = ReceptorTheme.colors.danger)
    ButtonKind.Quiet -> ButtonDefaults.textButtonColors()
}

@Composable
private fun ButtonKind.toBorder(isEnabled: Boolean): BorderStroke? = when (this) {
    ButtonKind.Outlined -> toOutline(isEnabled, ReceptorTheme.colors.edge)
    ButtonKind.Destructive -> toOutline(isEnabled, ReceptorTheme.colors.danger)
    ButtonKind.Filled, ButtonKind.Tonal, ButtonKind.Quiet -> null
}

@Composable
private fun toOutline(isEnabled: Boolean, colour: Color): BorderStroke =
    if (isEnabled) BorderStroke(1.dp, colour) else ButtonDefaults.outlinedButtonBorder(enabled = false)

internal fun ButtonColors.withFullColourWhileDisabledIf(isFullColour: Boolean): ButtonColors =
    if (isFullColour) copy(disabledContainerColor = containerColor, disabledContentColor = contentColor) else this

@Composable
fun FilledButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    enabled: Boolean = true,
    arming: Boolean = false,
    armKey: Any? = null,
) = KitButton(ButtonKind.Filled, text, onClick, modifier, icon, enabled, arming, armKey)

@Composable
fun TonalButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    enabled: Boolean = true,
    arming: Boolean = false,
    armKey: Any? = null,
) = KitButton(ButtonKind.Tonal, text, onClick, modifier, icon, enabled, arming, armKey)

@Composable
fun OutlinedButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    enabled: Boolean = true,
    arming: Boolean = false,
    armKey: Any? = null,
) = KitButton(ButtonKind.Outlined, text, onClick, modifier, icon, enabled, arming, armKey)

@Composable
fun DestructiveButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    icon: Int? = null,
    enabled: Boolean = true,
) = KitButton(ButtonKind.Destructive, text, onClick, modifier, icon, enabled, arming = false, armKey = null)

@Composable
fun QuietAnswerButton(text: String, onClick: () -> Unit, armKey: Any, modifier: Modifier = Modifier) =
    KitButton(ButtonKind.Quiet, text, onClick, modifier, icon = null, enabled = true, arming = true, armKey = armKey)

@Composable
fun measurePillWidth(text: String): Dp =
    measureWidestText(listOf(text), ReceptorTheme.type.smallMedium) + Dimens.pillInset * 2

@Composable
fun Pill(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    isFilled: Boolean = false,
    enabled: Boolean = true,
    isDimmed: Boolean = !enabled,
) {
    val interaction = remember { MutableInteractionSource() }
    val colours = if (isFilled) ButtonDefaults.buttonColors() else ButtonDefaults.filledTonalButtonColors()
    Button(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        modifier = modifier.focusRing(interaction, ReceptorShapes.full).swallowTapsUnless(enabled),
        enabled = enabled,
        colors = colours.withFullColourWhileDisabledIf(!isDimmed),
        elevation = null,
        contentPadding = PaddingValues(horizontal = Dimens.pillInset, vertical = Dimens.labelGap),
        interactionSource = interaction,
    ) { Text(text, textAlign = TextAlign.Center) }
}

enum class QuietEdge(internal val nudge: Dp) { NONE(0.dp), START(-QUIET_NUDGE), END(QUIET_NUDGE) }

@Composable
fun QuietButton(
    text: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    edge: QuietEdge = QuietEdge.NONE,
    contentPadding: PaddingValues = PaddingValues(horizontal = Dimens.inset, vertical = 12.dp),
) {
    val interaction = remember { MutableInteractionSource() }
    TextButton(
        onClick = onClick,
        shapes = ButtonDefaults.shapes(),
        modifier = modifier.offset(x = edge.nudge).focusRing(interaction, ReceptorShapes.full).swallowTapsUnless(enabled),
        enabled = enabled,
        contentPadding = contentPadding,
        interactionSource = interaction,
    ) { Text(text, textAlign = if (edge == QuietEdge.START) TextAlign.Start else TextAlign.Center) }
}

@Composable
fun QuietLinks(content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Column(Modifier.fillMaxWidth()) { content() }
}

@Composable
fun ButtonStack(modifier: Modifier = Modifier, content: @Composable () -> Unit) {
    androidx.compose.foundation.layout.Column(
        modifier.fillMaxWidth(),
        verticalArrangement = Arrangement.spacedBy(Dimens.stackGap),
    ) { content() }
}

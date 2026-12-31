package app.receptor.broker.ui

import androidx.activity.compose.PredictiveBackHandler
import androidx.compose.animation.AnimatedContent
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.Transition
import androidx.compose.animation.core.animate
import androidx.compose.animation.core.updateTransition
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.SaveableStateHolder
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import app.receptor.uikit.theme.ReceptorTheme
import app.receptor.uikit.theme.fadeMotion
import app.receptor.uikit.theme.moveMotion
import kotlin.coroutines.cancellation.CancellationException

@Composable
internal fun <T : Any> PageStack(
    pages: List<T>,
    getKey: (T) -> String,
    saved: SaveableStateHolder,
    canGoBack: Boolean,
    onBack: () -> Unit,
    isFading: (from: T, to: T) -> Boolean,
    overlay: @Composable (transition: Transition<T>, isDragging: Boolean) -> Unit = { _, _ -> },
    page: @Composable (T) -> Unit,
) {
    val reduce = ReceptorTheme.reduceMotion
    val fade = fadeMotion<Float>()
    val move = moveMotion<IntOffset>()
    val transition = updateTransition(pages.last(), label = "page")
    var progress by remember { mutableFloatStateOf(0f) }
    var commit by remember { mutableFloatStateOf(0f) }
    var skipsNextTransition by remember { mutableStateOf(false) }
    LaunchedEffect(getKey(transition.targetState)) { skipsNextTransition = false }
    PredictiveBackHandler(enabled = canGoBack) { events ->
        var isCommitted = false
        try {
            events.collect { progress = it.progress }
            isCommitted = true
            if (progress > 0f && !reduce) animate(0f, 1f, animationSpec = fade) { value, _ -> commit = value }
        } catch (e: CancellationException) {
            throw e
        } finally {
            if (isCommitted) {
                skipsNextTransition = progress > 0f && !reduce
                onBack()
            }
            progress = 0f
            commit = 0f
        }
    }
    Box(Modifier.fillMaxSize().background(ReceptorTheme.colors.bg)) {
        val beneath = if (progress > 0f) pages.dropLast(1).lastOrNull() else null
        val isBeneathInTransition = beneath != null && transition.isRunning && getKey(transition.currentState) == getKey(beneath)
        if (beneath != null && !isBeneathInTransition) {
            CompositionLocalProvider(LocalIsPreviewBeneath provides true) {
                saved.SaveableStateProvider(getKey(beneath)) { page(beneath) }
            }
        }
        Box(
            Modifier.fillMaxSize().graphicsLayer {
                if (progress > 0f) {
                    translationX = progress * 48.dp.toPx() + commit * 72.dp.toPx()
                    val scale = 1f - 0.08f * progress
                    scaleX = scale
                    scaleY = scale
                    alpha = 1f - commit
                    shape = RoundedCornerShape((28 * progress).dp)
                    clip = true
                }
            }.background(ReceptorTheme.colors.bg),
        ) {
            transition.AnimatedContent(
                transitionSpec = {
                    when {
                        skipsNextTransition -> EnterTransition.None togetherWith ExitTransition.None
                        isFading(initialState, targetState) -> fadeIn(fade) togetherWith fadeOut(fade)
                        else -> (slideInHorizontally(move) { it / 4 } + fadeIn(fade)) togetherWith (slideOutHorizontally(move) { -it / 4 } + fadeOut(fade))
                    }
                },
                contentKey = getKey,
            ) { shown -> saved.SaveableStateProvider(getKey(shown)) { page(shown) } }
        }
        overlay(transition, progress > 0f)
    }
}

package app.receptor.uikit.theme

import androidx.compose.animation.core.FiniteAnimationSpec
import androidx.compose.animation.core.snap
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.ReadOnlyComposable

@Composable
@ReadOnlyComposable
fun <T> moveMotion(): FiniteAnimationSpec<T> =
    if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.defaultSpatialSpec()

@Composable
@ReadOnlyComposable
fun <T> fadeMotion(): FiniteAnimationSpec<T> =
    if (LocalReduceMotion.current) snap() else MaterialTheme.motionScheme.defaultEffectsSpec()

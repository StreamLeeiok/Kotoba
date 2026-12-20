package app.kotoba

import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import dev.chrisbanes.haze.ExperimentalHazeApi
import dev.chrisbanes.haze.HazeInputScale
import dev.chrisbanes.haze.HazeState
import dev.chrisbanes.haze.HazeStyle
import dev.chrisbanes.haze.HazeTint
import dev.chrisbanes.haze.hazeEffect
import dev.chrisbanes.haze.hazeSource
import dev.chrisbanes.haze.rememberHazeState

// A separate backdrop per screen keeps the library out of the reader's glass.
@Composable
internal fun rememberGlass(enabled: Boolean): HazeState? {
    if (!enabled || Build.VERSION.SDK_INT < 31 || !LocalView.current.isHardwareAccelerated) return null
    return rememberHazeState(blurEnabled = true)
}

internal fun Modifier.glassSource(state: HazeState?): Modifier =
    if (state == null) this else hazeSource(state)

internal enum class Glass(val radius: Dp, val tint: Color, val solid: Color, val lift: Dp) {
    Dock(11.dp, Color(0x42FFF8E9), Paper, 10.dp),
    Bar(12.dp, Color(0x57FFFBF2), Paper, 5.dp),
    Switch(8.dp, Color(0x62F1DCC1), Margin, 0.dp),
    Menu(13.dp, Color(0x57FFF9EC), Paper, 6.dp);

    val style = HazeStyle(
        backgroundColor = Paper, tint = HazeTint(tint), blurRadius = radius,
        noiseFactor = .025f, fallbackTint = HazeTint(solid)
    )
}

private val sheen = Brush.verticalGradient(listOf(Color(0x36FFFFFF), Color(0x14FFDDAA)))
internal val glassEdge = Brush.verticalGradient(listOf(Color(0xFFFFFFFF), Color(0xA0DEC7A7)))
private val amber = Brush.verticalGradient(listOf(Color(0xD6FAE1B9), Color(0xCAEBC18A)))

internal fun Modifier.frost(state: HazeState?, surface: Glass, shape: Shape): Modifier =
    shadow(surface.lift, shape, clip = false, ambientColor = Brown, spotColor = Brown)
        .clip(shape).border(1.dp, glassEdge, shape).frostFill(state, surface)

// The effect precedes the foreground, so only the sampled content is blurred.
@OptIn(ExperimentalHazeApi::class)
internal fun Modifier.frostFill(state: HazeState?, surface: Glass): Modifier {
    val base = if (state == null) background(surface.solid)
    else hazeEffect(state, surface.style) { inputScale = HazeInputScale.Fixed(.5f) }
    return base.background(sheen)
}

internal fun Modifier.glassSelection(shape: Shape): Modifier =
    background(amber, shape).border(1.dp, Color(0xB0FFFFFF), shape)

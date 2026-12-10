package com.lagradost.quicknovel.ui.theme

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * PRESS "plate": the single surface primitive for the whole app.
 *
 * The old implementation was frosted glass — white overlays at 18–22% alpha,
 * gradient borders, blur. That is the look this redesign replaces. A plate is a
 * solid tonal step with a 1dp hairline edge and no transparency, so the app
 * reads as printed matter on an ink ground rather than a dashboard of glass.
 *
 * The name is kept because many call sites use it; the behaviour is what changed.
 */
fun Modifier.glassCard(
    shape: Shape = RoundedCornerShape(16.dp),
    backgroundColor: Color? = null,
    strokeColor: Color? = null,
    strokeWidth: Dp = 1.dp
): Modifier = composed {
    val scheme = MaterialTheme.colorScheme
    val requested = backgroundColor ?: scheme.surface
    // Flatten any leftover translucency onto the ground so nothing reads as glass.
    val resolvedBg = if (requested.alpha < 1f) requested.compositeOver(scheme.background) else requested
    val resolvedStroke = strokeColor ?: scheme.outline

    this
        .clip(shape)
        .background(resolvedBg)
        .border(strokeWidth, SolidColor(resolvedStroke), shape)
}

/** A plate one step above a plate: nested rows, sheet interiors. */
fun Modifier.plateRaised(
    shape: Shape = RoundedCornerShape(16.dp),
    strokeWidth: Dp = 1.dp
): Modifier = composed {
    val scheme = MaterialTheme.colorScheme
    this
        .clip(shape)
        .background(scheme.surfaceVariant)
        .border(strokeWidth, SolidColor(scheme.outline), shape)
}

/** The thin rule that separates mastheads and sections. Not a divider widget. */
@Composable
fun Rule(
    modifier: Modifier = Modifier,
    color: Color = MaterialTheme.colorScheme.outline,
    thickness: Dp = 1.dp
) {
    androidx.compose.foundation.layout.Box(
        modifier
            .fillMaxWidth()
            .height(thickness)
            .background(color)
    )
}

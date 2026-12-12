package com.lagradost.quicknovel.ui.settings

import android.content.Context
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.platform.LocalDensity
import androidx.preference.PreferenceManager
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ui.theme.QuickNovelTheme
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.ui.theme.VibePrefs
import com.lagradost.quicknovel.ui.theme.rememberAccentGradientBrush
import kotlin.math.roundToInt
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.BorderStroke
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.input.pointer.PointerInputChange
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.viewinterop.AndroidView


@Composable
fun ExpressiveSliderPreferenceCard(
    title: String,
    value: Int,
    min: Int,
    max: Int,
    valueSuffix: String,
    step: Int = 1,
    iconRes: Int,
    useRuler: Boolean = false,
    onValueChange: (Int) -> Unit
) {
    // Local live value state for smooth UI updates during drag
    var liveValue by remember(value) { mutableStateOf(value) }

    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glassCard(RoundedCornerShape(8.dp))
    ) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp)
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.SpaceBetween
            ) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(
                        painter = painterResource(id = iconRes),
                        contentDescription = title,
                        tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                        modifier = Modifier.size(24.dp)
                    )
                    Spacer(modifier = Modifier.width(16.dp))
                    Text(
                        text = title,
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = MaterialTheme.colorScheme.onSurface
                    )
                }
                
                // Glowing expressive float indicator
                Box(
                    modifier = Modifier
                        .glassCard(
                            shape = RoundedCornerShape(8.dp),
                            backgroundColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.15f),
                            strokeColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.4f),
                            strokeWidth = 0.5.dp
                        )
                        .padding(horizontal = 8.dp, vertical = 4.dp)
                ) {
                    Text(
                        text = "$liveValue$valueSuffix",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.onSurface,
                        fontWeight = FontWeight.Bold
                    )
                }
            }

            Spacer(modifier = Modifier.height(12.dp))

            if (useRuler) {
                TactileRulerSliderCompose(
                    value = value.toFloat(),
                    valueFrom = min.toFloat(),
                    valueTo = max.toFloat(),
                    stepSize = step.toFloat(),
                    onValueChangeLive = { 
                        liveValue = it.roundToInt()
                    },
                    onValueChangeFinished = {
                        onValueChange(it.roundToInt())
                    },
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(60.dp)
                )
            } else {
                // Premium Material 3 Expressive Slider with Horizontal Drag Scroll Safety
                PremiumExpressiveSlider(
                    value = value.toFloat(),
                    onValueChangeLive = { liveValue = it.roundToInt() },
                    onValueChangeFinished = { onValueChange(it.roundToInt()) },
                    valueRange = min.toFloat()..max.toFloat(),
                    step = step,
                    modifier = Modifier
                        .fillMaxWidth()
                        .height(40.dp)
                )
            }
        }
    }
}


@Composable
fun TactileRulerSliderCompose(
    value: Float,
    valueFrom: Float,
    valueTo: Float,
    stepSize: Float,
    onValueChangeLive: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
    modifier: Modifier = Modifier
) {
    AndroidView(
        factory = { context ->
            com.lagradost.quicknovel.ui.custom.TactileRulerSlider(context).apply {
                this.valueFrom = valueFrom
                this.valueTo = valueTo
                this.stepSize = stepSize
                this.value = value
                setOnValueChangeListener { _, newValue, fromUser ->
                    if (fromUser) {
                        onValueChangeLive(newValue)
                    }
                }
                setOnValueChangeFinishedListener { newValue ->
                    onValueChangeFinished(newValue)
                }
            }
        },
        update = { view ->
            view.valueFrom = valueFrom
            view.valueTo = valueTo
            view.stepSize = stepSize
            if (!view.isDragging()) {
                view.value = value
            }
        },
        modifier = modifier.height(60.dp)
    )
}


@Composable
fun PremiumExpressiveSlider(
    value: Float,
    onValueChangeLive: (Float) -> Unit,
    onValueChangeFinished: (Float) -> Unit,
    valueRange: ClosedRange<Float>,
    step: Int = 1,
    modifier: Modifier = Modifier
) {
    val density = LocalDensity.current
    val accentBrush = rememberAccentGradientBrush(accentColor = MaterialTheme.colorScheme.onBackground)
    var widthPx by remember { mutableStateOf(0f) }
    var isDragging by remember { mutableStateOf(false) }

    // Maintain local drag value so the slider updates at 120 FPS without SharedPreferences lag
    var dragValue by remember(value) { mutableStateOf(value) }

    val animatedThumbScale by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isDragging) 1.25f else 1.0f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioLowBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMediumLow
        ),
        label = "thumb_scale"
    )

    val animatedTrackHeight by androidx.compose.animation.core.animateFloatAsState(
        targetValue = if (isDragging) 16f else 12f,
        animationSpec = androidx.compose.animation.core.spring(
            dampingRatio = androidx.compose.animation.core.Spring.DampingRatioNoBouncy,
            stiffness = androidx.compose.animation.core.Spring.StiffnessMedium
        ),
        label = "track_height"
    )

    val rangeMin = valueRange.start
    val rangeMax = valueRange.endInclusive
    val rangeLength = rangeMax - rangeMin

    // Use dragValue when dragging, otherwise use the parent value
    val activeValue = if (isDragging) dragValue else value
    val proportion = if (rangeLength > 0f) {
        ((activeValue - rangeMin) / rangeLength).coerceIn(0f, 1f)
    } else {
        0f
    }

    val thumbSizeDp = 24.dp
    val thumbSizePx = with(density) { thumbSizeDp.toPx() }

    Box(
        modifier = modifier
            .fillMaxWidth()
            .height(40.dp)
            .onSizeChanged { widthPx = it.width.toFloat() }
            .pointerInput(valueRange, step, value) { // Re-bind pointerInput when range, step, or value changes
                detectHorizontalDragGestures(
                    onDragStart = { offset ->
                        isDragging = true
                        dragValue = value
                    },
                    onDragEnd = {
                        isDragging = false
                        val finalValue = if (step > 1) {
                            (Math.round(dragValue / step) * step).toFloat().coerceIn(rangeMin, rangeMax)
                        } else {
                            dragValue
                        }
                        onValueChangeFinished(finalValue)
                    },
                    onDragCancel = {
                        isDragging = false
                        val finalValue = if (step > 1) {
                            (Math.round(dragValue / step) * step).toFloat().coerceIn(rangeMin, rangeMax)
                        } else {
                            dragValue
                        }
                        onValueChangeFinished(finalValue)
                    },
                    onHorizontalDrag = { change: PointerInputChange, dragAmount: Float ->
                        change.consume()
                        val trackWidth = widthPx - thumbSizePx
                        if (trackWidth > 0) {
                            // Accumulate relative drag delta in value coordinates
                            val deltaValue = (dragAmount / trackWidth) * rangeLength
                            dragValue = (dragValue + deltaValue).coerceIn(rangeMin, rangeMax)
                            
                            val roundedValue = if (step > 1) {
                                (Math.round(dragValue / step) * step).toFloat().coerceIn(rangeMin, rangeMax)
                            } else {
                                dragValue
                            }
                            onValueChangeLive(roundedValue)
                        }
                    }
                )
            },
        contentAlignment = Alignment.CenterStart
    ) {
        // Inactive Track
        Box(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = thumbSizeDp / 2)
                .height(animatedTrackHeight.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.onSurface.copy(alpha = 0.12f))
        )

        // Active Track (Gradient)
        Box(
            modifier = Modifier
                .padding(horizontal = thumbSizeDp / 2)
                .fillMaxWidth(fraction = proportion)
                .height(animatedTrackHeight.dp)
                .clip(CircleShape)
                .background(accentBrush)
        )

        // Thumb
        val thumbOffsetPx = proportion * (widthPx - thumbSizePx)
        
        Box(
            modifier = Modifier
                .offset { IntOffset(x = thumbOffsetPx.roundToInt(), y = 0) }
                .size((24f * animatedThumbScale).dp)
                .shadow(
                    elevation = if (isDragging) 8.dp else 4.dp,
                    shape = CircleShape,
                    ambientColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    spotColor = MaterialTheme.colorScheme.onSurfaceVariant
                )
                .clip(CircleShape)
                .background(accentBrush)
                .border(2.dp, Color.White, CircleShape)
        )
    }
}



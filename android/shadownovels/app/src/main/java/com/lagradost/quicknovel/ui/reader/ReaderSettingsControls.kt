package com.lagradost.quicknovel.ui.reader

import android.content.res.ColorStateList
import android.os.Build
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.livedata.observeAsState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import com.lagradost.quicknovel.R
import com.lagradost.quicknovel.ReadActivityViewModel
import com.lagradost.quicknovel.ui.theme.glassCard
import com.lagradost.quicknovel.ui.ReadingType
import com.lagradost.quicknovel.shadowsync.ShadowSync
import kotlinx.coroutines.launch
import androidx.preference.PreferenceManager
import com.lagradost.quicknovel.ui.custom.TactileRulerSlider
import kotlin.math.roundToInt


@Composable
fun SettingsSwitchRow(
    text: String,
    isChecked: Boolean,
    onCheckedChange: (Boolean) -> Unit
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable { onCheckedChange(!isChecked) }
            .padding(vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = text,
            fontSize = 16.sp,
            color = MaterialTheme.colorScheme.onSurface,
            modifier = Modifier.weight(1f)
        )
        Switch(
            checked = isChecked,
            onCheckedChange = onCheckedChange,
            colors = SwitchDefaults.colors(
                checkedThumbColor = MaterialTheme.colorScheme.onBackground,
                checkedTrackColor = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.3f)
            )
        )
    }
}


@Composable
fun SettingsButton(
    text: String,
    iconRes: Int,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    colors: ButtonColors = ButtonDefaults.buttonColors(
        containerColor = MaterialTheme.colorScheme.surfaceVariant,
        contentColor = MaterialTheme.colorScheme.onSurface
    )
) {
    Button(
        onClick = onClick,
        modifier = modifier.fillMaxWidth(),
        colors = colors,
        shape = RoundedCornerShape(percent = 50)
    ) {
        Icon(
            painter = painterResource(id = iconRes),
            contentDescription = null,
            modifier = Modifier.size(20.dp)
        )
        Spacer(modifier = Modifier.width(8.dp))
        Text(text = text, fontSize = 14.sp)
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
            TactileRulerSlider(context).apply {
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
fun SettingsSliderRow(
    title: String,
    value: Float,
    valueFrom: Float,
    valueTo: Float,
    stepSize: Float,
    leftIcon: Int,
    rightIcon: Int,
    onValueChange: (Float) -> Unit
) {
    var liveValue by remember(value) { mutableStateOf(value) }
    
    Column(modifier = Modifier.padding(vertical = 8.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text(
                text = title,
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
            Text(
                text = if (stepSize >= 1f) liveValue.toInt().toString() else liveValue.toString(),
                fontSize = 14.sp,
                color = MaterialTheme.colorScheme.onSurface,
                fontWeight = FontWeight.Bold
            )
        }
        Spacer(modifier = Modifier.height(8.dp))
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.fillMaxWidth()
        ) {
            Icon(
                painter = painterResource(leftIcon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
            TactileRulerSliderCompose(
                value = value,
                valueFrom = valueFrom,
                valueTo = valueTo,
                stepSize = stepSize,
                onValueChangeLive = { liveValue = it },
                onValueChangeFinished = onValueChange,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp)
            )
            Icon(
                painter = painterResource(rightIcon),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
                modifier = Modifier.size(24.dp)
            )
        }
    }
}

// PC sync status/settings live in their own Settings category (Sync);
// the reader sheet only links there via its PC sync button.

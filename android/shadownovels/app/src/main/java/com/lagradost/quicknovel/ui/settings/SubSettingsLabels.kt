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
fun ActionPreferenceCard(
    title: String,
    summary: String,
    iconRes: Int,
    onClick: () -> Unit
) {
    Box(
        modifier = Modifier
            .fillMaxWidth()
            .glassCard(RoundedCornerShape(8.dp))
            .clickable(onClick = onClick)
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .padding(horizontal = 20.dp, vertical = 16.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Icon(
                painter = painterResource(id = iconRes),
                contentDescription = title,
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.7f),
                modifier = Modifier.size(24.dp)
            )

            Spacer(modifier = Modifier.width(16.dp))

            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = title,
                    style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold,
                    color = MaterialTheme.colorScheme.onSurface
                )
                if (summary.isNotEmpty()) {
                    Spacer(modifier = Modifier.height(4.dp))
                    Text(
                        text = summary,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.55f),
                        lineHeight = 14.sp
                    )
                }
            }

            Spacer(modifier = Modifier.width(12.dp))

            Icon(
                painter = painterResource(id = R.drawable.ic_baseline_arrow_forward_24),
                contentDescription = "Navigate icon",
                tint = MaterialTheme.colorScheme.onSurface.copy(alpha = 0.3f),
                modifier = Modifier.size(16.dp)
            )
        }
    }
}

// ─── Human Readable String Formatting Helpers ────────────────────────────────────


fun getBackgroundEffectLabel(context: Context, mode: String): String {
    return when (mode) {
        "none" -> "None"
        "noir" -> "Noir"
        "sepia" -> "Sepia"
        "blockify" -> "Blockify"
        "threshold" -> "Threshold"
        "edge_detection" -> "Edge Detection"
        "dots" -> "Dots"
        "dithering" -> "Dithering"
        "voronoi" -> "Voronoi"
        else -> mode
    }
}


fun getDetailScreenStyleLabel(style: String): String {
    return when (style) {
        "classic", "2" -> "Classic Layout"
        "modern", "1" -> "Modern Layout"
        else -> "Default Layout"
    }
}


fun getAuraPaletteLabel(palette: String): String {
    return when (palette) {
        "nebula" -> "Deep Nebula"
        "garden" -> "Zen Garden"
        "minimal" -> "Minimalist Earth"
        "shady" -> "Shadow"
        "browny" -> "Browny"
        else -> palette
    }
}


fun getIntervalLabel(hours: String): String {
    return when (hours) {
        "0" -> "Disabled"
        "1" -> "Every hour"
        "3" -> "Every 3 hours"
        "6" -> "Every 6 hours"
        "12" -> "Every 12 hours"
        "24" -> "Every 24 hours"
        else -> "Every $hours hours"
    }
}


fun getFontLabel(key: String): String {
    return when (key) {
        "productsans" -> "Product Sans"
        "comico" -> "Comico"
        "instrument_serif" -> "Instrument Serif"
        "manosque" -> "Manosque"
        "orbitron" -> "Orbitron"
        "skyscapers" -> "Skyscapers"
        "struggle" -> "Struggle"
        "typefesse_claire_obscure" -> "Typefesse Claire-Obscure"
        "typefesse_pleine" -> "Typefesse Pleine"
        "unique" -> "Unique"
        "nevis" -> "Nevis"
        "nightydemo" -> "Nighty Demo"
        "ostrich_sans_bold" -> "Ostrich Sans Bold"
        "ostrich_sans_inline" -> "Ostrich Sans Inline"
        "rude" -> "Rude"
        "shadowhand" -> "Shadow Hand"
        "alexandriaflf" -> "Alexandria FLF"
        else -> "System Default"
    }
}


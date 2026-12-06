package com.example.ui.components

import androidx.compose.animation.animateColorAsState
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.composed
import androidx.compose.ui.draw.scale
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp

/**
 * TV remote / D-Pad & keyboard focus highlight modifier.
 * Renders a crisp glowing broadcast cyan focus ring and gentle scale-up on Android TV / keyboard focus
 * while remaining completely clean on touch devices.
 */
fun Modifier.tvFocusable(
    enabled: Boolean = true,
    shape: Shape = RoundedCornerShape(14.dp),
    focusedScale: Float = 1.03f,
    borderWidth: Dp = 2.dp,
    onFocused: (() -> Unit)? = null
): Modifier = composed {
    var isFocused by remember { mutableStateOf(false) }
    val scale by animateFloatAsState(
        targetValue = if (isFocused) focusedScale else 1f,
        animationSpec = spring(stiffness = 450f),
        label = "tv_focus_scale"
    )
    val borderColor by animateColorAsState(
        targetValue = if (isFocused) MaterialTheme.colorScheme.primary else Color.Transparent,
        label = "tv_focus_border"
    )
    this
        .scale(scale)
        .border(width = borderWidth, color = borderColor, shape = shape)
        .onFocusChanged { state ->
            isFocused = state.isFocused
            if (state.isFocused) onFocused?.invoke()
        }
        .focusable(enabled = enabled)
}

@Composable
fun qualityBadgeColor(quality: String): Color {
    return when (quality.uppercase()) {
        "UHD_4K", "4K" -> MaterialTheme.colorScheme.secondary
        "FHD" -> MaterialTheme.colorScheme.primary
        "HD" -> MaterialTheme.colorScheme.tertiary
        else -> MaterialTheme.colorScheme.onSurfaceVariant
    }
}

fun qualityShortLabel(quality: String): String = when (quality.uppercase()) {
    "UHD_4K", "4K" -> "4K UHD"
    "FHD" -> "1080p"
    "HD" -> "HD"
    "SD" -> "SD"
    else -> quality
}

fun formatDurationClock(ms: Long): String {
    if (ms <= 0L) return "00:00"
    val totalSec = ms / 1000L
    val hours = totalSec / 3600L
    val minutes = (totalSec % 3600L) / 60L
    val seconds = totalSec % 60L
    return if (hours > 0) {
        String.format("%d:%02d:%02d", hours, minutes, seconds)
    } else {
        String.format("%02d:%02d", minutes, seconds)
    }
}

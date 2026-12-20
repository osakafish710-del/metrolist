package com.metrolist.shared.ui.settings

import androidx.compose.material3.ColorScheme
import androidx.compose.material3.surfaceColorAtElevation
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.unit.dp

/**
 * Hibiki card rows: near-white on the light lavender background, and a lifted
 * container (not white) on dark themes so rows stay readable there.
 */
fun ColorScheme.settingsRowContainerColor(pressed: Boolean = false): Color {
    val isLight = surface.luminance() > 0.5f
    val container =
        when {
            pressed && isLight -> surfaceContainerLow
            pressed -> surfaceContainerHighest
            isLight -> surfaceContainerLowest
            else -> surfaceContainerHigh
        }
    // Pure black collapses container tokens; tonal elevation retains the theme's surface tint.
    return if (container == background) surfaceColorAtElevation(if (pressed) 12.dp else 6.dp) else container
}

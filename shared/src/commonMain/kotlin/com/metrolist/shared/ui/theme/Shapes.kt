/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.shared.ui.theme

import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Shapes
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.metrolist.shared.settings.Settings

val MetrolistShapes =
    Shapes(
        extraSmall = RoundedCornerShape(12.dp),
        small = RoundedCornerShape(16.dp),
        medium = RoundedCornerShape(16.dp),
        large = RoundedCornerShape(20.dp),
        extraLarge = RoundedCornerShape(28.dp),
    )

private val LegacySmallThumbnailShape = RoundedCornerShape(10.dp)
private val EnhancedSmallThumbnailShape = RoundedCornerShape(10.dp)
private val LegacyThumbnailShape = RoundedCornerShape(12.dp)
private val EnhancedThumbnailShape = RoundedCornerShape(12.dp)
private val EnhancedGridCellShape = RoundedCornerShape(16.dp)
private val LegacyAlbumArtShape = RoundedCornerShape(16.dp)
private val EnhancedAlbumArtShape = RoundedCornerShape(16.dp)
private val LegacyGridCellShape = RoundedCornerShape(16.dp)

object ComponentShapes {
    val CardShape = RoundedCornerShape(16.dp)
    val BottomSheetShape = RoundedCornerShape(topStart = 32.dp, topEnd = 32.dp)
    val SmallThumbnailShape get() = uiEnhanced(LegacySmallThumbnailShape, EnhancedSmallThumbnailShape)
    val ThumbnailShape get() = uiEnhanced(LegacyThumbnailShape, EnhancedThumbnailShape)
    val AlbumArtShape get() = uiEnhanced(LegacyAlbumArtShape, EnhancedAlbumArtShape)
    val MenuExteriorShape = RoundedCornerShape(20.dp)
    val MenuGroupShape = RoundedCornerShape(16.dp)
    val MenuItemShape = RoundedCornerShape(8.dp)
    val SearchExteriorCornerRadius = 24.dp
    val SearchItemCornerRadius = 10.dp
}

fun <T> uiEnhanced(
    legacy: T,
    enhanced: T,
): T = if (Settings.shared.uiEnhancements) enhanced else legacy

fun gridCellShape(): RoundedCornerShape = uiEnhanced(LegacyGridCellShape, EnhancedGridCellShape)

fun gridCellInset(): Dp = 0.dp

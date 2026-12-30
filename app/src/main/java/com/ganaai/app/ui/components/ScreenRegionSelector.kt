package com.ganaai.app.ui.components

import android.graphics.Bitmap
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Crop
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.RadioButtonUnchecked
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import com.ganaai.app.screen.NormalizedRegion
import com.ganaai.app.screen.ScreenRegionMath
import com.ganaai.app.screen.SelectionMode
import com.ganaai.app.ui.theme.DuckYellow
import com.ganaai.app.ui.theme.HelmetBlue
import com.ganaai.app.ui.theme.HelmetBlueDark
import com.ganaai.app.ui.theme.HelmetBlueSoft
import com.ganaai.app.ui.theme.SlateMuted
import com.ganaai.app.ui.theme.SurfaceWhite

/**
 * Interactive screenshot preview supporting:
 * - Full screen analysis
 * - Drag-to-select rectangular region
 * - Drag-to-select circular region
 */
@Composable
fun ScreenRegionSelector(
    bitmap: Bitmap,
    mode: SelectionMode,
    selectedRegion: NormalizedRegion?,
    onModeChange: (SelectionMode) -> Unit,
    onRegionChanged: (NormalizedRegion?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val safeAspect = remember(bitmap) {
        val w = bitmap.width.coerceAtLeast(1).toFloat()
        val h = bitmap.height.coerceAtLeast(1).toFloat()
        (w / h).coerceIn(0.45f, 2.2f)
    }

    var dragStart by remember { mutableStateOf<Offset?>(null) }

    Column(modifier = modifier.fillMaxWidth()) {
        Row(
            horizontalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxWidth(),
        ) {
            SelectionModeChip(
                selected = mode == SelectionMode.FULL_SCREEN,
                label = "Full",
                icon = Icons.Rounded.Fullscreen,
                onClick = {
                    onModeChange(SelectionMode.FULL_SCREEN)
                    onRegionChanged(null)
                },
            )
            SelectionModeChip(
                selected = mode == SelectionMode.RECTANGLE,
                label = "Drag box",
                icon = Icons.Rounded.Crop,
                onClick = {
                    onModeChange(SelectionMode.RECTANGLE)
                    if (selectedRegion == null) {
                        onRegionChanged(NormalizedRegion(0.18f, 0.25f, 0.82f, 0.65f))
                    }
                },
            )
            SelectionModeChip(
                selected = mode == SelectionMode.CIRCLE,
                label = "Circle",
                icon = Icons.Rounded.RadioButtonUnchecked,
                onClick = {
                    onModeChange(SelectionMode.CIRCLE)
                    if (selectedRegion == null) {
                        onRegionChanged(NormalizedRegion(0.25f, 0.28f, 0.75f, 0.62f))
                    }
                },
            )
        }

        Spacer(modifier = Modifier.height(6.dp))
        Text(
            text = when (mode) {
                SelectionMode.FULL_SCREEN -> "The full captured screenshot will be sent after you confirm."
                SelectionMode.RECTANGLE -> "Drag anywhere on the image to select a rectangular region."
                SelectionMode.CIRCLE -> "Drag from the center outward to circle the area you want Pipo to inspect."
            },
            style = MaterialTheme.typography.labelSmall.copy(color = SlateMuted),
        )
        Spacer(modifier = Modifier.height(8.dp))

        Box(
            contentAlignment = Alignment.Center,
            modifier = Modifier
                .fillMaxWidth()
                .clip(RoundedCornerShape(14.dp))
                .background(Color(0xFF101824)),
        ) {
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .aspectRatio(safeAspect)
                    .pointerInput(mode) {
                        if (mode == SelectionMode.FULL_SCREEN) return@pointerInput
                        detectDragGestures(
                            onDragStart = { offset ->
                                val sx = (offset.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val sy = (offset.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                dragStart = Offset(sx, sy)
                                onRegionChanged(
                                    ScreenRegionMath.fromDragPoints(sx, sy, sx, sy, mode),
                                )
                            },
                            onDrag = { change, _ ->
                                change.consume()
                                val start = dragStart ?: return@detectDragGestures
                                val ex = (change.position.x / size.width.coerceAtLeast(1)).coerceIn(0f, 1f)
                                val ey = (change.position.y / size.height.coerceAtLeast(1)).coerceIn(0f, 1f)
                                onRegionChanged(
                                    ScreenRegionMath.fromDragPoints(start.x, start.y, ex, ey, mode),
                                )
                            },
                            onDragEnd = { dragStart = null },
                            onDragCancel = { dragStart = null },
                        )
                    },
            ) {
                if (!bitmap.isRecycled) {
                    Image(
                        bitmap = bitmap.asImageBitmap(),
                        contentDescription = "Captured screen preview",
                        contentScale = ContentScale.FillBounds,
                        modifier = Modifier.fillMaxSize(),
                    )
                }

                if (mode != SelectionMode.FULL_SCREEN && selectedRegion != null) {
                    Canvas(modifier = Modifier.fillMaxSize()) {
                        val leftPx = selectedRegion.left * size.width
                        val topPx = selectedRegion.top * size.height
                        val widthPx = selectedRegion.width * size.width
                        val heightPx = selectedRegion.height * size.height

                        // Dimmed outer guide scrim
                        drawRect(color = Color.Black.copy(alpha = 0.28f))

                        if (mode == SelectionMode.CIRCLE) {
                            drawOval(
                                color = DuckYellow,
                                topLeft = Offset(leftPx, topPx),
                                size = Size(widthPx, heightPx),
                                style = Stroke(width = 3.5.dp.toPx()),
                            )
                        } else {
                            drawRect(
                                color = DuckYellow,
                                topLeft = Offset(leftPx, topPx),
                                size = Size(widthPx, heightPx),
                                style = Stroke(width = 3.dp.toPx()),
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun SelectionModeChip(
    selected: Boolean,
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    onClick: () -> Unit,
) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label) },
        leadingIcon = {
            Icon(
                imageVector = icon,
                contentDescription = null,
                modifier = Modifier.size(16.dp),
            )
        },
        colors = FilterChipDefaults.filterChipColors(
            selectedContainerColor = HelmetBlueSoft,
            selectedLabelColor = HelmetBlueDark,
            selectedLeadingIconColor = HelmetBlueDark,
            containerColor = SurfaceWhite,
        ),
        border = FilterChipDefaults.filterChipBorder(
            enabled = true,
            selected = selected,
            selectedBorderColor = HelmetBlue,
        ),
    )
}

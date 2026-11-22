package com.lmarchery.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PointMode
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.lerp
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.lmarchery.core.model.NormalizedPoint
import com.lmarchery.core.model.target.TargetType
import com.lmarchery.core.scoring.grouping.SpatialCell
import com.lmarchery.core.scoring.grouping.SpatialDistribution
import com.lmarchery.core.scoring.grouping.SpatialGrid

internal enum class HeatmapMode(val label: String, val showImpacts: Boolean, val showCells: Boolean) {
    IMPACTS("Impacts réels", showImpacts = true, showCells = false),
    CELLS("Heatmap à cellules", showImpacts = false, showCells = true),
    BOTH("Impacts + heatmap", showImpacts = true, showCells = true),
}

internal enum class HeatmapMetric(val label: String, val read: (SpatialCell) -> Double?) {
    COUNT("Comptage", { it.frequency.count.toDouble() }),
    PERCENT("Pourcentage", { it.frequency.percentageOfRetained }),
    DENSITY("Densité", { it.impactsPerSquaredTargetRadius }),
    ;

    fun format(value: Double?): String = when {
        value == null -> "—"
        this == COUNT -> "${value.toInt()} impact(s)"
        this == PERCENT -> "${value.groupingNumber()} %"
        else -> "${value.groupingNumber()} impacts / r²"
    }
}

internal enum class HeatmapPalette(val label: String, val stops: List<Color>) {
    BLUE("Bleu", listOf(Color(0xffc8e9f1), Color(0xff69b5d1), Color(0xff2977a7), Color(0xff112e56))),
    VIOLET("Violet", listOf(Color(0xfff8e4f6), Color(0xffcc97cb), Color(0xff8c4b9f), Color(0xff36134b))),
    ;

    fun color(fraction: Float): Color {
        val scaled = fraction.coerceIn(0f, 1f) * stops.lastIndex
        val index = scaled.toInt().coerceAtMost(stops.lastIndex - 1)
        return lerp(stops[index], stops[index + 1], scaled - index)
    }
}

/** Cache display values and scan the shared grid once when the metric changes. */
internal class HeatmapField(val spatial: SpatialDistribution, metric: HeatmapMetric) {
    val grid: SpatialGrid get() = spatial.grid
    private val cells = DoubleArray(grid.columns * grid.rows) { index ->
        metric.read(spatial.cell(index % grid.columns, index / grid.columns)) ?: 0.0
    }
    val maximum = cells.max()

    fun value(column: Int, row: Int): Double = cells[row * grid.columns + column]
}

internal data class HeatmapCellIndex(val column: Int, val row: Int)
internal data class HeatmapSelectionKey(val scope: ExplorerScope, val slot: ArchiveSlot, val resolution: Int)

private fun TargetViewport.heatmapBounds() = Rect(
    center.x - radius, center.y - radius, center.x + radius, center.y + radius,
)

private fun cellAt(bounds: Rect, grid: SpatialGrid, at: Offset): HeatmapCellIndex? {
    if (at.x < bounds.left || at.x > bounds.right || at.y < bounds.top || at.y > bounds.bottom) return null
    val column = ((at.x - bounds.left) * grid.columns / bounds.width).toInt().coerceAtMost(grid.columns - 1)
    val row = ((at.y - bounds.top) * grid.rows / bounds.height).toInt().coerceAtMost(grid.rows - 1)
    return HeatmapCellIndex(column, row)
}

@Composable
internal fun HeatmapPlot(
    target: TargetType,
    points: List<NormalizedPoint>,
    field: HeatmapField,
    mode: HeatmapMode,
    maximum: Double,
    palette: HeatmapPalette,
    extent: Float,
    cellIndex: HeatmapCellIndex?,
    selectCell: (HeatmapCellIndex?) -> Unit,
    modifier: Modifier = Modifier,
) {
    val grid = field.grid
    val focusRequester = remember { FocusRequester() }
    val paletteState = rememberUpdatedState(palette)
    val selectionCallback = rememberUpdatedState(selectCell)
    val selected = cellIndex.takeIf { mode.showCells }
    val focusAndSelection = if (mode.showCells) Modifier
        .onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            val (dx, dy) = when (event.key) {
                Key.DirectionLeft -> -1 to 0
                Key.DirectionRight -> 1 to 0
                Key.DirectionUp -> 0 to -1
                Key.DirectionDown -> 0 to 1
                else -> return@onKeyEvent false
            }
            val current = cellIndex ?: HeatmapCellIndex(grid.columns / 2, grid.rows / 2)
            selectCell(HeatmapCellIndex((current.column + dx).coerceIn(0, grid.columns - 1),
                (current.row + dy).coerceIn(0, grid.rows - 1)))
            true
        }
        .focusRequester(focusRequester)
        .focusable()
        .pointerInput(field.spatial, extent) {
            detectTapGestures { at ->
                if (size.width > 0 && size.height > 0) {
                    val viewport = TargetViewport(size.width.toFloat(), size.height.toFloat(), extent)
                    val index = cellAt(viewport.heatmapBounds(), grid, at)
                    selectionCallback.value(index)
                    if (index != null) focusRequester.requestFocus()
                }
            }
        } else Modifier
    val cellSelection = rememberUpdatedState(selected)
    Spacer(modifier.background(Color(0xffedf0eb), RoundedCornerShape(8.dp))
        .semantics {
            contentDescription = "${mode.label} sur ${target.name}. ${field.spatial.counts.retainedImpactCount} impacts retenus." +
                if (mode.showCells) " Utilisez les flèches du clavier pour lire une cellule." else ""
        }
        .then(focusAndSelection)
        .drawWithCache {
            if (size.width <= 0f || size.height <= 0f) return@drawWithCache onDrawBehind {}
            val viewport = TargetViewport(size.width, size.height, extent)
            val bounds = viewport.heatmapBounds()
            val targetClip = Path().apply { addOval(bounds) }
            val cellSize = Size(bounds.width / grid.columns, bounds.height / grid.rows)
            val projected = if (mode.showImpacts) points.mapNotNull { point ->
                viewport.project(point)?.let { Offset(it.x, it.y) }
            } else emptyList()
            onDrawBehind {
                drawTargetFace(target, viewport, fillAlpha = if (mode.showCells) .22f else 1f)
                if (mode.showCells && maximum > 0.0) {
                    clipPath(targetClip) { drawCells(field, maximum, paletteState.value, bounds, cellSize) }
                    drawTargetFace(target, viewport, fillAlpha = 0f, outlineColor = Color(0xff152832).copy(alpha = .40f))
                }
                if (projected.isNotEmpty()) {
                    drawPoints(projected, PointMode.Points, Color.White, 6.dp.toPx(), StrokeCap.Round)
                    drawPoints(projected, PointMode.Points, Color(0xff152832), 3.5.dp.toPx(), StrokeCap.Round)
                }
                cellSelection.value?.let { index ->
                    val topLeft = Offset(bounds.left + index.column * cellSize.width, bounds.top + index.row * cellSize.height)
                    drawRect(Color.White, topLeft, cellSize, style = Stroke(3.dp.toPx()))
                    drawRect(Color(0xff152832), topLeft, cellSize, style = Stroke(1.dp.toPx()))
                }
            }
        })
    if (mode.showCells) {
        val cell = selected?.let { field.spatial.cell(it.column, it.row) }
        Text(if (selected == null || cell == null) "Sélectionnez une cellule pour lire ses valeurs."
            else "Cellule ${selected.column + 1}, ${selected.row + 1} · " +
                HeatmapMetric.entries.joinToString(" · ") { it.format(it.read(cell)) },
            style = MaterialTheme.typography.bodySmall)
    }
}

private fun DrawScope.drawCells(field: HeatmapField, maximum: Double, palette: HeatmapPalette, bounds: Rect, cellSize: Size) {
    for (row in 0 until field.grid.rows) {
        for (column in 0 until field.grid.columns) {
            val value = field.value(column, row)
            if (value <= 0.0) continue
            val topLeft = Offset(bounds.left + column * cellSize.width, bounds.top + row * cellSize.height)
            drawRect(palette.color((value / maximum).toFloat()), topLeft, cellSize)
            drawRect(Color.White.copy(alpha = .35f), topLeft, cellSize, style = Stroke(.6.dp.toPx()))
        }
    }
}

@Composable
internal fun HeatmapLegend(metric: HeatmapMetric, maximum: Double, palette: HeatmapPalette, resolution: Int, common: Boolean) {
    Text(if (common) "Échelle commune A et B · ${metric.label} · $resolution × $resolution"
        else "Échelle · ${metric.label} · $resolution × $resolution", style = MaterialTheme.typography.titleSmall)
    if (maximum > 0.0) {
        Spacer(Modifier.fillMaxWidth().height(12.dp).background(
            Brush.horizontalGradient(palette.stops), RoundedCornerShape(3.dp)))
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(metric.format(0.0), style = MaterialTheme.typography.bodySmall)
            Text(metric.format(maximum), style = MaterialTheme.typography.bodySmall)
        }
    } else {
        Text("Aucune cellule occupée.", style = MaterialTheme.typography.bodySmall)
    }
}

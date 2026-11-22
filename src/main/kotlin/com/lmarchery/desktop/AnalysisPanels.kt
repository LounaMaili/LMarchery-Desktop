package com.lmarchery.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.lmarchery.core.model.session.ArrowImpact
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.model.target.TargetType
import com.lmarchery.core.model.target.TargetZone
import com.lmarchery.core.scoring.grouping.EndGrouping
import com.lmarchery.core.scoring.grouping.GroupingMeasurements
import java.util.Locale
import kotlinx.coroutines.launch

private val plotInk = Color(0xff183e4b)
private val cancelledInk = Color(0xffae3245)
private val traceInk = Color(0xff6251a8)
private val validatedInk = Color(0xff17634f)
private val provisionalInk = Color(0xffa9681a)
private val groupingInk = Color(0xff006c60)

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun EndInspection(
    row: EndReading,
    grouping: EndGrouping? = null,
    display: GroupingDisplay = GroupingDisplay(),
    changeDisplay: ((GroupingDisplay) -> Unit)? = null,
    updatingPolicy: Boolean = false,
) {
    var selectedId by remember(row.end.uuid) { mutableStateOf(row.end.impacts.firstOrNull()?.uuid) }
    var showCancelled by remember(row.end.uuid) { mutableStateOf(true) }
    var showTraces by remember(row.end.uuid) { mutableStateOf(true) }
    var wideView by remember(row.end.uuid) { mutableStateOf(false) }
    var showMeanRadius by remember(row.end.uuid) { mutableStateOf(false) }
    val cancellations = remember(row.end) { row.end.cancellations.associateBy { it.impactUuid } }
    val visible = remember(row.end, showCancelled) {
        row.end.impacts.filter { showCancelled || it.uuid !in cancellations }.sortedBy { it.index }
    }
    val selected = visible.find { it.uuid == selectedId } ?: visible.firstOrNull()
    val extent = if (wideView) 2f else 1.2f
    val outside = visible.count { kotlin.math.abs(it.point.x) > extent || kotlin.math.abs(it.point.y) > extent }
    Panel {
        Text("Blason et impacts", style = MaterialTheme.typography.titleMedium)
        Text("${row.configuration.targetType.name} · ${row.configuration.targetType.diameterCm} cm")
        FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(showCancelled, { showCancelled = it })
                Text("Annulés (${cancellations.size})")
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(showTraces, { showTraces = it })
                Text("Traces de la flèche sélectionnée")
            }
            if (grouping?.normalized?.dispersion != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(showMeanRadius, { showMeanRadius = it })
                    Text("Tracer le rayon moyen")
                }
            }
        }
        Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
            TargetPlot(row.configuration.targetType, visible, cancellations.keys, selected?.uuid, showTraces, extent,
                Modifier.widthIn(max = 420.dp).fillMaxWidth().aspectRatio(1f),
                grouping = grouping?.normalized, showMeanRadius = showMeanRadius) { selectedId = it }
        }
        Text("Point numéroté : position actuelle · Croix rouge : annulé · Pointillé violet : repositionnement",
            style = MaterialTheme.typography.bodySmall)
        Text("Centre (0, 0) · bord de rayon 1 · x vers la droite, y vers le bas",
            style = MaterialTheme.typography.bodySmall)
        grouping?.normalized?.center?.let { center ->
            val outsideFrame = kotlin.math.abs(center.x) > extent || kotlin.math.abs(center.y) > extent
            Text(if (outsideFrame) "Centre moyen hors cadre. Ses coordonnées figurent dans les mesures."
                else "Losange vert · centre moyen. Trait pointillé · décalage depuis le centre du blason." +
                    if (showMeanRadius && grouping.normalized.dispersion != null) " Cercle pointillé · rayon moyen." else "",
                style = MaterialTheme.typography.bodySmall)
        }
        TextButton(onClick = { wideView = !wideView }) {
            Text(if (wideView) "Recentrer sur le blason" else "Élargir la vue (rayon 2)")
        }
        if (outside > 0) Text("$outside impact(s) hors cadre : coordonnées consultables ci-dessous.",
            color = MaterialTheme.colorScheme.error)
        if (visible.isEmpty()) Text("Aucun impact à afficher avec ce filtre.")
        LazyRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            items(visible, key = { it.uuid }) { impact ->
                FilterChip(selected = impact.uuid == selected?.uuid, onClick = { selectedId = impact.uuid },
                    label = { Text("#${impact.index} · ${impact.scoreLabel()}" +
                        if (impact.uuid in cancellations) " · annulée" else "") })
            }
        }
        if (showTraces && selected?.repositions?.any { change ->
            listOf(change.previousPoint, change.newPoint).any { kotlin.math.abs(it.x) > extent || kotlin.math.abs(it.y) > extent }
        } == true) Text("Certaines traces sortent du cadre ; leurs coordonnées restent consultables dans l’historique.",
            style = MaterialTheme.typography.bodySmall)
        selected?.let { ImpactRow(it, cancellations[it.uuid]) }
        if (changeDisplay != null) {
            HorizontalDivider()
            Text("Mesures du groupement", style = MaterialTheme.typography.titleMedium)
            GroupingControls(display, changeDisplay, updatingPolicy)
            if (grouping == null) LinearProgressIndicator(Modifier.fillMaxWidth())
            else GroupingDetails(grouping, display.unit)
        }
    }
}

@Composable
internal fun TargetPlot(
    target: TargetType,
    impacts: List<ArrowImpact>,
    cancelled: Set<String>,
    selectedId: String?,
    showTraces: Boolean,
    extent: Float,
    modifier: Modifier = Modifier,
    grouping: GroupingMeasurements? = null,
    showMeanRadius: Boolean = false,
    select: (String) -> Unit = {},
) {
    val measurer = rememberTextMeasurer()
    Canvas(modifier.background(Color(0xfff1f3ee), RoundedCornerShape(8.dp))
        .semantics { contentDescription = "Blason ${target.name}, ${impacts.size} impacts. Sélection également disponible dans la liste des flèches." }
        .pointerInput(impacts, selectedId, extent) {
            detectTapGestures { at ->
                if (size.width > 0 && size.height > 0) {
                    TargetViewport(size.width.toFloat(), size.height.toFloat(), extent)
                        .pick(impacts, PlotPoint(at.x, at.y), 16.dp.toPx(), selectedId)?.let(select)
                }
            }
        }) {
        if (size.width <= 0 || size.height <= 0) return@Canvas
        val viewport = TargetViewport(size.width, size.height, extent)
        val center = Offset(viewport.center.x, viewport.center.y)
        drawTargetFace(target, viewport)
        if (grouping != null) clipRect { drawGrouping(grouping, viewport, center, showMeanRadius) }
        val selected = impacts.find { it.uuid == selectedId }
        if (showTraces && selected != null) {
            selected.repositions.forEach { change ->
                // Out-of-frame coordinates stay in the textual evidence, never projected onto the edge.
                val from = viewport.project(change.previousPoint)
                val to = viewport.project(change.newPoint)
                if (from != null && to != null) {
                    drawLine(traceInk, Offset(from.x, from.y), Offset(to.x, to.y), 2.dp.toPx(),
                        pathEffect = PathEffect.dashPathEffect(floatArrayOf(5.dp.toPx(), 4.dp.toPx())))
                }
                if (from != null) drawCircle(traceInk, 6.dp.toPx(), Offset(from.x, from.y), style = Stroke(2.dp.toPx()))
            }
        }
        // Draw selection last so coincident points remain legible; repeated clicks cycle through candidates.
        impacts.sortedBy { it.uuid == selectedId }.forEach { impact ->
            val point = viewport.project(impact.point) ?: return@forEach
            val at = Offset(point.x, point.y)
            val radius = if (impact.uuid == selectedId) 12.dp.toPx() else 10.dp.toPx()
            val color = if (impact.uuid in cancelled) cancelledInk else plotInk
            if (impact.uuid == selectedId) drawCircle(Color.White, radius + 3.dp.toPx(), at)
            drawCircle(color, radius, at)
            val label = measurer.measure(impact.index.toString(), TextStyle(color = Color.White, fontSize = 11.sp))
            drawText(label, topLeft = Offset(at.x - label.size.width / 2f, at.y - label.size.height / 2f))
            if (impact.uuid in cancelled) {
                val d = radius + 3.dp.toPx()
                drawLine(cancelledInk, at + Offset(-d, -d), at + Offset(d, d), 2.dp.toPx())
                drawLine(cancelledInk, at + Offset(-d, d), at + Offset(d, -d), 2.dp.toPx())
            }
        }
    }
}

internal fun DrawScope.drawTargetFace(
    target: TargetType,
    viewport: TargetViewport,
    fillAlpha: Float = 1f,
    outlineColor: Color = Color(0xff444444),
) {
    val center = Offset(viewport.center.x, viewport.center.y)
    val zones = target.zones.sortedByDescending { it.outerRadiusNormalized }
    for (zone in zones) {
        val radius = viewport.radius * zone.outerRadiusNormalized
        if (fillAlpha > 0f) drawCircle(zone.displayColor(), radius, center, alpha = fillAlpha)
        drawCircle(outlineColor, radius, center, style = Stroke(1.dp.toPx()))
    }
    if (target.xRingEnabled) {
        drawCircle(if (outlineColor.alpha == 1f) Color.DarkGray else outlineColor,
            target.innerTenRadiusNormalized * viewport.radius, center,
            style = Stroke(1.dp.toPx(), pathEffect = PathEffect.dashPathEffect(floatArrayOf(4.dp.toPx(), 3.dp.toPx()))))
    }
}

private fun DrawScope.drawGrouping(
    measurements: GroupingMeasurements,
    viewport: TargetViewport,
    targetCenter: Offset,
    showMeanRadius: Boolean,
) {
    val mean = measurements.center ?: return
    val projected = viewport.project(mean.x, mean.y) ?: return
    val center = Offset(projected.x, projected.y)
    val dash = PathEffect.dashPathEffect(floatArrayOf(6.dp.toPx(), 4.dp.toPx()))
    drawLine(Color.White, targetCenter, center, 4.dp.toPx())
    drawLine(groupingInk, targetCenter, center, 2.dp.toPx(), pathEffect = dash)
    if (showMeanRadius) {
        val pixels = measurements.dispersion?.meanRadius?.times(viewport.radius)
        // A radius spanning more than this viewport cannot intersect the visible frame.
        if (pixels != null && pixels > 0.0 && pixels <= size.maxDimension * 2.0) {
            drawCircle(Color.White, pixels.toFloat(), center, style = Stroke(4.dp.toPx()))
            drawCircle(groupingInk, pixels.toFloat(), center, style = Stroke(2.dp.toPx(), pathEffect = dash))
        }
    }
    val arm = 20.dp.toPx()
    val diamond = Path().apply {
        moveTo(center.x, center.y - arm)
        lineTo(center.x + arm, center.y)
        lineTo(center.x, center.y + arm)
        lineTo(center.x - arm, center.y)
        close()
    }
    drawPath(diamond, Color.White, style = Stroke(5.dp.toPx()))
    drawPath(diamond, groupingInk, style = Stroke(2.5.dp.toPx()))
}

internal fun TargetZone.displayColor(): Color {
    val hex = colorHex?.removePrefix("#")
    if (colorHex?.startsWith("#") == true && hex != null && hex.matches(Regex("[0-9a-fA-F]{6}|[0-9a-fA-F]{8}"))) {
        val argb = hex.toLong(16) or if (hex.length == 6) 0xff000000L else 0L
        return Color(argb)
    }
    return when (colorName.lowercase(Locale.ROOT)) {
        "yellow", "jaune" -> Color(0xffffd648)
        "red", "rouge" -> Color(0xffed4750)
        "blue", "bleu" -> Color(0xff419edb)
        "black", "noir" -> Color(0xff252525)
        "white", "blanc" -> Color.White
        else -> Color(0xffcccccc)
    }
}

@Composable
internal fun ProgressPanel(analysis: SessionAnalysis, selectEnd: (String) -> Unit) {
    if (analysis.ends.isEmpty()) return
    var groupIndex by remember(analysis) { mutableStateOf(0) }
    val group = analysis.summary.groups[groupIndex]
    val ends = remember(analysis, groupIndex) { analysis.ends.filter { it.configuration == group.configuration } }
    val frequencies = remember(ends) { validatedScoreDistribution(ends) }
    val endStrip = key(group.configuration) { rememberLazyListState() }
    Panel {
        Text("Progression des volées", style = MaterialTheme.typography.titleMedium)
        if (analysis.heterogeneous) {
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                itemsIndexed(analysis.summary.groups) { index, _ ->
                    FilterChip(selected = groupIndex == index, onClick = { groupIndex = index },
                        label = { Text("Configuration ${index + 1}") })
                }
            }
        }
        Text(group.configuration.shortLabel(), style = MaterialTheme.typography.bodyMedium)
        Text(group.configuration.editionLabel(), style = MaterialTheme.typography.bodySmall)
        Text("0–100 % du maximum des flèches actives de chaque volée. Annulations exclues.",
            style = MaterialTheme.typography.bodySmall)
        Text("Vert : validée · Ocre : provisoire · Sélectionnez une volée pour consulter son blason.",
            style = MaterialTheme.typography.bodySmall)
        LazyRow(state = endStrip, horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
            items(ends, key = { it.end.uuid }) { row ->
                val percentage = row.totals.percentageOfRecordedArrows
                val validated = row.end.status == EndStatus.VALIDATED
                Surface(onClick = { selectEnd(row.end.uuid) }, color = Color(0xfff5f6f2),
                    shape = RoundedCornerShape(6.dp), modifier = Modifier.width(98.dp)) {
                    Column(Modifier.padding(8.dp), horizontalAlignment = Alignment.CenterHorizontally) {
                        Text("#${row.end.index}", style = MaterialTheme.typography.titleSmall)
                        Box(Modifier.height(100.dp).fillMaxWidth(), contentAlignment = Alignment.BottomCenter) {
                            Box(Modifier.width(34.dp).height(((percentage ?: 0.0) * .9).toFloat().dp)
                                .background(if (validated) validatedInk else provisionalInk, RoundedCornerShape(topStart = 4.dp, topEnd = 4.dp)))
                        }
                        Text(percentage?.let { String.format(Locale.FRANCE, "%.1f %%", it) } ?: "—")
                        Text("${row.totals.score} pts", style = MaterialTheme.typography.bodySmall)
                        Text("${row.totals.impactCount} fl. actives", style = MaterialTheme.typography.bodySmall)
                        Text(if (validated) "Validée" else "Provisoire", style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
        }
        ProgressionNavigation(endStrip, ends.lastIndex)
        Text("— : aucune flèche active ; les volées vides ne deviennent pas un score à 0 %.",
            style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        Text("Répartition des scores finaux · volées validées", style = MaterialTheme.typography.titleSmall)
        Text("X inclus dans sa valeur de score. Même configuration que le graphique.", style = MaterialTheme.typography.bodySmall)
        if (frequencies.isEmpty()) Text("Aucune flèche active validée pour cette configuration.")
        val maximum = frequencies.maxOfOrNull { it.count } ?: 1L
        frequencies.forEach { bucket ->
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(if (bucket.score == 0) "M · 0" else bucket.score.toString(), Modifier.widthIn(min = 50.dp))
                Box(Modifier.weight(1f).height(12.dp).background(Color(0xffedf1eb))) {
                    Box(Modifier.fillMaxHeight().fillMaxWidth(bucket.count.toFloat() / maximum).background(validatedInk))
                }
                Text(bucket.count.toString(), Modifier.widthIn(min = 30.dp))
            }
        }
    }
}

@Composable
internal fun ProgressionNavigation(state: LazyListState, lastIndex: Int) {
    if (state.canScrollForward || state.canScrollBackward) {
        val scope = rememberCoroutineScope()
        fun scrollTo(index: Int) {
            scope.launch { state.scrollToItem(index.coerceIn(0, lastIndex)) }
        }
        fun page(direction: Int) {
            val step = (state.layoutInfo.visibleItemsInfo.size - 1).coerceAtLeast(1)
            scrollTo(state.firstVisibleItemIndex + direction * step)
        }
        Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
            TextButton(enabled = state.canScrollBackward, onClick = { scrollTo(0) }) { Text("Début") }
            TextButton(enabled = state.canScrollBackward, onClick = { page(-1) }) { Text("Précédentes") }
            TextButton(enabled = state.canScrollForward, onClick = { page(1) }) { Text("Suivantes") }
            TextButton(enabled = state.canScrollForward, onClick = { scrollTo(lastIndex) }) { Text("Fin") }
        }
    }
}

internal fun ArrowImpact.scoreLabel(): String = when {
    isX -> "X ($scoreFinal)"
    isMiss -> "M"
    else -> "$scoreFinal pts"
}

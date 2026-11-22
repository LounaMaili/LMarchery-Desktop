package com.lmarchery.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.lmarchery.core.scoring.grouping.EndGrouping
import com.lmarchery.core.scoring.grouping.EndGroupingSeries
import com.lmarchery.core.scoring.grouping.GroupingMeasurements
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy
import com.lmarchery.core.scoring.grouping.GroupingUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.util.Locale
import kotlin.math.abs

internal data class GroupingDisplay(
    val missPolicy: GroupingMissPolicy = GroupingMissPolicy.INCLUDE_MISSES,
    val unit: GroupingUnit = GroupingUnit.NORMALIZED,
)

internal enum class GroupingMeasure(
    val label: String,
    val read: (GroupingMeasurements) -> Double?,
    val signed: Boolean = false,
) {
    CENTER_DISTANCE("Distance au centre du blason", { it.center?.distanceFromTargetCenter }),
    CENTER_X("Décalage horizontal", { it.center?.x }, signed = true),
    CENTER_Y("Décalage vertical", { it.center?.y }, signed = true),
    SPREAD_X("Écart-type horizontal", { it.dispersion?.standardDeviationX }),
    SPREAD_Y("Écart-type vertical", { it.dispersion?.standardDeviationY }),
    MEAN_RADIUS("Rayon moyen", { it.dispersion?.meanRadius }),
    DIAMETER("Diamètre maximal", { it.dispersion?.diameter }),
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun GroupingControls(display: GroupingDisplay, change: (GroupingDisplay) -> Unit, updating: Boolean) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalArrangement = Arrangement.Center) {
        val include = display.missPolicy == GroupingMissPolicy.INCLUDE_MISSES
        FilterChip(selected = include, onClick = {
            change(display.copy(missPolicy = if (include) GroupingMissPolicy.EXCLUDE_MISSES else GroupingMissPolicy.INCLUDE_MISSES))
        }, enabled = !updating, label = { Text(if (include) "M actifs inclus" else "M actifs exclus") })
        GroupingChoice("Unités", GroupingUnit.entries, display.unit, { it.label }, enabled = !updating) {
            change(display.copy(unit = it))
        }
    }
}

@Composable
internal fun GroupingDetails(result: EndGrouping, unit: GroupingUnit) {
    val values = result.measurementsIn(unit)
    Text(result.counts(), style = MaterialTheme.typography.bodyMedium)
    if (values.center == null) {
        Text("Aucun impact retenu. Les mesures sont indisponibles.", style = MaterialTheme.typography.bodySmall)
    } else if (values.dispersion == null) {
        Text("La dispersion demande au moins deux impacts.", style = MaterialTheme.typography.bodySmall)
    }
    Text("Centrage", style = MaterialTheme.typography.titleSmall)
    val center = values.center
    Text("Centre moyen (x, y) · (${center?.x.groupingNumber()}, ${center?.y.groupingNumber()}) ${unit.symbol}")
    for (metric in listOf(GroupingMeasure.CENTER_X, GroupingMeasure.CENTER_Y, GroupingMeasure.CENTER_DISTANCE)) {
        Text("${metric.label} · ${metric.read(values).withUnit(unit)}")
    }
    Text("Dispersion", style = MaterialTheme.typography.titleSmall)
    for (metric in listOf(GroupingMeasure.SPREAD_X, GroupingMeasure.SPREAD_Y, GroupingMeasure.MEAN_RADIUS, GroupingMeasure.DIAMETER)) {
        Text("${metric.label} · ${metric.read(values).withUnit(unit)}")
    }
    UnitNote(unit)
}

@Composable
internal fun GroupingProgressPanel(
    groupings: SessionGroupings?,
    display: GroupingDisplay,
    changeDisplay: (GroupingDisplay) -> Unit,
    updatingPolicy: Boolean,
    openEnd: (String) -> Unit,
) {
    Panel {
        Text("Progression des groupements", style = MaterialTheme.typography.titleMedium)
        GroupingControls(display, changeDisplay, updatingPolicy)
        var selected by remember { mutableIntStateOf(0) }
        var measure by remember { mutableStateOf(GroupingMeasure.CENTER_DISTANCE) }
        if (groupings == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Panel
        }
        val series = groupings.series[selected]
        val labels = remember(groupings) { configurationLabels(groupings.series.map { it.configuration }) }
        if (groupings.series.size > 1) {
            GroupingChoice("Série", groupings.series.indices.toList(), selected, {
                val choice = groupings.series[it]
                "${labels.getValue(choice.configuration)} · ${choice.status.label()}"
            }) { selected = it }
        } else Text("${labels.getValue(series.configuration)} · ${series.status.label()}")
        Text(series.configuration.editionLabel(), style = MaterialTheme.typography.bodySmall)
        GroupingChoice("Mesure", GroupingMeasure.entries, measure, { it.label }) { measure = it }
        val maximum = measureMaximum(series, null, measure)
        val timeline = key(series.configuration, series.status) { rememberLazyListState() }
        LazyRow(state = timeline, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(series.ends, key = { it.endUuid }) { end ->
                GroupingValue("Volée ${end.endIndex}", end, display.unit, measure, maximum, Modifier.width(158.dp), openEnd)
            }
        }
        ProgressionNavigation(timeline, series.ends.lastIndex)
        UnitNote(display.unit)
    }
}

@Composable
internal fun GroupingComparisonPanel(
    scopes: List<ComparedGroupingSeries>?,
    display: GroupingDisplay,
    changeDisplay: (GroupingDisplay) -> Unit,
    updatingPolicy: Boolean = false,
    openEnd: (ComparisonSeat, String) -> Unit,
) {
    Panel {
        Text("Comparaison des groupements", style = MaterialTheme.typography.titleMedium)
        GroupingControls(display, changeDisplay, updatingPolicy)
        var selected by remember { mutableIntStateOf(0) }
        var measure by remember { mutableStateOf(GroupingMeasure.CENTER_DISTANCE) }
        if (scopes == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
            return@Panel
        }
        if (scopes.isEmpty()) {
            Text("Aucun statut commun pour cette configuration. Les mesures restent dans chaque séance.")
            return@Panel
        }
        val series = scopes[selected]
        if (scopes.size > 1) {
            GroupingChoice("Statut", scopes.indices.toList(), selected, { scopes[it].status.label() }) { selected = it }
        }
        Text("${series.left.configuration.shortLabel()} · ${series.status.label()}")
        Text(series.left.configuration.editionLabel(), style = MaterialTheme.typography.bodySmall)
        GroupingChoice("Mesure", GroupingMeasure.entries, measure, { it.label }) { measure = it }
        Text("Échelle commune aux deux séances. Les volées sont alignées par index et statut.",
            style = MaterialTheme.typography.bodySmall)
        val maximum = measureMaximum(series.left, series.right, measure)
        val timeline = key(series.status) { rememberLazyListState() }
        LazyRow(state = timeline, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(series.ends, key = { it.index }) { row ->
                Column(Modifier.width(160.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Volée ${row.index}", style = MaterialTheme.typography.titleSmall)
                    for (seat in ComparisonSeat.entries) {
                        val end = if (seat == ComparisonSeat.A) row.left else row.right
                        GroupingValue("Séance $seat", end, display.unit, measure, maximum, Modifier.fillMaxWidth()) {
                            openEnd(seat, it)
                        }
                    }
                }
            }
        }
        ProgressionNavigation(timeline, series.ends.lastIndex)
        UnitNote(display.unit)
    }
}

@Composable
private fun measureMaximum(first: EndGroupingSeries, second: EndGroupingSeries?, measure: GroupingMeasure): Double? {
    val maximum by key(first, second, measure) {
        produceState<Double?>(null) {
            value = withContext(Dispatchers.Default) {
                groupingMaximum(first.ends.asSequence() + second?.ends.orEmpty().asSequence(), measure)
            }
        }
    }
    return maximum
}

@Composable
internal fun GroupingValue(
    title: String,
    end: EndGrouping?,
    unit: GroupingUnit,
    measure: GroupingMeasure,
    maximum: Double?,
    modifier: Modifier,
    openEnd: (String) -> Unit,
) {
    val minimumHeight = 126.dp
    if (end == null) {
        Column(modifier.heightIn(min = minimumHeight).padding(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text("Volée absente", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    Surface(onClick = { openEnd(end.endUuid) }, modifier = modifier, color = Color(0xfff3f5f0), shape = RoundedCornerShape(6.dp)) {
        Column(Modifier.heightIn(min = minimumHeight).padding(8.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            val value = remember(end, unit, measure) { measure.read(end.measurementsIn(unit)) }
            Text(value.withUnit(unit), style = MaterialTheme.typography.bodyMedium)
            val normalized = measure.read(end.normalized)
            if (normalized != null && maximum != null) {
                val fraction = if (maximum > 0.0) normalized / maximum else 0.0
                MeasureBar(fraction.toFloat(), measure.signed)
            } else Spacer(Modifier.height(8.dp))
            Text(end.counts(), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MeasureBar(fraction: Float, signed: Boolean) {
    Canvas(Modifier.fillMaxWidth().height(8.dp)) {
        val origin = if (signed) size.width / 2f else 0f
        val end = origin + fraction * (if (signed) size.width / 2f else size.width)
        drawLine(Color(0xffd6e1d9), Offset(0f, center.y), Offset(size.width, center.y), 3.dp.toPx())
        drawLine(Color(0xff136753), Offset(origin, center.y), Offset(end, center.y), 4.dp.toPx())
        if (signed) drawLine(Color(0xff536a64), Offset(origin, 0f), Offset(origin, size.height), 1.dp.toPx())
    }
}

@Composable
internal fun <T> GroupingChoice(
    label: String,
    choices: List<T>,
    selected: T,
    describe: (T) -> String,
    enabled: Boolean = true,
    choose: (T) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    Box(Modifier.widthIn(max = 520.dp), contentAlignment = Alignment.CenterStart) {
        OutlinedButton(onClick = { open = true }, enabled = enabled) {
            Text("$label · ${describe(selected)}", maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
        DropdownMenu(open, { open = false }) {
            choices.forEach { choice ->
                DropdownMenuItem(text = { Text(describe(choice)) }, onClick = {
                    choose(choice)
                    open = false
                })
            }
        }
    }
}

@Composable
internal fun UnitNote(unit: GroupingUnit) {
    Text(if (unit == GroupingUnit.NORMALIZED) "r = rayon du blason · — = mesure indisponible"
        else "Distances sur le blason nominal · — = mesure indisponible", style = MaterialTheme.typography.bodySmall)
}

private fun EndGrouping.counts() = "$impactCount impact(s) · M inclus $includedMissCount · M exclus $excludedMissCount"

internal val GroupingUnit.label: String get() = when (this) {
    GroupingUnit.NORMALIZED -> "Normalisées (r)"
    GroupingUnit.CENTIMETERS -> "Centimètres (cm)"
    GroupingUnit.MILLIMETERS -> "Millimètres (mm)"
}

internal val GroupingUnit.symbol: String get() = when (this) {
    GroupingUnit.NORMALIZED -> "r"
    GroupingUnit.CENTIMETERS -> "cm"
    GroupingUnit.MILLIMETERS -> "mm"
}

internal fun Double?.withUnit(unit: GroupingUnit): String = if (this == null) "—" else "${groupingNumber()} ${unit.symbol}"

/** Formatting only. A nonzero representable length never becomes a displayed zero. */
internal fun Double?.groupingNumber(): String = when {
    this == null -> "—"
    this == 0.0 -> "0"
    abs(this) < 0.001 || abs(this) >= 1_000_000 -> String.format(Locale.FRANCE, "%.3e", this)
    else -> String.format(Locale.FRANCE, "%.3f", this).trimEnd('0').trimEnd(',')
}

internal fun groupingMaximum(ends: Sequence<EndGrouping>, measure: GroupingMeasure): Double =
    ends.mapNotNull { measure.read(it.normalized)?.let(::abs) }.maxOrNull() ?: 0.0

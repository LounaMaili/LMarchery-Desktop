package com.lmarchery.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.lmarchery.core.model.session.EndConfiguration
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy
import com.lmarchery.core.scoring.grouping.GroupingUnit
import com.lmarchery.core.scoring.grouping.SelectionGrouping
import com.lmarchery.core.scoring.grouping.SpatialDistribution
import com.lmarchery.core.scoring.grouping.SpatialFrequency
import com.lmarchery.core.scoring.grouping.SpatialSector
import com.lmarchery.core.scoring.mixed.MixedScoringException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

internal const val DEFAULT_HEATMAP_RESOLUTION = 16
private val heatmapResolutions = listOf(8, DEFAULT_HEATMAP_RESOLUTION, 32, 64)

@Composable
internal fun ExplorerGlobalResults(
    applied: AppliedExploration,
    state: ExplorerViewState,
    labels: Map<EndConfiguration, String>,
) {
    val result = applied.result
    val series = result.series.getOrNull(state.seriesIndex) ?: return
    val list = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 14.dp, bottom = 12.dp)) {
            item {
                Panel {
                    ExplorerSeriesChoice(result, series, state, labels)
                    if (series.archives.size == 1 && result.byArchive.size > 1) {
                        Text("Une seule archive fournit des volées avec cette configuration et ce statut.",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
            when (state.resultPage) {
                ExplorerResultPage.STATISTICS -> {
                    item {
                        Panel {
                            Text("Statistiques globales", style = MaterialTheme.typography.titleMedium)
                            Text(if (applied.query.missPolicy == GroupingMissPolicy.INCLUDE_MISSES) "M actifs inclus" else "M actifs exclus")
                            GroupingChoice("Unités", GroupingUnit.entries, state.display.unit, { it.label }) {
                                state.display = state.display.copy(unit = it)
                            }
                        }
                    }
                    val distributions = applied.spatialByResolution.getValue(DEFAULT_HEATMAP_RESOLUTION).getValue(series.scope)
                    series.archives.forEach { (slot, archive) ->
                        item(key = "grouping/$slot") {
                            Panel {
                                Text(series.byArchive.getValue(slot).first().origin.session.provenance(),
                                    style = MaterialTheme.typography.titleSmall)
                                GlobalGroupingDetails(archive.grouping, state.display.unit)
                            }
                        }
                        item(key = "directions/$slot") {
                            Panel {
                                Text(series.byArchive.getValue(slot).first().origin.session.provenance(),
                                    style = MaterialTheme.typography.titleSmall)
                                DirectionalDetails(distributions.getValue(slot))
                            }
                        }
                    }
                }
                ExplorerResultPage.HEATMAP -> item { ExplorerHeatmaps(applied, series, state) }
                ExplorerResultPage.ZONES -> explorerZoneItems(series)
                ExplorerResultPage.ENDS -> Unit
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExplorerHeatmaps(applied: AppliedExploration, series: ExplorerSeries, state: ExplorerViewState) {
    val resolution = state.heatmapResolution
    val distributions = applied.spatialByResolution.getValue(resolution).getValue(series.scope)
    val metric = state.heatmapMetric
    val fields = remember(distributions, metric) { distributions.mapValues { (_, spatial) -> HeatmapField(spatial, metric) } }
    val maximum = fields.values.maxOf { it.maximum }
    val scope = rememberCoroutineScope()
    var pendingResolution by remember { mutableStateOf<Int?>(null) }
    var problem by remember { mutableStateOf<String?>(null) }
    val mode = state.heatmapMode

    fun chooseResolution(value: Int) {
        if (value in applied.spatialByResolution) {
            state.heatmapResolution = value
        } else {
            pendingResolution = value
            problem = null
            scope.launch {
                try {
                    val computed = withContext(Dispatchers.Default) { applied.result.spatialGrids(value) }
                    applied.spatialByResolution[value] = computed
                    state.heatmapResolution = value
                } catch (error: MixedScoringException) {
                    problem = error.message ?: "La répartition spatiale est indisponible."
                } finally {
                    pendingResolution = null
                }
            }
        }
    }

    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Panel {
            Text("Répartition sur le blason", style = MaterialTheme.typography.titleMedium)
            FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                GroupingChoice("Affichage", HeatmapMode.entries, mode, { it.label }) { state.heatmapMode = it }
                if (mode.showImpacts) {
                    FilterChip(selected = state.heatmapWideView, onClick = { state.heatmapWideView = !state.heatmapWideView },
                        label = { Text("Champ élargi") })
                }
            }
            if (mode.showCells) {
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    GroupingChoice("Grille", heatmapResolutions, resolution, { "$it × $it" },
                        enabled = pendingResolution == null, choose = ::chooseResolution)
                    GroupingChoice("Métrique", HeatmapMetric.entries, metric, { it.label }) { state.heatmapMetric = it }
                    GroupingChoice("Palette", HeatmapPalette.entries, state.heatmapPalette, { it.label }) { state.heatmapPalette = it }
                }
                pendingResolution?.let {
                    Text("Calcul de la grille $it × $it", style = MaterialTheme.typography.bodySmall)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                HeatmapLegend(metric, maximum, state.heatmapPalette, resolution, fields.size == 2)
                Text("Pourcentages sur tous les impacts retenus, hors blason compris.", style = MaterialTheme.typography.bodySmall)
                Text("La densité utilise l’aire rectangulaire entière de chaque cellule, y compris au bord.",
                    style = MaterialTheme.typography.bodySmall)
            }
            Text("x vers la droite · y vers le bas · r = rayon du blason", style = MaterialTheme.typography.bodySmall)
        }
        HeatmapComparison(applied, series, fields, mode, maximum, state.heatmapPalette,
            if (state.heatmapWideView && mode.showImpacts) 2f else 1.2f)
    }
}

@Composable
internal fun HeatmapComparison(
    applied: AppliedExploration,
    series: ExplorerSeries,
    fields: Map<ArchiveSlot, HeatmapField>,
    mode: HeatmapMode,
    maximum: Double,
    palette: HeatmapPalette,
    extent: Float,
) {
    BoxWithConstraints(Modifier.fillMaxWidth()) {
        if (fields.size == 2 && maxWidth >= 700.dp) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                fields.forEach { (slot, field) ->
                    Box(Modifier.weight(1f)) { ArchiveHeatmap(applied, series, slot, field, mode, maximum, palette, extent) }
                }
            }
        } else {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                fields.forEach { (slot, field) -> ArchiveHeatmap(applied, series, slot, field, mode, maximum, palette, extent) }
            }
        }
    }
}

@Composable
private fun ArchiveHeatmap(
    applied: AppliedExploration,
    series: ExplorerSeries,
    slot: ArchiveSlot,
    field: HeatmapField,
    mode: HeatmapMode,
    maximum: Double,
    palette: HeatmapPalette,
    extent: Float,
) {
    val spatial = field.spatial
    val points = series.archives.getValue(slot).points
    val selection = HeatmapSelectionKey(series.scope, slot, field.grid.columns)
    Panel {
        Text(series.byArchive.getValue(slot).first().origin.session.provenance(), style = MaterialTheme.typography.titleSmall)
        Text("${spatial.counts.retainedImpactCount} impact(s) retenu(s) · ${spatial.insideFace.count} dans le blason · " +
            "${spatial.outsideFace.count} hors blason")
        if (spatial.counts.retainedImpactCount == 0) {
            Text("Aucun impact retenu.", style = MaterialTheme.typography.bodySmall)
        } else if (mode.showCells && spatial.insideFace.count < 10) {
            Text("Moins de 10 impacts dans le blason · carte peu représentative.", style = MaterialTheme.typography.bodySmall)
        }
        HeatmapPlot(series.scope.configuration.targetType, points, field, mode, maximum, palette, extent,
            cellIndex = applied.heatmapCells[selection], selectCell = { cell ->
                if (cell == null) applied.heatmapCells.remove(selection) else applied.heatmapCells[selection] = cell
            }, modifier = Modifier.align(Alignment.CenterHorizontally).widthIn(max = 350.dp).fillMaxWidth().aspectRatio(1f))
        if (mode.showImpacts) {
            val outsideFrame = remember(spatial, extent) {
                spatial.outsideImpacts.count { kotlin.math.abs(it.point.x) > extent || kotlin.math.abs(it.point.y) > extent }
            }
            if (outsideFrame > 0) Text("$outsideFrame impact(s) hors cadre, compris dans les mesures.",
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
internal fun GlobalGroupingDetails(result: SelectionGrouping, unit: GroupingUnit) {
    val pooled = result.pooledMeasurementsIn(unit)
    val means = result.endMeansIn(unit)
    val center = pooled.center
    val dispersion = pooled.dispersion
    val meanCenter = means.center
    val meanDispersion = means.dispersion
    val counts = result.counts
    Text("${result.ends.size} volée(s) sélectionnée(s) · ${counts.retainedImpactCount} impact(s) retenu(s)")
    Text("M inclus ${counts.includedMissCount} · M exclus ${counts.excludedMissCount} · Annulations ${counts.cancelledImpactCount}",
        style = MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    Text("Nuage global · poids égal par impact", style = MaterialTheme.typography.titleMedium)
    Text("Centre global (x, y) · (${center?.x.groupingNumber()}, ${center?.y.groupingNumber()}) ${unit.symbol}")
    Text("Décalage global · ${center?.distanceFromTargetCenter.withUnit(unit)} du centre du blason")
    Text("Écart-type horizontal · ${dispersion?.standardDeviationX.withUnit(unit)}")
    Text("Écart-type vertical · ${dispersion?.standardDeviationY.withUnit(unit)}")
    Text("Rayon moyen du nuage · ${dispersion?.meanRadius.withUnit(unit)}")
    Text("Diamètre maximal global · ${dispersion?.diameter.withUnit(unit)}")
    if (dispersion == null) Text("La dispersion globale demande au moins deux impacts.",
        style = MaterialTheme.typography.bodySmall)
    HorizontalDivider()
    Text("Moyennes · poids égal par volée contributrice", style = MaterialTheme.typography.titleMedium)
    Text("${meanCenter?.contributingEndCount ?: 0} volée(s) pour le centrage · " +
        "${meanDispersion?.contributingEndCount ?: 0} pour la dispersion", style = MaterialTheme.typography.bodySmall)
    Text("Moyenne des centres (x, y) · (${meanCenter?.meanX.groupingNumber()}, ${meanCenter?.meanY.groupingNumber()}) ${unit.symbol}")
    Text("Moyenne des distances des centres à l’origine · ${meanCenter?.meanDistanceFromTargetCenter.withUnit(unit)}")
    Text("Moyenne des rayons par volée · ${meanDispersion?.meanRadius.withUnit(unit)}")
    Text("Moyenne des diamètres par volée · ${meanDispersion?.meanDiameter.withUnit(unit)}")
    UnitNote(unit)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun DirectionalDetails(spatial: SpatialDistribution) {
    Text("Répartition directionnelle", style = MaterialTheme.typography.titleMedium)
    Text("Pourcentages sur ${spatial.counts.retainedImpactCount} impact(s) retenu(s).",
        style = MaterialTheme.typography.bodySmall)
    Text("Horizontale", style = MaterialTheme.typography.titleSmall)
    FrequencyRow(listOf("Gauche" to spatial.x.negative, "Axe" to spatial.x.onAxis, "Droite" to spatial.x.positive))
    Text("Verticale", style = MaterialTheme.typography.titleSmall)
    FrequencyRow(listOf("Haut" to spatial.y.negative, "Axe" to spatial.y.onAxis, "Bas" to spatial.y.positive))
    Text("Intérieur / extérieur", style = MaterialTheme.typography.titleSmall)
    FrequencyRow(listOf("Dans le blason" to spatial.insideFace, "Hors blason" to spatial.outsideFace))
    Text("Secteurs · 0° à droite, sens horaire", style = MaterialTheme.typography.titleSmall)
    FrequencyRow(SpatialSector.entries.mapIndexed { index, sector ->
        "${45 * index}–${45 * (index + 1)}°" to spatial.sector(sector)
    } + ("Origine" to spatial.origin))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FrequencyRow(values: List<Pair<String, SpatialFrequency>>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
        values.forEach { (label, frequency) ->
            val percent = frequency.percentageOfRetained?.let { "${it.groupingNumber()} %" } ?: "—"
            Text("$label · ${frequency.count} · $percent", style = MaterialTheme.typography.bodyMedium)
        }
    }
}

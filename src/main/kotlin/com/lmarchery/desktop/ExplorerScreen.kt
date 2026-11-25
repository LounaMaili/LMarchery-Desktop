package com.lmarchery.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.state.ToggleableState
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.lmarchery.core.model.session.EndConfiguration
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy
import com.lmarchery.core.scoring.grouping.GroupingUnit
import com.lmarchery.core.scoring.mixed.MixedScoringException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate

internal class ExplorerViewState {
    var catalog by mutableStateOf<ExplorerCatalog?>(null)
    var start by mutableStateOf("")
    var end by mutableStateOf("")
    var configuration by mutableStateOf<EndConfiguration?>(null)
    var status by mutableStateOf<EndStatus?>(null)
    var display by mutableStateOf(GroupingDisplay())
    var selections by mutableStateOf(emptyMap<ExplorerSession, ExplorerEndSelection>())
    var applied by mutableStateOf<AppliedExploration?>(null)
    var showingResults by mutableStateOf(false)
    var resultPage by mutableStateOf(ExplorerResultPage.ENDS)
    var seriesIndex by mutableIntStateOf(0)
    var measure by mutableStateOf(GroupingMeasure.CENTER_DISTANCE)
    var heatmapResolution by mutableIntStateOf(DEFAULT_HEATMAP_RESOLUTION)
    var heatmapMode by mutableStateOf(HeatmapMode.BOTH)
    var heatmapMetric by mutableStateOf(HeatmapMetric.COUNT)
    var heatmapPalette by mutableStateOf(HeatmapPalette.BLUE)
    var heatmapWideView by mutableStateOf(false)
    var failure by mutableStateOf<String?>(null)
}

internal class AppliedExploration(val query: ExplorerQuery, val result: ExplorerAnalysis, initialGrid: ExplorerSpatialGrids) {
    val spatialByResolution = mutableStateMapOf(DEFAULT_HEATMAP_RESOLUTION to initialGrid)
    val heatmapCells = mutableStateMapOf<HeatmapSelectionKey, HeatmapCellIndex>()
}

internal enum class ExplorerResultPage(val label: String) {
    ENDS("Volées"),
    STATISTICS("Statistiques"),
    HEATMAP("Heatmaps"),
    ZONES("Zones"),
}

internal fun parseExplorerPeriod(start: String, end: String): Result<ExplorerPeriod> = runCatching {
    fun parse(input: String): LocalDate? = input.trim().takeIf { it.isNotEmpty() }?.let {
        require(it.matches(Regex("[0-9]{4}-[0-9]{2}-[0-9]{2}")))
        LocalDate.parse(it)
    }
    ExplorerPeriod(parse(start), parse(end))
}

@Composable
internal fun ExplorerScreen(
    primary: OpenedArchive,
    secondary: OpenedArchive?,
    state: ExplorerViewState,
    openEnd: (ExplorerEnd, GroupingDisplay) -> Unit,
) {
    LaunchedEffect(primary, secondary) {
        if (state.catalog == null) state.catalog = withContext(Dispatchers.Default) { ExplorerCatalog(primary, secondary) }
    }
    Column(Modifier.fillMaxSize().padding(horizontal = 24.dp, vertical = 16.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Explorateur statistique", Modifier.weight(1f), style = MaterialTheme.typography.headlineMedium)
            if (state.showingResults && state.applied != null) {
                TextButton(onClick = { state.showingResults = false }) { Text("Modifier la sélection") }
            }
        }
        Spacer(Modifier.height(8.dp))
        val catalog = state.catalog
        if (catalog == null) {
            LinearProgressIndicator(Modifier.fillMaxWidth())
        } else {
            val labels = remember(catalog) { configurationLabels(catalog.configurations) }
            val applied = state.applied
            if (state.showingResults && applied != null) {
                val hasSeries = applied.result.series.isNotEmpty()
                if (hasSeries) ExplorerResultTabs(state)
                key(applied, state.resultPage) {
                    if (hasSeries && state.resultPage != ExplorerResultPage.ENDS) {
                        ExplorerGlobalResults(applied, state, labels)
                    } else {
                        ExplorerResults(applied, state, labels) { row ->
                            openEnd(row.origin, state.display.copy(missPolicy = applied.query.missPolicy))
                        }
                    }
                }
            } else {
                ExplorerSelectionScreen(catalog, state, labels)
            }
        }
    }
}

@Composable
private fun ExplorerResultTabs(state: ExplorerViewState) {
    TabRow(selectedTabIndex = state.resultPage.ordinal) {
        ExplorerResultPage.entries.forEach { page ->
            Tab(selected = state.resultPage == page, onClick = { state.resultPage = page },
                text = { Text(page.label, maxLines = 1) })
        }
    }
    Spacer(Modifier.height(8.dp))
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun ExplorerSelectionScreen(catalog: ExplorerCatalog, state: ExplorerViewState, labels: Map<EndConfiguration, String>) {
    val scope = rememberCoroutineScope()
    var computing by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf<ExplorerSession?>(null) }
    val period = remember(state.start, state.end) { parseExplorerPeriod(state.start, state.end).getOrNull() }
    val filters = period?.let { ExplorerFilters(it, state.configuration, state.status) }
    val eligible = remember(catalog, filters) {
        if (filters == null) emptyMap() else catalog.sessions.associateWith(filters::eligibleEnds).filterValues { it.isNotEmpty() }
    }
    val query = filters?.let { ExplorerQuery(it, state.selections, state.display.missPolicy) }
    val counts = remember(query, eligible) { eligible.mapValues { (session, ends) ->
        query?.eligibleSelection(session, ends).orEmpty().size
    } }
    val listState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = listState, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 14.dp, bottom = 12.dp)) {
            item {
                Panel {
                    Text("Sélection", style = MaterialTheme.typography.titleMedium)
                    Text("Filtrez les séances, puis cochez les séances ou volées à analyser.",
                        style = MaterialTheme.typography.bodySmall)
                    Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                        OutlinedTextField(state.start, { state.start = it }, Modifier.weight(1f), label = { Text("Date de début") },
                            placeholder = { Text("AAAA-MM-JJ") }, isError = period == null, singleLine = true, enabled = !computing)
                        OutlinedTextField(state.end, { state.end = it }, Modifier.weight(1f), label = { Text("Date de fin") },
                            placeholder = { Text("AAAA-MM-JJ") }, isError = period == null, singleLine = true, enabled = !computing)
                    }
                    Text(if (period == null) "Saisissez des dates AAAA-MM-JJ dans l’ordre chronologique."
                        else "Dates de séance incluses · une borne vide est ouverte.", style = MaterialTheme.typography.bodySmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        GroupingChoice("Configuration", listOf(null) + catalog.configurations, state.configuration, {
                            it?.let(labels::getValue) ?: "Toutes, par séries séparées"
                        }, enabled = !computing) { state.configuration = it }
                        state.configuration?.let { ConfigurationProfileDetails(it, labels.getValue(it)) }
                    }
                    GroupingChoice("Statut", listOf(null) + EndStatus.entries, state.status,
                        { it?.label() ?: "Tous, par séries séparées" }, enabled = !computing) { state.status = it }
                    GroupingControls(state.display, { state.display = it }, computing)
                    Text("Le filtre M s’applique à la géométrie. Le score conserve toutes les flèches actives.",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
            item {
                Panel {
                    Text("Sélection à analyser", style = MaterialTheme.typography.titleSmall)
                    val selectedByArchive = counts.entries.filter { it.value > 0 }.groupBy { it.key.slot }
                    if (selectedByArchive.isEmpty()) Text("Aucune volée sélectionnée.")
                    selectedByArchive.forEach { (slot, entries) ->
                        Text("${slot.label} · ${entries.size} séance(s) · ${entries.sumOf { it.value }} volée(s)")
                    }
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(enabled = query != null && counts.values.any { it > 0 } && !computing, onClick = {
                            val requested = checkNotNull(query)
                            computing = true
                            state.failure = null
                            scope.launch {
                                try {
                                    val (result, grid) = withContext(Dispatchers.Default) {
                                        val analysis = exploreStatistics(catalog, requested)
                                        analysis to analysis.spatialGrids(DEFAULT_HEATMAP_RESOLUTION)
                                    }
                                    state.heatmapResolution = DEFAULT_HEATMAP_RESOLUTION
                                    state.applied = AppliedExploration(requested, result, grid)
                                    state.seriesIndex = 0
                                    state.showingResults = true
                                } catch (error: MixedScoringException) {
                                    state.failure = error.message ?: "Les mesures de cette sélection sont indisponibles."
                                } finally {
                                    computing = false
                                }
                            }
                        }) { Text("Analyser") }
                        TextButton(enabled = eligible.isNotEmpty() && !computing, onClick = {
                            state.selections = state.selections + eligible.keys.associateWith { ExplorerEndSelection.WholeSession }
                        }) { Text("Sélectionner les séances affichées") }
                        TextButton(enabled = state.selections.isNotEmpty() && !computing, onClick = { state.selections = emptyMap() }) {
                            Text("Tout désélectionner")
                        }
                        if (state.applied != null) TextButton(enabled = !computing, onClick = { state.showingResults = true }) {
                            Text("Dernier résultat")
                        }
                    }
                    if (computing) LinearProgressIndicator(Modifier.fillMaxWidth())
                    state.failure?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                }
            }
            if (eligible.isEmpty()) item {
                Text("Aucune volée disponible pour ces filtres.", style = MaterialTheme.typography.bodyMedium)
            }
            items(eligible.keys.toList(), key = { it.key() }) { session ->
                val available = eligible.getValue(session).size
                val selected = counts.getValue(session)
                Panel {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        val selection = state.selections[session]
                        TriStateCheckbox(when {
                            selected == 0 -> ToggleableState.Off
                            selection == ExplorerEndSelection.WholeSession -> ToggleableState.On
                            else -> ToggleableState.Indeterminate
                        }, onClick = {
                            state.selections = if (selection == ExplorerEndSelection.WholeSession) state.selections - session
                                else state.selections + (session to ExplorerEndSelection.WholeSession)
                        }, enabled = !computing, modifier = Modifier.semantics {
                            contentDescription = "Sélectionner la séance ${session.entry.header.title}"
                        })
                        Column(Modifier.weight(1f)) {
                            Text(session.entry.header.title, style = MaterialTheme.typography.titleSmall)
                            Text("${session.provenance()} · ${session.date}", style = MaterialTheme.typography.bodySmall)
                        }
                        TextButton(enabled = !computing, onClick = { editing = session }) { Text("Choisir les volées") }
                    }
                    Text("$selected / $available volée(s) retenue(s) · ${session.ends.size} enregistrée(s)",
                        style = MaterialTheme.typography.bodySmall)
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(listState), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
    editing?.let { session ->
        ExplorerEndPicker(session, eligible[session].orEmpty(), state.selections[session], { editing = null }) { selection ->
            state.selections = if (selection == null) state.selections - session else state.selections + (session to selection)
        }
    }
}

@Composable
private fun ExplorerEndPicker(
    session: ExplorerSession,
    ends: List<ExplorerEnd>,
    selection: ExplorerEndSelection?,
    dismiss: () -> Unit,
    change: (ExplorerEndSelection?) -> Unit,
) {
    Dialog(onDismissRequest = dismiss) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            Column(Modifier.widthIn(max = 620.dp).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(session.entry.header.title, style = MaterialTheme.typography.titleLarge)
                Text(session.provenance(), style = MaterialTheme.typography.bodySmall)
                LazyColumn(Modifier.heightIn(max = 350.dp)) {
                    items(ends, key = { it.end.uuid }) { row ->
                        val ids = (selection as? ExplorerEndSelection.Individual)?.ids.orEmpty()
                        val checked = selection == ExplorerEndSelection.WholeSession || row.end.uuid in ids
                        Row(Modifier.fillMaxWidth().toggleable(checked, role = Role.Checkbox, onValueChange = { enabled ->
                            val before = if (selection == ExplorerEndSelection.WholeSession) session.ends.map { it.end.uuid }.toSet() else ids
                            val after = if (enabled) before + row.end.uuid else before - row.end.uuid
                            change(if (after.isEmpty()) null else ExplorerEndSelection.Individual(after))
                        }), verticalAlignment = Alignment.CenterVertically) {
                            Checkbox(checked, onCheckedChange = null, modifier = Modifier.padding(12.dp))
                            Column(Modifier.padding(vertical = 6.dp)) {
                                Text("Volée ${row.end.index} · ${row.end.status.label()}")
                                Text(row.configuration.shortLabel(), style = MaterialTheme.typography.bodySmall)
                            }
                        }
                    }
                }
                TextButton(onClick = dismiss, modifier = Modifier.align(Alignment.End)) { Text("Fermer") }
            }
        }
    }
}

@Composable
private fun ExplorerResults(
    applied: AppliedExploration,
    state: ExplorerViewState,
    labels: Map<EndConfiguration, String>,
    openEnd: (ExplorerRow) -> Unit,
) {
    val analysis = applied.result
    val list = rememberLazyListState()
    var inspected by remember { mutableStateOf<ExplorerRow?>(null) }
    val unit = state.display.unit
    val series = analysis.series.getOrNull(state.seriesIndex)
    val measure = state.measure
    val maximum by key(series, measure) {
        produceState<Double?>(null) {
            if (series != null) value = withContext(Dispatchers.Default) {
                groupingMaximum(series.rows.asSequence().map { it.grouping }, measure)
            }
        }
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(state = list, modifier = Modifier.fillMaxSize(), verticalArrangement = Arrangement.spacedBy(8.dp),
            contentPadding = PaddingValues(end = 14.dp, bottom = 12.dp)) {
            item {
                Panel {
                    Text("Sélection analysée", style = MaterialTheme.typography.titleMedium)
                    val period = applied.query.filters.period
                    Text("Dates de séance · ${period.start ?: "début ouvert"} → ${period.end ?: "fin ouverte"}")
                    Text(if (applied.query.missPolicy == GroupingMissPolicy.INCLUDE_MISSES) "M actifs inclus dans les groupements"
                        else "M actifs exclus des groupements")
                    analysis.byArchive.forEach { (_, rows) ->
                        val first = rows.first().origin.session
                        Text("${first.provenance()} · ${rows.distinctBy { it.origin.session }.size} séance(s) · ${rows.size} volée(s)")
                    }
                }
            }
            analysis.overlap?.let { overlap ->
                item { ExplorerOverlapPanel(overlap) }
            }
            if (series != null) {
                item {
                    Panel {
                        Text("Progression des mesures par volée", style = MaterialTheme.typography.titleMedium)
                        ExplorerSeriesChoice(analysis, series, state, labels)
                        GroupingChoice("Mesure", GroupingMeasure.entries, state.measure, { it.label }) { state.measure = it }
                        GroupingChoice("Unités", GroupingUnit.entries, unit, { it.label }) {
                            state.display = state.display.copy(unit = it)
                        }
                        Text("Même échelle pour cette configuration et ce statut. Les volées suivent les dates de séance.",
                            style = MaterialTheme.typography.bodySmall)
                        Text("Les barres décrivent chaque volée.",
                            style = MaterialTheme.typography.bodySmall)
                        UnitNote(unit)
                    }
                }
                for ((slot, rows) in series.byArchive) {
                    item(key = "chart/$slot") {
                        ExplorerTimeline(series, slot, rows, measure, unit, maximum, analysis.overlap) { inspected = it }
                    }
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(list), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
    }
    inspected?.let { row ->
        ExplorerMeasureDialog(row, analysis.overlap?.byEnd?.get(row.origin), unit, { inspected = null }) { openEnd(row) }
    }
}

@Composable
internal fun ExplorerOverlapPanel(overlap: ExplorerOverlap) {
    Panel {
        Text("Provenance et recoupements", style = MaterialTheme.typography.titleMedium)
        Text("Chaque archive forme sa propre série. Les compteurs de sélection sont séparés.")
        Text("${overlap.sharedSessionIds} UUID de séance commun(s) dans la sélection.")
        for (kind in ExplorerEndOverlap.entries) Text("${kind.label()} · ${overlap.count(kind)}")
        Text("UUID d’impact communs hors des mêmes volées · ${overlap.sharedImpactsOutsideMatchingEnds}")
        Text("Des UUID différents laissent le recoupement indéterminé.", style = MaterialTheme.typography.bodySmall)
    }
}

@Composable
private fun ExplorerTimeline(
    series: ExplorerSeries,
    slot: ArchiveSlot,
    rows: List<ExplorerRow>,
    measure: GroupingMeasure,
    unit: GroupingUnit,
    maximum: Double?,
    overlap: ExplorerOverlap?,
    show: (ExplorerRow) -> Unit,
) {
    val list = key(series, slot) { rememberLazyListState() }
    Panel {
        Text(rows.first().origin.session.provenance(), style = MaterialTheme.typography.titleSmall)
        Text("${series.sessionCounts.getValue(slot)} séance(s) · ${rows.size} volée(s)")
        LazyRow(state = list, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(rows, key = { it.origin.session.key() + "/" + it.origin.end.uuid }) { row ->
                Column(Modifier.width(176.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text(row.origin.session.entry.header.title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.bodySmall)
                    Text(row.origin.session.date.toString(), style = MaterialTheme.typography.labelSmall)
                    GroupingValue("Volée ${row.origin.end.index}", row.grouping, unit, measure, maximum, Modifier.fillMaxWidth()) {
                        show(row)
                    }
                    overlap?.byEnd?.get(row.origin)?.let { Text(it.label(), style = MaterialTheme.typography.labelSmall) }
                }
            }
        }
        ProgressionNavigation(list, rows.lastIndex)
    }
}

@Composable
private fun ExplorerMeasureDialog(row: ExplorerRow, overlap: ExplorerEndOverlap?, unit: GroupingUnit, close: () -> Unit, open: () -> Unit) {
    Dialog(onDismissRequest = close) {
        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
            LazyColumn(Modifier.widthIn(max = 620.dp).fillMaxWidth().heightIn(max = 440.dp),
                contentPadding = PaddingValues(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                item {
                    Text("Volée ${row.origin.end.index} · ${row.origin.end.status.label()}", style = MaterialTheme.typography.titleLarge)
                    Text(row.origin.session.entry.header.title, style = MaterialTheme.typography.titleSmall)
                    Text("${row.origin.session.provenance()} · ${row.origin.session.date}", style = MaterialTheme.typography.bodySmall)
                    overlap?.let { Text(it.label(), style = MaterialTheme.typography.bodySmall) }
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Button(onClick = open) { Text("Ouvrir la volée d’origine") }
                        TextButton(onClick = close) { Text("Fermer") }
                    }
                }
                item {
                    val score = row.score
                    Text(if (score.impactCount == 0L) "Score actif · — · 0 flèche"
                        else "Score actif · ${score.score} / ${score.recordedArrowMaximum} pts · ${score.impactCount} flèche(s)")
                    GroupingDetails(row.grouping, unit)
                }
            }
        }
    }
}

private fun ExplorerSession.key() = "${slot.name}/${entry.header.uuid}"
internal fun ExplorerSession.provenance() = "${slot.label} · ${archive.filename} · JSON V${archive.version}"
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun ExplorerSeriesChoice(
    analysis: ExplorerAnalysis,
    series: ExplorerSeries,
    state: ExplorerViewState,
    labels: Map<EndConfiguration, String>,
) {
    fun describe(scope: ExplorerScope) = "${labels.getValue(scope.configuration)} · ${scope.status.label()}"
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.Center) {
        if (analysis.series.size > 1) {
            GroupingChoice("Configuration et statut", analysis.series.indices.toList(), state.seriesIndex,
                { describe(analysis.series[it].scope) }) { state.seriesIndex = it }
        } else Text(describe(series.scope), Modifier.align(Alignment.CenterVertically))
        ConfigurationProfileDetails(series.scope.configuration, labels.getValue(series.scope.configuration))
    }
}

@Composable
private fun ConfigurationProfileDetails(configuration: EndConfiguration, label: String) {
    var expanded by remember(configuration) { mutableStateOf(false) }
    TextButton(onClick = { expanded = true }) { Text("Profil et édition") }
    if (expanded) AlertDialog(
        onDismissRequest = { expanded = false },
        title = { Text("Profil et édition") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text(label)
                Text(configuration.editionLabel())
                Text("Diamètre du blason · ${configuration.targetType.diameterCm} cm")
            }
        },
        confirmButton = { TextButton(onClick = { expanded = false }) { Text("Fermer") } },
    )
}

private fun ExplorerEndOverlap.label() = when (this) {
    ExplorerEndOverlap.IDENTICAL -> "Contenu sportif de la volée identique dans les deux archives"
    ExplorerEndOverlap.DIVERGENT -> "Même UUID de volée, contenu divergent"
    ExplorerEndOverlap.INDETERMINATE -> "Même UUID de volée, recoupement indéterminé"
}

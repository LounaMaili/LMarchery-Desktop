package com.lmarchery.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberWindowState
import com.lmarchery.core.model.scoring.ScoreDecisionKind
import com.lmarchery.core.model.session.*
import com.lmarchery.core.model.time.SessionDateTime
import com.lmarchery.core.scoring.configured.EndConfigurationOrigin
import com.lmarchery.core.scoring.mixed.ScoringTotals
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext
import java.awt.Dimension
import java.nio.file.Path
import java.time.format.DateTimeFormatter
import java.util.Locale
import javax.swing.JFileChooser
import javax.swing.JFrame
import javax.swing.filechooser.FileNameExtensionFilter

private val ink = Color(0xff132b2e)
private val teal = Color(0xff17634f)
private val paper = Color(0xfffaf9f4)
private val line = Color(0xffdce3da)
private val quiet = Color(0xff4c6360)
private val validBackground = Color(0xffe3f1e9)
private val draftBackground = Color(0xfff4ebdd)
private val french = Locale.FRANCE
private val civilFormatter = DateTimeFormatter.ofPattern("dd MMM uuuu · HH:mm", french)

fun main(args: Array<String>) = application {
    Window(
        onCloseRequest = ::exitApplication,
        title = "LMarchery Desktop",
        state = rememberWindowState(width = 1180.dp, height = 800.dp),
    ) {
        SideEffect { window.minimumSize = Dimension(810, 520) }
        DesktopTheme {
            DesktopReader(window, args.firstOrNull())
        }
    }
}

@Composable
internal fun DesktopTheme(content: @Composable () -> Unit) {
    MaterialTheme(colorScheme = lightColorScheme(
        primary = teal, onPrimary = Color.White, secondary = teal,
        secondaryContainer = validBackground, onSecondaryContainer = ink, surface = paper, onSurface = ink,
        background = paper, onBackground = ink, outlineVariant = line,
    ), content = content)
}

@Composable
private fun DesktopReader(window: JFrame, initialFile: String?) {
    val reader = remember { ArchiveReader() }
    val scope = rememberCoroutineScope()
    var workspace by remember { mutableStateOf(ArchiveWorkspace()) }
    var busy by remember { mutableStateOf(false) }

    suspend fun open(slot: ArchiveSlot, path: Path) {
        val otherFile = workspace[slot.other]?.path
        val result = withContext(Dispatchers.IO) { reader.open(path, otherFile) }
        workspace = workspace.afterOpen(slot, result)
    }

    fun choose(slot: ArchiveSlot) {
        if (busy) return
        busy = true
        scope.launch {
            try {
                val file = withContext(Dispatchers.Swing) {
                    val chooser = JFileChooser().apply {
                        dialogTitle = if (slot == ArchiveSlot.A) "Ouvrir l’archive A" else "Ouvrir l’archive B"
                        fileFilter = FileNameExtensionFilter("Sauvegarde JSON LMarchery", "json")
                        fileSelectionMode = JFileChooser.FILES_ONLY
                        isMultiSelectionEnabled = false
                    }
                    if (chooser.showOpenDialog(window) == JFileChooser.APPROVE_OPTION) {
                        chooser.selectedFile.toPath()
                    } else null
                }
                if (file != null) open(slot, file)
            } catch (_: java.nio.file.InvalidPathException) {
                workspace = workspace.afterOpen(slot, OpenArchiveResult.Rejected("Le chemin fourni est invalide.", "FILE_PATH"))
            } finally { busy = false }
        }
    }

    LaunchedEffect(initialFile) {
        if (initialFile != null) {
            busy = true
            try {
                open(ArchiveSlot.A, Path.of(initialFile))
            } catch (_: java.nio.file.InvalidPathException) {
                workspace = workspace.afterOpen(ArchiveSlot.A,
                    OpenArchiveResult.Rejected("Le chemin fourni est invalide.", "FILE_PATH"))
            } finally { busy = false }
        }
    }

    Column(Modifier.fillMaxSize().background(paper)) {
        Row(
            Modifier.fillMaxWidth().background(ink).padding(horizontal = 28.dp, vertical = 16.dp),
            horizontalArrangement = Arrangement.SpaceBetween,
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Text("LMarchery Desktop", style = MaterialTheme.typography.titleLarge, color = Color.White,
                fontWeight = FontWeight.SemiBold)
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (workspace.primary != null) {
                    OutlinedButton(enabled = !busy, onClick = { choose(ArchiveSlot.B) },
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White)) {
                        Text(if (workspace.secondary == null) "Ouvrir l’archive B…" else "Changer l’archive B…")
                    }
                }
                Button(enabled = !busy, onClick = { choose(ArchiveSlot.A) }) {
                    Text(if (workspace.primary == null) "Ouvrir une sauvegarde…" else "Changer l’archive A…")
                }
            }
        }
        if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
        val primary = workspace.primary
        val failure = workspace.failure
        if (primary != null) {
            if (failure != null) {
                Row(Modifier.fillMaxWidth().background(MaterialTheme.colorScheme.errorContainer)
                    .padding(horizontal = 16.dp, vertical = 4.dp), verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${failure.slot.label} · ${failure.rejection.message}",
                            color = MaterialTheme.colorScheme.onErrorContainer)
                        Text(failure.rejection.diagnostic(), style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onErrorContainer, maxLines = 3, overflow = TextOverflow.Ellipsis)
                    }
                    TextButton(onClick = { workspace = workspace.copy(failure = null) }) { Text("Masquer") }
                }
            }
            ArchiveScreen(window, primary, workspace.secondary)
        } else if (failure != null) {
            MessagePanel(failure.rejection.message, failure.rejection.diagnostic())
        } else {
            MessagePanel("Consulter une sauvegarde",
                "Ouvrez un fichier JSON LMarchery V1 à V8 pour retrouver les séances, les volées et les scores enregistrés.")
        }
    }
}

private fun OpenArchiveResult.Rejected.diagnostic() = listOfNotNull(code, path, detail).joinToString(" · ")

@Composable
private fun MessagePanel(title: String, detail: String) {
    Box(Modifier.fillMaxSize().padding(32.dp), contentAlignment = Alignment.Center) {
        Column(Modifier.widthIn(max = 530.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text(title, style = MaterialTheme.typography.headlineSmall)
            Text(detail, color = quiet, style = MaterialTheme.typography.bodyLarge)
        }
    }
}

private enum class ComparisonMode { SAME, CROSS }
private enum class ExplorerLocation { CLOSED, EXPLORER, SOURCE_END }

private class ArchiveTab(val slot: ArchiveSlot, val archive: OpenedArchive) {
    var selected by mutableStateOf(archive.entries.firstOrNull())
    var openedEnd by mutableStateOf<String?>(null)
    var sameComparison by mutableStateOf<ArchiveComparison?>(null)
    var crossSession by mutableStateOf<ArchiveSession?>(null)
    val crossChoice get() = crossSession ?: selected

    fun pairFromCurrent(): ArchiveComparison? {
        sameComparison?.let { return it }
        val first = selected ?: return null
        val other = archive.entries.firstOrNull { it !== first } ?: return null
        return ArchiveComparison(first, other)
    }
}

@Composable
private fun ArchiveScreen(window: JFrame, primary: OpenedArchive, secondary: OpenedArchive?) {
    val a = remember(primary) { ArchiveTab(ArchiveSlot.A, primary) }
    val b = remember(secondary) { secondary?.let { ArchiveTab(ArchiveSlot.B, it) } }
    var browsing by remember { mutableStateOf(ArchiveSlot.A) }
    val tab = if (browsing == ArchiveSlot.B) b ?: a else a
    var mode by remember { mutableStateOf<ComparisonMode?>(null) }
    var returnMode by remember { mutableStateOf<ComparisonMode?>(null) }
    var groupingDisplay by remember { mutableStateOf(GroupingDisplay()) }
    val explorer = remember(primary, secondary) { ExplorerViewState() }
    var explorerLocation by remember(primary, secondary) { mutableStateOf(ExplorerLocation.CLOSED) }
    var showEnvironment by remember(tab) { mutableStateOf(false) }
    if (showEnvironment) ArchiveEnvironmentDialog(tab.archive, tab.selected) { showEnvironment = false }
    val same = tab.pairFromCurrent()
    val cross = a.crossChoice?.let { left -> b?.crossChoice?.let { right -> ArchiveComparison(left, right) } }
    val sameOption = ComparisonMode.SAME.takeIf { same != null }
    val crossOption = ComparisonMode.CROSS.takeIf { cross != null }
    val comparison = when (mode) {
        ComparisonMode.SAME -> same
        ComparisonMode.CROSS -> cross
        null -> null
    }
    val resume = returnMode?.takeIf { it == sameOption || it == crossOption }
    val available = resume ?: crossOption ?: sameOption

    fun enter(option: ComparisonMode) {
        if (option == ComparisonMode.SAME) tab.sameComparison = same
        if (option == ComparisonMode.CROSS) {
            a.crossSession = cross?.left
            b?.crossSession = cross?.right
        }
        mode = option
        returnMode = null
        explorerLocation = ExplorerLocation.CLOSED
    }

    Row(Modifier.fillMaxSize()) {
        Column(Modifier.width(278.dp).fillMaxHeight().background(Color(0xffeff2ed))) {
            Column(Modifier.padding(horizontal = 16.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Séances", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
                if (b != null) {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(a, b).forEach { option ->
                            FilterChip(selected = tab.slot == option.slot, onClick = {
                                browsing = option.slot
                                mode = null
                                returnMode = null
                                explorerLocation = ExplorerLocation.CLOSED
                            }, label = { Text(option.slot.label) })
                        }
                    }
                }
                Text(tab.archive.filename, style = MaterialTheme.typography.bodySmall, color = quiet,
                    maxLines = 1, overflow = TextOverflow.Ellipsis)
                Text("JSON V${tab.archive.version} · ${tab.archive.entries.size} séance(s) · Lecture seule",
                    style = MaterialTheme.typography.bodySmall, color = quiet)
                if (tab.archive.environment != null) {
                    OutlinedButton(onClick = { showEnvironment = true }) { Text("Lieux et météo…") }
                }
                if (explorerLocation != ExplorerLocation.EXPLORER && (available != null || comparison != null)) {
                    OutlinedButton(onClick = {
                        if (comparison != null) mode = null else available?.let(::enter)
                    }) {
                        Text(when {
                            comparison != null -> "Retour aux séances"
                            resume != null -> "Revenir à la comparaison"
                            else -> "Comparer deux séances"
                        })
                    }
                }
                OutlinedButton(onClick = {
                    mode = null
                    returnMode = null
                    explorerLocation = if (explorerLocation == ExplorerLocation.EXPLORER) ExplorerLocation.CLOSED
                        else ExplorerLocation.EXPLORER
                }) {
                    Text(when (explorerLocation) {
                        ExplorerLocation.CLOSED -> "Explorer les statistiques"
                        ExplorerLocation.EXPLORER -> "Retour aux séances"
                        ExplorerLocation.SOURCE_END -> "Revenir à l’explorateur"
                    })
                }
            }
            HorizontalDivider(color = line)
            key(tab.archive) {
                LazyColumn(contentPadding = PaddingValues(10.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    items(tab.archive.entries, key = { it.header.uuid }) { session ->
                        val entry = session.header
                        val active = comparison == null && explorerLocation != ExplorerLocation.EXPLORER && tab.selected === session
                        Surface(
                            onClick = {
                                mode = null
                                returnMode = null
                                explorerLocation = ExplorerLocation.CLOSED
                                tab.openedEnd = null
                                tab.selected = session
                            }, color = if (active) validBackground else Color.Transparent,
                            shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                Text(entry.title, color = ink, fontWeight = if (active) FontWeight.SemiBold else FontWeight.Normal,
                                    maxLines = 2, overflow = TextOverflow.Ellipsis)
                                Text(entry.date.localDateTime.format(civilFormatter) + " · " + entry.status.label(),
                                    style = MaterialTheme.typography.bodySmall, color = quiet)
                            }
                        }
                    }
                }
            }
        }
        VerticalDivider(color = line)
        val selected = tab.selected
        when {
            explorerLocation == ExplorerLocation.EXPLORER -> ExplorerScreen(primary, secondary, explorer) { row, display ->
                val origin = if (row.session.slot == ArchiveSlot.A) a else checkNotNull(b)
                origin.selected = row.session.entry
                origin.openedEnd = row.end.uuid
                browsing = origin.slot
                groupingDisplay = display
                explorerLocation = ExplorerLocation.SOURCE_END
            }
            comparison != null -> ComparisonScreen(
                comparison,
                groupingDisplay = groupingDisplay,
                changeGrouping = { groupingDisplay = it },
                originLabel = { archive -> if (archive === a.archive) a.slot.label else ArchiveSlot.B.label },
                switchMode = if (sameOption != null && crossOption != null) {
                    { enter(if (mode == ComparisonMode.SAME) ComparisonMode.CROSS else ComparisonMode.SAME) }
                } else null,
                select = { seat, session ->
                    if (mode == ComparisonMode.SAME) {
                        tab.sameComparison = if (seat == ComparisonSeat.A) comparison.copy(left = session)
                        else comparison.copy(right = session)
                    } else if (seat == ComparisonSeat.A) a.crossSession = session
                    else b?.crossSession = session
                },
                openSession = { seat, endId ->
                    val session = comparison[seat]
                    val origin = if (session.archive === a.archive) a else checkNotNull(b)
                    origin.selected = session
                    origin.openedEnd = endId
                    browsing = origin.slot
                    returnMode = mode
                    mode = null
                },
            )
            selected == null -> MessagePanel("Aucune séance", "Cette sauvegarde est valide et ne contient aucune séance.")
            else -> key(selected, tab.openedEnd) {
                SessionScreen(window, selected, tab.openedEnd, groupingDisplay) { groupingDisplay = it }
            }
        }
    }
}

@Composable
private fun SessionScreen(
    window: JFrame,
    session: ArchiveSession,
    initialEnd: String?,
    groupingDisplay: GroupingDisplay,
    changeGrouping: (GroupingDisplay) -> Unit,
) {
    val source = session.source
    val catalog = session.archive.catalog
    val result by produceState<Result<SessionAnalysis>?>(null, session) {
        value = withContext(Dispatchers.Default) { session.analysis() }
    }
    val analysis = result?.getOrNull()
    val issue = result?.exceptionOrNull()
    val groupings by produceState<SessionGroupings?>(null, analysis, groupingDisplay.missPolicy) {
        val ready = analysis ?: return@produceState
        value = withContext(Dispatchers.Default) { ready.groupings(groupingDisplay.missPolicy) }
    }
    val activeDisplay = groupingDisplay.copy(missPolicy = groupings?.missPolicy ?: groupingDisplay.missPolicy)
    val updatingPolicy = activeDisplay.missPolicy != groupingDisplay.missPolicy
    var expandedEnd by remember { mutableStateOf(initialEnd) }
    var photoEnd by remember { mutableStateOf<EndReading?>(null) }
    val list = rememberLazyListState()
    var requestedEnd by remember { mutableStateOf(initialEnd) }
    LaunchedEffect(requestedEnd, analysis) {
        val id = requestedEnd ?: return@LaunchedEffect
        val current = analysis ?: return@LaunchedEffect
        // Header, configuration, summary, score and grouping progression, optional group heading/cards, end heading.
        val firstEndIndex = 6 + if (current.heterogeneous) 1 + current.summary.groups.size else 0
        val index = current.ends.indexOfFirst { it.end.uuid == id }
        if (index >= 0) list.animateScrollToItem(firstEndIndex + index)
        requestedEnd = null
    }
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            state = list, modifier = Modifier.fillMaxSize(),
            contentPadding = PaddingValues(horizontal = 26.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                SessionHeading(source.header, catalog)
            }
            when {
                issue != null -> item { Text("Statistiques indisponibles · " + issue.message, color = MaterialTheme.colorScheme.error) }
                analysis == null -> item { LinearProgressIndicator(Modifier.fillMaxWidth()) }
                else -> {
                    item {
                        Text(
                            (if (source is SessionSource.Legacy) "Configuration de séance · " else "Configuration initiale · ") +
                                analysis.sessionConfiguration.shortLabel(),
                            style = MaterialTheme.typography.bodyMedium, color = quiet,
                        )
                    }
                    item { Summary(analysis) }
                    item {
                        ProgressPanel(analysis) { id ->
                            expandedEnd = id
                            requestedEnd = id
                        }
                    }
                    if (analysis.ends.isNotEmpty()) {
                        item {
                            GroupingProgressPanel(groupings, activeDisplay, changeGrouping, updatingPolicy) { id ->
                                expandedEnd = id
                                requestedEnd = id
                            }
                        }
                    }
                    if (analysis.heterogeneous) {
                        item { Text("Résultats par configuration exacte", style = MaterialTheme.typography.titleMedium) }
                        items(analysis.summary.groups) { group ->
                            Panel {
                                Text(group.configuration.shortLabel(), fontWeight = FontWeight.SemiBold)
                                Text(group.configuration.editionLabel(), style = MaterialTheme.typography.bodySmall, color = quiet)
                                Text("Validées · " + group.totals.validated.describe() +
                                    "   |   Provisoires · " + group.totals.provisional.describe())
                                if (group.totals.validated.endCount > 0) Maximums(group.totals.validated)
                                if (group.totals.provisional.endCount > 0) {
                                    Text("Plafonds provisoires · capacité " + group.totals.provisional.recordedCapacityMaximum +
                                        " pts · flèches actives " + group.totals.provisional.recordedArrowMaximum + " pts",
                                        style = MaterialTheme.typography.bodyMedium)
                                }
                            }
                        }
                    }
                    item { EndTableHeading() }
                    if (analysis.ends.isEmpty()) item { Text("Aucune volée enregistrée.", color = quiet) }
                    analysis.ends.forEach { end ->
                        item(key = "end/" + end.end.uuid) {
                            EndTableRow(end, expandedEnd == end.end.uuid) {
                                expandedEnd = if (expandedEnd == end.end.uuid) null else end.end.uuid
                            }
                        }
                        if (expandedEnd == end.end.uuid) {
                            item(key = "details/" + end.end.uuid) { EndDetails(end) { photoEnd = end } }
                            item(key = "inspection/" + end.end.uuid) {
                                EndInspection(end, groupings?.byEnd?.get(end.end.uuid), activeDisplay, changeGrouping, updatingPolicy)
                            }
                        }
                    }
                }
            }
        }
        VerticalScrollbar(
            adapter = rememberScrollbarAdapter(list),
            modifier = Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 6.dp),
        )
    }
    photoEnd?.let { row ->
        PhotoDialog(window, session.archive.photoEnd(session.header.uuid, row.end.uuid),
            session.archive.filename, row.end.index, row.configuration.targetType,
            remember(row.end) {
                val cancelled = row.end.cancellations.mapTo(hashSetOf()) { it.impactUuid }
                row.end.impacts.filter { it.uuid !in cancelled }.map { PhotoPoint(it.point.x.toDouble(), it.point.y.toDouble()) }
            }) { photoEnd = null }
    }
}

@Composable
private fun SessionHeading(header: SessionHeader, catalog: EquipmentCatalog?) {
    Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(header.title, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.SemiBold)
        Text(header.date.label() + " · " + header.status.label(), color = quiet, style = MaterialTheme.typography.bodyMedium)
        val details = listOfNotNull(header.location, header.plannedEnds?.let { "Volées prévues · " + it })
        if (details.isNotEmpty()) Text(details.joinToString(" · "), color = quiet)
        header.notes?.let { Text(it) }
        if (catalog == null) {
            Text("Catalogue matériel absent du format V1.", style = MaterialTheme.typography.bodySmall, color = quiet)
        }
        header.bowUuid?.let { Text("Arc · " + (catalog?.bowName(it) ?: "Référence non résolue : " + it),
            style = MaterialTheme.typography.bodySmall) }
        header.arrowSetUuid?.let { Text("Flèches · " + (catalog?.arrowSetName(it) ?: "Référence non résolue : " + it),
            style = MaterialTheme.typography.bodySmall) }
    }
}

@Composable
private fun Summary(analysis: SessionAnalysis) {
    val totals = analysis.summary.totals
    val validated = totals.validated
    val legacy = analysis.legacy
    Panel {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(14.dp)) {
            ScoreTile("Score validé", legacy?.totalScore?.toLong() ?: validated.score, validated,
                validBackground, Modifier.weight(1f))
            ScoreTile("Score provisoire", totals.provisional.score, totals.provisional,
                draftBackground, Modifier.weight(1f))
        }
        Text("Enregistrés · " + totals.recorded.endCount + " volée(s) · " +
            totals.recorded.impactCount + " flèche(s) active(s) · " +
            (analysis.ends.sumOf { it.end.impacts.size } - totals.recorded.impactCount) + " annulée(s)",
            color = quiet, style = MaterialTheme.typography.bodyMedium)
        HorizontalDivider(color = line)
        Text("Indicateurs des volées validées", fontWeight = FontWeight.SemiBold)
        Text("Moyenne / flèche " + (legacy?.averagePerArrow ?: validated.averagePerArrow).formatted() +
            "   ·   Moyenne / volée " + (legacy?.averagePerEnd ?: validated.averagePerEnd).formatted())
        Text("10 · " + analysis.validatedTens + "    9 · " + (legacy?.nineCount ?: validated.nineCount) +
            "    X · " + (legacy?.xCount ?: validated.xCount) + "    M · " +
            (legacy?.missCount ?: validated.missCount) +
            (if (analysis.heterogeneous) "" else "    Au maximum du profil · " +
                (legacy?.maxScoreCount ?: validated.maxScoreCount)))
        if (analysis.heterogeneous) {
            Text("Configurations différentes · les totaux sont descriptifs. Les maximums et pourcentages figurent par configuration.",
                style = MaterialTheme.typography.bodyMedium, color = quiet)
        } else {
            Maximums(validated)
        }
    }
}

@Composable
private fun ScoreTile(title: String, score: Long, totals: ScoringTotals, color: Color, modifier: Modifier) {
    Surface(modifier, color = color, shape = RoundedCornerShape(8.dp)) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall)
            Text(score.toString(), style = MaterialTheme.typography.headlineLarge, fontWeight = FontWeight.SemiBold)
            Text(totals.endCount.toString() + " volée(s) · " + totals.impactCount + " flèche(s) active(s)",
                style = MaterialTheme.typography.bodySmall, color = quiet)
        }
    }
}

@Composable
private fun Maximums(totals: ScoringTotals) {
    Text("Maximum validé · capacité " + totals.recordedCapacityMaximum +
        " pts · flèches actives " + totals.recordedArrowMaximum + " pts",
        style = MaterialTheme.typography.bodyMedium)
    Text("Sur les flèches actives des volées validées · " + totals.percentageOfRecordedArrows.formattedPercent(),
        style = MaterialTheme.typography.bodySmall, color = quiet)
}

@Composable
private fun EndTableHeading() {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("Volées", style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp)) {
            Text("Volée", Modifier.weight(0.7f), color = quiet)
            Text("Profil / distance", Modifier.weight(2.1f), color = quiet)
            Text("Flèches actives", Modifier.weight(1f), color = quiet)
            Text("Score", Modifier.weight(0.65f), color = quiet)
        }
    }
}

@Composable
private fun EndTableRow(row: EndReading, selected: Boolean, onClick: () -> Unit) {
    val end = row.end
    Surface(onClick = onClick, color = if (selected) validBackground else Color.White,
        shape = RoundedCornerShape(8.dp), modifier = Modifier.fillMaxWidth()) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(0.7f)) {
                Text("#" + end.index, fontWeight = FontWeight.SemiBold)
                Text(end.status.label(), style = MaterialTheme.typography.bodySmall, color = quiet)
            }
            Column(Modifier.weight(2.1f)) {
                Text(row.configuration.targetType.name)
                Text(row.configuration.distanceM.toString() + " m · " + row.configuration.countLabel(),
                    style = MaterialTheme.typography.bodySmall, color = quiet)
            }
            Text(row.totals.impactCount.toString(), Modifier.weight(1f))
            Text(if (row.totals.impactCount == 0L) "—" else row.totals.score.toString(), Modifier.weight(0.65f),
                fontWeight = FontWeight.SemiBold)
        }
    }
}

@Composable
private fun EndDetails(row: EndReading, openPhoto: () -> Unit) {
    Panel {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Text("Volée " + row.end.index + " · " + row.end.status.label(), Modifier.weight(1f),
                fontWeight = FontWeight.SemiBold)
            OutlinedButton(onClick = openPhoto) { Text("Photo de la volée…") }
        }
        Text(row.configuration.shortLabel(), style = MaterialTheme.typography.bodyMedium)
        Text(row.configuration.editionLabel(), style = MaterialTheme.typography.bodySmall, color = quiet)
        Text(row.origin.label(), style = MaterialTheme.typography.bodySmall, color = quiet)
        Text("Maximum de capacité · " + row.totals.recordedCapacityMaximum +
            " pts   |   Maximum sur les flèches actives · " + row.totals.recordedArrowMaximum + " pts")
        row.end.notes?.let { Text(it) }
        if (row.end.impacts.isEmpty()) Text("Aucun impact enregistré.", color = quiet)
    }
}

@Composable
internal fun ImpactRow(impact: ArrowImpact, cancellation: ImpactCancellation?) {
    val provenance = impact.finalScoreDecision.provenance
    val score = when {
        impact.isX -> "X (" + impact.scoreFinal + ")"
        impact.isMiss -> "M"
        else -> impact.scoreFinal.toString()
    }
    Panel {
        Text("Flèche #" + impact.index + " · " + score + if (cancellation != null) " · Annulée" else "",
            fontWeight = FontWeight.SemiBold)
        Text("Calculé " + impact.scoreCalculated + " · Final " + impact.scoreFinal + " · " +
            when (provenance.kind) {
                ScoreDecisionKind.GEOMETRY -> "Géométrie"
                ScoreDecisionKind.BOUNDARY_JUDGMENT -> "Jugement de cordon"
                ScoreDecisionKind.EXCEPTIONAL_CORRECTION -> "Correction exceptionnelle"
            }, style = MaterialTheme.typography.bodySmall, color = quiet)
        provenance.reason?.let { Text(it) }
        provenance.decidedAt?.let { Text(it.toString(), style = MaterialTheme.typography.bodySmall) }
        Text("Position enregistrée · x = ${impact.point.x} · y = ${impact.point.y}", style = MaterialTheme.typography.bodySmall)
        impact.note?.let { Text(it) }
        if (impact.repositions.isNotEmpty()) {
            Text("Repositionnements conservés · " + impact.repositions.size, style = MaterialTheme.typography.titleSmall)
            impact.repositions.forEachIndexed { index, change ->
                HorizontalDivider()
                Text("${index + 1} · ${change.changedAt}", style = MaterialTheme.typography.bodySmall)
                Text("(${change.previousPoint.x}, ${change.previousPoint.y}) → (${change.newPoint.x}, ${change.newPoint.y})")
                val before = change.previousDecision
                Text("Avant déplacement · ${before.provenance.kind.label()} · calculé ${before.scoreCalculated} · final ${before.scoreFinal}" +
                    (if (before.isX) " · X" else if (before.isMiss) " · M" else ""), style = MaterialTheme.typography.bodySmall)
                if (change.invalidatedManualDecision != null) Text("Décision manuelle invalidée par ce déplacement.")
                before.provenance.reason?.let { Text("Décision précédente · $it") }
                before.provenance.decidedAt?.let { Text("Décidée le $it", style = MaterialTheme.typography.bodySmall) }
                change.reason?.let { Text("Motif du déplacement · $it") }
            }
        }
        Text("Historique disponible : décision actuelle et décisions conservées lors des repositionnements.",
            style = MaterialTheme.typography.bodySmall, color = quiet)
        if (cancellation != null) {
            Text("Saisie par erreur · " + cancellation.cancelledAt, style = MaterialTheme.typography.bodySmall)
            cancellation.comment?.let { Text(it) }
        }
    }
}

@Composable
internal fun Panel(content: @Composable ColumnScope.() -> Unit) {
    Surface(Modifier.fillMaxWidth(), color = Color.White, shape = RoundedCornerShape(10.dp)) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp), content = content)
    }
}

internal fun EndConfiguration.shortLabel(): String =
    targetType.name + " · " + distanceM + " m · " + countLabel() + " · " +
        (if (isIndoor) "Salle" else "Extérieur") + " · " +
        when (scoringMode) {
            ScoringMode.TRAINING -> "Entraînement"
            ScoringMode.COMPETITION -> "Compétition"
            ScoringMode.MANUAL_CORDON -> "Cordon manuel"
        }

private fun EndConfiguration.countLabel(): String =
    if (arrowCountMode == ArrowCountMode.FREE) "Libre" else arrowCountPerEnd.toString() + " flèche(s)"

internal fun EndConfiguration.editionLabel(): String =
    "Profil " + targetType.uuid + " · édition " + (regulatoryEdition ?: "non déclarée")

internal fun SessionDateTime.label(): String = localDateTime.format(civilFormatter) + " · " + zoneId.id + " (" + offset + ")"
private fun SessionStatus.label(): String = when (this) {
    SessionStatus.DRAFT -> "Brouillon"
    SessionStatus.IN_PROGRESS -> "En cours"
    SessionStatus.COMPLETED -> "Terminée"
}
internal fun EndStatus.label(): String = if (this == EndStatus.VALIDATED) "Validée" else "Provisoire"
private fun EndConfigurationOrigin?.label(): String = when (this) {
    null -> "Configuration de la séance historique"
    EndConfigurationOrigin.Initial -> "Configuration initiale"
    is EndConfigurationOrigin.Inherited -> "Héritée de la volée " + previousEndUuid
    EndConfigurationOrigin.Explicit -> "Configuration explicite"
    EndConfigurationOrigin.LegacyDerived -> "Configuration dérivée de l’historique"
}

internal fun ScoringTotals.describe(): String = score.toString() + " pts · " + endCount +
    " volée(s) · " + impactCount + " flèche(s)"
internal fun Double?.formatted(): String = this?.let { String.format(french, "%.2f", it) } ?: "—"
internal fun Double?.formattedPercent(): String = this?.let { String.format(french, "%.1f %%", it) } ?: "—"

private fun ScoreDecisionKind.label(): String = when (this) {
    ScoreDecisionKind.GEOMETRY -> "Géométrie"
    ScoreDecisionKind.BOUNDARY_JUDGMENT -> "Jugement de cordon"
    ScoreDecisionKind.EXCEPTIONAL_CORRECTION -> "Correction exceptionnelle"
}

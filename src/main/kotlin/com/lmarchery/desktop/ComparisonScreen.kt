package com.lmarchery.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import com.lmarchery.core.model.session.ArrowCountMode
import com.lmarchery.core.model.session.EndConfiguration
import com.lmarchery.core.model.session.EndConfigurationField
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.scoring.mixed.ConfiguredEndScore
import com.lmarchery.core.scoring.mixed.MixedScoringException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private val validatedBar = Color(0xff17634f)
private val provisionalBar = Color(0xffa9681a)
private val track = Color(0xffe0e7e1)

@Composable
internal fun ComparisonScreen(
    sessions: List<SessionSource>,
    left: SessionSource,
    right: SessionSource,
    setLeft: (String) -> Unit,
    setRight: (String) -> Unit,
    openSession: (sessionId: String, endId: String?) -> Unit,
) {
    var picking by remember { mutableStateOf<String?>(null) }
    val sessionListState = rememberLazyListState()
    Box(Modifier.fillMaxSize()) {
        LazyColumn(
            modifier = Modifier.fillMaxSize(), state = sessionListState,
            contentPadding = PaddingValues(horizontal = 26.dp, vertical = 22.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            item {
                Text("Comparer deux séances", style = MaterialTheme.typography.headlineMedium)
                Text("Configurations exactes dans cette sauvegarde", style = MaterialTheme.typography.bodyMedium)
            }
            item {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    ComparisonSessionCard("Séance A", left.header, Modifier.weight(1f),
                        pick = { picking = "A" }, open = { openSession(left.header.uuid, null) })
                    ComparisonSessionCard("Séance B", right.header, Modifier.weight(1f),
                        pick = { picking = "B" }, open = { openSession(right.header.uuid, null) })
                }
            }
            item {
                key(left.header.uuid, right.header.uuid) {
                    val comparison by produceState<Result<SessionComparison>?>(null, left, right) {
                        value = withContext(Dispatchers.Default) {
                            try { Result.success(compareSessions(analyzeSession(left), analyzeSession(right))) }
                            catch (error: MixedScoringException) { Result.failure(error) }
                        }
                    }
                    val result = comparison
                    when {
                        result == null -> LinearProgressIndicator(Modifier.fillMaxWidth())
                        result.isFailure -> Text("Comparaison indisponible · ${result.exceptionOrNull()?.message}",
                            color = MaterialTheme.colorScheme.error)
                        else -> ComparisonResults(result.getOrThrow(), openSession)
                    }
                }
            }
        }
        VerticalScrollbar(rememberScrollbarAdapter(sessionListState),
            Modifier.align(Alignment.CenterEnd).fillMaxHeight().padding(vertical = 6.dp))
    }
    picking?.let { side ->
        val excludedId = if (side == "A") right.header.uuid else left.header.uuid
        val selectedId = if (side == "A") left.header.uuid else right.header.uuid
        Dialog(onDismissRequest = { picking = null }) {
            Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface) {
                Column(Modifier.widthIn(max = 560.dp).fillMaxWidth().padding(16.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Choisir la séance $side", style = MaterialTheme.typography.titleLarge)
                    val choices = remember(sessions, excludedId) { sessions.filter { it.header.uuid != excludedId } }
                    LazyColumn(Modifier.heightIn(max = 380.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        items(choices, key = { it.header.uuid }) { source ->
                            val header = source.header
                            Surface(onClick = {
                                if (side == "A") setLeft(header.uuid) else setRight(header.uuid)
                                picking = null
                            }, color = if (header.uuid == selectedId) track else Color.Transparent,
                                modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(6.dp)) {
                                Column(Modifier.padding(10.dp)) {
                                    Text(header.title, fontWeight = FontWeight.SemiBold)
                                    Text(header.date.label(), style = MaterialTheme.typography.bodySmall)
                                }
                            }
                        }
                    }
                    TextButton(onClick = { picking = null }, modifier = Modifier.align(Alignment.End)) { Text("Fermer") }
                }
            }
        }
    }
}

@Composable
private fun ComparisonSessionCard(side: String, header: SessionHeader, modifier: Modifier, pick: () -> Unit, open: () -> Unit) {
    Surface(modifier, color = Color.White, shape = RoundedCornerShape(10.dp)) {
        Column(Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(side, style = MaterialTheme.typography.labelLarge)
            Text(header.title, style = MaterialTheme.typography.titleMedium)
            Text(header.date.label(), style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = pick) { Text("Changer") }
            TextButton(onClick = open) { Text("Ouvrir la séance") }
        }
    }
}

@Composable
internal fun ComparisonResults(comparison: SessionComparison, openSession: (sessionId: String, endId: String?) -> Unit) {
    var groupIndex by remember(comparison) { mutableStateOf(0) }
    Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
        if (comparison.groups.isEmpty()) {
            Panel {
                Text("Aucune configuration commune", style = MaterialTheme.typography.titleLarge)
                Text("La comparaison exige le même profil complet et la même édition, distance, règle de flèches, ambiance et mode de score.")
                if (comparison.differences.isNotEmpty()) {
                    Text("Différences · " + comparison.differences.joinToString(", ") { it.label() })
                }
            }
        } else {
            if (comparison.groups.size > 1) {
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    itemsIndexed(comparison.groups) { index, _ ->
                        FilterChip(selected = index == groupIndex, onClick = { groupIndex = index },
                            label = { Text("Configuration ${index + 1}") })
                    }
                }
            }
            val group = comparison.groups[groupIndex]
            key(group.configuration) { CompareGroup(group, openSession) }
        }
        ConfigurationsOutsideComparison("Séance A", comparison.leftOnly, comparison.groups.isEmpty())
        ConfigurationsOutsideComparison("Séance B", comparison.rightOnly, comparison.groups.isEmpty())
    }
}

@Composable
private fun ConfigurationsOutsideComparison(side: String, configurations: List<EndConfiguration>, noPair: Boolean) {
    if (configurations.isEmpty() && !noPair) return
    Panel {
        Text("$side · configurations sans correspondance", style = MaterialTheme.typography.titleSmall)
        if (configurations.isEmpty()) Text("Aucune volée enregistrée dans cette séance.")
        configurations.forEach { configuration ->
            Text(configuration.shortLabel(), style = MaterialTheme.typography.bodyMedium)
            Text(configuration.editionLabel(), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun CompareGroup(group: ComparedGroup, openSession: (sessionId: String, endId: String?) -> Unit) {
    Panel {
        Text("Configuration commune · ${group.configuration.shortLabel()}", style = MaterialTheme.typography.titleMedium)
        Text(group.configuration.editionLabel(), style = MaterialTheme.typography.bodySmall)
        Text("Volées validées", style = MaterialTheme.typography.titleMedium)
        Text("Le pourcentage actif rapporte la somme des scores finaux au maximum de toutes les flèches actives validées.",
            style = MaterialTheme.typography.bodySmall)
        if (group.configuration.arrowCountMode == ArrowCountMode.FIXED) {
            Text("Le pourcentage de capacité utilise les places déclarées par volée validée. Les dénominateurs sont affichés pour chaque séance.",
                style = MaterialTheme.typography.bodySmall)
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            ValidatedMetrics("Séance A", group.left, Modifier.weight(1f))
            ValidatedMetrics("Séance B", group.right, Modifier.weight(1f))
        }
        Text("X est aussi compté dans sa valeur numérique. Les totaux décrivent le volume effectivement enregistré.",
            style = MaterialTheme.typography.bodySmall)
        HorizontalDivider()
        Text("Volées provisoires", style = MaterialTheme.typography.titleSmall)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("A · ${group.left.group.totals.provisional.describe()}", Modifier.weight(1f))
            Text("B · ${group.right.group.totals.provisional.describe()}", Modifier.weight(1f))
        }
    }
    ComparisonProgression(group, openSession)
}

@Composable
internal fun ComparisonProgression(group: ComparedGroup, openSession: (sessionId: String, endId: String) -> Unit) {
    Panel {
        Text("Évolution par index de volée", style = MaterialTheme.typography.titleMedium)
        Text("Chaque barre indique le pourcentage sur les flèches actives, de 0 à 100 %. Vert pour les volées validées et ocre pour les provisoires.",
            style = MaterialTheme.typography.bodySmall)
        Text("— indique qu’une volée ou un maximum actif est absent. Sélectionnez une barre pour ouvrir la volée.",
            style = MaterialTheme.typography.bodySmall)
        val timeline = rememberLazyListState()
        LazyRow(state = timeline, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(group.progression, key = { it.index }) { item ->
                Column(Modifier.width(150.dp).background(Color(0xfff3f5f0), RoundedCornerShape(8.dp)).padding(8.dp),
                    verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Text("Volée ${item.index}", style = MaterialTheme.typography.titleSmall)
                    TimelineBar("A", item.left) { openSession(group.left.header.uuid, it) }
                    TimelineBar("B", item.right) { openSession(group.right.header.uuid, it) }
                }
            }
        }
        ProgressionNavigation(timeline, group.progression.lastIndex)
    }
}

@Composable
private fun ValidatedMetrics(label: String, side: ComparisonSide, modifier: Modifier) {
    val total = side.group.totals.validated
    Column(modifier.background(Color(0xfff3f5f0), RoundedCornerShape(8.dp)).padding(10.dp),
        verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(label, style = MaterialTheme.typography.titleSmall)
        Text(if (total.endCount > 0) "${total.score} pts" else "—", style = MaterialTheme.typography.headlineSmall)
        Text("${total.endCount} volée(s) · ${total.impactCount} flèche(s)", style = MaterialTheme.typography.bodySmall)
        Text("Moy. / flèche · ${total.averagePerArrow.formatted()}")
        Text("Moy. / volée · ${total.averagePerEnd.formatted()}")
        Text("Actives · ${total.percentageOfRecordedArrows.formattedPercent()}")
        Text("${total.score} / ${total.recordedArrowMaximum} pts", style = MaterialTheme.typography.bodySmall)
        if (side.group.configuration.arrowCountMode == ArrowCountMode.FIXED) {
            Text("Capacité · ${total.percentageOfRecordedCapacity.formattedPercent()}")
            Text("${total.score} / ${total.recordedCapacityMaximum} pts", style = MaterialTheme.typography.bodySmall)
        }
        Text("10 · ${side.validatedTens}   9 · ${total.nineCount}")
        Text("X · ${total.xCount}   M · ${total.missCount}")
    }
}

@Composable
private fun TimelineBar(side: String, row: ConfiguredEndScore?, select: (String) -> Unit) {
    val slot = Modifier.fillMaxWidth().heightIn(min = 84.dp)
    if (row == null) {
        Column(slot.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("$side · —", style = MaterialTheme.typography.labelLarge)
            Spacer(Modifier.height(6.dp))
            Text("Absente", style = MaterialTheme.typography.bodySmall)
        }
        return
    }
    val end = row.context.end
    val percentage = row.totals.percentageOfRecordedArrows
    val validated = end.status == EndStatus.VALIDATED
    Surface(onClick = { select(end.uuid) }, color = Color.White, shape = RoundedCornerShape(6.dp),
        modifier = slot) {
        Column(Modifier.padding(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("$side · ${percentage.formattedPercent()}", style = MaterialTheme.typography.labelLarge)
            Box(Modifier.fillMaxWidth().height(6.dp).background(track)) {
                Box(Modifier.fillMaxWidth(((percentage ?: 0.0) / 100.0).toFloat()).fillMaxHeight()
                    .background(if (validated) validatedBar else provisionalBar))
            }
            Text(if (validated) "Validée" else "Provisoire", style = MaterialTheme.typography.bodySmall)
            Text("${row.totals.impactCount} fl. · ${row.totals.score} pts", style = MaterialTheme.typography.bodySmall)
        }
    }
}

private fun EndConfigurationField.label(): String = when (this) {
    EndConfigurationField.TARGET_TYPE -> "profil complet du blason"
    EndConfigurationField.REGULATORY_EDITION -> "édition réglementaire"
    EndConfigurationField.DISTANCE_M -> "distance"
    EndConfigurationField.ARROW_COUNT_MODE -> "mode de flèches"
    EndConfigurationField.ARROW_COUNT_PER_END -> "nombre de flèches"
    EndConfigurationField.IS_INDOOR -> "salle ou extérieur"
    EndConfigurationField.SCORING_MODE -> "mode de score"
}

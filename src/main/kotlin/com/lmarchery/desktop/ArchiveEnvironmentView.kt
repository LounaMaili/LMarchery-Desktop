package com.lmarchery.desktop

import androidx.compose.foundation.VerticalScrollbar
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.rememberScrollbarAdapter
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.LinkAnnotation
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.withLink
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.lmarchery.core.model.place.*
import com.lmarchery.core.model.weather.*
import java.time.Instant

private enum class EnvironmentTab(val label: String, val since: Int) {
    PLACE("Lieu adopté", 5), OBSERVATIONS("Relevés", 6), ESTIMATES("Estimations", 7), CATALOG("Favoris", 5),
}

@Composable
internal fun ArchiveEnvironmentDialog(archive: OpenedArchive, session: ArchiveSession?, close: () -> Unit) {
    DialogWindow(onCloseRequest = close, title = "Lieux et météo",
        state = rememberDialogState(width = 735.dp, height = 450.dp)) {
        DesktopTheme { Surface(Modifier.fillMaxSize()) { ArchiveEnvironmentView(archive, session, close) } }
    }
}

@Composable
internal fun ArchiveEnvironmentView(archive: OpenedArchive, session: ArchiveSession?, close: () -> Unit) {
    val environment = requireNotNull(archive.environment)
    val tabs = EnvironmentTab.entries.filter { archive.version >= it.since && (session != null || it == EnvironmentTab.CATALOG) }
    var tab by remember(archive, session) { mutableStateOf(tabs.first()) }
    val id = session?.header?.uuid
    val indices = remember(session, tab) {
        if (tab == EnvironmentTab.OBSERVATIONS)
            (session?.source as? SessionSource.Configured)?.session?.ends.orEmpty().associate { it.uuid to it.end.index }
        else emptyMap()
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(if (tab == EnvironmentTab.CATALOG) "Catalogue des favoris" else session?.header?.title.orEmpty(),
                    style = MaterialTheme.typography.titleMedium, maxLines = 2)
                Text("${archive.filename} · JSON V${archive.version}", style = MaterialTheme.typography.bodySmall)
            }
            TextButton(onClick = close) { Text("Fermer") }
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            tabs.forEach { choice -> FilterChip(tab == choice, { tab = choice }, label = { Text(choice.label) }) }
        }
        key(archive, session, tab) {
            val state = rememberLazyListState()
            Box(Modifier.weight(1f)) {
                LazyColumn(state = state, modifier = Modifier.fillMaxSize().padding(end = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    when (tab) {
                        EnvironmentTab.PLACE -> item {
                            val place = environment.snapshots[id]
                            if (place == null) Text("Aucun lieu structuré adopté pour cette séance.")
                            else Panel {
                                Text("Lieu adopté le ${place.adoptedAt}")
                                Text(place.site.describe())
                                Text(place.line?.let { "Ligne à l’adoption · " + it.describe() } ?: "Aucune ligne adoptée.")
                                Text("Orientation effective de séance\n" + place.orientation.describe())
                            }
                        }
                        EnvironmentTab.OBSERVATIONS -> {
                            val records = environment.observations[id].orEmpty()
                            if (records.isEmpty()) item { Text("Aucun relevé manuel pour cette séance.") }
                            items(records, key = { it.uuid }) { record ->
                                Panel { Text(record.describe(indices)) }
                            }
                        }
                        EnvironmentTab.ESTIMATES -> {
                            val estimates = environment.estimates[id].orEmpty()
                            if (estimates.isEmpty()) item { Text("Aucune estimation ni prévision pour cette séance.") }
                            items(estimates, key = { it.uuid }) { row ->
                                Panel {
                                    Text(row.estimate.describe())
                                    if (row.estimate.provider.equals("Open-Meteo", ignoreCase = true)) OpenMeteoCredit()
                                }
                            }
                        }
                        EnvironmentTab.CATALOG -> {
                            if (environment.places.sites.isEmpty()) item { Text("Aucun lieu favori dans cette archive.") }
                            for (site in environment.places.sites) {
                                item(key = site.uuid) { Text(site.describe(), style = MaterialTheme.typography.titleMedium) }
                                items(environment.linesBySite[site.uuid].orEmpty(), key = { it.uuid }) { line ->
                                    Panel { Text(line.describe()) }
                                }
                            }
                        }
                    }
                }
                VerticalScrollbar(rememberScrollbarAdapter(state), Modifier.align(Alignment.CenterEnd).fillMaxHeight())
            }
        }
    }
}

private fun Double?.measure(unit: String) = this?.let { "$it $unit" } ?: "valeur inconnue"
private fun Instant?.instant() = this?.toString() ?: "instant inconnu"
private fun NorthReference.label() = when (this) {
    NorthReference.TRUE_NORTH -> "nord géographique"
    NorthReference.MAGNETIC_NORTH -> "nord magnétique"
}

internal fun LineOrientation?.describe(): String {
    if (this == null) return "Orientation non renseignée"
    return buildString {
        append("Valeur retenue · $degrees° · ${reference.label()}")
        append(if (origin == OrientationOrigin.MANUAL) " · saisie manuelle" else " · mesure confirmée")
        append("\nIncertitude · ${uncertaintyDegrees.measure("°")} · confirmation · ${confirmedAt.instant()}")
        reading?.let {
            append("\nMesure d’origine · ${it.magneticDegrees}° magnétiques · ${it.measuredAt}")
            val method = when (it.method) {
                CompassMethod.ROTATION_VECTOR -> "vecteur de rotation"
                CompassMethod.GEOMAGNETIC_ROTATION_VECTOR -> "vecteur de rotation géomagnétique"
            }
            val quality = when (it.quality) { CompassQuality.MEDIUM -> "moyenne"; CompassQuality.HIGH -> "élevée" }
            append("\nMéthode · $method · qualité · $quality")
        }
    }
}

private fun ShootingSite.describe() = buildString {
    append(name)
    description?.let { append(" · $it") }
    val point = position
    if (point == null) append("\nPosition non renseignée") else {
        append("\nLatitude ${point.latitude}° · longitude ${point.longitude}°")
        append("\nOrigine · ${if (point.origin == null) "inconnue" else "manuelle"} · précision · ${point.accuracyMetres.measure("m")}")
    }
}

private fun ShootingLine.describe() = buildString {
    append(name)
    append(if (active) " · active" else " · désactivée")
    description?.let { append(" · $it") }
    append("\n" + orientation.describe())
}

internal fun WeatherObservation.describe(endIndices: Map<String, Int>) = buildString {
    val ends = scope.endUuids
    append("Observation manuelle · ")
    append(when (ends.size) {
        0 -> "séance entière"
        1 -> "volée " + endIndices.getValue(ends.single())
        else -> "volées " + ends.map { endIndices.getValue(it) }.sorted().joinToString()
    })
    append("\nObservée le $observedAt · début de validité $validFrom · fin ${validUntil.instant()}")
    append("\nVent moyen · ${meanMps.measure("m/s")} · rafales · ${gustMps.measure("m/s")}")
    val direction = from
    append("\nDirection d’origine · " + when {
        variableWind -> "variable"
        meanMps == 0.0 -> "indéfinie (calme)"
        direction != null -> "${direction.degrees}° · ${direction.north.label()} · incertitude ${direction.uncertaintyDegrees.measure("°")}"
        else -> "inconnue"
    })
    append("\nTempérature · ${temperatureC.measure("°C")}")
    append("\nPluie · " + when (rain) { RainReport.RAIN -> "observée"; RainReport.NO_RAIN -> "aucune observée"; null -> "inconnue" })
    append(" · quantité · ${precipitationMm.measure("mm")}")
}

private fun WeatherPoint.coordinates() = "latitude $latitude° · longitude $longitude°"

internal fun WeatherEstimate.describe() = buildString {
    append(if (kind == EstimateKind.FORECAST) "Prévision" else "Estimation modélisée")
    append(" · $provider\nValide le $validAt · récupérée le $retrievedAt · émission ${issuedAt.instant()}")
    append("\nSélection · ${modelSelection ?: "inconnue"} · modèle identifié · ${model ?: "inconnu"}")
    append("\nPoint demandé · ${requested.coordinates()}\nMaille · ${grid?.coordinates() ?: "inconnue"}")
    append("\nVent · ${windMps.measure("m/s")} · rafales · ${gustMps.measure("m/s")} · hauteur · ${windHeightM.measure("m")}")
    append("\nDirection d’origine · " + if (windMps == 0.0) "indéfinie (calme)" else
        fromTrueDegrees?.let { "$it° · nord géographique" } ?: "inconnue")
    append("\nTempérature · ${temperatureC.measure("°C")} · hauteur · ${temperatureHeightM.measure("m")}")
    append("\nCumul de précipitations · ${precipitationMm.measure("mm")} · pas précédent · ${intervalSeconds?.let { "$it s" } ?: "inconnu"}")
}

@Composable
private fun OpenMeteoCredit() {
    Text(buildAnnotatedString {
        append("Données météo · ")
        withLink(LinkAnnotation.Url("https://open-meteo.com/")) { append("Open-Meteo") }
        append(" · ")
        withLink(LinkAnnotation.Url("https://creativecommons.org/licenses/by/4.0/")) { append("CC BY 4.0") }
        append(" · valeurs archivées (direction exprimée selon la convention de l’archive).")
    }, style = MaterialTheme.typography.bodySmall)
}

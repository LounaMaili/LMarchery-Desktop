package com.lmarchery.desktop

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.lmarchery.core.model.target.TargetZone
import com.lmarchery.core.scoring.grouping.SpatialFrequency

internal fun LazyListScope.explorerZoneItems(series: ExplorerSeries) {
    val archives = ArchiveSlot.entries.mapNotNull { slot -> series.archives[slot]?.let { slot to it.zoneDistribution } }
    val zones = archives.first().second.zones
    val maximum = series.zoneBarMaximum
    item(key = "zones/summary") {
        Panel {
            Text("Répartition par zones du blason", Modifier.semantics { heading() },
                style = MaterialTheme.typography.titleMedium)
            Text("Zones déterminées par les positions archivées. Près d’un cordon, la géométrie exacte peut différer du score calculé archivé.",
                style = MaterialTheme.typography.bodySmall)
            Text("Pourcentages sur tous les impacts retenus de chaque archive, hors blason compris.",
                style = MaterialTheme.typography.bodySmall)
            archives.forEach { (slot, distribution) ->
                val counts = distribution.counts
                Text(series.byArchive.getValue(slot).first().origin.session.provenance(),
                    style = MaterialTheme.typography.titleSmall)
                Text("${counts.retainedImpactCount} impact(s) retenu(s) · ${counts.cancelledImpactCount} annulation(s) · " +
                    "M inclus ${counts.includedMissCount} · M exclus ${counts.excludedMissCount}",
                    style = MaterialTheme.typography.bodySmall)
                distribution.xRing?.let { ring ->
                    Text("${ring.label.ifBlank { "X" }} géométrique · ${ring.frequency.count} · ${ring.frequency.zonePercentage()} " +
                        "· compris dans la zone centrale", style = MaterialTheme.typography.bodySmall)
                }
            }
            val scale = if (archives.size == 2) "Échelle commune A et B" else "Échelle"
            Text(if (maximum > 0) "$scale · 0 à $maximum impact(s)" else "Aucun impact retenu.",
                style = MaterialTheme.typography.titleSmall)
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Histogramme", Modifier.weight(1f), style = MaterialTheme.typography.bodySmall)
                Text("Impacts", Modifier.width(68.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
                Text("% retenus", Modifier.width(78.dp), textAlign = TextAlign.End, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
    // A compatible series has the same exact profile for every archive.
    items(zones.size, key = { index -> "zones/score/${zones[index].zone.score}" }) { index ->
        val zone = zones[index].zone
        ExplorerZoneRow("Zone ${zone.score} · ${zone.radialInterval()}", maximum,
            archives.map { (slot, distribution) -> slot to distribution.zones[index].frequency })
    }
    item(key = "zones/outside") {
        ExplorerZoneRow("Hors blason", maximum,
            archives.map { (slot, distribution) -> slot to distribution.outsideFace })
    }
}

@Composable
internal fun ExplorerZoneRow(label: String, maximum: Int, frequencies: List<Pair<ArchiveSlot, SpatialFrequency>>) {
    Panel {
        Text(label, Modifier.semantics { heading() }, style = MaterialTheme.typography.titleSmall)
        frequencies.forEach { (slot, frequency) ->
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Text(slot.name, Modifier.width(16.dp), style = MaterialTheme.typography.bodySmall)
                val length = if (maximum == 0) 0f else frequency.count.toFloat() / maximum
                Box(Modifier.weight(1f).height(8.dp).clip(RoundedCornerShape(4.dp)).background(Color(0xffe5ebe7))) {
                    if (length > 0f) {
                        val color = if (slot == ArchiveSlot.A) Color(0xff17604e) else Color(0xff285e96)
                        Box(Modifier.fillMaxWidth(length).fillMaxHeight().background(color))
                    }
                }
                Text(frequency.count.toString(), Modifier.width(68.dp), textAlign = TextAlign.End,
                    style = MaterialTheme.typography.bodySmall)
                Text(frequency.zonePercentage(), Modifier.width(78.dp), textAlign = TextAlign.End,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

private fun SpatialFrequency.zonePercentage() = percentageOfRetained?.let { "${it.groupingNumber()} %" } ?: "—"

private fun TargetZone.radialInterval(): String {
    val start = if (innerRadiusNormalized == 0f) "[" else "]"
    val inner = innerRadiusNormalized.toString().replace('.', ',')
    val outer = outerRadiusNormalized.toString().replace('.', ',')
    return "$start$inner – $outer] r"
}

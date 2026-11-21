package com.lmarchery.desktop

import com.lmarchery.core.model.NormalizedPoint
import com.lmarchery.core.model.session.End
import com.lmarchery.core.model.session.EndConfiguration
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.scoring.configured.ConfiguredEnd
import com.lmarchery.core.scoring.grouping.EndGrouping
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy
import com.lmarchery.core.scoring.grouping.SelectionGrouping
import com.lmarchery.core.scoring.grouping.SpatialDistribution
import com.lmarchery.core.scoring.grouping.SpatialGrid
import com.lmarchery.core.scoring.grouping.calculateSelectionGrouping
import com.lmarchery.core.scoring.grouping.calculateSpatialDistribution
import com.lmarchery.core.scoring.grouping.calculateTargetZoneDistribution
import com.lmarchery.core.scoring.mixed.ConfiguredEndScore
import com.lmarchery.core.scoring.mixed.EndConfigurationBinding
import com.lmarchery.core.scoring.mixed.EndScoringContext
import com.lmarchery.core.scoring.mixed.ScoringTotals
import com.lmarchery.core.scoring.mixed.summarizeConfiguredEnds
import java.time.LocalDate

/** Each entry belongs to one immutable archive snapshot, including when UUIDs repeat. */
internal class ExplorerSession(val slot: ArchiveSlot, val entry: ArchiveSession) {
    val date: LocalDate get() = entry.header.date.localDateTime.toLocalDate()
    val archive get() = entry.archive
    val ends: List<ExplorerEnd> = when (val source = entry.source) {
        is SessionSource.Legacy -> {
            val configuration = source.configuration
            source.session.ends.map { ExplorerEnd(this, it, configuration) }
        }
        is SessionSource.Configured -> source.session.ends.map { ExplorerEnd(this, it.end, it.configuration, it) }
    }.sortedBy { it.end.index }
}

internal class ExplorerEnd(
    val session: ExplorerSession,
    val end: End,
    val configuration: EndConfiguration,
    val capture: ConfiguredEnd? = null,
) {
    fun scoringContext() = EndScoringContext(end, EndConfigurationBinding(end.uuid, configuration))
}

internal class ExplorerCatalog(primary: OpenedArchive, secondary: OpenedArchive?) {
    val sessions = (primary.entries.map { ExplorerSession(ArchiveSlot.A, it) } +
        secondary?.entries.orEmpty().map { ExplorerSession(ArchiveSlot.B, it) })
        .sortedWith(compareBy<ExplorerSession> { it.entry.header.date.toInstant() }
            .thenBy { it.slot }.thenBy { it.entry.header.uuid })
    val configurations = sessions.flatMap { it.ends }.map { it.configuration }.distinct()
}

internal data class ExplorerPeriod(val start: LocalDate? = null, val end: LocalDate? = null) {
    init {
        require(start == null || end == null || start <= end)
    }

    operator fun contains(date: LocalDate): Boolean = (start == null || start <= date) && (end == null || date <= end)
}

internal data class ExplorerFilters(
    val period: ExplorerPeriod = ExplorerPeriod(),
    val configuration: EndConfiguration? = null,
    val status: EndStatus? = null,
) {
    fun eligibleEnds(session: ExplorerSession): List<ExplorerEnd> {
        if (session.date !in period) return emptyList()
        return session.ends.filter { row ->
            (configuration == null || row.configuration == configuration) && (status == null || row.end.status == status)
        }
    }
}

internal sealed interface ExplorerEndSelection {
    data object WholeSession : ExplorerEndSelection
    data class Individual(val ids: Set<String>) : ExplorerEndSelection
}

internal data class ExplorerQuery(
    val filters: ExplorerFilters,
    val selections: Map<ExplorerSession, ExplorerEndSelection>,
    val missPolicy: GroupingMissPolicy,
) {
    fun eligibleSelection(session: ExplorerSession, eligible: List<ExplorerEnd>): List<ExplorerEnd> =
        when (val selection = selections[session]) {
            ExplorerEndSelection.WholeSession -> eligible
            is ExplorerEndSelection.Individual -> eligible.filter { it.end.uuid in selection.ids }
            null -> emptyList()
        }
}

internal data class ExplorerScope(val configuration: EndConfiguration, val status: EndStatus)
internal data class ExplorerRow(val origin: ExplorerEnd, val grouping: EndGrouping, val score: ScoringTotals)

internal class ExplorerSeries(
    val scope: ExplorerScope,
    val rows: List<ExplorerRow>,
    val archives: Map<ArchiveSlot, ExplorerArchiveGeometry>,
) {
    val byArchive = rows.groupBy { it.origin.session.slot }
    val sessionCounts = byArchive.mapValues { (_, rows) -> rows.map { it.origin.session }.distinct().size }
    val zoneBarMaximum = archives.values.maxOf { archive ->
        val distribution = archive.zoneDistribution
        maxOf(distribution.outsideFace.count, distribution.zones.maxOfOrNull { it.frequency.count } ?: 0)
    }
}

internal class ExplorerArchiveGeometry(
    private val contexts: List<EndScoringContext>,
    val grouping: SelectionGrouping,
) {
    val zoneDistribution = calculateTargetZoneDistribution(contexts, grouping.missPolicy)

    // These are the archived positions for the scatter layer. The grid and classifications come from the core.
    val points: List<NormalizedPoint> = buildList {
        for (context in contexts) {
            for (impact in context.end.activeImpacts) {
                if (grouping.missPolicy == GroupingMissPolicy.INCLUDE_MISSES || !impact.isMiss) add(impact.point)
            }
        }
    }

    fun spatial(grid: SpatialGrid): SpatialDistribution = calculateSpatialDistribution(contexts, grid, grouping.missPolicy)
}

internal typealias ExplorerSpatialGrids = Map<ExplorerScope, Map<ArchiveSlot, SpatialDistribution>>

internal enum class ExplorerEndOverlap { IDENTICAL, DIVERGENT, INDETERMINATE }
internal data class ExplorerOverlap(
    val byEnd: Map<ExplorerEnd, ExplorerEndOverlap>,
    val sharedSessionIds: Int,
    val sharedImpactsOutsideMatchingEnds: Int,
) {
    fun count(kind: ExplorerEndOverlap): Int = byEnd.count { (end, value) -> end.session.slot == ArchiveSlot.A && value == kind }
}

internal data class ExplorerAnalysis(val series: List<ExplorerSeries>, val overlap: ExplorerOverlap?) {
    val byArchive = series.flatMap { it.rows }.groupBy { it.origin.session.slot }

    fun spatialGrids(resolution: Int): ExplorerSpatialGrids {
        val grid = SpatialGrid(resolution, resolution)
        return series.associate { group -> group.scope to group.archives.mapValues { (_, archive) -> archive.spatial(grid) } }
    }
}

/** Work only on the selected ends. Scoring and grouping are separate projections from the shared core. */
internal fun exploreStatistics(catalog: ExplorerCatalog, query: ExplorerQuery): ExplorerAnalysis {
    val selection = catalog.sessions.filter { it in query.selections }.map { session ->
        query.eligibleSelection(session, query.filters.eligibleEnds(session))
    }.filter { it.isNotEmpty() }
    val selectedScores = selection.flatMap { ends ->
        val scores = summarizeConfiguredEnds(ends.map(ExplorerEnd::scoringContext)).ends
            .associateBy { it.context.end.uuid }
        ends.map { end -> SelectedScore(end, scores.getValue(end.end.uuid)) }
    }
    val scopes = selectedScores.groupBy { ExplorerScope(it.origin.configuration, it.origin.end.status) }
    val series = scopes.map { (scope, members) ->
        val byArchive = members.groupBy { it.origin.session.slot }
        val archives = byArchive.mapValues { (_, selected) ->
            val contexts = selected.map { it.score.context }
            ExplorerArchiveGeometry(contexts, calculateSelectionGrouping(contexts, query.missPolicy))
        }
        val rowsByOrigin = byArchive.flatMap { (slot, selected) ->
            selected.zip(archives.getValue(slot).grouping.ends) { end, grouping ->
                ExplorerRow(end.origin, grouping, end.score.totals)
            }
        }.associateBy { it.origin }
        ExplorerSeries(scope, members.map { rowsByOrigin.getValue(it.origin) }, archives)
    }
    return ExplorerAnalysis(series, auditExplorerOverlap(selection.flatten()))
}

private data class SelectedScore(val origin: ExplorerEnd, val score: ConfiguredEndScore)

/** Cross-archive identity evidence is reported independently of similarity or numerical measurements. */
private fun auditExplorerOverlap(ends: List<ExplorerEnd>): ExplorerOverlap? {
    val a = ends.filter { it.session.slot == ArchiveSlot.A }
    val b = ends.filter { it.session.slot == ArchiveSlot.B }
    if (a.isEmpty() || b.isEmpty()) return null
    val aById = a.associateBy { it.end.uuid }
    val matches = mutableMapOf<ExplorerEnd, ExplorerEndOverlap>()
    for (right in b) {
        val left = aById[right.end.uuid] ?: continue
        val kind = when {
            left.session.archive.version != right.session.archive.version ||
                left.session.entry.header.uuid != right.session.entry.header.uuid ||
                (left.capture == null) != (right.capture == null) -> ExplorerEndOverlap.INDETERMINATE
            left.end == right.end && left.configuration == right.configuration && left.capture == right.capture ->
                ExplorerEndOverlap.IDENTICAL
            else -> ExplorerEndOverlap.DIVERGENT
        }
        matches[left] = kind
        matches[right] = kind
    }
    val aImpactOwners = a.flatMap { row -> row.end.impacts.map { it.uuid to row } }.toMap()
    val uncertain = b.sumOf { row ->
        row.end.impacts.count { impact ->
            val original = aImpactOwners[impact.uuid] ?: return@count false
            original.end.uuid != row.end.uuid || original.session.entry.header.uuid != row.session.entry.header.uuid
        }
    }
    val commonSessions = a.map { it.session.entry.header.uuid }.toSet() intersect b.map { it.session.entry.header.uuid }.toSet()
    return ExplorerOverlap(matches, commonSessions.size, uncertain)
}

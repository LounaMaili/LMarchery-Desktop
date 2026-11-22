package com.lmarchery.desktop

import com.lmarchery.core.model.session.EndConfiguration
import com.lmarchery.core.model.session.EndConfigurationField
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.model.session.compareEndConfigurations
import com.lmarchery.core.scoring.mixed.ConfigurationScoreGroup
import com.lmarchery.core.scoring.mixed.ConfiguredEndScore

internal data class ComparisonSide(val header: SessionHeader, val group: ConfigurationScoreGroup) {
    val validatedTens = group.ends.asSequence()
        .map { it.context.end }
        .filter { it.status == EndStatus.VALIDATED }
        .sumOf { end -> end.activeImpacts.count { it.scoreFinal == 10 }.toLong() }
}

internal data class ComparedEnd(val index: Int, val left: ConfiguredEndScore?, val right: ConfiguredEndScore?)

internal class ComparedGroup(val left: ComparisonSide, val right: ComparisonSide) {
    val configuration: EndConfiguration get() = left.group.configuration

    // Align by recorded end index. Gaps mean an end was absent from this configuration on that side.
    val progression: List<ComparedEnd> by lazy {
        val a = left.group.ends.associateBy { it.context.end.index }
        val b = right.group.ends.associateBy { it.context.end.index }
        (a.keys + b.keys).sorted().map { ComparedEnd(it, a[it], b[it]) }
    }
}

internal data class SessionComparison(
    val groups: List<ComparedGroup>,
    val leftOnly: List<EndConfiguration>,
    val rightOnly: List<EndConfiguration>,
) {
    // A precise diagnostic for a single pair. For mixed sessions the UI lists each unpaired configuration.
    val differences: Set<EndConfigurationField> get() = if (leftOnly.size == 1 && rightOnly.size == 1) {
        compareEndConfigurations(leftOnly.single(), rightOnly.single())
    } else emptySet()
}

/** Projects shared aggregates by exact EndConfiguration equality, without changing score or denominators. */
internal fun compareSessions(left: SessionAnalysis, right: SessionAnalysis): SessionComparison {
    require(left.source.header.uuid != right.source.header.uuid) { "Choisissez deux séances distinctes." }
    val a = left.summary.groups.associateBy { it.configuration }
    val b = right.summary.groups.associateBy { it.configuration }
    val pairs = a.values.mapNotNull { group ->
        val match = b[group.configuration] ?: return@mapNotNull null
        ComparedGroup(ComparisonSide(left.source.header, group), ComparisonSide(right.source.header, match))
    }
    return SessionComparison(pairs, (a.keys - b.keys).toList(), (b.keys - a.keys).toList())
}

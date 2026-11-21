package com.lmarchery.desktop

import com.lmarchery.core.model.session.EndConfiguration
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.scoring.grouping.EndGrouping
import com.lmarchery.core.scoring.grouping.EndGroupingSeries
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy

/** Geometry calculated for one session in one archive snapshot. */
internal class SessionGroupings(val missPolicy: GroupingMissPolicy, val series: List<EndGroupingSeries>) {
    val byEnd = series.flatMap { it.ends }.associateBy { it.endUuid }
    private val byScope = series.associateBy { it.configuration to it.status }

    operator fun get(configuration: EndConfiguration, status: EndStatus): EndGroupingSeries? =
        byScope[configuration to status]
}

internal data class ComparedGroupingEnd(val index: Int, val left: EndGrouping?, val right: EndGrouping?)

internal class ComparedGroupingSeries(val left: EndGroupingSeries, val right: EndGroupingSeries) {
    init {
        require(left.configuration == right.configuration && left.status == right.status && left.missPolicy == right.missPolicy)
    }

    val status: EndStatus get() = left.status

    val ends: List<ComparedGroupingEnd> by lazy {
        val a = left.ends.associateBy { it.endIndex }
        val b = right.ends.associateBy { it.endIndex }
        (a.keys + b.keys).sorted().map { index -> ComparedGroupingEnd(index, a[index], b[index]) }
    }
}

internal fun compareGroupings(
    left: SessionGroupings,
    right: SessionGroupings,
    configuration: EndConfiguration,
): List<ComparedGroupingSeries> {
    require(left.missPolicy == right.missPolicy)
    return EndStatus.entries.mapNotNull { status ->
        val a = left[configuration, status] ?: return@mapNotNull null
        val b = right[configuration, status] ?: return@mapNotNull null
        ComparedGroupingSeries(a, b)
    }
}

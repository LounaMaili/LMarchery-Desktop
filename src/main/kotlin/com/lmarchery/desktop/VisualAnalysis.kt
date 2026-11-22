package com.lmarchery.desktop

import com.lmarchery.core.model.NormalizedPoint
import com.lmarchery.core.model.session.ArrowImpact
import com.lmarchery.core.model.session.EndStatus
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.min

internal data class PlotPoint(val x: Float, val y: Float)

/** Display geometry only; +y points down, matching the Android canvas. Never scores or clamps an impact. */
internal class TargetViewport(val width: Float, val height: Float, val extent: Float = 1.2f) {
    init {
        require(width.isFinite() && width > 0 && height.isFinite() && height > 0)
        require(extent.isFinite() && extent >= 1f)
    }
    val radius = min(width, height) / (2 * extent)
    val center = PlotPoint(width / 2, height / 2)

    fun project(point: NormalizedPoint): PlotPoint? {
        if (abs(point.x) > extent || abs(point.y) > extent) return null
        return PlotPoint(center.x + point.x * radius, center.y + point.y * radius)
    }

    fun project(x: Double, y: Double): PlotPoint? {
        if (abs(x) > extent || abs(y) > extent) return null
        return PlotPoint((center.x + x * radius).toFloat(), (center.y + y * radius).toFloat())
    }

    /** Stable cycling makes coincident impacts individually selectable; the list is also keyboard accessible. */
    fun pick(impacts: List<ArrowImpact>, at: PlotPoint, tolerance: Float, selected: String?): String? {
        require(tolerance.isFinite() && tolerance >= 0)
        val hits = impacts.mapNotNull { impact ->
            project(impact.point)?.let { point ->
                val distance = hypot((point.x - at.x).toDouble(), (point.y - at.y).toDouble())
                if (distance <= tolerance) impact to distance else null
            }
        }.sortedWith(compareBy<Pair<ArrowImpact, Double>> { it.second }.thenBy { it.first.index })
        if (hits.isEmpty()) return null
        val current = hits.indexOfFirst { it.first.uuid == selected }
        return hits[(current + 1) % hits.size].first.uuid
    }
}

internal data class ScoreFrequency(val score: Int, val count: Long)

/** One exact configuration at a time. Counts recorded final decisions, X included in its numeric score. */
internal fun validatedScoreDistribution(ends: List<EndReading>): List<ScoreFrequency> {
    require(ends.map { it.configuration }.distinct().size <= 1) { "La distribution exige une configuration exacte." }
    return ends.asSequence().filter { it.end.status == EndStatus.VALIDATED }
        .flatMap { it.end.activeImpacts.asSequence() }
        .groupingBy { it.scoreFinal }.fold(0L) { count, _ -> count + 1 }
        .toSortedMap(reverseOrder()).map { ScoreFrequency(it.key, it.value) }
}

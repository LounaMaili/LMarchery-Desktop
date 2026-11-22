package com.lmarchery.desktop

import com.lmarchery.core.model.session.End
import com.lmarchery.core.model.session.EndConfiguration
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.model.session.Session
import com.lmarchery.core.model.session.SessionStatus
import com.lmarchery.core.model.time.SessionDateTime
import com.lmarchery.core.scoring.SessionScoreSummary
import com.lmarchery.core.scoring.summarizeSessionScore
import com.lmarchery.core.scoring.archive.TargetProfileSnapshot
import com.lmarchery.core.scoring.configured.ConfiguredSession
import com.lmarchery.core.scoring.configured.EndConfigurationOrigin
import com.lmarchery.core.scoring.configured.summarizeConfiguredSession
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy
import com.lmarchery.core.scoring.grouping.summarizeEndGroupings
import com.lmarchery.core.scoring.mixed.*

internal data class SessionHeader(
    val uuid: String,
    val title: String,
    val date: SessionDateTime,
    val status: SessionStatus,
    val plannedEnds: Int?,
    val location: String?,
    val notes: String?,
    val bowUuid: String?,
    val arrowSetUuid: String?,
)

internal sealed interface SessionSource {
    val header: SessionHeader

    data class Legacy(val session: Session, val profile: TargetProfileSnapshot) : SessionSource {
        override val header = with(session) {
            SessionHeader(uuid, title, date, status, plannedEndCount, locationName, notes, bowUuid, arrowSetUuid)
        }
        val configuration get() = with(session) {
            EndConfiguration(targetType, profile.regulatoryEdition, distanceM, arrowCountMode, arrowCountPerEnd, isIndoor, scoringMode)
        }
    }

    data class Configured(val session: ConfiguredSession) : SessionSource {
        override val header = with(session.metadata) {
            SessionHeader(session.uuid, title, date, session.status, plannedEndCount, locationName, notes, bowUuid, arrowSetUuid)
        }
    }
}

internal data class EndReading(
    val end: End,
    val configuration: EndConfiguration,
    val origin: EndConfigurationOrigin?,
    val totals: ScoringTotals,
)

internal data class SessionAnalysis(
    val source: SessionSource,
    val sessionConfiguration: EndConfiguration,
    val summary: MixedScoreSummary,
    val ends: List<EndReading>,
    val legacy: SessionScoreSummary?,
) {
    // The archive owns this analysis cache. Each policy is evaluated once, off the UI thread.
    private val withMisses by lazy { calculateGroupings(GroupingMissPolicy.INCLUDE_MISSES) }
    private val withoutMisses by lazy { calculateGroupings(GroupingMissPolicy.EXCLUDE_MISSES) }

    fun groupings(policy: GroupingMissPolicy): SessionGroupings = when (policy) {
        GroupingMissPolicy.INCLUDE_MISSES -> withMisses
        GroupingMissPolicy.EXCLUDE_MISSES -> withoutMisses
    }

    private fun calculateGroupings(policy: GroupingMissPolicy) =
        SessionGroupings(policy, summarizeEndGroupings(summary.ends.map { it.context }, policy))

    val heterogeneous: Boolean get() = summary.homogeneity == ConfigurationHomogeneity.HETEROGENEOUS
    val validatedTens: Int = ends.asSequence().filter { it.end.status == EndStatus.VALIDATED }
            .sumOf { it.end.activeImpacts.count { impact -> impact.scoreFinal == 10 } }
}

internal fun analyzeSession(source: SessionSource): SessionAnalysis = when (source) {
    is SessionSource.Legacy -> {
        val session = source.session
        // An explicit homogeneous contract can scope a calculation. It supplies no per-end capture or provenance.
        val configuration = source.configuration
        val summary = summarizeConfiguredEnds(session.ends.map { end ->
            EndScoringContext(end, EndConfigurationBinding(end.uuid, configuration))
        })
        // Historical APIs expose Int scores. Large custom profiles keep the checked Long result.
        val historical = if (summary.totals.validated.score <= Int.MAX_VALUE) summarizeSessionScore(session) else null
        SessionAnalysis(source, configuration, summary, summary.toEndReadings(), historical)
    }
    is SessionSource.Configured -> {
        val session = source.session
        val summary = summarizeConfiguredSession(session)
        val origins = session.ends.associate { it.uuid to it.origin }
        SessionAnalysis(source, session.initialConfiguration, summary, summary.toEndReadings(origins), null)
    }
}

private fun MixedScoreSummary.toEndReadings(origins: Map<String, EndConfigurationOrigin> = emptyMap()) =
    ends.map { EndReading(it.context.end, it.context.configuration, origins[it.context.end.uuid], it.totals) }

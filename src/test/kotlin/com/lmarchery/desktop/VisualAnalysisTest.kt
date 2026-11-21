package com.lmarchery.desktop

import com.lmarchery.core.model.NormalizedPoint
import com.lmarchery.core.model.session.EndStatus
import kotlin.test.*

class VisualAnalysisTest {
    private fun mixed() = analyzeSession(SessionSource.Configured(syntheticV4().sessions.first()))

    @Test fun `normalized coordinates match Android axes and preserve a circular target in a rectangle`() {
        val viewport = TargetViewport(480f, 240f, 1.2f)
        assertEquals(100f, viewport.radius, .001f)
        assertEquals(PlotPoint(240f, 120f), viewport.project(NormalizedPoint(0f, 0f)))
        assertEquals(PlotPoint(340f, 120f), viewport.project(NormalizedPoint(1f, 0f)))
        assertEquals(PlotPoint(240f, 220f), viewport.project(NormalizedPoint(0f, 1f)))
        val upperLeft = assertNotNull(viewport.project(NormalizedPoint(-1f, -1f)))
        assertEquals(140f, upperLeft.x, .001f)
        assertEquals(20f, upperLeft.y, .001f)
    }

    @Test fun `misses inside the margin are projected and extreme coordinates are never clamped`() {
        val viewport = TargetViewport(240f, 240f)
        assertNotNull(viewport.project(NormalizedPoint(1.1f, 0f)))
        assertNotNull(viewport.project(NormalizedPoint(1.2f, -1.2f)))
        assertNull(viewport.project(NormalizedPoint(1.21f, 0f)))
        assertNull(viewport.project(NormalizedPoint(Float.MAX_VALUE, -Float.MAX_VALUE)))
        assertNotNull(TargetViewport(240f, 240f, 2f).project(NormalizedPoint(1.5f, 0f)))
    }

    @Test fun `viewport rejects non finite or empty dimensions`() {
        for (size in listOf(0f, -1f, Float.NaN, Float.POSITIVE_INFINITY)) {
            assertFailsWith<IllegalArgumentException> { TargetViewport(size, 100f) }
            assertFailsWith<IllegalArgumentException> { TargetViewport(100f, size) }
        }
        assertFailsWith<IllegalArgumentException> { TargetViewport(100f, 100f, .9f) }
    }

    @Test fun `overlapping impacts can be selected in turn without editing them`() {
        val original = mixed().ends.first().end.impacts.first()
        val second = original.copy(uuid = "d2000000-0000-4000-8000-000000000001", index = 2)
        val impacts = listOf(original, second)
        val viewport = TargetViewport(240f, 240f)
        val center = viewport.center
        assertEquals(original.uuid, viewport.pick(impacts, center, 15f, null))
        assertEquals(second.uuid, viewport.pick(impacts, center, 15f, original.uuid))
        assertEquals(original.uuid, viewport.pick(impacts, center, 15f, second.uuid))
        assertNull(viewport.pick(impacts, PlotPoint(0f, 0f), 15f, original.uuid))
        assertEquals(NormalizedPoint(0f, 0f), original.point)
    }

    @Test fun `corrected position and previous position remain distinct on the plot`() {
        val impact = mixed().ends.first().end.impacts[1]
        val viewport = TargetViewport(240f, 240f)
        assertEquals(PlotPoint(145f, 120f), viewport.project(impact.point))
        assertEquals(PlotPoint(160f, 120f), viewport.project(impact.repositions.single().previousPoint))
        assertEquals(8, impact.scoreCalculated)
        assertEquals(9, impact.scoreFinal)
    }

    @Test fun `distribution counts final decisions and X once for one exact validated configuration`() {
        val analysis = mixed()
        val ends = analysis.ends.filter { it.configuration == analysis.ends.first().configuration }
        assertEquals(listOf(ScoreFrequency(10, 1), ScoreFrequency(9, 1), ScoreFrequency(0, 1)),
            validatedScoreDistribution(ends))
        val frequencies = validatedScoreDistribution(ends)
        assertEquals(analysis.summary.groups.first().totals.validated.score, frequencies.sumOf { it.score.toLong() * it.count })
        assertEquals(analysis.summary.groups.first().totals.validated.impactCount, frequencies.sumOf { it.count })
    }

    @Test fun `provisional and cancelled arrows do not enter the validated histogram`() {
        val analysis = mixed()
        val provisional = analysis.ends.filter { it.end.status != EndStatus.VALIDATED }
        assertTrue(validatedScoreDistribution(provisional).isEmpty())
        val cancelledEnd = provisional.first()
        val validated = cancelledEnd.copy(end = cancelledEnd.end.validate(cancelledEnd.end.updatedAt))
        assertEquals(listOf(ScoreFrequency(9, 1)), validatedScoreDistribution(listOf(validated)))
        assertEquals(2, cancelledEnd.end.impacts.size)
        assertEquals(1, cancelledEnd.end.cancellations.size)
    }

    @Test fun `mixing configurations in a histogram is rejected`() {
        assertFailsWith<IllegalArgumentException> { validatedScoreDistribution(mixed().ends) }
    }

    @Test fun `empty end percentage is absent and progression totals are the shared results`() {
        val analysis = mixed()
        assertNull(analysis.ends.last().totals.percentageOfRecordedArrows)
        for (row in analysis.ends) {
            val original = analysis.summary.ends.single { it.context.end.uuid == row.end.uuid }
            assertSame(original.totals, row.totals)
        }
    }
}

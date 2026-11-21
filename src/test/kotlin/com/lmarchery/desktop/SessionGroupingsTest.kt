package com.lmarchery.desktop

import com.lmarchery.core.export.ArchiveV4JsonCodec
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy.EXCLUDE_MISSES
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy.INCLUDE_MISSES
import com.lmarchery.core.scoring.grouping.GroupingUnit
import com.lmarchery.core.scoring.grouping.calculateEndGrouping
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*

class SessionGroupingsTest {
    @TempDir lateinit var directory: Path

    @Test fun `mixed V4 uses the archived context and keeps cancelled and manual decisions intact`() {
        val analysis = analyzeSession(SessionSource.Configured(syntheticV4().sessions.first()))
        val with = analysis.groupings(INCLUDE_MISSES)
        val without = analysis.groupings(EXCLUDE_MISSES)
        assertSame(with, analysis.groupings(INCLUDE_MISSES))
        assertSame(without, analysis.groupings(EXCLUDE_MISSES))
        assertEquals(2, with.series.size)
        for (row in analysis.summary.ends) {
            val id = row.context.end.uuid
            assertEquals(calculateEndGrouping(row.context), with.byEnd[id])
            assertEquals(calculateEndGrouping(row.context, EXCLUDE_MISSES), without.byEnd[id])
        }
        val (classic, compound, empty) = analysis.ends
        val a = with.byEnd.getValue(classic.end.uuid)
        val filtered = without.byEnd.getValue(classic.end.uuid)
        assertEquals(3, a.impactCount)
        assertEquals(1, a.includedMissCount)
        assertEquals(2, filtered.impactCount)
        assertEquals(1, filtered.excludedMissCount)
        assertEquals(5.0, filtered.measurementsIn(GroupingUnit.CENTIMETERS).dispersion?.diameter)
        assertEquals(50.0, filtered.measurementsIn(GroupingUnit.MILLIMETERS).dispersion?.diameter)
        assertEquals(9, classic.end.impacts[1].scoreFinal)
        assertEquals(8, classic.end.impacts[1].scoreCalculated)
        assertEquals(1, compound.end.cancellations.size)
        val b = with.byEnd.getValue(compound.end.uuid)
        assertEquals(1, b.impactCount)
        assertEquals(compound.end.activeImpacts.single().point.x.toDouble(), b.normalized.center?.x)
        assertNull(b.normalized.dispersion)
        val c = with.byEnd.getValue(empty.end.uuid)
        assertEquals(0, c.impactCount)
        assertNull(c.normalized.center)
        assertNull(c.normalized.dispersion)
    }

    @Test fun `long custom session keeps the empty end and coincident zero separate`() {
        val session = recipeArchive().sessions.single { it.ends.size == 72 }
        val groups = analyzeSession(SessionSource.Configured(session)).groupings(EXCLUDE_MISSES)
        val validated = groups.series.single { it.status == EndStatus.VALIDATED }
        val provisional = groups.series.single { it.status == EndStatus.EDITING }
        assertEquals((1..71).toList(), validated.ends.map { it.endIndex })
        val first = validated.ends.first()
        assertEquals(42, first.configuration.targetType.diameterCm)
        assertEquals(2, first.impactCount)
        assertEquals(0.0, first.normalized.dispersion?.diameter)
        assertEquals(.2f.toDouble() * 21, first.measurementsIn(GroupingUnit.CENTIMETERS).center?.x)
        assertEquals(-.2f.toDouble() * 210, first.measurementsIn(GroupingUnit.MILLIMETERS).center?.y)
        assertEquals(72, provisional.ends.single().endIndex)
        assertNull(provisional.ends.single().normalized.center)
    }

    @Test fun `two sessions in one archive align only their common status and exact configuration`() {
        val archive = opened("a.json", ArchiveV4JsonCodec().encode(recipeArchive()))
        val left = archive.entries.first().analysis().getOrThrow()
        val reference = archive.entries.last().analysis().getOrThrow()
        val a = left.groupings(INCLUDE_MISSES)
        val b = reference.groupings(INCLUDE_MISSES)
        val comparison = compareGroupings(a, b, left.sessionConfiguration).single()
        assertEquals(EndStatus.VALIDATED, comparison.status)
        val (paired, onlyB) = comparison.ends
        assertEquals(1, paired.index)
        assertEquals(left.ends.first().end.uuid, paired.left?.endUuid)
        assertEquals(reference.ends.first().end.uuid, paired.right?.endUuid)
        assertEquals(2, onlyB.index)
        assertNull(onlyB.left)
        assertNotNull(onlyB.right)
        assertTrue(compareGroupings(a, b, left.ends[1].configuration).isEmpty())
        assertFailsWith<IllegalArgumentException> {
            compareGroupings(a, reference.groupings(EXCLUDE_MISSES), left.sessionConfiguration)
        }
    }

    @Test fun `equal UUIDs across two archives keep different geometry and original bytes`() {
        val recipe = recipeArchive()
        val codec = ArchiveV4JsonCodec()
        val inputA = codec.encode(recipe)
        val inputB = codec.encode(crossArchive(recipe))
        val a = opened("a.json", inputA)
        val b = opened("b.json", inputB)
        val pair = ArchiveComparison(a.entries.first(), b.entries.first())
        val group = pair.analyze().groups.single()
        val left = pair.left.analysis().getOrThrow().groupings(INCLUDE_MISSES)
        val right = pair.right.analysis().getOrThrow().groupings(INCLUDE_MISSES)
        val (index, endA, endB) = compareGroupings(left, right, group.configuration).single().ends.single()
        assertEquals(1, index)
        assertEquals(endA?.endUuid, endB?.endUuid)
        assertEquals(3, endA?.impactCount)
        assertEquals(2, endB?.impactCount)
        assertNotEquals(endA?.normalized, endB?.normalized)
        assertContentEquals(inputA, Files.readAllBytes(a.path))
        assertContentEquals(inputB, Files.readAllBytes(b.path))
    }

    private fun opened(name: String, bytes: ByteArray): OpenedArchive {
        val path = Files.write(directory.resolve(name), bytes)
        return assertIs<OpenArchiveResult.Opened>(ArchiveReader().open(path)).archive
    }
}

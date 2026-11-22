package com.lmarchery.desktop

import com.lmarchery.core.export.ArchiveV4JsonCodec
import com.lmarchery.core.model.NormalizedPoint
import com.lmarchery.core.model.session.ArrowCountMode
import com.lmarchery.core.model.session.EndConfiguration
import com.lmarchery.core.model.session.EndConfigurationField
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.model.session.ScoringMode
import com.lmarchery.core.model.time.SessionDateTime
import com.lmarchery.core.scoring.configured.ConfiguredSession
import com.lmarchery.core.scoring.configured.ConfiguredSessionMetadata
import com.lmarchery.core.scoring.scoreArrowImpact
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.time.ZoneId
import kotlin.test.*

class SessionComparisonTest {
    @TempDir lateinit var directory: Path

    @Test fun `mixed archive compares only shared groups and keeps original scores and denominators`() {
        val bytes = ArchiveV4JsonCodec().encode(recipeArchive())
        val file = directory.resolve("d2b.json")
        Files.write(file, bytes)
        val archive = assertIs<OpenArchiveResult.Opened>(ArchiveReader().open(file)).archive
        val mixed = analyzeSession(archive.sessions.single { it.header.title.startsWith("Séance mixte") })
        val reference = analyzeSession(archive.sessions.single { it.header.title.startsWith("Recette · comparaison") })
        val result = compareSessions(mixed, reference)
        val shared = result.groups.single()
        assertSame(mixed.summary.groups.first(), shared.left.group)
        assertSame(reference.summary.groups.single(), shared.right.group)
        assertEquals(listOf(mixed.summary.groups.last().configuration), result.leftOnly)
        assertTrue(result.rightOnly.isEmpty())
        val a = shared.left.group.totals.validated
        val b = shared.right.group.totals.validated
        assertEquals(19L, a.score)
        assertEquals(3L, a.impactCount)
        assertEquals(1L, a.endCount)
        assertEquals(1L, shared.left.validatedTens)
        assertEquals(1L, a.nineCount)
        assertEquals(1L, a.xCount)
        assertEquals(1L, a.missCount)
        val corrected = shared.left.group.ends.first().context.end.impacts[1]
        assertEquals(8, corrected.scoreCalculated)
        assertEquals(9, corrected.scoreFinal)
        assertEquals(18L, b.score)
        assertEquals(2L, b.impactCount)
        assertEquals(2L, b.endCount)
        assertEquals(9.0, b.averagePerArrow)
        assertEquals(9.0, b.averagePerEnd)
        assertEquals(20L, b.recordedArrowMaximum)
        assertEquals(60L, b.recordedCapacityMaximum)
        assertEquals(90.0, b.percentageOfRecordedArrows)
        assertEquals(30.0, b.percentageOfRecordedCapacity)
        assertEquals(listOf(1, 2, 3), shared.progression.map { it.index })
        assertNull(shared.progression[1].left)
        assertNull(shared.progression[2].left)
        val empty = checkNotNull(shared.progression[2].right)
        assertEquals(EndStatus.EDITING, empty.context.end.status)
        assertNull(empty.totals.percentageOfRecordedArrows)
        assertContentEquals(bytes, Files.readAllBytes(file))
    }

    @Test fun `matching compound group retains cancellation evidence and provisional scope`() {
        val mixed = analyzeSession(SessionSource.Configured(syntheticV4().sessions.first()))
        val compound = mixed.summary.groups.last().configuration
        val shared = compareSessions(mixed, sample(compound)).groups.single()
        assertEquals(compound, shared.configuration)
        assertEquals(0L, shared.left.group.totals.validated.endCount)
        val provisional = shared.left.group.totals.provisional
        assertEquals(9L, provisional.score)
        assertEquals(1L, provisional.impactCount)
        assertEquals(2L, provisional.endCount)
        val end = checkNotNull(shared.progression.first { it.index == 2 }.left).context.end
        assertEquals(2, end.impacts.size)
        assertEquals(1, end.cancellations.size)
        assertEquals(10, end.impacts.single { it.uuid == end.cancellations.single().impactUuid }.scoreFinal)
    }

    @Test fun `same name and diameter do not hide any incompatibility field`() {
        val base = recipeArchive().sessions.single { it.ends.size == 72 }.initialConfiguration
            .copy(arrowCountMode = ArrowCountMode.FIXED, arrowCountPerEnd = 3)
        val analysis = sample(base)
        val otherZones = base.targetType.zones.map { it.copy(colorHex = "#CEDEF0") }
        val cases = listOf(
            base.copy(targetType = base.targetType.copy(zones = otherZones)) to setOf(EndConfigurationField.TARGET_TYPE),
            base.copy(regulatoryEdition = "Édition synthétique") to setOf(EndConfigurationField.REGULATORY_EDITION),
            base.copy(distanceM = 25) to setOf(EndConfigurationField.DISTANCE_M),
            base.copy(arrowCountMode = ArrowCountMode.FREE, arrowCountPerEnd = null) to
                setOf(EndConfigurationField.ARROW_COUNT_MODE, EndConfigurationField.ARROW_COUNT_PER_END),
            base.copy(arrowCountPerEnd = 6) to setOf(EndConfigurationField.ARROW_COUNT_PER_END),
            base.copy(isIndoor = false) to setOf(EndConfigurationField.IS_INDOOR),
            base.copy(scoringMode = ScoringMode.COMPETITION) to setOf(EndConfigurationField.SCORING_MODE),
        )
        for ((changed, fields) in cases) {
            val result = compareSessions(analysis, sample(changed))
            assertTrue(result.groups.isEmpty(), fields.toString())
            assertEquals(fields, result.differences)
            assertEquals(listOf(base), result.leftOnly)
            assertEquals(listOf(changed), result.rightOnly)
        }
    }

    @Test fun `large custom scores remain exact and an empty session contributes no group`() {
        val file = directory.resolve("maximum.json")
        Files.write(file, largeHistoricalArchive())
        val entry = assertIs<OpenArchiveResult.Opened>(ArchiveReader().open(file)).archive.entries.single()
        val legacy = entry.analysis().getOrThrow()
        val configuration = legacy.sessionConfiguration
        val other = sample(configuration, impactCount = 2)
        val pair = compareSessions(legacy, other).groups.single()
        assertEquals(4_294_967_294L, pair.left.group.totals.validated.score)
        assertEquals(4_294_967_294L, pair.right.group.totals.validated.score)
        assertEquals(6_442_450_941L, pair.right.group.totals.validated.recordedCapacityMaximum)
        assertEquals(0L, pair.right.validatedTens)
        assertEquals(100.0, pair.right.group.totals.validated.percentageOfRecordedArrows)
        val empty = compareSessions(legacy, sample(configuration, impactCount = 0))
        assertTrue(empty.groups.isEmpty())
        assertTrue(empty.rightOnly.isEmpty())
        assertEquals(listOf(configuration), empty.leftOnly)
        assertFailsWith<IllegalArgumentException> { ArchiveComparison(entry, entry) }
    }

    private fun sample(configuration: EndConfiguration, impactCount: Int = 1): SessionAnalysis {
        val time = Instant.parse("2026-01-01T09:00:00Z")
        val metadata = ConfiguredSessionMetadata(SessionDateTime.fromInstant(time, ZoneId.of("Europe/Paris")), "Séance synthétique")
        var session = ConfiguredSession.create(uuid(), metadata, configuration, time).start(time)
        if (impactCount > 0) {
            val endId = uuid()
            session = session.createNextEnd(endId, time)
            repeat(impactCount) { index ->
                val impact = scoreArrowImpact(uuid(), index + 1, configuration.targetType,
                    NormalizedPoint(0f, 0f), configuration.scoringMode, createdAt = time)
                session = session.withImpact(endId, impact)
            }
            session = session.validateEnd(endId, time)
        }
        return analyzeSession(SessionSource.Configured(session))
    }

    private var nextId = 0
    private fun uuid(): String = "d2000000-0000-4000-8000-" + (++nextId).toString().padStart(12, '0')
}

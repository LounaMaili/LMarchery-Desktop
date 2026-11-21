package com.lmarchery.desktop

import com.lmarchery.core.export.ArchiveDocumentDecoder
import com.lmarchery.core.export.ArchiveDocumentRead
import com.lmarchery.core.export.ArchiveV3JsonCodec
import com.lmarchery.core.export.ArchiveV4JsonCodec
import com.lmarchery.core.model.NormalizedPoint
import com.lmarchery.core.model.session.ArrowCountMode
import com.lmarchery.core.model.session.End
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.model.time.SessionDateTime
import com.lmarchery.core.scoring.archive.TargetProfileSnapshot
import com.lmarchery.core.scoring.archive.v3.ArchiveV3Reconstruction
import com.lmarchery.core.scoring.archive.v3.convertArchiveV2ToV3
import com.lmarchery.core.scoring.archive.v4.convertArchiveV3ToV4
import com.lmarchery.core.scoring.archive.v4.ArchiveV4Reconstruction
import com.lmarchery.core.scoring.archive.v4.reconstructArchiveV4
import com.lmarchery.core.scoring.archive.v4.snapshotArchiveV4
import com.lmarchery.core.scoring.configured.ConfiguredSession
import com.lmarchery.core.scoring.configured.ConfiguredSessionMetadata
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy.EXCLUDE_MISSES
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy.INCLUDE_MISSES
import com.lmarchery.core.scoring.grouping.calculateEndGrouping
import com.lmarchery.core.scoring.grouping.GroupingUnit
import com.lmarchery.core.scoring.grouping.SpatialSector
import com.lmarchery.core.scoring.grouping.SpatialGrid
import com.lmarchery.core.scoring.grouping.calculateSelectionGrouping
import com.lmarchery.core.scoring.mixed.EndConfigurationBinding
import com.lmarchery.core.scoring.mixed.EndScoringContext
import com.lmarchery.core.scoring.scoreArrowImpact
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.LocalDate
import java.time.Instant
import java.time.ZoneId
import java.util.UUID
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.*

class StatisticsExplorerTest {
    @TempDir lateinit var directory: Path
    private val codec = ArchiveV4JsonCodec()

    @Test fun `selection combines a whole session and single ends and keeps config and status separate`() {
        val catalog = ExplorerCatalog(open("a.json", codec.encode(recipeArchive())), null)
        val mixed = catalog.sessions.first { it.ends.size == 3 && it.entry.header.title.contains("mixte") }
        val reference = catalog.sessions.single { it.entry.header.title.contains("comparaison") }
        val picks = mapOf(mixed to ExplorerEndSelection.WholeSession,
            reference to ExplorerEndSelection.Individual(setOf(reference.ends.first().end.uuid)))
        val all = exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(), picks, INCLUDE_MISSES))
        assertEquals(4, all.byArchive.getValue(ArchiveSlot.A).size)
        assertEquals(2, all.series.size)
        val first = all.series.single { it.scope.status == EndStatus.VALIDATED }
        assertEquals(listOf(mixed, reference), first.rows.map { it.origin.session })
        assertEquals(2, first.sessionCounts.getValue(ArchiveSlot.A))
        assertEquals(setOf(ArchiveSlot.A), first.archives.keys)
        assertEquals(4, first.archives.getValue(ArchiveSlot.A).grouping.counts.retainedImpactCount)
        val provisional = all.series.single { it.scope.status == EndStatus.EDITING }
        assertNull(provisional.rows.last().grouping.normalized.center)
        val provisionalGeometry = provisional.archives.getValue(ArchiveSlot.A)
        assertEquals(2, provisionalGeometry.grouping.ends.size)
        assertEquals(1, provisionalGeometry.grouping.endMeansNormalized.center?.contributingEndCount)
        assertNull(provisionalGeometry.grouping.endMeansNormalized.dispersion)
        assertTrue(provisional.rows.all { it.origin.configuration == provisional.scope.configuration })
        val onlyClassic = exploreStatistics(catalog, ExplorerQuery(
            ExplorerFilters(configuration = first.scope.configuration, status = EndStatus.VALIDATED), picks, INCLUDE_MISSES))
        assertEquals(first.rows, onlyClassic.series.single().rows)
    }

    @Test fun `pooled diameter spans ends while means and direction keep their own denominators`() {
        val configuration = syntheticV4().sessions.first().initialConfiguration.copy(
            arrowCountMode = ArrowCountMode.FREE, arrowCountPerEnd = null,
        )
        val time = Instant.parse("2026-10-27T10:00:00Z")
        fun id(value: Long) = UUID(0x4000, Long.MIN_VALUE + value).toString()
        var session = ConfiguredSession.create(id(1), ConfiguredSessionMetadata(
            SessionDateTime.fromInstant(time, ZoneId.of("UTC")), "Synthétique D2f"), configuration, time).start(time)
        val positions = listOf(listOf(-.75f, -.25f), listOf(.25f, .5f, .75f))
        positions.forEachIndexed { endIndex, values ->
            val endId = id(100L + endIndex)
            val start = time.plusSeconds(endIndex * 10L)
            session = session.createNextEnd(endId, start)
            values.forEachIndexed { index, x ->
                session = session.withImpact(endId, scoreArrowImpact(id(1000L + endIndex * 100 + index), index + 1,
                    configuration.targetType, NormalizedPoint(x, 0f), configuration.scoringMode, createdAt = start))
            }
            session = session.validateEnd(endId, start.plusSeconds(1))
        }
        session = session.createNextEnd(id(200), time.plusSeconds(40))
        val snapshot = snapshotArchiveV4(listOf(TargetProfileSnapshot(configuration.targetType, configuration.regulatoryEdition)),
            listOf(session), emptyList(), emptyList())
        val bytes = codec.encode(assertIs<ArchiveV4Reconstruction.Accepted>(reconstructArchiveV4(snapshot)).archive)
        val file = open("global.json", bytes)
        val catalog = ExplorerCatalog(file, null)
        val selection = mapOf(catalog.sessions.single() to ExplorerEndSelection.WholeSession)
        val result = exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(), selection, INCLUDE_MISSES))
        val validated = result.series.single { it.scope.status == EndStatus.VALIDATED }
        val geometry = validated.archives.getValue(ArchiveSlot.A).grouping
        assertEquals(5, geometry.counts.retainedImpactCount)
        assertEquals(2, geometry.ends.size)
        assertEquals(30.0, geometry.pooledMeasurementsIn(GroupingUnit.CENTIMETERS).dispersion?.diameter)
        val mean = assertNotNull(geometry.endMeansIn(GroupingUnit.CENTIMETERS).dispersion)
        assertEquals(10.0, mean.meanDiameter)
        assertEquals(2, mean.contributingEndCount)
        val spatial = result.spatialGrids(8).getValue(validated.scope).getValue(ArchiveSlot.A)
        assertEquals(2, spatial.x.negative.count)
        assertEquals(60.0, spatial.x.positive.percentageOfRetained)
        assertEquals(5, spatial.y.onAxis.count)
        assertEquals(3, spatial.sector(SpatialSector.DEGREES_0_TO_45).count)
        assertEquals(1, spatial.cell(1, 4).frequency.count)
        assertEquals(0, spatial.outsideFace.count)
        val empty = result.series.single { it.scope.status == EndStatus.EDITING }
        assertNull(empty.archives.getValue(ArchiveSlot.A).grouping.pooledNormalized.center)
        assertNull(result.spatialGrids(32).getValue(empty.scope).getValue(ArchiveSlot.A).insideFace.percentageOfRetained)
        assertContentEquals(bytes, Files.readAllBytes(file.path))
    }

    @Test fun `inclusive civil dates filter each archive with open bounds`() {
        val data = recipeArchive()
        val catalog = ExplorerCatalog(open("a.json", codec.encode(data)), open("b.json", codec.encode(crossArchive(data))))
        val date = LocalDate.of(2026, 10, 27)
        val picks = catalog.sessions.associateWith { ExplorerEndSelection.WholeSession }
        for (period in listOf(ExplorerPeriod(date, date), ExplorerPeriod(start = date))) {
            val result = exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(period), picks, INCLUDE_MISSES))
            assertEquals(setOf(ArchiveSlot.B), result.byArchive.keys)
            assertEquals(date, result.series.single().rows.single().origin.session.date)
        }
        val result = exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(ExplorerPeriod(end = date.minusDays(1))), picks, INCLUDE_MISSES))
        assertTrue(result.byArchive.getValue(ArchiveSlot.A).isNotEmpty())
        assertTrue(result.byArchive.values.flatten().all { it.origin.session.date < date })
        assertFailsWith<IllegalArgumentException> { ExplorerPeriod(date, date.minusDays(1)) }
    }

    @Test fun `M filtering only affects grouping and V4 cancellation and decisions survive`() {
        val catalog = ExplorerCatalog(open("sample.json", codec.encode(recipeArchive())), null)
        val session = catalog.sessions.first { it.entry.header.title.contains("mixte") }
        fun analyze(policy: com.lmarchery.core.scoring.grouping.GroupingMissPolicy) =
            exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(), mapOf(session to ExplorerEndSelection.WholeSession), policy))
                .byArchive.getValue(ArchiveSlot.A).associateBy { it.origin.end.index }
        val included = analyze(INCLUDE_MISSES)
        val filtered = analyze(EXCLUDE_MISSES)
        val first = filtered.getValue(1)
        assertEquals(calculateEndGrouping(first.origin.scoringContext(), EXCLUDE_MISSES), first.grouping)
        assertEquals(3, included.getValue(1).grouping.impactCount)
        assertEquals(2, first.grouping.impactCount)
        assertEquals(1, first.grouping.excludedMissCount)
        assertEquals(included.getValue(1).score, first.score)
        assertEquals(19, first.score.score.toInt())
        assertEquals(30, first.score.recordedArrowMaximum.toInt())
        assertEquals(9, first.origin.end.impacts[1].scoreFinal)
        val second = filtered.getValue(2)
        assertEquals(1, second.origin.end.cancellations.size)
        assertEquals(1, second.grouping.impactCount)
        assertNull(second.grouping.normalized.dispersion)
        val analysis = exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(),
            mapOf(session to ExplorerEndSelection.WholeSession), EXCLUDE_MISSES))
        val grids = analysis.spatialGrids(32)
        val validated = analysis.series.first { it.scope.status == EndStatus.VALIDATED }
        assertEquals(0, grids.getValue(validated.scope).getValue(ArchiveSlot.A).outsideFace.count)
        assertEquals(listOf(0f, .25f), validated.archives.getValue(ArchiveSlot.A).points.map { it.x })
        val classicZones = validated.archives.getValue(ArchiveSlot.A).zoneDistribution
        assertEquals(1, classicZones.counts.excludedMissCount)
        assertEquals(1, classicZones.xRing?.frequency?.count)
        assertEquals(listOf(10, 8), classicZones.zones.filter { it.frequency.count > 0 }.map { it.zone.score })
        assertEquals(0, classicZones.outsideFace.count)
        val provisional = analysis.series.first { it.scope.status == EndStatus.EDITING }
        assertEquals(1, grids.getValue(provisional.scope).getValue(ArchiveSlot.A).counts.cancelledImpactCount)
        assertEquals(1, provisional.archives.getValue(ArchiveSlot.A).points.size)
        val compoundZones = provisional.archives.getValue(ArchiveSlot.A).zoneDistribution
        assertEquals(1, compoundZones.counts.cancelledImpactCount)
        assertEquals(.05f, compoundZones.zones.first().zone.outerRadiusNormalized)
        assertEquals(9, compoundZones.zones.single { it.frequency.count == 1 }.zone.score)
        assertNull(compoundZones.xRing)
    }

    @Test fun `shared end UUIDs with same or divergent content retain both separate provenances`() {
        val data = recipeArchive()
        val bytes = codec.encode(data)
        val a = open("a.json", bytes)
        for ((i, bBytes) in listOf(bytes, codec.encode(crossArchive(data))).withIndex()) {
            val b = open("b$i.json", bBytes)
            val catalog = ExplorerCatalog(a, b)
            val pairs = catalog.sessions.filter { it.entry.header.uuid == a.entries.first().header.uuid }
            val ids = setOf(pairs.first().ends.first().end.uuid)
            val picks = pairs.associateWith { ExplorerEndSelection.Individual(ids) }
            val analysis = exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(), picks, INCLUDE_MISSES))
            val evidence = assertNotNull(analysis.overlap)
            val kind = if (i == 0) ExplorerEndOverlap.IDENTICAL else ExplorerEndOverlap.DIVERGENT
            assertEquals(1, evidence.count(kind))
            assertEquals(1, evidence.sharedSessionIds)
            assertEquals(0, evidence.sharedImpactsOutsideMatchingEnds)
            val series = analysis.series.single()
            assertSame(a, series.byArchive.getValue(ArchiveSlot.A).single().origin.session.archive)
            assertSame(b, series.byArchive.getValue(ArchiveSlot.B).single().origin.session.archive)
            val spatial = analysis.spatialGrids(16).getValue(series.scope)
            assertEquals(3, series.archives.getValue(ArchiveSlot.A).points.size)
            assertEquals(if (i == 0) 3 else 2, series.archives.getValue(ArchiveSlot.B).points.size)
            assertEquals(1, spatial.getValue(ArchiveSlot.A).outsideFace.count)
            assertEquals(if (i == 0) 1 else 0, spatial.getValue(ArchiveSlot.B).outsideFace.count)
            val aZones = series.archives.getValue(ArchiveSlot.A).zoneDistribution
            val bZones = series.archives.getValue(ArchiveSlot.B).zoneDistribution
            assertEquals(100.0 / 3, aZones.zones.first().frequency.percentageOfRetained)
            assertEquals(if (i == 0) 100.0 / 3 else 50.0, bZones.zones.first().frequency.percentageOfRetained)
            assertEquals(spatial.getValue(ArchiveSlot.A).outsideImpacts, aZones.outsideImpacts)
            assertEquals(spatial.getValue(ArchiveSlot.B).outsideImpacts, bZones.outsideImpacts)
            assertEquals(1, series.zoneBarMaximum)
            val aField = HeatmapField(spatial.getValue(ArchiveSlot.A), HeatmapMetric.PERCENT)
            val bField = HeatmapField(spatial.getValue(ArchiveSlot.B), HeatmapMetric.PERCENT)
            assertEquals(100.0 / 3, aField.maximum)
            assertEquals(if (i == 0) 100.0 / 3 else 50.0, bField.maximum)
            assertContentEquals(bytes, Files.readAllBytes(a.path))
            assertContentEquals(bBytes, Files.readAllBytes(b.path))
        }
    }

    @Test fun `archives V1 to V4 are analyzable and cross-version matches stay indeterminate`() {
        val v2 = syntheticV2()
        val v2Archive = assertIs<ArchiveDocumentRead.V2>(ArchiveDocumentDecoder().decode(v2)).archive
        val v3 = assertIs<ArchiveV3Reconstruction.Accepted>(convertArchiveV2ToV3(v2Archive)).archive
        val bytes = listOf(golden("v1-rich-golden.json"), v2, ArchiveV3JsonCodec().encode(v3),
            codec.encode(convertArchiveV3ToV4(v3)))
        val archives = bytes.mapIndexed { index, data -> open("v${index + 1}.json", data) }
        fun sha256(path: Path) = MessageDigest.getInstance("SHA-256").digest(Files.readAllBytes(path))
        val before = archives.map { sha256(it.path) }
        for ((a, b) in archives.zipWithNext()) {
            val catalog = ExplorerCatalog(a, b)
            val query = ExplorerQuery(ExplorerFilters(), catalog.sessions.associateWith { ExplorerEndSelection.WholeSession }, INCLUDE_MISSES)
            val analysis = exploreStatistics(catalog, query)
            assertEquals(2, analysis.byArchive.size)
            assertTrue(assertNotNull(analysis.overlap).count(ExplorerEndOverlap.INDETERMINATE) > 0)
            assertTrue(analysis.series.all { series -> series.rows.all {
                it.origin.configuration == series.scope.configuration && it.origin.end.status == series.scope.status
            } })
            val grids = analysis.spatialGrids(8)
            for (series in analysis.series) series.archives.forEach { (slot, report) ->
                val grid = grids.getValue(series.scope).getValue(slot)
                assertEquals(report.grouping.counts, grid.counts)
                assertEquals(grid.counts, report.zoneDistribution.counts)
                assertEquals(grid.outsideImpacts, report.zoneDistribution.outsideImpacts)
                assertEquals(grid.insideFace.count, report.zoneDistribution.zones.sumOf { it.frequency.count })
            }
        }
        archives.zip(bytes).forEach { (file, expected) -> assertContentEquals(expected, Files.readAllBytes(file.path)) }
        archives.zip(before).forEach { (file, expected) -> assertContentEquals(expected, sha256(file.path)) }
    }

    @Test fun `common recorded impacts with a different end UUID are reported as unresolved overlap`() {
        val data = recipeArchive()
        val bytes = codec.encode(data)
        val first = data.sessions.first()
        val firstEnd = first.ends.first().uuid
        val moved = bytes.decodeToString().replace(firstEnd, "f0000000-0000-4000-8000-000000000000").encodeToByteArray()
        val catalog = ExplorerCatalog(open("original.json", bytes), open("other-end.json", moved))
        val picks = catalog.sessions.filter { it.entry.header.uuid == first.uuid }
            .associateWith { ExplorerEndSelection.Individual(setOf(it.ends.first().end.uuid)) }
        val result = exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(), picks, EXCLUDE_MISSES))
        val overlap = assertNotNull(result.overlap)
        assertEquals(1, overlap.sharedSessionIds)
        assertEquals(3, overlap.sharedImpactsOutsideMatchingEnds)
        assertTrue(overlap.byEnd.isEmpty())
        assertEquals(2, result.series.single().byArchive.size)
        val empty = exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(), emptyMap(), INCLUDE_MISSES))
        assertTrue(empty.series.isEmpty())
        assertNull(empty.overlap)
    }

    @Test fun `date controls reject invalid or inverted bounds and keep empty bounds open`() {
        assertEquals(ExplorerPeriod(), parseExplorerPeriod("", "  ").getOrThrow())
        assertEquals(ExplorerPeriod(end = LocalDate.of(2026, 10, 27)), parseExplorerPeriod("", "2026-10-27").getOrThrow())
        assertTrue(parseExplorerPeriod("2026-02-30", "").isFailure)
        assertTrue(parseExplorerPeriod("2026-10-29", "2026-10-27").isFailure)
        assertTrue(parseExplorerPeriod("27/10/2026", "").isFailure)
    }

    @Test fun `large selection produces a complete 64 by 64 presentation grid`() {
        val configuration = syntheticV4().sessions.first().initialConfiguration.copy(
            arrowCountMode = ArrowCountMode.FREE, arrowCountPerEnd = null,
        )
        val time = Instant.parse("2026-10-27T10:00:00Z")
        val perEnd = 4096
        val endCount = 8
        val count = endCount * perEnd
        val contexts = List(endCount) { endIndex ->
            val endId = UUID(0x4000, Long.MIN_VALUE + endIndex).toString()
            val impacts = List(perEnd) { index ->
                val i = endIndex * perEnd + index
                val angle = i * 2 * PI / count
                val point = NormalizedPoint((.75 * cos(angle)).toFloat(), (.75 * sin(angle)).toFloat())
                scoreArrowImpact(UUID(0x4000, Long.MIN_VALUE + 100 + i).toString(), index + 1,
                    configuration.targetType, point, configuration.scoringMode, createdAt = time)
            }
            val end = End(endId, endIndex + 1, EndStatus.EDITING, impacts, createdAt = time, updatedAt = time)
            EndScoringContext(end, EndConfigurationBinding(endId, configuration))
        }
        val geometry = ExplorerArchiveGeometry(contexts, calculateSelectionGrouping(contexts))
        val spatial = geometry.spatial(SpatialGrid(64, 64))
        val zones = geometry.zoneDistribution
        assertEquals(count, zones.zones.sumOf { it.frequency.count })
        assertEquals(spatial.insideFace, zones.insideFace)
        assertSame(zones, geometry.zoneDistribution)
        val field = HeatmapField(spatial, HeatmapMetric.COUNT)
        assertEquals(count, geometry.points.size)
        assertEquals(count.toDouble(), (0 until 64).sumOf { row -> (0 until 64).sumOf { column -> field.value(column, row) } })
        assertEquals(1.5, assertNotNull(geometry.grouping.pooledNormalized.dispersion).diameter, 1e-7)
    }

    @Test fun `zone presentation follows exact custom profile boundaries even where archived scoring rounds`() {
        val configuration = recipeArchive().sessions.single { it.ends.size == 72 }.initialConfiguration
        val time = Instant.parse("2026-10-27T10:00:00Z")
        fun id(value: Long) = UUID(0x4000, Long.MIN_VALUE + value).toString()
        val endId = id(2)
        var session = ConfiguredSession.create(id(1), ConfiguredSessionMetadata(
            SessionDateTime.fromInstant(time, ZoneId.of("UTC")), "Frontières synthétiques D2g"), configuration, time)
            .start(time).createNextEnd(endId, time)
        val points = listOf(NormalizedPoint(.6f, 0f), NormalizedPoint(.6f, Float.MIN_VALUE),
            NormalizedPoint(1f, 0f), NormalizedPoint(1f, Float.MIN_VALUE))
        points.forEachIndexed { index, point ->
            session = session.withImpact(endId, scoreArrowImpact(id(10L + index), index + 1,
                configuration.targetType, point, configuration.scoringMode, createdAt = time))
        }
        session = session.validateEnd(endId, time).createNextEnd(id(3), time.plusSeconds(1))
        val archive = assertIs<ArchiveV4Reconstruction.Accepted>(reconstructArchiveV4(snapshotArchiveV4(
            listOf(TargetProfileSnapshot(configuration.targetType, configuration.regulatoryEdition)),
            listOf(session), emptyList(), emptyList()))).archive
        val catalog = ExplorerCatalog(open("limites.json", codec.encode(archive)), null)
        val result = exploreStatistics(catalog, ExplorerQuery(ExplorerFilters(),
            mapOf(catalog.sessions.single() to ExplorerEndSelection.WholeSession), INCLUDE_MISSES))

        val validated = result.series.single { it.scope.status == EndStatus.VALIDATED }
        val geometry = validated.archives.getValue(ArchiveSlot.A)
        val report = geometry.zoneDistribution
        assertEquals(listOf(42, 3), report.zones.map { it.zone.score })
        assertEquals(listOf(1, 2), report.zones.map { it.frequency.count })
        assertEquals(listOf(42, 42, 3, 3), validated.rows.single().origin.end.impacts.map { it.scoreFinal })
        assertEquals(points.last(), report.outsideImpacts.single().point)
        assertEquals(25.0, report.outsideFace.percentageOfRetained)
        assertNull(report.xRing)
        assertEquals(geometry.spatial(SpatialGrid(16, 16)).outsideImpacts, report.outsideImpacts)

        val empty = result.series.single { it.scope.status == EndStatus.EDITING }
        assertEquals(0, empty.zoneBarMaximum)
        val emptyReport = empty.archives.getValue(ArchiveSlot.A).zoneDistribution
        assertEquals(listOf(0, 0), emptyReport.zones.map { it.frequency.count })
        assertNull(emptyReport.zones.first().frequency.percentageOfRetained)
    }

    private fun open(name: String, data: ByteArray): OpenedArchive {
        val path = Files.write(directory.resolve(name), data)
        return assertIs<OpenArchiveResult.Opened>(ArchiveReader().open(path)).archive
    }
}

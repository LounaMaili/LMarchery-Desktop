package com.lmarchery.desktop

import com.lmarchery.core.export.ArchiveDocumentDecoder
import com.lmarchery.core.export.ArchiveDocumentRead
import com.lmarchery.core.export.ArchiveV3JsonCodec
import com.lmarchery.core.export.ArchiveV4JsonCodec
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.scoring.archive.v3.ArchiveV3Reconstruction
import com.lmarchery.core.scoring.archive.v3.convertArchiveV2ToV3
import com.lmarchery.core.scoring.archive.v4.convertArchiveV3ToV4
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy.EXCLUDE_MISSES
import com.lmarchery.core.scoring.grouping.GroupingMissPolicy.INCLUDE_MISSES
import com.lmarchery.core.scoring.grouping.calculateEndGrouping
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.security.MessageDigest
import java.time.LocalDate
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
        val provisional = all.series.single { it.scope.status == EndStatus.EDITING }
        assertNull(provisional.rows.last().grouping.normalized.center)
        assertTrue(provisional.rows.all { it.origin.configuration == provisional.scope.configuration })
        val onlyClassic = exploreStatistics(catalog, ExplorerQuery(
            ExplorerFilters(configuration = first.scope.configuration, status = EndStatus.VALIDATED), picks, INCLUDE_MISSES))
        assertEquals(first.rows, onlyClassic.series.single().rows)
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

    private fun open(name: String, data: ByteArray): OpenedArchive {
        val path = Files.write(directory.resolve(name), data)
        return assertIs<OpenArchiveResult.Opened>(ArchiveReader().open(path)).archive
    }
}

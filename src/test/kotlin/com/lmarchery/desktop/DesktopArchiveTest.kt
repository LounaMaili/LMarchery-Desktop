package com.lmarchery.desktop

import com.lmarchery.core.export.ArchiveDocumentRead
import com.lmarchery.core.export.ArchiveV4JsonCodec
import com.lmarchery.core.export.JsonLimits
import com.lmarchery.core.model.session.EndStatus
import com.lmarchery.core.scoring.calculateEndScore
import com.lmarchery.core.scoring.configured.EndConfigurationOrigin
import com.lmarchery.core.scoring.configured.summarizeConfiguredSession
import com.lmarchery.core.scoring.summarizeSessionScore
import org.junit.jupiter.api.io.TempDir
import java.io.RandomAccessFile
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.test.*

class DesktopArchiveTest {
    @TempDir lateinit var folder: Path
    private val reader = ArchiveReader()

    @Test fun `V1 rich reads its original homogeneous archive and shared validated statistics`() {
        val opened = open(golden("v1-rich-golden.json"))
        assertEquals(1, opened.version)
        assertNull(opened.catalog)
        val v1 = assertIs<ArchiveDocumentRead.V1>(opened.document)
        val source = assertIs<SessionSource.Legacy>(opened.sessions.first())
        assertEquals(v1.archive.sessions.first(), source.session)
        val analysis = analyzeSession(source)
        assertEquals(summarizeSessionScore(source.session), analysis.legacy)
        assertEquals(source.session.ends.sortedBy { it.index }.map { calculateEndScore(it).toLong() },
            analysis.ends.map { it.totals.score })
        assertTrue(analysis.ends.all { it.origin == null && it.configuration.targetType == source.session.targetType })
        assertEquals(source.session.date.offset, source.header.date.offset)
    }

    @Test fun `V2 catalogs resolve existing equipment without changing source data`() {
        val opened = open(syntheticV2())
        assertEquals(2, opened.version)
        val v2 = assertIs<ArchiveDocumentRead.V2>(opened.document)
        val catalog = assertNotNull(opened.catalog)
        assertEquals(v2.archive.bows, catalog.bows)
        val bowRef = assertNotNull(opened.sessions.first().header.bowUuid)
        assertEquals("Arc de démonstration", catalog.bowName(bowRef))
        assertTrue(catalog.arrowSets.isEmpty())
        assertNull(catalog.arrowSetName(bowRef))
    }

    @Test fun `V3 golden preserves exact configurations editions and historical origins`() {
        val opened = open(golden("v3-rich-golden.json"))
        assertEquals(3, opened.version)
        val v3 = assertIs<ArchiveDocumentRead.V3>(opened.document)
        val source = assertIs<SessionSource.Configured>(opened.sessions.first())
        val analysis = analyzeSession(source)
        assertEquals(v3.archive.sessions.first(), source.session)
        assertEquals(listOf(18, 18, 70, 70, 18, 70), analysis.ends.map { it.configuration.distanceM })
        assertEquals(listOf(3, 3, 6, 6, null, 5), analysis.ends.map { it.configuration.arrowCountPerEnd })
        assertTrue(analysis.ends.map { it.configuration }.distinct().size > 1)
        assertTrue(analysis.ends.any { it.configuration.regulatoryEdition == "2026-01-27" })
        assertTrue(analysis.ends.any { it.end.impacts.isEmpty() && it.end.status == EndStatus.VALIDATED })
        assertTrue(analysis.ends[1].origin is EndConfigurationOrigin.Inherited)
        assertEquals(summarizeConfiguredSession(source.session), analysis.summary)
    }

    @Test fun `V4 excludes cancellation and uses final judgment without adding an X point`() {
        val expected = syntheticV4()
        val opened = open(ArchiveV4JsonCodec().encode(expected))
        assertEquals(4, opened.version)
        assertEquals(expected, assertIs<ArchiveDocumentRead.V4>(opened.document).archive)
        val source = assertIs<SessionSource.Configured>(opened.sessions.first())
        val analysis = analyzeSession(source)
        val totals = analysis.summary.totals
        assertTrue(analysis.heterogeneous)
        assertEquals(summarizeConfiguredSession(source.session), analysis.summary)
        assertEquals(19L, totals.validated.score)
        assertEquals(9L, totals.provisional.score)
        assertEquals(28L, totals.recorded.score)
        assertEquals(3L, totals.validated.impactCount)
        assertEquals(1L, totals.provisional.impactCount)
        assertEquals(30L, totals.validated.recordedCapacityMaximum)
        assertEquals(120L, totals.provisional.recordedCapacityMaximum)
        assertEquals(10L, totals.provisional.recordedArrowMaximum)
        assertEquals(1L, totals.validated.xCount)
        assertEquals(1L, totals.validated.missCount)
        assertEquals(1L, totals.validated.nineCount)
        assertEquals(1, analysis.validatedTens)
        val corrected = analysis.ends.first().end.impacts[1]
        assertEquals(8, corrected.scoreCalculated)
        assertEquals(9, corrected.scoreFinal)
        assertEquals("Cordon observé", corrected.finalScoreDecision.provenance.reason)
        assertEquals(1, corrected.repositions.size)
        val cancelled = analysis.ends[1].end.cancellations.single()
        assertEquals("Saisie en double", cancelled.comment)
        assertFalse(analysis.ends[1].end.isImpactActive(cancelled.impactUuid))
        assertEquals(2, analysis.summary.groups.size)
        assertEquals(2L, analysis.summary.groups.last().totals.provisional.endCount)
        assertNotNull(source.header.arrowSetUuid)
        assertNull(assertNotNull(opened.catalog).arrowSetName(source.header.arrowSetUuid))
    }

    @Test fun `large historical scores use the shared checked Long totals`() {
        val analysis = analyzeSession(open(largeHistoricalArchive()).sessions.single())
        assertNull(analysis.legacy)
        assertEquals(4_294_967_294L, analysis.summary.totals.validated.score)
        assertEquals(6_442_450_941L, analysis.summary.totals.validated.recordedCapacityMaximum)
        assertEquals(4_294_967_294L, analysis.ends.single().totals.score)
        assertEquals(0, analysis.validatedTens)
        assertEquals(2L, analysis.summary.totals.validated.maxScoreCount)
    }

    @Test fun `a valid empty file and a rejected file are distinct states`() {
        assertTrue(open(golden("v1-empty-golden.json")).sessions.isEmpty())
        assertEquals("INVALID_JSON", rejected(byteArrayOf()).code)
    }

    @Test fun `truncated duplicate invalid UTF8 and unknown versions are refused`() {
        val bytes = golden("v1-empty-golden.json")
        val text = bytes.decodeToString()
        for (bad in listOf(bytes.dropLast(2).toByteArray(), byteArrayOf(0xc3.toByte(), 0x28))) {
            assertEquals("INVALID_JSON", rejected(bad).code)
        }
        val duplicate = text.replaceFirst("\"schemaVersion\":", "\"schemaVersion\": 1, \"schemaVersion\":")
        assertEquals("DUPLICATE_KEY", rejected(duplicate.encodeToByteArray()).code)
        val version = text.replaceFirst("\"schemaVersion\": 1", "\"schemaVersion\": 99")
        val unsupported = rejected(version.encodeToByteArray())
        assertEquals("UNSUPPORTED_VERSION", unsupported.code)
        assertEquals("$.schemaVersion", unsupported.path)
    }

    @Test fun `contradictory V4 cancellation is rejected with an explicit path`() {
        val valid = syntheticV4()
        val impactUuid = valid.toSnapshot().cancellations!!.single().impactUuid
        val text = ArchiveV4JsonCodec().encode(valid).decodeToString()
        val bad = text.replaceFirst("\"impactUuid\": \"" + impactUuid + "\"", "\"impactUuid\": \"not-an-identity\"")
        assertNotEquals(text, bad)
        val rejected = rejected(bad.encodeToByteArray())
        assertTrue(rejected.path?.contains("cancellations") == true)
        assertFalse(rejected.detail.isNullOrBlank())
    }

    @Test fun `reads by byte budget and refuses directories or missing paths`() {
        val file = folder.resolve("too-large.json")
        RandomAccessFile(file.toFile(), "rw").use { it.setLength(JsonLimits().maxBytes.toLong() + 1) }
        assertEquals("LIMIT", assertIs<OpenArchiveResult.Rejected>(reader.open(file)).code)
        assertEquals("FILE_TYPE", assertIs<OpenArchiveResult.Rejected>(reader.open(folder)).code)
        assertEquals("FILE_TYPE", assertIs<OpenArchiveResult.Rejected>(reader.open(folder.resolve("absent.json"))).code)
    }

    private fun open(bytes: ByteArray): OpenedArchive =
        assertIs<OpenArchiveResult.Opened>(readUnchanged(bytes)).archive

    private fun rejected(bytes: ByteArray): OpenArchiveResult.Rejected =
        assertIs<OpenArchiveResult.Rejected>(readUnchanged(bytes))

    private fun readUnchanged(bytes: ByteArray): OpenArchiveResult {
        val file = Files.createTempFile(folder, "synthetic-", ".json")
        Files.write(file, bytes)
        Files.setLastModifiedTime(file, FileTime.fromMillis(1_700_000_000_000))
        val modified = Files.getLastModifiedTime(file)
        val result = reader.open(file)
        assertContentEquals(bytes, Files.readAllBytes(file))
        assertEquals(modified, Files.getLastModifiedTime(file))
        return result
    }
}

package com.lmarchery.desktop

import com.lmarchery.core.export.ArchiveDocumentDecoder
import com.lmarchery.core.export.ArchiveDocumentRead
import com.lmarchery.core.export.ArchiveV3JsonCodec
import com.lmarchery.core.export.ArchiveV4JsonCodec
import com.lmarchery.core.model.session.EndConfigurationField
import com.lmarchery.core.scoring.archive.v3.ArchiveV3Reconstruction
import com.lmarchery.core.scoring.archive.v3.convertArchiveV2ToV3
import com.lmarchery.core.scoring.archive.v4.convertArchiveV3ToV4
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.attribute.FileTime
import kotlin.test.*

class CrossArchiveComparisonTest {
    @TempDir lateinit var directory: Path
    private val reader = ArchiveReader()
    private val codec = ArchiveV4JsonCodec()

    @Test fun `all supported archive versions can participate with their own graphs`() {
        val v2 = syntheticV2()
        val decodedV2 = assertIs<ArchiveDocumentRead.V2>(ArchiveDocumentDecoder().decode(v2)).archive
        val v3 = assertIs<ArchiveV3Reconstruction.Accepted>(convertArchiveV2ToV3(decodedV2)).archive
        val bytes = listOf(golden("v1-rich-golden.json"), v2, ArchiveV3JsonCodec().encode(v3), codec.encode(convertArchiveV3ToV4(v3)))
        val files = bytes.mapIndexed { index, input -> file("v${index + 1}.json", input) }
        val versions = files.map(::opened)
        assertEquals(listOf(1, 2, 3, 4), versions.map { it.version })
        val expected = listOf(RepeatedSessionUuid.DIFFERENT_CONTENT, RepeatedSessionUuid.DIFFERENT_REPRESENTATION,
            RepeatedSessionUuid.EQUAL_CONTENT)
        versions.zipWithNext().forEachIndexed { index, (a, b) ->
            val left = a.entries.first { it.analysis().getOrThrow().ends.isNotEmpty() }
            val right = b.entries.single { it.header.uuid == left.header.uuid }
            val selection = ArchiveComparison(left, right)
            val result = selection.analyze()
            assertEquals(expected[index], result.repeatedUuid)
            assertTrue(result.groups.isNotEmpty())
            assertSame(a, selection[ComparisonSeat.A].archive)
            assertSame(b, selection[ComparisonSeat.B].archive)
            assertEquals(a.version != 1, left.archive.catalog != null)
            assertTrue(selection.candidates(ComparisonSeat.B).contains(right))
            val matched = result.groups.first()
            assertEquals(matched.left.group.totals, matched.right.group.totals)
        }
        files.zip(bytes).forEach { (path, input) -> assertContentEquals(input, Files.readAllBytes(path)) }
    }

    @Test fun `partially common V4 archives keep conflicting UUIDs and cancellation evidence scoped to origin`() {
        val original = recipeArchive()
        val leftBytes = codec.encode(original)
        val rightBytes = codec.encode(crossArchive(original))
        val leftFile = file("a.json", leftBytes)
        val rightFile = file("b.json", rightBytes)
        val a = opened(leftFile)
        val b = opened(rightFile)
        val aSession = a.entries.first()
        val bSession = b.entries.single { it.header.uuid == aSession.header.uuid }
        val selection = ArchiveComparison(aSession, bSession)
        val result = selection.analyze()
        assertEquals(RepeatedSessionUuid.DIFFERENT_CONTENT, result.repeatedUuid)
        assertFalse(selection.sameArchive)
        val group = result.groups.single()
        val left = group.progression.single().left!!.context.end
        val right = group.progression.single().right!!.context.end
        assertEquals(left.uuid, right.uuid)
        assertSame(left, selection[ComparisonSeat.A].analysis().getOrThrow().ends.first().end)
        assertSame(right, selection[ComparisonSeat.B].analysis().getOrThrow().ends.first().end)
        assertNotSame(left, right)
        assertEquals(19L, group.left.group.totals.validated.score)
        assertEquals(30L, group.left.group.totals.validated.recordedArrowMaximum)
        assertEquals(18L, group.right.group.totals.validated.score)
        assertEquals(20L, group.right.group.totals.validated.recordedArrowMaximum)
        assertEquals(30L, group.right.group.totals.validated.recordedCapacityMaximum)
        assertEquals(8, left.impacts[1].scoreCalculated)
        assertEquals(9, left.impacts[1].scoreFinal)
        assertEquals(8, right.impacts[1].scoreFinal)
        assertEquals("Cordon observé", left.impacts[1].finalScoreDecision.provenance.reason)
        val aAnalysis = aSession.analysis().getOrThrow()
        val unmatched = aAnalysis.ends[1]
        assertEquals(listOf(unmatched.configuration), result.leftOnly)
        assertEquals(9L, unmatched.totals.score)
        assertEquals(1L, unmatched.totals.impactCount)
        assertEquals(1, unmatched.end.cancellations.size)
        assertSame(aAnalysis, aSession.analysis().getOrThrow())
        assertNotSame(aAnalysis, bSession.analysis().getOrThrow())
        val sharedB = b.entries.single { it !== bSession }
        val sharedA = a.entries.single { it.header.uuid == sharedB.header.uuid }
        assertEquals(RepeatedSessionUuid.EQUAL_CONTENT, ArchiveComparison(sharedA, sharedB).analyze().repeatedUuid)
        assertContentEquals(leftBytes, Files.readAllBytes(leftFile))
        assertContentEquals(rightBytes, Files.readAllBytes(rightFile))
    }

    @Test fun `cancellation and rejected loads preserve both snapshots and a successful change touches one slot`() {
        val aFile = file("primary.json", golden("v1-rich-golden.json"))
        val bFile = file("secondary.json", syntheticV2())
        val broken = file("broken.json", "{truncated".encodeToByteArray())
        val timestamp = FileTime.fromMillis(1_700_000_000_000L)
        Files.setLastModifiedTime(bFile, timestamp)
        val original = ArchiveWorkspace().afterOpen(ArchiveSlot.A, reader.open(aFile))
            .afterOpen(ArchiveSlot.B, reader.open(bFile, aFile))
        val a = checkNotNull(original.primary)
        val b = checkNotNull(original.secondary)
        val pair = ArchiveComparison(a.entries.first(), b.entries.first())
        val shared = pair.analyze().groups.first()
        assertSame(original, original.afterOpen(ArchiveSlot.B, null))
        for (slot in ArchiveSlot.entries) {
            val state = original.afterOpen(slot, reader.open(broken, original[slot.other]!!.path))
            assertSame(a, state.primary)
            assertSame(b, state.secondary)
            assertEquals(slot, state.failure?.slot)
            assertEquals("INVALID_JSON", state.failure?.rejection?.code)
            assertSame(state, state.afterOpen(slot, null))
            assertSame(shared.left.group, pair.analyze().groups.first().left.group)
        }
        val duplicate = assertIs<OpenArchiveResult.Rejected>(reader.open(aFile, a.path))
        assertEquals("FILE_ALREADY_OPEN", duplicate.code)
        assertSame(b, original.afterOpen(ArchiveSlot.B, duplicate).secondary)
        val v4 = file("replacement.json", codec.encode(syntheticV4()))
        val replacedB = original.afterOpen(ArchiveSlot.B, reader.open(v4, a.path))
        assertSame(a, replacedB.primary)
        assertEquals(4, replacedB.secondary?.version)
        assertNull(replacedB.failure)
        val replacedA = original.afterOpen(ArchiveSlot.A, reader.open(v4, b.path))
        assertEquals(4, replacedA.primary?.version)
        assertSame(b, replacedA.secondary)
        assertEquals(timestamp, Files.getLastModifiedTime(bFile))
    }

    @Test fun `distinct files with identical names and contents keep separate origins`() {
        val bytes = golden("v1-rich-golden.json")
        val a = opened(file("a/same.json", bytes))
        val result = reader.open(file("b/same.json", bytes), a.path)
        val b = assertIs<OpenArchiveResult.Opened>(result).archive
        assertEquals(a.filename, b.filename)
        assertNotEquals(a.path.parent, b.path.parent)
        val pair = ArchiveComparison(a.entries.first(), b.entries.first())
        assertEquals(RepeatedSessionUuid.EQUAL_CONTENT, pair.analyze().repeatedUuid)
        assertFailsWith<IllegalArgumentException> { ArchiveComparison(a.entries.first(), a.entries.first()) }
        assertNotSame(pair.left.analysis().getOrThrow(), pair.right.analysis().getOrThrow())
    }

    @Test fun `same profile UUID with different archived definition produces no compatible group`() {
        val original = codec.encode(recipeArchive()).decodeToString()
        val recolored = original.replace("#00AA68", "#AAAA11")
        assertNotEquals(original, recolored)
        val a = opened(file("original.json", original.encodeToByteArray()))
        val b = opened(file("recolored.json", recolored.encodeToByteArray()))
        val left = a.entries.single { it.header.title.contains("72 volées") }
        val right = b.entries.single { it.header.uuid == left.header.uuid }
        val result = ArchiveComparison(left, right).analyze()
        assertEquals(RepeatedSessionUuid.DIFFERENT_CONTENT, result.repeatedUuid)
        assertEquals(result.leftOnly.single().targetType.uuid, result.rightOnly.single().targetType.uuid)
        assertEquals(setOf(EndConfigurationField.TARGET_TYPE), result.differences)
        assertTrue(result.groups.isEmpty())
    }

    private fun file(name: String, bytes: ByteArray): Path = directory.resolve(name).also {
        Files.createDirectories(it.parent)
        Files.write(it, bytes)
    }

    private fun opened(path: Path) = assertIs<OpenArchiveResult.Opened>(reader.open(path)).archive
}

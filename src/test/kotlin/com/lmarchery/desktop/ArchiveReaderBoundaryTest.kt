package com.lmarchery.desktop

import com.lmarchery.core.export.JsonLimits
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.nio.file.Files
import java.nio.file.Path
import kotlin.test.*

class ArchiveReaderBoundaryTest {
    @TempDir lateinit var directory: Path
    private val reader = ArchiveReader()

    @Test fun `exact byte limit is accepted and next byte is rejected without changing the file`() {
        val data = golden("v1-empty-golden.json")
        val atLimit = ByteArray(JsonLimits().maxBytes) { ' '.code.toByte() }
        data.copyInto(atLimit)
        val file = directory.resolve("limit.json")
        Files.write(file, atLimit)
        assertIs<OpenArchiveResult.Opened>(reader.open(file))
        assertContentEquals(atLimit, Files.readAllBytes(file))
        Files.write(file, atLimit + byteArrayOf(' '.code.toByte()))
        assertEquals("LIMIT", assertIs<OpenArchiveResult.Rejected>(reader.open(file)).code)
        assertEquals(atLimit.size.toLong() + 1, Files.size(file))
    }

    @Test @EnabledOnOs(OS.LINUX)
    fun `symlinks are refused and their target is preserved`() {
        val file = directory.resolve("source.json")
        val bytes = golden("v1-rich-golden.json")
        Files.write(file, bytes)
        val link = Files.createSymbolicLink(directory.resolve("link.json"), file)
        assertEquals("FILE_TYPE", assertIs<OpenArchiveResult.Rejected>(reader.open(link)).code)
        assertContentEquals(bytes, Files.readAllBytes(file))
        assertTrue(Files.isSymbolicLink(link))
    }

    @Test fun `opened graph survives later source deletion and another rejection`() {
        val file = directory.resolve("snapshot.json")
        Files.write(file, golden("v3-rich-golden.json"))
        val archive = assertIs<OpenArchiveResult.Opened>(reader.open(file)).archive
        val before = archive.sessions.map(::analyzeSession)
        Files.delete(file)
        assertIs<OpenArchiveResult.Rejected>(reader.open(file))
        assertEquals(before, archive.sessions.map(::analyzeSession))
    }

    @Test fun `legacy and configured adapters retain coordinate float bits and source decisions`() {
        for (name in listOf("v1-rich-golden.json", "v3-rich-golden.json")) {
            val file = directory.resolve(name)
            Files.write(file, golden(name))
            val archive = assertIs<OpenArchiveResult.Opened>(reader.open(file)).archive
            for (source in archive.sessions) {
                val original = when (source) {
                    is SessionSource.Legacy -> source.session.ends
                    is SessionSource.Configured -> source.session.ends.map { it.end }
                }.flatMap { it.impacts }.associateBy { it.uuid }
                analyzeSession(source).ends.flatMap { it.end.impacts }.forEach {
                    val expected = original.getValue(it.uuid)
                    assertSame(expected, it)
                    assertEquals(expected.point.x.toRawBits(), it.point.x.toRawBits())
                    assertEquals(expected.point.y.toRawBits(), it.point.y.toRawBits())
                    assertEquals(expected.finalScoreDecision, it.finalScoreDecision)
                }
            }
        }
    }

    @Test fun `ordinary non JSON file is refused without alteration`() {
        val file = directory.resolve("not-json.bin")
        val bytes = byteArrayOf(0, 1, 2, 3)
        Files.write(file, bytes)
        assertEquals("INVALID_JSON", assertIs<OpenArchiveResult.Rejected>(reader.open(file)).code)
        assertContentEquals(bytes, Files.readAllBytes(file))
    }
}

package com.lmarchery.desktop

import com.lmarchery.core.export.ArchiveV4JsonCodec
import org.junit.jupiter.api.condition.EnabledOnOs
import org.junit.jupiter.api.condition.OS
import org.junit.jupiter.api.io.TempDir
import java.awt.Color
import java.awt.image.BufferedImage
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.SecureDirectoryStream
import java.nio.file.StandardOpenOption.READ
import java.time.Instant
import java.util.UUID
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import javax.imageio.ImageIO
import javax.imageio.ImageWriteParam
import javax.imageio.IIOImage
import kotlin.test.*

class PhotoStorageTest {
    @TempDir lateinit var directory: Path
    private val root get() = directory.resolve("workspace")
    private val storage get() = PhotoStorage(root)
    private val subject = PhotoEnd("a".repeat(64), 2, 4, UUID.randomUUID(), UUID.randomUUID())

    @Test fun `same archive bytes can move and reopen in all eight versions without altering either source`() {
        val documents = listOf(golden("v1-rich-golden.json"), syntheticV2(), golden("v3-rich-golden.json"),
            ArchiveV4JsonCodec().encode(recipeArchive())) + (5..8).map(::syntheticEnvironment)
        val source = photo("original.png", "png")
        val original = Files.readAllBytes(source)
        val modified = Files.getLastModifiedTime(source)
        documents.forEachIndexed { index, bytes ->
            val initial = Files.write(directory.resolve("archive-$index.json"), bytes)
            val key = subjectFrom(initial)
            assertEquals(index + 1, key.archiveVersion)
            val attachment = assertNotNull(storage.attach(key, source).association)
            assertEquals(original.sha256(), attachment.fingerprint.sha256)
            assertContentEquals(original, Files.readAllBytes(root.resolve(attachment.filename)))
            val moved = Files.move(initial, directory.resolve("moved-$index.json"))
            assertEquals(key, subjectFrom(moved))
            val reopened = PhotoStorage(root).read(subjectFrom(moved))
            assertEquals(attachment, reopened.association)
            if (secureWorkspace()) assertNotNull(reopened.image) else assertNotNull(reopened.problem)
            assertContentEquals(bytes, Files.readAllBytes(moved))
        }
        assertContentEquals(original, Files.readAllBytes(source))
        assertEquals(modified, Files.getLastModifiedTime(source))
    }

    @Test fun `divergent archive contents with the same UUIDs have independent photos`() {
        val codec = ArchiveV4JsonCodec()
        val original = recipeArchive()
        val a = subjectFrom(Files.write(directory.resolve("a.json"), codec.encode(original)))
        val b = subjectFrom(Files.write(directory.resolve("b.json"), codec.encode(crossArchive(original))))
        assertEquals(a.session, b.session)
        assertEquals(a.end, b.end)
        assertNotEquals(a.archiveHash, b.archiveHash)
        val first = storage.attach(a, photo("a.png", "png", color = Color.RED)).association!!
        assertNull(storage.read(b).association)
        val second = storage.attach(b, photo("b.jpg", "jpeg", color = Color.BLUE)).association!!
        assertNotEquals(first.fingerprint, second.fingerprint)
        assertEquals(first, storage.read(a).association)
        assertEquals(second, storage.read(b).association)
    }

    @Test fun `missing and corrupt originals keep their association and only matching bytes can restore them`() {
        val source = photo("original.jpg", "jpeg")
        val attachment = storage.attach(subject, source).association!!
        val blob = root.resolve(attachment.filename)
        Files.delete(blob)
        assertTrue(storage.read(subject).problem.orEmpty().contains("manque"))
        if (secureWorkspace()) {
            val changed = Files.readAllBytes(source).also { it[it.lastIndex] = 0 }
            Files.write(blob, changed)
            assertTrue(storage.read(subject).problem.orEmpty().contains("corrompue"))
        }
        Files.write(blob, byteArrayOf(1, 2))
        val bad = storage.read(subject)
        assertEquals(attachment, bad.association)
        assertTrue(bad.problem.orEmpty().contains("corrompue"))
        assertFailsWith<PhotoProblem> { storage.recover(attachment, photo("different.png", "png")) }
        assertEquals(attachment, storage.read(subject).association)
        assertContentEquals(byteArrayOf(1, 2), Files.readAllBytes(blob))
        val restored = storage.recover(attachment, source)
        assertEquals(attachment.id, restored.association?.id)
        assertEquals(attachment.fingerprint, restored.association?.fingerprint)
        assertNotNull(restored.image)
        assertFailsWith<PhotoProblem> { storage.remove(attachment) }
        assertEquals(PhotoRemoval(PhotoCopyRemoval.DELETED, 0), storage.remove(restored.association!!))
        assertNull(storage.read(subject).association)
        assertEquals(attachment.fingerprint.sha256, Files.readAllBytes(source).sha256())
    }

    @Test fun `a failed physical removal stays visible and can be retried after reopening`() {
        val source = photo("retire.png", "png", color = Color.RED)
        val otherSource = photo("keep.png", "png", color = Color.BLUE)
        val otherEnd = subject.copy(end = UUID.randomUUID())
        val removed = assertNotNull(storage.attach(subject, source).association)
        val kept = assertNotNull(storage.attach(otherEnd, otherSource).association)
        val removedCopy = root.resolve(removed.filename)
        val keptCopy = root.resolve(kept.filename)
        val sourceBytes = Files.readAllBytes(source)
        val otherBytes = Files.readAllBytes(otherSource)
        val foreign = Files.writeString(root.resolve("unmanaged.txt"), "keep")
        val failing = PhotoStorage(root, beforeDelete = { name ->
            if (name == removed.filename) throw IOException("simulated sharing violation")
        })

        assertEquals(PhotoRemoval(PhotoCopyRemoval.PENDING, 1), failing.remove(removed))
        val reopened = storage.read(subject)
        assertNull(reopened.association)
        assertEquals(1, reopened.pendingCleanup)
        assertContentEquals(sourceBytes, Files.readAllBytes(removedCopy))
        assertEquals(1, failing.retryCleanup())
        assertEquals(0, storage.retryCleanup())
        assertEquals(0, storage.retryCleanup())
        assertTrue(Files.notExists(removedCopy))
        assertEquals(0, storage.read(subject).pendingCleanup)
        assertEquals(kept, storage.read(otherEnd).association)
        assertContentEquals(otherBytes, Files.readAllBytes(keptCopy))
        assertContentEquals(sourceBytes, Files.readAllBytes(source))
        assertContentEquals(otherBytes, Files.readAllBytes(otherSource))
        assertEquals("keep", Files.readString(foreign))
    }

    @Test fun `removing an association with an already absent copy reports that state separately`() {
        val link = assertNotNull(storage.attach(subject, photo("source.png", "png")).association)
        Files.delete(root.resolve(link.filename))
        assertEquals(PhotoRemoval(PhotoCopyRemoval.ALREADY_ABSENT, 0), storage.remove(link))
        assertNull(storage.read(subject).association)
    }

    @Test fun `interrupted publish and cancellation preserve previous generation and recover abandoned files`() {
        val source = photo("source.png", "png")
        val active = storage.attach(subject, source).association!!
        val other = subject.copy(end = UUID.randomUUID())
        Files.write(root.resolve("staged-${UUID.randomUUID()}.tmp"), byteArrayOf(12))
        Files.write(root.resolve("media-${UUID.randomUUID()}.png"), byteArrayOf(13))
        val interrupted = PhotoStorage(root, beforeIndexPublish = { throw IOException("simulated disk full") })
        assertFailsWith<IOException> { interrupted.attach(other, source) }
        assertEquals(active, storage.read(subject).association)
        assertNull(storage.read(other).association)
        var checkpoints = 0
        assertFailsWith<CancellationException> {
            storage.attach(other, source) { if (++checkpoints == 2) throw CancellationException() }
        }
        assertNull(storage.read(other).association)
        val after = storage.attach(other, source).association!!
        assertEquals(setOf(active.filename, after.filename), photoNames())
        assertTrue(Files.list(root).use { paths -> paths.noneMatch { it.fileName.toString().startsWith("staged-") } })
    }

    @Test fun `another instance cannot publish while a write holds the workspace lock`() {
        val source = photo("source.png", "png")
        val other = subject.copy(end = UUID.randomUUID())
        var blocked = false
        val writer = PhotoStorage(root, beforeIndexPublish = {
            assertFailsWith<PhotoProblem> { storage.attach(other, source) }
            blocked = true
        })
        val link = writer.attach(subject, source).association
        assertTrue(blocked)
        assertEquals(link, storage.read(subject).association)
        assertNull(storage.read(other).association)
        assertNotNull(storage.attach(other, source).association)
    }

    @EnabledOnOs(OS.LINUX)
    @Test fun `a rejected local contender does not release the lock for another JVM`() {
        val probe = Files.writeString(directory.resolve("LockProbe.java"), """
            import java.nio.channels.FileChannel;
            import java.nio.file.Path;
            import static java.nio.file.StandardOpenOption.WRITE;

            class LockProbe {
                public static void main(String[] args) throws Exception {
                    try (var file = FileChannel.open(Path.of(args[0]), WRITE);
                         var lock = file.tryLock()) {
                        System.out.println(lock == null ? "held" : "free");
                    }
                }
            }
        """.trimIndent())
        val source = photo("source.png", "png")
        val writer = PhotoStorage(root, beforeIndexPublish = {
            assertFailsWith<PhotoProblem> { storage.read(subject) }
            val javaExecutable = Path.of(System.getProperty("java.home"), "bin", "java")
            val process = ProcessBuilder(javaExecutable.toString(), probe.toString(), root.resolve("workspace.lock").toString())
                .redirectErrorStream(true).start()
            try {
                assertTrue(process.waitFor(20, java.util.concurrent.TimeUnit.SECONDS))
                val result = process.inputStream.bufferedReader().use { it.readLines() }
                assertEquals(0, process.exitValue(), result.joinToString("\n"))
                assertEquals("held", result.last())
            } finally {
                if (process.isAlive) process.destroyForcibly()
            }
        })
        assertNotNull(writer.attach(subject, source).association)
    }

    @Test fun `quota refuses an incomplete write and reserves room for removal`() {
        val source = photo("source.png", "png")
        val limited = PhotoStorage(root, Files.size(source) + 700)
        val link = limited.attach(subject, source).association!!
        assertFailsWith<PhotoProblem> { limited.attach(subject.copy(end = UUID.randomUUID()), source) }
        assertEquals(link, limited.read(subject).association)
        assertEquals(setOf(link.filename), photoNames())
        limited.remove(link)
        assertTrue(photoNames().isEmpty())
    }

    @Test fun `unknown index version is retained and prevents writes`() {
        val source = photo("source.png", "png")
        assertNotNull(storage.attach(subject, source).association)
        val index = root.resolve("index-1.bin")
        val bytes = Files.readAllBytes(index)
        ByteBuffer.wrap(bytes).putInt(4, 77)
        Files.write(index, bytes)
        val orphan = Files.write(root.resolve("staged-${UUID.randomUUID()}.tmp"), byteArrayOf(42))
        assertFailsWith<PhotoProblem> { storage.read(subject) }
        assertFailsWith<PhotoProblem> { storage.attach(subject.copy(end = UUID.randomUUID()), source) }
        assertFailsWith<PhotoProblem> { storage.retryCleanup() }
        assertContentEquals(byteArrayOf(42), Files.readAllBytes(orphan))
        assertContentEquals(bytes, Files.readAllBytes(index))
    }

    @Test fun `JPEG and PNG produce bounded independent thumbnail and preview rasters`() {
        for (format in listOf("jpeg", "png")) {
            val original = photo("large.$format", format, width = 1700, height = 1100)
            val bytes = Files.readAllBytes(original)
            FileChannel.open(original, READ).use { input ->
                val thumbnail = decodePhoto(input, PhotoScale.THUMBNAIL)
                val preview = decodePhoto(input)
                assertEquals(1700, preview.width)
                assertEquals(1100, preview.height)
                assertTrue(thumbnail.pixels.width <= 256)
                assertTrue(preview.pixels.width in 257..1600)
            }
            assertContentEquals(bytes, Files.readAllBytes(original))
        }
        val progressive = photo("progressive.jpg", "jpeg", progressive = true)
        assertNotNull(storage.attach(subject, progressive).image)
        val largeProgressive = photo("large-progressive.jpg", "jpeg", width = 3001, height = 2000, progressive = true)
        assertFailsWith<PhotoProblem> { storage.attach(subject.copy(end = UUID.randomUUID()), largeProgressive) }
    }

    @Test fun `bad signatures truncation corrupted PNG and dimensions or input above limits are refused`() {
        val png = Files.readAllBytes(photo("original.png", "png"))
        val jpeg = Files.readAllBytes(photo("original.jpg", "jpeg"))
        val corrupt = png.copyOf().apply { this[lastIndex - 1] = (this[lastIndex - 1].toInt() xor 1).toByte() }
        val oversized = png.copyOf().apply {
            ByteBuffer.wrap(this).putInt(16, 12001)
            val crc = CRC32().also { it.update(this, 12, 17) }
            ByteBuffer.wrap(this).putInt(29, crc.value.toInt())
        }
        val samples = listOf(byteArrayOf(1, 2, 3), png.copyOf(png.size - 12), jpeg.copyOf(jpeg.size - 2), corrupt, oversized)
        samples.forEachIndexed { index, bytes ->
            assertFailsWith<PhotoProblem> { storage.attach(subject, Files.write(directory.resolve("bad-$index.png"), bytes)) }
        }
        val heavy = directory.resolve("heavy.jpg")
        FileChannel.open(heavy, java.nio.file.StandardOpenOption.CREATE_NEW, java.nio.file.StandardOpenOption.WRITE).use {
            it.position(PHOTO_FILE_LIMIT)
            it.write(ByteBuffer.wrap(byteArrayOf(0)))
        }
        assertFailsWith<PhotoProblem> { storage.attach(subject, heavy) }
        assertNull(storage.read(subject).association)
        assertTrue(photoNames().isEmpty())
    }

    @Test fun `only absolute ordinary paths and files outside the workspace can be selected`() {
        val source = photo("source.png", "png")
        Files.createDirectory(directory.resolve("sub"))
        assertFailsWith<PhotoProblem> { storage.attach(subject, directory.resolve("sub/../source.png")) }
        assertFailsWith<PhotoProblem> { storage.attach(subject, Path.of("source.png")) }
        assertFailsWith<PhotoProblem> { storage.attach(subject, directory.resolve("sub")) }
        val link = storage.attach(subject, source).association!!
        assertFailsWith<PhotoProblem> { storage.recover(link, root.resolve(link.filename)) }
    }

    @EnabledOnOs(OS.LINUX)
    @Test fun `symlinks in source and workspace are refused without touching their targets`() {
        val source = photo("source.png", "png")
        val bytes = Files.readAllBytes(source)
        val alias = Files.createSymbolicLink(directory.resolve("alias.png"), source)
        assertFailsWith<PhotoProblem> { storage.attach(subject, alias) }
        val parentAlias = Files.createSymbolicLink(directory.resolve("alias-folder"), directory)
        assertFailsWith<PhotoProblem> { storage.attach(subject, parentAlias.resolve("source.png")) }

        val link = storage.attach(subject, source).association!!
        val blob = root.resolve(link.filename)
        Files.delete(blob)
        Files.createSymbolicLink(blob, source)
        assertNull(storage.read(subject).image)
        assertNotNull(storage.read(subject).problem)
        storage.remove(link)
        assertContentEquals(bytes, Files.readAllBytes(source))
        assertFailsWith<PhotoProblem> { PhotoStorage(parentAlias.resolve("workspace")).read(subject) }
    }

    @EnabledOnOs(OS.WINDOWS)
    @Test fun `windows refuses UNC paths and junctions and requires explicit reselection`() {
        val source = photo("épreuve.png", "png")
        val unc = Path.of("\\\\localhost\\lmarchery-test\\photo.png")
        assertFailsWith<PhotoProblem> { storage.attach(subject, unc) }
        val junction = directory.resolve("junction")
        val process = ProcessBuilder("cmd", "/c", "mklink", "/J", junction.toString(), directory.toString())
            .redirectErrorStream(true).start()
        val message = process.inputStream.bufferedReader().use { it.readText() }
        assertEquals(0, process.waitFor(), message)
        try {
            assertFailsWith<PhotoProblem> { storage.attach(subject, junction.resolve(source.fileName)) }
            assertFailsWith<PhotoProblem> { PhotoStorage(junction.resolve("workspace")).read(subject) }
            val link = storage.attach(subject, source).association!!
            val reopened = storage.read(subject)
            assertEquals(link, reopened.association)
            assertNull(reopened.image)
            assertTrue(reopened.problem.orEmpty().contains("Resélectionnez"))
            assertNotNull(storage.recover(link, source).image)
            assertEquals(link.fingerprint.sha256, Files.readAllBytes(source).sha256())
        } finally {
            Files.deleteIfExists(junction)
        }
    }

    private fun photo(name: String, format: String, color: Color = Color.ORANGE, width: Int = 320, height: Int = 210,
                      progressive: Boolean = false): Path {
        val path = directory.resolve(name)
        val image = BufferedImage(width, height, BufferedImage.TYPE_INT_RGB)
        val graphics = image.createGraphics()
        try {
            graphics.color = color
            graphics.fillRect(0, 0, width, height)
            graphics.color = Color.BLACK
            graphics.drawOval(20, 20, minOf(width, height) - 40, minOf(width, height) - 40)
        } finally { graphics.dispose() }
        if (!progressive) assertTrue(ImageIO.write(image, format, path.toFile()))
        else {
            val writer = ImageIO.getImageWritersByFormatName(format).next()
            try {
                ImageIO.createImageOutputStream(path.toFile()).use {
                    writer.output = it
                    val parameters = writer.defaultWriteParam.apply { progressiveMode = ImageWriteParam.MODE_DEFAULT }
                    writer.write(null, IIOImage(image, null, null), parameters)
                }
            } finally { writer.dispose() }
        }
        return path
    }

    private fun subjectFrom(path: Path): PhotoEnd {
        val archive = assertIs<OpenArchiveResult.Opened>(ArchiveReader().open(path)).archive
        val session = archive.entries.first { it.analysis().getOrThrow().ends.isNotEmpty() }
        return archive.photoEnd(session.header.uuid, session.analysis().getOrThrow().ends.first().end.uuid)
    }

    private fun secureWorkspace() = Files.newDirectoryStream(root).use { it is SecureDirectoryStream<Path> }
    private fun photoNames() = Files.list(root).use { paths ->
        paths.map { it.fileName.toString() }.filter { it.startsWith("media-") }.toList().toSet()
    }
}

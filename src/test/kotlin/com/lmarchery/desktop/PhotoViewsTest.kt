package com.lmarchery.desktop

import java.awt.image.BufferedImage
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import javax.imageio.ImageIO
import org.junit.jupiter.api.io.TempDir
import kotlin.test.*

class PhotoViewsTest {
    @TempDir lateinit var dir: Path
    private val key = PhotoEnd("a".repeat(64), 100, 4, UUID.randomUUID(), UUID.randomUUID())
    private val store get() = PhotoStorage(dir.resolve("private"))
    private fun image() = dir.resolve("source.png").also {
        ImageIO.write(BufferedImage(80, 60, BufferedImage.TYPE_INT_RGB), "png", it.toFile())
    }

    @Test fun rolesOrderRecoveryAndRemovalAreIsolatedEvenWithIdenticalBytes() {
        val source = image()
        val a = store.attach(key, source).association!!
        val b = store.attach(key, PhotoRole.BEFORE, source).association!!
        val c = store.attach(key, PhotoRole.ADDITIONAL, source).association!!
        val d = store.attach(key, PhotoRole.ADDITIONAL, source).association!!
        assertFailsWith<PhotoProblem> { store.attach(key, PhotoRole.BEFORE, source) }
        assertFailsWith<PhotoProblem> { store.attach(key, source) }
        val other = key.copy(archiveHash = "b".repeat(64))
        val unrelated = store.attach(other, source).association!!
        assertFailsWith<PhotoProblem> { store.read(other, a.id) }
        assertEquals(listOf(a,c,b,d), store.moveView(listOf(a,b,c,d), c.id,-1))
        assertFailsWith<PhotoProblem> { store.moveView(listOf(a,b,c,d), c.id,1) }
        val recovered = store.recover(c, source).association!!
        assertEquals(c.id, recovered.id)
        assertNotEquals(c.mediaId, recovered.mediaId)
        store.remove(b)
        assertEquals(listOf(a,recovered,d), store.views(key))
        assertEquals(a, store.read(key).association)
        assertEquals(listOf(unrelated), store.views(other))
        assertContentEquals(Files.readAllBytes(source), Files.readAllBytes(dir.resolve("private").resolve(d.filename)))
    }

    @Test fun mixedIndexMigrationIsAtomicAndPreservesEveryExistingView() {
        val source = image()
        val original = Files.readAllBytes(source)
        val root = dir.resolve("private")
        val bytesV4 = com.lmarchery.core.export.ArchiveV4JsonCodec().encode(syntheticV4())
        fun photoKey(bytes: ByteArray): PhotoEnd {
            val archive = assertIs<OpenArchiveResult.Opened>(ArchiveReader().open(
                Files.write(Files.createTempFile(dir, "synthetic", ".json"), bytes))).archive
            val session = archive.entries.first()
            return archive.photoEnd(session.header.uuid, session.analysis().getOrThrow().ends.first().end.uuid)
        }
        val old = photoKey(bytesV4)
        val modern = photoKey(syntheticEnvironment(8))
        assertEquals(old.session, modern.session)
        assertEquals(old.end, modern.end)
        assertNotEquals(old.archiveHash, modern.archiveHash)
        val a = store.attach(old, source).association!!
        val b = store.attach(old, PhotoRole.BEFORE, source).association!!
        val c = store.attach(old, PhotoRole.ADDITIONAL, source).association!!
        val fit = store.saveCalibration(a, PhotoOrientation.NORMAL,
            CalibrationDraft(marks = mapOf(Landmark.CENTER to PhotoPoint(20.0,20.0))))
        val mark = PhotoAnnotation(UUID.randomUUID(), a.id, PhotoOrientation.NORMAL,
            PhotoPoint(32.0,17.0), "repère synthétique", fit.calibration!!.reference())
        val marked = store.saveAnnotations(fit, listOf(mark))
        val ordered = store.moveView(listOf(marked, b, c), c.id, -1)
        fun index() = Files.newDirectoryStream(root,"index-*.bin").use { Files.readAllBytes(it.single()) }
        fun version() = java.nio.ByteBuffer.wrap(index()).getInt(4)
        assertEquals(3, version())
        val before = index()
        val interrupted = PhotoStorage(root, beforeIndexPublish = { throw java.io.IOException("interruption de test") })
        assertFailsWith<java.io.IOException> { interrupted.attach(modern, source) }
        assertContentEquals(before, index())
        assertTrue(store.views(modern).isEmpty())
        val extra = store.attach(modern, source).association!!
        assertEquals(4, version())
        assertEquals(ordered, store.views(old))
        assertEquals(listOf(extra), store.views(modern))
        store.remove(extra)
        assertEquals(3, version())
        assertEquals(ordered, store.views(old))
        for (view in ordered) assertContentEquals(original, Files.readAllBytes(root.resolve(view.filename)))
        assertContentEquals(original, Files.readAllBytes(source))
    }

    @Test fun changingCalibrationOrDeletingAnotherViewPreservesPhotoMarksAndRevision() {
        val source = image()
        val original = store.attach(key, source).association!!
        val other = store.attach(key, PhotoRole.ADDITIONAL, source).association!!
        val draft = CalibrationDraft(marks = mapOf(Landmark.CENTER to PhotoPoint(40.0,30.0)))
        val a = store.saveCalibration(original, PhotoOrientation.NORMAL, draft)
        val b = store.saveCalibration(other, PhotoOrientation.NORMAL, draft)
        assertNotEquals(a.calibration!!.id, b.calibration!!.id)
        val mark = PhotoAnnotation(UUID.randomUUID(), a.id, PhotoOrientation.NORMAL, PhotoPoint(22.5, 12.0),
            "repère", a.calibration.reference())
        val marked = store.saveAnnotations(a,listOf(mark))
        val moved = mark.copy(point = PhotoPoint(31.5,18.25))
        assertFailsWith<PhotoProblem> { store.saveAnnotations(a,listOf(moved)) }
        assertFailsWith<PhotoProblem> { store.saveAnnotations(b,listOf(mark)) }
        assertFailsWith<PhotoProblem> { store.saveAnnotations(marked,listOf(mark,mark)) }
        assertFailsWith<PhotoProblem> { store.saveAnnotations(marked,listOf(mark.copy(point = PhotoPoint(Double.NaN,0.0)))) }
        assertFailsWith<java.util.concurrent.CancellationException> {
            store.saveAnnotations(marked,listOf(moved)) { throw java.util.concurrent.CancellationException() }
        }
        assertEquals(marked, store.read(key).association)
        assertFailsWith<PhotoProblem> { store.saveAnnotations(marked, listOf(moved.copy(reference = null))) }
        val edited = store.saveAnnotations(marked, listOf(moved))
        val revised = store.saveCalibration(edited, PhotoOrientation.NORMAL, draft)
        assertNotEquals(moved.reference, revised.calibration!!.reference())
        val cleared = store.saveCalibration(revised, PhotoOrientation.NORMAL, null)
        val replaced = store.saveCalibration(cleared, PhotoOrientation.NORMAL, draft)
        assertEquals(moved.reference!!.revision, replaced.calibration!!.revision)
        assertNotEquals(moved.reference, replaced.calibration.reference())
        store.remove(b)
        assertEquals(listOf(moved), store.read(key).association!!.annotations)
        assertTrue(store.saveAnnotations(replaced,emptyList()).annotations.isEmpty())
    }
}

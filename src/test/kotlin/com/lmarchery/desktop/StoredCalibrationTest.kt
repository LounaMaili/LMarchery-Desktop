package com.lmarchery.desktop

import java.awt.image.BufferedImage
import java.io.DataOutputStream
import java.io.IOException
import java.nio.file.Files
import java.nio.file.Path
import java.time.Instant
import java.util.UUID
import javax.imageio.ImageIO
import org.junit.jupiter.api.io.TempDir
import kotlin.test.*

class StoredCalibrationTest {
    @TempDir lateinit var dir: Path
    private val root get() = dir.resolve("workspace")
    private val key = PhotoEnd("a".repeat(64), 321, 4, UUID.randomUUID(), UUID.randomUUID())
    private val frontal = CalibrationDraft(marks = mapOf(Landmark.CENTER to PhotoPoint(30.0,30.0),
        Landmark.RIGHT to PhotoPoint(41.0,30.0), Landmark.TOP to PhotoPoint(30.0,19.0), Landmark.LEFT to PhotoPoint(19.0,30.0)))

    private fun image(name: String, width: Int = 64): Path = dir.resolve(name).also {
        ImageIO.write(BufferedImage(width, 64, BufferedImage.TYPE_INT_RGB), "png", it.toFile())
    }

    @Test fun migrationFromIndependentV1FixtureIsAtomicAndPreservesAssociationsAndBytes() = migrate(1)
    @Test fun migrationFromCalibratedV2IsAtomicAndPreservesOtherCalibrations() = migrate(2)

    private fun migrate(version: Int) {
        val original = image("original.png")
        val bytes = Files.readAllBytes(original)
        val store = PhotoStorage(root)
        store.read(key) // Creates the private directory and lock with the platform permissions.
        val workspace = UUID.randomUUID()
        val entries = listOf(key, key.copy(archiveHash = "b".repeat(64))).map { subject ->
            PhotoAssociation(UUID.randomUUID(), subject, UUID.randomUUID(), PhotoFingerprint(bytes.sha256(), bytes.size.toLong()),
                PhotoFormat.PNG, 64, 64, Instant.EPOCH).let { photo ->
                    if (version == 1) photo else photo.copy(calibration = StoredCalibration(UUID.randomUUID(), 3, photo.id,
                        photo.fingerprint.sha256, PhotoOrientation.NORMAL, frontal, CalibrationQuality.CHECKED))
                }.also { Files.write(root.resolve(it.filename), bytes) }
        }
        val old = root.resolve("index-7.bin")
        DataOutputStream(Files.newOutputStream(old)).use { out ->
            fun uuid(id: UUID) { out.writeLong(id.mostSignificantBits); out.writeLong(id.leastSignificantBits) }
            out.writeInt(0x4c4d5033)
            out.writeInt(version)
            uuid(workspace)
            out.writeLong(7)
            out.writeInt(entries.size)
            for (e in entries) {
                uuid(e.id)
                out.writeUTF(e.subject.archiveHash)
                out.writeInt(321)
                out.writeInt(4)
                uuid(e.subject.session)
                uuid(e.subject.end)
                uuid(e.mediaId)
                out.writeUTF(bytes.sha256())
                out.writeLong(bytes.size.toLong())
                out.writeUTF("PNG")
                out.writeInt(64)
                out.writeInt(64)
                out.writeUTF(Instant.EPOCH.toString())
                out.writeUTF("AFTER")
                if (version == 2) out.calibration(e.calibration)
            }
        }
        val oldBytes = Files.readAllBytes(old)
        assertEquals(entries.first(), store.read(key).association)
        val interrupted = PhotoStorage(root, beforeIndexPublish = {
            assertContentEquals(oldBytes, Files.readAllBytes(old))
            throw IOException("interruption")
        })
        assertFailsWith<IOException> { interrupted.saveCalibration(entries.first(), PhotoOrientation.NORMAL, frontal) }
        assertContentEquals(oldBytes, Files.readAllBytes(old))
        assertFalse(Files.exists(root.resolve("index-8.bin")))
        val saved = store.saveCalibration(entries.first(), PhotoOrientation.NORMAL, frontal)
        assertEquals(CalibrationQuality.CHECKED, saved.calibration!!.quality)
        assertEquals(if (version == 1) 1L else 4L, saved.calibration.revision)
        assertEquals(saved, PhotoStorage(root).read(key).association)
        assertEquals(entries.last(), store.read(entries.last().subject).association)
        assertContentEquals(bytes, Files.readAllBytes(original))
        for (e in entries) assertContentEquals(bytes, Files.readAllBytes(root.resolve(e.filename)))
        assertFailsWith<PhotoProblem> { store.saveCalibration(entries.first(), PhotoOrientation.NORMAL, null) }
        assertFailsWith<PhotoProblem> { store.saveCalibration(saved, PhotoOrientation.NORMAL,
            frontal.copy(marks = frontal.marks + (Landmark.RIGHT to frontal.marks.getValue(Landmark.CENTER)))) }
        assertEquals(saved, store.read(key).association)
        val corrected = store.saveCalibration(saved, PhotoOrientation.NORMAL, frontal.rotate())
        assertEquals(saved.calibration.revision + 1, corrected.calibration!!.revision)
        assertEquals(saved.calibration.id, corrected.calibration.id)
        assertEquals(CalibrationQuality.UNCERTAIN, corrected.calibration.quality)
        val recovered = store.recover(corrected, original).association!!
        assertEquals(corrected.calibration, recovered.calibration)
        val removed = store.saveCalibration(recovered, PhotoOrientation.NORMAL, null)
        assertEquals(removed, store.read(key).association)
        assertNull(removed.calibration)
        assertContentEquals(bytes, Files.readAllBytes(root.resolve(removed.filename)))
    }

    @Test fun regionReadsRequireAuthorizedIdenticalBytesAndKeepWindowsFallback() {
        val path = image("selected.png")
        val store = PhotoStorage(root)
        val photo = store.attach(key, path).association!!
        val region = PixelRegion(0, 0, 12, 22)
        val automatic = store.calibrationSource(photo, PhotoOrientation.NORMAL)
        val secure = Files.newDirectoryStream(root).use { it is java.nio.file.SecureDirectoryStream<*> }
        assertEquals(secure, automatic != null)
        automatic?.use { assertEquals(13, it.region(region).pixels.width) }
        assertFailsWith<PhotoProblem> { store.calibrationSource(photo, PhotoOrientation.NORMAL, image("other.png", 31)) }
        store.calibrationSource(photo, PhotoOrientation.NORMAL, path)!!.use {
            assertEquals(23, it.region(region).pixels.height)
            assertFailsWith<java.util.concurrent.CancellationException> {
                it.region(region) { throw java.util.concurrent.CancellationException() }
            }
            assertEquals(23, it.region(region).pixels.height)
        }
    }

    @Test fun draftCanBeReopenedAndCancelLeavesTheLastRevisionIntact() {
        val store = PhotoStorage(root)
        val photo = store.attach(key, image("source.png")).association!!
        val draft = CalibrationDraft(marks = mapOf(Landmark.CENTER to PhotoPoint(10.0, 20.0)))
        val saved = store.saveCalibration(photo, PhotoOrientation.NORMAL, draft)
        assertEquals(CalibrationQuality.DRAFT, saved.calibration!!.quality)
        assertFailsWith<java.util.concurrent.CancellationException> {
            store.saveCalibration(saved, PhotoOrientation.NORMAL, frontal) { throw java.util.concurrent.CancellationException() }
        }
        assertEquals(saved, PhotoStorage(root).read(key).association)
    }
}

package com.lmarchery.desktop

import java.io.DataInputStream
import java.io.DataOutputStream
import java.nio.channels.FileChannel
import java.util.UUID

/** Index v2 stores observations, never a trusted transformation matrix. */
internal data class StoredCalibration(
    val id: UUID, val revision: Long, val associationId: UUID, val mediaHash: String,
    val orientation: PhotoOrientation, val draft: CalibrationDraft, val quality: CalibrationQuality,
) {
    fun validFor(photo: PhotoAssociation): Boolean {
        if (revision < 1 || associationId != photo.id || mediaHash != photo.fingerprint.sha256) return false
        val evaluation = assessCalibration(draft, orientation.size(PixelSize(photo.width, photo.height)))
        return evaluation.canSave && evaluation.quality == quality
    }
}

internal fun DataOutputStream.calibration(value: StoredCalibration?) {
    writeBoolean(value != null)
    if (value == null) return
    uuid(value.id)
    writeLong(value.revision)
    uuid(value.associationId)
    writeUTF(value.mediaHash)
    writeByte(value.orientation.tag)
    writeUTF(value.draft.method.name)
    writeByte(value.draft.turns)
    writeBoolean(value.draft.identifiedSquare)
    writeUTF(value.quality.name)
    writeByte(value.draft.marks.size)
    for (key in Landmark.entries) {
        val point = value.draft.marks[key] ?: continue
        writeUTF(key.name)
        writeDouble(point.x)
        writeDouble(point.y)
    }
}

internal fun DataInputStream.calibration(photo: PhotoAssociation): StoredCalibration? {
    if (!readBoolean()) return null
    val id = uuid()
    val revision = readLong()
    val association = uuid()
    val hash = readUTF()
    val tag = readUnsignedByte()
    val orientation = requireNotNull(PhotoOrientation.entries.find { it.tag == tag })
    val method = CalibrationMethod.valueOf(readUTF())
    val turns = readUnsignedByte()
    val identified = readBoolean()
    val quality = CalibrationQuality.valueOf(readUTF())
    val count = readUnsignedByte()
    require(count <= method.fit.size + controlMarks.size)
    val marks = buildMap {
        repeat(count) {
            val key = Landmark.valueOf(readUTF())
            require(put(key, PhotoPoint(readDouble(), readDouble())) == null)
        }
    }
    return StoredCalibration(id, revision, association, hash, orientation,
        CalibrationDraft(method, turns, identified, marks), quality).also { require(it.validFor(photo)) }
}

/** Kept only while the editor is open. Every read uses the same authorized handle. */
internal class CalibrationSource internal constructor(
    private val channel: FileChannel, private val photo: PhotoAssociation, private val orientation: PhotoOrientation,
) : AutoCloseable {
    fun region(rect: PixelRegion, checkpoint: () -> Unit = {}): PhotoImage =
        verifiedPhoto(channel, photo, rect, checkpoint).also {
            if (it.orientation != orientation) throw PhotoProblem("L’orientation de la photo a changé.")
        }

    override fun close() = channel.close()
}

internal fun verifiedPhoto(input: FileChannel, photo: PhotoAssociation, region: PixelRegion?,
                          checkpoint: () -> Unit): PhotoImage {
    fun verify() {
        if (input.size() != photo.fingerprint.length || readPhotoBytes(input, checkpoint = checkpoint) != photo.fingerprint)
            throw PhotoProblem("La copie est corrompue. Resélectionnez l’original.")
    }
    verify()
    val image = decodePhoto(input, region = region, checkpoint = checkpoint)
    if (image.format != photo.format || image.width != photo.width || image.height != photo.height ||
        photo.calibration?.orientation?.let { it != image.orientation } == true ||
        photo.annotations.any { it.orientation != image.orientation })
        throw PhotoProblem("Les caractéristiques de la photo ne correspondent plus à l’association.")
    verify()
    return image
}

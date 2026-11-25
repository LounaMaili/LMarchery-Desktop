package com.lmarchery.desktop

import java.io.DataInputStream
import java.io.DataOutputStream
import java.util.UUID

internal data class CalibrationReference(val id: UUID, val revision: Long)
internal fun StoredCalibration.reference() = CalibrationReference(id, revision)

internal data class PhotoAnnotation(
    val id: UUID, val associationId: UUID, val orientation: PhotoOrientation,
    val point: PhotoPoint, val note: String, val reference: CalibrationReference?,
)

internal const val MAX_ANNOTATIONS = 256
internal const val MAX_NOTE = 160

internal fun validAnnotations(photo: PhotoAssociation, marks: List<PhotoAnnotation>): Boolean =
    marks.size <= MAX_ANNOTATIONS && marks.distinctBy { it.id }.size == marks.size &&
        marks.all {
            it.associationId == photo.id && it.note.length <= MAX_NOTE &&
                it.orientation.size(PixelSize(photo.width, photo.height)).contains(it.point) &&
                (it.reference == null || it.reference.revision > 0) &&
                (photo.calibration == null || photo.calibration.orientation == it.orientation)
        } && marks.distinctBy { it.orientation }.size <= 1

internal fun DataOutputStream.annotations(marks: List<PhotoAnnotation>) {
    writeInt(marks.size)
    for (mark in marks) {
        uuid(mark.id)
        uuid(mark.associationId)
        writeByte(mark.orientation.tag)
        writeDouble(mark.point.x)
        writeDouble(mark.point.y)
        writeUTF(mark.note)
        writeBoolean(mark.reference != null)
        mark.reference?.let { uuid(it.id); writeLong(it.revision) }
    }
}

internal fun DataInputStream.annotations(photo: PhotoAssociation): List<PhotoAnnotation> {
    val count = readInt()
    require(count in 0..MAX_ANNOTATIONS)
    return List(count) {
        val id = uuid()
        val association = uuid()
        val tag = readUnsignedByte()
        val orientation = requireNotNull(PhotoOrientation.entries.find { it.tag == tag })
        val point = PhotoPoint(readDouble(), readDouble())
        val note = readUTF()
        val ref = if (readBoolean()) CalibrationReference(uuid(), readLong()) else null
        PhotoAnnotation(id, association, orientation, point, note, ref)
    }.also { require(validAnnotations(photo, it)) }
}

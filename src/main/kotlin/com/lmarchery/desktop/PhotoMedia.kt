package com.lmarchery.desktop

import java.awt.Rectangle
import java.awt.image.BufferedImage
import java.io.BufferedInputStream
import java.io.DataInputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.SeekableByteChannel
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.CancellationException
import java.util.zip.CRC32
import javax.imageio.ImageIO
import javax.imageio.stream.ImageInputStreamImpl

internal const val PHOTO_FILE_LIMIT = 32L * 1024 * 1024
private const val METADATA_LIMIT = 1024 * 1024
internal enum class PhotoFormat(val suffix: String, val reader: String) {
    JPEG("jpg", "com.sun.imageio.plugins.jpeg.JPEGImageReader"),
    PNG("png", "com.sun.imageio.plugins.png.PNGImageReader"),
}

internal enum class PhotoScale(val maximumSide: Int) {
    THUMBNAIL(256), PREVIEW(1600),
}

internal class PhotoProblem(message: String) : IOException(message)
internal val digestPattern = Regex("[0-9a-f]{64}")
internal fun ByteArray.sha256(): String = HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(this))

internal data class PhotoFingerprint(val sha256: String, val length: Long)
internal data class PhotoImage(
    val format: PhotoFormat, val width: Int, val height: Int, val pixels: BufferedImage,
    val orientation: PhotoOrientation, val origin: PhotoPoint, val sample: Int,
    val coverage: PixelRegion = orientation.size(PixelSize(width, height)).let { PixelRegion(0, 0, it.width - 1, it.height - 1) },
) {
    val orientedSize get() = orientation.size(PixelSize(width, height))
}

internal fun readPhotoBytes(
    input: SeekableByteChannel,
    destination: SeekableByteChannel? = null,
    limit: Long = PHOTO_FILE_LIMIT,
    checkpoint: () -> Unit = {},
): PhotoFingerprint {
    val digest = MessageDigest.getInstance("SHA-256")
    val buffer = ByteBuffer.allocate(64 * 1024)
    var length = 0L
    input.position(0)
    while (true) {
        checkpoint()
        buffer.clear()
        val count = input.read(buffer)
        if (count < 0) break
        length += count
        if (length > limit) throw PhotoProblem("La photo dépasse la taille admise.")
        buffer.flip()
        digest.update(buffer.asReadOnlyBuffer())
        if (destination != null) while (buffer.hasRemaining()) destination.write(buffer)
    }
    return PhotoFingerprint(HexFormat.of().formatHex(digest.digest()), length)
}

internal fun decodePhoto(
    input: SeekableByteChannel,
    scale: PhotoScale = PhotoScale.PREVIEW,
    region: PixelRegion? = null,
    checkpoint: () -> Unit = {},
): PhotoImage {
    checkpoint()
    val (format, orientation) = try {
        inspectPhoto(input, checkpoint)
    } catch (error: IOException) {
        throw PhotoProblem((error as? PhotoProblem)?.message ?: "La photo est tronquée ou illisible.")
    }
    input.position(0)
    val readers = ImageIO.getImageReadersByFormatName(format.name)
    val reader = readers.asSequence().firstOrNull { candidate ->
        (candidate.javaClass.name == format.reader).also { if (!it) candidate.dispose() }
    } ?: throw PhotoProblem("Le lecteur de ce format est indisponible.")
    var warning = false
    reader.addIIOReadWarningListener { _, _ -> warning = true }
    try {
        return ChannelImageInput(input).use { source ->
            reader.setInput(source, false, true)
            val width = reader.getWidth(0)
            val height = reader.getHeight(0)
            checkDimensions(width, height)
            val raw = PixelSize(width, height)
            val oriented = orientation.size(raw)
            val rect = region ?: PixelRegion(0, 0, oriented.width - 1, oriented.height - 1)
            if (rect.left !in 0..rect.right || rect.right >= oriented.width ||
                rect.top !in 0..rect.bottom || rect.bottom >= oriented.height) throw PhotoProblem("La région sort de la photo.")
            val corners = listOf(PhotoPoint(rect.left.toDouble(), rect.top.toDouble()),
                PhotoPoint(rect.right.toDouble(), rect.bottom.toDouble())).map { orientation.raw(it, raw) }
            val area = PixelRegion.covering(corners, raw) ?: throw PhotoProblem("La région est vide.")
            val limit = if (region == null) scale.maximumSide else minOf(scale.maximumSide, 1024)
            val sample = (maxOf(area.width, area.height) + limit - 1) / limit
            val parameters = reader.defaultReadParam.apply {
                sourceRegion = Rectangle(area.left, area.top, area.width, area.height)
                setSourceSubsampling(sample, sample, 0, 0)
            }
            checkpoint()
            val pixels = reader.read(0, parameters)
            if (warning) throw PhotoProblem("La photo est tronquée ou malformée.")
            checkpoint()
            if (pixels.width != (area.width - 1) / sample + 1 || pixels.height != (area.height - 1) / sample + 1)
                throw PhotoProblem("Le lecteur n’a pas respecté les dimensions de sortie.")
            val first = orientation.orient(PhotoPoint(area.left.toDouble(), area.top.toDouble()), raw)
            val last = orientation.orient(PhotoPoint((area.left + (pixels.width - 1) * sample).toDouble(),
                (area.top + (pixels.height - 1) * sample).toDouble()), raw)
            PhotoImage(format, width, height, orientation.orientRaster(pixels), orientation,
                PhotoPoint(minOf(first.x, last.x), minOf(first.y, last.y)), sample, rect)
        }
    } catch (error: IOException) {
        throw PhotoProblem((error as? PhotoProblem)?.message ?: "La photo est tronquée ou illisible.")
    } catch (cancelled: CancellationException) {
        throw cancelled
    } catch (_: RuntimeException) {
        throw PhotoProblem("La photo est malformée ou utilise un profil non pris en charge.")
    } finally {
        reader.dispose()
    }
}

private fun checkDimensions(width: Int, height: Int, maxPixels: Long = 48_000_000) {
    if (width !in 1..12_000 || height !in 1..12_000 || width.toLong() * height > maxPixels) {
        throw PhotoProblem("Les dimensions dépassent le plafond de qualification de ce lecteur.")
    }
}

private fun inspectPhoto(channel: SeekableByteChannel, checkpoint: () -> Unit): Pair<PhotoFormat, PhotoOrientation> {
    if (channel.size() > PHOTO_FILE_LIMIT) throw PhotoProblem("La photo dépasse 32 Mio.")
    channel.position(0)
    val input = DataInputStream(BufferedInputStream(Channels.newInputStream(channel), 64 * 1024))
    // The two readers below validate the container without allocating an image.
    return when (input.readUnsignedShort()) {
        0xffd8 -> PhotoFormat.JPEG to inspectJpeg(input, checkpoint)
        0x8950 -> PhotoFormat.PNG to PhotoOrientation.NORMAL.also { inspectPng(input, checkpoint) }
        else -> throw PhotoProblem("Choisissez une image JPEG ou PNG.")
    }
}

private fun inspectJpeg(input: DataInputStream, checkpoint: () -> Unit): PhotoOrientation {
    var orientation: PhotoOrientation? = null
    var hasFrame = false
    var inScan = false
    var hasScan = false
    var metadata = 0
    var scanned = 0
    while (true) {
        checkpoint()
        if (inScan) {
            while (input.readUnsignedByte() != 0xff) {
                if (++scanned % 65536 == 0) checkpoint()
            }
        } else if (input.readUnsignedByte() != 0xff) {
            throw PhotoProblem("La structure JPEG est invalide.")
        }
        var marker = input.readUnsignedByte()
        while (marker == 0xff) marker = input.readUnsignedByte()
        if (inScan && (marker == 0 || marker in 0xd0..0xd7)) continue
        if (marker == 0xd9) {
            if (!hasFrame || !hasScan || input.read() != -1) throw PhotoProblem("La structure JPEG est invalide.")
            return orientation ?: PhotoOrientation.NORMAL
        }
        if (marker !in 0xc0..0xfe || marker in 0xd0..0xd8) throw PhotoProblem("La structure JPEG est invalide.")
        val length = input.readUnsignedShort() - 2
        if (length < 0) throw PhotoProblem("La structure JPEG est invalide.")
        if (marker in 0xe0..0xef || marker == 0xfe) {
            metadata += length
            if (metadata > METADATA_LIMIT) throw PhotoProblem("Les métadonnées de la photo sont trop volumineuses.")
        }
        if (marker in 0xc0..0xcf && marker !in setOf(0xc4, 0xc8, 0xcc)) {
            if (hasFrame || marker !in setOf(0xc0, 0xc2) || length < 6 || input.readUnsignedByte() != 8) {
                throw PhotoProblem("Ce profil JPEG n’est pas pris en charge.")
            }
            val height = input.readUnsignedShort()
            val width = input.readUnsignedShort()
            val components = input.readUnsignedByte()
            if (components !in setOf(1, 3)) throw PhotoProblem("Ce profil JPEG n’est pas pris en charge.")
            // The progressive reader can retain coefficients for the entire image.
            checkDimensions(width, height, if (marker == 0xc2) 6_000_000 else 48_000_000)
            hasFrame = true
            input.skipNBytes((length - 6).toLong())
        } else if (marker == 0xe1) {
            val segment = ByteArray(length)
            input.readFully(segment)
            jpegOrientation(segment)?.let {
                if (orientation != null && orientation != it) throw PhotoProblem("Les orientations EXIF sont contradictoires.")
                orientation = it
            }
        } else {
            input.skipNBytes(length.toLong())
        }
        inScan = marker == 0xda
        hasScan = hasScan || inScan
    }
}

private fun inspectPng(input: DataInputStream, checkpoint: () -> Unit) {
    if (input.readInt() != 0x4e470d0a || input.readUnsignedShort() != 0x1a0a) {
        throw PhotoProblem("La signature PNG est invalide.")
    }
    val buffer = ByteArray(64 * 1024)
    var header = false
    var data = false
    var metadata = 0L
    while (true) {
        checkpoint()
        val length = input.readInt()
        if (length < 0 || length > PHOTO_FILE_LIMIT) throw PhotoProblem("La structure PNG est invalide.")
        val typeBytes = input.readNBytes(4)
        val type = typeBytes.toString(Charsets.US_ASCII)
        if (!header && type != "IHDR") throw PhotoProblem("L’en-tête PNG est absent.")
        if (type in setOf("acTL", "fcTL", "fdAT", "iCCP", "zTXt", "iTXt")) {
            throw PhotoProblem("Ce PNG contient une animation ou des métadonnées compressées non prises en charge.")
        }
        if (type != "IDAT") {
            metadata += length + 12L
            if (metadata > METADATA_LIMIT) throw PhotoProblem("Les métadonnées de la photo sont trop volumineuses.")
        }
        val crc = CRC32().apply { update(typeBytes) }
        if (type == "IHDR") {
            if (header || length != 13) throw PhotoProblem("L’en-tête PNG est invalide.")
            input.readFully(buffer, 0, length)
            val headerBytes = ByteBuffer.wrap(buffer)
            checkDimensions(headerBytes.int, headerBytes.int)
            if (headerBytes.get().toInt() !in setOf(1, 2, 4, 8)) throw PhotoProblem("Ce profil PNG n’est pas pris en charge.")
            crc.update(buffer, 0, length)
            header = true
        } else {
            var remaining = length
            while (remaining > 0) {
                checkpoint()
                val count = minOf(remaining, buffer.size)
                input.readFully(buffer, 0, count)
                crc.update(buffer, 0, count)
                remaining -= count
            }
        }
        if (input.readInt() != crc.value.toInt()) throw PhotoProblem("Un bloc PNG est corrompu.")
        if (type == "IDAT" && length > 0) data = true
        if (type == "IEND") {
            if (!data || length != 0 || input.read() != -1) throw PhotoProblem("La structure PNG est invalide.")
            return
        }
    }
}

/** Image I/O seeks within the same open file as validation, without retaining the compressed raster in RAM. */
private class ChannelImageInput(private val channel: SeekableByteChannel) : ImageInputStreamImpl() {
    private val byte = ByteArray(1)

    override fun read(): Int = if (read(byte, 0, 1) == -1) -1 else byte[0].toInt() and 0xff

    override fun read(bytes: ByteArray, offset: Int, length: Int): Int {
        bitOffset = 0
        val count = channel.read(ByteBuffer.wrap(bytes, offset, length))
        if (count > 0) streamPos += count
        return count
    }

    override fun seek(position: Long) {
        super.seek(position)
        channel.position(position)
    }

    override fun length(): Long = channel.size()
}

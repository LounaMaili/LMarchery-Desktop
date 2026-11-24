package com.lmarchery.desktop

import java.awt.AlphaComposite
import java.awt.geom.AffineTransform
import java.awt.image.BufferedImage
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.ceil
import kotlin.math.floor

/** Maps pixel centres of the full, encoded raster to the EXIF-oriented original. */
internal enum class PhotoOrientation(val tag: Int) {
    NORMAL(1), MIRROR_X(2), HALF_TURN(3), MIRROR_Y(4), TRANSPOSE(5), RIGHT(6), TRANSVERSE(7), LEFT(8);

    fun size(raw: PixelSize) = if (tag >= 5) PixelSize(raw.height, raw.width) else raw

    fun orient(p: PhotoPoint, raw: PixelSize): PhotoPoint {
        val x = raw.width - 1 - p.x
        val y = raw.height - 1 - p.y
        return when (this) {
            NORMAL -> p
            MIRROR_X -> PhotoPoint(x, p.y)
            HALF_TURN -> PhotoPoint(x, y)
            MIRROR_Y -> PhotoPoint(p.x, y)
            TRANSPOSE -> PhotoPoint(p.y, p.x)
            RIGHT -> PhotoPoint(y, p.x)
            TRANSVERSE -> PhotoPoint(y, x)
            LEFT -> PhotoPoint(p.y, x)
        }
    }

    fun raw(p: PhotoPoint, source: PixelSize): PhotoPoint {
        val inverse = when (this) { RIGHT -> LEFT; LEFT -> RIGHT; else -> this }
        return inverse.orient(p, size(source))
    }

    fun orientRaster(input: BufferedImage): BufferedImage {
        if (this == NORMAL) return input
        val raw = PixelSize(input.width, input.height)
        val dim = size(raw)
        val origin = orient(PhotoPoint(0.0, 0.0), raw)
        val x = orient(PhotoPoint(1.0, 0.0), raw)
        val y = orient(PhotoPoint(0.0, 1.0), raw)
        val dx = x.x - origin.x
        val dy = x.y - origin.y
        val ex = y.x - origin.x
        val ey = y.y - origin.y
        val transform = AffineTransform(dx, dy, ex, ey, origin.x + (1-dx-ex)/2, origin.y + (1-dy-ey)/2)
        val oriented = BufferedImage(dim.width, dim.height, BufferedImage.TYPE_INT_ARGB)
        val graphics = oriented.createGraphics()
        try {
            graphics.composite = AlphaComposite.Src
            graphics.drawImage(input, transform, null)
        } finally { graphics.dispose() }
        return oriented
    }
}

/** Only the fixed-size orientation field of TIFF IFD0 is consulted. APP1 is bounded by JPEG. */
internal fun jpegOrientation(segment: ByteArray): PhotoOrientation? {
    if (segment.size < 6 || !segment.copyOfRange(0, 6).contentEquals(byteArrayOf(69,120,105,102,0,0))) return null
    fun bad(): Nothing = throw PhotoProblem("L’orientation EXIF du JPEG est illisible.")
    if (segment.size < 14) bad()
    val tiff = ByteBuffer.wrap(segment, 6, segment.size - 6).slice()
    tiff.order(when (tiff.getShort(0).toInt()) {
        0x4949 -> ByteOrder.LITTLE_ENDIAN
        0x4d4d -> ByteOrder.BIG_ENDIAN
        else -> bad()
    })
    if (tiff.getShort(2).toInt() != 42) bad()
    val offset = tiff.getInt(4)
    if (offset !in 8..tiff.limit()-2) bad()
    val count = tiff.getShort(offset).toInt() and 0xffff
    if (offset.toLong() + 2 + 12L*count + 4 > tiff.limit()) bad()
    var orientation: PhotoOrientation? = null
    repeat(count) { index ->
        val entry = offset + 2 + index * 12
        if (tiff.getShort(entry).toInt() == 0x112) {
            if (orientation != null || tiff.getShort(entry+2).toInt() != 3 || tiff.getInt(entry+4) != 1) bad()
            orientation = PhotoOrientation.entries.find { it.tag == tiff.getShort(entry+8).toInt() } ?: bad()
        }
    }
    return orientation
}

/** Inclusive integer pixel centres. */
internal data class PixelRegion(val left: Int, val top: Int, val right: Int, val bottom: Int) {
    val width get() = right - left + 1
    val height get() = bottom - top + 1

    companion object {
        fun covering(points: List<PhotoPoint>, size: PixelSize): PixelRegion? {
            if (points.isEmpty() || points.any { !it.x.isFinite() || !it.y.isFinite() }) return null
            val left = maxOf(0, floor(points.minOf { it.x }).toInt())
            val right = minOf(size.width - 1, ceil(points.maxOf { it.x }).toInt())
            val top = maxOf(0, floor(points.minOf { it.y }).toInt())
            val bottom = minOf(size.height - 1, ceil(points.maxOf { it.y }).toInt())
            return if (left <= right && top <= bottom) PixelRegion(left, top, right, bottom) else null
        }
    }
}

private fun turn(point: PhotoPoint, quarters: Int): PhotoPoint = when (Math.floorMod(quarters, 4)) {
    0 -> point
    1 -> PhotoPoint(-point.y, point.x)
    2 -> PhotoPoint(-point.x, -point.y)
    else -> PhotoPoint(point.y, -point.x)
}

internal data class PhotoViewport(
    val original: PixelSize, val screen: PixelSize, val center: PhotoPoint, val zoom: Double, val turns: Int,
) {
    val scale = zoom * if (turns % 2 == 0)
        minOf(screen.width.toDouble()/original.width, screen.height.toDouble()/original.height)
    else minOf(screen.width.toDouble()/original.height, screen.height.toDouble()/original.width)

    fun screenAt(p: PhotoPoint): PhotoPoint {
        val rotated = turn(PhotoPoint(p.x-center.x, p.y-center.y), turns)
        return PhotoPoint(screen.width/2.0 + rotated.x*scale, screen.height/2.0 + rotated.y*scale)
    }

    fun originalAt(p: PhotoPoint): PhotoPoint {
        val delta = turn(PhotoPoint((p.x-screen.width/2.0)/scale, (p.y-screen.height/2.0)/scale), -turns)
        return PhotoPoint(center.x + delta.x, center.y + delta.y)
    }

    fun panBy(dx: Double, dy: Double): PhotoPoint {
        val p = originalAt(PhotoPoint(screen.width/2.0-dx, screen.height/2.0-dy))
        return PhotoPoint(p.x.coerceIn(0.0, original.width-1.0), p.y.coerceIn(0.0, original.height-1.0))
    }

    fun region() = PixelRegion.covering(listOf(originalAt(PhotoPoint(0.0,0.0)),
        originalAt(PhotoPoint(screen.width.toDouble(), screen.height.toDouble()))), original)
}

package com.lmarchery.desktop

import java.awt.image.BufferedImage
import java.awt.image.DataBufferInt
import kotlin.math.floor

internal fun rectificationRegion(planeToImage: PlaneTransform, size: PixelSize): PixelRegion? {
    val corners = CalibrationMethod.PERSPECTIVE.fit.map { planeToImage.project(it.plane) ?: return null }
    return PixelRegion.covering(corners, size)
}

/** Inverse mapping at pixel centres. Missing coverage stays transparent. */
internal fun rectifyPhoto(image: PhotoImage, planeToImage: PlaneTransform, side: Int = 512,
                          checkpoint: () -> Unit = {}): BufferedImage {
    require(side in 2..768)
    val tile = image.pixels
    val colors = tile.getRGB(0, 0, tile.width, tile.height, null, 0, tile.width)
    val output = BufferedImage(side, side, BufferedImage.TYPE_INT_ARGB)
    val pixels = (output.raster.dataBuffer as DataBufferInt).data
    val step = 2.0 / side
    val coverage = image.coverage
    for (row in 0 until side) {
        checkpoint()
        val y = (row + 0.5) * step - 1
        for (col in 0 until side) {
            planeToImage.project((col + 0.5) * step - 1, y) { px, py ->
                if (px >= coverage.left - .5 && py >= coverage.top - .5 && px < coverage.right + .5 && py < coverage.bottom + .5) {
                    val ix = floor((px - image.origin.x) / image.sample + 0.5).toInt()
                    val iy = floor((py - image.origin.y) / image.sample + 0.5).toInt()
                    // A clipped last sample may be up to one subsampling step from the edge.
                    pixels[row*side + col] = colors[iy.coerceIn(0, tile.height-1)*tile.width + ix.coerceIn(0, tile.width-1)]
                }
            }
        }
    }
    return output
}

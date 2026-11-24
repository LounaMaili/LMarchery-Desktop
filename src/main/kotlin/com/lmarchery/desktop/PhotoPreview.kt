package com.lmarchery.desktop

import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeImageBitmap
import org.jetbrains.skia.Bitmap
import org.jetbrains.skia.ColorAlphaType
import org.jetbrains.skia.ImageInfo
import java.awt.image.BufferedImage
import java.nio.ByteBuffer
import java.nio.ByteOrder

internal fun previewBitmap(pixels: BufferedImage, checkpoint: () -> Unit = {}): ImageBitmap {
    val width = pixels.width
    val height = pixels.height
    val bgra = ByteBuffer.allocate(width * height * Int.SIZE_BYTES).order(ByteOrder.LITTLE_ENDIAN)
    val packed = bgra.asIntBuffer()
    val row = IntArray(width)
    for (y in 0 until height) {
        checkpoint()
        // The bulk accessor reuses the raster's scratch pixel for the whole row.
        pixels.getRGB(0, y, width, 1, row, 0, width)
        packed.put(row)
    }
    checkpoint()
    val bitmap = Bitmap()
    val info = ImageInfo.makeS32(width, height, ColorAlphaType.UNPREMUL)
    if (!bitmap.allocPixels(info) || !bitmap.installPixels(bgra.array())) {
        bitmap.close()
        throw PhotoProblem("L’aperçu de la photo ne peut pas être affiché.")
    }
    return bitmap.asComposeImageBitmap()
}

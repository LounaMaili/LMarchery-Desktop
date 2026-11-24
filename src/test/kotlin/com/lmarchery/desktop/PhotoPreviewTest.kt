package com.lmarchery.desktop

import androidx.compose.ui.graphics.toComposeImageBitmap
import java.awt.image.BufferedImage
import java.util.concurrent.CancellationException
import kotlin.test.Test
import kotlin.test.assertContentEquals
import kotlin.test.assertEquals
import kotlin.test.assertFailsWith

class PhotoPreviewTest {
    @Test fun `row conversion preserves pixel order color and alpha`() {
        val colors = intArrayOf(0xffa211cf.toInt(), 0x88359edf.toInt(), 0xff31cf02.toInt(),
            0x00000000, 0xff091eac.toInt(), 0x40279ef1)
        for (type in listOf(BufferedImage.TYPE_3BYTE_BGR, BufferedImage.TYPE_4BYTE_ABGR,
            BufferedImage.TYPE_INT_ARGB_PRE, BufferedImage.TYPE_BYTE_GRAY)) {
            val raster = BufferedImage(3, 2, type).apply { setRGB(0, 0, 3, 2, colors, 0, 3) }
            val reference = IntArray(colors.size)
            raster.toComposeImageBitmap().readPixels(reference)
            val actual = previewBitmap(raster)
            assertEquals(raster.width, actual.width)
            assertEquals(raster.height, actual.height)
            val decoded = IntArray(colors.size)
            actual.readPixels(decoded)
            assertContentEquals(reference, decoded)
        }
    }

    @Test fun `conversion observes cancellation between rows`() {
        val raster = BufferedImage(3, 3, BufferedImage.TYPE_3BYTE_BGR)
        var rows = 0
        assertFailsWith<CancellationException> {
            previewBitmap(raster) { if (++rows == 2) throw CancellationException() }
        }
        assertEquals(2, rows)
    }
}

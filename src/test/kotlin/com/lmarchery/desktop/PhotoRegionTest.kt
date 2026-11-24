package com.lmarchery.desktop

import java.awt.image.BufferedImage
import java.io.ByteArrayOutputStream
import java.io.DataOutputStream
import java.nio.ByteBuffer
import java.nio.ByteOrder
import java.nio.channels.FileChannel
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.StandardOpenOption.READ
import javax.imageio.ImageIO
import org.junit.jupiter.api.io.TempDir
import kotlin.test.*

class PhotoRegionTest {
    @TempDir lateinit var dir: Path

    private fun exif(tag: Int, order: ByteOrder): ByteArray {
        val tiff = ByteBuffer.allocate(26).order(order)
        tiff.putShort(if (order == ByteOrder.BIG_ENDIAN) 0x4d4d else 0x4949)
            .putShort(42).putInt(8).putShort(1).putShort(0x112).putShort(3).putInt(1)
            .putShort(tag.toShort()).putShort(0).putInt(0)
        return byteArrayOf(69,120,105,102,0,0) + tiff.array()
    }

    @Test fun eightJpegOrientationsMatchIndependentLabeledRasterAndRegion() {
        val raw = BufferedImage(7, 4, BufferedImage.TYPE_INT_RGB)
        for (y in 0..3) for (x in 0..6) raw.setRGB(x,y, (x*33 shl 16) or (y*74 shl 8) or (x*y*11))
        val jpeg = ByteArrayOutputStream().also { ImageIO.write(raw,"jpeg",it) }.toByteArray()
        val reference = ImageIO.read(jpeg.inputStream())
        // The arrays are the source pixel indices read along each oriented output axis.
        val rows = listOf("0123456/789abcd/efghijk/lmnopqr","6543210/dcba987/kjihgfe/rqponml",
            "rqponml/kjihgfe/dcba987/6543210","lmnopqr/efghijk/789abcd/0123456",
            "07el/18fm/29gn/3aho/4bip/5cjq/6dkr","le70/mf81/ng92/oha3/pib4/qjc5/rkd6",
            "rkd6/qjc5/pib4/oha3/ng92/mf81/le70","6dkr/5cjq/4bip/3aho/29gn/18fm/07el")
        for (tag in 1..8) {
            val segment = exif(tag, if (tag % 2 == 0) ByteOrder.LITTLE_ENDIAN else ByteOrder.BIG_ENDIAN)
            val file = dir.resolve("o$tag.jpg")
            DataOutputStream(Files.newOutputStream(file)).use {
                it.write(jpeg, 0, 2)
                it.writeShort(0xffe1)
                it.writeShort(segment.size + 2)
                it.write(segment)
                it.write(jpeg, 2, jpeg.size - 2)
            }
            FileChannel.open(file, READ).use { channel ->
                val full = decodePhoto(channel)
                val expected = rows[tag-1].split('/')
                assertEquals(PixelSize(expected.first().length, expected.size), full.orientedSize)
                val crop = decodePhoto(channel, region = PixelRegion(1, 1, 2, 2))
                assertEquals(PhotoPoint(1.0,1.0), crop.origin)
                expected.forEachIndexed { y, row -> row.forEachIndexed { x, index ->
                    val pos = index.digitToInt(36)
                    val color = reference.getRGB(pos%7,pos/7)
                    assertEquals(color, full.pixels.getRGB(x,y), "orientation $tag pixel $x,$y")
                    if (x in 1..2 && y in 1..2) assertEquals(color, crop.pixels.getRGB(x-1,y-1))
                } }
            }
        }
    }

    @Test fun regionSubsamplingMapsExactlyToOriginalAndBoundsAllocation() {
        val file = dir.resolve("grid.png")
        val raster = BufferedImage(2103, 19, BufferedImage.TYPE_INT_ARGB)
        for (y in 0 until raster.height) for (x in 0 until raster.width) raster.setRGB(x,y, 0xff000000.toInt() or (x shl 8) or y)
        ImageIO.write(raster, "png", file.toFile())
        FileChannel.open(file, READ).use { input ->
            val region = decodePhoto(input, region = PixelRegion(3, 2, 2101, 17))
            assertEquals(3, region.sample)
            assertTrue(region.pixels.width <= 1024)
            for (y in 0 until region.pixels.height) for (x in 0 until region.pixels.width)
                assertEquals(raster.getRGB(3 + x*3, 2 + y*3), region.pixels.getRGB(x,y))
            assertFailsWith<PhotoProblem> { decodePhoto(input, region = PixelRegion(0,0,2103,18)) }
        }
    }

    @Test fun mirroredAndRotatedSubsampledCropsKeepTheOriginalSamplingPhase() {
        val raster = BufferedImage(2103, 21, BufferedImage.TYPE_INT_RGB)
        for (y in 0 until 21) for (x in 0 until 2103)
            raster.setRGB(x,y, ((x % 251) shl 16) or ((y*11) shl 8) or (x % 173))
        val encoded = ByteArrayOutputStream().also { ImageIO.write(raster, "jpeg", it) }.toByteArray()
        val reference = ImageIO.read(encoded.inputStream())
        for (tag in listOf(2, 7)) {
            val segment = exif(tag, ByteOrder.LITTLE_ENDIAN)
            val path = dir.resolve("phase-$tag.jpg")
            DataOutputStream(Files.newOutputStream(path)).use {
                it.writeShort(0xffd8)
                it.writeShort(0xffe1)
                it.writeShort(segment.size + 2)
                it.write(segment)
                it.write(encoded, 2, encoded.size - 2)
            }
            val rect = if (tag == 2) PixelRegion(20,1,2100,18) else PixelRegion(1,20,18,2100)
            FileChannel.open(path,READ).use { channel ->
                val tile = decodePhoto(channel, region = rect)
                assertEquals(3, tile.sample)
                assertEquals(rect,tile.coverage)
                assertEquals(if (tag == 2) 21.0 else 3.0, tile.origin.x)
                for (y in 0 until tile.pixels.height) for (x in 0 until tile.pixels.width) {
                    val ox = tile.origin.x.toInt() + x*3
                    val oy = tile.origin.y.toInt() + y*3
                    val rawX = 2102 - if (tag == 2) ox else oy
                    val rawY = if (tag == 2) oy else 20 - ox
                    assertEquals(reference.getRGB(rawX,rawY),tile.pixels.getRGB(x,y))
                }
            }
        }
    }

    @Test fun truncatedOrInvalidOrientationCannotSilentlyMirrorThePhoto() {
        assertFailsWith<PhotoProblem> { jpegOrientation(exif(9, ByteOrder.LITTLE_ENDIAN)) }
        assertFailsWith<PhotoProblem> { jpegOrientation(exif(1, ByteOrder.BIG_ENDIAN).copyOf(16)) }
        assertNull(jpegOrientation(byteArrayOf(1,2,3)))
    }
}

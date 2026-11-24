package com.lmarchery.desktop

import java.awt.image.BufferedImage
import java.util.concurrent.CancellationException
import kotlin.test.*

class PhotoRectificationTest {
    @Test fun obliqueGridColoursAgreeWithIndependentCameraAndMissingCoverageIsTransparent() {
        // Independent inverse pinhole projection for a plane tilted about its vertical axis.
        val width = 201
        val image = BufferedImage(width, width, BufferedImage.TYPE_INT_RGB)
        fun color(x: Double, y: Double) = if ((x > 0) == (y > 0)) 0xffbc421a.toInt() else 0xff1156aa.toInt()
        for (v in 0 until width) for (u in 0 until width) {
            val dx = u - 100.0
            val x = 4.0 * dx / (240.0 - .6 * dx)
            val y = (v - 100.0) * (4.0 + .6*x) / 300.0
            image.setRGB(u,v,color(x,y))
        }
        fun project(p: PhotoPoint) = PhotoPoint(100 + 240*p.x/(4+.6*p.x), 100+300*p.y/(4+.6*p.x))
        val method = CalibrationMethod.PERSPECTIVE
        val draft = CalibrationDraft(method, identifiedSquare = true, marks = method.fit.associateWith { project(it.plane) })
        val transform = assessCalibration(draft, PixelSize(width,width)).planeToImage!!
        val photo = PhotoImage(PhotoFormat.PNG,width,width,image,PhotoOrientation.NORMAL,PhotoPoint(0.0,0.0),1)
        val rectified = rectifyPhoto(photo,transform,80)
        for (v in listOf(4,20,60,75)) for (u in listOf(4,20,60,75))
            assertEquals(color(u-39.5,v-39.5), rectified.getRGB(u,v))
        val clipped = rectifyPhoto(photo,PlaneTransform(90.0,0.0,10.0,0.0,90.0,10.0),80)
        assertEquals(0, clipped.getRGB(0,0))
        assertNotEquals(0, clipped.getRGB(79,79))
        assertFailsWith<CancellationException> { rectifyPhoto(photo,transform) { throw CancellationException() } }
        assertFailsWith<IllegalArgumentException> { rectifyPhoto(photo,transform,4096) }
    }
}

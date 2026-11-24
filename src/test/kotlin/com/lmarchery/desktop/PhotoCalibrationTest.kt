package com.lmarchery.desktop

import kotlin.math.cos
import kotlin.math.sin
import kotlin.test.*

class PhotoCalibrationTest {
    private val size = PixelSize(6000, 4000)

    // Independent pinhole camera: a rotated plane at positive depth, projected by similar triangles.
    private fun camera(p: PhotoPoint, angle: Double): PhotoPoint {
        val depth = 4.0 + sin(angle)*p.x
        return PhotoPoint(2900 + 3500*cos(angle)*p.x/depth, 1900 + 3500*p.y/depth)
    }

    @Test fun projectionsMatchIndependentCameraOnDenseGrid() {
        for (method in CalibrationMethod.entries) {
            val angle = if (method == CalibrationMethod.FRONTAL) 0.0 else 0.69
            val marks = (method.fit + controlMarks).associateWith { camera(it.plane, angle) }
            val a = assessCalibration(CalibrationDraft(method, identifiedSquare = true, marks = marks), size)
            assertEquals(CalibrationQuality.CHECKED, a.quality)
            for (ix in -20..20) for (iy in -20..20) {
                val plane = PhotoPoint(ix/20.0, iy/20.0)
                val expected = camera(plane, angle)
                assertTrue(a.imageToPlane!!.project(expected)!!.distance(plane) < 1e-6)
                assertTrue(a.planeToImage!!.project(plane)!!.distance(expected) < 1e-6)
            }
        }
    }

    @Test fun controlsAreIndependentOfFitAndMeasurePlacementError() {
        val method = CalibrationMethod.FRONTAL
        val marks = method.fit.associateWith { camera(it.plane, 0.0) }
        val draft = CalibrationDraft(marks = marks)
        assertEquals(CalibrationQuality.UNCERTAIN, assessCalibration(draft, size).quality)
        val controlled = draft.copy(marks = marks + controlMarks.associateWith { camera(it.plane, 0.0) })
        assertEquals(CalibrationQuality.CHECKED, assessCalibration(controlled, size).quality)
        val displaced = controlled.copy(marks = controlled.marks + (Landmark.TOP to PhotoPoint(2935.0, 1025.0)))
        val a = assessCalibration(displaced, size)
        assertEquals(0.04, a.maxError!!, 1e-12)
        assertEquals(CalibrationQuality.UNCERTAIN, a.quality)
        assertEquals(marks, controlled.rotate().marks)
        assertEquals(CalibrationQuality.UNCERTAIN, assessCalibration(controlled.rotate(), size).quality)
        assertNull(assessCalibration(CalibrationDraft(), size).planeToImage)
    }

    @Test fun unknownCornersCannotEstablishAnObliqueTransform() {
        val method = CalibrationMethod.PERSPECTIVE
        val marks = method.fit.associateWith { camera(it.plane, .6) }
        val draft = CalibrationDraft(method, marks = marks)
        assertNull(assessCalibration(draft, size).planeToImage)
        assertNull(assessCalibration(draft.copy(identifiedSquare = true, marks = marks - Landmark.SE), size).planeToImage)
        val bad = listOf(marks + (Landmark.NW to marks.getValue(Landmark.NE)),
            marks + (Landmark.NE to marks.getValue(Landmark.SW)) + (Landmark.SW to marks.getValue(Landmark.NE)),
            marks + (Landmark.NW to PhotoPoint(Double.NaN, 20.0)), marks + (Landmark.NW to PhotoPoint(6000.0, 20.0)),
            method.fit.zip(listOf(PhotoPoint(100.0,100.0), PhotoPoint(3300.0,100.0),
                PhotoPoint(3300.0,100.01), PhotoPoint(100.0,100.01))).toMap())
        for (points in bad) {
            val result = assessCalibration(draft.copy(identifiedSquare = true, marks = points), size)
            assertFalse(result.canSave)
            assertNull(result.planeToImage)
        }
        assertFalse(PlaneTransform(1.0,0.0,0.0,0.0,1.0,0.0,2.0,0.0).finiteOnTarget())
        assertNull(PlaneTransform(1.0,0.0,0.0,0.0,1.0,0.0,2.0,0.0).project(PhotoPoint(-.5,0.0)))
    }

    @Test fun switchingMethodAdvancesOnlyThroughLandmarksOfTheCurrentDraft() {
        var draft = CalibrationDraft(CalibrationMethod.PERSPECTIVE)
        var mark = draft.method.fit.first()
        val visited = mutableListOf<Landmark>()
        repeat(6) {
            visited += mark
            draft = draft.place(mark, camera(mark.plane, .6), size)
            mark = draft.nextMark(mark)
        }
        assertEquals(CalibrationMethod.PERSPECTIVE.fit + controlMarks, visited)
        assertSame(draft, draft.place(Landmark.CENTER, camera(Landmark.CENTER.plane, .6), size))
        assertEquals(CalibrationQuality.DRAFT, assessCalibration(draft,size).quality)
        assertEquals(CalibrationQuality.CHECKED, assessCalibration(draft.copy(identifiedSquare = true),size).quality)
    }

    @Test fun displayRotationZoomAndPanKeepOriginalPixelCoordinates() {
        val center = PhotoPoint(2137.25, 3041.75)
        for (turns in 0..3) for (zoom in listOf(1.0, 3.2, 32.0)) {
            val view = PhotoViewport(size, PixelSize(413, 307), center, zoom, turns)
            val point = PhotoPoint(2301.63, 3000.8)
            assertTrue(view.originalAt(view.screenAt(point)).distance(point) < 1e-9)
            val shifted = view.copy(center = view.panBy(7.0, -9.0)).screenAt(point)
            assertEquals(view.screenAt(point).x + 7, shifted.x, 1e-9)
            assertEquals(view.screenAt(point).y - 9, shifted.y, 1e-9)
            assertNotNull(view.region())
        }
    }
}

package com.lmarchery.desktop

import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.sqrt

/** Pixel centres or coordinates in target radii, with y increasing downwards. */
internal data class PhotoPoint(val x: Double, val y: Double) {
    fun distance(other: PhotoPoint) = hypot(x - other.x, y - other.y)
}

internal data class PixelSize(val width: Int, val height: Int) {
    init { require(width > 0 && height > 0) }
    fun contains(point: PhotoPoint) = point.x in 0.0..(width - 1.0) && point.y in 0.0..(height - 1.0)
}

internal enum class Landmark(val label: String, val plane: PhotoPoint) {
    CENTER("Centre", PhotoPoint(0.0, 0.0)),
    RIGHT("Bord droit · axe +x", PhotoPoint(1.0, 0.0)),
    NW("Coin haut gauche", PhotoPoint(-1.0, -1.0)),
    NE("Coin haut droit", PhotoPoint(1.0, -1.0)),
    SE("Coin bas droit", PhotoPoint(1.0, 1.0)),
    SW("Coin bas gauche", PhotoPoint(-1.0, 1.0)),
    TOP("Contrôle · bord haut", PhotoPoint(0.0, -1.0)),
    LEFT("Contrôle · bord gauche", PhotoPoint(-1.0, 0.0)),
}

internal val controlMarks = listOf(Landmark.TOP, Landmark.LEFT)
internal enum class CalibrationMethod(val fit: List<Landmark>) {
    FRONTAL(listOf(Landmark.CENTER, Landmark.RIGHT)),
    PERSPECTIVE(listOf(Landmark.NW, Landmark.NE, Landmark.SE, Landmark.SW)),
}

internal data class CalibrationDraft(
    val method: CalibrationMethod = CalibrationMethod.FRONTAL,
    val turns: Int = 0,
    val identifiedSquare: Boolean = false,
    val marks: Map<Landmark, PhotoPoint> = emptyMap(),
) {
    val landmarks get() = method.fit + controlMarks

    fun place(mark: Landmark, point: PhotoPoint, size: PixelSize): CalibrationDraft {
        if (mark !in landmarks || !size.contains(point)) return this
        return copy(marks = marks + (mark to point))
    }

    fun nextMark(current: Landmark) = landmarks.firstOrNull { it !in marks } ?: current

    fun rotate() = copy(turns = (turns + 1) % 4, marks = marks - controlMarks.toSet())
}

internal enum class CalibrationQuality(val label: String) {
    DRAFT("Brouillon"), UNCERTAIN("Calibration incertaine"), CHECKED("Contrôles réussis"),
}

internal data class Alignment(
    val quality: CalibrationQuality,
    val message: String,
    val planeToImage: PlaneTransform? = null,
    val imageToPlane: PlaneTransform? = null,
    val maxError: Double? = null,
    val canSave: Boolean = true,
)

/** Homogeneous coordinates; the scale of the matrix is arbitrary. */
internal class PlaneTransform(
    private val a: Double, private val b: Double, private val c: Double,
    private val d: Double, private val e: Double, private val f: Double,
    private val g: Double = 0.0, private val h: Double = 0.0, private val i: Double = 1.0,
) {
    private fun divisor(x: Double, y: Double) = g * x + h * y + i

    fun project(point: PhotoPoint): PhotoPoint? {
        var projected: PhotoPoint? = null
        project(point.x, point.y) { x, y -> projected = PhotoPoint(x, y) }
        return projected
    }

    inline fun project(x: Double, y: Double, use: (Double, Double) -> Unit) {
        val w = divisor(x, y)
        if (abs(w) <= 1e-12 * (abs(g * x) + abs(h * y) + abs(i))) return
        val px = (a * x + b * y + c) / w
        val py = (d * x + e * y + f) / w
        if (px.isFinite() && py.isFinite()) use(px, py)
    }

    fun inverse(): PlaneTransform? {
        val ac = e * i - f * h
        val bc = f * g - d * i
        val cc = d * h - e * g
        val determinant = a * ac + b * bc + c * cc
        if (!determinant.isFinite() || abs(determinant) <= 1e-12 * (abs(a*ac) + abs(b*bc) + abs(c*cc))) return null
        return PlaneTransform(ac, c*h - b*i, b*f - c*e, bc, a*i - c*g, c*d - a*f, cc, b*g - a*h, a*e - b*d)
    }

    /** A linear denominator takes its extrema at the corners of the useful square. */
    fun finiteOnTarget(): Boolean {
        val denominators = CalibrationMethod.PERSPECTIVE.fit.map { divisor(it.plane.x, it.plane.y) }
        return denominators.all { it.isFinite() && it > 1e-5 * denominators.max() }
    }
}

private fun invalid(message: String) = Alignment(CalibrationQuality.DRAFT, message, canSave = false)
private const val CONTROL_TOLERANCE = 0.02

internal fun assessCalibration(draft: CalibrationDraft, size: PixelSize): Alignment {
    val fit = draft.method.fit
    if (draft.turns !in 0..3 || draft.marks.any { (mark, p) ->
            (mark !in fit && mark !in controlMarks) || !size.contains(p)
        }) return invalid("Un repère est invalide ou hors de la photo.")
    if (fit.any { it !in draft.marks }) return Alignment(CalibrationQuality.DRAFT, "Complétez les repères de construction.")
    if (draft.method == CalibrationMethod.PERSPECTIVE && !draft.identifiedSquare)
        return Alignment(CalibrationQuality.DRAFT, "Identifiez les quatre coins du carré de référence dans le plan du blason.")
    val points = fit.map { draft.marks.getValue(it) }
    val forward = when (draft.method) {
        CalibrationMethod.FRONTAL -> {
            val (center, right) = points
            if (center.distance(right) < 8.0) return invalid("Le centre et le rayon sont trop rapprochés.")
            val dx = right.x - center.x
            val dy = right.y - center.y
            PlaneTransform(dx, -dy, center.x, dy, dx, center.y)
        }
        CalibrationMethod.PERSPECTIVE -> fitSquare(points)
    } ?: return invalid("Vérifiez l’ordre et l’espacement des quatre coins. La perspective est instable.")
    val inverse = forward.inverse()
    if (inverse == null || !forward.finiteOnTarget() || fit.any { mark ->
            val actual = draft.marks.getValue(mark)
            val back = inverse.project(actual)
            val projected = forward.project(mark.plane)
            back == null || projected == null || back.distance(mark.plane) > 1e-7 || projected.distance(actual) > 1e-5
        }) return invalid("La projection est instable dans le cadre du blason.")

    val errors = controlMarks.mapNotNull { mark ->
        draft.marks[mark]?.let { point -> inverse.project(point)?.distance(mark.plane) ?: Double.POSITIVE_INFINITY }
    }
    val error = errors.maxOrNull()
    val quality = if (errors.size == controlMarks.size && error != null && error <= CONTROL_TOLERANCE)
        CalibrationQuality.CHECKED else CalibrationQuality.UNCERTAIN
    val message = when {
        error != null && error > CONTROL_TOLERANCE -> "Un contrôle s’écarte de plus de 2 % du rayon."
        quality == CalibrationQuality.CHECKED -> "Les deux contrôles indépendants sont à moins de 2 % du rayon ou à la limite."
        else -> "Placez les deux contrôles indépendants sur les marques identifiées."
    }
    return Alignment(quality, message, forward, inverse, error)
}

/** Fit the known square in normalized image coordinates. The target centre is finite, so H33 = 1. */
private fun fitSquare(image: List<PhotoPoint>): PlaneTransform? {
    val cx = image.map { it.x }.average()
    val cy = image.map { it.y }.average()
    val scale = sqrt(image.sumOf { (it.x-cx)*(it.x-cx) + (it.y-cy)*(it.y-cy) } / 4)
    if (scale < 8.0) return null
    val normalized = image.map { PhotoPoint((it.x - cx) / scale, (it.y - cy) / scale) }
    for (k in normalized.indices) {
        val p = normalized[k]
        val q = normalized[(k + 1) % 4]
        val r = normalized[(k + 2) % 4]
        val cross = (q.x-p.x)*(r.y-p.y) - (q.y-p.y)*(r.x-p.x)
        if (cross < 0.015 || image[k].distance(image[(k + 1) % 4]) < 8.0) return null
    }
    val rows = Array(8) { DoubleArray(9) }
    CalibrationMethod.PERSPECTIVE.fit.forEachIndexed { k, mark ->
        val (x, y) = mark.plane
        val (u, v) = normalized[k]
        rows[2*k] = doubleArrayOf(x, y, 1.0, 0.0, 0.0, 0.0, -u*x, -u*y, u)
        rows[2*k+1] = doubleArrayOf(0.0, 0.0, 0.0, x, y, 1.0, -v*x, -v*y, v)
    }
    for (j in 0..7) {
        val pivot = (j..7).maxBy { abs(rows[it][j]) }
        val row = rows[pivot]
        if (abs(row[j]) < 1e-7) return null
        rows[pivot] = rows[j]
        rows[j] = row
        val v = row[j]
        for (k in j..8) row[k] /= v
        for (k in 0..7) if (k != j) {
            val m = rows[k][j]
            for (col in j..8) rows[k][col] -= m * row[col]
        }
    }
    val h = DoubleArray(8) { rows[it][8] }
    return PlaneTransform(scale*h[0] + cx*h[6], scale*h[1] + cx*h[7], scale*h[2] + cx,
        scale*h[3] + cy*h[6], scale*h[4] + cy*h[7], scale*h[5] + cy, h[6], h[7])
}

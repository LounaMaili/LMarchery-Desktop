package com.lmarchery.desktop

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clipToBounds
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.input.key.*
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import com.lmarchery.core.model.target.TargetType
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

internal data class PhotoLayer(val bitmap: ImageBitmap, val origin: PhotoPoint, val sample: Int)
internal fun PhotoImage.layer(check: () -> Unit) = PhotoLayer(previewBitmap(pixels, check), origin, sample)

private val overlayInk = Color(0xff7af7ef)

@Composable
internal fun CalibrationCanvas(
    viewport: PhotoViewport, base: PhotoLayer, detail: PhotoLayer?, target: TargetType, alignment: Alignment,
    draft: CalibrationDraft, selected: Landmark, overlay: Boolean, place: (PhotoPoint) -> Unit,
    pan: (Double, Double) -> Unit, zoom: (Double) -> Unit,
) {
    val latest by rememberUpdatedState(viewport)
    val click by rememberUpdatedState(place)
    val drag by rememberUpdatedState(pan)
    val focus = remember { FocusRequester() }
    Canvas(Modifier.fillMaxSize().clipToBounds().background(Color(0xff24282b))
        .semantics { contentDescription = "Photo originale orientée et repères de calibration" }
        .focusRequester(focus).onKeyEvent { event ->
            if (event.type != KeyEventType.KeyDown) return@onKeyEvent false
            val step = if (event.isShiftPressed) 1.0 else 12.0
            when (event.key) {
                Key.DirectionLeft -> drag(step, 0.0)
                Key.DirectionRight -> drag(-step, 0.0)
                Key.DirectionUp -> drag(0.0, step)
                Key.DirectionDown -> drag(0.0, -step)
                Key.Plus, Key.Equals -> zoom(2.0)
                Key.Minus -> zoom(0.5)
                Key.Enter, Key.Spacebar -> click(latest.center)
                else -> return@onKeyEvent false
            }
            true
        }.focusable()
        .pointerInput(Unit) { detectTapGestures { at ->
            focus.requestFocus()
            click(latest.originalAt(PhotoPoint(at.x.toDouble(), at.y.toDouble())))
        } }
        .pointerInput(Unit) { detectDragGestures { change, delta ->
            change.consume()
            drag(delta.x.toDouble(), delta.y.toDouble())
        } }) {
        drawLayer(base, viewport)
        detail?.let { drawLayer(it, viewport) }
        if (overlay && alignment.planeToImage != null) drawProfile(target) { x, y ->
            alignment.planeToImage.project(PhotoPoint(x,y))?.let(viewport::screenAt)?.offset()
        }
        for ((mark, point) in draft.marks) {
            val at = viewport.screenAt(point).offset()
            val color = if (mark in controlMarks) Color.Yellow else Color.White
            drawCircle(Color.Black, 6f, at)
            drawCircle(color, 4f, at, style = Stroke(2f))
            if (mark == selected) drawCircle(overlayInk, 8f, at, style = Stroke(1.5f))
        }
        drawLine(Color.Black, center - Offset(9f,0f), center + Offset(9f,0f), 3f)
        drawLine(Color.Black, center - Offset(0f,9f), center + Offset(0f,9f), 3f)
        drawLine(Color.White, center - Offset(8f,0f), center + Offset(8f,0f), 1f)
        drawLine(Color.White, center - Offset(0f,8f), center + Offset(0f,8f), 1f)
    }
}

private fun PhotoPoint.offset() = Offset(x.toFloat(), y.toFloat())

private fun DrawScope.drawLayer(layer: PhotoLayer, viewport: PhotoViewport) {
    val scale = viewport.scale.toFloat()
    val sample = layer.sample.toFloat()
    withTransform({
        translate(size.width/2, size.height/2)
        scale(scale, scale, Offset.Zero)
        rotate(viewport.turns*90f, Offset.Zero)
        translate((layer.origin.x - viewport.center.x - sample/2).toFloat(),
            (layer.origin.y - viewport.center.y - sample/2).toFloat())
        scale(sample, sample, Offset.Zero)
    }) { drawImage(layer.bitmap) }
}

@Composable
internal fun RectifiedCanvas(bitmap: ImageBitmap?, target: TargetType, overlay: Boolean) {
    Canvas(Modifier.fillMaxSize().background(Color(0xff24282b)).semantics { contentDescription = "Vue redressée du blason" }) {
        if (bitmap == null) return@Canvas
        val side = size.minDimension
        val left = (size.width-side)/2
        val top = (size.height-side)/2
        withTransform({
            translate(left, top)
            scale(side/bitmap.width, side/bitmap.height, Offset.Zero)
        }) { drawImage(bitmap) }
        if (overlay) drawProfile(target) { x, y -> Offset(left + (1+x.toFloat())*side/2, top + (1+y.toFloat())*side/2) }
    }
}

private fun DrawScope.drawProfile(target: TargetType, project: (Double, Double) -> Offset?) {
    fun outline(radius: Double, dashed: Boolean) {
        val path = Path()
        for (index in 0 until 120) {
            val angle = PI * index / 60
            val p = project(radius*cos(angle), radius*sin(angle)) ?: return
            if (index == 0) path.moveTo(p.x, p.y) else path.lineTo(p.x, p.y)
        }
        path.close()
        val dash = if (dashed) PathEffect.dashPathEffect(floatArrayOf(4f,3f)) else null
        drawPath(path, Color.Black.copy(alpha = 0.75f), style = Stroke(2.7f, pathEffect = dash))
        drawPath(path, overlayInk, style = Stroke(1.2f, pathEffect = dash))
    }
    target.zones.forEach { outline(it.outerRadiusNormalized.toDouble(), false) }
    if (target.xRingEnabled) outline(target.innerTenRadiusNormalized.toDouble(), true)
    project(0.0,0.0)?.let { p ->
        drawLine(overlayInk, p-Offset(5f,0f), p+Offset(5f,0f), 2f)
        drawLine(overlayInk, p-Offset(0f,5f), p+Offset(0f,5f), 2f)
    }
}

package com.lmarchery.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment as UiAlignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.input.key.*
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.DialogWindow
import androidx.compose.ui.window.rememberDialogState
import com.lmarchery.core.model.target.TargetType
import java.io.IOException
import java.nio.file.Path
import java.util.Locale
import kotlinx.coroutines.NonCancellable
import kotlinx.coroutines.awaitCancellation
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@Composable
internal fun CalibrationEditor(
    storage: PhotoStorage, photo: PhotoAssociation, orientation: PhotoOrientation, base: PhotoLayer,
    target: TargetType, inspection: Boolean, archivedPoints: List<PhotoPoint>, onClose: () -> Unit, onSaved: (PhotoAssociation) -> Unit,
) {
    val scope = rememberCoroutineScope()
    val original = orientation.size(PixelSize(photo.width, photo.height))
    var draft by remember { mutableStateOf(photo.calibration?.draft ?: CalibrationDraft()) }
    var marks by remember { mutableStateOf(photo.annotations) }
    var selectedMark by remember { mutableStateOf<java.util.UUID?>(null) }
    var showImpacts by remember { mutableStateOf(false) }
    val history = remember { mutableStateListOf<CalibrationDraft>() }
    var mark by remember { mutableStateOf(draft.method.fit.first()) }
    var rectified by remember { mutableStateOf(false) }
    var overlay by remember { mutableStateOf(true) }
    var saving by remember { mutableStateOf(false) }
    var confirmRemoval by remember { mutableStateOf(false) }
    var problem by remember { mutableStateOf<String?>(null) }
    var needsSelection by remember { mutableStateOf(false) }
    var selected by remember { mutableStateOf<Path?>(null) }
    var attempt by remember { mutableIntStateOf(0) }
    var source by remember { mutableStateOf<CalibrationSource?>(null) }
    var imageError by remember { mutableStateOf<String?>(null) }
    val alignment = remember(draft, original) { assessCalibration(draft, original) }

    fun edit(next: CalibrationDraft) {
        if (draft == next) return
        if (history.size == 24) history.removeAt(0)
        history.add(draft)
        draft = next
        problem = null
    }
    fun place(point: PhotoPoint) {
        if (!original.contains(point) || source == null || imageError != null || saving) return
        if (inspection) {
            val selected = marks.find { it.id == selectedMark }
            if (selected == null && marks.size >= MAX_ANNOTATIONS) return
            val revised = PhotoAnnotation(selected?.id ?: java.util.UUID.randomUUID(), photo.id, orientation,
                point, selected?.note.orEmpty(), photo.calibration?.reference())
            marks = if (selected == null) marks + revised else marks.map { if (it.id == selected.id) revised else it }
            selectedMark = revised.id
            return
        }
        val updated = draft.place(mark, point, original)
        edit(updated)
        mark = updated.nextMark(mark)
    }
    fun save(value: CalibrationDraft?) {
        if (saving) return
        saving = true
        scope.launch {
            try {
                onSaved(photoTask { if (inspection) storage.saveAnnotations(photo, marks, it)
                    else storage.saveCalibration(photo, orientation, value, it) })
            } catch (error: IOException) {
                problem = (error as? PhotoProblem)?.message ?: "L’écriture dans l’espace privé a échoué."
            } catch (_: SecurityException) {
                problem = "L’accès à l’espace privé a été refusé."
            } finally { saving = false }
        }
    }

    // The effect owns the handle even if cancellation happens during the dispatcher handoff.
    LaunchedEffect(photo, attempt) {
        var opened: CalibrationSource? = null
        source = null
        imageError = null
        needsSelection = false
        try {
            photoTask { opened = storage.calibrationSource(photo, orientation, selected, it) }
            source = opened
            needsSelection = opened == null
            awaitCancellation()
        } catch (error: IOException) {
            imageError = (error as? PhotoProblem)?.message ?: "Le média est inaccessible."
        } catch (_: SecurityException) {
            imageError = "L’accès au média est refusé."
        } finally {
            withContext(NonCancellable) { photoTask { opened?.close() } }
        }
    }

    DialogWindow(onCloseRequest = { if (!saving) onClose() }, title = if (inspection) "Repères photographiques" else "Calibrer le blason",
        state = rememberDialogState(width = 760.dp, height = 460.dp), onPreviewKeyEvent = { event ->
            if (event.type == KeyEventType.KeyDown && event.key == Key.Escape && !saving) {
                onClose()
                true
            } else false
        }) {
        DesktopTheme {
            Surface(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    Row(verticalAlignment = UiAlignment.CenterVertically) {
                        Text(target.name + " · Ø " + target.diameterCm + " cm (archive)", Modifier.weight(1f),
                            style = MaterialTheme.typography.titleMedium)
                        Text(alignment.quality.label, style = MaterialTheme.typography.titleSmall)
                    }
                    val active = source
                    if (active == null || imageError != null) {
                        Column(Modifier.weight(1f), verticalArrangement = Arrangement.Center) {
                            Text(imageError ?: if (needsSelection) "Sélectionnez l’original pour lire ses régions sur ce support."
                                else "Vérification des octets de la photo…")
                            if (needsSelection || imageError != null) {
                                Button(onClick = { scope.launch {
                                    selectPhoto(window, "Vérifier l’original pour la calibration")?.let {
                                        selected = it
                                        attempt++
                                    }
                                } }) { Text("Sélectionner l’original…") }
                            }
                        }
                    } else {
                        Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            CalibrationViews(Modifier.weight(1f), active, base, original, target, draft, alignment,
                                mark, rectified, overlay, ::place, onError = { imageError = it },
                                rotate = { edit(draft.rotate()) }, inspection = if (inspection) PhotoOverlay(
                                    marks, selectedMark, if (showImpacts && alignment.quality == CalibrationQuality.CHECKED)
                                        archivedPoints else emptyList()) else null)
                            Column(Modifier.width(225.dp).fillMaxHeight().verticalScroll(rememberScrollState()),
                                verticalArrangement = Arrangement.spacedBy(4.dp)) {
                                if (inspection) {
                                    AnnotationPanel(marks, selectedMark, { selectedMark = it }, { marks = it },
                                        photo.calibration, archivedPoints.size, showImpacts, { showImpacts = it }, rectified)
                                } else {
                                    SelectMenu("Méthode", draft.method, CalibrationMethod.entries,
                                        { if (it == CalibrationMethod.FRONTAL) "De face" else "Perspective" }) { method ->
                                        if (method != draft.method) {
                                            edit(CalibrationDraft(method, draft.turns))
                                            mark = method.fit.first()
                                            rectified = false
                                        }
                                    }
                                    if (draft.method == CalibrationMethod.PERSPECTIVE) {
                                        Text("Carré matérialisé dans le plan, centré, aligné sur les axes et de côté égal au diamètre du blason.",
                                            style = MaterialTheme.typography.bodySmall)
                                        Row(verticalAlignment = UiAlignment.CenterVertically) {
                                            Checkbox(draft.identifiedSquare, { edit(draft.copy(identifiedSquare = it)) })
                                            Text("Quatre coins identifiés", style = MaterialTheme.typography.bodySmall)
                                        }
                                    } else Text("Placez le centre puis le bord extérieur droit sur l’axe +x.",
                                        style = MaterialTheme.typography.bodySmall)
                                    SelectMenu("Repère", mark, draft.landmarks, { it.label + if (it in draft.marks) " ✓" else "" }) { mark = it }
                                    Text("Cliquez la marque sur l’original. Glissez pour déplacer la vue.",
                                        style = MaterialTheme.typography.bodySmall)
                                    Text(alignment.message, style = MaterialTheme.typography.bodySmall)
                                    alignment.maxError?.takeIf { it.isFinite() }?.let {
                                        Text("Écart maximal · %.2f %% du rayon".format(Locale.FRANCE, 100*it),
                                            style = MaterialTheme.typography.bodySmall)
                                    }
                                    TextButton(enabled = history.isNotEmpty(), onClick = {
                                        draft = history.removeAt(history.lastIndex)
                                        mark = draft.method.fit.first()
                                        rectified = false
                                    }) { Text("Annuler la dernière édition") }
                                    if (photo.calibration != null) TextButton(onClick = { confirmRemoval = true }) {
                                        Text("Retirer la calibration…")
                                    }
                                }
                            }
                        }
                    }
                    problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (confirmRemoval) {
                        Row(verticalAlignment = UiAlignment.CenterVertically) {
                            Text("Retirer la calibration de cette photo ?", Modifier.weight(1f))
                            TextButton(onClick = { confirmRemoval = false }) { Text("Garder") }
                            Button(enabled = !saving, onClick = { save(null) }) { Text("Confirmer le retrait") }
                        }
                    } else Row(Modifier.fillMaxWidth(), verticalAlignment = UiAlignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        TextButton(enabled = active != null && alignment.planeToImage != null, onClick = { rectified = !rectified }) {
                            Text(if (rectified) "Vue originale" else "Vue redressée")
                        }
                        TextButton(onClick = { overlay = !overlay }) { Text(if (overlay) "Masquer le profil" else "Afficher le profil") }
                        Spacer(Modifier.weight(1f))
                        TextButton(enabled = !saving, onClick = onClose) { Text("Annuler") }
                        Button(enabled = active != null && imageError == null && !saving && (if (inspection) marks != photo.annotations else alignment.canSave && draft.marks.isNotEmpty()),
                            onClick = { save(draft) }) { Text("Enregistrer") }
                    }
                }
            }
        }
    }
}

@Composable
internal fun <T> SelectMenu(label: String, value: T, options: List<T>, name: (T) -> String, select: (T) -> Unit) {
    var expanded by remember { mutableStateOf(false) }
    Box {
        OutlinedButton(onClick = { expanded = true }, modifier = Modifier.fillMaxWidth()) {
            Text(label + " · " + name(value))
        }
        DropdownMenu(expanded = expanded, onDismissRequest = { expanded = false }) {
            for (option in options) DropdownMenuItem(text = { Text(name(option)) }, onClick = { expanded = false; select(option) })
        }
    }
}

@Composable
internal fun CalibrationViews(
    modifier: Modifier, source: CalibrationSource, base: PhotoLayer, size: PixelSize, target: TargetType,
    draft: CalibrationDraft, alignment: Alignment, mark: Landmark, rectified: Boolean, overlay: Boolean,
    place: (PhotoPoint) -> Unit, onError: (String) -> Unit, rotate: () -> Unit, inspection: PhotoOverlay? = null,
) {
    val initial = PhotoPoint((size.width-1)/2.0, (size.height-1)/2.0)
    var center by remember { mutableStateOf(initial) }
    var zoom by remember { mutableDoubleStateOf(1.0) }
    var screen by remember { mutableStateOf(PixelSize(1,1)) }
    val view = PhotoViewport(size, screen, center, zoom, draft.turns)
    val transform = alignment.planeToImage
    val corrected = rectified && transform != null
    val region = when {
        corrected -> rectificationRegion(transform!!, size)
        zoom > 1.0 -> view.region()
        else -> null
    }
    var detail by remember(source, region, corrected) { mutableStateOf<PhotoLayer?>(null) }
    // Keep one verified 512 px result across view changes. A new source or fit invalidates it immediately.
    var result by remember(source, transform) { mutableStateOf<ImageBitmap?>(null) }
    val requestTransform = if (corrected) transform else null
    var loading by remember(source, region, corrected, requestTransform) { mutableStateOf(false) }
    LaunchedEffect(source, region, corrected, requestTransform) {
        if (region == null || (corrected && result != null)) return@LaunchedEffect
        loading = true
        try {
            delay(140)
            photoTask { check ->
                val tile = source.region(region, check)
                if (corrected) null to previewBitmap(rectifyPhoto(tile, transform!!, checkpoint = check), check)
                else tile.layer(check) to null
            }.let { (layer, square) ->
                if (corrected) result = square else detail = layer
            }
        } catch (error: IOException) {
            onError((error as? PhotoProblem)?.message ?: "La région ne peut pas être lue.")
        } catch (_: SecurityException) {
            onError("L’accès à la région est refusé.")
        } finally { loading = false }
    }
    fun zoomBy(factor: Double) {
        zoom = (zoom*factor).coerceIn(1.0,32.0)
        if (zoom == 1.0) center = initial
    }
    Column(modifier.fillMaxHeight()) {
        Box(Modifier.weight(1f).fillMaxWidth().onSizeChanged {
            if (it.width > 0 && it.height > 0) screen = PixelSize(it.width,it.height)
        }) {
            if (corrected) RectifiedCanvas(result,target,overlay,inspection,alignment,size)
            else CalibrationCanvas(view,base,detail,target,alignment,draft,mark,overlay,place,
                { dx, dy -> center = view.copy(center = center).panBy(dx,dy) }, ::zoomBy,inspection)
            if (loading) LinearProgressIndicator(Modifier.fillMaxWidth().align(UiAlignment.BottomCenter))
        }
        Row(verticalAlignment = UiAlignment.CenterVertically) {
            TextButton(enabled = !corrected && zoom > 1, onClick = { zoomBy(.5) }) { Text("−") }
            Text("${zoom.toInt()}×")
            TextButton(enabled = !corrected && zoom < 32, onClick = { zoomBy(2.0) }) { Text("+") }
            if (inspection == null) TextButton(enabled = !corrected, onClick = rotate) { Text("Tourner 90°") }
        }
    }
}

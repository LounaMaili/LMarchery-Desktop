package com.lmarchery.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import com.lmarchery.core.model.target.TargetType
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import java.util.UUID
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import kotlinx.coroutines.isActive
import kotlinx.coroutines.Job
import java.awt.Component
import java.io.IOException
import java.nio.file.Path
import java.nio.file.InvalidPathException
import javax.swing.JFileChooser
import javax.swing.filechooser.FileNameExtensionFilter
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.swing.Swing
import kotlinx.coroutines.withContext

private val photoDispatcher = Dispatchers.IO.limitedParallelism(1)

private data class PhotoPresentation(
    val association: PhotoAssociation?,
    val layer: PhotoLayer?,
    val problem: String?,
    val pendingCleanup: Int,
    val notice: String? = null,
    val orientation: PhotoOrientation = PhotoOrientation.NORMAL,
)

internal suspend fun <T> photoTask(work: (() -> Unit) -> T): T = withContext(photoDispatcher) {
    val context = currentCoroutineContext()
    work { context.ensureActive() }
}

private suspend fun presentPhoto(work: (() -> Unit) -> EndPhoto): PhotoPresentation = photoTask { checkpoint ->
    val photo = work(checkpoint)
    checkpoint()
    PhotoPresentation(photo.association, photo.image?.layer(checkpoint), photo.problem, photo.pendingCleanup,
        orientation = photo.image?.orientation ?: PhotoOrientation.NORMAL)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotoDialog(
    parent: Component,
    subject: PhotoEnd,
    archive: String,
    endIndex: Int,
    target: TargetType,
    archivedPoints: List<PhotoPoint>,
    close: () -> Unit,
) {
    val storage = remember { defaultPhotoStorage() }
    val scope = rememberCoroutineScope()
    var shown by remember(subject) { mutableStateOf<PhotoPresentation?>(null) }
    var views by remember(subject) { mutableStateOf(emptyList<PhotoAssociation>()) }
    var selectedId by remember(subject) { mutableStateOf<UUID?>(null) }
    var loading by remember(subject) { mutableStateOf<Job?>(null) }
    var adding by remember(subject) { mutableStateOf(false) }
    var selecting by remember(subject) { mutableStateOf(false) }
    var annotating by remember(subject) { mutableStateOf(false) }
    var problem by remember(subject) { mutableStateOf<String?>(null) }
    var busy by remember(subject) { mutableStateOf(true) }
    var editing by remember(subject) { mutableStateOf(false) }
    var confirmingRemoval by remember(subject) { mutableStateOf(false) }

    suspend fun update(action: suspend () -> PhotoPresentation?) {
        busy = true
        problem = null
        try {
            action()?.let { result ->
                val available = photoTask { storage.views(subject) }
                views = available
                selectedId = result.association?.id
                shown = result
            }
        } catch (error: PhotoProblem) {
            problem = error.message
        } catch (_: IOException) {
            problem = "L’espace photo est inaccessible ou l’écriture a échoué. Vérifiez les droits et l’espace disque."
        } catch (_: SecurityException) {
            problem = "L’accès à l’espace photo est refusé."
        } catch (_: InvalidPathException) {
            problem = "Le chemin choisi est invalide."
        } finally {
            if (currentCoroutineContext().isActive) busy = false
        }
    }

    LaunchedEffect(subject) {
        update {
            val available = photoTask { storage.views(subject) }
            val initial = available.firstOrNull { it.role == PhotoRole.AFTER } ?: available.firstOrNull()
            presentPhoto { storage.read(subject, initial?.id, it) }
        }
    }

    fun show(view: PhotoAssociation) {
        loading?.cancel()
        selectedId = view.id
        confirmingRemoval = false
        shown = null
        loading = scope.launch { update { presentPhoto { storage.read(subject, view.id, it) } } }
    }

    fun choose(previous: PhotoAssociation?, role: PhotoRole = PhotoRole.AFTER) = scope.launch {
        update {
            val file = selectPhoto(parent, if (previous == null) "Ajouter une photo" else "Retrouver la photo")
            if (file == null) null else presentPhoto { checkpoint ->
                if (previous == null) storage.attach(subject, role, file, checkpoint)
                else storage.recover(previous, file, checkpoint)
            }
        }
    }

    val editingPhoto = shown
    val association = editingPhoto?.association
    if ((editing || annotating) && editingPhoto?.layer != null && association != null) {
        CalibrationEditor(storage, association, editingPhoto.orientation, editingPhoto.layer, target,
            inspection = annotating, archivedPoints = archivedPoints,
            onClose = { editing = false; annotating = false },
            onSaved = { updated ->
                shown = editingPhoto.copy(association = updated,
                    notice = if (annotating) "Repères photographiques enregistrés."
                    else if (updated.calibration == null) "Calibration retirée. La photo est conservée."
                    else "Calibration enregistrée · " + updated.calibration.quality.label)
                views = views.map { if (it.id == updated.id) updated else it }
                editing = false
                annotating = false
            })
        return
    }

    Dialog(onDismissRequest = close) {
        Surface(
            modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth().height(500.dp),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Photos de la volée $endIndex", style = MaterialTheme.typography.titleLarge)
                Text(archive, style = MaterialTheme.typography.bodySmall)
                Box(Modifier.fillMaxWidth().height(4.dp)) { if (busy) LinearProgressIndicator(Modifier.fillMaxWidth()) }
                val current = shown
                val link = current?.association
                if (!confirmingRemoval) Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    val position = views.indexOfFirst { it.id == selectedId }
                    val canChoose = !busy || loading?.isActive == true
                    if (views.size > 1) {
                        IconButton(enabled = canChoose && position > 0, onClick = { show(views[position - 1]) },
                            modifier = Modifier.width(32.dp).semantics { contentDescription = "Vue précédente" }) { Text("‹") }
                    }
                    if (views.isNotEmpty()) Box(Modifier.weight(1f)) {
                        OutlinedButton(onClick = { selecting = true }, enabled = canChoose) {
                            Text(views.getOrNull(position)?.let { "${position + 1}/${views.size} · ${it.role.label}" }
                                ?: "Choisir la vue")
                        }
                        DropdownMenu(selecting, { selecting = false }) {
                            views.forEachIndexed { index, view ->
                                DropdownMenuItem(text = { Text("${index + 1} · ${view.role.label}") }, onClick = {
                                    selecting = false
                                    show(view)
                                })
                            }
                            if (link != null && views.size > 1) {
                                HorizontalDivider()
                                for (direction in listOf(-1, 1)) DropdownMenuItem(
                                    text = { Text(if (direction < 0) "Avancer dans la liste" else "Reculer dans la liste") },
                                    enabled = !busy && position + direction in views.indices, onClick = {
                                        selecting = false
                                        scope.launch { update {
                                            photoTask { storage.moveView(views, link.id, direction, it) }
                                            current
                                        } }
                                    })
                            }
                        }
                    }
                    if (views.size > 1) {
                        IconButton(enabled = canChoose && position >= 0 && position < views.lastIndex,
                            onClick = { show(views[position + 1]) },
                            modifier = Modifier.width(32.dp).semantics { contentDescription = "Vue suivante" }) { Text("›") }
                    }
                    Box {
                        Button(enabled = !busy, onClick = { adding = true }) { Text("Ajouter…") }
                        DropdownMenu(adding, { adding = false }) {
                            for (role in PhotoRole.entries) DropdownMenuItem(text = { Text(role.label) },
                                enabled = role == PhotoRole.ADDITIONAL || views.none { it.role == role },
                                onClick = { adding = false; choose(null, role) })
                        }
                    }
                }
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (current != null && link == null) Text("Aucune photo associée.")
                    if (link != null) {
                        link.calibration?.let { Text("Calibration · " + it.quality.label + " · révision " + it.revision) }
                        Text("${link.annotations.size} repère(s) · ${link.format.name} · ${link.width} × ${link.height}")
                        current.layer?.bitmap?.let { bitmap ->
                            Image(bitmap, "Aperçu de la photo associée",
                                Modifier.fillMaxWidth().heightIn(max = 190.dp).aspectRatio(
                                    bitmap.width.toFloat() / bitmap.height, matchHeightConstraintsFirst = true),
                                contentScale = ContentScale.Fit)
                        }
                    }
                    current?.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    current?.notice?.let { Text(it) }
                    if (current != null && current.pendingCleanup > 0) {
                        val count = current.pendingCleanup
                        val remaining = if (count == 1) "1 fichier résiduel" else "$count fichiers résiduels"
                        Text(
                            "Nettoyage nécessaire · $remaining dans l’espace photo.",
                            color = MaterialTheme.colorScheme.error,
                        )
                    }
                    if (confirmingRemoval) Text("Retirer la photo de cette volée et supprimer sa copie locale ?")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (confirmingRemoval && link != null) {
                        Button(enabled = !busy, onClick = {
                            confirmingRemoval = false
                            scope.launch {
                                update {
                                    val removal = photoTask { checkpoint -> storage.remove(link, checkpoint) }
                                    val notice = when (removal.copyRemoval) {
                                        PhotoCopyRemoval.DELETED -> "Association retirée et copie locale supprimée."
                                        PhotoCopyRemoval.ALREADY_ABSENT -> "Association retirée. La copie locale était déjà absente."
                                        PhotoCopyRemoval.PENDING -> "Association retirée. La copie locale reste à supprimer."
                                    }
                                    val next = photoTask { storage.views(subject) }.firstOrNull()
                                    presentPhoto { storage.read(subject, next?.id, it) }.copy(notice = notice)
                                }
                            }
                        }) { Text("Confirmer le retrait") }
                        TextButton(onClick = { confirmingRemoval = false }) { Text("Annuler") }
                    } else {
                        if (link != null) {
                            if (current.layer == null) {
                                Button(enabled = !busy, onClick = { choose(link) }) { Text("Retrouver la photo…") }
                            }
                            if (current.layer != null) {
                                Button(enabled = !busy, onClick = { annotating = true }) { Text("Annoter / consulter") }
                                OutlinedButton(enabled = !busy, onClick = { editing = true }) { Text("Calibrer le blason") }
                            }
                            TextButton(enabled = !busy, onClick = { confirmingRemoval = true }) { Text("Retirer l’association") }
                        }
                        if (current != null && current.pendingCleanup > 0) {
                            TextButton(enabled = !busy, onClick = {
                                scope.launch {
                                    update {
                                        val remaining = photoTask { checkpoint -> storage.retryCleanup(checkpoint) }
                                        val notice = if (remaining == 0) "Nettoyage de l’espace photo terminé."
                                            else "Certains fichiers n’ont pas pu être supprimés."
                                        current.copy(pendingCleanup = remaining, notice = notice)
                                    }
                                }
                            }) { Text("Réessayer le nettoyage") }
                        }
                    }
                    TextButton(onClick = close) { Text(if (busy) "Fermer la vue" else "Fermer") }
                }
            }
        }
    }
}


internal suspend fun selectPhoto(parent: Component, title: String): Path? = withContext(Dispatchers.Swing) {
    val chooser = JFileChooser().apply {
        dialogTitle = title
        fileFilter = FileNameExtensionFilter("Images JPEG ou PNG", "jpg", "jpeg", "png")
        fileSelectionMode = JFileChooser.FILES_ONLY
        isMultiSelectionEnabled = false
    }
    if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.toPath() else null
}


internal val PhotoRole.label get() = when (this) {
    PhotoRole.AFTER -> "Après · principale"
    PhotoRole.BEFORE -> "Avant la volée"
    PhotoRole.ADDITIONAL -> "Vue complémentaire"
}

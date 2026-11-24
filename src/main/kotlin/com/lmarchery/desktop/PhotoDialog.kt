package com.lmarchery.desktop

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import java.awt.Component
import java.io.IOException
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
    val bitmap: ImageBitmap?,
    val problem: String?,
)

private suspend fun presentPhoto(work: (() -> Unit) -> EndPhoto): PhotoPresentation = withContext(photoDispatcher) {
    val context = currentCoroutineContext()
    val photo = work { context.ensureActive() }
    context.ensureActive()
    PhotoPresentation(photo.association, photo.image?.pixels?.toComposeImageBitmap(), photo.problem)
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PhotoDialog(
    parent: Component,
    subject: PhotoEnd,
    archive: String,
    endIndex: Int,
    close: () -> Unit,
) {
    val storage = remember { defaultPhotoStorage() }
    val scope = rememberCoroutineScope()
    var shown by remember(subject) { mutableStateOf<PhotoPresentation?>(null) }
    var problem by remember(subject) { mutableStateOf<String?>(null) }
    var busy by remember(subject) { mutableStateOf(true) }
    var confirmingRemoval by remember(subject) { mutableStateOf(false) }

    suspend fun update(action: suspend () -> PhotoPresentation?) {
        busy = true
        problem = null
        try {
            action()?.let { shown = it }
        } catch (error: PhotoProblem) {
            problem = error.message
        } catch (_: IOException) {
            problem = "L’espace photo est inaccessible ou l’écriture a échoué. Vérifiez les droits et l’espace disque."
        } catch (_: SecurityException) {
            problem = "L’accès à l’espace photo est refusé."
        } catch (_: InvalidPathException) {
            problem = "Le chemin choisi est invalide."
        } finally {
            busy = false
        }
    }

    LaunchedEffect(subject) {
        update { presentPhoto { checkpoint -> storage.read(subject, checkpoint) } }
    }

    fun choose(previous: PhotoAssociation?) = scope.launch {
        update {
            val file = withContext(Dispatchers.Swing) {
                val chooser = JFileChooser().apply {
                    dialogTitle = if (previous == null) "Ajouter une photo" else "Retrouver la photo"
                    fileFilter = FileNameExtensionFilter("Images JPEG ou PNG", "jpg", "jpeg", "png")
                    fileSelectionMode = JFileChooser.FILES_ONLY
                    isMultiSelectionEnabled = false
                }
                if (chooser.showOpenDialog(parent) == JFileChooser.APPROVE_OPTION) chooser.selectedFile.toPath() else null
            }
            if (file == null) null else presentPhoto { checkpoint ->
                if (previous == null) storage.attach(subject, file, checkpoint)
                else storage.recover(previous, file, checkpoint)
            }
        }
    }

    Dialog(onDismissRequest = close) {
        Surface(
            modifier = Modifier.widthIn(max = 620.dp).fillMaxWidth(),
            shape = MaterialTheme.shapes.large,
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Photo de la volée $endIndex", style = MaterialTheme.typography.titleLarge)
                Text(archive, style = MaterialTheme.typography.bodySmall)
                if (busy) LinearProgressIndicator(Modifier.fillMaxWidth())
                val current = shown
                val link = current?.association
                Column(Modifier.weight(1f, fill = false).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (current != null && link == null) Text("Aucune photo associée.")
                    if (link != null) {
                        Text("Après la volée · ${link.format.name} · ${link.width} × ${link.height}")
                        current.bitmap?.let { bitmap ->
                            Image(bitmap, "Aperçu de la photo associée",
                                Modifier.fillMaxWidth().heightIn(max = 260.dp).aspectRatio(
                                    bitmap.width.toFloat() / bitmap.height, matchHeightConstraintsFirst = true),
                                contentScale = ContentScale.Fit)
                        }
                    }
                    current?.problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    problem?.let { Text(it, color = MaterialTheme.colorScheme.error) }
                    if (confirmingRemoval) Text("Retirer la photo de cette volée et supprimer sa copie locale ?")
                }
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    if (confirmingRemoval && link != null) {
                        Button(enabled = !busy, onClick = {
                            confirmingRemoval = false
                            scope.launch {
                                update {
                                    presentPhoto { checkpoint ->
                                        storage.remove(link, checkpoint)
                                        EndPhoto(null)
                                    }
                                }
                            }
                        }) { Text("Confirmer le retrait") }
                        TextButton(onClick = { confirmingRemoval = false }) { Text("Annuler") }
                    } else {
                        if (current != null && link == null) {
                            Button(enabled = !busy, onClick = { choose(null) }) { Text("Ajouter une photo…") }
                        }
                        if (link != null) {
                            if (current.bitmap == null) {
                                Button(enabled = !busy, onClick = { choose(link) }) { Text("Retrouver la photo…") }
                            }
                            TextButton(enabled = !busy, onClick = { confirmingRemoval = true }) { Text("Retirer l’association") }
                        }
                    }
                    TextButton(onClick = close) { Text(if (busy) "Fermer la vue" else "Fermer") }
                }
            }
        }
    }
}

package com.lmarchery.desktop

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import java.util.UUID

@Composable
internal fun AnnotationPanel(
    marks: List<PhotoAnnotation>, selected: UUID?, select: (UUID?) -> Unit, update: (List<PhotoAnnotation>) -> Unit,
    calibration: StoredCalibration?, count: Int, impacts: Boolean, toggle: (Boolean) -> Unit, rectified: Boolean,
) {
    val mark = marks.find { it.id == selected }
    SelectMenu("Repère", selected, listOf(null) + marks.map { it.id }, { id ->
        if (id == null) "Nouveau" else "n° ${marks.indexOfFirst { it.id == id } + 1}"
    }, select)
    Text(if (rectified) "Revenez à l’original pour placer un repère."
        else if (mark != null) "Cliquez pour déplacer le repère choisi."
        else if (marks.size >= MAX_ANNOTATIONS) "Limite de $MAX_ANNOTATIONS repères atteinte."
        else "Cliquez sur la photo pour placer un repère.",
        style = MaterialTheme.typography.bodySmall)
    if (mark != null) {
        OutlinedTextField(mark.note, { value ->
            if (value.length <= MAX_NOTE) update(marks.map { if (it.id == mark.id) mark.copy(note = value) else it })
        }, singleLine = true, label = { Text("Note facultative") }, modifier = Modifier.fillMaxWidth())
        Text(when {
            mark.reference == null -> "Placée sans calibration"
            mark.reference != calibration?.reference() -> "Calibration antérieure · révision ${mark.reference.revision}"
            else -> "Révision de placement · ${mark.reference.revision}"
        }, style = MaterialTheme.typography.bodySmall)
        Row {
            TextButton(onClick = { select(null) }) { Text("Nouveau") }
            TextButton(onClick = { update(marks - mark); select(null) }) { Text("Retirer") }
        }
    }
    HorizontalDivider()
    Text("Ronds orange · repères humains\nAnneaux turquoise · profil", style = MaterialTheme.typography.bodySmall)
    val available = calibration?.quality == CalibrationQuality.CHECKED && count > 0
    Row(verticalAlignment = Alignment.CenterVertically) {
        Checkbox(impacts, toggle, enabled = available)
        Text("Carrés verts · impacts actifs ($count)", style = MaterialTheme.typography.bodySmall)
    }
    if (!available) Text(if (count == 0) "Aucun impact actif archivé."
        else "La superposition exige une calibration contrôlée.", style = MaterialTheme.typography.bodySmall)
}

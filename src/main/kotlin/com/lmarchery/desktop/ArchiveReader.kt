package com.lmarchery.desktop

import com.lmarchery.core.export.ArchiveDocumentDecoder
import com.lmarchery.core.export.ArchiveDocumentRead
import com.lmarchery.core.export.JsonLimits
import com.lmarchery.core.model.equipment.ArrowSet
import com.lmarchery.core.model.equipment.Bow
import com.lmarchery.core.model.session.Session
import com.lmarchery.core.scoring.archive.TargetProfileSnapshot
import com.lmarchery.core.scoring.configured.ConfiguredSession
import com.lmarchery.core.scoring.mixed.MixedScoringException
import java.io.IOException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.Path

internal sealed interface OpenArchiveResult {
    data class Opened(val archive: OpenedArchive) : OpenArchiveResult
    data class Rejected(val message: String, val code: String, val path: String? = null, val detail: String? = null) :
        OpenArchiveResult
}

internal class ArchiveReader(private val decoder: ArchiveDocumentDecoder = ArchiveDocumentDecoder()) {
    fun open(file: Path, otherFile: Path? = null): OpenArchiveResult {
        val source: Path
        val limit = JsonLimits().maxBytes
        val bytes = try {
            source = file.toAbsolutePath()
            if (!Files.isRegularFile(file, NOFOLLOW_LINKS)) {
                return OpenArchiveResult.Rejected("Choisissez un fichier de sauvegarde ordinaire.", "FILE_TYPE")
            }
            if (otherFile != null && (source == otherFile || sameAvailableFile(source, otherFile))) {
                return OpenArchiveResult.Rejected("Ce fichier est déjà ouvert dans l’autre archive.", "FILE_ALREADY_OPEN")
            }
            Files.newInputStream(file, NOFOLLOW_LINKS).use { it.readNBytes(limit + 1) }
        } catch (_: IOException) {
            return OpenArchiveResult.Rejected("Impossible de lire le fichier choisi.", "FILE_READ")
        } catch (_: SecurityException) {
            return OpenArchiveResult.Rejected("Accès au fichier refusé.", "FILE_ACCESS")
        }
        if (bytes.size > limit) {
            return OpenArchiveResult.Rejected("Le fichier dépasse la limite de 16 Mio.", "LIMIT")
        }
        return when (val document = decoder.decode(bytes)) {
            is ArchiveDocumentRead.Rejected -> document.toDiagnostic()
            else -> OpenArchiveResult.Opened(OpenedArchive(source, document, bytes.sha256(), bytes.size))
        }
    }

    private fun sameAvailableFile(first: Path, second: Path): Boolean = try {
        Files.isSameFile(first, second)
    } catch (_: IOException) {
        // The other snapshot remains available even if its original file has moved.
        false
    } catch (_: SecurityException) {
        false
    }
}

private fun ArchiveDocumentRead.Rejected.toDiagnostic() = OpenArchiveResult.Rejected(
    message = when (code) {
        "UNSUPPORTED_VERSION" -> "Cette version de sauvegarde n’est pas prise en charge."
        "LIMIT" -> "La sauvegarde dépasse une limite de lecture."
        "DUPLICATE_KEY" -> "La sauvegarde contient un champ en double."
        "INVALID_JSON" -> "Le document JSON est invalide ou incomplet."
        else -> "La sauvegarde a été refusée. Vérifiez le diagnostic ci-dessous."
    },
    code = code,
    path = path,
    detail = detail,
)

/** The accepted graph remains in its original version. Views hold references to its immutable values. */
internal class OpenedArchive(
    val path: Path,
    val document: ArchiveDocumentRead,
    private val fingerprint: String,
    private val length: Int,
) {
    val filename: String get() = path.fileName.toString()
    val version: Int
    val sessions: List<SessionSource>
    val catalog: EquipmentCatalog?
    val entries: List<ArchiveSession> by lazy { sessions.map { ArchiveSession(this, it) } }
    private val analyses = LinkedHashMap<String, Result<SessionAnalysis>>(3, 0.75f, true)

    fun photoEnd(session: String, end: String) =
        PhotoEnd(fingerprint, length, version, java.util.UUID.fromString(session), java.util.UUID.fromString(end))

    /** Called off the UI thread. Cache only the two most recently inspected sessions in this snapshot. */
    @Synchronized
    fun analysis(source: SessionSource): Result<SessionAnalysis> {
        val id = source.header.uuid
        analyses[id]?.let { return it }
        val result = try { Result.success(analyzeSession(source)) }
        catch (error: MixedScoringException) { Result.failure(error) }
        if (analyses.size == 2) analyses.remove(analyses.keys.first())
        analyses[id] = result
        return result
    }

    init {
        when (document) {
            is ArchiveDocumentRead.V1 -> {
                version = 1
                sessions = legacySources(document.archive.sessions, document.archive.profiles)
                catalog = null
            }
            is ArchiveDocumentRead.V2 -> {
                version = 2
                sessions = legacySources(document.archive.sessions, document.archive.profiles)
                catalog = EquipmentCatalog(document.archive.bows, document.archive.arrowSets)
            }
            is ArchiveDocumentRead.V3 -> {
                version = 3
                sessions = document.archive.sessions.map(SessionSource::Configured)
                catalog = EquipmentCatalog(document.archive.bows, document.archive.arrowSets)
            }
            is ArchiveDocumentRead.V4 -> {
                version = 4
                sessions = document.archive.sessions.map(SessionSource::Configured)
                catalog = EquipmentCatalog(document.archive.bows, document.archive.arrowSets)
            }
            is ArchiveDocumentRead.Rejected -> error("Un document rejeté ne peut pas être consulté.")
        }
    }
}

private fun legacySources(sessions: List<Session>, profiles: List<TargetProfileSnapshot>): List<SessionSource> {
    val profilesById = profiles.associateBy { checkNotNull(it.definition).uuid }
    return sessions.map { SessionSource.Legacy(it, profilesById.getValue(it.targetType.uuid)) }
}

internal class EquipmentCatalog(val bows: List<Bow>, val arrowSets: List<ArrowSet>) {
    private val bowNames = bows.associate { it.uuid to it.name }
    private val arrowSetNames = arrowSets.associate { it.uuid to it.name }

    fun bowName(uuid: String) = bowNames[uuid]
    fun arrowSetName(uuid: String) = arrowSetNames[uuid]
}

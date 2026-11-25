package com.lmarchery.desktop

import java.io.ByteArrayOutputStream
import java.io.DataInputStream
import java.io.DataOutputStream
import java.io.IOException
import java.nio.ByteBuffer
import java.nio.channels.Channels
import java.nio.channels.OverlappingFileLockException
import java.nio.file.NoSuchFileException
import java.nio.file.Path
import java.nio.file.StandardOpenOption.*
import java.time.Instant
import java.util.Locale
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap

internal data class PhotoEnd(val archiveHash: String, val archiveSize: Int, val archiveVersion: Int, val session: UUID, val end: UUID)
internal enum class PhotoRole { AFTER, BEFORE, ADDITIONAL }

internal data class PhotoAssociation(
    val id: UUID,
    val subject: PhotoEnd,
    val mediaId: UUID,
    val fingerprint: PhotoFingerprint,
    val format: PhotoFormat,
    val width: Int,
    val height: Int,
    val added: Instant,
    val role: PhotoRole = PhotoRole.AFTER,
    val calibration: StoredCalibration? = null,
    val annotations: List<PhotoAnnotation> = emptyList(),
) {
    val filename get() = "media-$mediaId.${format.suffix}"
}

internal data class EndPhoto(
    val association: PhotoAssociation?,
    val image: PhotoImage? = null,
    val problem: String? = null,
    val pendingCleanup: Int = 0,
)

internal enum class PhotoCopyRemoval { DELETED, ALREADY_ABSENT, PENDING }
internal data class PhotoRemoval(val copyRemoval: PhotoCopyRemoval, val pendingCleanup: Int)

private const val INDEX_MAGIC = 0x4c4d5033
private const val INDEX_VERSION = 4
private const val INDEX_LIMIT = 2 * 1024 * 1024
private const val RECORD_LIMIT = 4096
private val generationPattern = Regex("index-([1-9][0-9]{0,18})\\.bin")
private val storedMedia = Regex("media-[0-9a-f-]{36}\\.(jpg|png)")
private val temporary = Regex("staged-[0-9a-f-]{36}\\.tmp")
private val activeWorkspaces = ConcurrentHashMap.newKeySet<Path>()

private data class PhotoIndex(val workspace: UUID, val generation: Long, val entries: List<PhotoAssociation>)

internal class PhotoStorage(
    private val root: Path,
    private val quota: Long = 512L * 1024 * 1024,
    private val beforeIndexPublish: () -> Unit = {},
    private val beforeDelete: (String) -> Unit = {},
) {
    fun views(subject: PhotoEnd): List<PhotoAssociation> = locked { files ->
        index(files).entries.filter { it.subject == subject }
    }

    fun read(subject: PhotoEnd, checkpoint: () -> Unit = {}) = read(subject, null, checkpoint)

    fun read(subject: PhotoEnd, id: UUID?, checkpoint: () -> Unit = {}): EndPhoto = locked { files ->
        val index = index(files)
        val pending = cleanupCandidates(files, index).size
        val photo = if (id == null) index.after(subject) else
            index.entries.singleOrNull { it.subject == subject && it.id == id } ?: throw changedAssociation()
        if (photo == null) return@locked EndPhoto(null, pendingCleanup = pending)
        val result = try {
            if (files.attributes(photo.filename).size() != photo.fingerprint.length) {
                throw PhotoProblem("La copie est corrompue. Resélectionnez l’original.")
            }
            if (!files.verifiedAutomaticMediaRead) {
                return@locked EndPhoto(photo,
                    problem = "Resélectionnez l’original pour vérifier et afficher cette photo sur ce support.",
                    pendingCleanup = pending)
            }
            files.open(photo.filename, READ).use { input ->
                EndPhoto(photo, verifiedPhoto(input, photo, null, checkpoint))
            }
        } catch (_: NoSuchFileException) {
            EndPhoto(photo, problem = "La copie manque. Resélectionnez l’original.")
        } catch (error: IOException) {
            EndPhoto(photo, problem = (error as? PhotoProblem)?.message ?: "La copie est inaccessible.")
        }
        result.copy(pendingCleanup = pending)
    }

    fun attach(subject: PhotoEnd, source: Path, checkpoint: () -> Unit = {}): EndPhoto =
        attach(subject, PhotoRole.AFTER, source, checkpoint)

    fun attach(subject: PhotoEnd, role: PhotoRole, source: Path, checkpoint: () -> Unit = {}): EndPhoto =
        save(subject, role, source, null, checkpoint)

    fun recover(previous: PhotoAssociation, source: Path, checkpoint: () -> Unit = {}): EndPhoto =
        save(previous.subject, previous.role, source, previous, checkpoint)

    /** A null result requires explicit file selection on providers without descriptor-relative reopening. */
    fun calibrationSource(expected: PhotoAssociation, orientation: PhotoOrientation, selected: Path? = null,
                          checkpoint: () -> Unit = {}): CalibrationSource? =
        locked { files ->
            if (expected !in index(files).entries) throw changedAssociation()
            val channel = when {
                selected != null -> openSourcePhoto(selected, files.root)
                files.verifiedAutomaticMediaRead -> files.open(expected.filename, READ)
                else -> return@locked null
            }
            try {
                if (channel.size() != expected.fingerprint.length || readPhotoBytes(channel, checkpoint = checkpoint) != expected.fingerprint)
                    throw PhotoProblem("L’empreinte ne correspond pas à la photo associée.")
                CalibrationSource(channel, expected, orientation)
            } catch (error: Throwable) {
                channel.close()
                throw error
            }
        }

    fun saveCalibration(expected: PhotoAssociation, orientation: PhotoOrientation, draft: CalibrationDraft?,
                        checkpoint: () -> Unit = {}): PhotoAssociation = locked { files ->
        val current = index(files)
        if (expected !in current.entries) throw changedAssociation()
        val previous = expected.calibration
        val calibration = draft?.let {
            val result = assessCalibration(it, orientation.size(PixelSize(expected.width, expected.height)))
            if (!result.canSave) throw PhotoProblem(result.message)
            if (previous != null && (previous.orientation != orientation || previous.revision == Long.MAX_VALUE))
                throw PhotoProblem("La révision de calibration ne peut pas être mise à jour.")
            StoredCalibration(previous?.id ?: UUID.randomUUID(), (previous?.revision ?: 0) + 1,
                expected.id, expected.fingerprint.sha256, orientation, it, result.quality)
        }
        val updated = expected.copy(calibration = calibration)
        commit(files, current, current.entries.map { if (it.id == expected.id) updated else it }, checkpoint)
        updated
    }

    fun saveAnnotations(expected: PhotoAssociation, marks: List<PhotoAnnotation>, checkpoint: () -> Unit = {}): PhotoAssociation =
        locked { files ->
            val current = index(files)
            if (expected !in current.entries) throw changedAssociation()
            if (!validAnnotations(expected, marks)) throw PhotoProblem("Repères photographiques invalides.")
            val previous = expected.annotations.associateBy { it.id }
            val reference = expected.calibration?.reference()
            for (mark in marks) {
                val old = previous[mark.id]
                val placed = old == null || old.point != mark.point
                if ((placed && mark.reference != reference) ||
                    (!placed && mark.reference != old?.reference && mark.reference != reference))
                    throw PhotoProblem("La révision de placement du repère est invalide.")
            }
            val updated = expected.copy(annotations = marks.toList())
            commit(files, current, current.entries.map { if (it == expected) updated else it }, checkpoint)
            updated
        }

    fun moveView(expectedOrder: List<PhotoAssociation>, id: UUID, direction: Int, checkpoint: () -> Unit = {}) = locked { files ->
        val current = index(files)
        val photo = expectedOrder.singleOrNull { it.id == id } ?: throw changedAssociation()
        val order = current.entries.filter { it.subject == photo.subject }.toMutableList()
        if (order != expectedOrder) throw changedAssociation()
        val position = order.indexOf(photo)
        if (direction !in listOf(-1, 1) || position + direction !in order.indices) throw changedAssociation()
        java.util.Collections.swap(order, position, position + direction)
        val reordered = order.iterator()
        commit(files, current, current.entries.map { if (it.subject == photo.subject) reordered.next() else it }, checkpoint)
        order.toList()
    }

    fun remove(previous: PhotoAssociation, checkpoint: () -> Unit = {}): PhotoRemoval =
        locked { files ->
            val index = index(files)
            if (previous !in index.entries) {
                throw PhotoProblem("L’association a changé. Rouvrez la vue photo.")
            }
            val cleanup = commit(files, index, index.entries - previous, checkpoint)
            PhotoRemoval(cleanup[previous.filename] ?: PhotoCopyRemoval.ALREADY_ABSENT, cleanup.pendingCount())
        }

    fun retryCleanup(checkpoint: () -> Unit = {}): Int = locked { files ->
        val index = index(files)
        checkpoint()
        clean(files, index).pendingCount()
    }

    private fun save(subject: PhotoEnd, role: PhotoRole, source: Path, expected: PhotoAssociation?, checkpoint: () -> Unit): EndPhoto = locked { files ->
        val index = index(files)
        val previous = expected
        if (previous != null && previous !in index.entries) throw changedAssociation()
        if (previous == null && role != PhotoRole.ADDITIONAL && index.entries.any { it.subject == subject && it.role == role })
            throw PhotoProblem("Une photo occupe déjà ce rôle pour la volée.")
        val stage = stageName()
        var publishedName: String? = null
        var committed = false
        try {
            openSourcePhoto(source, files.root).use { original ->
                clean(files, index)
                val used = usage(files)
                if (original.size() > PHOTO_FILE_LIMIT) throw PhotoProblem("La photo dépasse 32 Mio.")
                if (original.size() > quota - used) throw PhotoProblem("Le quota de l’espace photo est atteint.")
                val (fingerprint, image) = files.open(stage, CREATE_NEW, READ, WRITE).use { staged ->
                    val fingerprint = readPhotoBytes(original, staged, minOf(PHOTO_FILE_LIMIT, quota - used), checkpoint)
                    if (previous != null && fingerprint != previous.fingerprint) {
                        throw PhotoProblem("L’empreinte ne correspond pas à la photo associée.")
                    }
                    val image = decodePhoto(staged, checkpoint = checkpoint)
                    staged.force(true)
                    fingerprint to image
                }
                checkpoint()
                val photo = PhotoAssociation(previous?.id ?: UUID.randomUUID(), subject, UUID.randomUUID(), fingerprint,
                    image.format, image.width, image.height, previous?.added ?: Instant.now(), role, previous?.calibration, previous?.annotations.orEmpty())
                if (previous?.calibration?.orientation?.let { it != image.orientation } == true) throw changedAssociation()
                files.publish(stage, photo.filename)
                publishedName = photo.filename
                val cleanup = commit(files, index, if (previous == null) index.entries + photo else index.entries.map { if (it == previous) photo else it }, checkpoint, reserveNextWrite = true) {
                    committed = true
                }
                EndPhoto(photo, image, pendingCleanup = cleanup.pendingCount())
            }
        } finally {
            discard(files, stage)
            if (!committed) publishedName?.let { discard(files, it) }
        }
    }

    private fun <T> locked(action: (PhotoFiles) -> T): T = PhotoFiles.open(root).use { files ->
        // On POSIX, closing a second channel to the lock file can release the JVM's first lock.
        if (!activeWorkspaces.add(files.root)) throw busyWorkspace()
        try {
            files.open("workspace.lock", WRITE, CREATE).use { channel ->
                val lock = try {
                    channel.tryLock()
                } catch (_: OverlappingFileLockException) {
                    null
                } ?: throw busyWorkspace()
                lock.use {
                    files.scanLocked()
                    action(files)
                }
            }
        } finally {
            activeWorkspaces.remove(files.root)
        }
    }

    private fun index(files: PhotoFiles): PhotoIndex {
        val generation = files.names.mapNotNull { name ->
            generationPattern.matchEntire(name)?.groupValues?.get(1)?.let {
                it.toLongOrNull() ?: throw PhotoProblem("La génération de l’espace photo est invalide.")
            }
        }.maxOrNull() ?: return PhotoIndex(UUID.randomUUID(), 0, emptyList())
        return readIndex(files, generation)
    }

    private fun readIndex(files: PhotoFiles, generation: Long, name: String = "index-$generation.bin"): PhotoIndex {
        try {
            files.open(name, READ).use { channel ->
                if (channel.size() > INDEX_LIMIT) throw PhotoProblem("L’index photo dépasse la taille admise.")
                val input = DataInputStream(Channels.newInputStream(channel))
                val magic = input.readInt()
                val version = input.readInt()
                if (magic != INDEX_MAGIC || version !in 1..INDEX_VERSION) {
                    throw PhotoProblem("Version de l’espace photo non reconnue.")
                }
                val workspace = input.uuid()
                require(input.readLong() == generation)
                val size = input.readInt()
                require(size in 0..RECORD_LIMIT)
                val entries = List(size) {
                    val id = input.uuid()
                    val archiveHash = input.readUTF().also { require(digestPattern.matches(it)) }
                    val archiveSize = input.readInt().also { require(it in 1..16 * 1024 * 1024) }
                    val maxArchiveVersion = if (version >= 4) 8 else 4
                    val archiveVersion = input.readInt().also { require(it in 1..maxArchiveVersion) }
                    val subject = PhotoEnd(archiveHash, archiveSize, archiveVersion, input.uuid(), input.uuid())
                    val mediaId = input.uuid()
                    val photoHash = input.readUTF().also { require(digestPattern.matches(it)) }
                    val length = input.readLong().also { require(it in 1..PHOTO_FILE_LIMIT) }
                    val format = PhotoFormat.valueOf(input.readUTF())
                    val width = input.readInt()
                    val height = input.readInt()
                    require(width in 1..12_000 && height in 1..12_000 && width.toLong() * height <= 48_000_000)
                    val added = Instant.parse(input.readUTF())
                    val role = PhotoRole.valueOf(input.readUTF())
                    val photo = PhotoAssociation(id, subject, mediaId, PhotoFingerprint(photoHash, length), format, width, height, added, role)
                    val calibrated = if (version == 1) photo else photo.copy(calibration = input.calibration(photo))
                    if (version < 3) calibrated else calibrated.copy(annotations = input.annotations(calibrated))
                }
                require(input.read() == -1)
                require(entries.map { it.id }.toSet().size == size && entries.map { it.mediaId }.toSet().size == size)
                val exclusive = entries.filter { it.role != PhotoRole.ADDITIONAL }
                require(exclusive.distinctBy { it.subject to it.role }.size == exclusive.size)
                return PhotoIndex(workspace, generation, entries)
            }
        } catch (error: PhotoProblem) {
            throw error
        } catch (_: IOException) {
            throw PhotoProblem("L’index photo est illisible.")
        } catch (_: IllegalArgumentException) {
            throw PhotoProblem("L’index photo est invalide.")
        } catch (_: java.time.DateTimeException) {
            throw PhotoProblem("L’index photo est invalide.")
        }
    }

    private fun commit(
        files: PhotoFiles,
        current: PhotoIndex,
        entries: List<PhotoAssociation>,
        checkpoint: () -> Unit,
        reserveNextWrite: Boolean = false,
        published: () -> Unit = {},
    ): Map<String, PhotoCopyRemoval> {
        if (entries.size > RECORD_LIMIT || current.generation == Long.MAX_VALUE) {
            throw PhotoProblem("L’espace photo a atteint sa capacité.")
        }
        val next = current.copy(generation = current.generation + 1, entries = entries)
        val bytes = encode(next)
        // Leave room for the next removal even when a growing annotation list dominates the index.
        val oldIndexBytes = if (current.generation == 0L) 0 else files.sizeOnDisk("index-${current.generation}.bin")
        val metadataSpace = if (reserveNextWrite) bytes.size * 2L
            else bytes.size + maxOf(0L, bytes.size - oldIndexBytes)
        if (metadataSpace > quota - usage(files)) throw PhotoProblem("Le quota de l’espace photo est atteint.")
        val stage = stageName()
        try {
            files.open(stage, CREATE_NEW, WRITE).use { out ->
                val buffer = ByteBuffer.wrap(bytes)
                while (buffer.hasRemaining()) out.write(buffer)
                out.force(true)
            }
            if (readIndex(files, next.generation, stage) != next) throw PhotoProblem("La génération préparée est invalide.")
            beforeIndexPublish()
            checkpoint()
            files.publish(stage, "index-${next.generation}.bin")
            // After the atomic move the media belongs to the active generation, even if a reread fails.
            published()
            val reread = readIndex(files, next.generation)
            if (reread != next) throw PhotoProblem("La génération photo publiée n’a pas pu être vérifiée.")
            return clean(files, reread)
        } finally {
            discard(files, stage)
        }
    }

    private fun encode(index: PhotoIndex): ByteArray {
        val bytes = ByteArrayOutputStream()
        DataOutputStream(bytes).use { out ->
            out.writeInt(INDEX_MAGIC)
            // Keep D3c interoperability while every association still refers to V1–V4.
            out.writeInt(if (index.entries.any { it.subject.archiveVersion > 4 }) INDEX_VERSION else 3)
            out.uuid(index.workspace)
            out.writeLong(index.generation)
            out.writeInt(index.entries.size)
            for (entry in index.entries) {
                out.uuid(entry.id)
                out.writeUTF(entry.subject.archiveHash)
                out.writeInt(entry.subject.archiveSize)
                out.writeInt(entry.subject.archiveVersion)
                out.uuid(entry.subject.session)
                out.uuid(entry.subject.end)
                out.uuid(entry.mediaId)
                out.writeUTF(entry.fingerprint.sha256)
                out.writeLong(entry.fingerprint.length)
                out.writeUTF(entry.format.name)
                out.writeInt(entry.width)
                out.writeInt(entry.height)
                out.writeUTF(entry.added.toString())
                out.writeUTF(entry.role.name)
                out.calibration(entry.calibration)
                out.annotations(entry.annotations)
            }
        }
        if (bytes.size() > INDEX_LIMIT) throw PhotoProblem("L’index photo dépasse la taille admise.")
        return bytes.toByteArray()
    }

    private fun cleanupCandidates(files: PhotoFiles, index: PhotoIndex): List<String> {
        val live = index.entries.mapTo(hashSetOf()) { it.filename }
        val currentIndex = "index-${index.generation}.bin"
        return files.names.filter { name ->
            temporary.matches(name) || (storedMedia.matches(name) && name !in live) ||
                (generationPattern.matches(name) && name != currentIndex)
        }
    }

    private fun clean(files: PhotoFiles, index: PhotoIndex): Map<String, PhotoCopyRemoval> =
        cleanupCandidates(files, index).associateWith { discard(files, it) }

    private fun usage(files: PhotoFiles): Long = files.names.asSequence().filter {
        storedMedia.matches(it) || temporary.matches(it) || generationPattern.matches(it)
    }.fold(0L) { count, name ->
        val size = files.sizeOnDisk(name)
        if (size > quota - count) throw PhotoProblem("Le quota de l’espace photo est atteint.")
        count + size
    }

    private fun discard(files: PhotoFiles, name: String): PhotoCopyRemoval {
        if (name !in files.names) return PhotoCopyRemoval.ALREADY_ABSENT
        return try {
            beforeDelete(name)
            files.delete(name)
            PhotoCopyRemoval.DELETED
        } catch (_: NoSuchFileException) {
            files.names.remove(name)
            PhotoCopyRemoval.ALREADY_ABSENT
        } catch (_: IOException) {
            PhotoCopyRemoval.PENDING
        } catch (_: SecurityException) {
            PhotoCopyRemoval.PENDING
        }
    }
}

private fun Map<String, PhotoCopyRemoval>.pendingCount() = values.count { it == PhotoCopyRemoval.PENDING }
private fun PhotoIndex.after(subject: PhotoEnd) = entries.firstOrNull { it.subject == subject && it.role == PhotoRole.AFTER }
private fun changedAssociation() = PhotoProblem("L’association a changé. Rouvrez la vue photo.")
private fun busyWorkspace() = PhotoProblem("L’espace photo est utilisé par une autre instance. Réessayez.")
private fun stageName() = "staged-${UUID.randomUUID()}.tmp"
internal fun DataInputStream.uuid() = UUID(readLong(), readLong())
internal fun DataOutputStream.uuid(id: UUID) {
    writeLong(id.mostSignificantBits)
    writeLong(id.leastSignificantBits)
}

internal fun defaultPhotoStorage(): PhotoStorage {
    val home = Path.of(System.getProperty("user.home"))
    val windows = System.getProperty("os.name").lowercase(Locale.ROOT).startsWith("windows")
    val configured = System.getenv(if (windows) "LOCALAPPDATA" else "XDG_DATA_HOME")
    val base = configured?.let { runCatching { Path.of(it) }.getOrNull() }?.takeIf { it.isAbsolute }
        ?: if (windows) home.resolve("AppData/Local") else home.resolve(".local/share")
    return PhotoStorage(base.resolve("LMarcheryDesktop/photos"))
}

package com.lmarchery.desktop

import java.nio.channels.FileChannel
import java.nio.file.DirectoryStream
import java.nio.file.FileAlreadyExistsException
import java.nio.file.Files
import java.nio.file.LinkOption.NOFOLLOW_LINKS
import java.nio.file.NoSuchFileException
import java.nio.file.OpenOption
import java.nio.file.Path
import java.nio.file.SecureDirectoryStream
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardOpenOption.*
import java.nio.file.attribute.BasicFileAttributeView
import java.nio.file.attribute.BasicFileAttributes
import java.nio.file.attribute.PosixFileAttributeView
import java.nio.file.attribute.PosixFilePermissions
import java.util.Locale

private val privatePermissions = PosixFilePermissions.fromString("rwx------")

private fun requireLocalAbsolute(path: Path) {
    if (!path.isAbsolute || path.root.toString().startsWith("\\\\") ||
        path.any { it.toString() in setOf(".", "..") ||
            (path.fileSystem.separator == "\\" && it.toString().contains(':')) }) {
        throw PhotoProblem("Choisissez un fichier ordinaire sur un disque local.")
    }
}

private fun attributes(path: Path): BasicFileAttributes = Files.readAttributes(path, BasicFileAttributes::class.java, NOFOLLOW_LINKS)

private fun checkFileStore(path: Path) {
    val type = Files.getFileStore(path).type().lowercase(Locale.ROOT)
    if (type.startsWith("nfs") || type.startsWith("smb") || type in setOf("cifs", "fuse.sshfs", "davfs", "9p")) {
        throw PhotoProblem("Choisissez un fichier ordinaire sur un disque local.")
    }
}

private fun checkDirectories(path: Path, create: Boolean) {
    requireLocalAbsolute(path)
    var current = path.root
    for (part in path) {
        current = current.resolve(part)
        val entry = try {
            attributes(current)
        } catch (missing: NoSuchFileException) {
            if (!create) throw missing
            try {
                if ("posix" in current.fileSystem.supportedFileAttributeViews()) {
                    Files.createDirectory(current, PosixFilePermissions.asFileAttribute(privatePermissions))
                } else Files.createDirectory(current)
            } catch (_: FileAlreadyExistsException) {
                // Another instance may have created the directory.
            }
            attributes(current)
        }
        if (!entry.isDirectory || entry.isSymbolicLink || entry.isOther) {
            throw PhotoProblem("Le chemin contient un lien ou un dossier non pris en charge.")
        }
    }
}

internal fun openSourcePhoto(source: Path, workspace: Path): FileChannel {
    requireLocalAbsolute(source)
    checkDirectories(source.parent ?: throw PhotoProblem("Choisissez un fichier photo."), create = false)
    val original = attributes(source)
    if (!original.isRegularFile || original.isOther || original.isSymbolicLink) {
        throw PhotoProblem("Choisissez un fichier photo ordinaire, sans lien.")
    }
    val real = source.toRealPath()
    requireLocalAbsolute(real)
    checkFileStore(real)
    if (real.startsWith(workspace)) throw PhotoProblem("Choisissez une photo hors de l’espace privé Desktop.")
    val channel = FileChannel.open(source, READ, NOFOLLOW_LINKS)
    try {
        val after = attributes(source)
        if (!after.isRegularFile || after.fileKey() != original.fileKey() || source.toRealPath() != real) {
            throw PhotoProblem("Le fichier a changé pendant l’ouverture.")
        }
        return channel
    } catch (error: Exception) {
        channel.close()
        throw error
    }
}

/** The workspace is flat. Internal names are generated, never read from an archive as paths. */
internal class PhotoFiles private constructor(
    val root: Path,
    private val entries: DirectoryStream<Path>,
    private val rootKey: Any?,
) : AutoCloseable {
    private val secure = entries as? SecureDirectoryStream<Path>
    val verifiedAutomaticMediaRead get() = secure != null
    val names = linkedSetOf<String>()

    init {
        assertRoot()
        if (secure != null) {
            val opened = secure.getFileAttributeView(BasicFileAttributeView::class.java).readAttributes()
            if (opened.fileKey() == null || opened.fileKey() != rootKey) {
                throw PhotoProblem("Le dossier photo a changé pendant l’ouverture.")
            }
        }
    }

    fun scanLocked() {
        assertRoot()
        val contents = secure?.newDirectoryStream(root.fileSystem.getPath("."), NOFOLLOW_LINKS)
            ?: Files.newDirectoryStream(root)
        contents.use {
            for (path in it) {
                if (names.size >= 16_384) throw PhotoProblem("L’espace photo contient trop d’entrées.")
                names.add(path.fileName.toString())
            }
        }
    }

    private fun assertRoot() {
        checkDirectories(root, create = false)
        if (root.toRealPath() != root || attributes(root).fileKey() != rootKey) {
            throw PhotoProblem("Le dossier photo a changé pendant l’opération.")
        }
    }

    private fun relative(name: String): Path {
        require(name.matches(Regex("[a-z0-9.-]+")) && name !in setOf(".", ".."))
        return root.fileSystem.getPath(name)
    }

    private fun entry(name: String): BasicFileAttributes {
        val path = relative(name)
        return if (secure != null) {
            secure.getFileAttributeView(path, BasicFileAttributeView::class.java, NOFOLLOW_LINKS).readAttributes()
        } else {
            assertRoot()
            attributes(root.resolve(path))
        }
    }

    fun sizeOnDisk(name: String): Long = entry(name).size()

    fun attributes(name: String): BasicFileAttributes {
        val value = entry(name)
        if (!value.isRegularFile || value.isSymbolicLink || value.isOther) {
            throw PhotoProblem("Un fichier de l’espace photo n’est pas un fichier ordinaire.")
        }
        return value
    }

    fun open(name: String, vararg options: OpenOption): FileChannel {
        val path = relative(name)
        val flags = options.toSet() + NOFOLLOW_LINKS
        val mayCreate = CREATE_NEW in flags || CREATE in flags
        val before = if (!mayCreate || name in names) attributes(name) else null
        val channel = if (secure != null) {
            val opened = secure.newByteChannel(path, flags)
            if (opened !is FileChannel) {
                opened.close()
                throw PhotoProblem("Ce support ne fournit pas les opérations nécessaires à l’espace photo.")
            }
            opened
        } else {
            assertRoot()
            FileChannel.open(root.resolve(path), flags)
        }
        try {
            val after = attributes(name)
            if (before != null && before.fileKey() != after.fileKey()) throw PhotoProblem("Un fichier de l’espace photo a changé.")
            if (mayCreate) names.add(name)
            return channel
        } catch (error: Exception) {
            channel.close()
            throw error
        }
    }

    fun publish(from: String, to: String) {
        val source = relative(from)
        val target = relative(to)
        attributes(from)
        try {
            attributes(to)
            throw PhotoProblem("Une génération photo existe déjà.")
        } catch (_: NoSuchFileException) {
            // The new name is reserved under the workspace lock.
        }
        if (secure != null) {
            secure.move(source, secure, target)
        } else {
            assertRoot()
            Files.move(root.resolve(source), root.resolve(target), ATOMIC_MOVE)
        }
        names.remove(from)
        names.add(to)
        // Java cannot force a directory on every provider (notably Windows).
        secure?.let { directory ->
            runCatching {
                directory.newByteChannel(root.fileSystem.getPath("."), setOf(READ, NOFOLLOW_LINKS)).use {
                    (it as? FileChannel)?.force(true)
                }
            }
        }
    }

    fun delete(name: String) {
        val path = relative(name)
        if (secure != null) secure.deleteFile(path) else {
            assertRoot()
            Files.delete(root.resolve(path))
        }
        names.remove(name)
    }

    override fun close() = entries.close()

    companion object {
        fun open(path: Path): PhotoFiles {
            checkDirectories(path, create = true)
            val root = path.toRealPath()
            requireLocalAbsolute(root)
            checkFileStore(root)
            val posix = Files.getFileAttributeView(root, PosixFileAttributeView::class.java, NOFOLLOW_LINKS)
            if (posix != null && posix.readAttributes().permissions().any { it !in privatePermissions }) {
                throw PhotoProblem("Le dossier photo doit être réservé à l’utilisateur.")
            }
            val key = attributes(root).fileKey()
            val entries = Files.newDirectoryStream(root)
            return try {
                PhotoFiles(root, entries, key)
            } catch (error: Exception) {
                entries.close()
                throw error
            }
        }
    }
}

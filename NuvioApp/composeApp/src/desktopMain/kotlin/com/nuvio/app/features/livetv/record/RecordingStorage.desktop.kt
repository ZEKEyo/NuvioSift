package com.nuvio.app.features.livetv.record

import com.nuvio.app.core.storage.DesktopStorage
import com.nuvio.app.core.window.DesktopPower
import java.io.File
import java.nio.file.Files
import java.nio.file.LinkOption
import java.nio.file.attribute.BasicFileAttributes

/**
 * Where recordings can go on the PC: the Videos folder (they survive signing out, and are easy to find),
 * or a folder of ours on another built-in or USB drive.
 */
internal object DesktopRecordingStorage {
    private const val FOLDER = "Nuvio Sift Recordings"
    private const val MIN_DRIVE_FREE = 1024L * 1024 * 1024
    private const val DRIVES_MS = 30_000L

    private val home: File by lazy {
        val videos = File(System.getProperty("user.home").orEmpty(), "Videos")
        if (videos.isDirectory && Files.isWritable(videos.toPath())) File(videos, FOLDER)
        else DesktopStorage.rootDir.resolve("recordings").toFile()
    }

    private var drives: List<RecordingStorageChoice> = emptyList()
    private var drivesAt = 0L

    fun choices(): List<RecordingStorageChoice> =
        listOf(RecordingStorageChoice("", home.parentFile?.name ?: "This PC", home.absolutePath, free(home))) + otherDrives()

    /** Asking Windows about every drive can wake a sleeping disk, so the answer is kept for a moment. */
    @Synchronized
    private fun otherDrives(): List<RecordingStorageChoice> {
        val now = System.nanoTime() / 1_000_000
        if (drivesAt == 0L || now - drivesAt > DRIVES_MS) {
            drivesAt = now
            val ownDrive = home.toPath().root?.toString()
            drives = File.listRoots().orEmpty().mapNotNull { root ->
                runCatching {
                    val path = root.toPath()
                    if (path.toString().equals(ownDrive, ignoreCase = true) || !DesktopPower.isLocalDrive(path.toString())) {
                        return@runCatching null
                    }
                    val store = Files.getFileStore(path)
                    if (store.isReadOnly || !Files.isWritable(path) || store.usableSpace < MIN_DRIVE_FREE) return@runCatching null
                    val letter = path.toString().firstOrNull { it.isLetter() } ?: return@runCatching null
                    val id = RecordingStorageSelection.volumeId("DRIVE-$letter") ?: return@runCatching null
                    val name = store.name().ifBlank { "Drive" }
                    RecordingStorageChoice(id, "$name ($letter:)", File(root, FOLDER).absolutePath, store.usableSpace)
                }.getOrNull()
            }
        }
        return drives
    }

    private fun free(folder: File): Long {
        var existing: File? = folder
        while (existing != null && !existing.exists()) existing = existing.parentFile
        return existing?.usableSpace ?: 0L
    }
}

/** File ownership is re-resolved for each operation, so a removed/replaced volume is denied. */
internal class ManagedRecordingStorage(private val choices: () -> List<RecordingStorageChoice>) {
    fun captureRoot(selection: String): File {
        val all = choices()
        val wanted = RecordingStorageSelection.normalize(selection)
        val choice = all.firstOrNull { it.id == wanted } ?: all.first { it.isDevice }
        return File(choice.root).absoluteFile.also {
            check((it.isDirectory || it.mkdirs()) && recordingStorageRootUsable(it)) { "Recording storage is unavailable" }
        }
    }
    fun rootOf(path: String): File? = runCatching {
        val directory = File(path)
        val canonical = directory.canonicalFile
        choices().firstOrNull { choice ->
            val root = File(choice.root)
            recordingStorageRootUsable(root) && (canonical == root.canonicalFile || canonical.parentFile == root.canonicalFile)
        }?.let { File(it.root).absoluteFile }
    }.getOrNull()
    fun owns(path: String, id: String): Boolean = choices().any { recordingDirectoryOwnedBy(File(it.root), path, id) }
    fun sameRoot(a: String, b: String): Boolean = rootOf(a)?.let { it.canonicalFile == rootOf(b)?.canonicalFile } == true
    fun free(path: String): Long = rootOf(path)?.takeIf { it.isDirectory }?.usableSpace ?: 0
    fun target(id: String): File {
        require(id == RecordingStorageSelection.normalize(id) && id != RecordingStorageSelection.NETWORK)
        val choice = choices().firstOrNull { it.id == id } ?: error("The selected recording drive is unavailable")
        return File(choice.root).absoluteFile.also {
            check((it.isDirectory || it.mkdirs()) && recordingStorageRootUsable(it)) { "Recording storage is unavailable" }
        }
    }
    fun directories(): List<String> = choices().flatMap { choice ->
        val root = File(choice.root)
        if (!recordingStorageRootUsable(root)) emptyList() else root.listFiles().orEmpty()
            .filter { it.isDirectory && !it.name.startsWith('.') && recordingDirectoryOwnedBy(root, it.path, it.name) }
    }.sortedByDescending { File(it, "info.json").lastModified() }.map { it.absolutePath }
}

/** A registered root can still be replaced with a link. Validate it before creating children. */
private fun recordingStorageRootUsable(root: File): Boolean = runCatching {
    val path = root.toPath()
    val attributes = Files.readAttributes(path, BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    attributes.isDirectory && !attributes.isSymbolicLink && !Files.isSymbolicLink(path)
}.getOrDefault(false)

/** Prove the direct child's real identity without following a recording/root link. */
internal fun recordingDirectoryOwnedBy(root: File, path: String, id: String): Boolean = runCatching {
    if (id.isBlank() || id == "." || id == ".." || id.any { it == '/' || it == '\\' || it.code < 32 }) return@runCatching false
    val base = root.absoluteFile
    val directory = File(path).absoluteFile
    // Exact lexical identity also rejects traversal before any filesystem resolution.
    if (directory != File(base, id)) return@runCatching false
    val baseAttributes = Files.readAttributes(base.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    val attributes = Files.readAttributes(directory.toPath(), BasicFileAttributes::class.java, LinkOption.NOFOLLOW_LINKS)
    if (!baseAttributes.isDirectory || baseAttributes.isSymbolicLink || !attributes.isDirectory || attributes.isSymbolicLink) return@runCatching false
    val realBase = base.toPath().toRealPath()
    val realDirectory = directory.toPath().toRealPath()
    realDirectory.parent == realBase && realDirectory == realBase.resolve(id)
}.getOrDefault(false)

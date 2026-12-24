package com.nuvio.app.core.storage

import co.touchlab.kermit.Logger
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.nio.file.Paths
import java.util.Comparator
import java.util.Locale
import java.util.Properties
import kotlin.io.path.exists

internal object DesktopStorage {
    private val json = Json { ignoreUnknownKeys = true }
    private val log = Logger.withTag("DesktopStorage")
    private val stores = mutableMapOf<String, Store>()

    /**
     * Folder and shortcut name for Nuvio Sift. Its own name, so Sift's settings, cache and
     * shortcuts never mix with a regular Nuvio Desktop install on the same PC.
     */
    const val APP_FOLDER_NAME = "Nuvio Sift"

    /** Folder regular Nuvio Desktop uses (and Sift used up to desktop-sift-1). */
    private const val LEGACY_FOLDER_NAME = "Nuvio"

    val rootDir: Path by lazy {
        resolveAppDataDir().also { dir ->
            copyLegacySettingsOnce(dir)
            Files.createDirectories(dir)
        }
    }

    val cacheDir: Path by lazy {
        runCatching { resolveCacheDir().also { Files.createDirectories(it) } }
            .getOrElse {
                Paths.get(System.getProperty("java.io.tmpdir")).resolve("nuvio-cache")
                    .also { Files.createDirectories(it) }
            }
    }

    /** Told the name of a store each time one of its values is saved. */
    @Volatile
    var onStoreChanged: ((String) -> Unit)? = null

    fun store(name: String): Store = synchronized(stores) {
        stores.getOrPut(name) { Store(rootDir.resolve("$name.properties")) { onStoreChanged?.invoke(name) } }
    }

    /**
     * Removes the account's data when signing out. Live TV's own files stay, as on the phone apps (it is set
     * up per device, and is still open in memory), and so do the downloaded models, which hold nothing personal.
     */
    fun wipe() {
        synchronized(stores) {
            stores.values.forEach(Store::clearInMemory)
            stores.clear()
        }
        if (!rootDir.exists()) return
        val kept = (LEGACY_MODEL_FOLDERS + LIVE_TV_FOLDER).map(rootDir::resolve)
        Files.walk(rootDir).use { stream ->
            stream
                .sorted(Comparator.reverseOrder())
                .filter { path -> path != rootDir && kept.none(path::startsWith) }
                .forEach { path -> runCatching { Files.deleteIfExists(path) } }
        }
    }

    private fun resolveAppDataDir(folder: String = APP_FOLDER_NAME): Path {
        val osName = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
        val userHome = Paths.get(System.getProperty("user.home").orEmpty())
        return when {
            osName.contains("mac") -> userHome.resolve("Library/Application Support/$folder")
            osName.contains("win") -> {
                val appData = System.getenv("APPDATA")?.takeIf { it.isNotBlank() }
                (appData?.let(Paths::get) ?: userHome.resolve("AppData/Roaming")).resolve(folder)
            }
            else -> {
                val xdgConfig = System.getenv("XDG_CONFIG_HOME")?.takeIf { it.isNotBlank() }
                (xdgConfig?.let(Paths::get) ?: userHome.resolve(".config")).resolve(unixFolderName(folder))
            }
        }
    }

    private fun resolveCacheDir(): Path {
        val osName = System.getProperty("os.name").orEmpty().lowercase(Locale.ROOT)
        val userHome = Paths.get(System.getProperty("user.home").orEmpty())
        return when {
            osName.contains("mac") -> userHome.resolve("Library/Caches/$APP_FOLDER_NAME")
            osName.contains("win") -> {
                val localAppData = System.getenv("LOCALAPPDATA")?.takeIf { it.isNotBlank() }
                (localAppData?.let(Paths::get) ?: userHome.resolve("AppData/Local")).resolve("$APP_FOLDER_NAME/Cache")
            }
            else -> {
                val xdgCache = System.getenv("XDG_CACHE_HOME")?.takeIf { it.isNotBlank() }
                (xdgCache?.let(Paths::get) ?: userHome.resolve(".cache")).resolve(unixFolderName(APP_FOLDER_NAME))
            }
        }
    }

    private fun unixFolderName(folder: String): String = folder.lowercase(Locale.ROOT).replace(' ', '-')

    /** Model folders worth keeping: the speech model and the nudity models are hundreds of MB. */
    private val LEGACY_MODEL_FOLDERS = listOf("audiosync", "sift", "subtitle-fonts")

    /** Live TV's guide, playlists and settings. */
    const val LIVE_TV_FOLDER = "livetv"

    /**
     * First start after the move to [APP_FOLDER_NAME]: brings over the settings files (accounts, addons,
     * preferences) from the shared legacy folder so nobody has to set Sift up again, and the downloaded
     * models as hard links (instant, no extra disk space; a plain copy if linking fails). Downloads and
     * caches stay where they are. The legacy folder is left untouched because regular Nuvio Desktop
     * may still use it.
     */
    internal fun copyLegacySettingsOnce(
        target: Path,
        legacy: Path = resolveAppDataDir(LEGACY_FOLDER_NAME),
    ) {
        runCatching {
            if (target.exists() || !legacy.exists() || target == legacy) return
            Files.createDirectories(target)
            Files.list(legacy).use { files ->
                files.filter { Files.isRegularFile(it) }.forEach { file ->
                    runCatching { Files.copy(file, target.resolve(file.fileName)) }
                }
            }
            for (folder in LEGACY_MODEL_FOLDERS) {
                val from = legacy.resolve(folder)
                if (!Files.isDirectory(from)) continue
                Files.walk(from).use { paths ->
                    paths.filter { Files.isRegularFile(it) }.forEach { file ->
                        val to = target.resolve(legacy.relativize(file).toString())
                        runCatching {
                            Files.createDirectories(to.parent)
                            runCatching { Files.createLink(to, file) }.getOrElse { Files.copy(file, to) }
                        }
                    }
                }
            }
            log.i { "Copied settings and models from $legacy to $target" }
        }.onFailure { log.w(it) { "Could not copy settings from $legacy" } }
    }

    internal class Store(
        private val file: Path,
        private val onChanged: () -> Unit = {},
    ) {
        private val lock = Any()
        private val properties = Properties()
        private var loaded = false

        fun contains(key: String): Boolean = synchronized(lock) {
            ensureLoaded()
            properties.containsKey(key)
        }

        fun keys(): Set<String> = synchronized(lock) {
            ensureLoaded()
            properties.stringPropertyNames()
        }

        fun getString(key: String): String? = synchronized(lock) {
            ensureLoaded()
            properties.getProperty(key)
        }

        fun putString(key: String, value: String?) = synchronized(lock) {
            ensureLoaded()
            val changed = if (value == null) {
                properties.remove(key) != null
            } else {
                properties.setProperty(key, value) != value
            }
            if (changed) persist()
        }

        fun getBoolean(key: String): Boolean? =
            getString(key)?.toBooleanStrictOrNull()

        fun putBoolean(key: String, value: Boolean) {
            putString(key, value.toString())
        }

        fun getInt(key: String): Int? =
            getString(key)?.toIntOrNull()

        fun putInt(key: String, value: Int) {
            putString(key, value.toString())
        }

        fun getFloat(key: String): Float? =
            getString(key)?.toFloatOrNull()

        fun putFloat(key: String, value: Float) {
            putString(key, value.toString())
        }

        fun getStringSet(key: String): Set<String>? =
            getString(key)?.let { payload ->
                runCatching { json.decodeFromString<List<String>>(payload).toSet() }.getOrNull()
            }

        fun putStringSet(key: String, values: Set<String>) {
            putString(key, json.encodeToString(values.toList()))
        }

        fun remove(key: String) = synchronized(lock) {
            ensureLoaded()
            if (properties.remove(key) != null) persist()
        }

        /** Removes every key of this store. */
        fun clear() = synchronized(lock) {
            ensureLoaded()
            if (properties.isNotEmpty()) {
                properties.clear()
                persist()
            }
        }

        fun removeAll(keys: Iterable<String>) = synchronized(lock) {
            ensureLoaded()
            var changed = false
            keys.forEach { key ->
                if (properties.remove(key) != null) changed = true
            }
            if (changed) persist()
        }

        fun clearInMemory() = synchronized(lock) {
            properties.clear()
            loaded = false
        }

        private fun ensureLoaded() {
            if (loaded) return
            loaded = true
            properties.clear()
            if (!file.exists()) return
            runCatching {
                Files.newInputStream(file).use { input ->
                    properties.load(input)
                }
            }
        }

        private fun persist() {
            runCatching {
                DesktopCache.writeAtomically(file) { pending ->
                    Files.newOutputStream(pending).use { output ->
                        properties.store(output, "Nuvio desktop preferences")
                    }
                }
            }.onFailure { error -> log.w(error) { "could not save ${file.fileName}" } }
            onChanged()
        }
    }
}

package com.nuvio.app.core.storage

import java.nio.file.Files
import java.nio.file.attribute.FileTime
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotEquals
import kotlin.test.assertTrue

class DesktopStorageTest {
    @Test
    fun unchanged_operations_do_not_rewrite_the_store() {
        val directory = Files.createTempDirectory("desktop-storage-test")
        val file = directory.resolve("preferences.properties")
        try {
            val store = DesktopStorage.Store(file)
            store.putString("key", "value")
            val sentinel = FileTime.fromMillis(1_000L)
            Files.setLastModifiedTime(file, sentinel)

            store.putString("key", "value")
            store.remove("missing")
            store.removeAll(listOf("also-missing"))

            assertEquals(sentinel, Files.getLastModifiedTime(file))

            store.putString("key", "updated")

            assertNotEquals(sentinel, Files.getLastModifiedTime(file))
        } finally {
            Files.deleteIfExists(file)
            Files.deleteIfExists(directory)
        }
    }

    @Test
    fun first_start_copies_settings_from_the_shared_nuvio_folder_once() {
        val base = Files.createTempDirectory("desktop-storage-move")
        val legacy = base.resolve("Nuvio")
        val target = base.resolve("Nuvio Sift")
        try {
            Files.createDirectories(legacy.resolve("downloads"))
            Files.writeString(legacy.resolve("preferences.properties"), "theme=dark")
            Files.writeString(legacy.resolve("downloads/movie.mkv"), "big")
            Files.createDirectories(legacy.resolve("sift/nudenet"))
            Files.writeString(legacy.resolve("sift/nudenet/640m.onnx"), "model")

            DesktopStorage.copyLegacySettingsOnce(target, legacy)

            assertEquals("theme=dark", Files.readString(target.resolve("preferences.properties")))
            assertEquals("model", Files.readString(target.resolve("sift/nudenet/640m.onnx")), "Models come along")
            assertFalse(Files.exists(target.resolve("downloads")), "Downloads stay in the old folder")
            assertTrue(Files.exists(legacy.resolve("preferences.properties")), "Regular Nuvio keeps its folder")

            // Later starts never copy again, so Sift's own changes are kept.
            Files.writeString(target.resolve("preferences.properties"), "theme=light")
            DesktopStorage.copyLegacySettingsOnce(target, legacy)
            assertEquals("theme=light", Files.readString(target.resolve("preferences.properties")))
        } finally {
            base.toFile().deleteRecursively()
        }
    }
}

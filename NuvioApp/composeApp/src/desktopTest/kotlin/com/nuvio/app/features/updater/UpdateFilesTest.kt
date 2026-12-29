package com.nuvio.app.features.updater

import java.nio.file.Files
import java.nio.file.Path
import kotlin.io.path.ExperimentalPathApi
import kotlin.io.path.deleteRecursively
import kotlin.io.path.exists
import kotlin.io.path.readText
import kotlin.io.path.writeText
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFails
import kotlin.test.assertFalse

class UpdateFilesTest {
    @Test
    fun `cleanup preserves unrelated files and never descends into directories`() = inTempDirectory { root ->
        val cache = updateDirectory(root)
        val old = cache.resolve("Nuvio-Windows-x64-0.1.44-beta.msi")
        val partial = cache.resolve("Nuvio-Windows-x64-0.1.43-beta.msi.part")
        val pending = Files.createTempFile(cache, "Nuvio-update-", ".part")
        val nested = Files.createDirectory(cache.resolve("Nuvio-shared.msi")).resolve("appinfo_log.txt")
        val keep = listOf(nested, cache.resolve("Other.msi"), cache.resolve("Nuvio-notes.part"), pending)
        (keep + listOf(old, partial)).forEach { it.writeText("preserve") }

        clearOldUpdates(cache, listOf(".msi"), pending)

        assertFalse(old.exists())
        assertFalse(partial.exists())
        keep.forEach { assertEquals("preserve", it.readText()) }
    }

    @Test
    fun `a new update replaces the last one with the same name`() = inTempDirectory { root ->
        val cache = updateDirectory(root)
        for (name in listOf("NuvioSift-Windows-x64.msi", "Nuvio-Sift-Windows-x64.msi")) {
            val destination = cache.resolve(name)
            destination.writeText("old")
            val pending = Files.createTempFile(cache, "Nuvio-update-", ".part")
            pending.writeText("new")

            assertEquals(destination, saveUpdate(pending, destination, listOf(".msi")))

            assertEquals("new", destination.readText())
            assertFalse(pending.exists())
        }
        // The installer from before the rename is cleaned up too.
        assertFalse(cache.resolve("NuvioSift-Windows-x64.msi").exists())
    }

    @Test
    fun `an update still replaces the last one when cleanup skips it`() = inTempDirectory { root ->
        val cache = updateDirectory(root)
        val destination = cache.resolve("Other.msi")
        destination.writeText("old")
        val pending = Files.createTempFile(cache, "Nuvio-update-", ".part")
        pending.writeText("new")

        saveUpdate(pending, destination, listOf(".msi"))

        assertEquals("new", destination.readText())
    }

    @Test
    fun `a redirected update directory is rejected`() = inTempDirectory { root ->
        val outside = Files.createDirectory(root.resolve("other"))
        Files.createSymbolicLink(root.resolve("updates"), outside)
        assertFails { updateDirectory(root) }
    }

    @Test
    fun `cleanup skips links to other files and folders`() = inTempDirectory { root ->
        val cache = updateDirectory(root)
        val file = root.resolve("personal.txt")
        file.writeText("preserve")
        val fileLink = Files.createSymbolicLink(cache.resolve("Nuvio-old.msi"), file)
        val directoryLink = Files.createSymbolicLink(cache.resolve("Nuvio-other.msi"), root)
        clearOldUpdates(cache, listOf(".msi"), cache.resolve("pending.part"))
        assertEquals("preserve", fileLink.readText())
        assertEquals("preserve", directoryLink.resolve("personal.txt").readText())
    }

    @OptIn(ExperimentalPathApi::class)
    private fun inTempDirectory(test: (Path) -> Unit) {
        val root = Files.createTempDirectory("update-test")
        try {
            test(root)
        } finally {
            root.deleteRecursively()
        }
    }
}

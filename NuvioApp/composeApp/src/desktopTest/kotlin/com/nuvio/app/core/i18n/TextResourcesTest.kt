package com.nuvio.app.core.i18n

import java.io.File
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/**
 * Compose resources show Android's escapes as they are written, so a text copied from the TV app
 * can end up on screen as `Couldn\'t`, `\"Guide\"` or `45%%`.
 */
class TextResourcesTest {
    private val folder = File("src/commonMain/composeResources")
    private val text = Regex("""<(?:string|item)\b([^>]*)>(.*?)</(?:string|item)>""", RegexOption.DOT_MATCHES_ALL)

    @Test
    fun textsCarryNoAndroidEscapes() {
        val files = folder.listFiles { file -> file.isDirectory && file.name.startsWith("values") }.orEmpty()
            .flatMap { it.listFiles { file -> file.name.startsWith("strings") && file.extension == "xml" }.orEmpty().toList() }
        assertTrue(files.size > 30, "Text files were not found in ${folder.absolutePath}")
        val wrong = files.flatMap { file ->
            text.findAll(file.readText()).mapNotNull { match ->
                val value = match.groupValues[2]
                val why = when {
                    "\\'" in value || "\\\"" in value -> "escaped quote"
                    "%%" in value -> "doubled percent sign"
                    value.startsWith('"') && value.endsWith('"') && value.count { it == '"' } == 2 && value.length > 2 -> "wrapped in quotes"
                    else -> null
                }
                why?.let { "${file.parentFile.name}/${file.name}${match.groupValues[1]}: $it" }
            }.toList()
        }
        assertEquals(emptyList(), wrong.take(20), "${wrong.size} texts would show their escapes")
    }
}

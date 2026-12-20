package com.nuvio.app

import androidx.compose.foundation.Image
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.dp
import io.github.alexzhirkevich.compottie.LottieCompositionResult
import io.github.alexzhirkevich.compottie.LottieCompositionSpec
import io.github.alexzhirkevich.compottie.rememberLottieComposition
import io.github.alexzhirkevich.compottie.rememberLottiePainter
import kotlinx.coroutines.runBlocking
import nuvio.composeapp.generated.resources.Res
import org.junit.Rule
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

/** Every launch animation must parse, draw, and carry the Sift letters under "nuvio". */
class SplashAnimationResourcesTest {
    @get:Rule
    val compose = createComposeRule()

    private val files = listOf(
        "files/splash.json",
        "files/splash_arctic_blue.json",
        "files/splash_copper.json",
        "files/splash_emerald.json",
        "files/splash_gold.json",
        "files/splash_graphite.json",
        "files/splash_rose_gold.json",
    )

    @Test
    fun everySplashParsesDrawsAndShowsSift() {
        val jsons = runBlocking { files.associateWith { Res.readBytes(it).decodeToString() } }
        jsons.forEach { (file, json) ->
            "SIFT".forEach { letter ->
                assertTrue("\"nm\":\"SIFT $letter\"" in json, "$file is missing the SIFT $letter layer")
            }
        }

        val results = mutableMapOf<String, LottieCompositionResult>()
        compose.setContent {
            Column {
                jsons.forEach { (file, json) ->
                    val result = rememberLottieComposition(cache = null) { LottieCompositionSpec.JsonString(json) }
                    results[file] = result
                    result.value?.let { composition ->
                        Image(
                            painter = rememberLottiePainter(composition, progress = { 1f }),
                            contentDescription = null,
                            modifier = Modifier.size(64.dp),
                        )
                    }
                }
            }
        }
        compose.waitUntil(10_000) { results.size == files.size && results.values.all { it.isComplete } }
        compose.runOnIdle {
            results.forEach { (file, result) ->
                assertTrue(result.isSuccess, "$file failed to parse: ${result.error}")
                assertEquals(1400L, result.value!!.duration.inWholeMilliseconds, "$file duration")
            }
        }
    }
}

package com.tinyasr.sample.ui

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.graphics.Color
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.size
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.asAndroidBitmap
import androidx.compose.ui.test.captureToImage
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithTag
import androidx.compose.ui.unit.dp
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tinyasr.android.Language
import com.tinyasr.android.loadTinyAsrCatalog
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.ime.AndroidImeStrings
import com.tinyasr.sample.ime.ImePanelActions
import com.tinyasr.sample.ime.ImeTypingLayout
import com.tinyasr.sample.ime.VoiceImePanel
import com.tinyasr.sample.ime.VoiceImeState
import com.tinyasr.sample.presentation.MainActions
import com.tinyasr.sample.presentation.MainUiState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Assert.fail
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File
import java.io.FileOutputStream
import java.io.IOException
import kotlin.math.abs

/** Golden-image smoke tests for the Gboard keyboard and main screen (light + dark). */
@RunWith(AndroidJUnit4::class)
class ScreenshotRegressionTest {
    @get:Rule val rule = createComposeRule()
    private val targetContext get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val testContext get() = InstrumentationRegistry.getInstrumentation().context
    private val languages = loadTinyAsrCatalog().languages

    private fun verifyGolden(tag: String, fileName: String) {
        val image = rule.onNodeWithTag(tag).captureToImage().asAndroidBitmap()
        val update = InstrumentationRegistry.getArguments().getString("updateGoldens") == "true"
        if (update) {
            val dir = File(targetContext.filesDir, "goldens").apply { mkdirs() }
            FileOutputStream(File(dir, fileName)).use { image.compress(Bitmap.CompressFormat.PNG, 100, it) }
        }
        val golden = try {
            testContext.assets.open("goldens/$fileName").use { BitmapFactory.decodeStream(it) }
        } catch (_: IOException) { null }
        if (golden == null) {
            if (update) return
            fail("Missing golden asset goldens/$fileName; run with -e updateGoldens true on the emulator and copy from files/goldens")
            return
        }
        assertEquals("$fileName width", golden.width, image.width)
        assertEquals("$fileName height", golden.height, image.height)
        var total = 0
        var diff = 0
        var y = 0
        while (y < image.height) {
            var x = 0
            while (x < image.width) {
                total++
                val a = image.getPixel(x, y)
                val b = golden.getPixel(x, y)
                val d = maxOf(abs(Color.red(a) - Color.red(b)), abs(Color.green(a) - Color.green(b)), abs(Color.blue(a) - Color.blue(b)))
                if (d > 24) diff++
                x += 2
            }
            y += 2
        }
        val ratio = diff.toDouble() / total.coerceAtLeast(1)
        assertTrue("$fileName pixel diff ratio %.4f exceeds 2%%".format(ratio), ratio <= 0.02)
    }

    @Test fun keyboardEnglishLightMatchesGolden() {
        val state = VoiceImeState(
            status = "Ready", language = Language.ENGLISH, typingLayout = ImeTypingLayout.English,
            numberRow = true, suggestions = listOf("the", "and", "you"),
        )
        rule.setContent {
            TinyAsrTheme(darkTheme = false) {
                Box(Modifier.size(411.dp, 620.dp).background(androidx.compose.ui.graphics.Color.White)) {
                    VoiceImePanel(state, languages, AndroidImeStrings(targetContext), ImePanelActions())
                }
            }
        }
        rule.waitForIdle()
        verifyGolden("ime_panel", "ime_english_light.png")
    }

    @Test fun keyboardPersianLightMatchesGolden() {
        val state = VoiceImeState(
            status = "Ready", language = Language.PERSIAN, typingLayout = ImeTypingLayout.Persian,
            numberRow = true, suggestions = listOf("سلام", "ممنون", "لطفا"),
        )
        rule.setContent {
            TinyAsrTheme(darkTheme = false) {
                Box(Modifier.size(411.dp, 620.dp).background(androidx.compose.ui.graphics.Color.White)) {
                    VoiceImePanel(state, languages, AndroidImeStrings(targetContext), ImePanelActions())
                }
            }
        }
        rule.waitForIdle()
        verifyGolden("ime_panel", "ime_persian_light.png")
    }

    @Test fun mainScreenEmptyLightMatchesGolden() {
        val state = MainUiState(
            themeMode = ThemeMode.Light,
            appLanguage = AppLanguage.English,
            translationTarget = Language.ENGLISH,
        )
        rule.setContent {
            TinyAsrTheme(darkTheme = false) {
                Box(Modifier.size(411.dp, 760.dp)) {
                    MainScreen(state, MainActions())
                }
            }
        }
        rule.waitForIdle()
        verifyGolden("main_screen", "main_empty_light.png")
    }
}

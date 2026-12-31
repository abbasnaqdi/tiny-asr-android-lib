package com.tinyasr.sample

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.compose.ui.semantics.SemanticsProperties
import androidx.test.platform.app.InstrumentationRegistry
import com.tinyasr.sample.data.prefs.AppPrefs
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Before fun resetPrefs() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext.applicationContext
        AppPrefs.clear(app)
        rule.activityRule.scenario.recreate()
        rule.waitForIdle()
    }

    @Test fun launchesWithEmptyState() {
        rule.onNodeWithTag("language_pill").assertExists().assertTextContains("Auto")
        rule.onNodeWithText("TinyASR").assertExists()
        rule.onNodeWithText("Speak.").assertExists()
        rule.onNodeWithTag("open_file_button").assertExists()
        rule.onNodeWithTag("record_button").assertExists()
        rule.onNodeWithTag("settings_button").assertExists()
        rule.onNodeWithTag("theme_toggle").assertExists()
    }

    @Test fun languageSheetOpensAndSearches() {
        rule.onNodeWithTag("language_pill").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("language_search").assertExists().performTextInput("فارسی")
        rule.waitForIdle()
        rule.onNodeWithTag("language_row_fa").assertExists()
        rule.onNodeWithText("Persian", substring = true).assertExists()
    }

    @Test fun settingsSheetOpens() {
        rule.onNodeWithTag("settings_button").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("switch_paragraphing").performScrollTo().assertExists()
        rule.onNodeWithTag("switch_lowcpu").performScrollTo().assertExists()
        rule.onNodeWithTag("cache_info").performScrollTo().assertExists()
        rule.onNodeWithTag("about_text").performScrollTo().assertExists()
        rule.onNodeWithTag("enable_keyboard").performScrollTo().assertExists()
        rule.onNodeWithTag("pick_keyboard").performScrollTo().assertExists()
    }

    @Test fun themeToggleChangesIconDescription() {
        val before = rule.onNodeWithTag("theme_toggle").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()
        rule.onNodeWithTag("theme_toggle").performClick()
        rule.waitForIdle()
        val after = rule.onNodeWithTag("theme_toggle").fetchSemanticsNode().config[SemanticsProperties.ContentDescription].joinToString()
        assertTrue("before=$before after=$after", before != after)
    }

    @Test fun appLanguageSwitchesToPersianAndBack() {
        rule.onNodeWithTag("settings_button").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("app_language_fa").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("تنظیمات").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("app_language_en").performScrollTo().performClick()
        rule.waitUntil(5_000) { rule.onAllNodesWithText("Settings").fetchSemanticsNodes().isNotEmpty() }
        rule.onNodeWithTag("language_pill").assertExists()
    }
}

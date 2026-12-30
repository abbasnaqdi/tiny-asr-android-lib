package com.tinyasr.sample

import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createAndroidComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class MainActivityTest {
    @get:Rule val rule = createAndroidComposeRule<MainActivity>()

    @Test fun launchesWithEmptyState() {
        rule.onNodeWithTag("language_pill").assertExists().assertTextContains("Auto")
        rule.onNodeWithText("TinyASR").assertExists()
        rule.onNodeWithText("Speak.").assertExists()
        rule.onNodeWithTag("open_file_button").assertExists()
        rule.onNodeWithTag("record_button").assertExists()
        rule.onNodeWithTag("settings_button").assertExists()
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
        rule.onNodeWithTag("switch_paragraphing").assertExists()
        rule.onNodeWithTag("switch_lowcpu").assertExists()
        rule.onNodeWithTag("cache_info").assertExists()
        rule.onNodeWithTag("about_text").assertExists()
    }
}

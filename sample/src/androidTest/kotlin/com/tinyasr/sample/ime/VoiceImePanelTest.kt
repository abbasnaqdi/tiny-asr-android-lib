package com.tinyasr.sample.ime

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tinyasr.android.Language
import com.tinyasr.android.loadTinyAsrCatalog
import com.tinyasr.sample.data.prefs.AppPrefs
import com.tinyasr.sample.ui.TinyAsrTheme
import org.junit.Assert.*
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class VoiceImePanelTest {
    @get:Rule val rule = createComposeRule()
    private val context get() = InstrumentationRegistry.getInstrumentation().targetContext
    private val languages = loadTinyAsrCatalog().languages

    @Before fun clearPrefs() { AppPrefs.clear(context) }

    private fun strings() = AndroidImeStrings(context)

    @Test fun fullKeyboardLayoutsPagesTypingActionsAndNoBrandNoPreview() {
        val keys = mutableListOf<String>()
        val actions = ImePanelActions(
            onKey = { keys.add(it) }, onBackspace = { keys.add("BACK") }, onSpace = { keys.add("SPACE") },
            onEnter = { keys.add("ENTER") }, onMic = { keys.add("MIC") }, onCopy = { keys.add("COPY") },
            onClear = { keys.add("CLEAR") }, onHide = { keys.add("HIDE") }, onOpenApp = { keys.add("OPEN") },
        )
        var state by mutableStateOf(VoiceImeState(status = "Ready", transcript = "hidden voice text", language = Language.AUTO, permissionNeeded = true))
        val s = strings()
        rule.setContent { TinyAsrTheme { VoiceImePanel(state, languages, s, actions) } }
        rule.waitForIdle()
        rule.onAllNodesWithText("TinyASR").assertCountEquals(0)
        rule.onAllNodesWithText("hidden voice text").assertCountEquals(0)
        rule.onNodeWithTag("ime_status").assertTextEquals("Ready")
        // copy/clear appear because transcript nonempty
        rule.onNodeWithTag("ime_copy_button").performClick()
        rule.onNodeWithTag("ime_clear_button").performClick()
        rule.onNodeWithTag("ime_open_app_button").performClick()
        rule.onNodeWithTag("ime_hide_button").performClick()
        // English QWERTY letters + shift
        rule.onNodeWithText("q").performClick()
        rule.onNodeWithTag("ime_shift_key").performClick()
        rule.onNodeWithText("Q").performClick()
        rule.onNodeWithText("w").performClick()
        rule.onNodeWithTag("ime_backspace_key").performClick()
        rule.onNodeWithText(" ").performClick()
        rule.onNodeWithTag("ime_enter_key").performClick()
        rule.onNodeWithTag("ime_mic_button").performClick()
        assertEquals(listOf("COPY", "CLEAR", "OPEN", "HIDE", "q", "Q", "w", "BACK", "SPACE", "ENTER", "MIC"), keys)
        // numbers page → symbols page → back to letters
        rule.onNodeWithTag("ime_page_toggle").performClick()
        rule.onNodeWithText("1").performClick()
        rule.onNodeWithText("@").performClick()
        rule.onNodeWithTag("ime_page_toggle").performClick()
        rule.onNodeWithText("[").performClick()
        rule.onNodeWithTag("ime_letters_key").performClick()
        rule.onNodeWithText("q").assertExists()
        // switch typing layout to Persian and back
        rule.onNodeWithTag("ime_layout_key").performClick()
        rule.onNodeWithText("ض").performClick()
        rule.onNodeWithText("،").performClick()
        rule.onNodeWithTag("ime_layout_key").performClick()
        rule.onNodeWithText("q").assertExists()
        assertEquals(listOf("COPY", "CLEAR", "OPEN", "HIDE", "q", "Q", "w", "BACK", "SPACE", "ENTER", "MIC", "1", "@", "[", "ض", "،"), keys)
        // listening state switches mic icon content description and hides open-app
        state = VoiceImeState(status = "Listening…", listening = true, preparing = false, transcript = "", language = Language.PERSIAN)
        rule.waitForIdle()
        rule.onNodeWithTag("ime_mic_button").assertContentDescriptionEquals(s.micStop())
        rule.onNodeWithTag("ime_open_app_button").assertDoesNotExist()
        rule.onNodeWithTag("ime_copy_button").assertDoesNotExist()
        // Persian layout auto-selected from language change
        rule.onNodeWithText("ض").assertExists()
        // error status rendering
        state = VoiceImeState(status = s.statusError("boom"), language = Language.ENGLISH)
        rule.waitForIdle()
        rule.onNodeWithTag("ime_status").assertTextEquals(s.statusError("boom"))
    }

    @Test fun languagePickerSupportsAllCatalogLanguagesAndSearch() {
        var selected: Language? = null
        var state by mutableStateOf(VoiceImeState(status = "Ready", language = Language.AUTO))
        val s = strings()
        rule.setContent {
            TinyAsrTheme {
                VoiceImePanel(state, languages, s, ImePanelActions(onSelectLanguage = { selected = it }))
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("ime_language_button").performClick()
        rule.onNodeWithTag("ime_language_picker").assertExists()
        rule.onNodeWithTag("ime_language_auto").assertExists()
        rule.onNodeWithTag("ime_language_en").assertExists()
        rule.onNodeWithTag("ime_language_fa").assertExists()
        // search German and select it
        rule.onNodeWithTag("ime_language_search").performTextInput("German")
        rule.waitForIdle()
        rule.onNodeWithTag("ime_language_de").assertExists().performClick()
        assertEquals(Language.GERMAN, selected)
        rule.onNodeWithTag("ime_language_picker").assertDoesNotExist()
        // UPDATE state through caller? callback in service updates controller; here manually update to reflect
        state = VoiceImeState(status = "Ready", language = Language.GERMAN)
        rule.waitForIdle()
        // reopening shows search cleared; select Automatic
        rule.onNodeWithTag("ime_language_button").performClick()
        rule.onNodeWithTag("ime_language_auto").performClick()
        assertEquals(Language.AUTO, selected)
        // unknown search shows no language rows, then clear and pick Persian
        rule.onNodeWithTag("ime_language_button").performClick()
        rule.onNodeWithTag("ime_language_search").performTextInput("zzzz")
        rule.waitForIdle()
        rule.onNodeWithTag("ime_language_fa").assertDoesNotExist()
        rule.onNodeWithTag("ime_language_search").performTextClearance()
        rule.onNodeWithTag("ime_language_fa").assertExists().performClick()
        assertEquals(Language.PERSIAN, selected)
    }
    @Test fun defaultPanelActionsAreSafeNoOps() {
        val defaults = ImePanelActions()
        defaults.onKey("a"); defaults.onBackspace(); defaults.onSpace(); defaults.onEnter()
        defaults.onMic(); defaults.onCopy(); defaults.onClear(); defaults.onHide(); defaults.onOpenApp()
        defaults.onSelectLanguage(Language.AUTO)
    }

}

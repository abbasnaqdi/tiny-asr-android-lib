package com.tinyasr.sample.ime

import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.test.*
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.tinyasr.android.Language
import com.tinyasr.android.loadTinyAsrCatalog
import com.tinyasr.android.loadTinyTranslateCatalog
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

    private fun openLanguagePicker() {
        rule.onNodeWithTag("ime_layout_key").performTouchInput { longClick() }
        rule.waitForIdle()
    }

    private fun startSearch(tag: String = "ime_language_search") {
        rule.onNodeWithTag("ime_language_picker").assertExists()
        rule.onNodeWithTag(tag).performClick()
        rule.waitForIdle()
    }

    private fun typeSearch(query: String) {
        for (ch in query) {
            rule.onNodeWithTag("ime_search_key_${ch.lowercaseChar()}").performClick()
        }
    }

    @Test fun fullKeyboardLayoutsPagesTypingActionsAndNoBrandNoPreview() {
        val keys = mutableListOf<String>()
        val actions = ImePanelActions(
            onKey = { keys.add(it) }, onBackspace = { keys.add("BACK") }, onSpace = { keys.add("SPACE") },
            onEnter = { keys.add("ENTER") }, onMic = { keys.add("MIC") }, onCopy = { keys.add("COPY") },
            onClear = { keys.add("CLEAR") }, onHide = { keys.add("HIDE") }, onOpenApp = { keys.add("OPEN") },
            onSwitchKeyboard = { keys.add("SWITCH") },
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
        rule.onNodeWithTag("ime_switch_keyboard_button").performClick()
        // English QWERTY letters + shift
        rule.onNodeWithText("q").performClick()
        rule.onNodeWithTag("ime_shift_key").performClick()
        rule.onNodeWithText("Q").performClick()
        rule.onNodeWithText("w").performClick()
        rule.onNodeWithTag("ime_backspace_key").performClick()
        rule.onNodeWithTag("ime_space_key").performClick()
        rule.onNodeWithTag("ime_enter_key").performClick()
        rule.onNodeWithTag("ime_mic_button").performClick()
        assertEquals(listOf("COPY", "CLEAR", "OPEN", "HIDE", "SWITCH", "q", "Q", "w", "BACK", "SPACE", "ENTER", "MIC"), keys)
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
        assertEquals(listOf("COPY", "CLEAR", "OPEN", "HIDE", "SWITCH", "q", "Q", "w", "BACK", "SPACE", "ENTER", "MIC", "1", "@", "[", "ض", "،"), keys)
        // listening state switches mic icon content description and hides open-app
        state = VoiceImeState(status = "Listening…", listening = true, preparing = false, transcript = "", language = Language.PERSIAN, typingLayout = ImeTypingLayout.Persian)
        rule.waitForIdle()
        rule.onNodeWithTag("ime_mic_button").assertContentDescriptionEquals(s.micStop())
        rule.onNodeWithTag("ime_open_app_button").assertDoesNotExist()
        rule.onNodeWithTag("ime_copy_button").assertDoesNotExist()
        // Persian layout follows controller typingLayout
        rule.onNodeWithText("ض").assertExists()
        // error status rendering
        state = VoiceImeState(status = s.statusError("boom"), language = Language.ENGLISH, typingLayout = ImeTypingLayout.English)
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
        openLanguagePicker()
        rule.onNodeWithTag("ime_language_picker").assertExists()
        rule.onNodeWithTag("ime_language_auto").assertExists()
        rule.onNodeWithTag("ime_language_en").assertExists()
        rule.onNodeWithTag("ime_language_fa").assertExists()
        // Browse mode has no keypad; tapping the search bar opens the built-in search keypad.
        rule.onNodeWithTag("ime_search_key_g").assertDoesNotExist()
        startSearch()
        rule.onNodeWithTag("ime_search_key_g").assertExists()
        typeSearch("German")
        rule.waitForIdle()
        rule.onNodeWithText("german").assertExists()
        rule.onNodeWithTag("ime_language_de").assertExists().performClick()
        assertEquals(Language.GERMAN, selected)
        rule.onNodeWithTag("ime_language_picker").assertDoesNotExist()
        // UPDATE state through caller? callback in service updates controller; here manually update to reflect
        state = VoiceImeState(status = "Ready", language = Language.GERMAN)
        rule.waitForIdle()
        // reopening shows search cleared; select Automatic
        openLanguagePicker()
        rule.onNodeWithTag("ime_language_search").assertExists()
        rule.onNodeWithTag("ime_language_auto").performClick()
        assertEquals(Language.AUTO, selected)
        // unknown search shows localized empty state; clear via search field X and pick Persian
        openLanguagePicker()
        startSearch()
        typeSearch("zzzz")
        rule.waitForIdle()
        rule.onNodeWithTag("ime_language_fa").assertDoesNotExist()
        rule.onNodeWithTag("ime_language_empty").assertExists()
        rule.onNodeWithTag("ime_search_clear").performClick()
        rule.onNodeWithTag("ime_language_fa").assertExists().performClick()
        assertEquals(Language.PERSIAN, selected)
        // Persian search keypad works too, and the close button closes the picker
        openLanguagePicker()
        startSearch()
        rule.onNodeWithTag("ime_search_layout_key").performClick()
        typeSearch("فارسی")
        rule.waitForIdle()
        rule.onNodeWithTag("ime_language_fa").assertExists().performClick()
        assertEquals(Language.PERSIAN, selected)
        openLanguagePicker()
        rule.onNodeWithTag("ime_picker_close").performClick()
        rule.onNodeWithTag("ime_language_picker").assertDoesNotExist()
    }
    @Test fun searchKeypadBackspaceSpaceAndDoneWork() {
        val s = strings()
        rule.setContent {
            TinyAsrTheme { VoiceImePanel(VoiceImeState(status = "Ready", language = Language.AUTO), languages, s, ImePanelActions()) }
        }
        rule.waitForIdle()
        openLanguagePicker()
        startSearch()
        typeSearch("gerx")
        rule.waitForIdle()
        rule.onNodeWithTag("ime_language_de").assertDoesNotExist()
        rule.onNodeWithTag("ime_search_backspace").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("ime_language_de").assertExists()
        // Search keypad covers all rows backspace, layout toggle and close/picker semantics.
        rule.onNodeWithTag("ime_search_layout_key").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("ime_search_key_ض").assertExists()
        rule.onNodeWithTag("ime_search_backspace").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("ime_search_key_ض").assertExists()
        rule.onNodeWithTag("ime_picker_close").performClick()
        rule.onNodeWithTag("ime_language_picker").assertDoesNotExist()
    }
    @Test fun defaultPanelActionsAreSafeNoOps() {
        val defaults = ImePanelActions()
        defaults.onKey("a"); defaults.onBackspace(); defaults.onSpace(); defaults.onEnter()
        defaults.onMic(); defaults.onCopy(); defaults.onClear(); defaults.onHide(); defaults.onOpenApp()
        defaults.onSelectLanguage(Language.AUTO); defaults.onTranslateToggle()
        defaults.onSelectTranslateTarget("en"); defaults.onToggleNumberRow(true)
    }

    @Test fun gboardNumberRowTranslationTargetPickerOptionsAndCapsLock() {
        val keys = mutableListOf<String>()
        val targets = mutableListOf<String?>()
        val rowToggles = mutableListOf<Boolean>()
        var translateToggles = 0
        val s = strings()
        var state by mutableStateOf(
            VoiceImeState(
                status = "Ready", language = Language.PERSIAN, typingLayout = ImeTypingLayout.Persian,
                translationAvailable = true, translateEnabled = true, resolvedTarget = Language.ENGLISH, numberRow = true,
            )
        )
        val actions = ImePanelActions(
            onKey = { keys.add(it) },
            onTranslateToggle = { translateToggles++ },
            onSelectTranslateTarget = { targets.add(it) },
            onToggleNumberRow = { rowToggles.add(it) },
        ).copy(onSelectLanguage = {})
        val translateLanguages = loadTinyTranslateCatalog().languages
        rule.setContent {
            TinyAsrTheme { VoiceImePanel(state, languages, s, actions, translateLanguages) }
        }
        rule.waitForIdle()
        // Gboard number row present and types digits
        rule.onNodeWithTag("ime_number_1").assertExists().performClick()
        rule.onNodeWithTag("ime_number_0").assertExists().performClick()
        assertEquals(listOf("۱", "۰"), keys)
        // Persian layout auto-selected with all 32 Persian letters including ژ; target chip opens picker
        rule.onNodeWithText("ض").assertExists()
        for (letter in "ضصثقفغعهخحجچشسیبلاتنمکگظطزرذدپوژ") rule.onNodeWithText(letter.toString()).assertExists()
        // Gboard Persian order: row1 ends at ج, چ sits on row3 immediately before backspace.
        val jim = rule.onNodeWithText("ج").fetchSemanticsNode().boundsInRoot
        val che = rule.onNodeWithText("چ").fetchSemanticsNode().boundsInRoot
        val backspace = rule.onNodeWithTag("ime_backspace_key").fetchSemanticsNode().boundsInRoot
        assertTrue("چ must be on the bottom row", che.top > jim.top)
        assertTrue("چ must sit left of/adjacent to backspace", che.left < backspace.left && backspace.left - che.right < 30f)
        rule.onNodeWithTag("ime_translate_toggle").assertExists()
        rule.onNodeWithTag("ime_translate_target_button").assertExists().performClick()
        rule.onNodeWithTag("ime_translate_target_picker").assertExists()
        rule.onNodeWithTag("ime_translate_target_auto").assertExists()
        rule.onNodeWithTag("ime_translate_target_en").assertExists()
        rule.onNodeWithTag("ime_translate_target_fa").assertExists()
        rule.onNodeWithTag("ime_translate_target_search").performClick()
        rule.waitForIdle()
        typeSearch("German")
        rule.waitForIdle()
        rule.onNodeWithTag("ime_translate_target_de").assertExists().performClick()
        assertEquals(listOf<String?>("de"), targets)
        rule.onNodeWithTag("ime_translate_target_picker").assertDoesNotExist()
        // reopen and pick automatic; search with no results then clear with the X
        rule.onNodeWithTag("ime_translate_target_button").performClick()
        rule.onNodeWithTag("ime_translate_target_search").performClick()
        rule.waitForIdle()
        typeSearch("zzzz")
        rule.waitForIdle()
        rule.onNodeWithTag("ime_translate_target_fa").assertDoesNotExist()
        rule.onNodeWithTag("ime_translate_target_empty").assertExists()
        rule.onNodeWithTag("ime_search_clear").performClick()
        rule.onNodeWithTag("ime_translate_target_auto").performClick()
        assertEquals(listOf("de", null), targets)
        // options panel: number-row toggle, translate switch, language/target links
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_options_panel").assertExists()
        rule.onNodeWithTag("ime_number_row_toggle").performClick()
        assertEquals(listOf(false), rowToggles)
        rule.onNodeWithTag("ime_translate_switch").performClick()
        assertEquals(1, translateToggles)
        rule.onNodeWithTag("ime_options_translate_target").performClick()
        rule.onNodeWithTag("ime_translate_target_picker").assertExists()
        rule.onNodeWithTag("ime_picker_close").performClick()
        rule.onNodeWithTag("ime_translate_target_picker").assertDoesNotExist()
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_options_language").performClick()
        rule.onNodeWithTag("ime_language_picker").assertExists()
        rule.onNodeWithTag("ime_picker_close").performClick()
        // direct toolbar translate toggle
        rule.onNodeWithTag("ime_translate_toggle").performClick()
        assertEquals(2, translateToggles)
        // number row hidden when disabled; translate target chip hidden when translation disabled
        state = state.copy(numberRow = false, translateEnabled = false, translateTarget = Language.ENGLISH, resolvedTarget = Language.ENGLISH)
        rule.waitForIdle()
        rule.onNodeWithTag("ime_number_1").assertDoesNotExist()
        rule.onNodeWithTag("ime_translate_target_button").assertDoesNotExist()
        // translation unavailable hides toggle
        state = state.copy(translationAvailable = false)
        rule.waitForIdle()
        rule.onNodeWithTag("ime_translate_toggle").assertDoesNotExist()
        // switch to English layout for caps lock (shift cycle: Single -> Caps -> Off)
        state = state.copy(language = Language.ENGLISH, typingLayout = ImeTypingLayout.English, numberRow = true)
        rule.waitForIdle()
        rule.onNodeWithText("q").assertExists()
        rule.onNodeWithTag("ime_shift_key").performClick()
        rule.onNodeWithText("Q").performClick() // Single consumed -> Off
        rule.onNodeWithTag("ime_shift_key").performClick() // Single
        rule.onNodeWithTag("ime_shift_key").performClick() // Caps
        rule.onNodeWithTag("ime_shift_key").assertContentDescriptionEquals(s.capsLock())
        rule.onNodeWithText("Q").performClick() // still caps
        rule.onNodeWithText("W").performClick()
        rule.onNodeWithTag("ime_shift_key").performClick() // Off
        rule.onNodeWithText("e").assertExists()
        assertTrue(keys.containsAll(listOf("Q", "W")))
    }

    @Test fun idleStatusHiddenTargetFallbackAndOverlayToggleEdges() {
        val s = strings()
        val targets = mutableListOf<String?>()
        var toggles = 0
        var state by mutableStateOf(
            VoiceImeState(
                status = s.statusIdle(), language = Language.AUTO, translationAvailable = true,
                translateEnabled = true, resolvedTarget = null, numberRow = true,
            )
        )
        val actions = ImePanelActions(
            onTranslateToggle = { toggles++ },
            onSelectTranslateTarget = { targets.add(it) },
        )
        rule.setContent {
            TinyAsrTheme { VoiceImePanel(state, languages, s, actions, loadTinyTranslateCatalog().languages) }
        }
        rule.waitForIdle()
        // idle status text is hidden to keep the Gboard toolbar clean
        rule.onNodeWithTag("ime_status").assertDoesNotExist()
        // no resolved target yet -> Auto target chip; opens picker, auto row selected
        rule.onNodeWithTag("ime_translate_target_button").assertTextEquals("Auto").performClick()
        rule.onNodeWithTag("ime_translate_target_auto").assertExists().performClick()
        assertEquals(listOf<String?>(null), targets)
        // opening options panel replaces the toolbar; its own close button closes it
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_options_panel").assertExists()
        rule.onNodeWithTag("ime_options_close").performClick()
        rule.onNodeWithTag("ime_options_panel").assertDoesNotExist()
        // translation disabled: options panel hides translation rows, language link works
        state = state.copy(translateEnabled = false)
        rule.waitForIdle()
        rule.onNodeWithTag("ime_translate_target_button").assertDoesNotExist()
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_number_row_toggle").assertExists()
        rule.onNodeWithTag("ime_translate_switch").assertExists()
        rule.onNodeWithTag("ime_options_translate_target").assertDoesNotExist()
        rule.onNodeWithTag("ime_options_language").performClick()
        rule.onNodeWithTag("ime_language_picker").assertExists()
        // Picker replaces the toolbar with a full-height panel and closes via its own close button.
        rule.onNodeWithTag("ime_layout_key").assertDoesNotExist()
        rule.onNodeWithTag("ime_picker_close").performClick()
        rule.onNodeWithTag("ime_language_picker").assertDoesNotExist()
        // translation unavailable + permission needed + error status
        state = state.copy(translationAvailable = false, permissionNeeded = true, statusIsError = true, status = s.statusError("x"), translateEnabled = true)
        rule.waitForIdle()
        rule.onNodeWithTag("ime_status").assertTextEquals(s.statusError("x"))
        rule.onNodeWithTag("ime_open_app_button").assertExists()
        rule.onNodeWithTag("ime_translate_toggle").assertDoesNotExist()
        // clicking mic when not listening and translation unavailable keeps toggle hidden
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_options_panel").assertExists()
        rule.onNodeWithTag("ime_translate_switch").assertDoesNotExist()
    }

    @Test fun compactToolbarKeepsAllControlsReachableAndClosesOverlayWhilePreparing() {
        val clicks = mutableListOf<String>()
        var state by mutableStateOf(
            VoiceImeState(
                status = "Listening…", listening = true, language = Language.GERMAN,
                transcript = "سلام", translationAvailable = true, translateEnabled = true,
                resolvedTarget = Language.ENGLISH, numberRow = true,
            )
        )
        val actions = ImePanelActions(
            onKey = {}, onCopy = { clicks.add("copy") }, onClear = { clicks.add("clear") },
            onHide = { clicks.add("hide") }, onTranslateToggle = { clicks.add("translate") },
            onSelectTranslateTarget = {}, onSelectLanguage = {},
        )
        rule.setContent {
            TinyAsrTheme { VoiceImePanel(state, languages, strings(), actions, loadTinyTranslateCatalog().languages) }
        }
        rule.waitForIdle()
        for (tag in listOf("ime_status", "ime_copy_button", "ime_clear_button", "ime_layout_key", "ime_translate_toggle", "ime_translate_target_button", "ime_options_button", "ime_hide_button")) {
            rule.onNodeWithTag(tag).assertExists()
        }
        rule.onNodeWithTag("ime_copy_button").performClick()
        rule.onNodeWithTag("ime_clear_button").performClick()
        rule.onNodeWithTag("ime_translate_toggle").performClick()
        rule.onNodeWithTag("ime_hide_button").performClick()
        assertEquals(listOf("copy", "clear", "translate", "hide"), clicks)
        // Opening options while preparing is closed automatically when busy state starts
        state = state.copy(listening = false, preparing = false, status = "Ready")
        rule.waitForIdle()
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_options_panel").assertExists()
        state = state.copy(preparing = true, status = "Preparing…")
        rule.waitForIdle()
        rule.onNodeWithTag("ime_options_panel").assertDoesNotExist()
        // Showing the keyboard again (presentationRevision bump) dismisses any lingering overlay.
        state = state.copy(preparing = false, listening = false, status = "Ready")
        rule.waitForIdle()
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_options_panel").assertExists()
        state = state.copy(presentationRevision = state.presentationRevision + 1)
        rule.waitForIdle()
        rule.onNodeWithTag("ime_options_panel").assertDoesNotExist()
    }


    @Test fun persianDigitsSymbolsPunctuationZwnjAndLayoutPersistenceCallback() {
        val keys = mutableListOf<String>()
        val layouts = mutableListOf<ImeTypingLayout>()
        var state by mutableStateOf(
            VoiceImeState(
                status = "Ready", language = Language.PERSIAN, typingLayout = ImeTypingLayout.Persian,
                numberRow = false, translationAvailable = true, translateEnabled = true,
                resolvedTarget = Language.ENGLISH,
            )
        )
        val s = strings()
        val actions = ImePanelActions(
            onKey = { keys.add(it) },
            onSelectTypingLayout = { layouts.add(it) },
            onSelectLanguage = {},
        )
        rule.setContent {
            TinyAsrTheme { VoiceImePanel(state, languages, s, actions, loadTinyTranslateCatalog().languages, loadTinyTranslateCatalog()) }
        }
        rule.waitForIdle()
        rule.onNodeWithText("?۱۲۳").assertExists()
        // Persian numbers page uses Persian digits and Persian punctuation.
        rule.onNodeWithTag("ime_page_toggle").performClick()
        rule.onNodeWithText("۱").assertExists().performClick()
        rule.onNodeWithText("؟").assertExists().performClick()
        // Symbols page exposes localized symbols and a ZWNJ key.
        rule.onNodeWithTag("ime_page_toggle").performClick()
        rule.onNodeWithTag("ime_zwnj_key").assertContentDescriptionEquals(s.zwnj()).performClick()
        rule.onNodeWithText("٪").assertExists().performClick()
        assertEquals(listOf("۱", "؟", "\u200C", "٪"), keys)
        rule.onNodeWithTag("ime_letters_key").performClick()
        rule.onNodeWithText("ض").assertExists()
        // Toggling layout notifies controller so typing layout persists across keyboard reopens.
        rule.onNodeWithTag("ime_layout_key").performClick()
        rule.waitForIdle()
        assertEquals(listOf(ImeTypingLayout.English), layouts)
        rule.onNodeWithText("q").assertExists()
    }

    @Test fun editorActionsPreparingMicInputKindOptionsSwitchAndRtlKeyOrder() {
        val enters = mutableListOf<String>()
        val switches = mutableListOf<Boolean>()
        var state by mutableStateOf(
            VoiceImeState(
                status = "Preparing…", preparing = true, language = Language.ENGLISH, typingLayout = ImeTypingLayout.English,
                editorAction = ImeEditorAction.Search, inputKind = ImeInputKind.Number, numberRow = false,
                translationAvailable = true, translateEnabled = true, resolvedTarget = Language.ENGLISH,
            )
        )
        val s = strings()
        val actions = ImePanelActions(
            onEnter = { enters.add("enter") },
            onMic = { enters.add("mic") },
            onToggleNumberRow = { switches.add(it) },
            onSwitchKeyboard = { enters.add("switch") },
            onSelectLanguage = {},
        )
        rule.setContent {
            TinyAsrTheme { VoiceImePanel(state, languages, s, actions, loadTinyTranslateCatalog().languages, loadTinyTranslateCatalog()) }
        }
        rule.waitForIdle()
        // Numeric input opens numbers page by default; letters key returns to QWERTY.
        rule.onNodeWithText("q").assertDoesNotExist()
        rule.onNodeWithText("1").assertExists()
        rule.onNodeWithTag("ime_letters_key").performClick()
        rule.onNodeWithText("q").assertExists()
        // Editor action changes the Enter key description and still dispatches onEnter.
        rule.onNodeWithTag("ime_enter_key").assertContentDescriptionEquals(s.actionSearch()).performClick()
        state = state.copy(editorAction = ImeEditorAction.Send)
        rule.waitForIdle()
        rule.onNodeWithTag("ime_enter_key").assertContentDescriptionEquals(s.actionSend())
        state = state.copy(editorAction = ImeEditorAction.Done)
        rule.waitForIdle()
        rule.onNodeWithTag("ime_enter_key").assertContentDescriptionEquals(s.actionDone())
        // Preparing counts as a busy mic (tapping cancels) and shows stop semantics.
        rule.onNodeWithTag("ime_mic_button").assertContentDescriptionEquals(s.micStop()).performClick()
        // Options panel toggles are proper switch semantics and can close/switch keyboard.
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_options_panel").assertExists()
        rule.onNodeWithTag("ime_number_row_toggle").assertIsOff().performClick()
        assertEquals(listOf(true), switches)
        rule.onNodeWithTag("ime_options_switch_keyboard").performClick()
        rule.onNodeWithTag("ime_options_panel").assertDoesNotExist()
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_options_close").performClick()
        rule.onNodeWithTag("ime_options_panel").assertDoesNotExist()
        assertEquals(listOf("enter", "mic", "switch"), enters)
    }

    @Test fun rtlSystemLocaleKeepsPhysicalKeyboardOrderLtr() {
        val state = VoiceImeState(
            status = "Ready", language = Language.ENGLISH, typingLayout = ImeTypingLayout.English,
            numberRow = false,
        )
        rule.setContent {
            CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                TinyAsrTheme { VoiceImePanel(state, languages, strings(), ImePanelActions()) }
            }
        }
        rule.waitForIdle()
        val qLeft = rule.onNodeWithText("q").fetchSemanticsNode().boundsInRoot.left
        val wLeft = rule.onNodeWithText("w").fetchSemanticsNode().boundsInRoot.left
        val eLeft = rule.onNodeWithText("e").fetchSemanticsNode().boundsInRoot.left
        assertTrue("Q must stay left of W in RTL locales ($qLeft vs $wLeft)", qLeft < wLeft)
        assertTrue("W must stay left of E in RTL locales ($wLeft vs $eLeft)", wLeft < eLeft)
    }

    @Test fun translateTargetPickerFiltersSourceLanguageAndOptionsShowNativeNames() {
        val catalog = loadTinyTranslateCatalog()
        val s = strings()
        var state by mutableStateOf(
            VoiceImeState(
                status = "Ready", language = Language.PERSIAN, typingLayout = ImeTypingLayout.Persian,
                translationAvailable = true, translateEnabled = true, translateTarget = null,
                resolvedTarget = Language.ENGLISH, numberRow = false,
            )
        )
        rule.setContent {
            TinyAsrTheme { VoiceImePanel(state, languages, s, ImePanelActions(onSelectLanguage = {}), catalog.languages, catalog) }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("ime_translate_target_button").performClick()
        rule.onNodeWithTag("ime_translate_target_picker").assertExists()
        // Same language as the speech source is not offered.
        rule.onNodeWithTag("ime_translate_target_fa").assertDoesNotExist()
        rule.onNodeWithTag("ime_translate_target_en").assertExists()
        rule.onNodeWithTag("ime_picker_close").performClick()
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_options_translate_target").assertExists()
        rule.onNodeWithText("English").assertExists()
    }

    @Test fun autoCapitalizationAfterSentenceAndDoubleSpacePeriod() {
        val keys = mutableListOf<String>()
        var backs = 0
        val state = VoiceImeState(
            status = "Ready", language = Language.ENGLISH, typingLayout = ImeTypingLayout.English,
            numberRow = false, inputKind = ImeInputKind.Text,
        )
        val actions = ImePanelActions(
            onKey = { keys.add(it) },
            onBackspace = { backs++; keys.add("BACK") },
            onSpace = { keys.add("SPACE") },
            onEnter = { keys.add("ENTER") },
        )
        rule.setContent { TinyAsrTheme { VoiceImePanel(state, languages, strings(), actions) } }
        rule.waitForIdle()
        // First letter starts lowercase; after a period the next letter is auto-capitalized.
        rule.onNodeWithText("q").performClick()
        rule.onNodeWithText(".").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Q").assertExists().performClick()
        // Enter also triggers auto-capitalization for the next sentence.
        rule.onNodeWithTag("ime_enter_key").performClick()
        rule.waitForIdle()
        rule.onNodeWithText("Q").assertExists().performClick()
        rule.waitForIdle()
        // Double-space inserts a period (deletes the second space) and auto-capitalizes.
        rule.onNodeWithTag("ime_space_key").performClick()
        rule.onNodeWithTag("ime_space_key").performClick()
        rule.waitForIdle()
        assertTrue(keys.contains("."))
        assertEquals(1, backs)
        rule.onNodeWithText("Q").assertExists()
    }

    @Test fun suggestionsEmojiClipboardLongPressLanguageAndAlternates() {
        var suggestions = mutableListOf<String>()
        var pastes = 0
        var cycles = 0
        val keys = mutableListOf<String>()
        val state = VoiceImeState(
            status = "Ready", language = Language.ENGLISH, typingLayout = ImeTypingLayout.English,
            numberRow = false, suggestions = listOf("hello", "help", "here"),
        )
        val actions = ImePanelActions(
            onKey = { keys.add(it) },
            onSuggestion = { suggestions.add(it) },
            onPaste = { pastes++ },
            onCycleLanguage = { cycles++ },
        )
        rule.setContent { TinyAsrTheme { VoiceImePanel(state, languages, strings(), actions) } }
        rule.waitForIdle()
        // Suggestion strip chips.
        rule.onNodeWithTag("ime_suggestion_bar").assertExists()
        rule.onNodeWithTag("ime_suggestion_0").assertTextEquals("hello").performClick()
        rule.onNodeWithTag("ime_suggestion_2").performClick()
        assertEquals(listOf("hello", "here"), suggestions)
        // Long-press on the globe opens the voice-language picker (tap toggles typing layout).
        rule.onNodeWithTag("ime_layout_key").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithTag("ime_language_picker").assertExists()
        rule.onNodeWithTag("ime_picker_close").performClick()
        assertEquals(0, cycles)
        // Options includes clipboard paste.
        rule.onNodeWithTag("ime_options_button").performClick()
        rule.onNodeWithTag("ime_options_paste").performClick()
        assertEquals(1, pastes)
        rule.onNodeWithTag("ime_options_close").performClick()
        // Emoji page via symbols.
        rule.onNodeWithTag("ime_page_toggle").performClick()
        rule.onNodeWithTag("ime_page_toggle").performClick()
        rule.onNodeWithTag("ime_emoji_button").performClick()
        rule.onNodeWithTag("ime_emoji_😀").assertExists().performClick()
        assertTrue(keys.contains("😀"))
        // Categories provide a much larger emoji set (food, travel, symbols, flags).
        rule.onNodeWithTag("ime_emoji_tab_3").performClick()
        rule.onNodeWithTag("ime_emoji_🍎").assertExists().performClick()
        rule.onNodeWithTag("ime_emoji_tab_4").performClick()
        rule.onNodeWithTag("ime_emoji_🚗").assertExists().performClick()
        rule.onNodeWithTag("ime_emoji_tab_7").performScrollTo().performClick()
        rule.onNodeWithTag("ime_emoji_🏁").assertExists().performClick()
        assertTrue(keys.contains("🍎") && keys.contains("🚗") && keys.contains("🏁"))
        rule.onNodeWithTag("ime_letters_key").performClick()
        rule.onNodeWithText("q").assertExists()
        // Long-press alternate popup on a letter key.
        rule.onNodeWithText("q").performTouchInput { longClick() }
        rule.waitForIdle()
        rule.onNodeWithTag("ime_alternates_popup").assertExists()
        rule.onNodeWithTag("ime_alt_1").performClick()
        assertTrue(keys.contains("1"))
    }

    @Test fun swipeBackspaceDeletesWordAndSpacebarDragMovesCursor() {
        var deleteWords = 0
        var backs = 0
        var spaces = 0
        var moves = mutableListOf<Int>()
        val state = VoiceImeState(
            status = "Ready", language = Language.ENGLISH, typingLayout = ImeTypingLayout.English,
            numberRow = false, suggestions = emptyList(),
        )
        val actions = ImePanelActions(
            onBackspace = { backs++ },
            onDeleteWord = { deleteWords++ },
            onSpace = { spaces++ },
            onMoveCursor = { moves.add(it) },
        )
        rule.setContent { TinyAsrTheme { VoiceImePanel(state, languages, strings(), actions) } }
        rule.waitForIdle()
        rule.onNodeWithTag("ime_backspace_key").performTouchInput { swipeLeft() }
        rule.waitForIdle()
        assertEquals(1, deleteWords)
        rule.onNodeWithTag("ime_space_key").performTouchInput { swipeRight() }
        rule.waitForIdle()
        assertTrue("spacebar drag should move cursor: $moves", moves.isNotEmpty())
        assertEquals("spacebar drag must not insert a space", 0, spaces)
        // Plain tap still inserts a space (semantics/pointer gesture tap).
        rule.onNodeWithTag("ime_space_key").performClick()
        rule.waitForIdle()
        assertEquals(1, spaces)
    }

    @Test fun keyPressShowsPopupPreviewAndDisappearsOnRelease() {
        val state = VoiceImeState(
            status = "Ready", language = Language.ENGLISH, typingLayout = ImeTypingLayout.English,
            numberRow = false, suggestions = emptyList(),
        )
        rule.setContent { TinyAsrTheme { VoiceImePanel(state, languages, strings(), ImePanelActions()) } }
        rule.waitForIdle()
        rule.onNodeWithTag("ime_key_q").performTouchInput { down(center) }
        rule.waitForIdle()
        rule.onNodeWithTag("ime_key_preview").assertExists()
        rule.onNodeWithTag("ime_key_q").performTouchInput { up() }
        rule.waitForIdle()
        rule.onNodeWithTag("ime_key_preview").assertDoesNotExist()
    }
}

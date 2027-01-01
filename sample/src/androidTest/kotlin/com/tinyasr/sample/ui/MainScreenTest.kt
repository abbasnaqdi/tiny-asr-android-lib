package com.tinyasr.sample.ui

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import com.tinyasr.android.RecognitionMode
import com.tinyasr.android.loadTinyTranslateCatalog
import com.tinyasr.sample.domain.DownloadPhase
import com.tinyasr.sample.domain.InstalledModelInfo
import com.tinyasr.sample.domain.UpdateChannel
import com.tinyasr.sample.domain.ModelUpdateProgress
import com.tinyasr.sample.presentation.CacheInfo
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.RecognitionSettings
import com.tinyasr.sample.domain.ThemeMode
import com.tinyasr.sample.presentation.MainActions
import com.tinyasr.sample.presentation.MainUiState
import com.tinyasr.sample.presentation.ModelUpdateUi
import com.tinyasr.sample.presentation.PreparationUi
import com.tinyasr.sample.presentation.TranscriptUi
import com.tinyasr.sample.presentation.UiError
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class MainScreenTest {
    @get:Rule val rule = createComposeRule()

    private val persian: LanguageInfo = Language.catalog().first { it.code == "fa" }
    private val english: LanguageInfo = Language.catalog().first { it.code == "en" }

    private fun setState(initial: MainUiState, actions: MainActions = MainActions()) {
        rule.setContent { TinyAsrTheme { MainScreen(initial, actions) } }
        rule.waitForIdle()
    }

    @Test fun emptyStateShowsBrandAndActions() {
        var langClicks = 0; var settingsClicks = 0; var openClicks = 0; var recordClicks = 0
        setState(MainUiState(), MainActions(
            onLanguageClick = { langClicks++ }, onSettingsClick = { settingsClicks++ },
            onOpenFile = { openClicks++ }, onRecordClick = { recordClicks++ },
        ))
        rule.onNodeWithText("TinyASR").assertExists()
        rule.onNodeWithText("Speak.").assertExists()
        rule.onNodeWithTag("empty_state").assertTextContains("Record a thought or open an audio file.\nEverything stays on this device.", substring = true)
        rule.onNodeWithTag("open_file_hint").assertExists().assertTextContains("Open audio", substring = true)
        rule.onNodeWithTag("language_pill").assertExists().assertTextContains("Auto")
        rule.onNodeWithText("Detects the spoken language").assertExists()
        rule.onNodeWithTag("settings_button").performClick()
        rule.onNodeWithTag("language_pill").performClick()
        rule.onNodeWithTag("open_file_button").performClick()
        rule.onNodeWithTag("record_button").performClick()
        rule.waitForIdle()
        assertEquals(1, langClicks); assertEquals(1, settingsClicks); assertEquals(1, openClicks); assertEquals(1, recordClicks)
        rule.onNodeWithTag("open_file_button").assertIsEnabled()
        rule.onNodeWithTag("record_button").assertIsEnabled()
    }

    @Test fun explicitLanguagePillShowsNativeName() {
        setState(MainUiState(language = Language.PERSIAN, languageInfo = persian, preparation = PreparationUi.Ready))
        rule.onNodeWithTag("language_pill").assertTextContains("فارسی")
        rule.onNodeWithText("Detects the spoken language").assertDoesNotExist()
    }

    @Test fun preparingStateShowsProgressAndDisablesRecord() {
        setState(MainUiState(preparation = PreparationUi.Preparing("Downloading Language model · 12.0 MB / 35.8 MB", 0.34f)))
        rule.onNodeWithTag("preparing_row").assertExists()
        rule.onNodeWithText("Downloading Language model · 12.0 MB / 35.8 MB").assertExists()
        rule.onNodeWithTag("progress_percent", useUnmergedTree = true).assertTextEquals("34%")
        rule.onNodeWithTag("record_button").assertIsNotEnabled()
    }

    @Test fun indeterminatePreparing() {
        setState(MainUiState(preparation = PreparationUi.Preparing("Loading فارسی…", null)))
        rule.onNodeWithTag("preparing_row").assertExists()
        rule.onNodeWithText("Loading فارسی…").assertExists()
        rule.onNodeWithTag("progress_percent", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun errorBannerRetryAndDismiss() {
        var retries = 0; var dismisses = 0
        setState(MainUiState(
            error = UiError("boom"),
            preparation = PreparationUi.Failed("boom"),
            cache = CacheInfo(1, 10_000_000),
        ), MainActions(onRetryPrepare = { retries++ }, onDismissError = { dismisses++ }))
        rule.onNodeWithTag("error_banner").assertExists().assertTextContains("boom")
        rule.onNodeWithTag("error_retry").performClick()
        rule.onNodeWithTag("error_dismiss").performClick()
        rule.waitForIdle()
        assertEquals(1, retries); assertEquals(1, dismisses)
    }

    @Test fun errorWithoutPreparationFailureHasNoRetry() {
        setState(MainUiState(error = UiError("file broken")))
        rule.onNodeWithTag("error_banner").assertTextContains("file broken")
        rule.onNodeWithTag("error_retry").assertDoesNotExist()
    }

    @Test fun recordingShowsPartialAndStop() {
        var clicks = 0
        setState(MainUiState(
            language = Language.PERSIAN, languageInfo = persian, recording = true, preparation = PreparationUi.Ready,
            transcript = TranscriptUi(committed = "سلام", partial = "دنیا"),
        ), MainActions(onRecordClick = { clicks++ }))
        rule.onNodeWithTag("record_button").assertTextContains("Stop").performClick()
        rule.onNodeWithTag("status_text").assertTextEquals("Listening…")
        rule.onNodeWithTag("transcript").assertTextEquals("سلام دنیا")
        rule.onNodeWithTag("clear_transcript").assertDoesNotExist()
        rule.onNodeWithTag("open_file_button").assertIsNotEnabled()
        rule.waitForIdle()
        assertEquals(1, clicks)
    }

    @Test fun recordingWithEmptyTranscriptShowsListening() {
        setState(MainUiState(recording = true, transcript = TranscriptUi()))
        rule.onNodeWithTag("status_text").assertTextEquals("Listening…")
        rule.onNodeWithTag("empty_state").assertDoesNotExist()
        rule.onNodeWithTag("record_button").assertTextContains("Stop")
    }

    @Test fun fileProgressRowAndDisabledActions() {
        setState(MainUiState(transcribingFile = true, fileProgress = 0.42f, transcript = TranscriptUi(committed = "Hi", isFinal = true)))
        rule.onNodeWithTag("progress_row").assertExists().assertTextContains("42%", substring = true)
        rule.onNodeWithTag("open_file_button").assertIsNotEnabled()
        rule.onNodeWithTag("record_button").assertIsNotEnabled()
        rule.onNodeWithTag("transcript").assertTextEquals("Hi")
    }

    @Test fun indeterminateFileProgress() {
        setState(MainUiState(transcribingFile = true, fileProgress = null))
        rule.onNodeWithTag("progress_row").assertExists().assertTextContains("…", substring = true)
    }

    @Test fun transcriptDirectionPersianRtlEnglishLtr() {
        var state by mutableStateOf(MainUiState(transcript = TranscriptUi(committed = "سلام دنیا", isFinal = true)))
        rule.setContent { TinyAsrTheme { MainScreen(state, MainActions()) } }
        rule.waitForIdle()
        rule.onNodeWithTag("transcript").assertTextEquals("سلام دنیا")
        assertEquals(LayoutDirection.Rtl, rule.onNodeWithTag("transcript").fetchSemanticsNode().layoutInfo.layoutDirection)
        state = MainUiState(transcript = TranscriptUi(committed = "Hello world", isFinal = true))
        rule.waitForIdle()
        rule.onNodeWithTag("transcript").assertTextEquals("Hello world")
        assertEquals(LayoutDirection.Ltr, rule.onNodeWithTag("transcript").fetchSemanticsNode().layoutInfo.layoutDirection)
        rule.onNodeWithTag("clear_transcript").assertExists()
    }

    @Test fun clearTranscriptCallback() {
        var clears = 0
        setState(MainUiState(transcript = TranscriptUi(committed = "Hello", isFinal = true), preparation = PreparationUi.Ready), MainActions(onClearTranscript = { clears++ }))
        rule.onNodeWithTag("clear_transcript").performClick()
        rule.waitForIdle()
        assertEquals(1, clears)
    }

    @Test fun detectedLanguageChip() {
        setState(MainUiState(language = Language.AUTO, detectedLanguage = persian, transcript = TranscriptUi(committed = "سلام", isFinal = true)))
        rule.onNodeWithTag("detected_chip").assertExists().assertTextContains("Detected · فارسی")
    }

    @Test fun languageSheetSearchAndSelect() {
        var selected: Language? = null
        var dismissed = 0
        setState(MainUiState(
            languageSheetOpen = true,
            language = Language.PERSIAN,
            languageInfo = persian,
            installedPacks = setOf("fa"),
            packSizes = mapOf("fa" to 35_815_700L, "uz" to 34_192_850L),
        ), MainActions(onSelectLanguage = { selected = it }, onDismissLanguageSheet = { dismissed++ }))
        rule.onNodeWithTag("language_search").assertExists()
        rule.onNodeWithTag("language_row_auto").assertExists().assertTextContains("Automatic")
        rule.onNodeWithTag("language_search").performTextInput("uz-cyrl")
        rule.waitForIdle()
        rule.onNodeWithTag("language_row_uz-Cyrl").assertExists().assertTextContains("Uzbek (Cyrillic)", substring = true)
        rule.onNodeWithTag("language_row_uz-Cyrl").performClick()
        rule.waitForIdle()
        assertEquals("uz-Cyrl", selected?.code)
        rule.onNodeWithTag("language_search").performTextClearance()
        rule.onNodeWithTag("language_search").performTextInput("فارسی")
        rule.waitForIdle()
        rule.onNodeWithTag("language_row_fa").assertExists().assertTextContains("Installed", substring = true)
            .assertTextContains("34.2 MB", substring = true).performClick()
        assertEquals("fa", selected?.code)
        rule.onNodeWithTag("language_search").performTextClearance()
        rule.onNodeWithTag("language_search").performTextInput("zzzz-nothing")
        rule.waitForIdle()
        rule.onNodeWithTag("language_row_fa").assertDoesNotExist()
        rule.onNodeWithContentDescription("Clear search").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("language_row_auto").performClick()
        assertEquals("auto", selected?.code)
    }

    @Test fun settingsSheetInteractions() {
        var paragraphing: Boolean? = null; var lowCpu: Boolean? = null; var beam: Int? = null; var threads: Int? = null; var cleared = 0; var dismissed = 0
        setState(MainUiState(
            settingsSheetOpen = true,
            settings = RecognitionSettings(paragraphing = true, lowCpu = false, beamWidth = 2, threads = 2),
            cache = CacheInfo(2, 70L * 1024 * 1024),
            installedPacks = setOf("fa", "en-ru-uk"),
        ), MainActions(
            onToggleParagraphing = { paragraphing = it }, onToggleLowCpu = { lowCpu = it },
            onSetBeam = { beam = it }, onSetThreads = { threads = it }, onClearModels = { cleared++ },
            onDismissSettings = { dismissed++ },
        ))
        rule.onNodeWithTag("switch_paragraphing").performScrollTo().performClick()
        rule.onNodeWithTag("switch_lowcpu").performScrollTo().performClick()
        rule.onNodeWithTag("beam_plus").performScrollTo().performClick()
        rule.onNodeWithTag("threads_plus").performScrollTo().performClick()
        rule.onNodeWithTag("cache_info").performScrollTo().assertTextEquals("2 model files · 70.0 MB")
        rule.onNodeWithTag("clear_models").performScrollTo().performClick()
        rule.onNodeWithTag("clear_models_dialog").assertExists()
        rule.onNodeWithTag("clear_models_cancel").performClick()
        rule.onNodeWithTag("clear_models_dialog").assertDoesNotExist()
        assertEquals(0, cleared)
        rule.onNodeWithTag("clear_models").performScrollTo().performClick()
        rule.onNodeWithTag("clear_models_confirm").performClick()
        rule.onNodeWithTag("about_text").performScrollTo().assertTextContains("TinyASR", substring = true)
        rule.onNodeWithTag("about_author").performScrollTo().assertTextContains("Abbas Naqdi", substring = true)
        rule.waitForIdle()
        assertEquals(false, paragraphing); assertEquals(true, lowCpu); assertEquals(3, beam); assertEquals(3, threads)
        assertEquals(1, cleared)
        rule.onNodeWithTag("beam_value").performScrollTo().assertTextEquals("2")
        rule.onNodeWithTag("threads_value").performScrollTo().assertTextEquals("2")
    }

    @Test fun settingsStepperLimits() {
        setState(MainUiState(settingsSheetOpen = true, settings = RecognitionSettings(beamWidth = 0, threads = 0), cache = CacheInfo(0, 0)))
        rule.onNodeWithTag("beam_minus").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("threads_minus").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("beam_value").performScrollTo().assertTextEquals("Default")
        rule.onNodeWithTag("threads_value").performScrollTo().assertTextEquals("Auto")
        rule.onNodeWithTag("clear_models").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("cache_info").performScrollTo().assertTextEquals("0 model files · 0 B")
    }

    @Test fun themeToggleCopyAndShareCallbacks() {
        var toggled: Boolean? = null; var copies = 0; var shares = 0
        setState(
            MainUiState(
                transcript = TranscriptUi(committed = "Hello world", isFinal = true),
                preparation = PreparationUi.Ready,
            ),
            MainActions(onToggleTheme = { toggled = it }, onCopyTranscript = { copies++ }, onShareTranscript = { shares++ }),
        )
        rule.onNodeWithTag("theme_toggle").assertContentDescriptionEquals("Switch to dark theme").performClick()
        rule.onNodeWithTag("copy_transcript").performClick()
        rule.onNodeWithTag("share_transcript").performClick()
        rule.waitForIdle()
        assertEquals(false, toggled)
        assertEquals(1, copies); assertEquals(1, shares)
        rule.onNodeWithTag("open_file_hint").assertDoesNotExist()
    }

    @Test fun copiedStateShowsConfirmation() {
        setState(MainUiState(transcript = TranscriptUi(committed = "Hello", isFinal = true), preparation = PreparationUi.Ready, copied = true))
        rule.onNodeWithTag("copy_transcript").assertContentDescriptionContains("Copied!", substring = true)
    }

    @Test fun languageSheetPinsEnglishAndPersianAboveOthers() {
        setState(MainUiState(languageSheetOpen = true))
        rule.onNodeWithText("ENGLISH & PERSIAN").assertExists()
        val autoTop = rule.onNodeWithTag("language_row_auto").fetchSemanticsNode().boundsInRoot.top
        val enTop = rule.onNodeWithTag("language_row_en").fetchSemanticsNode().boundsInRoot.top
        val faTop = rule.onNodeWithTag("language_row_fa").fetchSemanticsNode().boundsInRoot.top
        val amTop = rule.onNodeWithTag("language_row_am").fetchSemanticsNode().boundsInRoot.top
        assertTrue("order auto=$autoTop en=$enTop fa=$faTop am=$amTop", autoTop < enTop && enTop < faTop && faTop < amTop)
    }

    @Test fun settingsInfoDialogsAndNewControls() {
        var theme: ThemeMode? = null; var lang: AppLanguage? = null; var mode: RecognitionMode? = null; var github = 0
        setState(
            MainUiState(
                settingsSheetOpen = true,
                themeMode = ThemeMode.System,
                appLanguage = AppLanguage.English,
                settings = RecognitionSettings(recognitionMode = RecognitionMode.Balanced),
            ),
            MainActions(
                onSetThemeMode = { theme = it },
                onSetAppLanguage = { lang = it },
                onSetRecognitionMode = { mode = it },
                onOpenGithub = { github++ },
            ),
        )
        rule.onNodeWithText("Follows your phone by default", substring = true).assertExists()
        rule.onNodeWithTag("theme_light").performScrollTo().performClick()
        rule.onNodeWithTag("mode_accurate").performScrollTo().performClick()
        rule.onNodeWithTag("info_paragraphing").performScrollTo().performClick()
        rule.onNodeWithTag("setting_info_dialog").assertExists()
        rule.onNodeWithTag("setting_info_text").assertTextContains("tinypar", substring = true)
        rule.onNodeWithTag("setting_info_confirm").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("setting_info_dialog").assertDoesNotExist()
        rule.onNodeWithTag("app_language_fa").performScrollTo().performClick()
        rule.onNodeWithTag("about_github").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(ThemeMode.Light, theme)
        assertEquals(RecognitionMode.Accurate, mode)
        assertEquals(AppLanguage.Persian, lang)
        assertEquals(1, github)
    }

    @Test fun darkThemeAndPersianRender() {
        rule.setContent {
            TinyAsrTheme(darkTheme = true) {
                MainScreen(
                    MainUiState(language = Language.PERSIAN, languageInfo = persian, preparation = PreparationUi.Ready, transcript = TranscriptUi(committed = "این سند بر اساس اطلاعات است.", isFinal = true)),
                    MainActions(),
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("transcript").assertExists().assertTextContains("این سند", substring = true)
        rule.onNodeWithTag("language_pill").assertTextContains("فارسی")
        rule.onNodeWithTag("theme_toggle").assertContentDescriptionEquals("Switch to light theme")
        rule.onNodeWithTag("settings_button").assertContentDescriptionEquals("Settings")
    }
    @Test fun copyShareVisibleWhileRecordingAndClearHidden() {
        setState(MainUiState(
            language = Language.PERSIAN, languageInfo = persian, recording = true,
            preparation = PreparationUi.Ready, transcript = TranscriptUi(committed = "سلام", partial = "دنیا"),
        ))
        rule.onNodeWithTag("copy_transcript").assertExists().assertIsEnabled().performClick()
        rule.onNodeWithTag("share_transcript").assertExists().assertIsEnabled()
        rule.onNodeWithTag("clear_transcript").assertDoesNotExist()
    }

    @Test fun keyboardSettingsSectionCallbacksAndInfoDialog() {
        var enable = 0; var pick = 0
        setState(MainUiState(settingsSheetOpen = true), MainActions(onEnableKeyboard = { enable++ }, onPickKeyboard = { pick++ }))
        rule.onNodeWithTag("info_keyboard").performScrollTo().performClick()
        rule.onNodeWithTag("setting_info_dialog").assertExists()
        rule.onNodeWithTag("setting_info_text").assertTextContains("InputMethodService", substring = true)
        rule.onNodeWithTag("setting_info_confirm").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("enable_keyboard").performScrollTo().performClick()
        rule.onNodeWithTag("pick_keyboard").performScrollTo().performClick()
        rule.waitForIdle()
        assertEquals(1, enable); assertEquals(1, pick)
        rule.onNodeWithTag("info_keyboard").performScrollTo().assertContentDescriptionContains("Voice typing keyboard", substring = true)
    }

    @Test fun defaultActionsAreSafeNoOps() {
        val a = MainActions()
        a.onLanguageClick(); a.onSettingsClick(); a.onToggleTheme(true); a.onOpenFile(); a.onRecordClick()
        a.onCopyTranscript(); a.onShareTranscript(); a.onClearTranscript(); a.onDismissError(); a.onRetryPrepare()
        a.onSelectLanguage(Language.AUTO); a.onDismissLanguageSheet(); a.onDismissSettings(); a.onToggleParagraphing(false)
        a.onToggleLowCpu(false); a.onSetBeam(0); a.onSetThreads(0); a.onSetRecognitionMode(RecognitionMode.Balanced)
        a.onSetThemeMode(ThemeMode.System); a.onSetAppLanguage(AppLanguage.English); a.onOpenGithub(); a.onClearModels()
        a.onEnableKeyboard(); a.onPickKeyboard()
        a.onToggleTranslation(true); a.onTranslationTargetClick(); a.onDismissTranslateLanguageSheet()
        a.onSelectTranslationTarget(Language.ENGLISH); a.onCopyTranslation(); a.onToggleKeyboardNumberRow(false)
        a.onCheckModelUpdates(); a.onToggleAutoModelUpdates(false)
    }

    @Test fun translationCardCopyAndHiddenWhenDisabled() {
        val catalog = loadTinyTranslateCatalog()
        var copies = 0
        setState(
            MainUiState(
                language = Language.PERSIAN, languageInfo = persian, preparation = PreparationUi.Ready,
                transcript = TranscriptUi(committed = "سلام دنیا", isFinal = true),
                translationEnabled = true, translatedText = "Hello world", translationTarget = Language.ENGLISH,
                translationLanguages = catalog.languages,
            ),
            MainActions(onCopyTranslation = { copies++ }),
        )
        rule.onNodeWithTag("translation_card").assertExists()
        rule.onNodeWithTag("translation_text").assertTextEquals("Hello world")
        rule.onNodeWithTag("copy_translation").performClick()
        assertEquals(1, copies)
    }

    @Test fun translatingCardShowsProgress() {
        val catalog = loadTinyTranslateCatalog()
        setState(
            MainUiState(
                language = Language.PERSIAN, languageInfo = persian, preparation = PreparationUi.Ready,
                transcript = TranscriptUi(committed = "سلام", isFinal = true),
                translationEnabled = true, translating = true, translationProgress = 0.5f,
                translationTarget = Language.ENGLISH, translationLanguages = catalog.languages,
            ),
            MainActions(),
        )
        rule.onNodeWithTag("translating_text").assertExists()
        rule.onNodeWithTag("translation_text").assertDoesNotExist()
        rule.onNodeWithTag("copy_translation").assertDoesNotExist()
    }

    @Test fun translationCardHiddenWhenDisabled() {
        setState(MainUiState(language = Language.PERSIAN, languageInfo = persian, transcript = TranscriptUi(committed = "سلام", isFinal = true)))
        rule.onNodeWithTag("translation_card").assertDoesNotExist()
    }

    @Test fun translateLanguageSheetSearchAndSelect() {
        val catalog = loadTinyTranslateCatalog()
        var selected: Language? = null
        var dismissed = 0
        setState(
            MainUiState(
                translateLanguageSheetOpen = true, translationTarget = Language.ENGLISH,
                translationLanguages = catalog.languages,
            ),
            MainActions(onSelectTranslationTarget = { selected = it }, onDismissTranslateLanguageSheet = { dismissed++ }),
        )
        rule.onNodeWithTag("translate_language_sheet").assertExists()
        rule.onNodeWithTag("translate_language_row_auto").assertExists()
        rule.onNodeWithTag("translate_language_row_en").assertExists()
        rule.onNodeWithTag("translate_language_row_fa").assertExists()
        rule.onNodeWithTag("translate_language_search").performTextInput("German")
        rule.waitForIdle()
        rule.onNodeWithTag("translate_language_row_de").assertExists().performClick()
        assertEquals(Language.GERMAN, selected)
        rule.onNodeWithTag("translate_language_search").performTextInput("zzz")
        rule.waitForIdle()
        rule.onNodeWithTag("translate_language_row_de").assertDoesNotExist()
        rule.onNodeWithTag("translate_language_search").performTextClearance()
        rule.onNodeWithTag("translate_language_row_fa").assertExists()
        // Taps on sheet surface/header do not dismiss; the scrim does.
        rule.onNodeWithTag("fast_sheet_surface").performClick()
        rule.onNodeWithTag("translate_language_sheet").assertExists()
        rule.onNodeWithTag("fast_sheet_scrim").performTouchInput { click(androidx.compose.ui.geometry.Offset(10f, 10f)) }
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }

    @Test fun settingsTranslationAndKeyboardNumberRowControls() {
        val catalog = loadTinyTranslateCatalog()
        var toggledTranslation: Boolean? = null
        var targetClicks = 0
        var numberRow: Boolean? = null
        setState(
            MainUiState(
                settingsSheetOpen = true, translationEnabled = true,
                translationTarget = Language.ENGLISH, translationLanguages = catalog.languages,
                keyboardNumberRow = true,
            ),
            MainActions(
                onToggleTranslation = { toggledTranslation = it },
                onTranslationTargetClick = { targetClicks++ },
                onToggleKeyboardNumberRow = { numberRow = it },
            ),
        )
        rule.onNodeWithTag("switch_translation").performScrollTo().assertIsOn().performClick()
        assertEquals(false, toggledTranslation)
        rule.onNodeWithTag("translation_target_row").performScrollTo().assertTextContains("English").performClick()
        assertEquals(1, targetClicks)
        rule.onNodeWithTag("switch_keyboard_number_row").performScrollTo().assertIsOn().performClick()
        assertEquals(false, numberRow)
        rule.onNodeWithTag("info_keyboard_number_row").performScrollTo().performClick()
        rule.onNodeWithTag("setting_info_dialog").assertExists()
        rule.onNodeWithTag("setting_info_text").assertTextContains("number row", substring = true, ignoreCase = true)
        rule.onNodeWithTag("setting_info_confirm").performClick()
        rule.waitForIdle()
        rule.onNodeWithTag("info_translation").performScrollTo().performClick()
        rule.onNodeWithTag("setting_info_text").assertTextContains("TinyTranslate", substring = true)
        rule.onNodeWithTag("setting_info_confirm").performClick()
        rule.waitForIdle()
    }

    @Test fun modelUpdateSettingsControlsStatusesProgressAndInfo() {
        var auto: Boolean? = null
        var checks = 0
        var state by mutableStateOf(
            MainUiState(settingsSheetOpen = true, autoModelUpdates = true, modelUpdate = ModelUpdateUi.Idle)
        )
        val actions = MainActions(
            onCheckModelUpdates = { checks++ },
            onToggleAutoModelUpdates = { auto = it },
        )
        rule.setContent { TinyAsrTheme { MainScreen(state, actions) } }
        rule.waitForIdle()
        rule.onNodeWithTag("switch_auto_model_updates").performScrollTo().assertIsOn().performClick()
        assertEquals(false, auto)
        rule.onNodeWithTag("check_model_updates").performScrollTo().assertIsEnabled().performClick()
        assertEquals(1, checks)
        rule.onNodeWithTag("model_update_status").assertDoesNotExist()
        rule.onNodeWithTag("info_model_updates").performScrollTo().performClick()
        rule.onNodeWithTag("setting_info_dialog").assertExists()
        rule.onNodeWithTag("setting_info_text").assertTextContains("SHA-256", substring = true)
        rule.onNodeWithTag("setting_info_confirm").performClick()
        rule.waitForIdle()
        // Checking disables the button and shows status
        state = state.copy(modelUpdate = ModelUpdateUi.Checking)
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_status").performScrollTo().assertTextEquals("Checking for model updates…")
        rule.onNodeWithTag("check_model_updates").assertIsNotEnabled()
        // Available
        state = state.copy(modelUpdate = ModelUpdateUi.Available(2, 44_500_000L))
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_status").performScrollTo().assertTextContains("2 updates found", substring = true)
        rule.onNodeWithTag("check_model_updates").assertIsEnabled()
        // Updating with progress
        state = state.copy(modelUpdate = ModelUpdateUi.Updating(ModelUpdateProgress("p1", 0, 2, 0.5f, 0.25f, 100, 400, DownloadPhase.DOWNLOADING), 0, 2))
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_status").performScrollTo().assertTextContains("Updating models… 0 / 2", substring = true)
        rule.onNodeWithTag("model_update_progress").assertExists()
        rule.onNodeWithTag("check_model_updates").assertIsNotEnabled()
        // Indeterminate updating
        state = state.copy(modelUpdate = ModelUpdateUi.Updating(null, 1, 2))
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_progress").assertExists()
        // UpToDate
        state = state.copy(modelUpdate = ModelUpdateUi.UpToDate)
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_status").performScrollTo().assertTextEquals("All installed models are up to date.")
        rule.onNodeWithTag("check_model_updates").assertIsEnabled()
        // Updated
        state = state.copy(modelUpdate = ModelUpdateUi.Updated(3))
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_status").performScrollTo().assertTextEquals("3 model files updated.")
        // Failed
        state = state.copy(modelUpdate = ModelUpdateUi.Failed("boom"))
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_status").performScrollTo().assertTextEquals("Update failed: boom")
        rule.onNodeWithTag("model_update_progress").assertDoesNotExist()
        // Busy recording disables manual check with a non-error hint; updating disables auto switch/clear.
        state = state.copy(modelUpdate = ModelUpdateUi.Idle, recording = true, cache = CacheInfo(3, 10_000_000))
        rule.waitForIdle()
        rule.onNodeWithTag("check_model_updates").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("model_updates_busy_hint").assertExists()
        rule.onNodeWithTag("clear_models").performScrollTo().assertIsNotEnabled()
        state = state.copy(recording = false, modelUpdate = ModelUpdateUi.Updating(null, 1, 2))
        rule.waitForIdle()
        rule.onNodeWithTag("switch_auto_model_updates").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("clear_models").performScrollTo().assertIsNotEnabled()
    }

    @Test fun modelUpdateBannerAndBusyDisablesActions() {
        var checks = 0
        var bannerDismissals = 0
        var state by mutableStateOf(
            MainUiState(
                modelUpdate = ModelUpdateUi.Updating(ModelUpdateProgress("p1", 0, 2, 0.5f, 0.25f, 100, 400, DownloadPhase.DOWNLOADING), 0, 2),
                preparation = PreparationUi.Ready,
            )
        )
        val actions = MainActions(onCheckModelUpdates = { checks++ }, onDismissModelUpdateBanner = { bannerDismissals++ })
        rule.setContent { TinyAsrTheme { MainScreen(state, actions) } }
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_banner").assertExists()
        rule.onNodeWithTag("model_update_banner").assertTextContains("Updating models… 0 / 2", substring = true)
        rule.onNodeWithTag("model_update_banner_action").assertDoesNotExist()
        rule.onNodeWithTag("record_button").assertIsNotEnabled()
        rule.onNodeWithTag("open_file_button").assertIsNotEnabled()
        rule.onNodeWithTag("language_pill").assertIsNotEnabled()
        // Available plan shows an update action; recording/file are re-enabled.
        state = state.copy(modelUpdate = ModelUpdateUi.Available(2, 44_500_000L))
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_banner_action").assertExists().performClick()
        assertEquals(1, checks)
        rule.onNodeWithTag("record_button").assertIsEnabled()
        rule.onNodeWithTag("open_file_button").assertIsEnabled()
        rule.onNodeWithTag("language_pill").assertIsEnabled()
        // Failed shows retry action and error text
        state = state.copy(modelUpdate = ModelUpdateUi.Failed("boom"))
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_banner").assertTextContains("Update failed: boom", substring = true)
        rule.onNodeWithTag("model_update_banner_action").assertTextContains("Retry", substring = true)
        rule.onNodeWithTag("model_update_banner_dismiss").assertExists().performClick()
        assertEquals(1, bannerDismissals)
        // Idle/UpToDate hide the banner
        state = state.copy(modelUpdate = ModelUpdateUi.UpToDate)
        rule.waitForIdle()
        rule.onNodeWithTag("model_update_banner").assertDoesNotExist()
    }

    @Test fun languageSheetSurfaceVsScrimTapsAndNoResultsMessage() {
        var dismissed = 0
        setState(MainUiState(languageSheetOpen = true), MainActions(onDismissLanguageSheet = { dismissed++ }))
        rule.onNodeWithTag("language_list").assertExists()
        rule.onNodeWithTag("fast_sheet_surface").performClick()
        rule.onNodeWithTag("language_list").assertExists()
        rule.onNodeWithTag("language_search").performTextInput("zzzz")
        rule.waitForIdle()
        rule.onNodeWithText("No languages found").assertExists()
        rule.onNodeWithTag("fast_sheet_scrim").performTouchInput { click(androidx.compose.ui.geometry.Offset(10f, 10f)) }
        rule.waitForIdle()
        assertEquals(1, dismissed)
    }


    @Test fun updateChannelSelectorAndPerAssetDeleteConfirmation() {
        var selectedChannel: UpdateChannel? = null
        val deleted = mutableListOf<String>()
        val models = listOf(
            InstalledModelInfo("p1", "Persian speech model", 32_000_000, false, "speech pack"),
            InstalledModelInfo("tt_fa", "Persian translation language (fa.ttpack)", 12_000_000, true, "translation language"),
        )
        setState(
            MainUiState(
                settingsSheetOpen = true,
                updateChannel = UpdateChannel.Stable,
                cache = CacheInfo(2, 44_000_000, 2),
                installedModels = models,
            ),
            MainActions(
                onSetUpdateChannel = { selectedChannel = it },
                onDeleteInstalledAsset = { deleted.add(it) },
            ),
        )
        rule.onNodeWithTag("update_channel_stable").performScrollTo().assertIsSelected()
        rule.onNodeWithTag("update_channel_beta").performScrollTo().performClick()
        assertEquals(UpdateChannel.Beta, selectedChannel)
        rule.onNodeWithTag("installed_models_title").performScrollTo().assertExists()
        rule.onNodeWithTag("installed_model_p1").assertExists()
        rule.onNodeWithTag("installed_model_tt_fa").assertExists()
        rule.onNodeWithTag("delete_model_p1").performScrollTo().performClick()
        rule.onNodeWithTag("delete_model_dialog").assertExists()
        rule.onNodeWithTag("delete_model_dialog_text").assertTextContains("Persian speech model", substring = true)
        rule.onNodeWithTag("delete_model_cancel").performClick()
        rule.onNodeWithTag("delete_model_dialog").assertDoesNotExist()
        assertTrue(deleted.isEmpty())
        rule.onNodeWithTag("delete_model_tt_fa").performScrollTo().performClick()
        rule.onNodeWithTag("delete_model_confirm").performClick()
        rule.waitForIdle()
        assertEquals(listOf("tt_fa"), deleted)
    }
}

package com.tinyasr.sample

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.unit.LayoutDirection
import com.tinyasr.android.Language
import com.tinyasr.android.LanguageInfo
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import androidx.test.ext.junit.runners.AndroidJUnit4

@RunWith(AndroidJUnit4::class)
class SampleScreenTest {
    @get:Rule val rule = createComposeRule()

    private val persian: LanguageInfo = Language.catalog().first { it.code == "fa" }
    private val english: LanguageInfo = Language.catalog().first { it.code == "en" }

    private fun setState(initial: SampleUiState, actions: SampleActions = SampleActions()) {
        rule.setContent { TinyAsrTheme { SampleScreen(initial, actions) } }
        rule.waitForIdle()
    }

    @Test fun emptyStateShowsBrandAndActions() {
        var langClicks = 0; var settingsClicks = 0; var openClicks = 0; var recordClicks = 0
        setState(SampleUiState(), SampleActions(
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
        setState(SampleUiState(language = Language.PERSIAN, languageInfo = persian, preparation = PreparationUi.Ready))
        rule.onNodeWithTag("language_pill").assertTextContains("فارسی")
        rule.onNodeWithText("Detects the spoken language").assertDoesNotExist()
    }

    @Test fun preparingStateShowsProgressAndDisablesRecord() {
        setState(SampleUiState(preparation = PreparationUi.Preparing("Downloading Language model · 12.0 MB / 35.8 MB", 0.34f)))
        rule.onNodeWithTag("preparing_row").assertExists()
        rule.onNodeWithText("Downloading Language model · 12.0 MB / 35.8 MB").assertExists()
        rule.onNodeWithTag("progress_percent", useUnmergedTree = true).assertTextEquals("34%")
        rule.onNodeWithTag("record_button").assertIsNotEnabled()
    }

    @Test fun indeterminatePreparing() {
        setState(SampleUiState(preparation = PreparationUi.Preparing("Loading فارسی…", null)))
        rule.onNodeWithTag("preparing_row").assertExists()
        rule.onNodeWithText("Loading فارسی…").assertExists()
        rule.onNodeWithTag("progress_percent", useUnmergedTree = true).assertDoesNotExist()
    }

    @Test fun errorBannerRetryAndDismiss() {
        var retries = 0; var dismisses = 0
        setState(SampleUiState(
            error = UiError("boom"),
            preparation = PreparationUi.Failed("boom"),
            cache = CacheInfo(1, 10_000_000),
        ), SampleActions(onRetryPrepare = { retries++ }, onDismissError = { dismisses++ }))
        rule.onNodeWithTag("error_banner").assertExists().assertTextContains("boom")
        rule.onNodeWithTag("error_retry").performClick()
        rule.onNodeWithTag("error_dismiss").performClick()
        rule.waitForIdle()
        assertEquals(1, retries); assertEquals(1, dismisses)
    }

    @Test fun errorWithoutPreparationFailureHasNoRetry() {
        setState(SampleUiState(error = UiError("file broken")))
        rule.onNodeWithTag("error_banner").assertTextContains("file broken")
        rule.onNodeWithTag("error_retry").assertDoesNotExist()
    }

    @Test fun recordingShowsPartialAndStop() {
        var clicks = 0
        setState(SampleUiState(
            language = Language.PERSIAN, languageInfo = persian, recording = true, preparation = PreparationUi.Ready,
            transcript = TranscriptUi(committed = "سلام", partial = "دنیا"),
        ), SampleActions(onRecordClick = { clicks++ }))
        rule.onNodeWithTag("record_button").assertTextContains("Stop").performClick()
        rule.onNodeWithTag("status_text").assertTextEquals("Listening…")
        rule.onNodeWithTag("transcript").assertTextEquals("سلام دنیا")
        rule.onNodeWithTag("clear_transcript").assertDoesNotExist()
        rule.onNodeWithTag("open_file_button").assertIsNotEnabled()
        rule.waitForIdle()
        assertEquals(1, clicks)
    }

    @Test fun recordingWithEmptyTranscriptShowsListening() {
        setState(SampleUiState(recording = true, transcript = TranscriptUi()))
        rule.onNodeWithTag("status_text").assertTextEquals("Listening…")
        rule.onNodeWithTag("empty_state").assertDoesNotExist()
        rule.onNodeWithTag("record_button").assertTextContains("Stop")
    }

    @Test fun fileProgressRowAndDisabledActions() {
        setState(SampleUiState(transcribingFile = true, fileProgress = 0.42f, transcript = TranscriptUi(committed = "Hi", isFinal = true)))
        rule.onNodeWithTag("progress_row").assertExists().assertTextContains("42%", substring = true)
        rule.onNodeWithTag("open_file_button").assertIsNotEnabled()
        rule.onNodeWithTag("record_button").assertIsNotEnabled()
        rule.onNodeWithTag("transcript").assertTextEquals("Hi")
    }

    @Test fun indeterminateFileProgress() {
        setState(SampleUiState(transcribingFile = true, fileProgress = null))
        rule.onNodeWithTag("progress_row").assertExists().assertTextContains("…", substring = true)
    }

    @Test fun transcriptDirectionPersianRtlEnglishLtr() {
        var state by mutableStateOf(SampleUiState(transcript = TranscriptUi(committed = "سلام دنیا", isFinal = true)))
        rule.setContent { TinyAsrTheme { SampleScreen(state, SampleActions()) } }
        rule.waitForIdle()
        rule.onNodeWithTag("transcript").assertTextEquals("سلام دنیا")
        assertEquals(LayoutDirection.Rtl, rule.onNodeWithTag("transcript").fetchSemanticsNode().layoutInfo.layoutDirection)
        state = SampleUiState(transcript = TranscriptUi(committed = "Hello world", isFinal = true))
        rule.waitForIdle()
        rule.onNodeWithTag("transcript").assertTextEquals("Hello world")
        assertEquals(LayoutDirection.Ltr, rule.onNodeWithTag("transcript").fetchSemanticsNode().layoutInfo.layoutDirection)
        rule.onNodeWithTag("clear_transcript").assertExists()
    }

    @Test fun clearTranscriptCallback() {
        var clears = 0
        setState(SampleUiState(transcript = TranscriptUi(committed = "Hello", isFinal = true), preparation = PreparationUi.Ready), SampleActions(onClearTranscript = { clears++ }))
        rule.onNodeWithTag("clear_transcript").performClick()
        rule.waitForIdle()
        assertEquals(1, clears)
    }

    @Test fun detectedLanguageChip() {
        setState(SampleUiState(language = Language.AUTO, detectedLanguage = persian, transcript = TranscriptUi(committed = "سلام", isFinal = true)))
        rule.onNodeWithTag("detected_chip").assertExists().assertTextContains("Detected · فارسی")
    }

    @Test fun languageSheetSearchAndSelect() {
        var selected: Language? = null
        var dismissed = 0
        setState(SampleUiState(
            languageSheetOpen = true,
            language = Language.PERSIAN,
            languageInfo = persian,
            installedPacks = setOf("fa"),
            packSizes = mapOf("fa" to 35_815_700L, "uz" to 34_192_850L),
        ), SampleActions(onSelectLanguage = { selected = it }, onDismissLanguageSheet = { dismissed++ }))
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
        setState(SampleUiState(
            settingsSheetOpen = true,
            settings = SettingsUi(paragraphing = true, lowCpu = false, beamWidth = 2, threads = 2),
            cache = CacheInfo(2, 70L * 1024 * 1024),
            installedPacks = setOf("fa", "en-ru-uk"),
        ), SampleActions(
            onToggleParagraphing = { paragraphing = it }, onToggleLowCpu = { lowCpu = it },
            onSetBeam = { beam = it }, onSetThreads = { threads = it }, onClearModels = { cleared++ },
            onDismissSettings = { dismissed++ },
        ))
        rule.onNodeWithTag("switch_paragraphing").performScrollTo().performClick()
        rule.onNodeWithTag("switch_lowcpu").performScrollTo().performClick()
        rule.onNodeWithTag("beam_plus").performScrollTo().performClick()
        rule.onNodeWithTag("threads_plus").performScrollTo().performClick()
        rule.onNodeWithTag("cache_info").performScrollTo().assertTextEquals("2 packs · 70.0 MB")
        rule.onNodeWithTag("clear_models").performScrollTo().performClick()
        rule.onNodeWithTag("about_text").performScrollTo().assertTextContains("TinyASR", substring = true)
        rule.onNodeWithTag("about_author").performScrollTo().assertTextContains("Abbas Naqdi", substring = true)
        rule.waitForIdle()
        assertEquals(false, paragraphing); assertEquals(true, lowCpu); assertEquals(3, beam); assertEquals(3, threads)
        assertEquals(1, cleared)
        rule.onNodeWithTag("beam_value").performScrollTo().assertTextEquals("2")
        rule.onNodeWithTag("threads_value").performScrollTo().assertTextEquals("2")
    }

    @Test fun settingsStepperLimits() {
        setState(SampleUiState(settingsSheetOpen = true, settings = SettingsUi(beamWidth = 0, threads = 0), cache = CacheInfo(0, 0)))
        rule.onNodeWithTag("beam_minus").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("threads_minus").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("beam_value").performScrollTo().assertTextEquals("Default")
        rule.onNodeWithTag("threads_value").performScrollTo().assertTextEquals("Auto")
        rule.onNodeWithTag("clear_models").performScrollTo().assertIsNotEnabled()
        rule.onNodeWithTag("cache_info").performScrollTo().assertTextEquals("0 packs · 0 B")
    }

    @Test fun themeToggleCopyAndShareCallbacks() {
        var toggled: Boolean? = null; var copies = 0; var shares = 0
        setState(
            SampleUiState(
                transcript = TranscriptUi(committed = "Hello world", isFinal = true),
                preparation = PreparationUi.Ready,
            ),
            SampleActions(onToggleTheme = { toggled = it }, onCopyTranscript = { copies++ }, onShareTranscript = { shares++ }),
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
        setState(SampleUiState(transcript = TranscriptUi(committed = "Hello", isFinal = true), preparation = PreparationUi.Ready, copied = true))
        rule.onNodeWithTag("copy_transcript").assertTextContains("Copied!", substring = true)
    }

    @Test fun languageSheetPinsEnglishAndPersianAboveOthers() {
        setState(SampleUiState(languageSheetOpen = true))
        rule.onNodeWithText("ENGLISH & PERSIAN").assertExists()
        val autoTop = rule.onNodeWithTag("language_row_auto").fetchSemanticsNode().boundsInRoot.top
        val enTop = rule.onNodeWithTag("language_row_en").fetchSemanticsNode().boundsInRoot.top
        val faTop = rule.onNodeWithTag("language_row_fa").fetchSemanticsNode().boundsInRoot.top
        val amTop = rule.onNodeWithTag("language_row_am").fetchSemanticsNode().boundsInRoot.top
        assertTrue("order auto=$autoTop en=$enTop fa=$faTop am=$amTop", autoTop < enTop && enTop < faTop && faTop < amTop)
    }

    @Test fun settingsInfoDialogsAndNewControls() {
        var theme: ThemeMode? = null; var lang: AppLanguage? = null; var mode: com.tinyasr.android.RecognitionMode? = null; var github = 0
        setState(
            SampleUiState(
                settingsSheetOpen = true,
                themeMode = ThemeMode.System,
                appLanguage = AppLanguage.English,
                settings = SettingsUi(recognitionMode = com.tinyasr.android.RecognitionMode.Balanced),
            ),
            SampleActions(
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
        assertEquals(com.tinyasr.android.RecognitionMode.Accurate, mode)
        assertEquals(AppLanguage.Persian, lang)
        assertEquals(1, github)
    }

    @Test fun darkThemeAndPersianRender() {
        rule.setContent {
            TinyAsrTheme(darkTheme = true) {
                SampleScreen(
                    SampleUiState(language = Language.PERSIAN, languageInfo = persian, preparation = PreparationUi.Ready, transcript = TranscriptUi(committed = "این سند بر اساس اطلاعات است.", isFinal = true)),
                    SampleActions(),
                )
            }
        }
        rule.waitForIdle()
        rule.onNodeWithTag("transcript").assertExists().assertTextContains("این سند", substring = true)
        rule.onNodeWithTag("language_pill").assertTextContains("فارسی")
        rule.onNodeWithTag("theme_toggle").assertContentDescriptionEquals("Switch to light theme")
        rule.onNodeWithTag("settings_button").assertContentDescriptionEquals("Settings")
    }
}

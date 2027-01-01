package com.tinyasr.sample.ime

import android.content.Context
import com.tinyasr.android.Language
import com.tinyasr.android.TinyAsrException
import com.tinyasr.sample.R
import com.tinyasr.sample.data.prefs.AppPrefs
import com.tinyasr.sample.data.prefs.withAppLocale
import com.tinyasr.sample.domain.ModelRepositoryException
import com.tinyasr.sample.domain.Transcript

/** Android resource strings for the voice keyboard, localized to the app's interface language. */
class AndroidImeStrings(context: Context) : ImeStrings {
    private val app = context.applicationContext
    private var ctx: Context = app.withAppLocale(AppPrefs(app).appLanguage(), setDefault = false)

    private fun s(id: Int): String = ctx.getString(id)

    override fun statusIdle(): String = s(R.string.ime_status_idle)
    override fun statusListening(): String = s(R.string.ime_status_listening)
    override fun statusPreparing(): String = s(R.string.ime_status_preparing)
    override fun statusTranslating(): String = s(R.string.ime_translating)
    override fun statusDownloading(assetId: String, downloaded: Long, total: Long): String {
        val name = when (assetId) {
            "vad" -> s(R.string.asset_vad)
            "tinylid" -> s(R.string.asset_tinylid)
            "tinypar" -> s(R.string.asset_tinypar)
            "core" -> s(R.string.ime_asset_translation)
            else -> if (assetId.startsWith("tt_") || assetId.endsWith("_in") || assetId.endsWith("_out")) s(R.string.ime_asset_translation) else s(R.string.asset_language)
        }
        return ctx.getString(R.string.ime_status_downloading, name, Transcript.formatBytes(downloaded), Transcript.formatBytes(total))
    }
    override fun statusPermission(): String = s(R.string.ime_status_permission)
    override fun statusError(message: String): String = ctx.getString(R.string.ime_status_error, message)

    override fun error(throwable: Throwable): String = when (throwable) {
        is TinyAsrException.PermissionRequired -> s(R.string.error_permission)
        is TinyAsrException.ModelMissing -> s(R.string.error_model_missing)
        is TinyAsrException.UnsupportedLanguage -> ctx.getString(R.string.error_unsupported_language, throwable.languageCode)
        is TinyAsrException.UnsupportedDetectedLanguage -> ctx.getString(R.string.error_unsupported_detected, throwable.detectedCode)
        is TinyAsrException.NoSpeechDetected -> s(R.string.error_no_speech)
        is TinyAsrException.ModelIncompatible -> s(R.string.error_incompatible)
        is TinyAsrException.AudioDecode -> s(R.string.error_audio_decode)
        is TinyAsrException.InvalidInput -> s(R.string.error_invalid_input_generic)
        is TinyAsrException.Inference -> throwable.message?.takeIf { it.isNotBlank() }?.let { ctx.getString(R.string.error_inference, it) } ?: s(R.string.ime_error_generic)
        is ModelRepositoryException.Download -> s(R.string.error_download)
        is ModelRepositoryException.CorruptAsset -> s(R.string.error_corrupt)
        is ModelRepositoryException.InsufficientStorage -> s(R.string.error_storage)
        is ModelRepositoryException.ModelMissing -> s(R.string.error_model_missing)
        is ModelRepositoryException.UpdateManifest -> s(R.string.error_update_manifest)
        is ModelRepositoryException.UpdateRequired -> s(R.string.error_update_required)
        else -> s(R.string.ime_error_generic)
    }

    override fun empty(): String = s(R.string.ime_empty)
    override fun copy(): String = s(R.string.ime_copy)
    override fun copied(): String = s(R.string.ime_copied)
    override fun clear(): String = s(R.string.ime_clear)
    override fun micStart(): String = s(R.string.ime_mic_start)
    override fun micStop(): String = s(R.string.ime_mic_stop)
    override fun space(): String = s(R.string.ime_space)
    override fun backspace(): String = s(R.string.ime_backspace)
    override fun enter(): String = s(R.string.ime_enter)
    override fun hide(): String = s(R.string.ime_hide)
    override fun languageLabel(language: Language): String = when (language) {
        Language.AUTO -> s(R.string.ime_auto)
        Language.ENGLISH -> s(R.string.ime_english)
        Language.PERSIAN -> s(R.string.ime_persian)
        else -> language.code.uppercase()
    }
    override fun openApp(): String = s(R.string.ime_open_app)
    override fun transcriptLabel(): String = s(R.string.transcript_label)
    override fun languageTitle(): String = s(R.string.language_title)
    override fun searchLanguages(): String = s(R.string.search_languages)
    override fun automaticTitle(): String = s(R.string.automatic)
    override fun shift(): String = s(R.string.ime_shift)
    override fun capsLock(): String = s(R.string.ime_caps_lock)
    override fun letters(): String = s(R.string.ime_letters)
    override fun symbols(): String = s(R.string.ime_symbols)
    override fun switchLayout(): String = s(R.string.ime_switch_layout)
    override fun languageButtonLabel(): String = s(R.string.ime_language_button)
    override fun numbersKey(): String = s(R.string.ime_numbers)
    override fun translate(): String = s(R.string.ime_translate)
    override fun translateSpeechDesc(): String = s(R.string.ime_translate_speech_desc)
    override fun translateOnDesc(): String = s(R.string.ime_translate_on_desc)
    override fun translateOffDesc(): String = s(R.string.ime_translate_off_desc)
    override fun translateTargetTitle(): String = s(R.string.ime_translate_target_title)
    override fun translateAutoTarget(): String = s(R.string.ime_translate_auto_target)
    override fun translateTargetButtonLabel(): String = s(R.string.ime_translate_target_button)
    override fun options(): String = s(R.string.ime_options)
    override fun numberRow(): String = s(R.string.ime_number_row)
    override fun keyboardOptionsTitle(): String = s(R.string.ime_keyboard_options_title)
    override fun layoutEnglish(): String = s(R.string.ime_layout_english)
    override fun layoutPersian(): String = s(R.string.ime_layout_persian)
    override fun translationSameLanguage(): String = s(R.string.error_translation_same_language)
    override fun close(): String = s(R.string.close)
    override fun noLanguagesFound(): String = s(R.string.no_languages_found)
    override fun done(): String = s(R.string.ime_done)
    override fun zwnj(): String = s(R.string.ime_zwnj)
    override fun actionSearch(): String = s(R.string.ime_action_search)
    override fun actionSend(): String = s(R.string.ime_action_send)
    override fun actionNext(): String = s(R.string.ime_action_next)
    override fun actionDone(): String = s(R.string.ime_action_done)
    override fun actionGo(): String = s(R.string.ime_action_go)
    override fun actionPrevious(): String = s(R.string.ime_action_previous)
    override fun switchKeyboard(): String = s(R.string.ime_switch_keyboard)
    override fun paste(): String = s(R.string.ime_paste)
    override fun emoji(): String = s(R.string.ime_emoji)
    override fun localizedName(bcp47: String): String? = runCatching {
        java.util.Locale.forLanguageTag(bcp47).getDisplayName(ctx.resources.configuration.locales[0])
    }.getOrNull()?.takeIf { it.isNotBlank() }
    override fun refresh() {
        ctx = app.withAppLocale(AppPrefs(app).appLanguage(), setDefault = false)
    }
}

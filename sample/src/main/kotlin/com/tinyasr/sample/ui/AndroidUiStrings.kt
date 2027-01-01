package com.tinyasr.sample.ui

import android.content.Context
import com.tinyasr.sample.R
import com.tinyasr.sample.data.prefs.withAppLocale
import com.tinyasr.sample.domain.AppLanguage
import com.tinyasr.sample.domain.ModelRepositoryException
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.domain.UiStrings
import com.tinyasr.android.TinyAsrException

/** Android-resource-backed localized strings for the presentation controller. */
class AndroidUiStrings(context: Context, language: AppLanguage) : UiStrings {
    private val app = context.applicationContext
    private var ctx: Context = app.withAppLocale(language, setDefault = false)

    override fun setLanguage(language: AppLanguage) {
        ctx = app.withAppLocale(language, setDefault = false)
    }

    private fun str(id: Int): String = ctx.getString(id)

    override fun preparing(): String = str(R.string.preparing)
    override fun loading(languageName: String?): String = ctx.getString(R.string.loading_progress, languageName ?: str(R.string.language_detector))
    override fun ready(): String = str(R.string.ready)

    override fun downloading(assetId: String, downloadedBytes: Long, totalBytes: Long): String {
        val name = when (assetId) {
            "vad" -> str(R.string.asset_vad)
            "tinylid" -> str(R.string.asset_tinylid)
            "tinypar" -> str(R.string.asset_tinypar)
            "core" -> str(R.string.ime_asset_translation)
            else -> if (assetId.startsWith("tt_") || assetId.endsWith("_in") || assetId.endsWith("_out")) str(R.string.ime_asset_translation) else str(R.string.asset_language)
        }
        return ctx.getString(R.string.downloading_progress, name, Transcript.formatBytes(downloadedBytes), Transcript.formatBytes(totalBytes))
    }

    override fun error(throwable: Throwable): String = when (throwable) {
        is TinyAsrException -> tinyAsrError(throwable)
        is ModelRepositoryException -> repositoryError(throwable)
        else -> str(R.string.error_generic)
    }

    private fun tinyAsrError(e: TinyAsrException): String = when (e) {
        is TinyAsrException.NativeLoad -> str(R.string.error_native_load)
        is TinyAsrException.UnsupportedAbi -> str(R.string.error_unsupported_abi)
        is TinyAsrException.UnsupportedLanguage -> ctx.getString(R.string.error_unsupported_language, e.languageCode)
        is TinyAsrException.UnsupportedDetectedLanguage -> ctx.getString(R.string.error_unsupported_detected, e.detectedCode)
        is TinyAsrException.NoSpeechDetected -> str(R.string.error_no_speech)
        is TinyAsrException.ModelMissing -> str(R.string.error_model_missing)
        is TinyAsrException.ModelIncompatible -> str(R.string.error_incompatible)
        is TinyAsrException.AudioDecode -> str(R.string.error_audio_decode)
        is TinyAsrException.InvalidInput -> str(R.string.error_invalid_input_generic)
        is TinyAsrException.PermissionRequired -> str(R.string.error_permission)
        is TinyAsrException.Inference -> e.message?.takeIf { it.isNotBlank() }?.let { ctx.getString(R.string.error_inference, it) } ?: str(R.string.error_inference_fallback)
        is TinyAsrException.EngineClosed -> str(R.string.error_closed)
        is TinyAsrException.Busy -> str(R.string.error_busy)
    }

    private fun repositoryError(e: ModelRepositoryException): String = when (e) {
        is ModelRepositoryException.InvalidInput -> str(R.string.error_invalid_input_generic)
        is ModelRepositoryException.InsufficientStorage -> str(R.string.error_storage)
        is ModelRepositoryException.ModelMissing -> str(R.string.error_model_missing)
        is ModelRepositoryException.Download -> str(R.string.error_download)
        is ModelRepositoryException.CorruptAsset -> str(R.string.error_corrupt)
        is ModelRepositoryException.UpdateManifest -> str(R.string.error_update_manifest)
        is ModelRepositoryException.UpdateRequired -> str(R.string.error_update_required)
    }

    override fun permissionDenied(): String = str(R.string.error_permission)
    override fun preparationFailed(): String = str(R.string.preparation_failed)
    override fun liveFailed(): String = str(R.string.live_failed)
    override fun transcriptionFailed(): String = str(R.string.transcription_failed)
    override fun transcriptLabel(): String = str(R.string.transcript_label)
    override fun modelUpdatesNotConfigured(): String = str(R.string.model_updates_not_configured)
    override fun modelUpdatesBusy(): String = str(R.string.model_updates_busy)
    override fun translationSameLanguage(): String = str(R.string.error_translation_same_language)
}

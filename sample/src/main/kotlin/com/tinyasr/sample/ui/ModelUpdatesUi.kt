package com.tinyasr.sample.ui

import androidx.compose.runtime.Composable
import androidx.compose.ui.res.pluralStringResource
import androidx.compose.ui.res.stringResource
import com.tinyasr.sample.R
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.presentation.ModelUpdateUi

/** Localized compact text for a model-update status (shared by Settings and the main-screen banner). */
@Composable
internal fun modelUpdateStatusText(update: ModelUpdateUi): String? = when (update) {
    ModelUpdateUi.Idle -> null
    ModelUpdateUi.Checking -> stringResource(R.string.model_updates_checking)
    is ModelUpdateUi.Available -> pluralStringResource(
        R.plurals.model_updates_available, update.count, update.count, Transcript.formatBytes(update.totalBytes),
    )
    is ModelUpdateUi.Updating -> {
        val p = update.progress
        if (p != null && p.totalBytes > 0L) {
            stringResource(
                R.string.model_updates_updating_bytes,
                update.completedAssets, update.totalAssets,
                Transcript.formatBytes(p.bytesDownloaded), Transcript.formatBytes(p.totalBytes),
            )
        } else {
            stringResource(R.string.model_updates_updating, update.completedAssets, update.totalAssets)
        }
    }
    ModelUpdateUi.UpToDate -> stringResource(R.string.model_updates_up_to_date)
    is ModelUpdateUi.Updated -> pluralStringResource(R.plurals.model_updates_updated, update.count, update.count)
    is ModelUpdateUi.Failed -> stringResource(R.string.model_updates_failed, update.message)
}

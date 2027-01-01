package com.tinyasr.sample.data.model

import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.tinyasr.sample.R
import com.tinyasr.sample.data.prefs.AppPrefs
import com.tinyasr.sample.domain.DownloadPhase
import com.tinyasr.sample.domain.ModelRepository
import com.tinyasr.sample.domain.ModelRepositoryException
import com.tinyasr.sample.domain.ModelUpdateCheck
import com.tinyasr.sample.domain.ModelUpdateProgress
import com.tinyasr.sample.domain.Transcript
import com.tinyasr.sample.domain.UpdateChannel
import com.tinyasr.sample.domain.manifestUrlForChannel
import kotlinx.coroutines.CancellationException
import java.util.concurrent.TimeUnit

/** Result of one background model-update attempt (pure/testable). */
sealed interface ModelUpdateRunResult {
    data object Ignored : ModelUpdateRunResult
    data object UpToDate : ModelUpdateRunResult
    data class Updated(val count: Int) : ModelUpdateRunResult
    data class Retry(val reason: String) : ModelUpdateRunResult
    data class Failed(val message: String) : ModelUpdateRunResult
}

/** Pure orchestration used by [ModelUpdateWorker] and unit tests. */
internal suspend fun executeModelUpdate(
    repository: ModelRepository,
    autoEnabled: Boolean,
    onProgress: (ModelUpdateProgress) -> Unit = {},
): ModelUpdateRunResult {
    if (!autoEnabled || !repository.updatesConfigured || repository.cacheSizeBytes() <= 0L) return ModelUpdateRunResult.Ignored
    val check = try {
        repository.checkModelUpdates()
    } catch (e: CancellationException) {
        throw e
    } catch (e: ModelRepositoryException.UpdateManifest) {
        return ModelUpdateRunResult.Failed(e.message ?: "invalid update manifest")
    } catch (e: ModelRepositoryException.UpdateRequired) {
        return ModelUpdateRunResult.Failed(e.message ?: "app update required")
    } catch (e: Throwable) {
        return ModelUpdateRunResult.Retry(e.message ?: "manifest check failed")
    }
    return when (check) {
        is ModelUpdateCheck.UpToDate -> ModelUpdateRunResult.UpToDate
        is ModelUpdateCheck.Available -> try {
            val count = repository.applyModelUpdates(check.updates) { onProgress(it) }
            ModelUpdateRunResult.Updated(count)
        } catch (e: CancellationException) {
            throw e
        } catch (e: ModelRepositoryException.UpdateManifest) {
            ModelUpdateRunResult.Failed(e.message ?: "invalid update manifest")
        } catch (e: ModelRepositoryException.UpdateRequired) {
            ModelUpdateRunResult.Failed(e.message ?: "app update required")
        } catch (e: Throwable) {
            ModelUpdateRunResult.Retry(e.message ?: "model update failed")
        }
    }
}

/** Periodic WorkManager job: checks/applies model updates on unmetered + charging + battery-not-low. */
class ModelUpdateWorker(
    appContext: Context,
    params: WorkerParameters,
) : CoroutineWorker(appContext, params) {
    override suspend fun doWork(): Result {
        val prefs = AppPrefs(applicationContext)
        if (!prefs.autoModelUpdates()) return Result.success()
        val channel = UpdateChannel.fromCode(prefs.updateChannel())
        val repo = ModelRepositoryFactory.create(applicationContext, updateManifestUrl = manifestUrlForChannel(channel))
        var lastNotified = -1
        val result = executeModelUpdate(repo, autoEnabled = true) { p ->
            val percent = (p.overallFraction.coerceIn(0f, 1f) * 100).toInt() / 10 * 10
            if (percent > lastNotified) {
                lastNotified = percent
                ModelUpdateNotifications.notifyProgress(applicationContext, p)
            }
        }
        return when (result) {
            ModelUpdateRunResult.Ignored, ModelUpdateRunResult.UpToDate -> Result.success()
            is ModelUpdateRunResult.Updated -> {
                ModelUpdateNotifications.notifyResult(
                    applicationContext,
                    applicationContext.getString(R.string.model_update_notif_updated_title),
                    applicationContext.getString(R.string.model_update_notif_updated_text, result.count),
                )
                Result.success()
            }
            is ModelUpdateRunResult.Failed -> {
                ModelUpdateNotifications.notifyResult(
                    applicationContext,
                    applicationContext.getString(R.string.model_update_notif_failed_title),
                    applicationContext.getString(R.string.model_update_notif_failed_text, result.message),
                )
                Result.failure()
            }
            is ModelUpdateRunResult.Retry -> Result.retry()
        }
    }
}

object ModelUpdateScheduler {
    const val UNIQUE_WORK = "tinyasr_model_updates"
    private const val NOTIFICATION_ID = 4101

    fun schedule(context: Context) {
        val constraints = Constraints.Builder()
            .setRequiredNetworkType(NetworkType.UNMETERED)
            .setRequiresCharging(true)
            .setRequiresBatteryNotLow(true)
            .build()
        val request = PeriodicWorkRequestBuilder<ModelUpdateWorker>(1, TimeUnit.DAYS)
            .setConstraints(constraints)
            .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.MINUTES)
            .build()
        WorkManager.getInstance(context.applicationContext)
            .enqueueUniquePeriodicWork(UNIQUE_WORK, ExistingPeriodicWorkPolicy.UPDATE, request)
    }

    fun cancel(context: Context) {
        WorkManager.getInstance(context.applicationContext).cancelUniqueWork(UNIQUE_WORK)
    }
}

internal object ModelUpdateNotifications {
    private const val CHANNEL_ID = "tinyasr_model_updates"
    private const val NOTIFICATION_ID = 4101

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (nm.getNotificationChannel(CHANNEL_ID) != null) return
        nm.createNotificationChannel(
            NotificationChannel(
                CHANNEL_ID,
                context.getString(R.string.model_update_channel_name),
                NotificationManager.IMPORTANCE_LOW,
            ).apply { description = context.getString(R.string.model_update_channel_desc) }
        )
    }

    private fun canNotify(context: Context): Boolean {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) return true
        return context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED
    }

    private fun notify(context: Context, title: String, text: String, ongoing: Boolean, progress: Int? = null) {
        if (!canNotify(context)) return
        ensureChannel(context)
        val builder = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.drawable.ic_stat_update)
            .setContentTitle(title)
            .setContentText(text)
            .setOngoing(ongoing)
            .setOnlyAlertOnce(ongoing)
            .setAutoCancel(!ongoing)
            .setPriority(NotificationCompat.PRIORITY_LOW)
        if (progress != null) builder.setProgress(100, progress, false)
        try {
            context.getSystemService(NotificationManager::class.java)?.notify(NOTIFICATION_ID, builder.build())
        } catch (_: Throwable) { }
    }

    fun notifyProgress(context: Context, p: ModelUpdateProgress) {
        notify(
            context,
            context.getString(R.string.model_update_notif_progress_title),
            context.getString(
                R.string.model_update_notif_progress_text,
                (p.assetIndex + 1).coerceAtMost(p.totalAssets),
                p.totalAssets,
                Transcript.formatBytes(p.bytesDownloaded),
            ),
            ongoing = true,
            progress = (p.overallFraction.coerceIn(0f, 1f) * 100).toInt(),
        )
    }

    fun notifyResult(context: Context, title: String, text: String) {
        notify(context, title, text, ongoing = false)
    }
}

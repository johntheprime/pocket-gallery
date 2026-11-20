package com.pocketgallery.data.rules

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.pocketgallery.Container
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.flow.first

/**
 * Schedules the rule-based automatic compression (round 10).
 *
 * Only COMPRESS actions run in the background: DELETE / ARCHIVE / ALBUM moves
 * remain manual because they are destructive and need the dry-run preview.
 * The job requires charging + a healthy battery so a long WebP encode never
 * drains the phone, and it skips photos already compressed to avoid repeated
 * lossy encodes on every run.
 */
object AutoCompressScheduler {

    const val UNIQUE_WORK = "auto-compress"
    const val KEY_RUN_NOW = "run_now"

    suspend fun apply(context: Context) {
        val settings = Container.settings.automationOnce()
        val wm = WorkManager.getInstance(context)
        if (!settings.autoCompress) {
            wm.cancelUniqueWork(UNIQUE_WORK)
            return
        }
        val request = PeriodicWorkRequestBuilder<AutoCompressWorker>(
            settings.autoCompressIntervalDays.toLong(),
            TimeUnit.DAYS,
        )
            .setConstraints(
                Constraints.Builder()
                    .setRequiresCharging(true)
                    .setRequiresBatteryNotLow(true)
                    .setRequiresStorageNotLow(true)
                    .build(),
            )
            .build()
        wm.enqueueUniquePeriodicWork(
            UNIQUE_WORK,
            ExistingPeriodicWorkPolicy.UPDATE,
            request,
        )
    }

    /** Settings → "run once now" (still only COMPRESS actions). */
    fun runNow(context: Context) {
        WorkManager.getInstance(context).enqueueUniqueWork(
            "${UNIQUE_WORK}-now",
            ExistingWorkPolicy.REPLACE,
            OneTimeWorkRequestBuilder<AutoCompressWorker>()
                .setInputData(workDataOf(KEY_RUN_NOW to true))
                .setConstraints(
                    Constraints.Builder()
                        .setRequiresBatteryNotLow(true)
                        .build(),
                )
                .build(),
        )
    }
}

/**
 * Background compression pass. Progress is intentionally not surfaced in the
 * UI: this runs while charging, and the photo grid reflects new sizes on the
 * next sync.
 */
class AutoCompressWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {

    override suspend fun doWork(): Result {
        val automation = Container.settings.automationOnce()
        // A "run once" request is allowed even when the schedule is off.
        if (!automation.autoCompress && !inputData.getBoolean(AutoCompressScheduler.KEY_RUN_NOW, false)) {
            return Result.success()
        }

        val rules = Container.repository.rules().filter { it.enabled }
        val hasCompress = rules.any { rule ->
            RuleEngine.decodeActions(rule.actionsJson)
                .any { it.type == RuleAction.Type.COMPRESS }
        }
        if (!hasCompress) return Result.success()

        val plans = Container.ruleRunner.dryRun(
            photos = Container.repository.imagesForRules(),
            rules = rules,
            membership = Container.ruleRunner.albumMembership(),
            onlyCompress = true,
            skipAlreadyCompressed = true,
        )
        if (plans.isEmpty() || isStopped) return Result.success()

        // A scheduled job cannot show the system write-consent dialog. Only
        // touch photos we can really write; the rest wait for a manual run.
        val writable = plans.filter { Container.compressor.canWrite(it.photo) }
        if (writable.isEmpty()) return Result.success()

        val targetKb = Container.settings.compression.first().targetKb
        Container.ruleRunner.execute(
            plans = writable,
            globalTargetKb = targetKb,
            isCancelled = { isStopped },
        )
        Container.ruleRunner.purgeOldBackups()
        return Result.success()
    }
}

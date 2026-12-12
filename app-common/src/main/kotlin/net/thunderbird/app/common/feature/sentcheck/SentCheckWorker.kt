package net.thunderbird.app.common.feature.sentcheck

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.util.concurrent.TimeUnit
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext

private const val WORK_NAME = "SentCheck"

/**
 * Checks whether the mail sent a while ago went out.
 */
// IMPORTANT: Update K9WorkerFactory when moving this class and the FQCN no longer starts with
// "net.thunderbird.app.common".
class SentCheckWorker internal constructor(
    private val checker: SentMailChecker,
    private val scheduler: SentCheckScheduler,
    context: Context,
    workerParams: WorkerParameters,
) : CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        // Leaving withContext throws when a newer schedule replaced this run, which then must not add its own.
        withContext(Dispatchers.IO) { checker.check() }
        scheduler.scheduleAfterCurrentRun()
        return Result.success()
    }
}

/**
 * Runs [SentCheckWorker] when the next message is due, and not at all while no message needs checking.
 *
 * Needs no network: a message that is not sent because the device is offline is worth telling the user about as well.
 */
internal class SentCheckScheduler(
    private val workManager: WorkManager,
    private val checker: SentMailChecker,
) {
    fun schedule() = enqueue(ExistingWorkPolicy.REPLACE)

    /**
     * Brings the check back if it is gone, for calling at startup. Leaves a run that is waiting or going on alone.
     */
    fun ensureScheduled() = enqueue(ExistingWorkPolicy.KEEP)

    fun scheduleAfterCurrentRun() = enqueue(ExistingWorkPolicy.APPEND_OR_REPLACE)

    private fun enqueue(policy: ExistingWorkPolicy) {
        val delay = checker.timeUntilNextCheck() ?: return
        val request = OneTimeWorkRequestBuilder<SentCheckWorker>()
            .setInitialDelay(delay.inWholeMilliseconds, TimeUnit.MILLISECONDS)
            .build()
        workManager.enqueueUniqueWork(WORK_NAME, policy, request)
    }
}

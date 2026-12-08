package com.partha.incidentalert.sheets

import android.content.Context
import android.util.Log
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.partha.incidentalert.data.IncomingMessage
import com.partha.incidentalert.data.Store
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.concurrent.TimeUnit

/**
 * Sends one row in the background. WorkManager waits for a network
 * connection and retries with backoff, so rows are not lost while offline.
 *
 * Row layout: Time | App | Sender | Message | Rule
 */
class SheetWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {

    override suspend fun doWork(): Result = withContext(Dispatchers.IO) {
        val settings = Store.get(applicationContext).sheet.value
        if (!settings.isConfigured) {
            Log.w(TAG, "Google Sheet is not set up; dropping row")
            return@withContext Result.failure()
        }
        val row = inputData.getStringArray(KEY_ROW)?.toList() ?: return@withContext Result.failure()
        try {
            SheetsClient.append(settings, row)
            Result.success()
        } catch (e: PermanentSheetError) {
            Log.e(TAG, "Sheet append failed permanently: ${e.message}")
            Result.failure(workDataOf(KEY_ERROR to e.message))
        } catch (e: Exception) {
            Log.w(TAG, "Sheet append failed, will retry", e)
            if (runAttemptCount < 8) Result.retry() else Result.failure(workDataOf(KEY_ERROR to e.message))
        }
    }

    companion object {
        private const val TAG = "SheetWorker"
        private const val KEY_ROW = "row"
        const val KEY_ERROR = "error"
        const val WORK_TAG = "sheet-append"

        fun rowFor(m: IncomingMessage, ruleName: String): List<String> = listOf(
            SimpleDateFormat("yyyy-MM-dd HH:mm:ss", Locale.US).format(Date(m.postedAt)),
            m.appLabel, m.sender, m.text, ruleName,
        )

        fun enqueue(context: Context, m: IncomingMessage, ruleName: String) =
            enqueueRow(context, rowFor(m, ruleName))

        fun enqueueRow(context: Context, row: List<String>) {
            val req = OneTimeWorkRequestBuilder<SheetWorker>()
                .setInputData(workDataOf(KEY_ROW to row.toTypedArray()))
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .addTag(WORK_TAG)
                .build()
            WorkManager.getInstance(context).enqueue(req)
        }
    }
}

package com.messages.app.mms

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import java.util.concurrent.TimeUnit

/** Durable recovery for staged carrier notifications. */
internal object PrivateWapRecovery {
    private const val KEY_TOKEN = "wap_token"

    fun enqueue(context: Context, token: String): Boolean {
        if (!token.matches(Regex("[a-f0-9]{64}"))) return false
        return try {
            val request = OneTimeWorkRequestBuilder<PrivateWapRecoveryWorker>()
                .setInputData(workDataOf(KEY_TOKEN to token))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork("private_wap_$token", ExistingWorkPolicy.KEEP, request)
            true
        } catch (_: Exception) { false }
    }

    internal fun token(parameters: WorkerParameters): String? =
        parameters.inputData.getString(KEY_TOKEN)?.takeIf { it.matches(Regex("[a-f0-9]{64}")) }

    internal fun process(token: String, entries: () -> List<String>?, start: (String) -> Unit): Boolean {
        return try {
            val pending = entries() ?: return false
            if ("w$token" !in pending) return true
            start(token)
            false
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            false
        }
    }
}

class PrivateWapRecoveryWorker(context: Context, private val parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val token = PrivateWapRecovery.token(parameters) ?: return Result.failure()
        val queue = PrivateWapQueue(applicationContext)
        // Enumeration distinguishes an absent entry from corrupt or unreadable metadata.
        // The linked notification stays until verified save or confirmed reset.
        // Keep recovery alive even if handoff was uncertain or the callback is late.
        return if (PrivateWapRecovery.process(token, queue::planTokens) {
            PrivateMmsDownloadStarter.start(applicationContext, it)
            queue.read(it)?.let { entry ->
                entry.pdu.fill(0)
                entry.downloadToken?.let { download ->
                    if (MmsTransactions.inspectDownload(applicationContext, download) is MmsTransactions.DownloadState.Ready)
                        PrivateMmsRecovery.enqueue(applicationContext, download)
                }
            }
        }) Result.success() else Result.retry()
    }
}

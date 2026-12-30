package com.messages.app.mms

import android.content.Context
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import com.messages.core.MessageRepository
import java.util.concurrent.TimeUnit

/** Periodic safety net for missed scheduling after a process interruption. */
internal object PrivateMmsRecoveryScan {
    fun ensureScheduled(context: Context): Boolean = try {
        val request = PeriodicWorkRequestBuilder<PrivateMmsRecoveryScanWorker>(15, TimeUnit.MINUTES).build()
        WorkManager.getInstance(context.applicationContext).enqueueUniquePeriodicWork(
            "private_mms_recovery_scan", ExistingPeriodicWorkPolicy.KEEP, request,
        )
        true
    } catch (_: Exception) { false }

    suspend fun recover(context: Context): Boolean {
        if (IncomingMmsReset.pending(context) && !IncomingMmsReset.run(context)) return false
        val repository = MessageRepository.get(context)
        return scan(
            notifications = { PrivateWapQueue(context).planTokens() },
            downloads = { PrivateMmsRecovery.candidates(context, repository) },
            enqueueNotification = { PrivateWapRecovery.enqueue(context, it) },
            enqueueDownload = { PrivateMmsRecovery.enqueue(context, it) },
        )
    }

    internal suspend fun scan(
        notifications: () -> List<String>?,
        downloads: suspend () -> List<String>?,
        enqueueNotification: (String) -> Boolean,
        enqueueDownload: (String) -> Boolean,
    ): Boolean {
        val wap = notifications() ?: return false
        val pdus = downloads() ?: return false
        var ok = true
        for (entry in wap) {
            if (!entry.matches(Regex("w[a-f0-9]{64}")) || !enqueueNotification(entry.drop(1))) ok = false
        }
        for (token in pdus) if (!enqueueDownload(token)) ok = false
        return ok
    }
}

class PrivateMmsRecoveryScanWorker(context: Context, parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result = try {
        if (PrivateMmsRecoveryScan.recover(applicationContext)) Result.success() else Result.retry()
    } catch (cancelled: kotlinx.coroutines.CancellationException) {
        throw cancelled
    } catch (_: Exception) {
        Result.retry()
    }
}

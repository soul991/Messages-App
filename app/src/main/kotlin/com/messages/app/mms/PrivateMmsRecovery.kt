package com.messages.app.mms

import android.content.Context
import android.telephony.SubscriptionManager
import androidx.work.BackoffPolicy
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.messages.core.MessageRepository
import java.util.concurrent.TimeUnit

internal object PrivateMmsRecovery {
    private const val KEY_TOKEN = "token"

    /** Null means recovery metadata was unavailable or corrupt and must be retried. */
    suspend fun candidates(context: Context, repository: MessageRepository): List<String>? {
        try {
            if (PendingMmsResetJournal(context).read() != null) return emptyList()
            val records = MmsTransactions.resetDownloadSnapshot(context) ?: return null
            val ready = records.filter { it.downloadReady }.mapTo(mutableSetOf()) { it.token }
            for (row in repository.db.pendingMms().all()) {
                if (!row.token.matches(Regex("[a-f0-9]{32}"))) return null
                ready += row.token
            }
            return ready.sorted()
        } catch (cancelled: kotlinx.coroutines.CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            return null
        }
    }

    fun enqueue(context: Context, token: String): Boolean {
        if (!token.matches(Regex("[a-f0-9]{32}"))) return false
        return try {
            val request = OneTimeWorkRequestBuilder<PrivateMmsRecoveryWorker>()
                .setInputData(workDataOf(KEY_TOKEN to token))
                .setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 30, TimeUnit.SECONDS)
                .build()
            WorkManager.getInstance(context.applicationContext)
                .enqueueUniqueWork("private_mms_$token", ExistingWorkPolicy.KEEP, request)
            true
        } catch (_: Exception) { false }
    }

    internal fun token(parameters: WorkerParameters): String? =
        parameters.inputData.getString(KEY_TOKEN)?.takeIf { it.matches(Regex("[a-f0-9]{32}")) }

    internal fun ownNumbers(context: Context): List<String>? {
        return try {
            val subscriptions = context.getSystemService(SubscriptionManager::class.java)?.activeSubscriptionInfoList ?: return null
            subscriptions.mapNotNull { it.number?.takeIf(String::isNotBlank) }
        } catch (_: Exception) { null }
    }
}

class PrivateMmsRecoveryWorker(context: Context, private val parameters: WorkerParameters) : CoroutineWorker(context, parameters) {
    override suspend fun doWork(): Result {
        val token = PrivateMmsRecovery.token(parameters) ?: return Result.failure()
        val repository = MessageRepository.get(applicationContext)
        val processor = PrivateIncomingMmsProcessor.forRepository(applicationContext, repository, onNew = { saved ->
            // Only newly committed rows notify. A replay must not repeat OTP or other side effects.
            val message = saved.message
            val normal = message.space == com.messages.core.db.Spaces.NORMAL
            runCatching {
                val contact = if (normal) repository.lookupContactName(message.address) else null
                com.messages.app.notify.MessageNotifier(applicationContext).notifyFor(message, saved.verdict, contact)
            }
            if (normal) runCatching { com.messages.app.widget.WidgetUpdater.requestUpdate(applicationContext) }
        }) {
            PrivateMmsRecovery.ownNumbers(applicationContext)
        }
        return when (processor.process(token)) {
            PrivateIncomingMmsProcessor.Result.COMPLETE -> Result.success()
            PrivateIncomingMmsProcessor.Result.RETRY, PrivateIncomingMmsProcessor.Result.DEFERRED -> Result.retry()
        }
    }
}

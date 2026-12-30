package com.messages.app.receiver

import android.app.Activity
import com.messages.app.mms.*
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.provider.Telephony
import android.telephony.SmsManager
import com.messages.core.MessageRepository

/** Persist the notification before dispatch. Never infer a public route from WAP headers. */
class MmsDeliverReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action != Telephony.Sms.Intents.WAP_PUSH_DELIVER_ACTION) return
        val pdu = intent.getByteArrayExtra("data") ?: return
        val subId = intent.getIntExtra(
            "android.telephony.extra.SUBSCRIPTION_INDEX",
            intent.getIntExtra("subscription", -1),
        ).takeIf { it >= 0 && it != Int.MAX_VALUE }
        val app = context.applicationContext
        ReceiverWork.launch(goAsync(), "MmsDeliverReceiver") {
            val staged = runCatching { MmsTransactions.stageIncomingNotification(app, pdu, subId) }.getOrNull()
            if (staged == MmsTransactions.NotificationStage.Suppressed) return@launch
            val stored = staged as? MmsTransactions.NotificationStage.Stored
                ?: (MmsTransactions.stageIncomingNotification(app, pdu, subId) as? MmsTransactions.NotificationStage.Stored)
            if (stored != null) {
                PrivateWapRecovery.enqueue(app, stored.token)
                PrivateMmsDownloadStarter.start(app, stored.token)
            } else android.util.Log.w("MmsDeliverReceiver", "Could not stage incoming MMS")
        }
    }
}

/** Pending callbacks issued before upgrade retain the same private verification rules. */
class MmsDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.getStringExtra(MmsTransactions.EXTRA_TOKEN)
        val successful = resultCode == Activity.RESULT_OK
        val app = context.applicationContext
        ReceiverWork.launch(goAsync(), "MmsDownloadReceiver") {
            PrivateMmsCallback.handle(app, token, successful) { PrivateMmsRecovery.enqueue(app, it) }
        }
    }
}

/** Pure, testable fallback policy for malformed/unavailable MMS deliveries. */
internal object MmsReceiveFallback {
    const val UNKNOWN_SENDER = "Unknown MMS sender"
    const val PARSE_FAILURE = "notification could not be read"
    const val DOWNLOAD_FAILURE = "couldn't be downloaded"
    const val PROCESSING_FAILURE = "couldn't be processed"

    fun addressOrUnknown(address: String?): String =
        address?.trim()?.takeIf { it.isNotEmpty() } ?: UNKNOWN_SENDER

    fun placeholderBody(reason: String): String = "[MMS message — $reason]"
}

/** Result of SmsManager.sendMultimediaMessage — finalize status + provider box. */
class MmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        // #15: one-shot opaque token → our own record. The message id, the temp
        // PDU to delete and the URI to revoke all come from here, never from a
        // mutable callback extra.
        val token = intent.getStringExtra(com.messages.app.mms.MmsTransactions.EXTRA_TOKEN)
        // Capture resultCode synchronously before goAsync() detaches mPendingResult.
        val rawResultCode = resultCode
        val ok = rawResultCode == Activity.RESULT_OK
        val failureCode = if (ok) null else rawResultCode
        val app = context.applicationContext
        // V2-34: keep consume()/settle() disk and prefs work off the main thread
        // while goAsync() holds the broadcast open until state is finalized.
        ReceiverWork.launch(goAsync(), TAG) {
            val record = com.messages.app.mms.MmsTransactions.consume(app, token)
            if (record == null) {
                android.util.Log.w(TAG, "unknown or already-settled MMS token")
                return@launch
            }
            // Deletes the temp send PDU (containment-checked) and revokes the
            // telephony grants now that the send is finished.
            com.messages.app.mms.MmsTransactions.settle(app, record)
            val messageId = record.messageId
            if (messageId <= 0L) return@launch
            MessageRepository.get(app).onMmsSendResult(messageId, ok, failureCode)
        }
    }

    private companion object {
        const val TAG = "MmsSentReceiver"
    }
}

/** Tracks SENT result for outgoing SMS (delivery status / resend on failure). */
class SmsSentReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val messageId = intent.getLongExtra("messageId", -1L)
        if (messageId == -1L) return
        val ok = resultCode == Activity.RESULT_OK
        // On failure the resultCode IS the SmsManager.RESULT_* value — stored
        // raw for debugging, mapped to the user-facing reason by SendFailure.
        val failureCode = if (ok) null else resultCode
        // R-13: this callback settles ONE (recipient, part) attempt; the
        // message-level status is derived from the whole matrix afterwards, so
        // it can no longer flip to SENT while other parts are in flight/failed.
        val attemptId = intent.getStringExtra("attemptId")
        ReceiverWork.launch(goAsync(), TAG) {
            val repo = com.messages.core.MessageRepository.get(context)
            repo.settleSendAttempt(messageId, attemptId, ok, failureCode)
            // V2-48: arm an automatic retry only if the whole matrix now reads
            // FAILED and the cause is on SendRetry's allowlist — armAutoRetry
            // decides both. Asked after the settle, not instead of it: a
            // multipart send whose first part failed is not retried while the
            // rest are still in flight, because resending then would duplicate
            // the parts that are about to succeed.
            if (!ok) {
                repo.armAutoRetry(messageId)?.let { delay ->
                    com.messages.app.schedule.Scheduler.scheduleRetry(context, messageId, delay)
                }
            }
        }
    }

    private companion object {
        const val TAG = "SmsSentReceiver"
    }
}

/**
 * Delivery report (§8.1): the carrier acknowledged handset delivery. Only
 * upgrades SENT → DELIVERED; never downgrades a FAILED message.
 */
class SmsDeliveredReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val messageId = intent.getLongExtra("messageId", -1L)
        if (messageId == -1L) return
        val delivered = resultCode == Activity.RESULT_OK
        val attemptId = intent.getStringExtra("attemptId")
        // R-13: record the report against its own attempt even when negative —
        // DELIVERED is only claimed once EVERY requested report came back OK.
        // Legacy rows (no attempt matrix) keep the old "ignore failures" path.
        if (!delivered && attemptId == null) return
        ReceiverWork.launch(goAsync(), TAG) {
            com.messages.core.MessageRepository.get(context)
                .settleDeliveryAttempt(messageId, attemptId, delivered)
        }
    }

    private companion object {
        const val TAG = "SmsDeliveredReceiver"
    }
}

/** Handles notification actions: mark read, copy OTP, inline reply, move to inbox/spam. */
class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val messageId = intent.getLongExtra("messageId", -1L)
        val threadId = intent.getLongExtra("threadId", -1L)
        val action = intent.getStringExtra("action") ?: return

        // Clipboard + toast need the main thread and no coroutine hop; the
        // notification stays up (the code may be needed again).
        if (action == "copy_otp") {
            intent.getStringExtra("otp")?.let {
                com.messages.app.notify.OtpClipboard.copy(context, it, toast = true)
            }
            return
        }

        // Inline reply text arrives via RemoteInput on the fired intent.
        val replyText = androidx.core.app.RemoteInput.getResultsFromIntent(intent)
            ?.getCharSequence(com.messages.app.notify.MessageNotifier.KEY_REPLY)
            ?.toString()?.trim()

        ReceiverWork.launch(goAsync(), TAG) {
            val repo = com.messages.core.MessageRepository.get(context)
            // V2-24: these actions only ever reach normal-space threads.
            // The locked space posts one content-free notification with a
            // fixed id, no threadId and no action buttons, so nothing here
            // can be fired against a LOCKED row.
            val space = com.messages.core.db.Spaces.NORMAL
            when (action) {
                "mark_read" -> if (threadId != -1L) {
                    repo.markThreadRead(threadId, space)
                }
                "reply" -> if (threadId != -1L && !replyText.isNullOrBlank()) {
                    val conv = repo.db.conversations().byThreadId(threadId)
                    if (conv != null) {
                        // Same path as the composer: provider-first store,
                        // then radio send on the conversation's chosen SIM.
                        val entity = repo.storeOutgoing(
                            conv.address, replyText,
                            System.currentTimeMillis(), conv.preferredSubId,
                        )
                        com.messages.app.schedule.SmsRadio.send(context, repo, entity)
                        repo.markThreadRead(threadId, space)
                    }
                }
                "not_spam" -> if (messageId != -1L) repo.moveToInbox(messageId)
                "spam" -> if (messageId != -1L) repo.moveToSpam(messageId)
            }
            // R-15: cancels the thread notification AND the separate fraud
            // warning, which previously survived a "Not spam" action.
            com.messages.app.notify.MessageNotifier.cancelThread(context, threadId)
            com.messages.app.widget.WidgetUpdater.requestUpdate(context)
        }
    }

    private companion object {
        const val TAG = "NotificationActionReceiver"
    }
}

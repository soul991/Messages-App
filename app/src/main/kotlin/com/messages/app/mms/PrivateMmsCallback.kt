package com.messages.app.mms

import android.app.Activity
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent

/** Keeps callback authority and bytes private; never creates a provider fallback. */
internal object PrivateMmsCallback {
    enum class Outcome { SCHEDULED, RETAINED, BUSY, UNKNOWN }

    fun handle(context: Context, token: String?, successful: Boolean, enqueue: (String) -> Boolean): Outcome {
        if (!successful) {
            val record = MmsTransactions.retainFailedDownload(context, token) ?: return Outcome.UNKNOWN
            MmsTransactions.contentUriOf(context, record)?.let { TelephonyGrants.revokeChecked(context, it) }
            return Outcome.RETAINED
        }
        val claim = MmsTransactions.claimForProcessing(context, token)
        val accepted = when (claim) {
            is MmsTransactions.DownloadClaim.Claimed -> {
                try { MmsTransactions.contentUriOf(context, claim.record)?.let { TelephonyGrants.revokeChecked(context, it) } }
                finally { MmsTransactions.releaseDownload(claim.record.token) }
                claim.record.token
            }
            MmsTransactions.DownloadClaim.Deferred -> {
                val record = MmsTransactions.resetDownloadSnapshot(context)?.singleOrNull { it.token == token }
                record?.let { MmsTransactions.contentUriOf(context, it)?.let { uri -> TelephonyGrants.revokeChecked(context, uri) } }
                token ?: return Outcome.UNKNOWN
            }
            MmsTransactions.DownloadClaim.Busy -> return Outcome.BUSY
            MmsTransactions.DownloadClaim.Unknown -> return Outcome.UNKNOWN
        }
        return if (runCatching { enqueue(accepted) }.getOrDefault(false)) Outcome.SCHEDULED else Outcome.RETAINED
    }
}

class PrivateMmsDownloadReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val token = intent.getStringExtra(MmsTransactions.EXTRA_TOKEN)
        val successful = resultCode == Activity.RESULT_OK
        val app = context.applicationContext
        com.messages.app.receiver.ReceiverWork.launch(goAsync(), "PrivateMmsDownloadReceiver") {
            PrivateMmsCallback.handle(app, token, successful) {
                PrivateMmsRecovery.enqueue(app, it)
            }
        }
    }
}

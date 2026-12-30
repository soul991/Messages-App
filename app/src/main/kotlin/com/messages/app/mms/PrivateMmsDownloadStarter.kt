package com.messages.app.mms

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.net.Uri
import androidx.core.content.FileProvider
import java.io.File

internal object PrivateMmsDownloadStarter {
    fun start(
        context: Context,
        wapToken: String,
        smsManagerFor: (Context, Int?) -> android.telephony.SmsManager =
            com.messages.app.sms.SmsManagers::forSubscription,
        uriForFile: (File) -> Uri = { file ->
            FileProvider.getUriForFile(context, "${context.packageName}.fileprovider", file)
        },
    ): MmsTransactions.NotificationHandoff =
        MmsTransactions.handoffNotificationDownload(context, wapToken,
            uriForFile = uriForFile,
            handToPlatform = { plan ->
                val callback = PendingIntent.getBroadcast(context, 0, callbackIntent(context, plan.record.token),
                    PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_MUTABLE)
                try {
                    TelephonyGrants.grant(context, plan.uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION or Intent.FLAG_GRANT_WRITE_URI_PERMISSION)
                    smsManagerFor(context, plan.record.subId)
                        .downloadMultimediaMessage(context, plan.location, plan.uri, null, callback)
                } catch (failure: Exception) {
                    TelephonyGrants.revokeChecked(context, plan.uri)
                    throw failure
                }
            })

    internal fun callbackIntent(context: Context, token: String): Intent {
        require(token.matches(Regex("[a-f0-9]{32}")))
        return Intent(context, PrivateMmsDownloadReceiver::class.java)
            .setData(Uri.parse("messages-mms://download/$token"))
            .putExtra(MmsTransactions.EXTRA_TOKEN, token)
    }
}

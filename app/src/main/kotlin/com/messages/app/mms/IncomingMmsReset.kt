package com.messages.app.mms

import android.content.Context
import com.messages.app.notify.MessageNotifier
import com.messages.app.ui.secret.SecretSession
import com.messages.core.MessageRepository
import com.messages.core.secret.SecretSpace

internal object IncomingMmsReset {
    fun pending(context: Context) = runCatching { PendingMmsResetJournal(context).read() != null }.getOrDefault(true)

    /** Background workers may only resume an existing, explicitly confirmed plan. */
    suspend fun run(context: Context, confirm: Boolean = false): Boolean {
        val app = context.applicationContext
        val repo = MessageRepository.get(app)
        return repo.coordinateLockedReset { wipe ->
            if (!confirm && !pending(app)) return@coordinateLockedReset true
            val backend = PersistentPendingMmsResetBackend.forRepository(app, repo,
                ownNumbers = { PrivateMmsRecovery.ownNumbers(app) },
                wipe = {
                    SecretSession.lock()
                    wipe()
                    SecretSpace.clearAll(app)
                    androidx.core.app.NotificationManagerCompat.from(app).cancel(MessageNotifier.LOCKED_SPACE_ID)
                    true
                })
            PendingMmsResetCoordinator(backend).run(confirmed = true) == PendingResetResult.COMPLETE
        }
    }
}

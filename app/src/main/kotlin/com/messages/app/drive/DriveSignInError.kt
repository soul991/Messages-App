package com.messages.app.drive

import android.content.Context
import com.google.android.gms.auth.GoogleAuthException
import com.google.android.gms.auth.api.signin.GoogleSignInStatusCodes
import com.google.android.gms.common.api.ApiException
import com.google.android.gms.common.api.CommonStatusCodes
import com.messages.app.R
import com.messages.core.backup.BackupManager

/** Maps a sign-in failure to a message worth showing the user (§8.3 sign-in flow). */
object DriveSignInError {

    /**
     * The technical reason, unwrapped. GMS status codes are English identifiers
     * that go straight through — they are what a support thread is searched by,
     * so translating them would make the failure harder to look up, not easier.
     * Pure and JVM-tested; [describe] wraps it in the sentence.
     */
    fun reason(e: Throwable): String = when (e) {
        is ApiException -> GoogleSignInStatusCodes.getStatusCodeString(e.statusCode)
        is DriveClient.DriveHttpException -> "HTTP ${e.code}"
        else -> e.javaClass.simpleName
    }

    private fun isAccessDenied(e: Throwable): Boolean =
        (e is DriveClient.DriveHttpException && e.accessDenied) ||
            e is GoogleAuthException ||
            e.message?.contains("access_denied", ignoreCase = true) == true

    private fun hasIncompleteListingCause(e: Throwable): Boolean {
        var cur: Throwable? = e.cause
        var hops = 0
        while (cur != null && hops < 5) {
            if (cur is DriveClient.IncompleteListing) return true
            cur = cur.cause
            hops++
        }
        return false
    }

    internal fun exportLimitResource(reason: BackupManager.ExportFailureReason): Int = when (reason) {
        BackupManager.ExportFailureReason.ATTACHMENT_UNAVAILABLE ->
            R.string.drive_export_attachment_unavailable
        BackupManager.ExportFailureReason.ATTACHMENTS_TOO_LARGE ->
            R.string.drive_export_attachments_too_large
        BackupManager.ExportFailureReason.BACKUP_TOO_LARGE ->
            R.string.drive_export_backup_too_large
        BackupManager.ExportFailureReason.LOCKED_CHATS_UNAVAILABLE ->
            R.string.drive_export_locked_chats_unavailable
        BackupManager.ExportFailureReason.LOCKED_ATTACHMENT_UNAVAILABLE ->
            R.string.drive_export_locked_attachment_unavailable
        BackupManager.ExportFailureReason.LOCKED_ATTACHMENTS_TOO_LARGE ->
            R.string.drive_export_locked_attachments_too_large
        BackupManager.ExportFailureReason.LOCKED_CHATS_TOO_LARGE ->
            R.string.drive_export_locked_chats_too_large
    }

    internal fun messageResource(e: Throwable): Int = when {
        e is ApiException && e.statusCode == CommonStatusCodes.DEVELOPER_ERROR ->
            R.string.drive_sign_in_configuration_error
        e is DriveClient.RecoverableAuthException ->
            R.string.drive_error_needs_permission
        e is BackupManager.ExportLimitException ->
            exportLimitResource(e.reason)
        e is DriveClient.IncompleteListing || hasIncompleteListingCause(e) -> R.string.drive_incomplete_listing
        isAccessDenied(e) ->
            R.string.drive_access_denied
        else -> R.string.drive_sign_in_failed
    }

    fun actionError(context: Context, fallback: Int, e: Throwable): String =
        when (val id = messageResource(e)) {
            R.string.drive_sign_in_failed -> context.getString(fallback, localReason(context, e))
            else -> context.getString(id)
        }

    internal fun matchesMultipleKeysMessage(template: String, message: String?): Boolean {
        if (message.isNullOrBlank()) return false
        // Work with the unformatted resource so literal zeros, punctuation and RTL
        // text cannot change the count slot. Accept localized decimal digits only.
        val parts = template.split("%1\$d")
        if (parts.size != 2) return false
        val prefix = parts[0].replace("%%", "%")
        val suffix = parts[1].replace("%%", "%")
        val count = message.length - prefix.length - suffix.length
        return count in 1..5 && message.startsWith(prefix) && message.endsWith(suffix) &&
            message.substring(prefix.length, prefix.length + count).all { it.isDigit() }
    }

    // Preserve local recovery guidance. An arbitrary provider or parser message is never UI copy.
    private fun localReason(context: Context, e: Throwable): String {
        if (e is IllegalArgumentException || e is IllegalStateException) {
            val guidance = listOf(
                R.string.drive_error_mixed_custody, R.string.drive_error_recovery_code_needed,
                R.string.drive_error_corrupt_key, R.string.drive_error_duplicate_key,
                R.string.drive_key_unverified, R.string.drive_error_key_file_missing,
                R.string.drive_error_not_signed_in, R.string.drive_error_vault_verify,
                R.string.drive_error_already_protected, R.string.drive_error_password_required,
            )
            guidance.firstOrNull { context.getString(it) == e.message }?.let { return context.getString(it) }
            val multiTemplate = context.getString(R.string.drive_error_multiple_keys)
            if (matchesMultipleKeysMessage(multiTemplate, e.message)) {
                return e.message!!
            }
        }
        return reason(e)
    }

    fun describe(context: Context, e: Throwable): String =
        actionError(context, R.string.drive_sign_in_failed, e)
}

package com.fsck.k9.activity.compose

import android.content.Context
import androidx.annotation.VisibleForTesting
import androidx.appcompat.app.AppCompatActivity
import com.fsck.k9.mail.Address
import com.fsck.k9.mailstore.KnownContacts
import com.fsck.k9.ui.R
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import net.thunderbird.feature.impersonation.RecipientChecker
import net.thunderbird.feature.impersonation.SuspectRecipient
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Asks, before a message is sent, about an address that looks mistyped.
 */
internal object RecipientConfirmation : KoinComponent {
    private val recipientChecker: RecipientChecker by inject()
    private val knownContacts: KnownContacts by inject()

    /**
     * Called on the main thread, at most one of them.
     */
    interface Callback {
        /**
         * The addresses are fine, or the reader said they are.
         */
        fun onRecipientsConfirmed()

        /**
         * The message is not to be sent yet.
         *
         * @param corrections the addresses to replace, in lower case, and what to replace each with.
         */
        fun onCorrect(corrections: Map<String, String>)

        /**
         * The reader went back to the message.
         */
        fun onCancelled()
    }

    @JvmStatic
    fun check(activity: AppCompatActivity, recipients: List<Address>, callback: Callback) {
        val addresses = recipients.mapNotNull { it.address }
        SendChecks.run(activity, { findSuspects(addresses) }) { suspects ->
            if (suspects.isEmpty()) {
                callback.onRecipientsConfirmed()
            } else {
                showDialog(activity, suspects, callback)
            }
        }
    }

    /**
     * Someone in the phone's own contacts is not a slip, even when they have never been written to.
     */
    private fun findSuspects(addresses: List<String>): List<SuspectRecipient> {
        return recipientChecker.check(addresses).filterNot { knownContacts.isKnown(it.address) }
    }

    private fun showDialog(activity: AppCompatActivity, suspects: List<SuspectRecipient>, callback: Callback) {
        val dialog = MaterialAlertDialogBuilder(activity)
            .setTitle(
                activity.resources.getQuantityString(R.plurals.compose_recipient_check_title, suspects.size),
            )
            .setMessage(messageText(activity, suspects))
            .setPositiveButton(R.string.compose_recipient_check_correct) { _, _ ->
                callback.onCorrect(suspects.associate { it.address to it.likelyAddress })
            }
            .setNegativeButton(R.string.compose_recipient_check_send_anyway) { _, _ ->
                callback.onRecipientsConfirmed()
            }
            .setOnCancelListener { callback.onCancelled() }
            .show()
        SendChecks.dismissWith(activity, dialog)
    }

    @VisibleForTesting
    fun messageText(context: Context, suspects: List<SuspectRecipient>): String {
        return suspects.joinToString(separator = "\n\n") { suspect ->
            context.getString(R.string.compose_recipient_check_message, suspect.address, suspect.likelyAddress)
        }
    }
}

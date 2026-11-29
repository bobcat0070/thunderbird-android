package com.fsck.k9.activity.compose

import android.content.Context
import androidx.appcompat.app.AppCompatActivity
import androidx.core.content.edit
import com.fsck.k9.mail.Address
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Message.RecipientType
import com.fsck.k9.ui.R
import com.fsck.k9.ui.messageview.SenderNotes
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import net.thunderbird.core.android.account.LegacyAccountManager
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * Set by a delivering server to record the address it delivered to.
 */
private val DELIVERY_HEADERS = listOf("Delivered-To", "X-Original-To")

private val DOMAINS_IGNORING_DOTS = setOf("gmail.com", "googlemail.com")

private const val PREFERENCES_NAME = "bcc_confirmation"
private const val KEY_REACHES_READER = "reaches_reader"

/**
 * Asks before a reply to all gives away that the reader was sent a blind copy.
 */
internal object BccConfirmation : KoinComponent {
    private val accountManager: LegacyAccountManager by inject()

    /**
     * @param onReplyToSender called when the reader chose to reply to the sender alone.
     */
    @JvmStatic
    fun check(activity: AppCompatActivity, message: Message, onReplyToSender: Runnable) {
        val ownAddresses = accountManager.findAll().flatMap { it.identities }.mapNotNull { it.email }
        if (!isLikelyBlindCopy(message, ownAddresses + addressesReachingReader(activity))) return

        // With one address there, the reader may know it as a group they are in or another address of theirs.
        val onlyRecipient = message.getRecipients(RecipientType.TO).singleOrNull()?.address
        val builder = MaterialAlertDialogBuilder(activity)
            .setTitle(R.string.compose_bcc_title)
            .setMessage(messageText(activity, onlyRecipient))
            .setPositiveButton(R.string.compose_bcc_reply_to_sender) { _, _ -> onReplyToSender.run() }
            .setNegativeButton(R.string.compose_bcc_reply_to_all, null)

        if (onlyRecipient != null) {
            builder.setNeutralButton(R.string.compose_bcc_reaches_me) { _, _ ->
                rememberReachesReader(activity, onlyRecipient)
            }
        }
        SendChecks.dismissWith(activity, builder.show())
    }

    private fun messageText(context: Context, onlyRecipient: String?): String {
        return if (onlyRecipient != null) {
            context.getString(R.string.compose_bcc_message_one_recipient, onlyRecipient)
        } else {
            context.getString(R.string.compose_bcc_message)
        }
    }

    internal fun addressesReachingReader(context: Context): Set<String> {
        return preferences(context).getStringSet(KEY_REACHES_READER, null).orEmpty()
    }

    internal fun rememberReachesReader(context: Context, address: String) {
        val addresses = addressesReachingReader(context) + address.trim().lowercase()
        preferences(context).edit { putStringSet(KEY_REACHES_READER, addresses) }
    }

    private fun preferences(context: Context) = context.getSharedPreferences(PREFERENCES_NAME, Context.MODE_PRIVATE)
}

/**
 * Whether a message reached the reader without naming them: none of their addresses is in To or Cc, others are.
 *
 * A mailing list is addressed to the list, so it means nothing there. Nor does it when the mail server recorded that it
 * delivered to one of the addresses that are there, as it does for an alias or a forward the app does not know of.
 *
 * @param readerAddresses the addresses mail reaches the reader on, as far as the app knows.
 */
internal fun isLikelyBlindCopy(message: Message, readerAddresses: Collection<String>): Boolean {
    val reader = readerAddresses.mapTo(HashSet(), ::mailbox)
    val senders = message.from.mapNotNullTo(HashSet()) { it.address?.let(::mailbox) }
    val recipients = listOf(RecipientType.TO, RecipientType.CC)
        .flatMap { message.getRecipients(it).asList() }
        .mapNotNullTo(HashSet()) { recipient -> recipient.address?.let(::mailbox) }
    val delivered = DELIVERY_HEADERS
        .flatMap { message.getHeader(it).asList() }
        .flatMap { Address.parse(it).asList() }
        .mapNotNull { it.address?.let(::mailbox) }

    return recipients.any { it !in senders } &&
        recipients.none { it in reader } &&
        senders.none { it in reader } &&
        delivered.none { it in recipients } &&
        !SenderNotes.isMailingList(message)
}

/**
 * The mailbox an address stands for: without a plus address's tag, and without dots where they mean nothing.
 */
private fun mailbox(address: String): String {
    val lowercase = address.trim().lowercase()
    val domain = lowercase.substringAfterLast('@', missingDelimiterValue = "")
    val localPart = lowercase.substringBeforeLast('@').substringBefore('+')

    return (if (domain in DOMAINS_IGNORING_DOTS) localPart.replace(".", "") else localPart) + "@" + domain
}

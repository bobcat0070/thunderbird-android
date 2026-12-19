package com.fsck.k9.ui.messagelist

import androidx.annotation.ColorInt
import net.thunderbird.feature.blocklist.BlocklistKind
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.mail.Address
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.feature.mail.message.classification.api.MessageClass
import com.fsck.k9.mail.MessageImportance
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.message.MessageId

data class MessageListItem(
    val account: LegacyAccount,
    val subject: String?,
    val threadCount: Int,
    val messageDate: Long,
    val internalDate: Long,
    val displayName: CharSequence,
    val displayAddress: Address?,
    val displayMessageDateTime: String,
    val previewText: String,
    val isMessageEncrypted: Boolean,
    val isRead: Boolean,
    val isStarred: Boolean,
    val isAnswered: Boolean,
    val isForwarded: Boolean,
    val hasAttachments: Boolean,
    val uniqueId: Long,
    val folderId: FolderId,
    val messageUid: String,
    val messageId: MessageId,
    val threadRoot: Long,
    @get:ColorInt
    val contactColor: Int,
    val classification: MessageClass,
    val isSenderAuthenticated: Boolean,
    val importance: MessageImportance = MessageImportance.NORMAL,
    /**
     * The categories the server keeps on the message, such as the ones assigned in Outlook. Not the
     * [classification], which the app works out for itself.
     */
    val serverCategories: List<String> = emptyList(),
    /**
     * Whether the sender looks like someone they are not; see [net.thunderbird.feature.impersonation.Impersonation].
     */
    val isPossibleImpersonation: Boolean = false,
    /**
     * Which blocklist the sender's domain is on, if any; see [net.thunderbird.feature.blocklist.DomainBlocklist].
     */
    val senderBlocklistKind: BlocklistKind? = null,
    /**
     * Whether the message came on one of the reader's plus addresses from a sender it was not given to; see
     * [net.thunderbird.feature.plusaddress.PlusAddressLeak].
     */
    val isPlusAddressLeak: Boolean = false,
    /**
     * The folder the message is in, named only when the list holds mail from more than one folder; see
     * [withFolderNames].
     */
    val folderName: String? = null,
) {
    val messageReference: MessageReference
        get() = MessageReference(account.id, folderId, messageUid)

    val key: MessageListItemKey
        get() = MessageListItemKey(account.id, messageId)
}

/**
 * Identifies a message in a list that can show messages of several accounts.
 *
 * A [MessageId] alone is not enough: accounts that existed before message IDs carried an account key can share that
 * key, and then their messages with the same legacy database ID have equal message IDs.
 */
data class MessageListItemKey(val accountId: AccountId, val messageId: MessageId)

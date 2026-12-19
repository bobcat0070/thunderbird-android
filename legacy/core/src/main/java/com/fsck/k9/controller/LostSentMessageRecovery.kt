package com.fsck.k9.controller

import androidx.annotation.WorkerThread
import app.k9mail.legacy.mailstore.MessageStoreManager
import com.fsck.k9.controller.MessagingControllerCommands.PendingAppend
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId

private const val TAG = "LostSentMessageRecovery"

/**
 * The ID that stood in for an Outbox that had not been looked up yet. No folder has it.
 */
private const val MISSING_OUTBOX_FOLDER_ID = -1L

/**
 * Moves messages that were lost on sending to Drafts.
 *
 * Builds from 2026-09-03 to 2026-12-11 could save a sent message to a folder that does not exist, where it was neither
 * sent nor shown. It goes to Drafts rather than to the Outbox, because it may be months old or have been written again
 * since: whether it is still to be sent is for the user to decide.
 */
class LostSentMessageRecovery(
    private val accountManager: LegacyAccountManager,
    private val messageStoreManager: MessageStoreManager,
    private val localMessageUploader: LocalMessageUploader,
    private val logger: Logger,
) {
    /**
     * Does nothing but one query per account when no message is lost. Messages of an account without a Drafts folder
     * stay where they are until it has one.
     */
    @WorkerThread
    @Suppress("TooGenericExceptionCaught")
    fun moveLostMessagesToDrafts() {
        for (account in accountManager.findAll()) {
            try {
                moveLostMessagesToDrafts(account)
            } catch (e: Exception) {
                logger.error(TAG, e) { "Could not move lost messages to Drafts for account ${account.id}" }
            }
        }
    }

    private fun moveLostMessagesToDrafts(account: LegacyAccount) {
        val messageStore = messageStoreManager.getMessageStore(account.id)
        val lostMessages = messageStore.getMessages(
            selection = "messages.folder_id = ?",
            selectionArgs = arrayOf(MISSING_OUTBOX_FOLDER_ID.toString()),
            sortOrder = "messages.id",
            messageMapper = { message -> message.id to message.messageServerId },
        )
        if (lostMessages.isEmpty()) return

        val draftsFolderId = account.draftsFolderId
        if (draftsFolderId == null) {
            logger.warn(TAG) { "${lostMessages.size} lost messages, but no Drafts folder for account ${account.id}" }
            return
        }

        val draftServerIds = lostMessages.mapNotNull { (messageId, messageServerId) ->
            val draftId = messageStore.moveMessage(messageId, draftsFolderId)
            // Moving leaves a placeholder behind, for a server to be told about. This message never was on one.
            messageStore.destroyMessagesWithoutFolder(listOf(messageServerId))

            messageStore.getMessageServerId(draftId)
        }
        localMessageUploader.upload(account.id, draftsFolderId, draftServerIds)

        logger.info(TAG) { "Moved ${lostMessages.size} lost messages to Drafts for account ${account.id}" }
    }
}

/**
 * Puts messages that are only on the device on the server as well, if the account's server takes them.
 */
fun interface LocalMessageUploader {
    fun upload(accountId: AccountId, folderId: FolderId, messageServerIds: List<String>)
}

internal class ControllerLocalMessageUploader(
    private val messagingController: MessagingController,
) : LocalMessageUploader {
    override fun upload(accountId: AccountId, folderId: FolderId, messageServerIds: List<String>) {
        if (!messagingController.supportsUpload(accountId)) return

        for (messageServerId in messageServerIds) {
            messagingController.queuePendingCommand(accountId, PendingAppend.create(folderId, messageServerId))
        }
        messagingController.processPendingCommands(accountId)
    }
}

package net.thunderbird.app.common.feature.sentcheck

import app.k9mail.legacy.mailstore.MessageStoreManager
import app.k9mail.legacy.message.controller.SimpleMessagingListener
import com.fsck.k9.controller.LostSentMessageRecovery
import com.fsck.k9.controller.MessagingController
import com.fsck.k9.mail.FolderType
import java.util.concurrent.CountDownLatch
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicBoolean
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId

/**
 * How long to wait for the controller, which may have a sync to finish first. Within the ten minutes Android gives a
 * background job, with room for sending and syncing both.
 */
private const val WAIT_MINUTES = 3L

/**
 * Looks for sent mail in the message store, and has the [MessagingController] send and sync.
 */
internal class LegacySentMailbox(
    private val accountManager: LegacyAccountManager,
    private val messageStoreManager: MessageStoreManager,
    private val messagingController: MessagingController,
    private val lostSentMessageRecovery: LostSentMessageRecovery,
) : SentMailbox {

    override fun hasAccount(accountId: AccountId): Boolean = accountManager.findById(accountId) != null

    override fun serverFilesSentCopy(accountId: AccountId): Boolean {
        val account = accountManager.findById(accountId) ?: return false
        return account.sentFolderId != null && messagingController.savesSentMessages(accountId)
    }

    override fun find(accountId: AccountId, messageIdHeader: String): Set<MailPlace> {
        val folderIds = findFolderIds(accountId, "messages.message_id = ?", messageIdHeader)
        if (folderIds.isEmpty()) return emptySet()

        val failedFolderIds = findFolderIds(
            accountId,
            "messages.message_id = ? AND messages.flags LIKE '%${Flag.X_SEND_FAILED.name}%'",
            messageIdHeader,
        )
        val messageStore = messageStoreManager.getMessageStore(accountId)
        return folderIds.mapTo(mutableSetOf()) { folderId ->
            when (messageStore.getFolder(folderId) { it.type }) {
                null -> MailPlace.NO_FOLDER

                FolderType.OUTBOX ->
                    if (folderId in failedFolderIds) MailPlace.OUTBOX_AFTER_FAILURE else MailPlace.OUTBOX

                FolderType.DRAFTS -> MailPlace.DRAFTS

                else -> MailPlace.ELSEWHERE
            }
        }
    }

    private fun findFolderIds(accountId: AccountId, selection: String, messageIdHeader: String): Set<FolderId> {
        return messageStoreManager.getMessageStore(accountId).getMessages(
            selection = selection,
            selectionArgs = arrayOf(messageIdHeader),
            sortOrder = "messages.id",
            messageMapper = { message -> message.folderId },
        ).toSet()
    }

    override fun recoverStrandedMessages() {
        lostSentMessageRecovery.moveLostMessagesToDrafts()
    }

    override fun sendOutbox(accountId: AccountId): Boolean {
        messagingController.sendPendingMessages(accountId, null)
        return awaitController()
    }

    override fun syncSentFolder(accountId: AccountId): Boolean {
        val sentFolderId = accountManager.findById(accountId)?.sentFolderId ?: return false
        val isSynced = AtomicBoolean(false)
        val listener = object : SimpleMessagingListener() {
            override fun synchronizeMailboxFinished(accountId: AccountId, folderId: FolderId) {
                isSynced.set(true)
            }
        }
        messagingController.synchronizeMailbox(accountId, sentFolderId, false, listener)
        return awaitController() && isSynced.get()
    }

    /**
     * Waits for what was just handed to the controller, which runs background commands one at a time and in order.
     */
    private fun awaitController(): Boolean {
        val done = CountDownLatch(1)
        messagingController.putBackground("awaitSentCheck", null) { done.countDown() }
        return done.await(WAIT_MINUTES, TimeUnit.MINUTES)
    }
}

package net.thunderbird.app.common.feature.mailboxstorage

import app.k9mail.legacy.message.controller.SimpleMessagingListener
import kotlin.coroutines.cancellation.CancellationException
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId

private const val LOG_TAG = "MailboxStorage"

/**
 * Checks an account's storage quota after its Inbox synced, which is when the app is online and already talking to
 * the server. Runs on the sync thread; the checker asks the server at most once a day.
 */
internal class MailboxStorageMessagingListener(
    private val accountManager: LegacyAccountManager,
    private val mailboxStorageChecker: MailboxStorageChecker,
    private val logger: Logger,
) : SimpleMessagingListener() {

    override fun synchronizeMailboxFinished(accountId: AccountId, folderId: FolderId) {
        val account = accountManager.findById(accountId) ?: return
        if (account.inboxFolderId != folderId) return

        try {
            mailboxStorageChecker.check(accountId)
        } catch (e: CancellationException) {
            throw e
        } catch (@Suppress("TooGenericExceptionCaught") e: Exception) {
            // A quota that cannot be read must never fail the sync it rides on; the next sync asks again.
            logger.warn(LOG_TAG) { "Could not read the mailbox storage quota: ${e::class.simpleName}" }
        }
    }
}

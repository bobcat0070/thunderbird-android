package net.thunderbird.app.common.feature.impersonation

import app.k9mail.legacy.mailstore.MessageStoreManager
import com.fsck.k9.mailstore.AuthenticationServerTrust
import com.fsck.k9.mailstore.authenticatedSendingDomains
import com.fsck.k9.mailstore.authenticationOutcomes
import com.fsck.k9.mailstore.authenticationResultsHeaderName
import com.fsck.k9.mailstore.hasDmarcFail
import com.fsck.k9.mailstore.hasDmarcPass
import com.fsck.k9.mailstore.senderDomainOf
import com.fsck.k9.search.specialFolderId
import net.thunderbird.app.common.feature.mailscan.toFolderIdSelectionArg
import net.thunderbird.app.common.feature.newsletter.NAME_SEPARATOR
import net.thunderbird.app.common.feature.newsletter.SENDER_ADDRESS_CONDITION
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.impersonation.SenderChecksChange
import net.thunderbird.feature.impersonation.SenderChecksHistory
import net.thunderbird.feature.search.legacy.UnifiedFolderKind

/**
 * How many earlier messages must have passed before a failure counts as a change. Fewer is not a habit: two passing
 * newsletters say little about how the sender's mail usually arrives.
 */
internal const val MIN_EARLIER_PASSES = 3

/**
 * How many of the sender's most recent messages are read. Enough to see a habit, few enough to read on opening a
 * message; the copies of the message itself are among them, hence the margin.
 */
private const val RECENT_MAIL_LIMIT = 25

/**
 * Reads the sender's earlier mail in the same account and what the account's server said about each message.
 *
 * Only the same account: each account's server writes its own verdicts, under its own name, and the trusted name of
 * one says nothing about another's. Spam is left out - forged mail that was caught says nothing about how the
 * sender's real mail arrives.
 */
internal class LegacySenderChecksHistory(
    private val accountManager: LegacyAccountManager,
    private val messageStoreManager: MessageStoreManager,
    private val authenticationServerTrust: AuthenticationServerTrust,
) : SenderChecksHistory {

    override fun checksChanged(
        accountId: String,
        senderAddress: String,
        authenticationResults: List<String>,
    ): SenderChecksChange? {
        val trustedServerId = authenticationServerTrust.trustedServerId(accountId)
        val isJudgedFailure = trustedServerId != null &&
            isJudgedFailure(authenticationResults, senderDomainOf(senderAddress), trustedServerId)
        val account = accountManager.findAll().firstOrNull { it.id.toString() == accountId }?.takeIf { isJudgedFailure }

        // The sender's earlier mail is only read for a message that could be a change, which most are not.
        return account?.let {
            senderChecksChange(
                senderAddress,
                authenticationResults,
                recentMail(account, senderAddress),
                trustedServerId,
            )
        }
    }

    private fun recentMail(account: LegacyAccount, senderAddress: String): List<StoredVerdict> {
        val messageStore = messageStoreManager.getMessageStore(account.id)
        val spamFolderId = account.specialFolderId(UnifiedFolderKind.SPAM)
        val selection = if (spamFolderId == null) {
            SENDER_ADDRESS_CONDITION
        } else {
            "$SENDER_ADDRESS_CONDITION AND messages.folder_id != ?"
        }
        val selectionArgs =
            listOfNotNull(senderAddress.trim().lowercase() + NAME_SEPARATOR, spamFolderId?.toFolderIdSelectionArg())
        val headerName = authenticationResultsHeaderName()

        return messageStore.getMessages(
            selection = selection,
            selectionArgs = selectionArgs.toTypedArray(),
            sortOrder = "messages.date DESC",
            messageMapper = { message -> Triple(message.folderId, message.messageServerId, message.messageDate) },
            limit = RECENT_MAIL_LIMIT,
        ).mapNotNull { (folderId, serverId, sentAt) ->
            // A message stored without its header, or removed since the list was read, has nothing to tell.
            runCatching { messageStore.getHeaders(folderId, serverId, setOf(headerName)) }.getOrNull()
                ?.filter { it.name.equals(headerName, ignoreCase = true) }
                ?.map { it.value }
                ?.let { StoredVerdict(sentAt, it) }
        }
    }
}

/**
 * A stored message's date and its `Authentication-Results` headers.
 */
internal class StoredVerdict(
    val sentAt: Long,
    val authenticationResults: List<String>,
)

/**
 * Whether the account's server found the message failed DMARC for its sender's domain: the domain's owner saying it
 * is not theirs. Anything short of that - Microsoft's `bestguesspass`, or a lookup that came back empty or in error,
 * which a passing sender's mail gets now and then when DNS hiccups - is not a change worth a warning.
 */
private fun isJudgedFailure(authenticationResults: List<String>, domain: String?, trustedServerId: String): Boolean {
    return hasDmarcFail(authenticationResults, domain, trustedServerId)
}

/**
 * Compares a message with the sender's other stored mail.
 *
 * Mail the server said nothing about is passed over rather than counted against the sender: it was stored before
 * the server's name was known, or came in through a server that writes no verdict. Every message it did judge must
 * have passed. A sender whose mail sometimes fails - a domain with no policy, a list that rewrites messages - has no
 * habit to break, and a note on every failure would only teach the reader to ignore it.
 *
 * @param recentMail the sender's stored mail, the message itself and its copies included: those carry exactly the
 *   same headers and are left out here.
 */
internal fun senderChecksChange(
    senderAddress: String,
    authenticationResults: List<String>,
    recentMail: List<StoredVerdict>,
    trustedServerId: String?,
): SenderChecksChange? {
    val domain = senderDomainOf(senderAddress)
    val thisMessage = authenticationResults.normalized()
    val judged = if (trustedServerId != null && isJudgedFailure(authenticationResults, domain, trustedServerId)) {
        recentMail
            .filter { it.authenticationResults.normalized() != thisMessage }
            .filter { authenticationOutcomes(it.authenticationResults, domain, trustedServerId).isNotEmpty() }
    } else {
        emptyList()
    }
    val isHabit = judged.size >= MIN_EARLIER_PASSES &&
        judged.all { hasDmarcPass(it.authenticationResults, domain, trustedServerId) }

    return if (isHabit) {
        SenderChecksChange(
            earlierPasses = judged.size,
            passingSince = judged.minOf { it.sentAt },
            usualSendingDomains = judged
                .flatMap { authenticatedSendingDomains(it.authenticationResults, trustedServerId) }
                .distinct(),
            sendingDomains = authenticatedSendingDomains(authenticationResults, trustedServerId),
        )
    } else {
        null
    }
}

/**
 * The headers with their folding and spacing evened out, which the stored copy and the one in hand may not share.
 */
private fun List<String>.normalized(): List<String> = map { it.replace(WHITESPACE, " ").trim() }

private val WHITESPACE = Regex("""\s+""")

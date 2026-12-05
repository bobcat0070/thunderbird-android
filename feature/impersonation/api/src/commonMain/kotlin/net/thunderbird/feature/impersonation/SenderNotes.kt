package net.thunderbird.feature.impersonation

/**
 * Replies to a message would go to an address at another domain than the one the message came from.
 *
 * Senders set a Reply-To for ordinary reasons, but it is also how a forged or hijacked invoice gets the answer -
 * with the bank details or the payment confirmation - to someone other than the sender it names.
 *
 * @param replyToAddress where replies would go.
 * @param senderAddress who the message says it is from.
 * @param senderDomain the domain the sender registered, which the reply address is not on.
 */
public data class ReplyToMismatch(
    val replyToAddress: String,
    val senderAddress: String,
    val senderDomain: String,
)

/**
 * Checks where replies to a message would go. Mailing lists are left to the caller: a list sets its own address as
 * Reply-To by design, so a message from one is not checked at all.
 */
public fun interface ReplyToChecker {
    /**
     * @return the first Reply-To address that is neither on the sender's domain, nor the reader's own, nor someone
     *   they have written to or have as a contact; `null` when there is none.
     */
    public fun check(senderAddress: String?, replyToAddresses: List<String>): ReplyToMismatch?
}

/**
 * Tells whether a message is the first the device has from its sender.
 *
 * Calls may read stored mail, so they belong off the main thread.
 */
public fun interface FirstTimeSenderChecker {
    /**
     * @return `true` when the reader has never written to [senderAddress] or has it as a contact, and no mail from
     *   it is stored other than the message being read.
     */
    public fun isFirstMail(senderAddress: String): Boolean
}

/**
 * Counts the mail the device holds from an address, in every account and folder. Bound by the app.
 */
public fun interface StoredMailCounter {
    /**
     * @return how many stored messages are from [senderAddress], counting no further than [atMost].
     */
    public fun countMailFrom(senderAddress: String, atMost: Int): Int
}

/**
 * Every earlier message from a sender passed the sender checks, and the message being read failed them.
 *
 * A known sender's mail failing the checks for the first time is what a forged message from them looks like: the
 * name and address are the ones the reader trusts, but the mail did not come from the servers that sender uses.
 *
 * @param earlierPasses how many earlier messages from the sender were checked and passed.
 * @param passingSince when the oldest of those was sent, in milliseconds since the epoch.
 * @param usualSendingDomains the domains the earlier messages were verified as coming through.
 * @param sendingDomains the domains this message was verified as coming through; empty when none was.
 */
public data class SenderChecksChange(
    val earlierPasses: Int,
    val passingSince: Long,
    val usualSendingDomains: List<String>,
    val sendingDomains: List<String>,
)

/**
 * Compares a message's sender checks with the earlier mail from its sender in the same account. Bound by the app.
 *
 * Calls read stored mail, so they belong off the main thread.
 */
public fun interface SenderChecksHistory {
    /**
     * Stored mail with exactly the same `Authentication-Results` headers is the message itself, or a copy of it in
     * another folder, and is not counted as earlier mail.
     *
     * @param accountId the account the message is in.
     * @param authenticationResults the message's `Authentication-Results` headers, in the order they appear.
     * @return the change, or `null` when the account's server did not find the message failed DMARC, or when the
     *   sender's earlier mail did not pass every time.
     */
    public fun checksChanged(
        accountId: String,
        senderAddress: String,
        authenticationResults: List<String>,
    ): SenderChecksChange?
}

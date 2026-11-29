package net.thunderbird.feature.impersonation

/**
 * An address that looks like a slip of the keyboard.
 *
 * @param address the address as it was entered, in lower case.
 * @param likelyAddress the address that was probably meant.
 */
public data class SuspectRecipient(
    val address: String,
    val likelyAddress: String,
)

/**
 * Checks the addresses a message is about to be sent to.
 *
 * Calls may read who the reader knows, so they belong off the main thread.
 */
public fun interface RecipientChecker {
    /**
     * @return the addresses that are all but the same as one the reader writes to, or as one at a large mail provider,
     *   in the order given. An address the reader has written to before is never among them.
     */
    public fun check(addresses: List<String>): List<SuspectRecipient>
}

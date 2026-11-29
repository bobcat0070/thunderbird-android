package net.thunderbird.feature.impersonation.internal

import kotlin.math.abs
import net.thunderbird.feature.impersonation.KnownSendersSource
import net.thunderbird.feature.impersonation.RecipientChecker
import net.thunderbird.feature.impersonation.SuspectRecipient

/**
 * The shortest names a slip of is looked for. Short ones are one letter apart by accident: `ups` and `usps`, `jan`
 * and `jane`.
 */
private const val MINIMUM_KNOWN_DOMAIN_LABEL_LENGTH = 5
private const val MINIMUM_COMPARED_LOCAL_PART_LENGTH = 6

/**
 * Mail providers so widely used that a near miss is taken for a slip even when the reader writes to nobody there.
 */
private val LARGE_MAIL_PROVIDERS = setOf(
    "comcast.net", "fastmail.com", "gmail.com", "googlemail.com", "hotmail.com", "icloud.com", "outlook.com",
    "proton.me", "protonmail.com", "yahoo.com",
)

/**
 * Real mail domains one letter from a large provider's. Never taken for a slip.
 */
private val REAL_NEAR_MISSES = setOf("email.com", "mail.com", "ymail.com")

/**
 * The endings a slip in the ending is looked for in. Country endings are too close to each other to tell: one letter
 * makes `hotmail.be` of `hotmail.de`, and both exist.
 */
private val COMMON_ENDINGS = setOf("com", "net", "org")

/**
 * Where dots in the part before the `@` mean nothing, so two spellings are one mailbox.
 */
private val DOMAINS_IGNORING_DOTS = setOf("gmail.com", "googlemail.com")

/**
 * Looks for a slip in the addresses a message goes to, among the addresses the reader writes to, has as contacts or
 * sends from, the domains that send them verified mail, and the large mail providers.
 *
 * What the reader knows is read each time: it is asked once per message sent, and someone written to a minute ago
 * should not be asked about again.
 */
internal class KnownSendersRecipientChecker(
    private val knownSendersSource: KnownSendersSource,
) : RecipientChecker {
    override fun check(addresses: List<String>): List<SuspectRecipient> {
        val knownSenders = knownSendersSource.knownSenders()
        val knownAddresses = knownSenders.correspondentAddresses.mapTo(HashSet()) { it.trim().lowercase() }
        val verifiedDomains = knownSenders.verifiedSenderDomains.mapTo(HashSet(), ::registrableDomain)

        return addresses.map { it.trim().lowercase() }
            .distinct()
            .mapNotNull { findSuspectRecipient(it, knownAddresses, verifiedDomains) }
    }
}

/**
 * @param knownAddresses the addresses the reader writes to, has as contacts or sends from, in lower case.
 * @param verifiedDomains the registrable domains that have sent the reader verified mail.
 */
@Suppress("ReturnCount")
internal fun findSuspectRecipient(
    address: String,
    knownAddresses: Set<String>,
    verifiedDomains: Set<String>,
): SuspectRecipient? {
    val domain = addressDomainOf(address) ?: return null
    if (address in knownAddresses) return null

    val localPart = address.substringBeforeLast('@')
    val knownDomains = knownAddresses.mapNotNullTo(HashSet(verifiedDomains)) { known ->
        addressDomainOf(known)?.let(::registrableDomain)
    }

    val likelyDomain = findLikelyDomain(domain, knownDomains)
    if (likelyDomain != null) return SuspectRecipient(address, "$localPart@$likelyDomain")

    val likelyAddress = knownAddresses.filter { known -> isSlipOfLocalPart(localPart, known, domain) }.minOrNull()
    return likelyAddress?.let { SuspectRecipient(address, it) }
}

/**
 * @return the domain [domain] was probably meant to be, with any subdomain it has kept.
 */
@Suppress("ReturnCount")
private fun findLikelyDomain(domain: String, knownDomains: Set<String>): String? {
    val registrable = registrableDomain(domain)
    if (registrable in knownDomains || registrable in LARGE_MAIL_PROVIDERS || registrable in REAL_NEAR_MISSES) {
        return null
    }

    val readable = registrableDomain(unicodeDomain(domain))
    // A domain the reader knows comes before a provider they may never have written to.
    val likely = knownDomains.filter { isSlipOfDomain(readable, it) }.minOrNull()
        ?: LARGE_MAIL_PROVIDERS.firstOrNull { isSlipOfDomain(readable, it) }
        ?: return null

    return domain.removeSuffix(registrable) + likely
}

private fun isSlipOfDomain(domain: String, known: String): Boolean {
    val label = nameLabel(domain)
    val knownLabel = nameLabel(known)
    val ending = suffixOf(domain)
    val knownEnding = suffixOf(known)

    return knownLabel.length >= MINIMUM_KNOWN_DOMAIN_LABEL_LENGTH && when {
        ending == knownEnding -> isOneSlipApart(label, knownLabel) || skeleton(label) == skeleton(knownLabel)

        label == knownLabel ->
            knownEnding in COMMON_ENDINGS && ending !in COMMON_ENDINGS &&
                isOneSlipApart(ending, knownEnding)

        else -> false
    }
}

/**
 * Whether [localPart] is a slip of [known]'s part before the `@`, at the same domain. Names that differ only in their
 * digits, as `team1` and `team2`, are two mailboxes, and a plus address is one by design.
 */
private fun isSlipOfLocalPart(localPart: String, known: String, domain: String): Boolean {
    if (addressDomainOf(known) != domain) return false

    val knownLocalPart = known.substringBeforeLast('@')
    val areLongEnough = minOf(localPart.length, knownLocalPart.length) >= MINIMUM_COMPARED_LOCAL_PART_LENGTH
    val isPlusAddress = '+' in localPart || '+' in knownLocalPart
    val differsInDigits = localPart.filterNot(Char::isDigit) == knownLocalPart.filterNot(Char::isDigit)
    val isSameMailbox = domain in DOMAINS_IGNORING_DOTS &&
        localPart.replace(".", "") == knownLocalPart.replace(".", "")

    return areLongEnough && !isPlusAddress && !differsInDigits && !isSameMailbox &&
        isOneSlipApart(localPart, knownLocalPart)
}

/**
 * Whether one slip of the keyboard turns one text into the other: a letter left out, put in or mistyped, or two
 * neighbours swapped.
 */
internal fun isOneSlipApart(first: String, second: String): Boolean {
    if (first == second || abs(first.length - second.length) > 1) return false

    val start = first.commonPrefixWith(second).length
    val shorter = minOf(first.length, second.length)
    val end = first.commonSuffixWith(second).length.coerceAtMost(shorter - start)
    val firstRest = first.substring(start, first.length - end)
    val secondRest = second.substring(start, second.length - end)
    val isSwap = firstRest.length == 2 && firstRest == secondRest.reversed()

    return maxOf(firstRest.length, secondRest.length) <= 1 || isSwap
}

private fun addressDomainOf(address: String): String? {
    return address.substringAfterLast('@', missingDelimiterValue = "").trimEnd('.').takeIf { '.' in it }
}

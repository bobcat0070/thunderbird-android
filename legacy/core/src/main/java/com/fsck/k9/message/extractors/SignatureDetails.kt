package com.fsck.k9.message.extractors

/**
 * What a sender's signature says about them: a phone number, their job title and their company.
 *
 * Read on the device from the message the reader has open; nothing is looked up anywhere.
 *
 * @param phone the first phone number in the signature, as written there.
 * @param isMobile whether the signature labels [phone] as a mobile number.
 */
data class SignatureDetails(
    val phone: String?,
    val isMobile: Boolean,
    val jobTitle: String?,
    val company: String?,
)

/**
 * How far from the end of the message a signature is looked for, in non-empty lines.
 */
private const val SIGNATURE_SEARCH_LINES = 15

/**
 * The most lines a signature is read for. Anything longer is a disclaimer or the rest of a thread.
 */
private const val MAX_SIGNATURE_LINES = 10

/**
 * Lines longer than this are sentences, not the short entries a signature is made of.
 */
private const val MAX_ENTRY_LENGTH = 60

private const val MAX_ENTRY_WORDS = 7

/**
 * The most text read for a signature. A personal message with one is far shorter; a message whose own text runs on
 * past this is a newsletter, a report or a forwarded document, and is passed over rather than read in full each time
 * it is opened.
 */
private const val MAX_TEXT_LENGTH = 50_000

/**
 * Lines longer than this are not a signature's phone entry, so the phone pattern is never run over a paragraph.
 */
private const val MAX_PHONE_LINE_LENGTH = 120

/**
 * How many words a line naming a person has, from a first and last name to a longer full name.
 */
private const val MIN_NAME_WORDS = 2
private const val MAX_NAME_WORDS = 4

private const val MIN_PHONE_DIGITS = 7
private const val MAX_PHONE_DIGITS = 15

/**
 * The standard signature separator ("-- "), which most mail programs write and some trim to "--".
 */
private val SIGNATURE_SEPARATOR = Regex("""^--\s*$""")

/**
 * Where quoted earlier mail begins: "On ... wrote:", an Outlook "-----Original Message-----" or "From:" block, or a
 * quoted line. A signature below that is someone else's.
 */
private val QUOTE_START = Regex(
    """^(>|On .{4,200} wrote:\s*$|-{2,}\s*Original Message\s*-{2,}|-{5,}|_{5,}|From:\s.+|Sent from .+)""",
    RegexOption.IGNORE_CASE,
)

private val CLOSING = Regex(
    """^(best|kind|warm|warmest|many)?\s*(regards|wishes|thanks|thank you|cheers|sincerely|best|""" +
        """yours( truly| sincerely)?|all the best|talk soon|respectfully)[,.!]*$""",
    RegexOption.IGNORE_CASE,
)

private val PHONE = Regex("""(?<![\w+])\+?\(?\d[\d ().\-/]{5,}\d(?![\w])""")

private val PHONE_LABEL = Regex(
    """^\s*(tel|telephone|phone|ph|mobile|mob|cell|m|t|p|o|office|direct|work|w)\b\.?\s*[:.]?\s*""",
    RegexOption.IGNORE_CASE,
)

private val MOBILE_LABEL = Regex("""^\s*(mobile|mob|cell|m)\b""", RegexOption.IGNORE_CASE)

private val FAX_LABEL = Regex("""^\s*(fax|f)\b\.?\s*[:.]""", RegexOption.IGNORE_CASE)

/**
 * A date or time, which the phone pattern would otherwise take for a number.
 */
private val DATE_LIKE = Regex("""^\d{1,4}[./\-]\d{1,2}[./\-]\d{1,4}$|^\d{1,2}:\d{2}""")

private val COMPANY_SUFFIX = Regex(
    """\b(inc|ltd|llc|llp|gmbh|corp|corporation|co|company|group|plc|ag|bv|nv|sa|sas|srl|pty|limited|""" +
        """partners|associates)\b\.?$""",
    RegexOption.IGNORE_CASE,
)

private val NOT_AN_ENTRY = Regex(
    """(https?://|www\.|@|\bsent from\b|\bget outlook\b|\bconfidential\b|\bunsubscribe\b|\d)""",
    RegexOption.IGNORE_CASE,
)

/**
 * Reads the sender's details from the signature at the end of [text], the message's own part only: whatever is quoted
 * below it is someone else's.
 *
 * The signature is what follows a "-- " line, or else what follows a closing such as "Best regards" or the sender's
 * name near the end. Its first line naming the sender is followed by their title and then their company; a line
 * ending in a company form such as "Ltd" or "GmbH" counts as the company wherever it is. A phone number is the first
 * one in the signature, labelled or not, other than a fax.
 *
 * @param senderName the name the message shows for the sender, which the signature usually starts with.
 * @return the details, or `null` when no signature was found or it gives neither a phone number nor a title and
 *   company - a title on its own is not worth a contact.
 */
fun findSignatureDetails(text: String, senderName: String?): SignatureDetails? {
    val signature = ownText(text)?.let { lines -> signatureLines(lines, senderName) } ?: return null

    val phoneLine = signature.firstOrNull { line -> !FAX_LABEL.containsMatchIn(line) && phoneIn(line) != null }
    val phone = phoneLine?.let(::phoneIn)
    val isMobile = phoneLine != null && MOBILE_LABEL.containsMatchIn(phoneLine)

    val entries = signature.filter(::isEntry)
    val name = senderName?.trim()?.takeIf { it.isNotEmpty() }
    val nameIndex = entries.indexOfFirst { name != null && it.equals(name, ignoreCase = true) }
        .takeIf { it >= 0 }
        ?: if (entries.firstOrNull()?.let(::looksLikeName) == true) 0 else -1

    val company = entries.firstOrNull { COMPANY_SUFFIX.containsMatchIn(it) }
        ?: entries.getOrNull(nameIndex + 2)?.takeIf { nameIndex >= 0 }
    val jobTitle = entries.getOrNull(nameIndex + 1)?.takeIf { nameIndex >= 0 && it != company }

    return if (phone == null && (jobTitle == null || company == null)) {
        null
    } else {
        SignatureDetails(phone = phone, isMobile = isMobile, jobTitle = jobTitle, company = company)
    }
}

/**
 * The message's own lines, without blank ones and without anything quoted from earlier mail.
 *
 * @return the lines, or `null` when the message's own text is longer than [MAX_TEXT_LENGTH].
 */
private fun ownText(text: String): List<String>? {
    val lines = text.take(MAX_TEXT_LENGTH + 1).lineSequence()
        .takeWhile { !QUOTE_START.containsMatchIn(it.trimStart()) }
        .toList()
    val isCut = text.length > MAX_TEXT_LENGTH && lines.sumOf { it.length + 1 } > MAX_TEXT_LENGTH

    return if (isCut) null else lines.filter { it.isNotBlank() }.map { it.trim() }
}

private fun signatureLines(lines: List<String>, senderName: String?): List<String>? {
    val separator = lines.indexOfLast { SIGNATURE_SEPARATOR.matches(it) }
    val tail = lines.takeLast(SIGNATURE_SEARCH_LINES)
    val closing = tail.indexOfLast { CLOSING.matches(it) }
    val name = senderName?.trim()?.takeIf { it.isNotEmpty() }
    val nameLine = if (name == null) -1 else tail.indexOfLast { it.equals(name, ignoreCase = true) }

    val signature = when {
        separator >= 0 -> lines.drop(separator + 1)
        closing >= 0 -> tail.drop(closing + 1)
        nameLine >= 0 -> tail.drop(nameLine)
        else -> emptyList()
    }
    return signature.take(MAX_SIGNATURE_LINES).takeIf { it.isNotEmpty() }
}

/**
 * The phone number in [line], as written, when the line is a phone entry: a labelled number, or a line that holds
 * nothing else.
 */
private fun phoneIn(line: String): String? {
    val label = PHONE_LABEL.find(line)
    val rest = if (label != null) line.substring(label.range.last + 1) else line
    val number = rest.takeIf { line.length <= MAX_PHONE_LINE_LENGTH }
        ?.let { PHONE.find(it)?.value?.trim() }
        ?: return null

    val isPhoneNumber = number.count { it.isDigit() } in MIN_PHONE_DIGITS..MAX_PHONE_DIGITS &&
        !DATE_LIKE.containsMatchIn(number)
    // An unlabelled number must stand on its own line; otherwise it is a postcode, an order number or a date.
    val isEntry = label != null || rest.trim() == number

    return number.takeIf { isPhoneNumber && isEntry }
}

/**
 * Whether a line is the kind of short entry a title or company is: a few words, no number, link or address.
 */
private fun isEntry(line: String): Boolean {
    return line.length <= MAX_ENTRY_LENGTH &&
        line.split(' ').size <= MAX_ENTRY_WORDS &&
        !NOT_AN_ENTRY.containsMatchIn(line) &&
        !CLOSING.matches(line)
}

private fun looksLikeName(line: String): Boolean {
    val words = line.split(' ')
    return words.size in MIN_NAME_WORDS..MAX_NAME_WORDS &&
        words.all { word -> word.firstOrNull()?.isUpperCase() == true }
}

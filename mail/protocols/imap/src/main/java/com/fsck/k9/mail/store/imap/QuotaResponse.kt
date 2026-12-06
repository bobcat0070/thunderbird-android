package com.fsck.k9.mail.store.imap

/**
 * The resource of a QUOTA response that measures storage. Others, such as MESSAGE, count something else.
 */
private const val STORAGE_RESOURCE = "STORAGE"

/**
 * Where a QUOTA response holds its list of resources: after the response name and the quota root.
 */
private const val RESOURCES_INDEX = 2

/**
 * Each resource in the list is a name, its usage and its limit.
 */
private const val RESOURCE_ENTRY_SIZE = 3

/**
 * The most kibibytes a quota is taken to name. The numbers come from the server; anything larger would overflow once
 * counted in bytes, and no mailbox is that large.
 */
private const val MAX_KIBIBYTES = Long.MAX_VALUE / 1024

/**
 * Reads the STORAGE resource from the untagged `QUOTA` responses to a `GETQUOTAROOT` command, which look like
 * `* QUOTA "" (STORAGE 10 512)`: the quota root, then the usage and limit of each resource.
 *
 * @return the first storage quota with a limit, or `null` when the server reported none.
 */
internal fun parseStorageQuota(responses: List<ImapResponse>): ImapStorageQuota? {
    return responses.firstNotNullOfOrNull { response ->
        response.takeIf { it.isQuotaResponse() && it.isList(RESOURCES_INDEX) }
            ?.getList(RESOURCES_INDEX)
            ?.storageQuota()
    }
}

private fun ImapResponse.isQuotaResponse(): Boolean {
    return !isTagged && size > RESOURCES_INDEX && ImapResponseParser.equalsIgnoreCase(this[0], Responses.QUOTA)
}

private fun ImapList.storageQuota(): ImapStorageQuota? {
    val start = indices.firstOrNull { index ->
        index % RESOURCE_ENTRY_SIZE == 0 && isString(index) &&
            getString(index).equals(STORAGE_RESOURCE, ignoreCase = true)
    } ?: return null

    return try {
        ImapStorageQuota(usedKibibytes = getLong(start + 1), limitKibibytes = getLong(start + 2))
            .takeIf { it.limitKibibytes in 1..MAX_KIBIBYTES && it.usedKibibytes in 0..MAX_KIBIBYTES }
    } catch (_: NumberFormatException) {
        null
    } catch (_: IndexOutOfBoundsException) {
        null
    }
}

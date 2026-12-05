package net.thunderbird.backend.graph

import com.fsck.k9.backend.api.Backend
import com.fsck.k9.backend.api.BackendPusher
import com.fsck.k9.backend.api.BackendPusherCallback
import com.fsck.k9.backend.api.BackendStorage
import com.fsck.k9.backend.api.DirectoryContact
import com.fsck.k9.backend.api.DirectorySearcher
import com.fsck.k9.backend.api.SyncConfig
import com.fsck.k9.backend.api.SyncListener
import com.fsck.k9.mail.BodyFactory
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Part
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.runBlocking
import kotlinx.coroutines.withContext
import net.thunderbird.backend.graph.api.GraphApiClient
import net.thunderbird.backend.graph.command.CommandDelete
import net.thunderbird.backend.graph.command.CommandDownloadMessage
import net.thunderbird.backend.graph.command.CommandMoveOrCopy
import net.thunderbird.backend.graph.command.CommandRefreshFolderList
import net.thunderbird.backend.graph.command.CommandReportJunk
import net.thunderbird.backend.graph.command.CommandSearch
import net.thunderbird.backend.graph.command.CommandSendMessage
import net.thunderbird.backend.graph.command.CommandSetFlag
import net.thunderbird.backend.graph.command.FOLDER_EXTRA_ID_FORMAT
import net.thunderbird.backend.graph.command.GraphContactStore
import net.thunderbird.backend.graph.command.GraphContactSync
import net.thunderbird.backend.graph.command.GraphContactUpdate
import net.thunderbird.backend.graph.command.GraphSync
import net.thunderbird.backend.graph.command.ID_FORMAT_IMMUTABLE
import net.thunderbird.backend.graph.command.reportActionForMove
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.mail.folder.api.FolderPathDelimiter

/**
 * Backend for Microsoft 365 and Outlook.com mailboxes that talks to the Microsoft Graph mail API.
 *
 * Graph replaces both halves of a traditional account: message retrieval that would otherwise use IMAP and submission
 * that would otherwise use SMTP. This matters for Microsoft 365 tenants, where IMAP and SMTP AUTH are frequently
 * disabled by policy, leaving Graph as the only available protocol.
 *
 * Messages are identified by their immutable Graph id, which stays with a message when it moves between folders.
 * The move and copy operations still report ids back to the caller: a copy is a new message with an id of its own.
 */
// The Backend contract alone is more methods than the rule allows; splitting them up would move them away
// from the interface they implement rather than make anything simpler.
@Suppress("TooManyFunctions")
class GraphBackend internal constructor(
    private val backendStorage: BackendStorage,
    private val client: GraphApiClient,
    private val logger: Logger,
    private val pushSupport: GraphPushSupport?,
    contactStore: GraphContactStore? = null,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
) : Backend, DirectorySearcher {
    private val commandRefreshFolderList = CommandRefreshFolderList(backendStorage, client)
    private val commandSync = GraphSync(backendStorage, client, logger)
    private val commandDownloadMessage = CommandDownloadMessage(backendStorage, client)
    private val commandSetFlag = CommandSetFlag(client)
    private val commandMoveOrCopy = CommandMoveOrCopy(client)
    private val commandReportJunk = CommandReportJunk(client, logger)
    private val commandDelete = CommandDelete(client)
    private val commandSendMessage = CommandSendMessage(client)
    private val commandSearch = CommandSearch(client)
    private val commandContactSync = GraphContactSync(client, contactStore, logger)

    override val supportsFlags = true

    /** Graph has no expunge step; a delete already removes the message from its folder. */
    override val supportsExpunge = false
    override val supportsMove = true
    override val supportsCopy = true
    override val supportsUpload = true
    override val supportsTrashFolder = true
    override val supportsSearchByDate = true

    /** Graph exposes no subscription concept for mail folders. */
    override val supportsFolderSubscriptions = false

    /**
     * Graph delivers change notifications through webhooks to a publicly reachable URL, which an app on a device
     * cannot provide. Timely delivery is instead achieved by polling frequently from the push foreground service,
     * which is only possible when the app supplied the means to schedule those polls.
     */
    override val isPushCapable = pushSupport != null

    /** `sendMail` always files the message in Sent Items; an upload of the app's own would be a second copy. */
    override val savesSentMessages = true

    /** Outlook categories are a property of the message, read with it and written back with a patch. */
    override val supportsServerCategories = true

    override fun refreshFolderList(): FolderPathDelimiter {
        // Contacts ride along with the folder refresh: it is already the point where the app has decided to talk
        // to the server, and the store decides whether enough time has passed to ask again.
        commandContactSync.syncIfDue()

        return commandRefreshFolderList.refreshFolderList()
    }

    /**
     * Searches the organisation's directory for people matching [query].
     *
     * Reached through the backend that owns the account's connection, so the search uses that account's own token.
     */
    override fun searchDirectory(query: String): List<DirectoryContact> {
        return commandContactSync.searchDirectory(query).map { person ->
            DirectoryContact(displayName = person.displayName, addresses = person.addresses)
        }
    }

    override fun sync(folderServerId: String, syncConfig: SyncConfig, listener: SyncListener) =
        runBlocking(ioDispatcher) {
            commandSync.sync(folderServerId, syncConfig, listener)
        }

    override fun downloadMessage(syncConfig: SyncConfig, folderServerId: String, messageServerId: String) =
        runBlocking(ioDispatcher) {
            commandDownloadMessage.downloadCompleteMessage(folderServerId, messageServerId)
        }

    override fun downloadMessageStructure(folderServerId: String, messageServerId: String) = runBlocking(ioDispatcher) {
        commandDownloadMessage.downloadMessageStructure(folderServerId, messageServerId)
    }

    override suspend fun downloadCompleteMessage(folderServerId: String, messageServerId: String) =
        withContext(ioDispatcher) {
            commandDownloadMessage.downloadCompleteMessage(folderServerId, messageServerId)
        }

    override fun setFlag(folderServerId: String, messageServerIds: List<String>, flag: Flag, newState: Boolean) {
        commandSetFlag.setFlag(messageServerIds, flag, newState)
    }

    override fun setServerCategories(
        folderServerId: String,
        messageServerIds: List<String>,
        categories: List<String>,
    ) {
        commandSetFlag.setCategories(messageServerIds, categories)
    }

    override fun markAllAsRead(folderServerId: String) {
        commandSetFlag.markAllAsRead(folderServerId)
    }

    override fun expunge(folderServerId: String) {
        throw UnsupportedOperationException("Microsoft Graph does not support expunge")
    }

    override fun deleteMessages(folderServerId: String, messageServerIds: List<String>) {
        commandDelete.deleteMessages(messageServerIds)
    }

    override fun deleteAllMessages(folderServerId: String) {
        commandDelete.deleteAllMessages(folderServerId)
    }

    override fun moveMessages(
        sourceFolderServerId: String,
        targetFolderServerId: String,
        messageServerIds: List<String>,
    ): Map<String, String> {
        reportJunkForMove(sourceFolderServerId, targetFolderServerId, messageServerIds)
        return commandMoveOrCopy.moveMessages(targetFolderServerId, messageServerIds)
            .also { recheckIdsAfterRelocation(sourceFolderServerId, targetFolderServerId) }
    }

    override fun moveMessagesAndMarkAsRead(
        sourceFolderServerId: String,
        targetFolderServerId: String,
        messageServerIds: List<String>,
    ): Map<String, String> {
        reportJunkForMove(sourceFolderServerId, targetFolderServerId, messageServerIds)
        return commandMoveOrCopy.moveMessagesAndMarkAsRead(targetFolderServerId, messageServerIds)
            .also { recheckIdsAfterRelocation(sourceFolderServerId, targetFolderServerId) }
    }

    override fun copyMessages(
        sourceFolderServerId: String,
        targetFolderServerId: String,
        messageServerIds: List<String>,
    ): Map<String, String> = commandMoveOrCopy.copyMessages(targetFolderServerId, messageServerIds)
        .also { recheckIdsAfterRelocation(sourceFolderServerId, targetFolderServerId) }

    /**
     * Tells Microsoft's junk filter what a move into or out of Junk Email means, before the messages leave the folder
     * they were reported from. A copy reports nothing: the message is still where it was.
     */
    private fun reportJunkForMove(
        sourceFolderServerId: String,
        targetFolderServerId: String,
        messageServerIds: List<String>,
    ) {
        val action = backendStorage.reportActionForMove(sourceFolderServerId, targetFolderServerId) ?: return
        commandReportJunk.report(action, messageServerIds)
    }

    /**
     * Has the ids of the destination folder converted again before its next sync, when the messages came out of
     * a folder whose own ids have not been converted yet.
     *
     * Graph answers about a message with the kind of id it was asked with. A message moved or copied by its old
     * id may therefore arrive in the destination under an id of the old kind, where the next sync would report it
     * under its immutable id and store it twice.
     */
    private fun recheckIdsAfterRelocation(sourceFolderServerId: String, targetFolderServerId: String) {
        if (!backendStorage.hasImmutableIds(sourceFolderServerId)) {
            backendStorage.getFolder(targetFolderServerId).setFolderExtraString(FOLDER_EXTRA_ID_FORMAT, null)
        }
    }

    private fun BackendStorage.hasImmutableIds(folderServerId: String): Boolean {
        return getFolder(folderServerId).getFolderExtraString(FOLDER_EXTRA_ID_FORMAT) == ID_FORMAT_IMMUTABLE
    }

    override fun search(
        folderServerId: String,
        query: String?,
        requiredFlags: Set<Flag>?,
        forbiddenFlags: Set<Flag>?,
        performFullTextSearch: Boolean,
    ): List<String> = commandSearch.search(folderServerId, query, requiredFlags, forbiddenFlags)

    override fun searchAllFolders(
        query: String?,
        requiredFlags: Set<Flag>?,
        forbiddenFlags: Set<Flag>?,
        performFullTextSearch: Boolean,
    ): Map<String, List<String>>? = commandSearch.searchAllFolders(query, requiredFlags, forbiddenFlags)

    override fun searchAllFoldersFromSender(address: String): Map<String, List<String>>? =
        commandSearch.searchAllFoldersFromSender(address)

    /**
     * Fetching an individual part is not supported: Graph serves message content as a whole MIME document, so the
     * complete message is downloaded instead.
     */
    override fun fetchPart(folderServerId: String, messageServerId: String, part: Part, bodyFactory: BodyFactory) {
        throw UnsupportedOperationException("Microsoft Graph does not support fetching individual message parts")
    }

    override fun findByMessageId(folderServerId: String, messageId: String): String? {
        return commandSearch.findByMessageId(folderServerId, messageId)
    }

    override fun uploadMessage(folderServerId: String, message: Message): String? {
        return commandSendMessage.uploadMessage(folderServerId, message)
    }

    override fun sendMessage(message: Message) {
        commandSendMessage.sendMessage(message)
    }

    override fun createPusher(callback: BackendPusherCallback): BackendPusher {
        val pushSupport = pushSupport ?: throw UnsupportedOperationException("Microsoft Graph push is not configured")

        return GraphBackendPusher(
            client = client,
            callback = callback,
            powerManager = pushSupport.powerManager,
            scheduler = pushSupport.scheduler,
            accountName = pushSupport.accountName,
            logger = logger,
            pollIntervalSecondsProvider = pushSupport.pollIntervalSecondsProvider,
        )
    }
}

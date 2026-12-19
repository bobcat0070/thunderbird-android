package com.fsck.k9.mailstore.folder

import android.os.OperationCanceledException
import app.k9mail.legacy.mailstore.MoreMessages
import com.fsck.k9.mail.FolderType
import com.fsck.k9.mailstore.LocalStore
import com.fsck.k9.mailstore.LocalStoreProvider
import com.fsck.k9.mailstore.toDatabaseFolderType
import kotlin.coroutines.resume
import kotlin.coroutines.resumeWithException
import java.util.Collections
import java.util.concurrent.ConcurrentHashMap
import kotlinx.coroutines.CoroutineDispatcher
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch
import kotlinx.coroutines.suspendCancellableCoroutine
import kotlinx.coroutines.withContext
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.common.cache.TimeLimitedCache
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.core.outcome.Outcome
import net.thunderbird.components.core.outcome.handleAsync
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.folder.api.OutboxFolderManager

private const val TAG = "DefaultOutboxFolderManager"
private const val OUTBOX_FOLDER_NAME = "Outbox"
private const val VISIBLE_LIMIT = 100

class DefaultOutboxFolderManager(
    private val logger: Logger,
    private val localStoreProvider: LocalStoreProvider,
    private val outboxFolderIdCache: TimeLimitedCache<AccountId, FolderId>,
    private val ioDispatcher: CoroutineDispatcher = Dispatchers.IO,
    private val coroutineScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO),
) : OutboxFolderManager {

    /**
     * Accounts whose id is currently being resolved, so a screen asking repeatedly starts one lookup.
     */
    private val resolving = Collections.newSetFromMap(ConcurrentHashMap<AccountId, Boolean>())

    /**
     * Answers from the cache without ever blocking: from the main thread's point of view it does no more than read
     * a map.
     *
     * The message list asks "is this the outbox?" on every update - it decides whether pull-to-refresh is offered -
     * and a blocking lookup there meant a database query and a burst of logging on the main thread on every cache
     * miss. On a large folder that was enough to hang the app outright.
     *
     * A miss returns `null` and starts a lookup in the background, so the answer is right by the next update.
     *
     * The lookup is only warming a cache, so whatever it throws is logged and dropped: an exception escaping a
     * background scope takes the app down, and an account removed mid-lookup is enough to throw one.
     */
    @Suppress("TooGenericExceptionCaught")
    override fun peekOutboxFolderId(accountId: AccountId): FolderId? {
        outboxFolderIdCache[accountId]?.let { return it.value }

        if (resolving.add(accountId)) {
            coroutineScope.launch {
                try {
                    getOutboxFolderId(accountId)
                } catch (e: Exception) {
                    logger.warn(TAG, e) { "Could not resolve the Outbox folder in the background." }
                } finally {
                    resolving.remove(accountId)
                }
            }
        }

        return null
    }

    override suspend fun getOutboxFolderId(accountId: AccountId): FolderId {
        // Deliberately unlogged: this is a hot path, and the logging was itself a large part of what made the
        // blocking lookup hang the app.
        outboxFolderIdCache[accountId]?.let { entry -> return entry.value }

        logger.verbose(TAG) { "getOutboxFolderId() called with: uuid = $accountId" }

        return withContext(ioDispatcher) {
            val localStore = createLocalStore(accountId)

            var outboxId: FolderId? = try {
                suspendCancellableCoroutine { continuation ->
                    localStore.database.execute(false) { db ->
                        db.rawQuery(
                            "SELECT id FROM folders WHERE type = ?",
                            arrayOf(FolderType.OUTBOX.toDatabaseFolderType()),
                        ).use { cursor ->
                            var id = -1L
                            if (cursor.moveToFirst()) {
                                id = cursor.getLong(0)
                                logger.debug(TAG) { "getOutboxFolderId: Found Outbox folder with id = $id." }
                            }

                            if (id != -1L) {
                                val folderId = LegacyFolderIdFactory.of(accountId.value, id)
                                outboxFolderIdCache.set(key = accountId, value = folderId)
                                continuation.resume(folderId)
                            } else {
                                continuation.resumeWithException(MessagingException("Outbox folder not found"))
                            }
                        }
                    }
                }
            } catch (e: MessagingException) {
                logger.warn(TAG, e) { "getOutboxFolderId: Couldn't find Outbox folder." }
                null
            }

            if (outboxId == null) {
                logger.debug(TAG) { "Creating Outbox folder." }
                createOutboxFolder(accountId).handleAsync(
                    onSuccess = {
                        logger.debug(TAG) { "Created Outbox folder with id = $it." }
                        outboxFolderIdCache.set(key = accountId, value = it)
                        outboxId = it
                    },
                    onFailure = { exception ->
                        // Nothing is cached, so the next call tries to create the folder again.
                        logger.error(TAG, exception) { "Failed to create Outbox folder." }
                        throw exception
                    },
                )
            }

            checkNotNull(outboxId) { "Outbox folder not found" }
        }
    }

    override suspend fun createOutboxFolder(accountId: AccountId): Outcome<FolderId, Exception> =
        withContext(ioDispatcher) {
            logger.verbose(TAG) { "createOutboxFolder() called with: id = $accountId" }
            val localStore = createLocalStore(accountId)
            try {
                val newId = localStore.createLocalFolder(
                    OUTBOX_FOLDER_NAME,
                    FolderType.OUTBOX,
                    VISIBLE_LIMIT,
                    MoreMessages.UNKNOWN,
                )
                Outcome.Success(newId)
            } catch (e: MessagingException) {
                Outcome.Failure(e)
            }
        }

    override suspend fun hasPendingMessages(accountId: AccountId): Boolean = withContext(ioDispatcher) {
        logger.verbose(TAG) { "hasPendingMessages() called with: id = $accountId" }
        var hasPendingMessages = false
        val localStore = createLocalStore(accountId)
        try {
            localStore.database.execute(false) { db ->
                val query = """
                        |SELECT COUNT(1) FROM messages
                        |WHERE
                        |    empty = 0
                        |    AND deleted = 0
                        |    AND folder_id = (
                        |        SELECT id FROM folders WHERE
                        |            folders.type = ?
                        |            AND folders.local_only = 1
                        |    )
                """.trimMargin()
                db.rawQuery(
                    query,
                    arrayOf(FolderType.OUTBOX.toDatabaseFolderType()),
                ).use { cursor ->
                    if (cursor.moveToFirst()) {
                        hasPendingMessages = cursor.getInt(0) > 0
                    }
                }
            }
        } catch (e: MessagingException) {
            logger.warn(TAG, e) { "hasPendingMessages: Couldn't check for pending messages." }
        } catch (e: OperationCanceledException) {
            logger.warn(TAG, e) { "hasPendingMessages: Couldn't check for pending messages." }
        }

        hasPendingMessages
    }

    private fun createLocalStore(accountId: AccountId): LocalStore {
        return localStoreProvider.getInstance(accountId)
    }
}

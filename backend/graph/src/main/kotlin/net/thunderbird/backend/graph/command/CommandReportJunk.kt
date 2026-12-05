package net.thunderbird.backend.graph.command

import com.fsck.k9.backend.api.BackendStorage
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.put
import net.thunderbird.backend.graph.api.GraphApiClient
import net.thunderbird.backend.graph.api.batchExecute
import net.thunderbird.backend.graph.api.graphBatchItem
import net.thunderbird.backend.graph.api.pathSegment
import net.thunderbird.components.core.logging.Logger

private const val TAG = "CommandReportJunk"

/**
 * The account's Junk Email folder id, kept by the folder list refresh so a move can be told apart from a spam report.
 */
internal const val EXTRA_JUNK_FOLDER_ID = "graph_junk_folder_id"

/**
 * The account's Deleted Items folder id. Deleting mail out of Junk Email says nothing about whether it was junk.
 */
internal const val EXTRA_DELETED_ITEMS_FOLDER_ID = "graph_deleted_items_folder_id"

/**
 * What moving a message tells Microsoft's junk filter, in the words of Graph's `reportMessage`.
 */
internal enum class GraphReportAction(val value: String) {
    JUNK("junk"),
    NOT_JUNK("notJunk"),
}

/**
 * The report a move amounts to: into Junk Email is junk, out of it to anywhere but Deleted Items is not junk, and any
 * other move is no report. Nothing is reported before the folder list has said which folder is Junk Email.
 */
internal fun BackendStorage.reportActionForMove(
    sourceFolderServerId: String,
    targetFolderServerId: String,
): GraphReportAction? {
    val junkFolderId = getExtraString(EXTRA_JUNK_FOLDER_ID)
    val deletedItemsFolderId = getExtraString(EXTRA_DELETED_ITEMS_FOLDER_ID)

    return when {
        junkFolderId == null || sourceFolderServerId == targetFolderServerId -> null

        targetFolderServerId == junkFolderId -> GraphReportAction.JUNK

        sourceFolderServerId == junkFolderId && targetFolderServerId != deletedItemsFolderId ->
            GraphReportAction.NOT_JUNK

        else -> null
    }
}

/**
 * Reports messages as junk or not junk to Microsoft, as Outlook's **Report** button does, so the account's junk filter
 * learns from what the user marks as spam or rescues from it. Moving a message alone teaches Microsoft nothing.
 *
 * Graph's `reportMessage` is asked not to move the messages: the app moves them itself, to the folder the user chose,
 * and keeps track of their ids as it does for any move. Where the report goes after that - Microsoft, or the reporting
 * mailbox of a work account's organization - is up to the organization's settings, as it is for Outlook.
 *
 * A report that fails is logged and otherwise passed over, so the move the user asked for still happens.
 */
internal class CommandReportJunk(
    private val client: GraphApiClient,
    private val logger: Logger,
) {
    @Suppress("TooGenericExceptionCaught")
    fun report(action: GraphReportAction, messageServerIds: List<String>) {
        val body = buildJsonObject {
            put("ReportAction", action.value)
            put("IsMessageMoveRequested", false)
        }

        try {
            val responses = client.batchExecute(
                messageServerIds.mapIndexed { index, messageServerId ->
                    graphBatchItem(index, "POST", "/me/messages/${pathSegment(messageServerId)}/reportMessage", body)
                },
            )
            val failures = responses.values.filter { !it.isSuccess }
            logger.debug(TAG) {
                "Reported ${messageServerIds.size - failures.size} message(s) as ${action.value}"
            }
            if (failures.isNotEmpty()) {
                logger.warn(TAG) {
                    "Microsoft Graph refused ${failures.size} of ${messageServerIds.size} ${action.value} report(s) " +
                        "(HTTP ${failures.first().status})"
                }
            }
        } catch (e: Exception) {
            logger.warn(TAG, throwable = e) {
                "Could not report ${messageServerIds.size} message(s) as ${action.value}"
            }
        }
    }
}

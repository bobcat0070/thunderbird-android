package app.k9mail.feature.widget.message.list

import app.k9mail.legacy.mailstore.MessageListChangedListener
import app.k9mail.legacy.mailstore.MessageListRepository
import app.k9mail.legacy.mailstore.MessageMapper
import net.thunderbird.feature.account.AccountId

/**
 * Hands out [messages] as they are, without running them through the caller's mapper.
 */
internal class FakeMessageListRepository : MessageListRepository {
    private val listeners = mutableListOf<MessageListChangedListener>()

    var messages = emptyList<MessageListItem>()
    var failure: RuntimeException? = null

    override fun addListener(listener: MessageListChangedListener) {
        listeners.add(listener)
    }

    override fun addListener(accountId: AccountId, listener: MessageListChangedListener) = error("not used")

    override fun removeListener(listener: MessageListChangedListener) {
        listeners.remove(listener)
    }

    override fun notifyMessageListChanged(accountId: AccountId) {
        listeners.forEach { it.onMessageListChanged() }
    }

    override fun <T> getMessages(
        accountId: AccountId,
        selection: String,
        selectionArgs: Array<String>,
        sortOrder: String,
        messageMapper: MessageMapper<T>,
        limit: Int?,
    ): List<T> = readMessages()

    override fun <T> getThreadedMessages(
        accountId: AccountId,
        selection: String,
        selectionArgs: Array<String>,
        sortOrder: String,
        messageMapper: MessageMapper<T>,
        limit: Int?,
    ): List<T> = readMessages()

    override fun <T> getThread(
        accountId: AccountId,
        threadId: Long,
        sortOrder: String,
        messageMapper: MessageMapper<T>,
    ): List<T> = error("not used")

    @Suppress("UNCHECKED_CAST")
    private fun <T> readMessages(): List<T> {
        failure?.let { throw it }

        return messages as List<T>
    }
}

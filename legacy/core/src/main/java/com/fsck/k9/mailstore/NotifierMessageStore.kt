package com.fsck.k9.mailstore

import net.thunderbird.feature.mail.folder.FolderId
import app.k9mail.legacy.mailstore.MessageStore
import app.k9mail.legacy.mailstore.MoreMessages
import app.k9mail.legacy.mailstore.SaveMessageData
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.feature.mail.message.classification.api.MessageClass
import net.thunderbird.feature.mail.message.classification.api.MessageClassification
import net.thunderbird.feature.mail.message.classification.api.RuleScope
import net.thunderbird.feature.mail.message.MessageId

/**
 * [MessageStore] wrapper that triggers notifications on certain changes to the message store.
 */
@Suppress("TooManyFunctions")
class NotifierMessageStore(
    private val messageStore: MessageStore,
    private val localStore: LocalStore,
) : MessageStore by messageStore {

    override fun saveRemoteMessage(folderId: FolderId, messageServerId: String, messageData: SaveMessageData) {
        messageStore.saveRemoteMessage(folderId, messageServerId, messageData)
        notifyChange()
    }

    override fun saveLocalMessage(
        folderId: FolderId,
        messageData: SaveMessageData,
        existingMessageId: MessageId?,
    ): MessageId {
        return messageStore.saveLocalMessage(folderId, messageData, existingMessageId).also {
            notifyChange()
        }
    }

    override fun copyMessage(messageId: MessageId, destinationFolderId: FolderId): MessageId {
        return messageStore.copyMessage(messageId, destinationFolderId).also {
            notifyChange()
        }
    }

    override fun moveMessage(messageId: MessageId, destinationFolderId: FolderId): MessageId {
        return messageStore.moveMessage(messageId, destinationFolderId).also {
            notifyChange()
        }
    }

    override fun setFlag(messageIds: Collection<MessageId>, flag: Flag, set: Boolean) {
        messageStore.setFlag(messageIds, flag, set)
        notifyChange()
    }

    override fun setMessageFlag(folderId: FolderId, messageServerId: String, flag: Flag, set: Boolean) {
        messageStore.setMessageFlag(folderId, messageServerId, flag, set)
        notifyChange()
    }

    override fun changeMessageServerId(folderId: FolderId, messageServerId: String, newMessageServerId: String) {
        messageStore.changeMessageServerId(folderId, messageServerId, newMessageServerId)
        notifyChange()
    }

    override fun setMessageServerCategories(folderId: FolderId, messageServerId: String, categories: List<String>) {
        messageStore.setMessageServerCategories(folderId, messageServerId, categories)
        notifyChange()
    }

    override fun setServerCategories(messageIds: Collection<MessageId>, categories: List<String>) {
        messageStore.setServerCategories(messageIds, categories)
        notifyChange()
    }

    override fun setNewMessageState(folderId: FolderId, messageServerId: String, newMessage: Boolean) {
        messageStore.setNewMessageState(folderId, messageServerId, newMessage)
        notifyChange()
    }

    override fun clearNewMessageState() {
        messageStore.clearNewMessageState()
        notifyChange()
    }

    override fun destroyMessages(folderId: FolderId, messageServerIds: Collection<String>) {
        messageStore.destroyMessages(folderId, messageServerIds)
        notifyChange()
    }

    override fun setMoreMessages(folderId: FolderId, moreMessages: MoreMessages) {
        messageStore.setMoreMessages(folderId, moreMessages)
        notifyChange()
    }

    override fun setClassificationForSender(
        scope: RuleScope,
        pattern: String,
        messageClass: MessageClass,
        signal: String,
        classifierVersion: Int,
    ): Int {
        return messageStore.setClassificationForSender(scope, pattern, messageClass, signal, classifierVersion)
            .also { updated -> if (updated > 0) notifyChange() }
    }

    override fun setClassifications(classifications: Map<Long, MessageClassification>, classifierVersion: Int): Int {
        return messageStore.setClassifications(classifications, classifierVersion)
            .also { updated -> if (updated > 0) notifyChange() }
    }

    private fun notifyChange() {
        localStore.notifyChange()
    }
}

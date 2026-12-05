package com.fsck.k9.ui.messagelist

import android.annotation.SuppressLint
import android.content.res.Resources
import android.content.res.Resources.Theme
import android.view.LayoutInflater
import android.view.View
import android.view.View.OnClickListener
import android.view.View.OnLongClickListener
import android.view.ViewGroup
import androidx.compose.ui.platform.ComposeView
import androidx.recyclerview.widget.DiffUtil
import androidx.recyclerview.widget.RecyclerView
import app.k9mail.legacy.message.controller.MessageReference
import com.fsck.k9.contacts.ContactPictureLoader
import com.fsck.k9.mail.Address
import com.fsck.k9.ui.messagelist.item.BannerInlineListInAppNotificationViewHolder
import com.fsck.k9.ui.messagelist.item.BundleViewHolder
import com.fsck.k9.ui.messagelist.item.DayHeaderViewHolder
import com.fsck.k9.ui.messagelist.item.GroupingToggleViewHolder
import com.fsck.k9.ui.messagelist.item.SearchFiltersViewHolder
import com.fsck.k9.ui.messagelist.item.ComposableMessageViewHolder
import com.fsck.k9.ui.messagelist.item.FooterViewHolder
import com.fsck.k9.ui.messagelist.item.MessageListViewHolder
import com.fsck.k9.ui.messagelist.item.MessageViewHolder
import com.fsck.k9.ui.messagelist.item.MessageViewHolderColors
import net.thunderbird.core.android.common.contact.ContactRepository
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.core.featureflag.keys.GeneratedFeatureFlagKey
import net.thunderbird.core.ui.theme.api.FeatureThemeProvider
import net.thunderbird.feature.account.avatar.AvatarMonogramCreator
import net.thunderbird.feature.mail.message.classification.api.MessageClass
import net.thunderbird.feature.notification.api.content.InAppNotification
import net.thunderbird.feature.notification.api.ui.action.NotificationAction

private const val FOOTER_ID = 1L
private const val GROUPING_TOGGLE_ID = -2L
private const val SEARCH_FILTERS_ID = -3L

/**
 * Day header ids start well clear of the handful of fixed rows.
 */
private const val DAY_HEADER_ID_BASE = 1000L

/**
 * Category row ids sit between the fixed rows and the day headers.
 */
private const val BUNDLE_ID_BASE = 10L
private const val IN_APP_NOTIFICATION_BANNER_INLINE_LIST_ID = -1L

private const val TYPE_MESSAGE = 0
private const val TYPE_FOOTER = 1
private const val TYPE_IN_APP_NOTIFICATION_BANNER_INLINE_LIST = 2
private const val TYPE_BUNDLE = 3
private const val TYPE_DAY_HEADER = 4
private const val TYPE_GROUPING_TOGGLE = 5
private const val TYPE_SEARCH_FILTERS = 6

@Suppress("LongParameterList")
class MessageListAdapter internal constructor(
    private val theme: Theme,
    private val res: Resources,
    private val layoutInflater: LayoutInflater,
    private val contactsPictureLoader: ContactPictureLoader,
    private val listItemListener: MessageListItemActionListener,
    private val appearance: () -> MessageListAppearance,
    private val themeProvider: FeatureThemeProvider,
    private val featureFlagProvider: FeatureFlagProvider,
    private val contactRepository: ContactRepository,
    private val avatarMonogramCreator: AvatarMonogramCreator,
    private val formatDate: (Long) -> String,
) : RecyclerView.Adapter<MessageListViewHolder>() {

    val colors: MessageViewHolderColors = MessageViewHolderColors.resolveColors(theme)

    var viewItems: List<MessageListViewItem> = emptyList()
        @SuppressLint("NotifyDataSetChanged")
        set(value) {
            val oldMessageList = field

            field = value
            val messages = value.filterMessageListItem()
            accountUuids = messages.map { it.account.id.toString() }.toSet()
            messagesMap = messages.associateBy { it.uniqueId }

            if (selected.isNotEmpty()) {
                val uniqueIds = messagesMap.keys
                selected = selected.intersect(uniqueIds)
            }

            val diffResult = DiffUtil.calculateDiff(
                MessageListDiffCallback(oldMessageList = oldMessageList, newMessageList = value),
            )
            diffResult.dispatchUpdatesTo(this)
        }

    private val messages get() = viewItems.filterMessageListItem()
    private var messagesMap = emptyMap<Long, MessageListItem>()
    private var accountUuids = emptySet<String>()

    var activeMessage: MessageReference? = null
        set(value) {
            if (value == field) return

            val oldPosition = getPosition(field)
            val newPosition = getPosition(value)

            field = value

            oldPosition?.let { position -> notifyItemChanged(position) }
            newPosition?.let { position -> notifyItemChanged(position) }
        }

    var selected: Set<Long> = emptySet()
        private set(value) {
            if (value == field) return

            // Selection removed
            field.asSequence()
                .filter { uniqueId -> uniqueId !in value }
                .mapNotNull { uniqueId -> messagesMap[uniqueId] }
                .mapNotNull { messageListItem -> getPosition(messageListItem) }
                .forEach { position ->
                    notifyItemChanged(position)
                }

            // Selection added
            value.asSequence()
                .filter { uniqueId -> uniqueId !in field }
                .mapNotNull { uniqueId -> messagesMap[uniqueId] }
                .mapNotNull { messageListItem -> getPosition(messageListItem) }
                .forEach { position ->
                    notifyItemChanged(position)
                }

            field = value
            selectedCount = calculateSelectionCount()
        }

    val selectedMessages: List<MessageListItem>
        get() = selected.map { messagesMap[it]!! }

    val isAllSelected: Boolean
        get() = selected.isNotEmpty() && selected.size == messages.size

    var selectedCount: Int = 0
        private set

    private val messageClickedListener = OnClickListener { view: View ->
        val messageListItem = getItemFromView(view) ?: return@OnClickListener
        listItemListener.onMessageClicked(messageListItem)
    }

    private val messageLongClickedListener = OnLongClickListener { view: View ->
        getItemFromView(view)?.let { messageListItem ->
            listItemListener.onToggleMessageSelection(messageListItem)
        }
        true
    }

    private val footerClickListener = OnClickListener {
        listItemListener.onFooterClicked()
    }



    private val starClickListener = OnClickListener { view: View ->
        val parentView = view.parent as View
        val messageListItem = getItemFromView(parentView) ?: return@OnClickListener
        listItemListener.onToggleMessageFlag(messageListItem)
    }

    private val contactPictureContainerClickListener = OnClickListener { view: View ->
        val parentView = view.parent as View
        val messageListItem = getItemFromView(parentView) ?: return@OnClickListener
        listItemListener.onToggleMessageSelection(messageListItem)
    }

    private val isInAppNotificationEnabled: Boolean
        get() = featureFlagProvider
            .provide(GeneratedFeatureFlagKey.DISPLAY_IN_APP_NOTIFICATIONS) == FeatureFlagResult.Enabled

    init {
        setHasStableIds(true)
    }

    override fun getItemCount(): Int = viewItems.size

    override fun getItemId(position: Int): Long {
        return viewItems[position].viewId
    }

    override fun getItemViewType(position: Int): Int {
        return viewItems[position].viewType
    }

    fun refreshFormattedDates() {
        notifyItemRangeChanged(0, itemCount)
    }

    private fun getItem(position: Int): MessageListItem = (viewItems[position] as MessageListViewItem.Message).item

    fun getItemById(uniqueId: Long): MessageListItem? {
        return messagesMap[uniqueId]
    }

    fun getItem(messageReference: MessageReference): MessageListItem? {
        return viewItems
            .filterMessageListItem()
            .firstOrNull {
                it.account.id == messageReference.accountId &&
                    it.folderId == messageReference.folderId &&
                    it.messageUid == messageReference.uid
            }
    }

    fun getPosition(messageListItem: MessageListItem): Int? {
        return viewItems
            .map { (it as? MessageListViewItem.Message)?.item }
            .indexOf(messageListItem).takeIf { it != -1 }
    }

    private fun getPosition(messageReference: MessageReference?): Int? {
        if (messageReference == null) return null

        return viewItems
            .map { (it as? MessageListViewItem.Message)?.item }
            .indexOfFirst {
                it != null &&
                    messageReference.equals(it.account.id, it.folderId, it.messageUid)
            }
            .takeIf { it != -1 }
    }

    override fun onCreateViewHolder(parent: ViewGroup, viewType: Int): MessageListViewHolder {
        return when (viewType) {
            TYPE_MESSAGE -> {
                val result = featureFlagProvider.provide(GeneratedFeatureFlagKey.USE_COMPOSE_FOR_MESSAGE_LIST_ITEMS)
                if (result.isEnabled()) {
                    createComposableMessageViewHolder(parent)
                } else {
                    createMessageViewHolder(parent)
                }
            }

            TYPE_FOOTER -> FooterViewHolder.create(layoutInflater, parent, footerClickListener)

            TYPE_BUNDLE -> BundleViewHolder.create(
                layoutInflater = layoutInflater,
                parent = parent,
                onBundleClicked = listItemListener::onBundleClicked,
                contactPictureLoader = contactsPictureLoader,
                showSenderPictures = { appearance().showContactPicture },
            )

            TYPE_DAY_HEADER -> DayHeaderViewHolder.create(layoutInflater, parent)

            TYPE_GROUPING_TOGGLE ->
                GroupingToggleViewHolder.create(layoutInflater, parent, listItemListener::onGroupingToggled)

            TYPE_SEARCH_FILTERS -> SearchFiltersViewHolder.create(
                layoutInflater = layoutInflater,
                parent = parent,
                onFiltersChanged = listItemListener::onSearchFiltersChanged,
                onSaveClicked = listItemListener::onSaveSearchClicked,
                onRemoveClicked = listItemListener::onRemoveSavedSearchClicked,
            )

            TYPE_IN_APP_NOTIFICATION_BANNER_INLINE_LIST if isInAppNotificationEnabled ->
                BannerInlineListInAppNotificationViewHolder(
                    view = ComposeView(context = parent.context),
                    eventFilter = listItemListener::filterInAppNotificationEvents,
                    onNotificationActionClick = listItemListener::onNotificationActionClicked,
                )

            else -> error("Unsupported type: $viewType")
        }
    }

    private fun createMessageViewHolder(parent: ViewGroup): MessageViewHolder =
        MessageViewHolder.create(
            layoutInflater = layoutInflater,
            parent = parent,
            appearance = appearance,
            res = res,
            contactsPictureLoader = contactsPictureLoader,
            colors = colors,
            theme = theme,
            onClickListener = messageClickedListener,
            onLongClickListener = messageLongClickedListener,
            contactPictureContainerClickListener = contactPictureContainerClickListener,
            starClickListener = starClickListener,
        )

    private fun createComposableMessageViewHolder(parent: ViewGroup): MessageListViewHolder =
        ComposableMessageViewHolder.create(
            context = parent.context,
            themeProvider = themeProvider,
            contactRepository = contactRepository,
            avatarMonogramCreator = avatarMonogramCreator,
            onClick = { listItemListener.onMessageClicked(it) },
            onLongClick = { listItemListener.onToggleMessageSelection(it) },
            onFavouriteClick = { listItemListener.onToggleMessageFlag(it) },
            onAvatarClick = { listItemListener.onToggleMessageSelection(it) },
            appearance = appearance,
        )

    override fun onBindViewHolder(holder: MessageListViewHolder, position: Int) {
        when (val viewType = getItemViewType(position)) {
            TYPE_IN_APP_NOTIFICATION_BANNER_INLINE_LIST if isInAppNotificationEnabled ->
                (holder as BannerInlineListInAppNotificationViewHolder).bind()

            TYPE_MESSAGE -> {
                val messageListItem = getItem(position)
                val formattedMessageListItem = messageListItem.withFormattedDate()
                val result = featureFlagProvider.provide(GeneratedFeatureFlagKey.USE_COMPOSE_FOR_MESSAGE_LIST_ITEMS)
                if (result.isEnabled()) {
                    val messageViewHolder = holder as ComposableMessageViewHolder
                    messageViewHolder.bind(
                        item = formattedMessageListItem,
                        isActive = isActiveMessage(messageListItem),
                        isSelected = isSelected(messageListItem),
                    )
                } else {
                    val messageViewHolder = holder as MessageViewHolder
                    messageViewHolder.bind(
                        messageListItem = formattedMessageListItem,
                        isActive = isActiveMessage(messageListItem),
                        isSelected = isSelected(messageListItem),
                    )
                }
            }

            TYPE_FOOTER -> {
                val footerViewHolder = holder as FooterViewHolder
                val footer = viewItems[position] as MessageListViewItem.Footer
                footerViewHolder.bind(footer.text)
            }

            TYPE_BUNDLE -> {
                val bundleViewHolder = holder as BundleViewHolder
                bundleViewHolder.bind(viewItems[position] as MessageListViewItem.Bundle)
            }

            TYPE_DAY_HEADER -> {
                (holder as DayHeaderViewHolder).bind(viewItems[position] as MessageListViewItem.DayHeader)
            }

            TYPE_GROUPING_TOGGLE -> {
                val toggle = viewItems[position] as MessageListViewItem.GroupingToggle
                (holder as GroupingToggleViewHolder).bind(toggle)
            }

            TYPE_SEARCH_FILTERS -> {
                (holder as SearchFiltersViewHolder).bind(viewItems[position] as MessageListViewItem.SearchFilters)
            }

            else -> {
                error("Unsupported type: $viewType")
            }
        }
    }

    private fun isActiveMessage(item: MessageListItem): Boolean {
        val activeMessage = this.activeMessage ?: return false

        return item.account.id == activeMessage.accountId &&
            item.folderId == activeMessage.folderId &&
            item.messageUid == activeMessage.uid
    }

    private fun MessageListItem.withFormattedDate(): MessageListItem {
        return copy(displayMessageDateTime = formatDate(messageDate))
    }

    fun isSelected(item: MessageListItem): Boolean {
        return item.uniqueId in selected
    }

    fun toggleSelection(item: MessageListItem) {
        if (messagesMap[item.uniqueId] == null) {
            // MessageListItem is no longer in the list
            return
        }

        if (item.uniqueId in selected) {
            deselectMessage(item)
        } else {
            selectMessage(item)
        }
    }

    fun selectMessage(item: MessageListItem) {
        selected = selected + item.uniqueId
    }

    fun deselectMessage(item: MessageListItem) {
        selected = selected - item.uniqueId
    }

    fun selectAll() {
        val uniqueIds = messagesMap.keys.toSet()
        selected = uniqueIds
    }

    fun clearSelected() {
        selected = emptySet()
    }

    fun restoreSelected(selectedIds: Set<Long>) {
        if (selectedIds.isEmpty()) {
            clearSelected()
        } else {
            val uniqueIds = messagesMap.keys
            selected = selectedIds.intersect(uniqueIds)
        }
    }

    private fun calculateSelectionCount(): Int {
        return when {
            selected.isEmpty() -> 0
            !appearance().showingThreadedList -> selected.size
            else ->
                viewItems
                    .asSequence()
                    .filterIsInstance<MessageListViewItem.Message>()
                    .map { it.item }
                    .filter { it.uniqueId in selected }
                    .sumOf { it.threadCount.coerceAtLeast(1) }
        }
    }

    private fun getItemFromView(view: View): MessageListItem? {
        if (featureFlagProvider.provide(GeneratedFeatureFlagKey.USE_COMPOSE_FOR_MESSAGE_LIST_ITEMS).isEnabled()) {
            val messageViewHolder = view.tag as ComposableMessageViewHolder
            return getItemById(messageViewHolder.uniqueId)
        } else {
            val messageViewHolder = view.tag as MessageViewHolder
            return getItemById(messageViewHolder.uniqueId)
        }
    }

    private fun List<MessageListViewItem>.filterMessageListItem(): List<MessageListItem> =
        filterIsInstance<MessageListViewItem.Message>()
            .map { it.item }
}

private class MessageListDiffCallback(
    private val oldMessageList: List<MessageListViewItem>,
    private val newMessageList: List<MessageListViewItem>,
) : DiffUtil.Callback() {
    override fun getOldListSize(): Int = oldMessageList.size

    override fun getNewListSize(): Int = newMessageList.size

    override fun areItemsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
        val oldItem = oldMessageList[oldItemPosition]
        val newItem = newMessageList[newItemPosition]
        return when (oldItem) {
            is MessageListViewItem.InAppNotificationBannerList
                if newItem is MessageListViewItem.InAppNotificationBannerList -> true

            is MessageListViewItem.Message
                if newItem is MessageListViewItem.Message -> oldItem.item.uniqueId == newItem.item.uniqueId

            is MessageListViewItem.Footer if newItem is MessageListViewItem.Footer -> true
            else -> false
        }
    }

    override fun areContentsTheSame(oldItemPosition: Int, newItemPosition: Int): Boolean {
        return oldMessageList[oldItemPosition] == newMessageList[newItemPosition]
    }
}

interface MessageListItemActionListener {
    fun onMessageClicked(messageListItem: MessageListItem)
    fun onToggleMessageSelection(item: MessageListItem)
    fun onToggleMessageFlag(item: MessageListItem)
    fun onFooterClicked()
    fun onBundleClicked(messageClass: MessageClass)
    fun onGroupingToggled(isEnabled: Boolean)
    fun filterInAppNotificationEvents(notification: InAppNotification): Boolean
    fun onNotificationActionClicked(action: NotificationAction)

    /**
     * The reader changed the chips that narrow a search.
     */
    fun onSearchFiltersChanged(filters: SearchFilters) = Unit

    /**
     * The reader asked to keep the search in the drawer.
     */
    fun onSaveSearchClicked() = Unit

    /**
     * The reader asked to take the saved search shown out of the drawer.
     */
    fun onRemoveSavedSearchClicked() = Unit
}

sealed interface MessageListViewItem {
    val viewId: Long
    val viewType: Int

    data object InAppNotificationBannerList : MessageListViewItem {
        override val viewId: Long = IN_APP_NOTIFICATION_BANNER_INLINE_LIST_ID
        override val viewType: Int = TYPE_IN_APP_NOTIFICATION_BANNER_INLINE_LIST
    }

    data class Message(val item: MessageListItem) : MessageListViewItem {
        override val viewId: Long get() = item.uniqueId
        override val viewType: Int = TYPE_MESSAGE
    }

    data class Footer(val text: String) : MessageListViewItem {
        override val viewId: Long = FOOTER_ID
        override val viewType: Int = TYPE_FOOTER
    }

    /**
     * The control at the very top for turning categories on and off.
     */
    data class GroupingToggle(val isEnabled: Boolean) : MessageListViewItem {
        override val viewId: Long = GROUPING_TOGGLE_ID
        override val viewType: Int = TYPE_GROUPING_TOGGLE
    }

    /**
     * The chips at the top of a search's results.
     *
     * @param isSaved whether the search is one saved to the drawer, which the last chip then takes out again.
     */
    data class SearchFilters(
        val filters: com.fsck.k9.ui.messagelist.SearchFilters,
        val isSaved: Boolean,
    ) : MessageListViewItem {
        override val viewId: Long = SEARCH_FILTERS_ID
        override val viewType: Int = TYPE_SEARCH_FILTERS
    }

    /**
     * Names the day the messages below it arrived.
     */
    data class DayHeader(
        val timestamp: Long,
        val dayOrdinal: Int,
        val relativeDay: RelativeDay,
    ) : MessageListViewItem {
        // Negative and derived from the day, so it is stable across updates and cannot collide with a
        // message's id or with a category row.
        override val viewId: Long get() = -(DAY_HEADER_ID_BASE + dayOrdinal)
        override val viewType: Int = TYPE_DAY_HEADER
    }

    /**
     * A row standing in for every message of one class, and the way into them.
     */
    data class Bundle(
        val messageClass: MessageClass,
        val messageCount: Int,
        val unreadCount: Int,
        val senders: List<BundleSender>,
    ) : MessageListViewItem {
        // Negative so it cannot collide with a message's unique id, which is derived from a row id.
        override val viewId: Long get() = -(messageClass.ordinal + BUNDLE_ID_BASE)
        override val viewType: Int = TYPE_BUNDLE
    }
}

/**
 * One sender named in a category row, with what is needed to draw their picture beside the name.
 *
 * @param isSenderAuthenticated whether this sender's most recent message in the category passed DMARC, which is
 *   what allows a brand logo to be shown for them - the same gate as in the message list itself.
 */
data class BundleSender(
    val name: String,
    val address: Address?,
    val isSenderAuthenticated: Boolean,
)

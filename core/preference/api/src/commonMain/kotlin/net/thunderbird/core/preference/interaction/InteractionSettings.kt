package net.thunderbird.core.preference.interaction

import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.action.SwipeActions

const val INTERACTION_SETTINGS_DEFAULT_USE_VOLUME_KEYS_NAVIGATION = false
val INTERACTION_SETTINGS_DEFAULT_MESSAGE_VIEW_POST_REMOVE_NAVIGATION = PostRemoveNavigation.ReturnToMessageList.name
val INTERACTION_SETTINGS_DEFAULT_MESSAGE_VIEW_POST_MARK_AS_UNREAD_NAVIGATION =
    PostMarkAsUnreadNavigation.ReturnToMessageList
val INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION = SwipeActions(
    leftAction = SwipeAction.ToggleRead,
    rightAction = SwipeAction.ToggleSelection,
)
const val INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE = false
const val INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE_STARRED = false
const val INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE_FROM_NOTIFICATION = true
const val INTERACTION_SETTINGS_DEFAULT_CONFIRM_SPAM = false
const val INTERACTION_SETTINGS_DEFAULT_CONFIRM_DISCARD_MESSAGE = true
const val INTERACTION_SETTINGS_DEFAULT_CONFIRM_MARK_ALL_READ = true

/**
 * How long a sent message waits before it goes, so it can still be taken back. 0 turns undo send off.
 */
const val INTERACTION_SETTINGS_DEFAULT_UNDO_SEND_DELAY_SECONDS = 10

/**
 * Whether tapping a link in a message first shows it, with the choice of not opening it, opening it as it is, or
 * opening it without its tracking. A link whose text names a different site is warned about either way.
 */
const val INTERACTION_SETTINGS_DEFAULT_LINK_CHECK_ENABLED = true

/**
 * Whether sending a message that says something is attached, with nothing attached, asks first.
 */
const val INTERACTION_SETTINGS_DEFAULT_ATTACHMENT_REMINDER_ENABLED = true

/**
 * Whether the Packages screen is offered: parcels gathered from the tracking numbers in shipping mail.
 */
const val INTERACTION_SETTINGS_DEFAULT_PACKAGES_ENABLED = true

/**
 * Whether the Trips screen is offered: upcoming bookings gathered from confirmations in the reader's mail.
 */
const val INTERACTION_SETTINGS_DEFAULT_TRIPS_ENABLED = true
const val INTERACTION_SETTINGS_DEFAULT_TODAY_SUMMARY_ENABLED = false
const val INTERACTION_SETTINGS_DEFAULT_TODAY_SUMMARY_TIME = "07:30"

/**
 * Whether security mail that passed its sender check - a new sign-in, a password reset or change, two-factor
 * turned off - is notified even when notifications are off for its category or its sender is not a contact.
 */
const val INTERACTION_SETTINGS_DEFAULT_SECURITY_ALERTS_ENABLED = true

/**
 * Whether sending asks about an address that looks mistyped.
 */
const val INTERACTION_SETTINGS_DEFAULT_RECIPIENT_CHECK_ENABLED = true

/**
 * Whether sending asks about photos that say where they were taken or are larger than a screen needs.
 */
const val INTERACTION_SETTINGS_DEFAULT_PHOTO_CHECK_ENABLED = true

data class InteractionSettings(
    val useVolumeKeysForNavigation: Boolean = INTERACTION_SETTINGS_DEFAULT_USE_VOLUME_KEYS_NAVIGATION,
    val messageViewPostRemoveNavigation: String = INTERACTION_SETTINGS_DEFAULT_MESSAGE_VIEW_POST_REMOVE_NAVIGATION,
    val messageViewPostMarkAsUnreadNavigation: PostMarkAsUnreadNavigation =
        INTERACTION_SETTINGS_DEFAULT_MESSAGE_VIEW_POST_MARK_AS_UNREAD_NAVIGATION,
    val swipeActions: SwipeActions = INTERACTION_SETTINGS_DEFAULT_SWIPE_ACTION,
    val isConfirmDelete: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE,
    val isConfirmDeleteStarred: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE_STARRED,
    val isConfirmDeleteFromNotification: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_DELETE_FROM_NOTIFICATION,
    val isConfirmSpam: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_SPAM,
    val isConfirmDiscardMessage: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_DISCARD_MESSAGE,
    val isConfirmMarkAllRead: Boolean = INTERACTION_SETTINGS_DEFAULT_CONFIRM_MARK_ALL_READ,
    val undoSendDelaySeconds: Int = INTERACTION_SETTINGS_DEFAULT_UNDO_SEND_DELAY_SECONDS,
    val isLinkCheckEnabled: Boolean = INTERACTION_SETTINGS_DEFAULT_LINK_CHECK_ENABLED,
    val isAttachmentReminderEnabled: Boolean = INTERACTION_SETTINGS_DEFAULT_ATTACHMENT_REMINDER_ENABLED,
    val isPackagesEnabled: Boolean = INTERACTION_SETTINGS_DEFAULT_PACKAGES_ENABLED,
    val isTripsEnabled: Boolean = INTERACTION_SETTINGS_DEFAULT_TRIPS_ENABLED,
    val isTodaySummaryEnabled: Boolean = INTERACTION_SETTINGS_DEFAULT_TODAY_SUMMARY_ENABLED,
    /** When the summary of the day is shown, as "HH:mm" in the phone's time zone. */
    val todaySummaryTime: String = INTERACTION_SETTINGS_DEFAULT_TODAY_SUMMARY_TIME,
    val isSecurityAlertsEnabled: Boolean = INTERACTION_SETTINGS_DEFAULT_SECURITY_ALERTS_ENABLED,
    val isRecipientCheckEnabled: Boolean = INTERACTION_SETTINGS_DEFAULT_RECIPIENT_CHECK_ENABLED,
    val isPhotoCheckEnabled: Boolean = INTERACTION_SETTINGS_DEFAULT_PHOTO_CHECK_ENABLED,
)

/**
 * The navigation actions that can be to performed after the user has deleted or moved a message from the message
 * view screen.
 */
enum class PostRemoveNavigation {
    ReturnToMessageList,
    ShowPreviousMessage,
    ShowNextMessage,
}

/**
 * The navigation actions that can be to performed after the user has marked a
 * message as unread from the message view screen.
 */
enum class PostMarkAsUnreadNavigation {
    StayOnCurrentMessage,
    ReturnToMessageList,
}

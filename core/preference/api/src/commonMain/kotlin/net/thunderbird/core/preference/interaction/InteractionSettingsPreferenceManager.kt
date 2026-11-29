package net.thunderbird.core.preference.interaction

import net.thunderbird.core.preference.PreferenceManager

enum class InteractionSettingKey(val value: String) {

    UseVolumeKeysForNavigation("useVolumeKeysForNavigation"),
    MessageViewPostDeleteAction("messageViewPostDeleteAction"),
    SwipeActionLeft("swipeLeftAction"),
    SwipeActionRight("swipeRightAction"),
    ConfirmDelete("confirmDelete"),
    ConfirmDiscardMessage("confirmDiscardMessage"),
    ConfirmDeleteStarred("confirmDeleteStarred"),
    ConfirmSpam("confirmSpam"),
    ConfirmDeleteFromNotification("confirmDeleteFromNotification"),
    ConfirmMarkAllRead("confirmMarkAllRead"),
    MessageViewPostMarkAsRead("messageViewPostMarkAsReadAction"),
    UndoSendDelaySeconds("undoSendDelaySeconds"),
    LinkCheckEnabled("linkCheckEnabled"),
    AttachmentReminderEnabled("attachmentReminderEnabled"),
    PackagesEnabled("packagesEnabled"),
    TripsEnabled("tripsEnabled"),
    TodaySummaryEnabled("todaySummaryEnabled"),
    TodaySummaryTime("todaySummaryTime"),
    SecurityAlertsEnabled("securityAlertsEnabled"),
    RecipientCheckEnabled("recipientCheckEnabled"),
    PhotoCheckEnabled("photoCheckEnabled"),
}

interface InteractionSettingsPreferenceManager : PreferenceManager<InteractionSettings>

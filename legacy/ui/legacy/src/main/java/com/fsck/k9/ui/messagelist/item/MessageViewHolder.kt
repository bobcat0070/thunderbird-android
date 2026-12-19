package com.fsck.k9.ui.messagelist.item

import android.text.Spanned
import android.graphics.Color
import android.content.res.Resources
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.text.Spannable
import android.text.SpannableStringBuilder
import android.text.style.AbsoluteSizeSpan
import android.text.style.ForegroundColorSpan
import android.text.style.StyleSpan
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.TextView
import androidx.annotation.DimenRes
import androidx.constraintlayout.widget.Guideline
import androidx.core.content.res.ResourcesCompat
import androidx.core.graphics.drawable.DrawableCompat
import androidx.core.view.isVisible
import app.k9mail.core.ui.legacy.designsystem.atom.icon.Icons
import com.fsck.k9.FontSizes
import com.fsck.k9.contacts.ContactPictureLoader
import com.fsck.k9.helper.Utility
import com.fsck.k9.mail.Address
import com.fsck.k9.ui.R
import com.fsck.k9.ui.messagelist.MessageListAppearance
import com.fsck.k9.ui.messagelist.MessageListItem
import com.fsck.k9.ui.messagelist.MessageListItemKey
import com.google.android.material.textview.MaterialTextView
import java.util.Locale
import kotlin.math.max
import net.thunderbird.core.preference.display.visualSettings.message.list.UiDensity
import net.thunderbird.feature.blocklist.BlocklistKind
import net.thunderbird.feature.mail.message.list.R as MessageListR
import com.fsck.k9.mail.MessageImportance
import com.fsck.k9.ui.servercategories.ServerCategoryChipSpan
import com.google.android.material.color.MaterialColors

@Suppress("TooManyFunctions")
class MessageViewHolder(
    view: View,
    private val appearance: () -> MessageListAppearance,
    private val theme: Resources.Theme,
    private val res: Resources,
    private val contactsPictureLoader: ContactPictureLoader,
    private val colors: MessageViewHolderColors,
) : MessageListViewHolder(view) {

    var itemKey: MessageListItemKey? = null

    val selectedView: View = view.findViewById(R.id.selected)
    val contactPictureView: ImageView = view.findViewById(R.id.contact_picture)
    val contactPictureClickArea: View = view.findViewById(R.id.contact_picture_click_area)
    val subjectView: MaterialTextView = view.findViewById(R.id.subject)
    val previewView: MaterialTextView = view.findViewById(R.id.preview)
    val dateView: MaterialTextView = view.findViewById(R.id.date)
    val chipView: ImageView = view.findViewById(R.id.account_color_chip)
    val threadCountView: MaterialTextView = view.findViewById(R.id.thread_count)
    val starView: ImageView = view.findViewById(R.id.star)
    val starClickAreaView: View = view.findViewById(R.id.star_click_area)
    val attachmentView: ImageView = view.findViewById(R.id.attachment)
    val statusView: ImageView = view.findViewById(R.id.status)
    val importanceView: ImageView = view.findViewById(R.id.importance)

    @Suppress("LongMethod", "CyclomaticComplexMethod")
    fun bind(messageListItem: MessageListItem, isActive: Boolean, isSelected: Boolean) {
        val appearance = appearance()
        if (appearance.showContactPicture) {
            contactPictureClickArea.isSelected = isSelected
            if (isSelected) {
                contactPictureView.isVisible = false
                selectedView.isVisible = true
            } else {
                selectedView.isVisible = false
                contactPictureView.isVisible = true
            }
            contactPictureClickArea.contentDescription = if (isSelected) {
                res.getString(MessageListR.string.swipe_action_deselect)
            } else {
                res.getString(MessageListR.string.swipe_action_select)
            }
        }

        itemKey = messageListItem.key

        with(messageListItem) {
            val foregroundColor = selectForegroundColor(isSelected, isRead, isActive)
            val maybeBoldTypeface = if (isRead) Typeface.NORMAL else Typeface.BOLD
            val displayThreadCount = if (appearance.showingThreadedList) threadCount else 0
            val subject = buildSubject(
                subject = subject,
                noSubjectText = res.getString(R.string.general_no_subject),
                threadCount = displayThreadCount,
            )

            if (appearance.showAccountIndicator) {
                val accountIndicatorDrawable = chipView.drawable.mutate()
                DrawableCompat.setTint(accountIndicatorDrawable, account.profile.color)
                chipView.setImageDrawable(accountIndicatorDrawable)
            }

            if (appearance.stars) {
                starView.isSelected = isStarred
                if (isStarred) {
                    starView.clearColorFilter()
                } else {
                    starView.setColorFilter(foregroundColor)
                }
                starClickAreaView.contentDescription = if (isStarred) {
                    res.getString(R.string.unflag_action)
                } else {
                    res.getString(R.string.flag_action)
                }
            }

            if (appearance.showContactPicture && contactPictureView.isVisible) {
                setContactPicture(contactPictureView, displayAddress, isSenderAuthenticated)
            }
            itemView.setBackgroundColor(selectBackgroundColor(isSelected, isRead, isActive))
            updateWithThreadCount(displayThreadCount)
            val beforePreviewText = if (appearance.senderAboveSubject) subject else displayName
            val messageStringBuilder = SpannableStringBuilder()
            folderName?.let { name ->
                // The same kind of label as a category, in the neutral grey of one that is not a category.
                messageStringBuilder.append(name)
                messageStringBuilder.setSpan(
                    ServerCategoryChipSpan(Color.GRAY, res.displayMetrics.density),
                    0,
                    messageStringBuilder.length,
                    Spanned.SPAN_EXCLUSIVE_EXCLUSIVE,
                )
            }
            ServerCategoryChipSpan.appendTo(
                builder = messageStringBuilder,
                categories = serverCategories,
                density = res.displayMetrics.density,
                maxLabels = MAX_CATEGORY_LABELS,
            )
            val beforePreviewStart = messageStringBuilder.length
            messageStringBuilder.append(beforePreviewText)
            if (appearance.previewLines > 0) {
                val preview = getPreview(isMessageEncrypted, previewText)
                if (preview.isNotEmpty()) {
                    messageStringBuilder.append(" – ").append(preview)
                }
            }
            previewView.setTextColor(foregroundColor)
            previewView.setText(messageStringBuilder, TextView.BufferType.SPANNABLE)

            formatPreviewText(previewView, beforePreviewStart, beforePreviewText, isRead, isActive, isSelected)

            subjectView.typeface = Typeface.create(subjectView.typeface, maybeBoldTypeface)
            subjectView.setTextColor(foregroundColor)

            val firstLineText = if (appearance.senderAboveSubject) displayName else subject
            subjectView.text = firstLineText

            subjectView.contentDescription = if (isRead) {
                null
            } else {
                res.getString(R.string.message_list_content_description_unread_prefix, firstLineText)
            }

            dateView.typeface = Typeface.create(dateView.typeface, maybeBoldTypeface)
            dateView.setTextColor(foregroundColor)
            dateView.text = messageListItem.displayMessageDateTime
            attachmentView.isVisible = hasAttachments
            attachmentView.setColorFilter(foregroundColor)

            bindImportance(importance, isPossibleImpersonation, senderBlocklistKind, isPlusAddressLeak, foregroundColor)

            val statusHolder = buildStatusHolder(isForwarded, isAnswered)
            if (statusHolder != null) {
                statusView.setImageDrawable(statusHolder)
                statusView.isVisible = true
            } else {
                statusView.isVisible = false
            }
        }
    }

    private fun buildSubject(
        subject: String?,
        noSubjectText: String,
        threadCount: Int,
    ): String = if (subject.isNullOrEmpty()) {
        noSubjectText
    } else if (threadCount > 1) {
        // If this is a thread, strip the RE/FW from the subject.  "Be like Outlook."
        Utility.stripSubject(subject)
    } else {
        subject
    }

    private fun getPreview(isMessageEncrypted: Boolean, previewText: String): String {
        return if (isMessageEncrypted) {
            res.getString(R.string.preview_encrypted)
        } else {
            previewText
        }
    }

    private fun setContactPicture(
        contactPictureView: ImageView,
        displayAddress: Address?,
        isSenderAuthenticated: Boolean,
    ) {
        if (displayAddress != null) {
            contactsPictureLoader.setContactPicture(contactPictureView, displayAddress, isSenderAuthenticated)
        } else {
            contactPictureView.setImageResource(Icons.Outlined.Check)
        }
    }

    private fun updateWithThreadCount(count: Int) {
        if (count > 1) {
            threadCountView.text = String.format(Locale.US, "%d", count)
            threadCountView.isVisible = true
        } else {
            threadCountView.isVisible = false
        }
    }

    /**
     * @param beforePreviewStart where [beforePreviewText] starts, which is after any category labels.
     */
    @Suppress("LongParameterList")
    private fun formatPreviewText(
        preview: MaterialTextView,
        beforePreviewStart: Int,
        beforePreviewText: CharSequence,
        messageRead: Boolean,
        active: Boolean,
        selected: Boolean,
    ) {
        val previewText = preview.text as Spannable
        val textColor = selectPreviewTextColor(active, selected)

        val beforePreviewEnd = beforePreviewStart + beforePreviewText.length
        addBeforePreviewSpan(previewText, beforePreviewStart, beforePreviewEnd, messageRead)

        previewText.setSpan(
            ForegroundColorSpan(textColor),
            beforePreviewEnd,
            previewText.length,
            Spannable.SPAN_EXCLUSIVE_EXCLUSIVE,
        )
    }

    /**
     * The slot beside the date shows the strongest signal: a possible impersonation, then a sender on the threat
     * blocklist, then a plus address used by a sender it was not given to, outrank the sender's own claim of
     * importance; a sender on the general blocklist, which holds plenty of ordinary mailing domains, only shows when
     * nothing else does.
     */
    @Suppress("ReturnCount", "LongMethod")
    private fun bindImportance(
        importance: MessageImportance,
        isPossibleImpersonation: Boolean,
        senderBlocklistKind: BlocklistKind?,
        isPlusAddressLeak: Boolean,
        foregroundColor: Int,
    ) {
        val errorColor = MaterialColors.getColor(importanceView, androidx.appcompat.R.attr.colorError)
        if (isPossibleImpersonation) {
            importanceView.setImageResource(Icons.Outlined.Warning)
            importanceView.setColorFilter(errorColor)
            importanceView.contentDescription = res.getString(R.string.message_list_possible_impersonation)
            importanceView.isVisible = true
            return
        }

        if (senderBlocklistKind == BlocklistKind.THREAT) {
            importanceView.setImageResource(Icons.Outlined.Report)
            importanceView.setColorFilter(errorColor)
            importanceView.contentDescription = res.getString(R.string.message_list_sender_on_threat_list)
            importanceView.isVisible = true
            return
        }

        if (isPlusAddressLeak) {
            importanceView.setImageResource(Icons.Outlined.Mail)
            importanceView.setColorFilter(errorColor)
            importanceView.contentDescription = res.getString(R.string.message_list_plus_address_leak)
            importanceView.isVisible = true
            return
        }

        if (senderBlocklistKind == BlocklistKind.GENERAL && importance == MessageImportance.NORMAL) {
            importanceView.setImageResource(Icons.Outlined.Block)
            importanceView.setColorFilter(foregroundColor)
            importanceView.contentDescription = res.getString(R.string.message_list_sender_on_blocklist)
            importanceView.isVisible = true
            return
        }

        when (importance) {
            MessageImportance.HIGH -> {
                importanceView.setImageResource(Icons.Outlined.PriorityHigh)
                importanceView.setColorFilter(
                    MaterialColors.getColor(importanceView, androidx.appcompat.R.attr.colorError),
                )
                importanceView.contentDescription = res.getString(R.string.message_importance_high)
                importanceView.isVisible = true
            }

            MessageImportance.LOW -> {
                importanceView.setImageResource(Icons.Outlined.ArrowDownward)
                importanceView.setColorFilter(foregroundColor)
                importanceView.contentDescription = res.getString(R.string.message_importance_low)
                importanceView.isVisible = true
            }

            MessageImportance.NORMAL -> importanceView.isVisible = false
        }
    }

    private fun addBeforePreviewSpan(text: Spannable, start: Int, end: Int, messageRead: Boolean) {
        val appearance = appearance()
        val fontSize = if (appearance.senderAboveSubject) {
            appearance.fontSizes.messageListSubject
        } else {
            appearance.fontSizes.messageListSender
        }

        if (fontSize != FontSizes.FONT_DEFAULT) {
            val span = AbsoluteSizeSpan(fontSize, true)
            text.setSpan(span, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }

        if (!messageRead) {
            val span = StyleSpan(Typeface.BOLD)
            text.setSpan(span, start, end, Spannable.SPAN_EXCLUSIVE_EXCLUSIVE)
        }
    }

    private fun selectForegroundColor(selected: Boolean, read: Boolean, active: Boolean): Int {
        return when {
            selected -> colors.selected
            active -> colors.active
            read -> colors.read
            !read -> colors.unread
            else -> colors.regular
        }
    }

    private fun selectBackgroundColor(selected: Boolean, read: Boolean, active: Boolean): Int {
        val backGroundAsReadIndicator = appearance().backGroundAsReadIndicator
        return when {
            selected -> colors.selectedBackground
            active -> colors.activeBackground
            backGroundAsReadIndicator && read -> colors.readBackground
            backGroundAsReadIndicator && !read -> colors.unreadBackground
            else -> colors.regularBackground
        }
    }

    private fun selectPreviewTextColor(active: Boolean, selected: Boolean): Int {
        return when {
            selected -> colors.previewSelectedText
            active -> colors.previewActiveText
            else -> colors.previewText
        }
    }

    private fun buildStatusHolder(forwarded: Boolean, answered: Boolean): Drawable? {
        return if (forwarded && answered) {
            ResourcesCompat.getDrawable(res, Icons.Outlined.CompareArrows, theme)!!
        } else if (answered) {
            ResourcesCompat.getDrawable(res, Icons.Outlined.Reply, theme)!!
        } else if (forwarded) {
            ResourcesCompat.getDrawable(res, Icons.Outlined.Forward, theme)!!
        } else {
            null
        }
    }

    companion object {
        /**
         * How many categories a row names. The labels share the preview line with the sender and the preview
         * text, so any more are counted rather than named.
         */
        private const val MAX_CATEGORY_LABELS = 3

        @Suppress("LongParameterList")
        fun create(
            layoutInflater: LayoutInflater,
            parent: ViewGroup?,
            appearance: () -> MessageListAppearance,
            theme: Resources.Theme,
            res: Resources,
            contactsPictureLoader: ContactPictureLoader,
            colors: MessageViewHolderColors,
            onClickListener: View.OnClickListener,
            onLongClickListener: View.OnLongClickListener,
            contactPictureContainerClickListener: View.OnClickListener,
            starClickListener: View.OnClickListener,
        ): MessageViewHolder {
            val view = layoutInflater.inflate(R.layout.message_list_item, parent, false)
            view.setOnClickListener(onClickListener)
            view.setOnLongClickListener(onLongClickListener)

            val holder = MessageViewHolder(
                view = view,
                appearance = appearance,
                theme = theme,
                res = res,
                contactsPictureLoader = contactsPictureLoader,
                colors = colors,
            )
            val appearance = appearance()

            applyFontSizes(holder, appearance.fontSizes, appearance.senderAboveSubject)
            applyDensityValue(holder, appearance.density, res)

            if (appearance.showContactPicture) {
                holder.contactPictureClickArea.setOnClickListener(contactPictureContainerClickListener)
            } else {
                holder.contactPictureClickArea.isVisible = false
                holder.selectedView.isVisible = false
                holder.contactPictureView.isVisible = false
            }

            holder.chipView.isVisible = appearance.showAccountIndicator

            // 1 preview line is needed even if it is set to 0, because subject is part of the same text view
            holder.previewView.maxLines = max(appearance.previewLines, 1)
            appearance.fontSizes.setViewTextSize(holder.previewView, appearance.fontSizes.messageListPreview)
            appearance.fontSizes.setViewTextSize(
                holder.threadCountView,
                appearance.fontSizes.messageListSubject,
            ) // thread count is next to subject

            holder.starView.isVisible = appearance.stars
            holder.starClickAreaView.isVisible = appearance.stars
            holder.starClickAreaView.setOnClickListener(starClickListener)

            view.tag = holder

            return holder
        }

        private fun applyFontSizes(holder: MessageViewHolder, fontSizes: FontSizes, senderAboveSubject: Boolean) {
            if (senderAboveSubject) {
                fontSizes.setViewTextSize(holder.subjectView, fontSizes.messageListSender)
            } else {
                fontSizes.setViewTextSize(holder.subjectView, fontSizes.messageListSubject)
            }

            fontSizes.setViewTextSize(holder.dateView, fontSizes.messageListDate)
        }

        private fun applyDensityValue(holder: MessageViewHolder, density: UiDensity, res: Resources) {
            val verticalPadding: Int
            val textViewMarginTop: Int
            val lineSpacingMultiplier: Float
            when (density) {
                UiDensity.Compact -> {
                    verticalPadding = res.getDimensionPixelSize(R.dimen.messageListCompactVerticalPadding)
                    textViewMarginTop = res.getDimensionPixelSize(R.dimen.messageListCompactTextViewMargin)
                    lineSpacingMultiplier = res.getFloatCompat(R.dimen.messageListCompactLineSpacingMultiplier)
                }

                UiDensity.Default -> {
                    verticalPadding = res.getDimensionPixelSize(R.dimen.messageListDefaultVerticalPadding)
                    textViewMarginTop = res.getDimensionPixelSize(R.dimen.messageListDefaultTextViewMargin)
                    lineSpacingMultiplier = res.getFloatCompat(R.dimen.messageListDefaultLineSpacingMultiplier)
                }

                UiDensity.Relaxed -> {
                    verticalPadding = res.getDimensionPixelSize(R.dimen.messageListRelaxedVerticalPadding)
                    textViewMarginTop = res.getDimensionPixelSize(R.dimen.messageListRelaxedTextViewMargin)
                    lineSpacingMultiplier = res.getFloatCompat(R.dimen.messageListRelaxedLineSpacingMultiplier)
                }
            }

            holder.itemView.findViewById<Guideline>(R.id.top_guideline).setGuidelineBegin(verticalPadding)
            holder.itemView.findViewById<Guideline>(R.id.bottom_guideline).setGuidelineEnd(verticalPadding)
            holder.previewView.apply {
                setMarginTop(textViewMarginTop)
                setLineSpacing(lineSpacingExtra, lineSpacingMultiplier)
            }
        }

        private fun View.setMarginTop(margin: Int) {
            (layoutParams as? ViewGroup.MarginLayoutParams)?.topMargin = margin
        }

        private fun Resources.getFloatCompat(@DimenRes resId: Int) = ResourcesCompat.getFloat(this, resId)
    }
}

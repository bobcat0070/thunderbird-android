package com.fsck.k9.ui.messageview

import android.animation.Animator
import android.animation.AnimatorListenerAdapter
import android.animation.ObjectAnimator
import android.annotation.SuppressLint
import android.content.Context
import android.graphics.drawable.Drawable
import android.os.Parcel
import android.os.Parcelable
import android.util.AttributeSet
import android.view.LayoutInflater
import android.view.View
import android.view.ViewGroup
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import com.fsck.k9.mail.Message
import com.fsck.k9.mail.Part
import com.fsck.k9.mailstore.AttachmentViewInfo
import com.fsck.k9.mailstore.AuthenticationServerTrust
import com.fsck.k9.mailstore.MessageViewInfo
import com.fsck.k9.mailstore.authenticationResultsHeaderName
import com.fsck.k9.mailstore.hasDmarcFail
import com.fsck.k9.mailstore.hasDmarcPass
import com.fsck.k9.mailstore.senderDomainOf
import com.fsck.k9.ui.R
import com.fsck.k9.ui.helper.SizeFormatter
import com.fsck.k9.message.html.BlockedTrackingImages
import com.fsck.k9.ui.messageview.MessageContainerView.OnRenderingFinishedListener
import com.fsck.k9.view.MessageHeader
import com.fsck.k9.view.ThemeUtils
import com.fsck.k9.view.ToolableViewAnimator
import com.google.android.material.button.MaterialButton
import com.google.android.material.textview.MaterialTextView
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.ShowPictures
import net.thunderbird.core.android.common.contact.ContactRepository
import net.thunderbird.core.common.mail.EmailAddress
import net.thunderbird.core.common.mail.toEmailAddressOrNull
import net.thunderbird.core.preference.BodyContentType
import net.thunderbird.core.preference.display.visualSettings.DisplayVisualSettingsPreferenceManager
import net.thunderbird.core.ui.animation.manager.AnimationManager
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderViewContract
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject

/**
 * How many of the services behind a message's trackers are named before the rest are summed up.
 */
private const val MAX_TRACKER_SERVICES_SHOWN = 3

class MessageTopView(
    context: Context,
    attrs: AttributeSet?,
) : LinearLayout(context, attrs), KoinComponent {

    private val contactRepository: ContactRepository by inject()
    private val visualSettingsPrefManager: DisplayVisualSettingsPreferenceManager by inject()
    private val animationManager: AnimationManager by inject()
    private val remoteImageSenderStore: RemoteImageSenderStore by inject()
    private val authenticationServerTrust: AuthenticationServerTrust by inject()

    private lateinit var layoutInflater: LayoutInflater

    private lateinit var viewAnimator: ToolableViewAnimator
    private lateinit var progressBar: ProgressBar
    private lateinit var progressText: MaterialTextView

    lateinit var messageHeaderView: MessageHeader

    private lateinit var containerView: ViewGroup
    private lateinit var downloadRemainderButton: MaterialButton
    private lateinit var attachmentCallback: AttachmentViewCallback
    private lateinit var messageReaderViewModel: MessageReaderViewContract.ViewModel<Part>
    private lateinit var extraHeaderContainer: View
    private lateinit var showPicturesButton: MaterialButton
    private lateinit var alwaysShowPicturesButton: MaterialButton
    private lateinit var showPicturesRow: View
    private lateinit var trackersRow: View
    private lateinit var trackersNote: MaterialTextView
    private lateinit var showTrackersButton: MaterialButton

    /**
     * The sender of the message currently on screen, so the "Always" button knows who it is trusting.
     */
    private var currentSenderAddress: String? = null

    private var isShowingProgress = false

    /**
     * Whether the progress area is up because the message is being fetched from the server.
     */
    private var isShowingDownload = false
    private var showPicturesButtonClicked = false
    private var showTrackersButtonClicked = false
    var renderPlainFormat = false

    private var showAccountIndicator = false

    private var messageCryptoPresenter: MessageCryptoPresenter? = null

    public override fun onFinishInflate() {
        super.onFinishInflate()

        messageHeaderView = findViewById(R.id.header_container)
        layoutInflater = LayoutInflater.from(context)

        viewAnimator = findViewById(R.id.message_layout_animator)
        if (!animationManager.shouldShowAnimations()) {
            viewAnimator.inAnimation = null
            viewAnimator.outAnimation = null
        }
        progressBar = findViewById(R.id.message_progress)
        progressText = findViewById(R.id.message_progress_text)

        downloadRemainderButton = findViewById(R.id.download_remainder)
        downloadRemainderButton.visibility = GONE

        extraHeaderContainer = findViewById(R.id.extra_header_container)
        showPicturesButton = findViewById(R.id.show_pictures)
        alwaysShowPicturesButton = findViewById(R.id.always_show_pictures)
        showPicturesRow = findViewById(R.id.show_pictures_row)
        trackersRow = findViewById(R.id.trackers_row)
        trackersNote = findViewById(R.id.trackers_note)
        showTrackersButton = findViewById(R.id.show_trackers)
        setShowPicturesButtonListener()

        containerView = findViewById(R.id.message_container)

        renderPlainFormat = visualSettingsPrefManager.getConfig().bodyContentType == BodyContentType.TEXT_PLAIN

        hideHeaderView()
    }

    fun setShowAccountIndicator(showAccountIndicator: Boolean) {
        this.showAccountIndicator = showAccountIndicator
    }

    private fun setShowPicturesButtonListener() {
        showPicturesButton.setOnClickListener {
            showPicturesInAllContainerViews()
            showPicturesButtonClicked = true
        }

        alwaysShowPicturesButton.setOnClickListener {
            currentSenderAddress?.let { senderAddress -> onAlwaysShowPictures?.invoke(senderAddress) }
        }

        showTrackersButton.setOnClickListener {
            val messageContainerViewCandidate = containerView.getChildAt(0)
            if (messageContainerViewCandidate is MessageContainerView) {
                messageContainerViewCandidate.showTrackers()
            }
            showTrackersButtonClicked = true
            showPicturesButtonClicked = true
            hideShowPicturesButton()
            hideTrackersNote()
        }
    }

    /**
     * Called when the user asks for this sender's images to load from now on. Set by the fragment, which owns
     * the dialog and the store.
     */
    var onAlwaysShowPictures: ((String) -> Unit)? = null

    private fun showPicturesInAllContainerViews() {
        val messageContainerViewCandidate = containerView.getChildAt(0)
        if (messageContainerViewCandidate is MessageContainerView) {
            messageContainerViewCandidate.showPictures()
        }
        hideShowPicturesButton()
    }

    private fun resetAndPrepareMessageView(messageViewInfo: MessageViewInfo) {
        downloadRemainderButton.visibility = GONE
        containerView.removeAllViews()
        setShowDownloadButton(messageViewInfo)
    }

    fun showMessage(account: LegacyAccount, messageViewInfo: MessageViewInfo) {
        resetAndPrepareMessageView(messageViewInfo)
        messageHeaderView.showBodyLinks(messageViewInfo.message)

        currentSenderAddress = getSenderEmailAddress(messageViewInfo.message)?.address
        val showPicturesSetting = account.showPictures
        val loadPictures =
            shouldAutomaticallyLoadPictures(showPicturesSetting, messageViewInfo.message, account.id.toString()) ||
            showPicturesButtonClicked

        val view = layoutInflater.inflate(
            R.layout.message_container,
            containerView,
            false,
        ) as MessageContainerView
        containerView.addView(view)

        val hideUnsignedTextDivider = account.isOpenPgpHideSignOnly
        view.displayMessageViewContainer(
            messageViewInfo,
            renderPlainFormat,
            object : OnRenderingFinishedListener {
                override fun onLoadFinished() {
                    displayViewOnLoadFinished(true)
                }
            },
            loadPictures,
            showTrackersButtonClicked,
            hideUnsignedTextDivider,
            attachmentCallback,
            messageReaderViewModel,
        )

        if (view.hasHiddenExternalImages && !showPicturesButtonClicked) {
            // Nothing to remember for a message with no readable sender.
            alwaysShowPicturesButton.visibility = if (currentSenderAddress == null) GONE else VISIBLE
            showShowPicturesButton()
        } else {
            hideShowPicturesButton()
        }

        val blockedTrackingImages = view.blockedTrackingImages
        if (blockedTrackingImages != null) {
            showTrackersNote(blockedTrackingImages)
        } else {
            hideTrackersNote()
        }

        updateAttachmentSummary(messageViewInfo)
    }

    private fun updateAttachmentSummary(messageViewInfo: MessageViewInfo) {
        val nonInlineAttachments = messageViewInfo.attachments
            ?.filter { !it.inlineAttachment }
            .orEmpty()

        val extraNonInlineAttachments = messageViewInfo.extraAttachments
            ?.filter { !it.inlineAttachment }
            .orEmpty()

        val allAttachments = nonInlineAttachments + extraNonInlineAttachments

        if (allAttachments.isEmpty()) {
            messageHeaderView.hideAttachmentSummary()
            return
        }

        val count = allAttachments.size
        val totalSize = allAttachments.sumOf { it.size.coerceAtLeast(0) }
        val sizeFormatter = SizeFormatter(context.resources)
        val sizeText = sizeFormatter.formatSize(totalSize)

        val summaryText: String
        val viewButtonText: String

        if (count == 1) {
            val fileName = allAttachments[0].displayName
            summaryText = context.getString(R.string.message_view_single_attachment_summary, fileName, sizeText)
            viewButtonText = context.getString(R.string.message_view_attachments_view)
        } else {
            summaryText = context.resources.getQuantityString(
                R.plurals.message_view_attachment_summary,
                count,
                count,
                sizeText,
            )
            viewButtonText = context.getString(R.string.message_view_attachments_view_all)
        }

        messageHeaderView.setAttachmentSummary(summaryText, viewButtonText)
    }

    fun showMessageEncryptedButIncomplete(messageViewInfo: MessageViewInfo, providerIcon: Drawable?) {
        resetAndPrepareMessageView(messageViewInfo)
        val view = layoutInflater.inflate(R.layout.message_content_crypto_incomplete, containerView, false)
        setCryptoProviderIcon(providerIcon, view)
        containerView.addView(view)
        displayViewOnLoadFinished(false)
    }

    fun showMessageCryptoErrorView(messageViewInfo: MessageViewInfo, providerIcon: Drawable?) {
        resetAndPrepareMessageView(messageViewInfo)
        val view = layoutInflater.inflate(R.layout.message_content_crypto_error, containerView, false)
        setCryptoProviderIcon(providerIcon, view)
        val cryptoErrorText = view.findViewById<MaterialTextView>(R.id.crypto_error_text)
        val openPgpError = messageViewInfo.cryptoResultAnnotation.openPgpError
        if (openPgpError != null) {
            val errorText = openPgpError.message
            cryptoErrorText.text = errorText
        }

        containerView.addView(view)
        displayViewOnLoadFinished(false)
    }

    fun showMessageCryptoCancelledView(messageViewInfo: MessageViewInfo, providerIcon: Drawable?) {
        resetAndPrepareMessageView(messageViewInfo)
        val view = layoutInflater.inflate(R.layout.message_content_crypto_cancelled, containerView, false)
        setCryptoProviderIcon(providerIcon, view)

        view.findViewById<View>(R.id.crypto_cancelled_retry)
            .setOnClickListener { messageCryptoPresenter?.onClickRetryCryptoOperation() }

        containerView.addView(view)
        displayViewOnLoadFinished(false)
    }

    fun showCryptoProviderNotConfigured(messageViewInfo: MessageViewInfo) {
        resetAndPrepareMessageView(messageViewInfo)
        val view = layoutInflater.inflate(R.layout.message_content_crypto_no_provider, containerView, false)

        view.findViewById<View>(R.id.crypto_settings)
            .setOnClickListener { messageCryptoPresenter?.onClickConfigureProvider() }

        containerView.addView(view)
        displayViewOnLoadFinished(false)
    }

    private fun setCryptoProviderIcon(openPgpApiProviderIcon: Drawable?, view: View) {
        val cryptoProviderIcon = view.findViewById<ImageView>(R.id.crypto_error_icon)
        if (openPgpApiProviderIcon != null) {
            cryptoProviderIcon.setImageDrawable(openPgpApiProviderIcon)
        } else {
            cryptoProviderIcon.setImageResource(R.drawable.status_lock_error)
            cryptoProviderIcon.setColorFilter(ThemeUtils.getStyledColor(context, R.attr.openpgp_red))
        }
    }

    fun setHeaders(message: Message?, account: LegacyAccount?, showStar: Boolean) {
        messageHeaderView.populate(message, account, showStar, showAccountIndicator)
        messageHeaderView.visibility = VISIBLE
    }

    fun setSubject(subject: String) {
        messageHeaderView.setSubject(subject)
    }

    fun setOnToggleFlagClickListener(listener: OnClickListener?) {
        messageHeaderView.setOnFlagListener(listener)
    }

    fun setMessageHeaderClickListener(listener: MessageHeaderClickListener?) {
        messageHeaderView.setMessageHeaderClickListener(listener)
    }

    private fun hideHeaderView() {
        messageHeaderView.visibility = GONE
    }

    fun setOnDownloadButtonClickListener(listener: OnClickListener?) {
        downloadRemainderButton.setOnClickListener(listener)
    }

    fun setAttachmentCallback(callback: AttachmentViewCallback) {
        attachmentCallback = callback
    }

    fun setMessageReaderViewModel(viewModel: MessageReaderViewContract.ViewModel<Part>) {
        this.messageReaderViewModel = viewModel
    }

    fun setMessageCryptoPresenter(messageCryptoPresenter: MessageCryptoPresenter?) {
        this.messageCryptoPresenter = messageCryptoPresenter
    }

    fun enableDownloadButton() {
        downloadRemainderButton.isEnabled = true
    }

    fun disableDownloadButton() {
        downloadRemainderButton.isEnabled = false
    }

    private fun setShowDownloadButton(messageViewInfo: MessageViewInfo) {
        if (messageViewInfo.isMessageIncomplete) {
            downloadRemainderButton.isEnabled = true
            downloadRemainderButton.visibility = VISIBLE
        } else {
            downloadRemainderButton.visibility = GONE
        }
    }

    private fun showShowPicturesButton() {
        showPicturesRow.visibility = VISIBLE
        updateExtraHeaderContainer()
    }

    private fun hideShowPicturesButton() {
        showPicturesRow.visibility = GONE
        updateExtraHeaderContainer()
    }

    /**
     * Names who the blocked trackers report to, the three found most often, so the note stays one or two lines.
     */
    private fun showTrackersNote(blockedTrackingImages: BlockedTrackingImages) {
        val services = blockedTrackingImages.services
        val shownServices = services.take(MAX_TRACKER_SERVICES_SHOWN).joinToString(", ")
        val serviceList = if (services.size > MAX_TRACKER_SERVICES_SHOWN) {
            context.getString(R.string.message_view_trackers_more_services, shownServices)
        } else {
            shownServices
        }
        val count = blockedTrackingImages.trackers.size
        trackersNote.text =
            resources.getQuantityString(R.plurals.message_view_trackers_blocked, count, count, serviceList)
        trackersRow.visibility = VISIBLE
        updateExtraHeaderContainer()
    }

    private fun hideTrackersNote() {
        trackersRow.visibility = GONE
        updateExtraHeaderContainer()
    }

    private fun updateExtraHeaderContainer() {
        val hasContent = showPicturesRow.visibility == VISIBLE || trackersRow.visibility == VISIBLE
        extraHeaderContainer.visibility = if (hasContent) VISIBLE else GONE
    }

    private fun shouldAutomaticallyLoadPictures(
        showPicturesSetting: ShowPictures,
        message: Message,
        accountUuid: String,
    ): Boolean {
        return showPicturesSetting === ShowPictures.ALWAYS ||
            isTrustedSender(message, accountUuid) ||
            shouldShowPicturesFromSender(showPicturesSetting, message)
    }

    /**
     * Checked regardless of the account's setting: the user naming this sender is a more specific decision
     * than the blanket policy, so it stands even when that policy is "never".
     */
    private fun isTrustedSender(message: Message, accountUuid: String): Boolean {
        val senderAddress = getSenderEmailAddress(message)?.address ?: return false
        val authenticationResults = message.getHeader(authenticationResultsHeaderName()).orEmpty().toList()
        val trustedServerId = authenticationServerTrust.trustedServerId(accountUuid)
        val senderDomain = senderDomainOf(senderAddress)

        val isSenderAuthenticated = hasDmarcPass(authenticationResults, senderDomain, trustedServerId)

        // A trusted address is only an address: anyone can write it into From. When the domain's owner says
        // through DMARC that this message is not theirs, it is not the sender the user trusted.
        return !hasDmarcFail(authenticationResults, senderDomain, trustedServerId) &&
            remoteImageSenderStore.isTrusted(senderAddress, isSenderAuthenticated)
    }

    private fun shouldShowPicturesFromSender(showPicturesSetting: ShowPictures, message: Message): Boolean {
        if (showPicturesSetting !== ShowPictures.ONLY_FROM_CONTACTS) {
            return false
        }
        val senderEmailAddress = getSenderEmailAddress(message) ?: return false
        return contactRepository.hasContactFor(senderEmailAddress)
    }

    private fun getSenderEmailAddress(message: Message): EmailAddress? {
        val from = message.from
        return if (from == null || from.isEmpty()) {
            null
        } else {
            from[0].address.toEmailAddressOrNull()
        }
    }

    @SuppressLint("ObjectAnimatorBinding")
    fun displayViewOnLoadFinished(finishProgressBar: Boolean) {
        isShowingDownload = false
        if (!finishProgressBar || !isShowingProgress) {
            viewAnimator.displayedChild = 2
            return
        }
        val animator = ObjectAnimator.ofInt(
            progressBar,
            "progress",
            progressBar.progress,
            PROGRESS_MAX,
        )
        animator.addListener(
            object : AnimatorListenerAdapter() {
                override fun onAnimationEnd(animator: Animator) {
                    viewAnimator.displayedChild = 2
                }
            },
        )
        animator.duration = PROGRESS_STEP_DURATION.toLong()
        animator.start()
    }

    fun setToLoadingState() {
        // A finished download reloads the message from the database, which lands here. Keep the indicator up through
        // that and the decoding after it, rather than blanking the screen for a moment before the message appears.
        if (!isShowingDownload) {
            viewAnimator.displayedChild = 0
        }
        progressBar.progress = 0
        isShowingProgress = false
    }

    /**
     * Shows that the message is being fetched from the server. How long that takes is unknown, so the bar runs
     * without a position.
     *
     * Only when nothing is shown yet: fetching the rest of a partly downloaded message leaves the part already on
     * screen in place, with its disabled download button saying the rest is on its way.
     */
    fun showDownloadingState() {
        if (viewAnimator.displayedChild != 0) return

        progressBar.isIndeterminate = true
        viewAnimator.displayedChild = 1
        isShowingDownload = true
    }

    /**
     * Takes the indicator down after a download failed, back to the empty state it replaced.
     */
    fun hideDownloadingState() {
        if (!isShowingDownload) return

        isShowingDownload = false
        viewAnimator.displayedChild = 0
    }

    @SuppressLint("ObjectAnimatorBinding")
    fun setLoadingProgress(progress: Int, max: Int) {
        if (!isShowingProgress) {
            // Decryption reports how far it has got, even when it follows a download that could not.
            progressBar.isIndeterminate = false
            isShowingDownload = false
            viewAnimator.displayedChild = 1
            isShowingProgress = true
            return
        }
        val newPosition = (progress / max.toFloat() * PROGRESS_MAX_WITH_MARGIN).toInt()
        val currentPosition = progressBar.progress
        if (newPosition > currentPosition) {
            ObjectAnimator.ofInt(progressBar, "progress", currentPosition, newPosition)
                .setDuration(PROGRESS_STEP_DURATION.toLong()).start()
        } else {
            progressBar.progress = newPosition
        }
    }

    public override fun onSaveInstanceState(): Parcelable {
        val superState = super.onSaveInstanceState()
        val savedState = SavedState(superState)
        savedState.showPicturesButtonClicked = showPicturesButtonClicked
        savedState.showTrackersButtonClicked = showTrackersButtonClicked
        return savedState
    }

    public override fun onRestoreInstanceState(state: Parcelable) {
        val savedState = state as SavedState
        super.onRestoreInstanceState(savedState.superState)
        showPicturesButtonClicked = savedState.showPicturesButtonClicked
        showTrackersButtonClicked = savedState.showTrackersButtonClicked
    }

    fun refreshAttachmentThumbnail(attachment: AttachmentViewInfo) {
        val messageContainerViewCandidate = containerView.getChildAt(0)
        if (messageContainerViewCandidate is MessageContainerView) {
            messageContainerViewCandidate.refreshAttachmentThumbnail(attachment)
        }
    }

    private class SavedState : BaseSavedState {
        var showPicturesButtonClicked = false
        var showTrackersButtonClicked = false

        constructor(superState: Parcelable?) : super(superState)

        private constructor(`in`: Parcel) : super(`in`) {
            showPicturesButtonClicked = `in`.readInt() != 0
            showTrackersButtonClicked = `in`.readInt() != 0
        }

        override fun writeToParcel(out: Parcel, flags: Int) {
            super.writeToParcel(out, flags)
            out.writeInt(if (showPicturesButtonClicked) 1 else 0)
            out.writeInt(if (showTrackersButtonClicked) 1 else 0)
        }

        companion object {
            @JvmField
            val CREATOR: Parcelable.Creator<SavedState?> = object : Parcelable.Creator<SavedState?> {
                override fun createFromParcel(`in`: Parcel): SavedState {
                    return SavedState(`in`)
                }

                override fun newArray(size: Int): Array<SavedState?> {
                    return arrayOfNulls(size)
                }
            }
        }
    }

    companion object {
        const val PROGRESS_MAX = 1000
        const val PROGRESS_MAX_WITH_MARGIN = 950
        const val PROGRESS_STEP_DURATION = 180
    }
}

package com.fsck.k9.view;


import java.util.Collections;
import java.util.List;

import android.content.Context;
import android.content.res.ColorStateList;
import androidx.core.widget.TextViewCompat;
import com.google.android.material.color.MaterialColors;
import android.net.Uri;
import android.os.Build;
import android.text.SpannableStringBuilder;
import android.text.Spanned;
import android.text.style.StrikethroughSpan;
import android.util.AttributeSet;
import android.view.View;
import kotlin.Unit;
import android.view.View.OnClickListener;
import android.view.View.OnLongClickListener;
import android.widget.ImageView;

import java.util.Arrays;
import java.util.Locale;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import android.widget.LinearLayout;
import android.widget.Toast;

import androidx.annotation.DrawableRes;
import androidx.annotation.NonNull;
import androidx.appcompat.widget.PopupMenu;
import androidx.appcompat.widget.TooltipCompat;
import app.k9mail.core.ui.legacy.designsystem.atom.icon.Icons;
import app.k9mail.legacy.di.DI;
import app.k9mail.legacy.message.extractors.PreviewResult.PreviewType;
import com.fsck.k9.FontSizes;
import com.fsck.k9.K9;
import com.fsck.k9.activity.misc.ContactPicture;
import net.thunderbird.core.android.common.contact.ContactRepository;
import com.fsck.k9.contacts.ContactPictureLoader;
import com.fsck.k9.contacts.GravatarLoader;
import com.fsck.k9.ui.messageview.DeliveryAddressExtractor;
import com.fsck.k9.contacts.WebsiteIconLoader;
import com.fsck.k9.contacts.bimi.BimiLogoLoader;
import com.fsck.k9.contacts.bimi.BimiRecordKt;
import com.fsck.k9.contacts.bimi.CachedMark;
import com.fsck.k9.contacts.bimi.MarkTrust;
import com.fsck.k9.mailstore.AuthenticationOutcome;
import com.fsck.k9.mailstore.AuthenticationServerTrust;
import com.fsck.k9.mailstore.SenderAuthenticationKt;
import com.fsck.k9.helper.ClipboardManager;
import com.fsck.k9.helper.MessageHelper;
import com.fsck.k9.mail.Address;
import com.fsck.k9.mail.Message;
import com.fsck.k9.mail.internet.MessageExtractor;
import com.fsck.k9.ui.R;
import com.fsck.k9.ui.helper.BottomBaselineTextView;
import com.fsck.k9.ui.helper.RelativeDateTimeFormatter;
import com.fsck.k9.ui.messageview.DisplayRecipients;
import com.fsck.k9.ui.messageview.DisplayRecipientsExtractor;
import com.fsck.k9.ui.messageview.MessageHeaderClickListener;
import com.fsck.k9.ui.messageview.MessageViewRecipientFormatter;
import com.fsck.k9.ui.messageview.RecipientNamesView;
import com.google.android.material.chip.Chip;
import com.google.android.material.textview.MaterialTextView;
import net.thunderbird.core.android.account.LegacyAccount;
import net.thunderbird.core.android.account.LegacyAccountManager;
import net.thunderbird.core.common.mail.Flag;
import net.thunderbird.core.preference.GeneralSettingsManager;
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListDateTimeFormat;
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListPreferencesManager;
import net.thunderbird.feature.mail.folder.FolderId;
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyAction;
import net.thunderbird.feature.mail.message.reader.api.domain.ReplyActions;
import net.thunderbird.feature.mail.message.reader.api.strategy.ReplyActionStrategy;
import com.fsck.k9.mail.MessageImportance;
import com.fsck.k9.mail.MessageImportanceKt;
import com.fsck.k9.mailstore.LocalMessage;
import com.fsck.k9.message.extractors.RiskyAttachmentsKt;
import com.fsck.k9.message.extractors.SecurityAlertKt;
import com.fsck.k9.message.extractors.SignInLinksKt;
import com.fsck.k9.message.extractors.SignatureDetails;
import com.fsck.k9.message.extractors.TrackingNumber;
import com.fsck.k9.message.extractors.TrackingNumbersKt;
import com.fsck.k9.message.extractors.VerificationCodesKt;
import com.fsck.k9.message.html.DeceptiveLinksKt;
import net.thunderbird.feature.blocklist.BlocklistKind;
import net.thunderbird.feature.blocklist.BlocklistMatch;
import net.thunderbird.feature.blocklist.DomainBlocklist;
import net.thunderbird.feature.impersonation.Impersonation;
import net.thunderbird.feature.impersonation.ImpersonationChecker;
import net.thunderbird.feature.plusaddress.PlusAddressDecisions;
import net.thunderbird.feature.plusaddress.PlusAddressLeak;
import net.thunderbird.feature.plusaddress.PlusAddressLeakChecker;
import net.thunderbird.feature.plusaddress.PlusAddressLookup;
import net.thunderbird.feature.mail.message.classification.api.MessageClass;
import com.fsck.k9.ui.messageview.SecurityNotes;
import com.fsck.k9.ui.messageview.PlusAddressLeakNote;
import com.fsck.k9.ui.messageview.MessageQrCodes;
import com.fsck.k9.ui.messageview.SenderNotes;
import com.fsck.k9.ui.messageview.SignatureContact;
import net.thunderbird.components.core.logging.Logger;
import net.thunderbird.feature.impersonation.FirstTimeSenderChecker;
import net.thunderbird.feature.impersonation.ReplyToChecker;
import net.thunderbird.feature.impersonation.ReplyToMismatch;
import net.thunderbird.feature.impersonation.SenderChecksChange;
import net.thunderbird.feature.impersonation.SenderChecksHistory;
import net.thunderbird.feature.newsletter.StillMailing;
import net.thunderbird.feature.newsletter.UnsubscribeFollowUp;
import net.thunderbird.feature.newsletter.UnsubscribeHistory;
import com.fsck.k9.ui.servercategories.MessageLabels;


public class MessageHeader extends LinearLayout implements OnClickListener, OnLongClickListener {
    private static final int DEFAULT_SUBJECT_LINES = 3;

    private final MessageViewRecipientFormatter recipientFormatter = DI.get(MessageViewRecipientFormatter.class);
    private final MessageListPreferencesManager messageListPreferencesManager =
        DI.get(MessageListPreferencesManager.class);
    private final ReplyActionStrategy<LegacyAccount, Message> replyActionStrategy = DI.get(ReplyActionStrategy.class);
    private final MessageHelper messageHelper = DI.get(MessageHelper.class);
    private final AuthenticationServerTrust authenticationServerTrust = DI.get(AuthenticationServerTrust.class);
    private final MessageExtractor messageExtractor = DI.get(MessageExtractor.class);
    private final Logger logger = DI.get(Logger.class);

    /**
     * The account of the message on screen, whose server is the one whose verdict on the sender is believed.
     */
    private String accountUuid;
    private final FontSizes fontSizes = K9.getFontSizes();

    private Chip accountNameView;
    private BottomBaselineTextView subjectView;
    private ImageView starView;
    private ImageView contactPictureView;
    private MaterialTextView markVerificationView;
    private MaterialTextView deliveredToView;
    private MaterialTextView labelsView;
    private MessageImportance importance = MessageImportance.NORMAL;
    private boolean serverCategoriesEditable = false;

    /**
     * One thread: these lookups are cached and infrequent, and serialising them keeps a burst of header
     * rebuilds from starting a pile of threads.
     */
    private static final ExecutorService markVerificationExecutor = Executors.newSingleThreadExecutor();

    private String currentSenderDomain;
    private MaterialTextView impersonationWarningView;
    private MaterialTextView blocklistNoteView;
    private MaterialTextView plusAddressLeakView;
    private MaterialTextView claimsFromYouView;
    private MaterialTextView securityAlertView;
    private MaterialTextView riskyAttachmentView;
    private MaterialTextView breachNoticeView;
    private MaterialTextView qrCodeLinkView;
    private MaterialTextView replyToWarningView;
    private MaterialTextView senderChecksChangedView;
    private MaterialTextView stillMailingView;
    private MaterialTextView firstTimeSenderView;
    private String currentSenderNotesCheck;
    /** The sender and recipients last checked for a plus address leak, so a late answer for another is dropped. */
    private String currentPlusAddressCheck;
    private MaterialTextView verificationCodeView;
    private MaterialTextView signInLinkView;
    private MaterialTextView trackingNumberView;
    private MaterialTextView signatureDetailsView;
    private String currentImpersonationSender;
    /** Whether the sender was checked and found not to impersonate anyone or be threat-listed. */
    private boolean isSenderCleared;
    private String currentSenderAddress;
    private boolean isSenderThreatListed;
    /** The sign-in link in the message shown, offered once the sender is cleared. */
    private String signInLink;
    private SignatureDetails signatureDetails;
    private String signatureSenderName;
    /** The message whose body is being read for links, so a late answer for another one is dropped. */
    private Message bodyLinksMessage;
    private MaterialTextView fromView;
    private ImageView cryptoStatusIcon;
    private RecipientNamesView recipientNamesView;
    private MaterialTextView dateView;
    private ImageView menuPrimaryActionView;
    private View attachmentSummaryContainer;
    private MaterialTextView attachmentSummaryText;
    private MaterialTextView viewAllAttachmentsButton;

    private RelativeDateTimeFormatter relativeDateTimeFormatter;

    private MessageHeaderClickListener messageHeaderClickListener;
    private ReplyActions replyActions;


    public MessageHeader(Context context, AttributeSet attrs) {
        super(context, attrs);

        if (!isInEditMode()) {
            relativeDateTimeFormatter = DI.get(RelativeDateTimeFormatter.class);
        }
    }

    @Override
    protected void onFinishInflate() {
        super.onFinishInflate();

        accountNameView = findViewById(R.id.account_name);
        subjectView = findViewById(R.id.subject);
        starView = findViewById(R.id.flagged);
        contactPictureView = findViewById(R.id.contact_picture);
        markVerificationView = findViewById(R.id.mark_verification);
        impersonationWarningView = findViewById(R.id.impersonation_warning);
        blocklistNoteView = findViewById(R.id.blocklist_note);
        plusAddressLeakView = findViewById(R.id.plus_address_leak);
        claimsFromYouView = findViewById(R.id.claims_from_you);
        securityAlertView = findViewById(R.id.security_alert_note);
        riskyAttachmentView = findViewById(R.id.risky_attachment_note);
        breachNoticeView = findViewById(R.id.breach_notice);
        qrCodeLinkView = findViewById(R.id.qr_code_link);
        replyToWarningView = findViewById(R.id.reply_to_warning);
        senderChecksChangedView = findViewById(R.id.sender_checks_changed);
        stillMailingView = findViewById(R.id.still_mailing);
        firstTimeSenderView = findViewById(R.id.first_time_sender);
        verificationCodeView = findViewById(R.id.verification_code);
        signInLinkView = findViewById(R.id.sign_in_link);
        trackingNumberView = findViewById(R.id.tracking_number);
        signatureDetailsView = findViewById(R.id.signature_details);
        deliveredToView = findViewById(R.id.delivered_to);
        labelsView = findViewById(R.id.message_labels);
        labelsView.setOnClickListener(this);
        fromView = findViewById(R.id.from);
        cryptoStatusIcon = findViewById(R.id.crypto_status_icon);
        recipientNamesView = findViewById(R.id.recipients);
        dateView = findViewById(R.id.date);

        fontSizes.setViewTextSize(accountNameView, fontSizes.getMessageViewAccountName());
        fontSizes.setViewTextSize(subjectView, fontSizes.getMessageViewSubject());
        fontSizes.setViewTextSize(dateView, fontSizes.getMessageViewDate());
        fontSizes.setViewTextSize(fromView, fontSizes.getMessageViewSender());

        int recipientTextSize = fontSizes.getMessageViewRecipients();
        if (recipientTextSize != FontSizes.FONT_DEFAULT) {
            recipientNamesView.setTextSize(recipientTextSize);
        }

        subjectView.setOnClickListener(this);
        subjectView.setOnLongClickListener(this);

        menuPrimaryActionView = findViewById(R.id.menu_primary_action);
        menuPrimaryActionView.setOnClickListener(this);

        View menuOverflowView = findViewById(R.id.menu_overflow);
        menuOverflowView.setOnClickListener(this);
        String menuOverflowDescription =
            getContext().getString(androidx.appcompat.R.string.abc_action_menu_overflow_description);
        TooltipCompat.setTooltipText(menuOverflowView, menuOverflowDescription);

        findViewById(R.id.participants_container).setOnClickListener(this);

        attachmentSummaryContainer = findViewById(R.id.attachment_summary_container);
        attachmentSummaryContainer.setOnClickListener(this);
        attachmentSummaryText = findViewById(R.id.attachment_summary_text);
        viewAllAttachmentsButton = findViewById(R.id.view_all_attachments);
        viewAllAttachmentsButton.setOnClickListener(this);
    }

    @Override
    public void onClick(View view) {
        int id = view.getId();
        if (id == R.id.subject) {
            toggleSubjectViewMaxLines();
        } else if (id == R.id.menu_primary_action) {
            performPrimaryReplyAction();
        } else if (id == R.id.menu_overflow) {
            showOverflowMenu(view);
        } else if (id == R.id.message_labels) {
            if (serverCategoriesEditable) {
                messageHeaderClickListener.onMenuItemClick(R.id.server_categories);
            }
        } else if (id == R.id.participants_container) {
            messageHeaderClickListener.onParticipantsContainerClick();
        } else if (id == R.id.view_all_attachments || id == R.id.attachment_summary_container) {
            messageHeaderClickListener.onViewAllAttachmentsClick();
        }
    }

    private void performPrimaryReplyAction() {
        ReplyAction defaultAction = replyActions.getDefaultAction();
        if (defaultAction == null) {
            return;
        }

        switch (defaultAction) {
            case REPLY: {
                messageHeaderClickListener.onMenuItemClick(R.id.reply);
                break;
            }
            case REPLY_ALL: {
                messageHeaderClickListener.onMenuItemClick(R.id.reply_all);
                break;
            }
            default: {
                throw new IllegalStateException("Unknown reply action: " + defaultAction);
            }
        }
    }

    private void showOverflowMenu(View view) {
        PopupMenu popupMenu = new PopupMenu(getContext(), view);
        popupMenu.setOnMenuItemClickListener(item -> {
            messageHeaderClickListener.onMenuItemClick(item.getItemId());
            return true;
        });
        popupMenu.inflate(R.menu.single_message_options);
        setAdditionalReplyActions(popupMenu);
        popupMenu.show();
    }

    @Override
    public boolean onLongClick(View view) {
        int id = view.getId();

        if (id == R.id.subject) {
            onAddSubjectToClipboard(subjectView.getText().toString());
        }

        return true;
    }

    private void toggleSubjectViewMaxLines() {
        if (subjectView.getMaxLines() == DEFAULT_SUBJECT_LINES) {
            subjectView.setMaxLines(Integer.MAX_VALUE);
        } else {
            subjectView.setMaxLines(DEFAULT_SUBJECT_LINES);
        }
    }

    private void onAddSubjectToClipboard(String subject) {
        ClipboardManager clipboardManager = DI.get(ClipboardManager.class);
        clipboardManager.setText("subject", subject);

        Toast.makeText(getContext(), createMessageForSubject(), Toast.LENGTH_LONG).show();
    }

    /**
     * Says which of the reader's addresses the message arrived on, when it was not the usual one.
     *
     * Silent for ordinary mail, so the line is a signal rather than a permanent label: seeing it at all means
     * this message came in by a plus address, an alias or a forward.
     */
    private void showDeliveryAddress(Message message, LegacyAccount account) {
        String deliveryAddress = DeliveryAddressExtractor.INSTANCE.extractDeliveryAddress(message, account);

        if (deliveryAddress == null) {
            deliveredToView.setVisibility(View.GONE);
        } else {
            deliveredToView.setText(getContext().getString(R.string.message_view_delivered_to, deliveryAddress));
            deliveredToView.setVisibility(View.VISIBLE);
        }
    }

    /**
     * Says when the message came on one of the reader's plus addresses from a sender it was not given to, which
     * means that sender got the address from the one it was given to.
     *
     * Worked out off the main thread, because the first check after a while reads stored mail, and only shown if the
     * header still shows the same message by the time the answer arrives.
     */
    private void showPlusAddressLeak(Message message, LegacyAccount account, Address fromAddress) {
        plusAddressLeakView.setVisibility(View.GONE);
        plusAddressLeakView.setOnClickListener(null);
        currentPlusAddressCheck = null;

        if (fromAddress == null || fromAddress.getAddress() == null) {
            return;
        }

        String senderAddress = fromAddress.getAddress();
        List<String> recipients = PlusAddressLeakNote.recipientsOf(message, account);
        String check = senderAddress + "\n" + recipients;
        currentPlusAddressCheck = check;

        markVerificationExecutor.execute(() -> {
            PlusAddressLeak leak = DI.get(PlusAddressLeakChecker.class).check(recipients, senderAddress);
            if (leak == null) {
                return;
            }

            post(() -> {
                if (!check.equals(currentPlusAddressCheck)) {
                    return;
                }
                plusAddressLeakView.setText(PlusAddressLeakNote.text(getContext(), leak));
                plusAddressLeakView.setOnClickListener(view -> PlusAddressLeakNote.showDialog(
                    getContext(),
                    leak,
                    DI.get(PlusAddressDecisions.class),
                    () -> plusAddressLeakView.setVisibility(View.GONE)
                ));
                plusAddressLeakView.setVisibility(View.VISIBLE);
            });
        });
    }

    /**
     * Says what the sender's history and the message's Reply-To tell: that replies would go to another domain, that
     * the sender's mail always passed the sender checks and this one did not, that the sender kept mailing after the
     * reader unsubscribed, or that this is the first mail from the address.
     *
     * Mailing lists get none of the Reply-To, sender check or first-mail notes: lists set their own Reply-To, rewrite
     * the messages they pass on, and newsletters come from new addresses all the time. The first-mail note is left out when the unsubscribe one is shown, which
     * says more. Worked out off the main thread, because each may read stored mail, and only shown if the header still
     * shows the same message by the time the answer arrives.
     */
    private void showSenderNotes(Message message, LegacyAccount account, Address fromAddress) {
        replyToWarningView.setVisibility(View.GONE);
        senderChecksChangedView.setVisibility(View.GONE);
        stillMailingView.setVisibility(View.GONE);
        stillMailingView.setOnClickListener(null);
        firstTimeSenderView.setVisibility(View.GONE);
        currentSenderNotesCheck = null;

        if (fromAddress == null || fromAddress.getAddress() == null || account.isAnIdentity(fromAddress)) {
            return;
        }

        String senderAddress = fromAddress.getAddress();
        boolean isMailingList = SenderNotes.isMailingList(message);
        List<String> replyTo = SenderNotes.replyToAddresses(message);
        List<String> authenticationResults = authenticationResults(message);
        String accountId = accountUuid;
        Long receivedAt = SenderNotes.receivedAt(message);
        FolderId spamFolderId = account.getSpamFolderId();
        boolean canMarkSpam = spamFolderId != null && !(message instanceof LocalMessage &&
                spamFolderId.equals(((LocalMessage) message).getFolder().getFolderId()));
        String check = message.getUid() + "\n" + senderAddress + "\n" + replyTo;
        currentSenderNotesCheck = check;

        markVerificationExecutor.execute(() -> {
            ReplyToMismatch mismatch = isMailingList ? null :
                    DI.get(ReplyToChecker.class).check(senderAddress, replyTo);
            SenderChecksChange checksChange = isMailingList ? null :
                    DI.get(SenderChecksHistory.class).checksChanged(accountId, senderAddress, authenticationResults);
            StillMailing stillMailing = receivedAt == null ? null :
                    DI.get(UnsubscribeFollowUp.class).check(senderAddress, receivedAt);
            boolean isFirstMail = !isMailingList && stillMailing == null &&
                    DI.get(FirstTimeSenderChecker.class).isFirstMail(senderAddress);
            if (mismatch == null && checksChange == null && stillMailing == null && !isFirstMail) {
                return;
            }

            post(() -> {
                if (!check.equals(currentSenderNotesCheck)) {
                    return;
                }
                if (mismatch != null) {
                    replyToWarningView.setText(SenderNotes.replyToText(getContext(), mismatch));
                    replyToWarningView.setVisibility(View.VISIBLE);
                }
                if (checksChange != null) {
                    senderChecksChangedView.setText(SenderNotes.senderChecksChangedText(getContext(), checksChange));
                    senderChecksChangedView.setVisibility(View.VISIBLE);
                }
                if (stillMailing != null) {
                    showStillMailing(stillMailing, canMarkSpam);
                }
                firstTimeSenderView.setVisibility(isFirstMail ? View.VISIBLE : View.GONE);
            });
        });
    }

    /**
     * Warns when the message shows one of the reader's own addresses, in any account, as its sender, and the account's
     * server found it was not sent from there.
     */
    private void showClaimsFromYou(Message message, Address fromAddress) {
        claimsFromYouView.setVisibility(View.GONE);
        if (fromAddress == null || fromAddress.getAddress() == null) {
            return;
        }

        boolean isOwnAddress = false;
        for (LegacyAccount ownAccount : DI.get(LegacyAccountManager.class).findAll()) {
            if (ownAccount.isAnIdentity(fromAddress)) {
                isOwnAddress = true;
                break;
            }
        }

        String senderAddress = fromAddress.getAddress();
        if (SenderNotes.claimsToBeFromReader(isOwnAddress, senderAddress, authenticationResults(message),
                trustedServerId())) {
            claimsFromYouView.setText(getContext().getString(R.string.message_view_claims_from_you,
                    SenderAuthenticationKt.senderDomainOf(senderAddress)));
            claimsFromYouView.setVisibility(View.VISIBLE);
        }
    }

    /**
     * Says what a service's security alert is about and that the site is safer reached directly than through the
     * mail; warns instead when the alert failed its sender's check.
     */
    private void showSecurityAlert(Message message, Address fromAddress) {
        SecurityNotes.Note note = SecurityNotes.securityAlertNote(getContext(), message,
                fromAddress != null ? fromAddress.getAddress() : null, authenticationResults(message),
                trustedServerId());
        if (note == null) {
            securityAlertView.setVisibility(View.GONE);
            return;
        }

        int color = MaterialColors.getColor(securityAlertView, note.isWarning
                ? androidx.appcompat.R.attr.colorError : com.google.android.material.R.attr.colorOnSurfaceVariant);
        securityAlertView.setTextColor(color);
        securityAlertView.setCompoundDrawablesRelativeWithIntrinsicBounds(
                note.isWarning ? Icons.Outlined.INSTANCE.getWarning() : Icons.Outlined.INSTANCE.getSecurity(), 0, 0, 0);
        TextViewCompat.setCompoundDrawableTintList(securityAlertView, ColorStateList.valueOf(color));
        securityAlertView.setText(note.text);
        securityAlertView.setVisibility(View.VISIBLE);
    }

    private void showStillMailing(StillMailing stillMailing, boolean canMarkSpam) {
        stillMailingView.setText(SenderNotes.stillMailingText(getContext(), stillMailing, System.currentTimeMillis()));
        stillMailingView.setOnClickListener(view -> SenderNotes.showStillMailingDialog(
            getContext(),
            stillMailing,
            DI.get(UnsubscribeHistory.class),
            canMarkSpam ? () -> onHeaderAction(R.id.spam) : null,
            () -> onHeaderAction(R.id.all_mail_from_sender),
            () -> stillMailingView.setVisibility(View.GONE)
        ));
        stillMailingView.setVisibility(View.VISIBLE);
    }

    private void onHeaderAction(int itemId) {
        if (messageHeaderClickListener != null) {
            messageHeaderClickListener.onMenuItemClick(itemId);
        }
    }

    /**
     * Warns when the sender looks like someone they are not: a name the reader knows on a stranger's address, a
     * domain dressed up as one the reader gets verified mail from, an address written into the display name.
     *
     * Worked out off the main thread, because the first check after a while reads who the reader knows from stored
     * mail, and only shown if the header still shows the same sender by the time the answer arrives.
     */
    /**
     * Says when the sender's domain is on the blocklist the user chose. Only said: it neither hides the message nor
     * stops anything in it from working. A threat list match is shown like the impersonation warning; one on the
     * general list, which holds plenty of ordinary mailing domains, more quietly.
     *
     * A From address can name any domain, so when it is not listed the domains the server verified the message really
     * came through are checked too - against the threat list only, since the general lists hold many of the bounce
     * domains bulk mail is sent from.
     *
     * @return whether the sender or a domain the message came through is on the threat list.
     */
    private boolean showBlocklistNote(Message message, Address fromAddress) {
        blocklistNoteView.setVisibility(View.GONE);
        DomainBlocklist blocklist = DI.get(DomainBlocklist.class);

        BlocklistMatch match = null;
        boolean isFromAddress = true;
        if (fromAddress != null && fromAddress.getAddress() != null) {
            match = blocklist.match(fromAddress.getAddress());
        }
        if (match == null) {
            isFromAddress = false;
            for (String domain : SenderAuthenticationKt.authenticatedSendingDomains(
                    authenticationResults(message), trustedServerId())) {
                BlocklistMatch sendingMatch = blocklist.match(domain);
                if (sendingMatch != null && sendingMatch.getKind() == BlocklistKind.THREAT) {
                    match = sendingMatch;
                    break;
                }
            }
        }
        if (match == null) {
            return false;
        }

        boolean isThreat = match.getKind() == BlocklistKind.THREAT;
        int color = MaterialColors.getColor(blocklistNoteView,
                isThreat ? androidx.appcompat.R.attr.colorError : com.google.android.material.R.attr.colorOnSurfaceVariant);
        blocklistNoteView.setTextColor(color);
        blocklistNoteView.setCompoundDrawablesRelativeWithIntrinsicBounds(
                isThreat ? Icons.Outlined.INSTANCE.getReport() : Icons.Outlined.INSTANCE.getBlock(), 0, 0, 0);
        TextViewCompat.setCompoundDrawableTintList(blocklistNoteView, ColorStateList.valueOf(color));
        blocklistNoteView.setText(isFromAddress
                ? BlocklistNotes.senderBlocklistNote(getContext(), match)
                : BlocklistNotes.sendingDomainBlocklistNote(getContext(), match));
        blocklistNoteView.setVisibility(View.VISIBLE);
        return isThreat;
    }

    /**
     * Also offers the message's one-time code for copying, once the sender is found not to impersonate anyone: a
     * lookalike's code is not something to have one tap from being pasted.
     *
     * @param verificationCode the message's code, or {@code null} when it has none or its sender is threat-listed.
     */
    private void showImpersonationWarning(Address fromAddress, String verificationCode) {
        impersonationWarningView.setVisibility(View.GONE);
        verificationCodeView.setVisibility(View.GONE);
        signInLinkView.setVisibility(View.GONE);
        currentImpersonationSender = null;
        currentSenderAddress = null;
        isSenderCleared = false;

        if (fromAddress == null || fromAddress.getAddress() == null) {
            return;
        }

        String address = fromAddress.getAddress();
        String name = fromAddress.getPersonal();
        String sender = name + "\n" + address;
        currentImpersonationSender = sender;
        currentSenderAddress = address;

        markVerificationExecutor.execute(() -> {
            Impersonation impersonation = DI.get(ImpersonationChecker.class).check(name, address);
            if (impersonation == null) {
                post(() -> {
                    if (sender.equals(currentImpersonationSender)) {
                        if (verificationCode != null) {
                            showVerificationCode(verificationCode);
                        }
                        isSenderCleared = true;
                        updateSignInLinkView();
                        updateSignatureDetailsView();
                    }
                });
                return;
            }

            String warning = impersonationWarning(impersonation);
            post(() -> {
                if (sender.equals(currentImpersonationSender)) {
                    impersonationWarningView.setText(warning);
                    impersonationWarningView.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private static String findVerificationCode(Message message) {
        String preview = null;
        if (message instanceof LocalMessage && ((LocalMessage) message).getPreviewType() == PreviewType.TEXT) {
            preview = ((LocalMessage) message).getPreview();
        }
        return VerificationCodesKt.findVerificationCode(message.getSubject(), preview);
    }

    private void showVerificationCode(String code) {
        Context context = getContext();
        verificationCodeView.setText(context.getString(R.string.message_view_copy_code, code));
        verificationCodeView.setOnClickListener(view -> {
            DI.get(ClipboardManager.class).setSensitiveText(context.getString(R.string.notification_code_copied), code);
            // Android 13 and later confirm the copy themselves.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
                Toast.makeText(context, R.string.notification_code_copied, Toast.LENGTH_SHORT).show();
            }
        });
        verificationCodeView.setVisibility(View.VISIBLE);
    }

    /**
     * Reads the shown message's body for a sign-in link and a parcel tracking number, off the main thread, and
     * offers what it finds under the sender. Called once the body has been loaded, which the header itself is
     * shown before.
     *
     * The sign-in link waits for the sender to be cleared, like the code; the tracking number goes to the
     * carrier's own page, built here, so it is offered whoever sent the mail.
     */
    public void showBodyLinks(Message message) {
        bodyLinksMessage = message;
        signInLink = null;
        signatureDetails = null;
        signInLinkView.setVisibility(View.GONE);
        trackingNumberView.setVisibility(View.GONE);
        signatureDetailsView.setVisibility(View.GONE);
        qrCodeLinkView.setVisibility(View.GONE);
        riskyAttachmentView.setVisibility(View.GONE);
        breachNoticeView.setVisibility(View.GONE);

        Address[] from = message.getFrom();
        String senderAddress = from != null && from.length > 0 ? from[0].getAddress() : null;
        boolean isNewsletter = message instanceof LocalMessage &&
                ((LocalMessage) message).getClassification() == MessageClass.NEWSLETTER;
        boolean mayShowBreachNotice = senderAddress != null && SecurityNotes.mayShowBreachNotice(senderAddress,
                authenticationResults(message), trustedServerId());
        boolean mayOfferContact = SignatureContact.mayOffer(message, isOwnAddress(from),
                authenticationResults(message), trustedServerId());
        String senderName = from != null && from.length > 0 ? from[0].getPersonal() : null;

        markVerificationExecutor.execute(() -> {
            String riskyAttachments = SecurityNotes.riskyAttachmentsText(getContext(),
                    RiskyAttachmentsKt.findRiskyAttachments(message, messageExtractor, logger));
            String breachNotice = null;
            if (mayShowBreachNotice &&
                    SecurityAlertKt.findBreachNotice(message, message.getSubject(), isNewsletter,
                            messageExtractor)) {
                breachNotice = SecurityNotes.breachNoticeText(getContext(), senderAddress,
                        DI.get(PlusAddressLookup.class).addressesGivenTo(senderAddress));
            }
            String breachNoticeText = breachNotice;
            String qrLink = MessageQrCodes.findQrLink(message, logger);
            String link = SignInLinksKt.findSignInLink(message, message.getSubject(), messageExtractor);
            TrackingNumber trackingNumber = TrackingNumbersKt.findTrackingNumber(message, message.getSubject(),
                    messageExtractor);
            SignatureDetails details = mayOfferContact ? SignatureContact.findDetails(message, messageExtractor) : null;
            String linkHost = link != null ? DeceptiveLinksKt.hostOf(link) : null;
            boolean isThreatListedLink = linkHost != null && isThreatListed(linkHost);
            String offeredLink = linkHost != null && !isThreatListedLink ? link : null;

            post(() -> {
                if (message != bodyLinksMessage) {
                    return;
                }
                signInLink = offeredLink;
                updateSignInLinkView();
                signatureDetails = details;
                signatureSenderName = senderName;
                updateSignatureDetailsView();
                showTrackingNumber(trackingNumber);
                showQrCodeLink(qrLink);
                showIfAny(riskyAttachmentView, riskyAttachments);
                showIfAny(breachNoticeView, breachNoticeText);
                if (breachNoticeText != null) {
                    // A notice titled as a security alert says more as a breach notice than as both.
                    securityAlertView.setVisibility(View.GONE);
                }
            });
        });
    }

    private static void showIfAny(MaterialTextView view, String text) {
        view.setText(text);
        view.setVisibility(text != null ? View.VISIBLE : View.GONE);
    }

    private static boolean isThreatListed(String host) {
        BlocklistMatch match = DI.get(DomainBlocklist.class).match(host);
        return match != null && match.getKind() == BlocklistKind.THREAT;
    }

    /**
     * Offers the sender's signature details for the contacts, once the impersonation check has cleared the sender:
     * a lookalike's phone number is not one to save.
     */
    private void updateSignatureDetailsView() {
        if (signatureDetails == null || !isSenderCleared || isSenderThreatListed || currentSenderAddress == null) {
            signatureDetailsView.setVisibility(View.GONE);
            return;
        }

        SignatureDetails details = signatureDetails;
        String name = signatureSenderName;
        String address = currentSenderAddress;
        signatureDetailsView.setText(SignatureContact.text(getContext(), details));
        signatureDetailsView.setOnClickListener(view ->
                SignatureContact.addToContacts(getContext(), name, address, details));
        signatureDetailsView.setVisibility(View.VISIBLE);
    }

    private boolean isOwnAddress(Address[] from) {
        if (from == null || from.length == 0) {
            return false;
        }
        for (LegacyAccount ownAccount : DI.get(LegacyAccountManager.class).findAll()) {
            if (ownAccount.isAnIdentity(from[0])) {
                return true;
            }
        }
        return false;
    }

    private void updateSignInLinkView() {
        if (signInLink == null || !isSenderCleared || isSenderThreatListed) {
            signInLinkView.setVisibility(View.GONE);
            return;
        }

        String link = signInLink;
        String senderAddress = currentSenderAddress;
        signInLinkView.setText(R.string.message_view_open_sign_in_link);
        signInLinkView.setOnClickListener(view -> openThroughLinkCheck(link, senderAddress));
        signInLinkView.setVisibility(View.VISIBLE);
    }

    /**
     * Offers the link a QR code in the message's pictures holds, through the link check: a link in a picture is
     * otherwise opened by scanning it with a phone, past every check the app makes on links.
     */
    private void showQrCodeLink(String qrLink) {
        String host = qrLink != null ? DeceptiveLinksKt.hostOf(qrLink) : null;
        if (host == null) {
            qrCodeLinkView.setVisibility(View.GONE);
            return;
        }

        String senderAddress = currentSenderAddress;
        qrCodeLinkView.setText(getContext().getString(R.string.message_view_qr_code_link, host));
        qrCodeLinkView.setOnClickListener(view -> openThroughLinkCheck(qrLink, senderAddress));
        qrCodeLinkView.setVisibility(View.VISIBLE);
    }

    private void showTrackingNumber(TrackingNumber trackingNumber) {
        if (trackingNumber == null) {
            trackingNumberView.setVisibility(View.GONE);
            return;
        }

        trackingNumberView.setText(getContext().getString(R.string.message_view_track_package,
            trackingNumber.getCarrier().getDisplayName(), trackingNumber.getNumber()));
        trackingNumberView.setOnClickListener(view -> openTrackingPage(trackingNumber.getUrl()));
        trackingNumberView.setVisibility(View.VISIBLE);
    }

    /**
     * The tracking page is built here, on the carrier's own site, so it opens without the link check.
     */
    private void openTrackingPage(String url) {
        if (!DI.get(LinkConfirmation.class).openTrackingPage(getContext(), url)) {
            openThroughLinkCheck(url, null);
        }
    }

    private void openThroughLinkCheck(String link, String senderAddress) {
        DI.get(LinkConfirmation.class).confirmAndOpen(getContext(), Uri.parse(link), null, null, senderAddress,
            () -> Unit.INSTANCE);
    }

    private String impersonationWarning(Impersonation impersonation) {
        Context context = getContext();

        if (impersonation instanceof Impersonation.AddressInName) {
            Impersonation.AddressInName addressInName = (Impersonation.AddressInName) impersonation;
            return context.getString(R.string.message_view_impersonation_named_elsewhere,
                oneLine(addressInName.getNamedAddress()), oneLine(addressInName.getSenderDomain()));
        } else if (impersonation instanceof Impersonation.DomainInName) {
            Impersonation.DomainInName domainInName = (Impersonation.DomainInName) impersonation;
            return context.getString(R.string.message_view_impersonation_named_elsewhere,
                oneLine(domainInName.getNamedDomain()), oneLine(domainInName.getSenderDomain()));
        } else if (impersonation instanceof Impersonation.LookalikeDomain) {
            Impersonation.LookalikeDomain lookalike = (Impersonation.LookalikeDomain) impersonation;
            return context.getString(R.string.message_view_impersonation_lookalike_domain,
                oneLine(lookalike.getSenderDomain()), oneLine(lookalike.getKnownDomain()));
        } else if (impersonation instanceof Impersonation.MixedScriptDomain) {
            Impersonation.MixedScriptDomain mixedScript = (Impersonation.MixedScriptDomain) impersonation;
            return context.getString(R.string.message_view_impersonation_mixed_script,
                oneLine(mixedScript.getSenderDomain()));
        } else {
            Impersonation.KnownName knownName = (Impersonation.KnownName) impersonation;
            return context.getString(R.string.message_view_impersonation_known_name,
                oneLine(knownName.getSenderAddress()));
        }
    }

    /**
     * What the sender wrote, without the invisible direction marks that can make text display as something else.
     */
    private static String oneLine(String text) {
        return text.replaceAll("\\p{Cf}", "").replaceAll("\\s+", " ").trim();
    }

    /**
     * Says which verification the sender logo carries, once it is known.
     *
     * The badge on the avatar is small and symbolic; a reader deciding whether to trust a message deserves
     * the claim in words. Looked up off the main thread and only for mail that passed DMARC, because that is
     * the same gate the logo itself is behind.
     *
     * With the sender authentication setting on, the one-word caption is replaced by the picture's source and
     * the checks the receiving server reported - see {@link #showSenderAuthentication}.
     */
    private void showMarkVerification(Address fromAddress, boolean isSenderAuthenticated, Message message) {
        markVerificationView.setVisibility(View.GONE);
        currentSenderDomain = null;

        String domain = senderDomain(fromAddress);
        if (domain == null) {
            return;
        }

        if (isSenderAuthenticationVisible()) {
            showSenderAuthentication(fromAddress, domain, isSenderAuthenticated, message);
            return;
        }

        if (!isSenderAuthenticated) {
            return;
        }

        currentSenderDomain = domain;
        markVerificationExecutor.execute(() -> {
            Integer label = labelForDomain(domain);
            if (label == null) {
                return;
            }

            // The header is recycled between messages, so the answer is only applied if it is still the
            // sender being shown by the time it arrives.
            post(() -> {
                if (domain.equals(currentSenderDomain)) {
                    markVerificationView.setText(label);
                    markVerificationView.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    /**
     * Spells out where the picture beside the sender came from and what the receiving server said it checked,
     * as one line of the shape "Gravatar, DKIM, SPF, DMARC" with a line through anything that did not pass.
     *
     * The one-word caption says how much a logo is worth but not why, and for the weakest tier - a picture
     * anyone can publish - that is exactly the message where the reader most needs the working shown. A check
     * is struck through when the server reported a failure and also when it passed for a domain unrelated to
     * the one in From, because a pass that did not line up is how a lookalike sender collects green ticks.
     *
     * Nothing is shown when no server reported anything: that is not the same as everything failing, and
     * three struck-through checks would say it was.
     */
    private void showSenderAuthentication(Address fromAddress, String domain, boolean isSenderAuthenticated,
        Message message) {
        List<AuthenticationOutcome> outcomes =
            SenderAuthenticationKt.authenticationOutcomes(authenticationResults(message), domain, trustedServerId());
        if (outcomes.isEmpty()) {
            return;
        }

        String address = fromAddress.getAddress();
        currentSenderDomain = domain;

        markVerificationExecutor.execute(() -> {
            Integer source = sourceLabel(domain, address, isSenderAuthenticated);

            post(() -> {
                if (domain.equals(currentSenderDomain)) {
                    markVerificationView.setText(authenticationLine(source, outcomes));
                    markVerificationView.setVisibility(View.VISIBLE);
                }
            });
        });
    }

    private CharSequence authenticationLine(Integer source, List<AuthenticationOutcome> outcomes) {
        SpannableStringBuilder line = new SpannableStringBuilder();
        String separator = getContext().getString(R.string.message_view_mark_separator);

        if (source != null) {
            line.append(getContext().getString(source));
        }

        for (AuthenticationOutcome outcome : outcomes) {
            if (line.length() > 0) {
                line.append(separator);
            }

            int start = line.length();
            line.append(outcome.getMethod().getLabel());

            if (!outcome.getPassed()) {
                line.setSpan(new StrikethroughSpan(), start, line.length(), Spanned.SPAN_EXCLUSIVE_EXCLUSIVE);
            }
        }

        return line;
    }

    /**
     * @return what the picture beside this sender actually is, or null when it is the drawn initial, which
     *   claims nothing and needs no name.
     *
     * Asked in the same order the picture itself is chosen, and behind the same DMARC gate, so the name matches
     * what is on screen. Without the gate a message merely claiming a domain would be captioned with that
     * domain's verified mark - and looking the mark up would send a lookup for a domain the sender never proved.
     */
    private Integer sourceLabel(String domain, String address, boolean isSenderAuthenticated) {
        if (address != null && DI.get(ContactRepository.class).getPhotoUri(address) != null) {
            return R.string.message_view_mark_source_contact_photo;
        }

        if (isSenderAuthenticated) {
            CachedMark mark = DI.get(BimiLogoLoader.class).markFor(domain, BimiRecordKt.BIMI_DEFAULT_SELECTOR, true);
            if (mark != null) {
                return sourceLabelFor(mark.getTrust());
            }
        }

        if (address != null && DI.get(GravatarLoader.class).hasCachedGravatarFor(address)) {
            return R.string.message_view_mark_source_gravatar;
        }

        if (isSenderAuthenticated && DI.get(WebsiteIconLoader.class).hasCachedIconFor(domain)) {
            return R.string.message_view_mark_source_website_icon;
        }

        return null;
    }

    private int sourceLabelFor(MarkTrust trust) {
        switch (trust) {
            case VERIFIED:
                return R.string.message_view_mark_source_bimi_verified;
            case COMMON:
                return R.string.message_view_mark_source_bimi;
            default:
                return R.string.message_view_mark_source_bimi_unverified;
        }
    }

    private boolean isSenderAuthenticationVisible() {
        return DI.get(GeneralSettingsManager.class)
            .getConfig()
            .getDisplay()
            .getVisualSettings()
            .isMessageViewSenderAuthenticationVisible();
    }

    private String senderDomain(Address fromAddress) {
        if (fromAddress == null) {
            return null;
        }

        String address = fromAddress.getAddress();
        if (address == null) {
            return null;
        }

        int atIndex = address.lastIndexOf('@');
        if (atIndex < 0 || atIndex == address.length() - 1) {
            return null;
        }

        return address.substring(atIndex + 1).toLowerCase(Locale.ROOT);
    }

    /**
     * @return what to call the picture beside this sender, or null when there is nothing to say about it.
     *
     * A website icon only counts if one is already cached, so building the caption never causes a lookup of
     * its own: a caption that went to the network could arrive disagreeing with the picture already drawn.
     */
    private Integer labelForDomain(String domain) {
        CachedMark mark = DI.get(BimiLogoLoader.class).markFor(domain, BimiRecordKt.BIMI_DEFAULT_SELECTOR, true);
        if (mark != null) {
            return labelFor(mark.getTrust());
        }

        if (DI.get(WebsiteIconLoader.class).hasCachedIconFor(domain)) {
            return R.string.message_view_mark_self_asserted;
        }

        return null;
    }

    private int labelFor(MarkTrust trust) {
        switch (trust) {
            case VERIFIED:
                return R.string.message_view_mark_verified;
            case COMMON:
                return R.string.message_view_mark_common;
            default:
                return R.string.message_view_mark_self_asserted;
        }
    }

    /**
     * Whether the receiving server reported that this message passed DMARC.
     *
     * Read from the message in hand rather than from the stored row, because the message view is the one
     * place that already holds the headers. It gates the brand indicator for the same reason it does in the
     * message list: without it a lookalike domain gets a bank's logo drawn beside its mail.
     */
    private boolean isSenderAuthenticated(Message message, Address fromAddress) {
        return SenderAuthenticationKt.hasDmarcPass(authenticationResults(message), senderDomain(fromAddress),
            trustedServerId());
    }

    private String trustedServerId() {
        return accountUuid == null ? null : authenticationServerTrust.trustedServerId(accountUuid);
    }

    private List<String> authenticationResults(Message message) {
        String[] headers = message.getHeader(SenderAuthenticationKt.authenticationResultsHeaderName());

        return headers == null ? Collections.emptyList() : Arrays.asList(headers);
    }

    public String createMessageForSubject() {
        return getResources().getString(R.string.copy_subject_to_clipboard);
    }

    public void setOnFlagListener(OnClickListener listener) {
        starView.setOnClickListener(listener);
    }

    public void populate(final Message message, final LegacyAccount account, boolean showStar,
        boolean showAccountIndicator) {
        accountUuid = account.getId().toString();
        if (showAccountIndicator) {
            accountNameView.setVisibility(View.VISIBLE);
            accountNameView.setText(account.getProfile().getName());
            accountNameView.setChipBackgroundColor(ColorStateList.valueOf(account.getProfile().getColor()));
        } else {
            accountNameView.setVisibility(View.GONE);
        }

        Address fromAddress = null;
        Address[] fromAddresses = message.getFrom();
        if (fromAddresses.length > 0) {
            fromAddress = fromAddresses[0];
        }

        // The header is recycled, and the line below leaves it hidden unless it has something to say, so it
        // is reset here for the paths that never reach it at all.
        markVerificationView.setVisibility(View.GONE);

        if (messageListPreferencesManager.getConfig().isShowContactPicture()) {
            contactPictureView.setVisibility(View.VISIBLE);
            if (fromAddress != null) {
                ContactPictureLoader contactsPictureLoader = ContactPicture.getContactPictureLoader();
                boolean senderAuthenticated = isSenderAuthenticated(message, fromAddress);
                contactsPictureLoader.setContactPicture(contactPictureView, fromAddress, senderAuthenticated);
                showMarkVerification(fromAddress, senderAuthenticated, message);
            } else {
                contactPictureView.setImageResource(Icons.Outlined.AccountCircle);
            }
        } else {
            contactPictureView.setVisibility(View.GONE);
        }

        // Outside the contact-picture branch above: which address a message arrived on has nothing to do with
        // whether sender pictures are switched on.
        showDeliveryAddress(message, account);
        boolean isThreatListed = showBlocklistNote(message, fromAddress);
        isSenderThreatListed = isThreatListed;
        showPlusAddressLeak(message, account, fromAddress);
        showClaimsFromYou(message, fromAddress);
        showSecurityAlert(message, fromAddress);
        showSenderNotes(message, account, fromAddress);
        showImpersonationWarning(fromAddress, isThreatListed ? null : findVerificationCode(message));

        importance = MessageImportanceKt.getImportance(message);
        List<String> serverCategories = message instanceof LocalMessage
            ? ((LocalMessage) message).getServerCategories()
            : Collections.emptyList();
        setServerCategories(serverCategories);

        CharSequence from = messageHelper.getSenderDisplayName(fromAddress);
        fromView.setText(from);

        if (showStar) {
            starView.setVisibility(View.VISIBLE);
            starView.setSelected(message.isSet(Flag.FLAGGED));
        } else {
            starView.setVisibility(View.GONE);
        }

        if (message.getSentDate() != null) {
            dateView.setText(
                relativeDateTimeFormatter.formatDate(
                    message.getSentDate().getTime(),
                    MessageListDateTimeFormat.Contextual
                )
            );
        } else {
            dateView.setText("");
        }

        setRecipientNames(message, account);

        setReplyActions(message, account);

        setVisibility(View.VISIBLE);
    }

    private void setRecipientNames(Message message, LegacyAccount account) {
        DisplayRecipientsExtractor displayRecipientsExtractor = new DisplayRecipientsExtractor(recipientFormatter,
            recipientNamesView.getMaxNumberOfRecipientNames());

        DisplayRecipients displayRecipients = displayRecipientsExtractor.extractDisplayRecipients(message, account);

        recipientNamesView.setRecipients(displayRecipients.getRecipientNames(),
            displayRecipients.getNumberOfRecipients());
    }

    private void setReplyActions(Message message, LegacyAccount account) {
        ReplyActions replyActions = replyActionStrategy.getReplyActions(account, message);
        this.replyActions = replyActions;

        setDefaultReplyAction(replyActions.getDefaultAction());
    }

    private void setDefaultReplyAction(ReplyAction defaultAction) {
        if (defaultAction == null) {
            menuPrimaryActionView.setVisibility(View.GONE);
        } else {
            int replyIconResource = getReplyImageResource(defaultAction);
            menuPrimaryActionView.setImageResource(replyIconResource);

            String replyActionName = getReplyActionName(defaultAction);
            TooltipCompat.setTooltipText(menuPrimaryActionView, replyActionName);

            menuPrimaryActionView.setVisibility(View.VISIBLE);
        }
    }

    @DrawableRes
    private int getReplyImageResource(@NonNull ReplyAction replyAction) {
        switch (replyAction) {
            case REPLY: {
                return Icons.Outlined.Reply;
            }
            case REPLY_ALL: {
                return Icons.Outlined.ReplyAll;
            }
            default: {
                throw new IllegalStateException("Unknown reply action: " + replyAction);
            }
        }
    }

    @NonNull
    private String getReplyActionName(@NonNull ReplyAction replyAction) {
        Context context = getContext();
        switch (replyAction) {
            case REPLY: {
                return context.getString(R.string.reply_action);
            }
            case REPLY_ALL: {
                return context.getString(R.string.reply_all_action);
            }
            default: {
                throw new IllegalStateException("Unknown reply action: " + replyAction);
            }
        }
    }

    private void setAdditionalReplyActions(PopupMenu popupMenu) {
        List<ReplyAction> additionalActions = replyActions.getAdditionalActions();
        if (!additionalActions.contains(ReplyAction.REPLY)) {
            popupMenu.getMenu().removeItem(R.id.reply);
        }
        if (!additionalActions.contains(ReplyAction.REPLY_ALL)) {
            popupMenu.getMenu().removeItem(R.id.reply_all);
        }
    }

    /**
     * Shows the categories the server keeps on the message, beside its importance.
     *
     * Also called when the categories are changed while the message is open, since the message in hand was
     * loaded before the change.
     */
    public void setServerCategories(@NonNull List<String> serverCategories) {
        CharSequence labels = MessageLabels.build(getContext(), importance, serverCategories);
        if (labels == null) {
            labelsView.setVisibility(View.GONE);
            return;
        }

        labelsView.setText(labels);
        labelsView.setVisibility(View.VISIBLE);
    }

    /**
     * Whether tapping the categories lets the user change them, which only an account whose server keeps
     * categories allows.
     */
    public void setServerCategoriesEditable(boolean editable) {
        serverCategoriesEditable = editable;
        labelsView.setClickable(editable);
    }

    public void setSubject(@NonNull String subject) {
        subjectView.setText(subject);
    }

    public void hideCryptoStatus() {
        cryptoStatusIcon.setVisibility(View.GONE);
    }

    public void setCryptoStatusLoading() {
        setCryptoDisplayStatus(MessageCryptoDisplayStatus.LOADING);
    }

    public void setCryptoStatusDisabled() {
        setCryptoDisplayStatus(MessageCryptoDisplayStatus.DISABLED);
    }

    public void setCryptoStatus(MessageCryptoDisplayStatus displayStatus) {
        setCryptoDisplayStatus(displayStatus);
    }

    private void setCryptoDisplayStatus(MessageCryptoDisplayStatus displayStatus) {
        int color = ThemeUtils.getStyledColor(getContext(), displayStatus.getColorAttr());
        cryptoStatusIcon.setEnabled(displayStatus.isEnabled());
        cryptoStatusIcon.setVisibility(View.VISIBLE);
        cryptoStatusIcon.setImageResource(displayStatus.getStatusIconRes());
        cryptoStatusIcon.setColorFilter(color);
    }

    public void setMessageHeaderClickListener(MessageHeaderClickListener messageHeaderClickListener) {
        this.messageHeaderClickListener = messageHeaderClickListener;
    }

    public void setAttachmentSummary(@NonNull String summaryText, @NonNull String viewButtonText) {
        attachmentSummaryText.setText(summaryText);
        viewAllAttachmentsButton.setText(viewButtonText);
        attachmentSummaryContainer.setVisibility(View.VISIBLE);
    }

    public void hideAttachmentSummary() {
        attachmentSummaryContainer.setVisibility(View.GONE);
    }
}

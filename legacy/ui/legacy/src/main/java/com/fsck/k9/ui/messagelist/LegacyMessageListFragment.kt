package com.fsck.k9.ui.messagelist

import android.net.Uri
import com.fsck.k9.ui.base.R as BaseR
import com.fsck.k9.view.LinkConfirmation
import com.fsck.k9.ui.unsubscribe.OneClickUnsubscriber
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.message.classification.api.MessageClass
import net.thunderbird.feature.newsletter.UnsubscribeHistory
import android.app.SearchManager
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.os.SystemClock
import android.view.LayoutInflater
import android.view.Menu
import android.view.MenuInflater
import android.view.MenuItem
import android.view.View
import android.view.ViewGroup
import android.text.InputType
import android.widget.EditText
import android.widget.FrameLayout
import android.widget.Toast
import androidx.activity.result.ActivityResultLauncher
import androidx.annotation.Discouraged
import androidx.annotation.GuardedBy
import androidx.annotation.StringRes
import androidx.appcompat.view.ActionMode
import androidx.appcompat.widget.SearchView
import androidx.compose.animation.animateContentSize
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.onSizeChanged
import androidx.compose.ui.platform.ComposeView
import androidx.coordinatorlayout.widget.CoordinatorLayout
import androidx.core.view.MenuHost
import androidx.core.view.MenuProvider
import androidx.core.view.ViewCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsCompat.Type.systemBars
import androidx.core.view.isGone
import androidx.core.view.isVisible
import androidx.core.view.setPadding
import androidx.core.view.updateLayoutParams
import androidx.core.view.updatePadding
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.setFragmentResultListener
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.lifecycleScope
import androidx.recyclerview.widget.RecyclerView
import androidx.swiperefreshlayout.widget.SwipeRefreshLayout
import app.k9mail.feature.launcher.FeatureLauncherActivity
import app.k9mail.feature.launcher.FeatureLauncherTarget
import app.k9mail.legacy.message.controller.MessageReference
import app.k9mail.legacy.message.controller.MessagingControllerRegistry
import app.k9mail.legacy.message.controller.SimpleMessagingListener
import app.k9mail.legacy.ui.folder.FolderNameFormatter
import app.k9mail.ui.utils.itemtouchhelper.ItemTouchHelper
import app.k9mail.ui.utils.linearlayoutmanager.LinearLayoutManager
import com.fsck.k9.K9
import com.fsck.k9.activity.FolderInfoHolder
import com.fsck.k9.activity.MessageSearchActivity
import com.fsck.k9.activity.misc.ContactPicture
import com.fsck.k9.controller.MessagingControllerWrapper
import com.fsck.k9.controller.UnifiedFolderSynchronizer
import com.fsck.k9.fragment.ConfirmationDialogFragment
import com.fsck.k9.fragment.ConfirmationDialogFragment.ConfirmationDialogFragmentListener
import com.fsck.k9.helper.Utility
import com.fsck.k9.helper.mapToSet
import com.fsck.k9.mail.AuthType
import com.fsck.k9.mailstore.LocalStoreProvider
import com.fsck.k9.preferences.CategoryGroupingStore
import com.fsck.k9.search.getLegacyAccounts
import com.fsck.k9.search.isNewMessages
import com.fsck.k9.search.isUnified
import com.fsck.k9.search.unifiedFolderRole
import com.fsck.k9.ui.BuildConfig
import com.fsck.k9.activity.MessageCompose
import com.fsck.k9.helper.HttpsUnsubscribeUri
import com.fsck.k9.helper.MailtoUnsubscribeUri
import com.fsck.k9.helper.UnsubscribeUri
import com.fsck.k9.mailstore.MessageRepository
import com.fsck.k9.ui.R
import com.fsck.k9.ui.choosefolder.ChooseFolderActivity
import com.fsck.k9.ui.choosefolder.ChooseFolderResultContract
import com.fsck.k9.ui.helper.RelativeDateTimeFormatter
import com.fsck.k9.ui.messagelist.MessageListFragmentBridgeContract.MessageListFragmentListener
import com.fsck.k9.ui.messagelist.MessageListFragmentBridgeContract.MessageListFragmentListener.Companion.MAX_PROGRESS
import com.fsck.k9.ui.messagelist.debug.AuthDebugActions
import com.fsck.k9.ui.messagelist.item.MessageViewHolder
import com.fsck.k9.ui.messageview.LastSelectedFolderStore
import com.google.android.material.floatingactionbutton.FloatingActionButton
import com.google.android.material.snackbar.BaseTransientBottomBar.BaseCallback
import com.google.android.material.snackbar.Snackbar
import com.google.android.material.textview.MaterialTextView
import java.util.concurrent.Future
import kotlin.time.Clock
import kotlinx.collections.immutable.persistentSetOf
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.core.outcome.Outcome
import net.thunderbird.core.android.account.Expunge
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.feature.account.AccountId
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.android.account.SortType
import net.thunderbird.core.android.common.contact.ContactRepository
import net.thunderbird.core.android.common.lifecycle.observe
import net.thunderbird.core.android.network.ConnectivityManager
import net.thunderbird.core.common.action.SwipeAction
import net.thunderbird.core.common.exception.MessagingException
import net.thunderbird.core.common.mail.Flag
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.core.featureflag.keys.GeneratedFeatureFlagKey
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.core.preference.display.visualSettings.message.list.MessageListPreferencesManager
import net.thunderbird.core.preference.display.visualSettings.message.list.DisplayMessageListSettings
import net.thunderbird.core.preference.interaction.InteractionSettings
import net.thunderbird.core.ui.theme.api.FeatureThemeProvider
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.avatar.AvatarMonogramCreator
import net.thunderbird.feature.changelog.internal.ui.RecentChangesContract
import net.thunderbird.feature.changelog.internal.ui.RecentChangesViewModel
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.api.OutboxFolderManager
import net.thunderbird.feature.mail.message.MessageId
import net.thunderbird.feature.mail.message.MessageIdFactory
import net.thunderbird.feature.mail.message.list.domain.DomainContract
import net.thunderbird.feature.mail.message.list.ui.dialog.SetupArchiveFolderDialogFragmentFactory
import net.thunderbird.feature.navigation.changelog.api.ChangeLogMode
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.PinnedFolder
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.PinnedFolderRepository
import net.thunderbird.feature.notification.api.content.InAppNotification
import net.thunderbird.feature.notification.api.content.SentFolderNotFoundNotification
import net.thunderbird.feature.notification.api.ui.InAppNotificationHost
import net.thunderbird.feature.notification.api.ui.action.NotificationAction
import net.thunderbird.feature.notification.api.ui.dialog.ErrorNotificationsDialogFragmentActionListener
import net.thunderbird.feature.notification.api.ui.dialog.ErrorNotificationsDialogFragmentFactory
import net.thunderbird.feature.notification.api.ui.host.DisplayInAppNotificationFlag
import net.thunderbird.feature.notification.api.ui.host.visual.SnackbarVisual
import net.thunderbird.feature.notification.api.ui.style.SnackbarDuration
import net.thunderbird.feature.search.legacy.UnifiedFolderKind
import net.thunderbird.feature.search.legacy.api.MessageSearchField
import net.thunderbird.feature.search.legacy.LocalMessageSearch
import net.thunderbird.feature.search.legacy.SearchAccount
import net.thunderbird.feature.search.legacy.senderSearchAddress
import net.thunderbird.feature.search.legacy.serialization.LocalMessageSearchSerializer
import com.fsck.k9.controller.MailActionHold
import com.fsck.k9.ui.messageview.PinnedFolderMenu
import com.fsck.k9.ui.messageview.moveToTitle
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import org.koin.androidx.viewmodel.ext.android.viewModel
import org.koin.core.parameter.parametersOf
import net.thunderbird.feature.mail.message.list.R as MessageListApiR

const val MAXIMUM_MESSAGE_SORT_OVERRIDES = 3
const val MINIMUM_CLICK_INTERVAL = 200L
const val RECENT_CHANGES_SNACKBAR_DURATION = 10 * 1000

private const val TAG = "BaseMessageListFragment"

/** Space beside the name field of the save search dialog, as the dialog leaves beside its title. */
private const val DIALOG_SIDE_PADDING_DP = 24

@Suppress(
    "LargeClass",
    "TooManyFunctions",
    "CyclomaticComplexMethod",
    "TooGenericExceptionCaught",
    "TooGenericExceptionThrown",
    "SwallowedException",
    "ReturnCount",
    "ForbiddenComment",
)
@Discouraged(
    message = "This class is in maintenance mode. DO NOT introduce any new features in this class. " +
        "Only bugfixes are allowed. New features must be introduced in the new MessageListFragment, " +
        "following the MVI principle.",
)
class LegacyMessageListFragment :
    Fragment(),
    MessageListFragmentBridgeContract,
    ConfirmationDialogFragmentListener,
    MessageListItemActionListener,
    ErrorNotificationsDialogFragmentActionListener {
    val logTag: String = TAG
    override val fragmentActivity: FragmentActivity? get() = activity

    override val legacyViewModel: MessageListViewModel by viewModel()
    private val recentChangesViewModel: RecentChangesViewModel by viewModel()

    private val generalSettingsManager: GeneralSettingsManager by inject()
    private val linkConfirmation: LinkConfirmation by inject()
    private val pinnedFolderRepository: PinnedFolderRepository by inject()
    private val sortTypeToastProvider: SortTypeToastProvider by inject()
    private val messageListPreferencesManager: MessageListPreferencesManager by inject()
    private val categoryGroupingStore: CategoryGroupingStore by inject()
    private val folderNameFormatter: FolderNameFormatter by inject { parametersOf(requireContext()) }
    private val pinnedFolderMenu: PinnedFolderMenu by lazy {
        PinnedFolderMenu(
            pinnedFolderStore = get(),
            remoteFolderQueryRepository = get(),
            folderNameFormatter = folderNameFormatter,
        )
    }
    private val messagingController: MessagingControllerWrapper by inject()
    private val mailActionHold: MailActionHold by inject()
    private val unifiedFolderSynchronizer: UnifiedFolderSynchronizer by inject()
    private val messagingControllerRegistry: MessagingControllerRegistry by inject()
    private val messageRepository: MessageRepository by inject()
    private val oneClickUnsubscriber: OneClickUnsubscriber by inject()
    private val unsubscribeHistory: UnsubscribeHistory by inject()
    private val clock: Clock by inject()
    private val savedSearchStore: SavedSearchStore by inject()

    /**
     * The search as asked, before the chips narrow it; [localSearch] is this with [searchFilters] applied.
     */
    private lateinit var baseSearch: LocalMessageSearch
    private var searchFilters = SearchFilters()

    /**
     * The saved search this list is, when it was opened from the drawer.
     */
    private var savedSearchId: String? = null

    /**
     * Whether the list is the answer to a typed search, which the chips at its top narrow.
     */
    private val isFilterableSearch: Boolean
        get() = baseSearch.isManualSearch && baseSearch.senderSearchAddress == null && !isThreadDisplay
    private val accountManager: LegacyAccountManager by inject()
    private val lastSelectedFolderStore: LastSelectedFolderStore by inject()
    private val connectivityManager: ConnectivityManager by inject()
    private val localStoreProvider: LocalStoreProvider by inject()

    private val setupArchiveFolderDialogFragmentFactory: SetupArchiveFolderDialogFragmentFactory by inject()
    private val buildSwipeActions: DomainContract.UseCase.BuildSwipeActions by inject()
    private val featureFlagProvider: FeatureFlagProvider by inject()
    private val featureThemeProvider: FeatureThemeProvider by inject()
    private val logger: Logger by inject()
    private val outboxFolderManager: OutboxFolderManager by inject()
    private val authDebugActions: AuthDebugActions by inject()
    private val errorNotificationsDialogFragmentFactory: ErrorNotificationsDialogFragmentFactory by inject()

    private val handler = MessageListHandler(this)
    private val activityListener = MessageListActivityListener()
    private val actionModeCallback = ActionModeCallback()

    private val contactRepository: ContactRepository by inject()
    private val avatarMonogramCreator: AvatarMonogramCreator by inject()
    private val relativeDateTimeFormatter: RelativeDateTimeFormatter by inject()

    private val chooseFolderForMoveLauncher: ActivityResultLauncher<ChooseFolderResultContract.Input> =
        registerForActivityResult(ChooseFolderResultContract(ChooseFolderActivity.Action.MOVE)) { result ->
            handleChooseFolderResult(result) { folderId, messages ->
                move(messages, folderId)
            }
        }
    private val chooseFolderForCopyLauncher: ActivityResultLauncher<ChooseFolderResultContract.Input> =
        registerForActivityResult(ChooseFolderResultContract(ChooseFolderActivity.Action.COPY)) { result ->
            handleChooseFolderResult(result) { folderId, messages ->
                copy(messages, folderId)
            }
        }

    private lateinit var fragmentListener: MessageListFragmentListener

    private lateinit var recentChangesSnackbar: Snackbar
    private var coordinatorLayout: CoordinatorLayout? = null
    private var recyclerView: RecyclerView? = null
    private var itemTouchHelper: ItemTouchHelper? = null
    private var swipeRefreshLayout: SwipeRefreshLayout? = null
    private var floatingActionButton: FloatingActionButton? = null
    private var emptyView: View? = null
    private var isShowingUnsyncedFolders = false

    // Updated with each loaded message list. A unified folder of local-only folders, like the outbox, has nothing
    // to sync.
    private var hasRemoteFolders = true

    private lateinit var adapter: MessageListAdapter

    private var searchView: SearchView? = null
    private var initialSearchViewQuery: String? = null
    private var initialSearchViewIconified = true

    private lateinit var accountIds: Array<AccountId>
    private var accounts: List<LegacyAccount> = emptyList()

    private var account: LegacyAccount? = null

    private var currentFolder: FolderInfoHolder? = null
    private var remoteSearchFuture: Future<*>? = null
    private var extraSearchResults: List<String>? = null
    private var threadTitle: String? = null
    private var allAccounts = false
    private var sortType = SortType.SORT_DATE
    private var sortAscending = true
    private var sortDateAscending = false
    private var actionMode: ActionMode? = null
    private var hasConnectivity: Boolean? = null
    private var isShowFloatingActionButton: Boolean = true

    /**
     * Relevant messages for the current context when we have to remember the chosen messages
     * between user interactions (e.g. selecting a folder for move operation).
     */
    private var activeMessages: List<MessageReference>? = null
    private var showingThreadedList = false
    private var isThreadDisplay = false

    /**
     * Bundles the user has opened.
     *
     * Kept in the fragment rather than in the adapter so a reload - new mail arriving, a flag changing - does
     * not silently collapse a group the user is reading.
     */

    /**
     * The last list the loader produced, so toggling a bundle can rebuild the rows without a reload.
     */
    private var currentMessageListItems: List<MessageListItem>? = null
    private var activeMessage: MessageReference? = null
    private var rememberedSelected: Set<MessageListItemKey>? = null
    private var lastMessageClick = 0L

    final override lateinit var localSearch: LocalMessageSearch
        private set
    var isSingleAccountMode = false
        private set
    private var isSingleFolderMode = false
    private var isRemoteSearch = false

    /**
     * How far the server search of a "mail from this sender" list has got; unused by any other list.
     */
    private var senderServerSearch: SenderServerSearchStatus = SenderServerSearchStatus.NotStarted
    private var initialMessageListLoad = true

    private val isUnifiedFoldersView: Boolean
        get() = localSearch.isUnified

    private val isNewMessagesView: Boolean
        get() = localSearch.isNewMessages

    /**
     * `true` after [.onCreate] was executed. Used in [.updateTitle] to
     * make sure we don't access member variables before initialization is complete.
     */
    private var isInitialized = false

    private var error: Error? = null

    private var messageListSwipeCallback: MessageListSwipeCallback? = null
    private val interactionSettings: InteractionSettings
        get() = generalSettingsManager.getConfig().interaction
    private val messageListSettings: DisplayMessageListSettings
        get() = generalSettingsManager.getConfig().display.visualSettings.messageListSettings

    /**
     * Set this to `true` when the fragment should be considered active. When active, the fragment adds its actions to
     * the toolbar. When inactive, the fragment won't add its actions to the toolbar, even it is still visible, e.g. as
     * part of an animation.
     */
    override var isActive: Boolean = false
        set(value) {
            field = value
            resetActionMode()
            invalidateMenu()
            maybeHideFloatingActionButton()
        }

    override fun isSearchViewCollapsed(): Boolean {
        return searchView?.isIconified != false
    }

    override fun expandSearchView() {
        searchView?.isIconified = false
    }

    override val isShowAccountIndicator: Boolean
        get() = isUnifiedFoldersView || !isSingleAccountMode

    override fun onAttach(context: Context) {
        super.onAttach(context)

        fragmentListener = try {
            context as MessageListFragmentListener
        } catch (_: ClassCastException) {
            error("${context.javaClass} must implement MessageListFragmentListener")
        }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        restoreInstanceState(savedInstanceState)
        val error = decodeArguments()
        if (error != null) {
            this.error = error
            return
        }

        legacyViewModel.getMessageListLiveData().observe(this) { messageListInfo: MessageListInfo ->
            setMessageList(messageListInfo)
        }

        adapter = createMessageListAdapter()

        var observedDateTimeFormat = messageListSettings.dateTimeFormat
        generalSettingsManager.getSettingsFlow()
            /**
             * Skips the first emitted item from the settings flow,
             * since initial display settings are taken from fragment state and current preferences.
             */
            .drop(1)
            .onEach { generalSettings ->
                val isThreadedViewEnabled = generalSettings.display.inboxSettings.isThreadedViewEnabled
                if (showingThreadedList != isThreadedViewEnabled) {
                    showingThreadedList = isThreadedViewEnabled
                    loadMessageList(forceUpdate = true)
                }

                val dateTimeFormat = generalSettings.display.visualSettings.messageListSettings.dateTimeFormat
                if (observedDateTimeFormat != dateTimeFormat) {
                    observedDateTimeFormat = dateTimeFormat
                    adapter.refreshFormattedDates()
                }
            }
            .launchIn(lifecycleScope)

        isInitialized = true
    }

    private fun restoreInstanceState(savedInstanceState: Bundle?) {
        if (savedInstanceState == null) {
            activeMessage = MessageReference.parse(requireArguments().getString(ARG_ACTIVE_MESSAGE))
            return
        }

        activeMessages = savedInstanceState.getStringArray(STATE_ACTIVE_MESSAGES)
            ?.map { MessageReference.parse(it)!! }
        restoreSelectedMessages(savedInstanceState)
        isRemoteSearch = savedInstanceState.getBoolean(STATE_REMOTE_SEARCH_PERFORMED)
        initialSearchViewQuery = savedInstanceState.getString(STATE_SEARCH_VIEW_QUERY)
        initialSearchViewIconified = savedInstanceState.getBoolean(STATE_SEARCH_VIEW_ICONIFIED, true)
        val messageReferenceString = savedInstanceState.getString(STATE_ACTIVE_MESSAGE)
        activeMessage = MessageReference.parse(messageReferenceString)
    }

    private fun restoreSelectedMessages(savedInstanceState: Bundle) {
        val accountIds = savedInstanceState.getStringArray(STATE_SELECTED_ACCOUNT_IDS) ?: return
        val messageIds = savedInstanceState.getStringArray(STATE_SELECTED_MESSAGE_IDS) ?: return
        rememberedSelected = accountIds.zip(messageIds).mapTo(mutableSetOf()) { (accountId, messageId) ->
            MessageListItemKey(AccountIdFactory.of(accountId), MessageIdFactory.of(messageId))
        }
    }

    private fun decodeArguments(): Error? {
        val arguments = requireArguments()
        showingThreadedList = arguments.getBoolean(ARG_THREADED_LIST, false)
        isThreadDisplay = arguments.getBoolean(ARG_IS_THREAD_DISPLAY, false)

        localSearch = arguments.getByteArray(ARG_SEARCH)?.let {
            LocalMessageSearchSerializer.deserialize(it)
        }!!
        baseSearch = localSearch
        searchFilters = SearchFilters.decode(arguments.getString(ARG_SEARCH_FILTERS))
        savedSearchId = arguments.getString(ARG_SAVED_SEARCH_ID)
        if (isFilterableSearch) {
            localSearch = baseSearch.withFilters(searchFilters, clock.now().toEpochMilliseconds())
        }

        allAccounts = localSearch.searchAllAccounts()
        val searchAccounts = localSearch.getLegacyAccounts(accountManager).also {
            accounts = it
        }
        if (searchAccounts.size == 1) {
            isSingleAccountMode = true
            val singleAccount = searchAccounts[0]
            account = singleAccount
            accountIds = arrayOf(singleAccount.id)
        } else {
            isSingleAccountMode = false
            account = null
            accountIds = searchAccounts.map { it.id }.toTypedArray()
        }

        isSingleFolderMode = false
        if (isSingleAccountMode && localSearch.folderIds.size == 1) {
            try {
                val account = checkNotNull(account)
                val folderId = localSearch.folderIds[0]
                currentFolder = getFolderInfoHolder(account, folderId)
                isSingleFolderMode = true
            } catch (e: MessagingException) {
                return Error.FolderNotFound
            }
        }

        return null
    }

    private fun createMessageListAdapter(): MessageListAdapter {
        return MessageListAdapter(
            theme = requireActivity().theme,
            res = resources,
            layoutInflater = layoutInflater,
            contactsPictureLoader = ContactPicture.getContactPictureLoader(),
            listItemListener = this,
            appearance = ::messageListAppearance,
            themeProvider = featureThemeProvider,
            featureFlagProvider = featureFlagProvider,
            contactRepository = contactRepository,
            avatarMonogramCreator = avatarMonogramCreator,
            formatDate = { timestamp ->
                relativeDateTimeFormatter.formatDate(timestamp, messageListSettings.dateTimeFormat)
            },
        ).apply {
            activeMessage = this@LegacyMessageListFragment.activeMessage
        }
    }

    override fun onCreateView(inflater: LayoutInflater, container: ViewGroup?, savedInstanceState: Bundle?): View? {
        return if (error == null) {
            inflater.inflate(R.layout.message_list_fragment, container, false).also { view ->
                setFragmentResultListener(
                    SetupArchiveFolderDialogFragmentFactory.RESULT_CODE_DISMISS_REQUEST_KEY,
                ) { key, bundle ->
                    logger.debug(logTag) {
                        "SetupArchiveFolderDialogFragment fragment listener triggered with " +
                            "key: $key and bundle: $bundle"
                    }
                    loadMessageList(forceUpdate = true)
                }
            }
        } else {
            inflater.inflate(R.layout.message_list_error, container, false)
        }
    }

    override fun onViewCreated(view: View, savedInstanceState: Bundle?) {
        val menuHost: MenuHost = requireActivity()

        menuHost.addMenuProvider(
            object : MenuProvider {
                override fun onCreateMenu(menu: Menu, menuInflater: MenuInflater) {
                    if (!isActive) return
                    menuInflater.inflate(R.menu.message_list_option_menu, menu)
                }

                override fun onPrepareMenu(menu: Menu) {
                    if (!isActive) return
                    prepareSearchMenu(menu)
                    prepareMenu(menu)
                    prepareDebugMenu(menu)
                }

                override fun onMenuItemSelected(menuItem: MenuItem): Boolean {
                    if (!isActive) return false
                    return selectMenuItem(menuItem)
                }
            },
            viewLifecycleOwner,
            Lifecycle.State.RESUMED,
        )

        if (error == null) {
            initializeMessageListLayout(view)
        } else {
            initializeErrorLayout(view)
        }
    }

    private fun initializeErrorLayout(view: View) {
        val errorMessageView = view.findViewById<MaterialTextView>(R.id.message_list_error_message)
        errorMessageView.text = getString(error!!.errorText)
    }

    private fun initializeMessageListLayout(view: View) {
        initializeSwipeRefreshLayout(view)
        initializeFloatingActionButton(view)
        initializeRecyclerView(view)
        initializeRecentChangesSnackbar()
        emptyView = view.findViewById(R.id.message_list_empty)

        // This needs to be done before loading the message list below
        initializeSortSettings()

        loadMessageList()
    }

    private fun initializeSwipeRefreshLayout(view: View) {
        val swipeRefreshLayout = view.findViewById<SwipeRefreshLayout>(R.id.swiperefresh)

        if (isRemoteSearchAllowed) {
            swipeRefreshLayout.setOnRefreshListener { onRemoteSearchRequested() }
        } else if (isCheckMailSupported) {
            swipeRefreshLayout.setOnRefreshListener { checkMail() }
        }

        // Disable pull-to-refresh until the message list has been loaded
        swipeRefreshLayout.isEnabled = false

        this.swipeRefreshLayout = swipeRefreshLayout
    }

    private fun initializeFloatingActionButton(view: View) {
        isShowFloatingActionButton = generalSettingsManager.getConfig()
            .display
            .inboxSettings
            .isShowComposeButtonOnMessageList
        if (isShowFloatingActionButton) {
            enableFloatingActionButton(view)
        } else {
            disableFloatingActionButton(view)
        }

        initializeFloatingActionButtonInsets(view)
    }

    private fun initializeFloatingActionButtonInsets(view: View) {
        val floatingActionButton = view.findViewById<FloatingActionButton>(R.id.floating_action_button)

        ViewCompat.setOnApplyWindowInsetsListener(floatingActionButton) { v, windowInsets ->
            val insets = windowInsets.getInsets(systemBars())

            v.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                val fabMargin = view.resources.getDimensionPixelSize(R.dimen.floatingActionButtonMargin)

                bottomMargin = fabMargin
                rightMargin = fabMargin + insets.right
                leftMargin = fabMargin + insets.left
            }

            windowInsets
        }
    }

    private fun enableFloatingActionButton(view: View) {
        val floatingActionButton = view.findViewById<FloatingActionButton>(R.id.floating_action_button)

        ViewCompat.setOnApplyWindowInsetsListener(floatingActionButton) { view, windowInsets ->
            val insets = windowInsets.getInsets(systemBars())
            val margin = resources.getDimensionPixelSize(R.dimen.floatingActionButtonMargin)

            view.updateLayoutParams<ViewGroup.MarginLayoutParams> {
                leftMargin = margin + insets.left
                bottomMargin = margin + insets.bottom
                rightMargin = margin + insets.right
            }

            WindowInsetsCompat.CONSUMED
        }

        floatingActionButton.setOnClickListener {
            onCompose()
        }

        this.floatingActionButton = floatingActionButton
    }

    private fun disableFloatingActionButton(view: View) {
        val floatingActionButton = view.findViewById<FloatingActionButton>(R.id.floating_action_button)
        floatingActionButton.isGone = true
    }

    private fun initializeRecyclerView(view: View) {
        val recyclerView = view.findViewById<RecyclerView>(R.id.message_list)

        if (!isShowFloatingActionButton) {
            recyclerView.setPadding(0)
        }

        recyclerView.layoutManager = LinearLayoutManager()
        recyclerView.itemAnimator = MessageListItemAnimator()

        val itemTouchHelper = ItemTouchHelper(
            MessageListSwipeCallback(
                context = requireContext(),
                scope = lifecycleScope,
                resourceProvider = SwipeResourceProvider(requireContext()),
                swipeActionSupportProvider = swipeActionSupportProvider,
                swipeActions = buildSwipeActions(),
                adapter = adapter,
                listener = swipeListener,
                accounts = accounts,
            ).also { messageListSwipeCallback = it },
        )
        itemTouchHelper.attachToRecyclerView(recyclerView)

        recyclerView.adapter = adapter

        val isDisplayInAppNotificationEnabled = featureFlagProvider
            .provide(GeneratedFeatureFlagKey.DISPLAY_IN_APP_NOTIFICATIONS) == FeatureFlagResult.Enabled
        if (isDisplayInAppNotificationEnabled) {
            view.findViewById<ComposeView>(R.id.banner_global_compose_view).apply {
                setContent {
                    featureThemeProvider.WithTheme {
                        InAppNotificationHost(
                            onActionClick = { },
                            enabled = persistentSetOf(
                                DisplayInAppNotificationFlag.BannerGlobalNotifications,
                                DisplayInAppNotificationFlag.SnackbarNotifications,
                            ),
                            onSnackbarNotificationEvent = ::onSnackbarInAppNotificationEvent,
                            eventFilter = ::filterInAppNotificationEvents,
                            modifier = Modifier
                                .animateContentSize()
                                .onSizeChanged { size ->
                                    recyclerView.updatePadding(top = size.height)
                                },
                        )
                    }
                }
            }
        }

        this.recyclerView = recyclerView
        this.itemTouchHelper = itemTouchHelper
    }

    private fun requireCoordinatorLayout(): CoordinatorLayout {
        val coordinatorLayout = coordinatorLayout
            ?: requireView().findViewById<CoordinatorLayout>(R.id.message_list_coordinator)
                .also { coordinatorLayout = it }

        return coordinatorLayout ?: error("Coordinator layout not initialized")
    }

    private suspend fun onSnackbarInAppNotificationEvent(visual: SnackbarVisual) {
        val (message, action, duration) = visual
        Snackbar.make(
            requireCoordinatorLayout(),
            message,
            when (duration) {
                SnackbarDuration.Short -> Snackbar.LENGTH_SHORT
                SnackbarDuration.Long -> Snackbar.LENGTH_LONG
                SnackbarDuration.Indefinite -> Snackbar.LENGTH_INDEFINITE
            },
        ).apply {
            if (action != null) {
                setAction(
                    action.resolveTitle(),
                ) {
                    // TODO.
                }
            }
        }.show()
    }

    private var recentChangesHintJob: Job? = null

    private fun onShowRecentChangesHint(showRecentChangesHint: Boolean) {
        val recentChangesSnackbarVisible = recentChangesSnackbar.isShown
        if (showRecentChangesHint && !recentChangesSnackbarVisible) {
            recentChangesSnackbar.show()
        } else if (!showRecentChangesHint && recentChangesSnackbarVisible) {
            recentChangesSnackbar.dismiss()
        }
    }

    private fun initializeRecentChangesSnackbar() {
        val coordinatorLayout = requireCoordinatorLayout()

        recentChangesSnackbar = Snackbar
            .make(coordinatorLayout, R.string.changelog_snackbar_text, RECENT_CHANGES_SNACKBAR_DURATION)
            .setAction(R.string.changelog_snackbar_button_text) { launchRecentChangesActivity() }
            .addCallback(
                object : BaseCallback<Snackbar>() {
                    override fun onDismissed(transientBottomBar: Snackbar?, event: Int) {
                        if (event == DISMISS_EVENT_SWIPE || event == DISMISS_EVENT_TIMEOUT) {
                            recentChangesViewModel.event(RecentChangesContract.Event.OnRecentChangesHintDismissed)
                        }
                    }
                },
            )

        recentChangesHintJob = recentChangesViewModel.state
            .map { it.showRecentChangesHint }
            .distinctUntilChanged()
            .observe(viewLifecycleOwner) { onShowRecentChangesHint(it) }
    }

    private fun launchRecentChangesActivity() {
        recentChangesHintJob?.cancel()

        FeatureLauncherActivity.launch(
            context = requireContext(),
            target = FeatureLauncherTarget.Changelog(changeLogMode = ChangeLogMode.RECENT_CHANGES),
        )
    }

    private fun initializeSortSettings() {
        if (isSingleAccountMode) {
            val account = checkNotNull(this.account)
            sortType = account.sortType
            sortAscending = account.sortAscending[sortType] ?: sortType.isDefaultAscending
            sortDateAscending = account.sortAscending[SortType.SORT_DATE] ?: SortType.SORT_DATE.isDefaultAscending
        } else {
            sortType = K9.sortType
            sortAscending = K9.isSortAscending(sortType)
            sortDateAscending = K9.isSortAscending(SortType.SORT_DATE)
        }
    }

    private fun loadMessageList(forceUpdate: Boolean = false) {
        val config = MessageListConfig(
            localSearch,
            showingThreadedList,
            sortType,
            sortAscending,
            sortDateAscending,
            activeMessage,
            legacyViewModel.messageSortOverrides.toMap(),
        )

        if (forceUpdate) {
            accounts = config.search.getLegacyAccounts(accountManager)
        }

        legacyViewModel.loadMessageList(config, forceUpdate)
    }

    override fun folderLoading(folderId: FolderId, loading: Boolean) {
        currentFolder?.let {
            if (it.folderId == folderId) {
                it.loading = loading
                updateFooterText()
            }
        }
    }

    override fun updateTitle() {
        if (error != null) {
            fragmentListener.setMessageListTitle(getString(R.string.message_list_error_title))
            return
        } else if (!isInitialized) {
            return
        }

        setWindowTitle()

        if (!localSearch.isManualSearch) {
            setWindowProgress()
        }
    }

    private fun setWindowProgress() {
        var level = 0
        if (currentFolder?.loading == true) {
            val folderTotal = activityListener.getFolderTotal()
            if (folderTotal > 0) {
                level = (MAX_PROGRESS * activityListener.getFolderCompleted() / folderTotal).coerceAtMost(MAX_PROGRESS)
            }
        }

        fragmentListener.setMessageListProgress(level)
    }

    private fun setWindowTitle() {
        val classification = displayedClassification
        val sender = senderAddress
        val title = when {
            // Checked before the folder cases: a category list is a view of a folder, and naming the folder
            // would leave nothing on screen saying which category is being shown.
            classification != null -> getString(classification.titleRes())
            isUnifiedFoldersView -> getString(localSearch.unifiedFolderTitleResId)
            isNewMessagesView -> getString(R.string.new_messages_title)
            sender != null -> sender
            isManualSearch -> getString(R.string.search_results)
            isThreadDisplay -> threadTitle ?: ""
            isSingleFolderMode -> currentFolder!!.displayName
            else -> ""
        }

        val subtitle = account.let { account ->
            if (sender != null) {
                // The sender's list spans accounts; what it needs to say is whether it is complete.
                senderServerSearch.describe(resources)
            } else if (account == null || isUnifiedFoldersView || accountManager.findAll().size == 1) {
                null
            } else {
                account.profile.name
            }
        }

        fragmentListener.setMessageListTitle(title, subtitle)
    }

    override fun progress(progress: Boolean) {
        if (!progress) {
            swipeRefreshLayout?.isRefreshing = false

            // A sync that finds no messages doesn't change the message list, so reload it to update the empty state.
            if (isShowingUnsyncedFolders) {
                loadMessageList(forceUpdate = true)
            }
        }

        fragmentListener.setMessageListProgressEnabled(progress)
    }


    private fun MessageClass.titleRes(): Int = when (this) {
        MessageClass.NOTIFICATION -> R.string.message_list_bundle_notifications
        else -> R.string.message_list_bundle_newsletters
    }

    /**
     * The class this list is already filtered to, when it is a bundle that was opened.
     */
    // Read from the search before its filter chips: "From people" narrows a search to personal mail, which does not
    // make the results a category list.
    private val displayedClassification: MessageClass?
        get() = baseSearch.leafSet
            .mapNotNull { it.condition }
            .firstOrNull { it.field == MessageSearchField.CLASSIFICATION }
            ?.let { condition -> MessageClass.entries.firstOrNull { it.name == condition.value } }

    /**
     * Whether this list is a mailbox being read rather than a result set the user asked a question of.
     *
     * A search, a thread, or an already-opened category is a specific answer, and lifting part of it out of
     * the list would hide the very messages that were asked for.
     */
    private val isCategoryListEligible: Boolean
        get() = !isThreadDisplay && !localSearch.isManualSearch && displayedClassification == null

    private val categoryGroupingPreference by lazy {
        CategoryGroupingPreference(
            store = categoryGroupingStore,
            isGroupedByDefault = { messageListPreferencesManager.getConfig().isCategoryGroupingEnabled },
            setGroupedByDefault = { isEnabled ->
                messageListPreferencesManager.save(
                    messageListPreferencesManager.getConfig().copy(isCategoryGroupingEnabled = isEnabled),
                )
            },
        )
    }

    /**
     * The list a grouping choice made here belongs to: this folder, or this named view, like the unified inbox.
     */
    private val categoryGroupingScope: CategoryGroupingScope
        get() {
            val folder = currentFolder
            val folderServerId = folder?.serverId
            val accountUuid = account?.id?.toString()
            // Unified folders keep the view ids their choices were saved under before searches had a type.
            val unifiedFolder = UnifiedFolderKind.fromSearch(localSearch)

            return when {
                isSingleFolderMode && folder != null && folderServerId != null && accountUuid != null -> {
                    CategoryGroupingScope.Folder(accountUuid, folderServerId, folder.type)
                }

                unifiedFolder != null -> CategoryGroupingScope.View(unifiedFolder.searchId)
                else -> CategoryGroupingScope.Elsewhere
            }
        }

    private val isGroupingEnabled: Boolean
        get() = categoryGroupingPreference.isGrouped(categoryGroupingScope)

    private fun updateViewItems(messageListItems: List<MessageListItem>) {
        adapter.viewItems = buildList {
            if (featureFlagProvider.provide(GeneratedFeatureFlagKey.DISPLAY_IN_APP_NOTIFICATIONS).isEnabled()) {
                add(MessageListViewItem.InAppNotificationBannerList)
            }

            if (isFilterableSearch) {
                add(MessageListViewItem.SearchFilters(searchFilters, isSaved = savedSearchId != null))
            }

            if (isCategoryListEligible) {
                addAll(
                    messageListItems.toViewItems(
                        isGroupingEnabled = isGroupingEnabled,
                        showDayHeaders = true,
                    ),
                )
            } else {
                addAll(messageListItems.map { MessageListViewItem.Message(it) })
            }
        }
    }

    /**
     * Narrows the search by the chips as they are now. Kept in the arguments, so the list comes back the same after
     * the screen is rebuilt.
     */
    override fun onSearchFiltersChanged(filters: SearchFilters) {
        if (filters == searchFilters) return
        searchFilters = filters
        requireArguments().putString(ARG_SEARCH_FILTERS, filters.encode())
        localSearch = baseSearch.withFilters(filters, clock.now().toEpochMilliseconds())

        currentMessageListItems?.let { updateViewItems(it) }
        loadMessageList(forceUpdate = true)
    }

    /**
     * Saves the search, as typed and narrowed, to the drawer, under a name the reader picks.
     */
    override fun onSaveSearchClicked() {
        val query = baseSearch.remoteSearchArguments ?: return
        val context = requireContext()
        val nameInput = EditText(context).apply {
            setText(query)
            setSelection(query.length)
            inputType = InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_FLAG_CAP_SENTENCES
        }
        // Lined up with the dialog's title rather than running to its edges.
        val sidePadding = (DIALOG_SIDE_PADDING_DP * context.resources.displayMetrics.density).toInt()
        val nameField = FrameLayout(context).apply {
            setPadding(sidePadding, 0, sidePadding, 0)
            addView(nameInput)
        }

        MaterialAlertDialogBuilder(context)
            .setTitle(R.string.search_save_title)
            .setView(nameField)
            .setPositiveButton(R.string.search_save_action) { _, _ ->
                val saved = savedSearchStore.add(
                    name = nameInput.text.toString().ifBlank { query },
                    query = query,
                    accountId = baseSearch.accountIds.singleOrNull()?.toString(),
                    folderId = baseSearch.folderIds.singleOrNull()?.let(LegacyFolderIdFactory::toLegacyId),
                    filters = searchFilters,
                )
                savedSearchId = saved.id
                requireArguments().putString(ARG_SAVED_SEARCH_ID, saved.id)
                currentMessageListItems?.let { updateViewItems(it) }
                Toast.makeText(context, R.string.search_saved, Toast.LENGTH_SHORT).show()
            }
            .setNegativeButton(BaseR.string.cancel_action, null)
            .show()
    }

    override fun onRemoveSavedSearchClicked() {
        val id = savedSearchId ?: return
        savedSearchStore.remove(id)
        savedSearchId = null
        requireArguments().remove(ARG_SAVED_SEARCH_ID)
        currentMessageListItems?.let { updateViewItems(it) }
        Toast.makeText(requireContext(), R.string.search_removed, Toast.LENGTH_SHORT).show()
    }

    override fun onGroupingToggled(isEnabled: Boolean) {
        categoryGroupingPreference.setGrouped(categoryGroupingScope, isEnabled)

        currentMessageListItems?.let { updateViewItems(it) }
    }

    /**
     * Opens the category as its own list.
     *
     * A screen rather than an expansion in place, because the bundle stands for every message of its class in
     * the folder and not only the ones the list has loaded. Reusing the search machinery means the category
     * list is an ordinary message list: same sorting, same actions, and the footer still loads older mail.
     */
    override fun onBundleClicked(messageClass: MessageClass) {
        fragmentListener.showClassification(messageClass)
    }

    override fun onFooterClicked() {
        val account = this.account ?: return
        val currentFolder = this.currentFolder ?: return

        if (currentFolder.moreMessages && !localSearch.isManualSearch) {
            val folderId = currentFolder.folderId
            messagingController.loadMoreMessages(account.id, folderId)
        } else if (isRemoteSearch) {
            val additionalSearchResults = extraSearchResults ?: return
            if (additionalSearchResults.isEmpty()) return

            val loadSearchResults: List<String>

            val limit = account.remoteSearchNumResults
            if (limit in 1 until additionalSearchResults.size) {
                extraSearchResults = additionalSearchResults.subList(limit, additionalSearchResults.size)
                loadSearchResults = additionalSearchResults.subList(0, limit)
            } else {
                extraSearchResults = null
                loadSearchResults = additionalSearchResults
                updateFooterText(null)
            }

            messagingController.loadSearchResults(
                account.id,
                currentFolder.folderId,
                loadSearchResults,
                activityListener,
            )
        }
    }

    override fun onMessageClicked(messageListItem: MessageListItem) {
        if (!isActive) {
            // Ignore click events that are delivered after the Fragment is no longer active. This could happen when
            // the user taps two messages at almost the same time and the first tap opens a new MessageListFragment.
            return
        }

        val clickTime = SystemClock.elapsedRealtime()
        if (clickTime - lastMessageClick < MINIMUM_CLICK_INTERVAL) return

        if (adapter.selectedCount > 0) {
            toggleMessageSelect(messageListItem)
        } else {
            lastMessageClick = clickTime
            if (showingThreadedList && messageListItem.threadCount > 1) {
                FeatureLauncherActivity.launch(
                    context = requireContext(),
                    target = FeatureLauncherTarget.Conversation(
                        accountId = messageListItem.account.id.toString(),
                        threadRoot = messageListItem.threadRoot,
                    ),
                )
            } else {
                openMessage(messageListItem.messageReference)
            }
        }
    }

    override fun onDestroyView() {
        coordinatorLayout = null
        recyclerView = null
        messageListSwipeCallback = null
        itemTouchHelper = null
        swipeRefreshLayout = null
        floatingActionButton = null
        emptyView = null

        if (isNewMessagesView && !requireActivity().isChangingConfigurations) {
            account?.id?.let { messagingController.clearNewMessages(it) }
        }

        super.onDestroyView()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        super.onSaveInstanceState(outState)

        if (error != null) return

        val selected = adapter.selected.toList()
        outState.putStringArray(STATE_SELECTED_ACCOUNT_IDS, selected.map { it.accountId.toString() }.toTypedArray())
        outState.putStringArray(STATE_SELECTED_MESSAGE_IDS, selected.map { it.messageId.toString() }.toTypedArray())
        outState.putBoolean(STATE_REMOTE_SEARCH_PERFORMED, isRemoteSearch)
        searchView?.let { searchView ->
            outState.putString(STATE_SEARCH_VIEW_QUERY, searchView.query.toString())
            outState.putBoolean(STATE_SEARCH_VIEW_ICONIFIED, searchView.isIconified)
        }
        outState.putStringArray(
            STATE_ACTIVE_MESSAGES,
            activeMessages?.map(MessageReference::toIdentityString)?.toTypedArray(),
        )
        if (activeMessage != null) {
            outState.putString(STATE_ACTIVE_MESSAGE, activeMessage!!.toIdentityString())
        }
    }

    private val messageListAppearance: MessageListAppearance
        get() = MessageListAppearance(
            fontSizes = K9.fontSizes,
            previewLines = messageListSettings.previewLines,
            stars = !isOutbox && generalSettingsManager.getConfig().display.inboxSettings.isShowMessageListStars,
            senderAboveSubject = generalSettingsManager
                .getConfig()
                .display
                .inboxSettings
                .isMessageListSenderAboveSubject,
            showContactPicture = messageListSettings.isShowContactPicture,
            showingThreadedList = showingThreadedList,
            backGroundAsReadIndicator = messageListSettings.isUseBackgroundAsUnreadIndicator,
            showAccountIndicator = isShowAccountIndicator,
            density = messageListSettings.uiDensity,
            dateTimeFormat = messageListSettings.dateTimeFormat,
        )

    private fun getFolderInfoHolder(account: LegacyAccount, folderId: FolderId): FolderInfoHolder {
        val localStore = localStoreProvider.getInstance(account.id)
        val localFolder = localStore.getFolder(folderId)
        localFolder.open()
        return FolderInfoHolder(folderNameFormatter, outboxFolderManager, localFolder, account)
    }

    override fun onResume() {
        super.onResume()

        if (hasConnectivity == null) {
            hasConnectivity = connectivityManager.isNetworkAvailable()
        }

        messagingControllerRegistry.addListener(activityListener)

        startSenderServerSearchIfNeeded()
        updateTitle()
    }

    /**
     * Searches the server for the sender's mail when their list opens, since the device holds only the newest part
     * of each folder. Runs again on return if it was stopped before it finished.
     */
    private fun startSenderServerSearchIfNeeded() {
        if (senderAddress == null || senderServerSearch != SenderServerSearchStatus.NotStarted) return
        if (searchableAccountIds.isEmpty()) return

        if (connectivityManager.isNetworkAvailable()) {
            onRemoteSearchRequested()
        } else {
            senderServerSearch = SenderServerSearchStatus.Offline
        }
    }

    override fun onPause() {
        super.onPause()

        messagingControllerRegistry.removeListener(activityListener)
    }

    private fun goBack() {
        fragmentListener.goBack()
    }

    override fun onCompose() {
        if (!isSingleAccountMode) {
            fragmentListener.onCompose(null)
        } else {
            fragmentListener.onCompose(account?.id)
        }
    }

    private fun changeSort(sortType: SortType) {
        val sortAscending = if (this.sortType == sortType) !sortAscending else null
        changeSort(sortType, sortAscending)
    }

    private fun onRemoteSearchRequested() {
        val sender = senderAddress
        if (sender != null) {
            onSenderServerSearchRequested(sender)
            return
        }

        val queryString = localSearch.remoteSearchArguments

        isRemoteSearch = true
        swipeRefreshLayout?.isEnabled = false

        val folderId = currentFolder?.folderId
        val singleAccount = this.account

        // One folder of one account is searched directly, because that is the cheaper request and the user
        // standing in a folder is asking about that folder. Everything else - the unified inbox, a search
        // across accounts, a search that names no folder - fans out over every folder the server holds.
        remoteSearchFuture = if (isSingleFolderMode && folderId != null && singleAccount != null) {
            messagingController.searchRemoteMessages(
                singleAccount.id,
                folderId,
                queryString,
                null,
                null,
                activityListener,
            )
        } else {
            messagingController.searchRemoteMessagesEverywhere(
                searchableAccountIds,
                queryString,
                null,
                null,
                activityListener,
            )
        }

        invalidateMenu()
    }

    private fun onSenderServerSearchRequested(address: String) {
        isRemoteSearch = true
        swipeRefreshLayout?.isEnabled = false
        senderServerSearch = SenderServerSearchStatus.Searching(newMessages = 0)

        remoteSearchFuture = messagingController.searchRemoteSenderEverywhere(
            searchableAccountIds,
            address,
            activityListener,
        )
        legacyViewModel.getMessageListLiveData().value?.let(::updateEmptyState)

        updateTitle()
        invalidateMenu()
    }

    /**
     * Change the sort type and sort order used for the message list.
     *
     * @param sortType Specifies which field to use for sorting the message list.
     * @param sortAscending Specifies the sort order. If this argument is `null` the default search order for the
     *   sort type is used.
     */
    // FIXME: Don't save the changes in the UI thread
    private fun changeSort(sortType: SortType, sortAscending: Boolean?) {
        this.sortType = sortType
        val account = this.account
        if (account != null) {
            val resolvedAscending = sortAscending ?: (account.sortAscending[sortType] ?: sortType.isDefaultAscending)
            this.sortAscending = resolvedAscending

            val newSortAscendingMap = account.sortAscending.toMutableMap().apply {
                this[sortType] = resolvedAscending
            }

            this.sortDateAscending = newSortAscendingMap[SortType.SORT_DATE] ?: SortType.SORT_DATE.isDefaultAscending

            lifecycleScope.launch(Dispatchers.IO) {
                val updatedAccount = accountManager.updateSync(account.id) { latestAccount ->
                    latestAccount.copy(
                        sortType = sortType,
                        sortAscending = latestAccount.sortAscending + (sortType to resolvedAscending),
                    )
                }
                if (updatedAccount != null) {
                    this@LegacyMessageListFragment.account = updatedAccount
                }
            }
        } else {
            K9.sortType = this.sortType
            if (sortAscending == null) {
                this.sortAscending = K9.isSortAscending(this.sortType)
            } else {
                this.sortAscending = sortAscending
            }
            K9.setSortAscending(this.sortType, this.sortAscending)
            sortDateAscending = K9.isSortAscending(SortType.SORT_DATE)

            K9.saveSettingsAsync()
        }

        reSort()
    }

    private fun reSort() {
        val toastString = sortTypeToastProvider.getToast(sortType, sortAscending)
        Toast.makeText(activity, toastString, Toast.LENGTH_SHORT).show()
        loadMessageList()
    }

    override fun onCycleSort() {
        val sortTypes = SortType.entries
        val currentIndex = sortTypes.indexOf(sortType)
        val newIndex = if (currentIndex == sortTypes.lastIndex) 0 else currentIndex + 1
        val nextSortType = sortTypes[newIndex]
        changeSort(nextSortType)
    }

    private fun onDelete(messages: List<MessageReference>, count: Int) {
        if (interactionSettings.isConfirmDelete) {
            // remember the message selection for #onCreateDialog(int)
            activeMessages = messages
            showDialog(R.id.dialog_confirm_delete, count)
        } else {
            onDeleteConfirmed(messages)
        }
    }

    private fun onDeleteConfirmed(messages: List<MessageReference>) {
        // Captured now: the hold runs this after a moment, by which time the list may be gone.
        val controller = messagingController
        val isThreads = showingThreadedList
        mailActionHold.hold(MailActionHold.Kind.Delete, messages) {
            if (isThreads) controller.deleteThreads(messages) else controller.deleteMessages(messages)
        }
    }

    private fun onExpunge() {
        currentFolder?.let { folderInfoHolder ->
            account?.id?.let { messagingController.expunge(it, folderInfoHolder.folderId) }
        }
    }

    private fun onEmptySpam() {
        if (isShowingSpamFolder) {
            showDialog(R.id.dialog_confirm_empty_spam)
        }
    }

    private val isShowingSpamFolder: Boolean
        get() {
            if (!isSingleFolderMode) return false
            return currentFolder!!.folderId == account!!.spamFolderId
        }

    private fun onEmptyTrash() {
        if (isShowingTrashFolder) {
            showDialog(R.id.dialog_confirm_empty_trash)
        }
    }

    private val isShowingTrashFolder: Boolean
        get() {
            if (!isSingleFolderMode) return false
            return currentFolder!!.folderId == account!!.trashFolderId
        }

    private fun showDialog(dialogId: Int, selectionCount: Int = 1) {
        val dialogFragment = when (dialogId) {
            R.id.dialog_confirm_spam -> {
                val title = getString(R.string.dialog_confirm_spam_title)
                val message = resources.getQuantityString(
                    R.plurals.dialog_confirm_spam_message,
                    selectionCount,
                    selectionCount,
                )
                val confirmText = getString(R.string.dialog_confirm_spam_confirm_button)
                val cancelText = getString(R.string.dialog_confirm_spam_cancel_button)
                ConfirmationDialogFragment.newInstance(dialogId, title, message, confirmText, cancelText)
            }

            R.id.dialog_confirm_delete -> {
                val title = getString(R.string.dialog_confirm_delete_title)
                val message = resources.getQuantityString(
                    R.plurals.dialog_confirm_delete_messages,
                    selectionCount,
                    selectionCount,
                )
                val confirmText = getString(R.string.dialog_confirm_delete_confirm_button)
                val cancelText = getString(R.string.dialog_confirm_delete_cancel_button)
                ConfirmationDialogFragment.newInstance(dialogId, title, message, confirmText, cancelText)
            }

            R.id.dialog_confirm_mark_all_as_read -> {
                val title = getString(R.string.dialog_confirm_mark_all_as_read_title)
                val message = getString(R.string.dialog_confirm_mark_all_as_read_message)
                val confirmText = getString(R.string.dialog_confirm_mark_all_as_read_confirm_button)
                val cancelText = getString(R.string.dialog_confirm_mark_all_as_read_cancel_button)
                ConfirmationDialogFragment.newInstance(dialogId, title, message, confirmText, cancelText)
            }

            R.id.dialog_confirm_empty_spam -> {
                val title = getString(R.string.dialog_confirm_empty_spam_title)
                val message = getString(R.string.dialog_confirm_empty_spam_message)
                val confirmText = getString(R.string.dialog_confirm_delete_confirm_button)
                val cancelText = getString(R.string.dialog_confirm_delete_cancel_button)
                ConfirmationDialogFragment.newInstance(dialogId, title, message, confirmText, cancelText)
            }

            R.id.dialog_confirm_empty_trash -> {
                val title = getString(R.string.dialog_confirm_empty_trash_title)
                val message = getString(R.string.dialog_confirm_empty_trash_message)
                val confirmText = getString(R.string.dialog_confirm_delete_confirm_button)
                val cancelText = getString(R.string.dialog_confirm_delete_cancel_button)
                ConfirmationDialogFragment.newInstance(dialogId, title, message, confirmText, cancelText)
            }

            else -> {
                throw RuntimeException("Called showDialog(int, int) with unknown dialog id.")
            }
        }

        dialogFragment.setTargetFragment(this, dialogId)
        dialogFragment.show(parentFragmentManager, getDialogTag(dialogId))
    }

    private fun getDialogTag(dialogId: Int): String {
        return "dialog-$dialogId"
    }

    private fun prepareSearchMenu(menu: Menu) {
        val searchItem = menu.findItem(R.id.search)
        searchItem.isVisible = !isManualSearch

        if (!searchItem.isVisible) return

        searchView?.let { searchView ->
            searchItem.actionView = searchView
            return
        }

        val searchView = searchItem.actionView as SearchView
        searchView.maxWidth = Int.MAX_VALUE
        searchView.queryHint = resources.getString(R.string.search_action)
        searchView.setOnQueryTextListener(
            object : SearchView.OnQueryTextListener {
                override fun onQueryTextSubmit(query: String): Boolean {
                    onSearchRequested(query)
                    collapseSearchView()
                    return true
                }

                override fun onQueryTextChange(s: String): Boolean {
                    return false
                }
            },
        )

        searchView.setQuery(initialSearchViewQuery, false)
        searchView.isIconified = initialSearchViewIconified

        this.searchView = searchView
    }

    private fun prepareMenu(menu: Menu) {
        menu.findItem(R.id.compose).isVisible = !isShowFloatingActionButton
        prepareSortMenu(menu)
        menu.findItem(R.id.select_all).isVisible = true
        menu.findItem(R.id.mark_all_as_read).isVisible = isMarkAllAsReadSupported
        menu.findItem(R.id.empty_spam).isVisible = isShowingSpamFolder
        menu.findItem(R.id.empty_trash).isVisible = isShowingTrashFolder

        if (isSingleAccountMode) {
            menu.findItem(R.id.send_messages).isVisible = isOutbox
            menu.findItem(R.id.expunge).isVisible = isRemoteFolder && shouldShowExpungeAction()
        } else {
            menu.findItem(R.id.send_messages).isVisible = false
            menu.findItem(R.id.expunge).isVisible = false
        }

        menu.findItem(R.id.search_remote).isVisible = isRemoteSearchAllowed
        menu.findItem(R.id.search_everywhere).isVisible = isManualSearch && !localSearch.searchAllAccounts()
        val hasSenderMail = senderAddress != null && !currentMessageListItems.isNullOrEmpty()
        menu.findItem(R.id.sender_attachments).isVisible = senderAddress != null
        menu.findItem(R.id.sender_archive_all).isVisible = hasSenderMail
        menu.findItem(R.id.sender_delete_all).isVisible = hasSenderMail
        menu.findItem(R.id.sender_unsubscribe).isVisible = hasSenderMail
        menu.findItem(R.id.manage_newsletters).isVisible = displayedClassification == MessageClass.NEWSLETTER
        preparePinMenu(menu)
    }

    /**
     * Offers pinning only where a pin would be seen: pins are listed in the drawer's unified section, so with
     * that section switched off the action would pin into a place the user cannot see.
     */
    private fun preparePinMenu(menu: Menu) {
        val pinItem = menu.findItem(R.id.pin_folder) ?: return
        val folder = currentPinnableFolder()
        val isUnifiedSectionShown = generalSettingsManager.getConfig().display.inboxSettings.isShowUnifiedInbox

        pinItem.isVisible = folder != null && isUnifiedSectionShown
        if (folder != null) {
            val isPinned = pinnedFolderRepository.isPinned(folder)
            pinItem.setTitle(if (isPinned) R.string.unpin_folder_action else R.string.pin_folder_action)
        }
    }

    /**
     * @return the folder being shown, when exactly one folder of one account is - the only kind of list that has
     *   a single place to pin.
     */
    private fun currentPinnableFolder(): PinnedFolder? {
        if (!isSingleFolderMode || isManualSearch || isThreadDisplay) return null
        val accountUuid = account?.id?.toString() ?: return null
        val folderId = currentFolder?.folderId?.let(LegacyFolderIdFactory::toLegacyId) ?: return null

        return PinnedFolder(accountUuid = accountUuid, folderId = folderId)
    }

    private fun onTogglePin() {
        val folder = currentPinnableFolder() ?: return

        val message = if (pinnedFolderRepository.isPinned(folder)) {
            pinnedFolderRepository.unpin(folder)
            R.string.folder_unpinned
        } else {
            pinnedFolderRepository.pin(folder)
            R.string.folder_pinned
        }

        Toast.makeText(requireContext(), message, Toast.LENGTH_SHORT).show()
        requireActivity().invalidateMenu()
    }

    private fun prepareSortMenu(menu: Menu) {
        menu.findItem(R.id.set_sort).isVisible = true

        menu.findItem(R.id.set_sort_date).setTitle(R.string.sort_by_date)
        menu.findItem(R.id.set_sort_arrival).setTitle(R.string.sort_by_arrival)
        menu.findItem(R.id.set_sort_subject).setTitle(R.string.sort_by_subject)
        menu.findItem(R.id.set_sort_sender).setTitle(R.string.sort_by_sender)
        menu.findItem(R.id.set_sort_unread).setTitle(R.string.sort_by_unread)
        menu.findItem(R.id.set_sort_flag).setTitle(R.string.sort_by_flag)
        menu.findItem(R.id.set_sort_attach).setTitle(R.string.sort_by_attach)

        val selectedSortItem = menu.findItem(getSelectedSortId())
        selectedSortItem.title = "${resources.getString(R.string.sort_by_indicator)} ${selectedSortItem.title}"
    }

    private fun getSelectedSortId(): Int {
        return when (this.sortType) {
            SortType.SORT_DATE -> R.id.set_sort_date
            SortType.SORT_ARRIVAL -> R.id.set_sort_arrival
            SortType.SORT_SUBJECT -> R.id.set_sort_subject
            SortType.SORT_SENDER -> R.id.set_sort_sender
            SortType.SORT_UNREAD -> R.id.set_sort_unread
            SortType.SORT_FLAGGED -> R.id.set_sort_flag
            SortType.SORT_ATTACHMENT -> R.id.set_sort_attach
        }
    }

    private fun prepareDebugMenu(menu: Menu) {
        val isOAuthAccount = account?.incomingServerSettings?.authenticationType == AuthType.XOAUTH2
        val isDebug = BuildConfig.DEBUG
        val showOAuthDebug = isDebug && isOAuthAccount

        menu.findItem(R.id.debug_invalidate_access_token_local).isVisible = showOAuthDebug
        menu.findItem(R.id.debug_invalidate_access_token_server).isVisible = showOAuthDebug
        menu.findItem(R.id.debug_force_auth_failure).isVisible = showOAuthDebug
        menu.findItem(R.id.debug_feature_flags).isVisible = isDebug
    }

    override fun collapseSearchView() {
        searchView?.let { searchView ->
            searchView.setQuery(null, false)
            searchView.isIconified = true
        }
    }

    private fun selectMenuItem(item: MenuItem): Boolean {
        when (item.itemId) {
            R.id.search_remote -> onRemoteSearch()
            R.id.compose -> onCompose()
            R.id.set_sort_date -> changeSort(SortType.SORT_DATE)
            R.id.set_sort_arrival -> changeSort(SortType.SORT_ARRIVAL)
            R.id.set_sort_subject -> changeSort(SortType.SORT_SUBJECT)
            R.id.set_sort_sender -> changeSort(SortType.SORT_SENDER)
            R.id.set_sort_flag -> changeSort(SortType.SORT_FLAGGED)
            R.id.set_sort_unread -> changeSort(SortType.SORT_UNREAD)
            R.id.set_sort_attach -> changeSort(SortType.SORT_ATTACHMENT)
            R.id.select_all -> selectAll()
            R.id.mark_all_as_read -> confirmMarkAllAsRead()
            R.id.send_messages -> onSendPendingMessages()
            R.id.empty_spam -> onEmptySpam()
            R.id.empty_trash -> onEmptyTrash()
            R.id.expunge -> onExpunge()
            R.id.search_everywhere -> onSearchEverywhere()
            R.id.pin_folder -> onTogglePin()
            R.id.sender_attachments -> senderAddress?.let { address ->
                FeatureLauncherActivity.launch(
                    context = requireContext(),
                    target = FeatureLauncherTarget.SenderAttachments(address),
                )
            }
            R.id.sender_archive_all -> confirmSenderBulkAction(archive = true)
            R.id.sender_delete_all -> confirmSenderBulkAction(archive = false)
            R.id.sender_unsubscribe -> onUnsubscribeFromSender()
            R.id.manage_newsletters -> FeatureLauncherActivity.launch(
                context = requireContext(),
                target = FeatureLauncherTarget.Newsletters,
            )
            R.id.debug_invalidate_access_token_local -> onDebugInvalidateAccessTokenLocal()
            R.id.debug_invalidate_access_token_server -> onDebugInvalidateAccessTokenServer()
            R.id.debug_force_auth_failure -> onDebugForceAuthFailure()
            R.id.debug_feature_flags -> FeatureLauncherActivity.launch(
                context = requireContext(),
                target = FeatureLauncherTarget.SecretDebugSettingsFeatureFlag,
            )

            else -> return super.onOptionsItemSelected(item)
        }

        return true
    }

    private fun onSearchEverywhere() {
        val searchQuery = requireActivity().intent.getStringExtra(SearchManager.QUERY)

        val searchIntent = Intent(requireContext(), MessageSearchActivity::class.java).apply {
            action = Intent.ACTION_SEARCH
            putExtra(SearchManager.QUERY, searchQuery)

            addFlags(Intent.FLAG_ACTIVITY_SINGLE_TOP)
            addFlags(Intent.FLAG_ACTIVITY_CLEAR_TOP)
        }

        startActivity(searchIntent)
    }

    private fun onSendPendingMessages() {
        account?.id?.let { messagingController.sendPendingMessages(it, null) }
    }

    private fun onDebugInvalidateAccessTokenServer() {
        val uuid = account?.id
        if (!BuildConfig.DEBUG || uuid == null) {
            Toast.makeText(
                requireContext(),
                R.string.debug_invalidate_access_token_unavailable,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        when (val outcome = authDebugActions.invalidateAccessTokenServer(uuid)) {
            is Outcome.Success -> {
                Toast.makeText(
                    requireContext(),
                    R.string.debug_invalidate_access_token_server_done,
                    Toast.LENGTH_SHORT,
                ).show()
            }

            is Outcome.Failure -> {
                when (outcome.error) {
                    is AuthDebugActions.Error.AccountNotFound,
                    is AuthDebugActions.Error.NoOAuthState,
                    -> {
                        Toast.makeText(
                            requireContext(),
                            R.string.debug_invalidate_access_token_unavailable,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }

                    is AuthDebugActions.Error.CannotModifyAccessToken -> {
                        Toast.makeText(
                            requireContext(),
                            R.string.debug_invalidate_access_token_cannot_modify,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }

                    is AuthDebugActions.Error.AlreadyModified -> {
                        Toast.makeText(
                            requireContext(),
                            R.string.debug_invalidate_access_token_already_modified,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }
    }

    private fun onDebugInvalidateAccessTokenLocal() {
        val accountId = account?.id
        if (!BuildConfig.DEBUG || accountId == null) {
            Toast.makeText(
                requireContext(),
                R.string.debug_invalidate_access_token_unavailable,
                Toast.LENGTH_SHORT,
            ).show()
            return
        }
        when (val outcome = authDebugActions.invalidateAccessTokenLocal(accountId)) {
            is Outcome.Success -> {
                Toast.makeText(
                    requireContext(),
                    R.string.debug_invalidate_access_token_local_done,
                    Toast.LENGTH_SHORT,
                ).show()
            }

            is Outcome.Failure -> {
                when (outcome.error) {
                    is AuthDebugActions.Error.AccountNotFound,
                    is AuthDebugActions.Error.NoOAuthState,
                    is AuthDebugActions.Error.CannotModifyAccessToken,
                    is AuthDebugActions.Error.AlreadyModified,
                    -> {
                        Toast.makeText(
                            requireContext(),
                            R.string.debug_invalidate_access_token_unavailable,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }
    }

    private fun onDebugForceAuthFailure() {
        val accountId = account?.id
        if (!BuildConfig.DEBUG || accountId == null) {
            Toast.makeText(requireContext(), R.string.debug_force_auth_failure_unavailable, Toast.LENGTH_SHORT).show()
            return
        }
        when (val outcome = authDebugActions.forceAuthFailure(accountId)) {
            is Outcome.Success -> {
                Toast.makeText(requireContext(), R.string.debug_force_auth_failure_done, Toast.LENGTH_SHORT).show()
            }

            is Outcome.Failure -> {
                when (outcome.error) {
                    is AuthDebugActions.Error.AccountNotFound -> Toast.makeText(
                        requireContext(),
                        R.string.debug_force_auth_failure_unavailable,
                        Toast.LENGTH_SHORT,
                    ).show()

                    is AuthDebugActions.Error.NoOAuthState -> {
                        // Clearing is already the desired state; still report done so user knows it's in effect
                        Toast.makeText(
                            requireContext(),
                            R.string.debug_force_auth_failure_done,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }

                    is AuthDebugActions.Error.CannotModifyAccessToken,
                    is AuthDebugActions.Error.AlreadyModified,
                    -> {
                        // Not relevant to this action, but keep exhaustive when; show generic unavailable
                        Toast.makeText(
                            requireContext(),
                            R.string.debug_invalidate_access_token_unavailable,
                            Toast.LENGTH_SHORT,
                        ).show()
                    }
                }
            }
        }
    }

    private fun updateFooterText() {
        val currentFolder = this.currentFolder
        val account = this.account

        val footerText = if (initialMessageListLoad) {
            null
        } else if (localSearch.isManualSearch || currentFolder == null || account == null) {
            null
        } else if (currentFolder.loading) {
            getString(R.string.status_loading_more)
        } else if (!currentFolder.moreMessages) {
            null
        } else if (account.displayCount == 0) {
            getString(R.string.message_list_load_more_messages_action)
        } else {
            getString(R.string.load_more_messages_fmt, account.displayCount)
        }

        updateFooterText(footerText)
    }

    override fun updateFooterText(text: String?) {
        val currentItems = adapter
            .viewItems
            .filter { it !is MessageListViewItem.Footer }
            .toMutableList()

        if (!text.isNullOrEmpty()) {
            currentItems.add(MessageListViewItem.Footer(text))
        }

        adapter.viewItems = currentItems
    }

    private fun selectAll() {
        if (adapter.viewItems.isEmpty()) {
            // Nothing to do if there are no messages
            return
        }

        adapter.selectAll()

        if (actionMode == null) {
            startAndPrepareActionMode()
        }

        computeBatchDirection()
        updateActionMode()
    }

    private fun toggleMessageSelect(messageListItem: MessageListItem) {
        adapter.toggleSelection(messageListItem)
        updateAfterSelectionChange()
    }

    private fun selectMessage(messageListItem: MessageListItem) {
        adapter.selectMessage(messageListItem)
        updateAfterSelectionChange()
    }

    private fun deselectMessage(messageListItem: MessageListItem) {
        adapter.deselectMessage(messageListItem)
        updateAfterSelectionChange()
    }

    private fun isMessageSelected(messageListItem: MessageListItem): Boolean {
        return adapter.isSelected(messageListItem)
    }

    private fun updateAfterSelectionChange() {
        if (adapter.selectedCount == 0) {
            actionMode?.finish()
            actionMode = null
            return
        }

        if (actionMode == null) {
            startAndPrepareActionMode()
        }

        computeBatchDirection()
        updateActionMode()
    }

    override fun onToggleMessageSelection(item: MessageListItem) {
        toggleMessageSelect(item)
    }

    override fun onToggleMessageFlag(item: MessageListItem) {
        setFlag(item, Flag.FLAGGED, !item.isStarred)
    }

    private fun updateActionMode() {
        val actionMode = actionMode ?: error("actionMode == null")
        actionMode.title = getString(MessageListApiR.string.actionbar_selected, adapter.selectedCount)
        actionModeCallback.showSelectAll(!adapter.isAllSelected)

        actionMode.invalidate()
    }

    private fun computeBatchDirection() {
        val selectedMessages = adapter.selectedMessages
        val notAllRead = !selectedMessages.all { it.isRead }
        val notAllStarred = !selectedMessages.all { it.isStarred }

        actionModeCallback.showMarkAsRead(notAllRead)
        actionModeCallback.showFlag(notAllStarred)
    }

    private fun setFlag(messageListItem: MessageListItem, flag: Flag, newState: Boolean) {
        val account = messageListItem.account
        if (showingThreadedList && messageListItem.threadCount > 1) {
            val threadRootId = messageListItem.threadRoot
            messagingController.setFlagForThreads(account.id, listOf(threadRootId), flag, newState)
        } else {
            val messageId = messageListItem.messageId
            messagingController.setFlag(account.id, listOf(messageId), flag, newState)
        }

        computeBatchDirection()
    }

    private fun setFlagForSelected(flag: Flag, newState: Boolean) {
        if (adapter.selected.isEmpty()) return

        val messageMap = mutableMapOf<LegacyAccount, MutableList<MessageId>>()
        val threadMap = mutableMapOf<LegacyAccount, MutableList<Long>>()
        val accounts = mutableSetOf<LegacyAccount>()

        for (messageListItem in adapter.selectedMessages) {
            val account = messageListItem.account
            accounts.add(account)

            if (showingThreadedList && messageListItem.threadCount > 1) {
                val threadRootIdList = threadMap.getOrPut(account) { mutableListOf() }
                threadRootIdList.add(messageListItem.threadRoot)
            } else {
                val messageIdList = messageMap.getOrPut(account) { mutableListOf() }
                messageIdList.add(messageListItem.messageId)
            }
        }

        for (account in accounts) {
            messageMap[account]?.let { messageIds ->
                messagingController.setFlag(account.id, messageIds, flag, newState)
            }

            threadMap[account]?.let { threadRootIds ->
                messagingController.setFlagForThreads(account.id, threadRootIds, flag, newState)
            }
        }

        computeBatchDirection()
    }

    private fun onMove(message: MessageReference) {
        onMove(listOf(message))
    }

    private fun onMove(messages: List<MessageReference>) {
        if (!checkCopyOrMovePossible(messages, FolderOperation.MOVE)) return

        val folderId = when {
            isThreadDisplay -> messages.first().folderId
            isSingleFolderMode -> currentFolder!!.folderId
            else -> null
        }

        displayFolderChoice(
            operation = FolderOperation.MOVE,
            sourceFolderId = folderId,
            accountId = messages.first().accountId,
            messages = messages,
        )
    }

    private fun onCopy(message: MessageReference) {
        onCopy(listOf(message))
    }

    private fun onCopy(messages: List<MessageReference>) {
        if (!checkCopyOrMovePossible(messages, FolderOperation.COPY)) return

        val folderId = when {
            isThreadDisplay -> messages.first().folderId
            isSingleFolderMode -> currentFolder!!.folderId
            else -> null
        }

        displayFolderChoice(
            operation = FolderOperation.COPY,
            sourceFolderId = folderId,
            accountId = messages.first().accountId,
            messages = messages,
        )
    }

    private fun displayFolderChoice(
        operation: FolderOperation,
        sourceFolderId: FolderId?,
        accountId: AccountId,
        messages: List<MessageReference>,
    ) {
        // Remember the selected messages so they are available in the registerForActivityResult() callbacks
        activeMessages = messages

        val input = ChooseFolderResultContract.Input(
            accountId = accountId,
            currentFolderId = sourceFolderId,
        )
        when (operation) {
            FolderOperation.COPY -> chooseFolderForCopyLauncher.launch(input)
            FolderOperation.MOVE -> chooseFolderForMoveLauncher.launch(input)
        }
    }

    private fun handleChooseFolderResult(
        result: ChooseFolderResultContract.Result?,
        action: (FolderId, List<MessageReference>) -> Unit,
    ) {
        if (result == null) return

        val destinationFolderId = result.folderId
        val messages = activeMessages!!

        activeMessages = null

        setLastSelectedFolder(messages, destinationFolderId)

        action(destinationFolderId, messages)
    }

    private fun setLastSelectedFolder(messages: List<MessageReference>, folderId: FolderId) {
        val firstMessage = messages.firstOrNull() ?: return
        lastSelectedFolderStore.set(firstMessage.accountId, folderId)
    }

    private fun onArchive(message: MessageReference) {
        onArchive(listOf(message))
    }

    private fun onArchive(messages: List<MessageReference>) {
        if (!checkCopyOrMovePossible(messages, FolderOperation.MOVE)) return

        val controller = messagingController
        val isThreads = showingThreadedList
        mailActionHold.hold(MailActionHold.Kind.Archive, messages) {
            if (isThreads) controller.archiveThreads(messages) else controller.archiveMessages(messages)
        }
    }

    private fun groupMessagesByAccount(
        messages: List<MessageReference>,
    ): Map<LegacyAccount, List<MessageReference>> {
        return messages
            .groupBy { it.accountId }
            .mapNotNull { (accountId, messagesInAccount) ->
                accountManager.findById(accountId)?.let { account -> account to messagesInAccount }
            }
            .toMap()
    }

    private fun onSpam(messages: List<MessageReference>, count: Int) {
        if (interactionSettings.isConfirmSpam) {
            // remember the message selection for #onCreateDialog(int)
            activeMessages = messages
            showDialog(R.id.dialog_confirm_spam, count)
        } else {
            onSpamConfirmed(messages)
        }
    }

    private fun onSpamConfirmed(messages: List<MessageReference>) {
        if (!checkCopyOrMovePossible(messages, FolderOperation.MOVE)) return

        // One undo for the whole selection, though each account's mail goes to its own spam folder.
        val moves = groupMessagesByAccount(messages).flatMap { (account, messagesInAccount) ->
            account.spamFolderId?.let { spamFolderId ->
                copyOrMoveCalls(messagesInAccount, spamFolderId, FolderOperation.MOVE)
            }.orEmpty()
        }
        mailActionHold.hold(MailActionHold.Kind.Spam, messages) { moves.forEach { it() } }
    }

    private fun checkCopyOrMovePossible(messages: List<MessageReference>, operation: FolderOperation): Boolean {
        if (messages.isEmpty()) return false

        val account = accountManager.findById(messages.first().accountId) ?: return false
        if (operation == FolderOperation.MOVE &&
            !messagingController.isMoveCapable(account.id) ||
            operation == FolderOperation.COPY &&
            !messagingController.isCopyCapable(account.id)
        ) {
            return false
        }

        for (message in messages) {
            if (operation == FolderOperation.MOVE &&
                !messagingController.isMoveCapable(message) ||
                operation == FolderOperation.COPY &&
                !messagingController.isCopyCapable(message)
            ) {
                val toast = Toast.makeText(
                    activity,
                    R.string.move_copy_cannot_copy_unsynced_message,
                    Toast.LENGTH_LONG,
                )
                toast.show()
                return false
            }
        }

        return true
    }

    private fun copy(messages: List<MessageReference>, folderId: FolderId) {
        copyOrMove(messages, folderId, FolderOperation.COPY)
    }

    private fun move(messages: List<MessageReference>, folderId: FolderId) {
        copyOrMove(messages, folderId, FolderOperation.MOVE)
    }

    private fun copyOrMove(
        messages: List<MessageReference>,
        destinationFolderId: FolderId,
        operation: FolderOperation,
    ) {
        if (!checkCopyOrMovePossible(messages, operation)) return

        val calls = copyOrMoveCalls(messages, destinationFolderId, operation)
        if (operation == FolderOperation.MOVE) {
            val moved = messages.filterNot { it.folderId == destinationFolderId }
            mailActionHold.hold(MailActionHold.Kind.Move(destinationFolderId), moved) { calls.forEach { it() } }
        } else {
            calls.forEach { it() }
        }
    }

    /**
     * The controller calls that copy or move [messages], one per folder they are in, with everything they need
     * captured now so they can be run later, when the list may be gone.
     */
    private fun copyOrMoveCalls(
        messages: List<MessageReference>,
        destinationFolderId: FolderId,
        operation: FolderOperation,
    ): List<() -> Unit> {
        val controller = messagingController
        val isThreads = showingThreadedList
        val folderMap = messages.asSequence()
            .filterNot { it.folderId == destinationFolderId }
            .groupBy { it.folderId }

        return folderMap.mapNotNull { (folderId, messagesInFolder) ->
            val account = accountManager.findById(messagesInFolder.first().accountId)
            if (account == null) {
                logger.debug(logTag) {
                    "Account for message ${messagesInFolder.first()} not found, skipping copy/move operation"
                }
                return@mapNotNull null
            }

            val accountId = account.id
            when (operation) {
                FolderOperation.MOVE if isThreads -> {
                    { controller.moveMessagesInThread(accountId, folderId, messagesInFolder, destinationFolderId) }
                }

                FolderOperation.MOVE -> {
                    { controller.moveMessages(accountId, folderId, messagesInFolder, destinationFolderId) }
                }

                FolderOperation.COPY if isThreads -> {
                    { controller.copyMessagesInThread(accountId, folderId, messagesInFolder, destinationFolderId) }
                }

                FolderOperation.COPY -> {
                    { controller.copyMessages(accountId, folderId, messagesInFolder, destinationFolderId) }
                }
            }
        }
    }

    private fun onMoveToDraftsFolder(messages: List<MessageReference>) {
        account?.id?.let {
            messagingController.moveToDraftsFolder(it, currentFolder!!.folderId, messages)
        }
        activeMessages = null
    }

    override fun doPositiveClick(dialogId: Int) {
        when (dialogId) {
            R.id.dialog_confirm_spam -> {
                onSpamConfirmed(activeMessages!!)
                activeMessages = null
            }

            R.id.dialog_confirm_delete -> {
                onDeleteConfirmed(activeMessages!!)
                activeMessage = null
                adapter.activeMessage = null
            }

            R.id.dialog_confirm_mark_all_as_read -> {
                markAllAsRead()
            }

            R.id.dialog_confirm_empty_spam -> {
                account?.id?.let { messagingController.emptySpam(it) }
            }

            R.id.dialog_confirm_empty_trash -> {
                account?.id?.let { messagingController.emptyTrash(it) }
            }
        }
    }

    override fun doNegativeClick(dialogId: Int) {
        if (dialogId == R.id.dialog_confirm_spam || dialogId == R.id.dialog_confirm_delete) {
            val activeMessages = this.activeMessages ?: return
            if (activeMessages.size == 1) {
                // List item might have been swiped and is still showing the "swipe action background"
                resetSwipedView(activeMessages.first())
            }

            this.activeMessages = null
        }
    }

    private fun resetSwipedView(messageReference: MessageReference) {
        val recyclerView = this.recyclerView ?: return
        val itemTouchHelper = this.itemTouchHelper ?: return

        adapter.getItem(messageReference)?.let { messageListItem ->
            recyclerView.findViewHolderForItemId(messageListItem.uniqueId)?.let { viewHolder ->
                itemTouchHelper.stopSwipe(viewHolder)
                notifyItemChanged(messageListItem)
            }
        }
    }

    override fun dialogCancelled(dialogId: Int) {
        doNegativeClick(dialogId)
    }

    private fun checkMail() {
        val unifiedFolderRole = localSearch.unifiedFolderRole
        if (isSingleAccountMode && isSingleFolderMode) {
            val folderId = currentFolder!!.folderId
            account?.id?.let {
                messagingController.synchronizeMailbox(it, folderId, false, activityListener)
            }
            account?.id?.let { messagingController.sendPendingMessages(it, activityListener) }
        } else if (unifiedFolderRole != null) {
            unifiedFolderSynchronizer.synchronize(unifiedFolderRole, activityListener)
        } else if (allAccounts) {
            messagingController.checkMail(null, true, true, false, activityListener)
        } else {
            for (accountId in accountIds) {
                val account = accountManager.findById(accountId)
                account?.id?.let { messagingController.checkMail(it, true, true, false, activityListener) }
            }
        }
    }

    override fun onStop() {
        // If we represent a remote search, then kill that before going back.
        if (isRemoteSearch && remoteSearchFuture != null) {
            try {
                logger.info(logTag) { "Remote search in progress, attempting to abort..." }

                // Canceling the future stops any message fetches in progress.
                val cancelSuccess = remoteSearchFuture!!.cancel(true) // mayInterruptIfRunning = true
                if (!cancelSuccess) {
                    logger.error(logTag) { "Could not cancel remote search future." }
                }

                // Stopped before it finished, so it runs again when the list is back.
                if (senderServerSearch.isRunning) {
                    senderServerSearch = SenderServerSearchStatus.NotStarted
                }

                // Closing the folder will kill off the connection if we're mid-search.
                val searchAccount = account!!

                // Send a remoteSearchFinished() message for good measure.
                activityListener.remoteSearchFinished(
                    currentFolder!!.folderId,
                    0,
                    searchAccount.remoteSearchNumResults,
                    null,
                )
            } catch (e: Exception) {
                // Since the user is going back, log and squash any exceptions.
                logger.error(logTag, e) { "Could not abort remote search before going back" }
            }
        }

        super.onStop()
    }

    fun openMessage(messageReference: MessageReference) {
        fragmentListener.openMessage(messageReference)
    }

    override fun onReverseSort() {
        changeSort(sortType)
    }

    private val selectedMessage: MessageReference?
        get() = selectedMessageListItem?.messageReference

    private val selectedMessageListItem: MessageListItem?
        get() {
            val recyclerView = recyclerView ?: return null
            val focusedView = recyclerView.focusedChild ?: return null
            val viewHolder = recyclerView.findContainingViewHolder(focusedView) as? MessageViewHolder ?: return null
            return viewHolder.itemKey?.let { adapter.getItemByKey(it) }
        }

    /**
     * Unsubscribes from the selected message without opening it.
     *
     * The list is where bulk mail is triaged, and until now the only way to leave a mailing list was to open
     * the message and find the action in an overflow menu. The header this needs is already stored with every
     * message, so this costs a database read rather than a fetch.
     */
    private fun onUnsubscribeSelected() {
        val selected = adapter.selectedMessages.singleOrNull() ?: return
        val messageReference = selected.messageReference
        // The row names the sender: only mail received from a list says how to leave it.
        val sender = selected.displayAddress?.address

        viewLifecycleOwner.lifecycleScope.launch {
            val unsubscribeUri = withContext(Dispatchers.IO) {
                runCatching { messageRepository.getUnsubscribeUri(messageReference) }.getOrNull()
            }

            if (unsubscribeUri == null) {
                Toast.makeText(activity, R.string.unsubscribe_unavailable, Toast.LENGTH_SHORT).show()
                return@launch
            }

            sender?.let(::recordUnsubscribe)
            startUnsubscribe(messageReference, unsubscribeUri)
        }
    }

    /**
     * Notes the unsubscribe, so mail the sender keeps sending is pointed out. Recorded when the request is sent or the
     * sender's page or address is opened, which is as far as the app can follow.
     */
    private fun recordUnsubscribe(senderAddress: String) {
        unsubscribeHistory.recordUnsubscribe(senderAddress, clock.now().toEpochMilliseconds())
    }

    /**
     * The sender a "mail from this sender" list is for, or `null` for any other list.
     */
    private val senderAddress: String?
        get() = localSearch.senderSearchAddress

    /**
     * Archives or deletes everything listed, after saying how much and from whom. Deleting moves to the trash: the
     * list leaves out what is already there, so nothing is deleted for good from here.
     */
    private fun confirmSenderBulkAction(archive: Boolean) {
        val address = senderAddress ?: return
        val messages = currentMessageListItems.orEmpty().map { it.messageReference }
        if (messages.isEmpty()) return

        val message = resources.getQuantityString(
            if (archive) R.plurals.sender_archive_all_confirm else R.plurals.sender_delete_all_confirm,
            messages.size,
            messages.size,
            address,
        )

        MaterialAlertDialogBuilder(requireContext())
            .setMessage(message)
            .setPositiveButton(if (archive) R.string.sender_archive_all_action else R.string.sender_delete_all_action) {
                    _,
                    _,
                ->
                if (archive) onArchive(messages) else onDeleteConfirmed(messages)
            }
            .setNegativeButton(BaseR.string.cancel_action, null)
            .show()
    }

    /**
     * Leaves the sender's list using their newest message, which carries their current unsubscribe address. A
     * one-click unsubscribe is sent from the app once the reader confirms; otherwise, or if the sender refuses it, the
     * sender's own page or address is opened as from the message view.
     */
    private fun onUnsubscribeFromSender() {
        val address = senderAddress ?: return
        val newest = currentMessageListItems?.maxByOrNull { it.messageDate }?.messageReference ?: return

        viewLifecycleOwner.lifecycleScope.launch {
            val oneClickUri = withContext(Dispatchers.IO) {
                runCatching { messageRepository.getOneClickUnsubscribeUri(newest) }.getOrNull()
            }
            if (oneClickUri == null) {
                unsubscribeElsewhere(newest, address)
                return@launch
            }

            MaterialAlertDialogBuilder(requireContext())
                .setMessage(getString(R.string.one_click_unsubscribe_confirm, address))
                .setPositiveButton(R.string.unsubscribe_action) { _, _ ->
                    sendOneClickUnsubscribe(newest, oneClickUri, address)
                }
                .setNegativeButton(BaseR.string.cancel_action, null)
                .show()
        }
    }

    private fun sendOneClickUnsubscribe(messageReference: MessageReference, uri: Uri, senderAddress: String) {
        viewLifecycleOwner.lifecycleScope.launch {
            if (oneClickUnsubscriber.unsubscribe(uri)) {
                recordUnsubscribe(senderAddress)
                Toast.makeText(activity, R.string.one_click_unsubscribe_done, Toast.LENGTH_SHORT).show()
            } else {
                Toast.makeText(activity, R.string.one_click_unsubscribe_failed, Toast.LENGTH_LONG).show()
                unsubscribeElsewhere(messageReference, senderAddress)
            }
        }
    }

    private suspend fun unsubscribeElsewhere(messageReference: MessageReference, senderAddress: String) {
        val unsubscribeUri = withContext(Dispatchers.IO) {
            runCatching { messageRepository.getUnsubscribeUri(messageReference) }.getOrNull()
        }

        if (unsubscribeUri == null) {
            Toast.makeText(activity, R.string.unsubscribe_unavailable, Toast.LENGTH_SHORT).show()
        } else {
            recordUnsubscribe(senderAddress)
            startUnsubscribe(messageReference, unsubscribeUri)
        }
    }

    private fun startUnsubscribe(messageReference: MessageReference, unsubscribeUri: UnsubscribeUri) {
        // Matches what the message view does, so unsubscribing means the same thing wherever it is started.
        val intent = when (unsubscribeUri) {
            is MailtoUnsubscribeUri -> Intent(requireContext(), MessageCompose::class.java).apply {
                action = Intent.ACTION_VIEW
                data = unsubscribeUri.uri
                putExtra(MessageCompose.EXTRA_ACCOUNT, messageReference.accountId.toString())
            }

            // The sender's own page, so it goes through the same check as a link in the message.
            is HttpsUnsubscribeUri -> {
                linkConfirmation.confirmAndOpen(requireContext(), unsubscribeUri.uri)
                return
            }

            else -> error("Unknown UnsubscribeUri - $unsubscribeUri")
        }

        startActivity(intent)
    }

    private val selectedMessages: List<MessageReference>
        get() = adapter.selectedMessages.map { it.messageReference }

    private val selectedMessagesCount
        get() = adapter.selectedCount

    override fun onDelete() {
        selectedMessage?.let { message ->
            onDelete(listOf(message), selectedMessagesCount)
        }
    }

    override fun toggleMessageSelect() {
        selectedMessageListItem?.let { messageListItem ->
            toggleMessageSelect(messageListItem)
        }
    }

    override fun onToggleFlagged() {
        selectedMessageListItem?.let { messageListItem ->
            setFlag(messageListItem, Flag.FLAGGED, !messageListItem.isStarred)
        }
    }

    override fun onToggleRead() {
        selectedMessageListItem?.let { messageListItem ->
            setFlag(messageListItem, Flag.SEEN, !messageListItem.isRead)
        }
    }

    override fun onMove() {
        selectedMessage?.let { message ->
            onMove(message)
        }
    }

    override fun onArchive() {
        selectedMessage?.let { message ->
            onArchive(message)
        }
    }

    override fun onCopy() {
        selectedMessage?.let { message ->
            onCopy(message)
        }
    }

    val isOutbox: Boolean
        get() = isSpecialFolder(account?.id?.let(
            outboxFolderManager::peekOutboxFolderId
        ))

    private val isInbox: Boolean
        get() = isSpecialFolder(account?.inboxFolderId)

    private val isArchiveFolder: Boolean
        get() = isSpecialFolder(account?.archiveFolderId)

    private val isSpamFolder: Boolean
        get() = isSpecialFolder(account?.spamFolderId)

    private fun isSpecialFolder(specialFolderId: FolderId?): Boolean {
        val folderId = specialFolderId ?: return false
        val currentFolder = currentFolder ?: return false
        return currentFolder.folderId == folderId
    }

    private val isRemoteFolder: Boolean
        get() {
            if (localSearch.isManualSearch || isOutbox) return false

            val accountId = account?.id
            return if (accountId == null || !messagingController.isMoveCapable(accountId)) {
                // For POP3 accounts only the Inbox is a remote folder.
                isInbox
            } else {
                true
            }
        }

    private val isManualSearch: Boolean
        get() = localSearch.isManualSearch

    private fun shouldShowExpungeAction(): Boolean {
        val account = this.account ?: return false
        return account.expungePolicy == Expunge.EXPUNGE_MANUALLY && messagingController.supportsExpunge(account.id)
    }

    private fun onRemoteSearch() {
        // Remote search is useless without the network.
        if (hasConnectivity == true) {
            onRemoteSearchRequested()
        } else {
            Toast.makeText(activity, getText(R.string.remote_search_unavailable_no_network), Toast.LENGTH_SHORT).show()
        }
    }

    /**
     * Whether the server can be asked about this search.
     *
     * Deliberately not limited to a single folder or a single account. Both of those limits used to be here, and
     * between them they turned the server search off in the two places people most want it: the unified inbox,
     * which names no folder, and any search for something that has since been filed away.
     */
    private val isRemoteSearchAllowed: Boolean
        get() = isManualSearch && searchableAccountIds.isNotEmpty() && if (senderAddress != null) {
            // The sender's list searches the server by itself, and can be asked again once that is done.
            !senderServerSearch.isRunning
        } else {
            !isRemoteSearch
        }

    /**
     * The accounts this search covers whose server can be searched, which is not all of them - POP3 cannot.
     */
    private val searchableAccountIds: List<AccountId>
        get() {
            val inScope = accounts.map { it.id }.takeIf { it.isNotEmpty() } ?: listOfNotNull(account?.id)

            return inScope.filter { messagingController.isRemoteSearchSupported(it) }
        }

    fun onSearchRequested(query: String): Boolean {
        val folderId = currentFolder?.folderId
        return fragmentListener.startSearch(query, account?.id, folderId)
    }

    private fun setMessageList(messageListInfo: MessageListInfo) {
        val messageListItems = messageListInfo.messageListItems
        if (isThreadDisplay && messageListItems.isEmpty()) {
            goBack()
            return
        }

        hasRemoteFolders = messageListInfo.hasRemoteFolders
        swipeRefreshLayout?.let { swipeRefreshLayout ->
            swipeRefreshLayout.isRefreshing = false
            swipeRefreshLayout.isEnabled = isPullToRefreshAllowed
        }

        if (isThreadDisplay) {
            if (messageListItems.isNotEmpty()) {
                val strippedSubject = messageListItems.first().subject?.let { Utility.stripSubject(it) }
                threadTitle = if (strippedSubject.isNullOrEmpty()) {
                    getString(R.string.general_no_subject)
                } else {
                    strippedSubject
                }
                updateTitle()
            } else {
                // TODO: empty thread view -> return to full message list
            }
        }

        currentMessageListItems = messageListItems
        updateViewItems(messageListItems)
        updateEmptyState(messageListInfo)

        rememberedSelected?.let {
            rememberedSelected = null
            adapter.restoreSelected(it)
        }

        messageListItems
            .map { it.account }
            .toSet()
            .forEach { account -> messagingController.checkAuthenticationProblem(account.id) }

        resetActionMode()
        computeBatchDirection()

        invalidateMenu()

        if (initialMessageListLoad) {
            // Tells the system the message list is shown, so startup benchmarks can measure the time to full display.
            activity?.reportFullyDrawn()
        }
        initialMessageListLoad = false

        currentFolder?.let { currentFolder ->
            currentFolder.moreMessages = messageListInfo.hasMoreMessages
            updateFooterText()
        }
    }

    private fun updateEmptyState(messageListInfo: MessageListInfo) {
        val isEmpty = messageListInfo.messageListItems.isEmpty()
        isShowingUnsyncedFolders = isEmpty && messageListInfo.hasUnsyncedFolders

        // Results of a running remote search are still to come
        val isShowingEmptyState = isEmpty && remoteSearchFuture == null

        val emptyView = emptyView ?: return
        emptyView.isVisible = isShowingEmptyState
        if (!isShowingEmptyState) return

        val emptyState = MessageListEmptyState.of(
            isSearch = isManualSearch,
            hasUnsyncedFolders = messageListInfo.hasUnsyncedFolders,
            isPullToSyncAllowed = isCheckMailAllowed,
        )
        emptyView.findViewById<MaterialTextView>(R.id.message_list_empty_message).setText(emptyState.messageResId)
        emptyView.findViewById<MaterialTextView>(R.id.message_list_empty_hint).apply {
            isVisible = emptyState.hintResId != null
            emptyState.hintResId?.let(::setText)
        }
    }

    private fun resetActionMode() {
        if (!isResumed) return

        if (!isActive || adapter.selected.isEmpty()) {
            actionMode?.finish()
            actionMode = null
            return
        }

        if (actionMode == null) {
            startAndPrepareActionMode()
        }

        updateActionMode()
    }

    private fun startAndPrepareActionMode() {
        actionMode = fragmentListener.startSupportActionMode(actionModeCallback)
        actionMode?.invalidate()
    }

    override fun finishActionMode() {
        actionMode?.finish()
    }

    override fun remoteSearchFinished() {
        remoteSearchFuture = null
        legacyViewModel.getMessageListLiveData().value?.let(::updateEmptyState)
    }

    private fun updateSenderServerSearch(status: SenderServerSearchStatus) {
        if (senderAddress == null || status == senderServerSearch) return

        senderServerSearch = status
        if (!status.isRunning) {
            swipeRefreshLayout?.isEnabled = isPullToRefreshAllowed
        }

        updateTitle()
        invalidateMenu()
    }

    override fun setActiveMessage(messageReference: MessageReference?) {
        activeMessage = messageReference

        rememberSortOverride(messageReference)

        // Reload message list with modified query that always includes the active message
        if (isAdded) {
            loadMessageList()
        }

        // Redraw list immediately
        if (::adapter.isInitialized) {
            adapter.activeMessage = activeMessage

            if (messageReference != null) {
                scrollToMessage(messageReference)
            }
        }
    }

    override fun onFullyActive() {
        maybeShowFloatingActionButton()
    }

    private fun maybeShowFloatingActionButton() {
        floatingActionButton?.isVisible = true
    }

    private fun maybeHideFloatingActionButton() {
        floatingActionButton?.isGone = true
    }

    // For the last N displayed messages we remember the original 'read' and 'starred' state of the messages. We pass
    // this information to MessageListLoader so messages can be sorted according to these remembered values and not the
    // current state. This way messages, that are marked as read/unread or starred/not starred while being displayed,
    // won't immediately change position in the message list if the list is sorted by these fields.
    // The main benefit is that the swipe to next/previous message feature will work in a less surprising way.
    private fun rememberSortOverride(messageReference: MessageReference?) {
        val messageSortOverrides = legacyViewModel.messageSortOverrides

        if (messageReference == null) {
            messageSortOverrides.clear()
            return
        }

        if (sortType != SortType.SORT_UNREAD && sortType != SortType.SORT_FLAGGED) return

        val messageListItem = adapter.getItem(messageReference) ?: return

        val existingEntry = messageSortOverrides.firstOrNull { it.first == messageReference }
        if (existingEntry != null) {
            messageSortOverrides.remove(existingEntry)
            messageSortOverrides.addLast(existingEntry)
        } else {
            messageSortOverrides.addLast(
                messageReference to MessageSortOverride(messageListItem.isRead, messageListItem.isStarred),
            )
            if (messageSortOverrides.size > MAXIMUM_MESSAGE_SORT_OVERRIDES) {
                messageSortOverrides.removeFirst()
            }
        }
    }

    private fun scrollToMessage(messageReference: MessageReference) {
        val recyclerView = recyclerView ?: return
        val messageListItem = adapter.getItem(messageReference) ?: return
        val position = adapter.getPosition(messageListItem) ?: return

        val linearLayoutManager = recyclerView.layoutManager as LinearLayoutManager
        val firstVisiblePosition = linearLayoutManager.findFirstCompletelyVisibleItemPosition()
        val lastVisiblePosition = linearLayoutManager.findLastCompletelyVisibleItemPosition()
        if (position !in firstVisiblePosition..lastVisiblePosition) {
            recyclerView.smoothScrollToPosition(position)
        }
    }

    private val isMarkAllAsReadSupported: Boolean
        get() = isSingleAccountMode && isSingleFolderMode && !isOutbox

    private fun confirmMarkAllAsRead() {
        if (interactionSettings.isConfirmMarkAllRead) {
            showDialog(R.id.dialog_confirm_mark_all_as_read)
        } else {
            markAllAsRead()
        }
    }

    private fun markAllAsRead() {
        if (isMarkAllAsReadSupported) {
            account?.id?.let {
                messagingController.markAllMessagesRead(it, currentFolder!!.folderId)
            }
        }
    }

    private fun invalidateMenu() {
        activity?.invalidateMenu()
    }

    private val isCheckMailSupported: Boolean
        get() = allAccounts || !isSingleAccountMode || !isSingleFolderMode || isRemoteFolder

    private val isCheckMailAllowed: Boolean
        get() = !isManualSearch && isCheckMailSupported && hasRemoteFolders

    private val isPullToRefreshAllowed: Boolean
        get() = isRemoteSearchAllowed || isCheckMailAllowed

    private var itemSelectedOnSwipeStart = false

    private val swipeListener = object : MessageListSwipeListener {
        override fun onSwipeStarted(item: MessageListItem, action: SwipeAction) {
            swipeRefreshLayout?.isEnabled = false
            itemSelectedOnSwipeStart = isMessageSelected(item)
            if (itemSelectedOnSwipeStart && action != SwipeAction.ToggleSelection) {
                deselectMessage(item)
            }
        }

        override fun onSwipeActionChanged(item: MessageListItem, action: SwipeAction) {
            if (action == SwipeAction.ToggleSelection) {
                if (itemSelectedOnSwipeStart && !isMessageSelected(item)) {
                    selectMessage(item)
                }
            } else if (isMessageSelected(item)) {
                deselectMessage(item)
            }
        }

        override fun onSwipeAction(item: MessageListItem, action: SwipeAction) {
            if (action.removesItem || action == SwipeAction.ToggleSelection) {
                itemSelectedOnSwipeStart = false
            }

            when (action) {
                SwipeAction.None -> Unit
                SwipeAction.ToggleSelection -> {
                    toggleMessageSelect(item)
                }

                SwipeAction.ToggleRead -> {
                    setFlag(item, Flag.SEEN, !item.isRead)
                }

                SwipeAction.ToggleStar -> {
                    setFlag(item, Flag.FLAGGED, !item.isStarred)
                }

                SwipeAction.ArchiveDisabled ->
                    Snackbar
                        .make(
                            requireNotNull(view),
                            R.string.archiving_not_available_for_this_account,
                            Snackbar.LENGTH_LONG,
                        )
                        .show()

                SwipeAction.ArchiveSetupArchiveFolder -> setupArchiveFolderDialogFragmentFactory.show(
                    accountUuid = item.account.id.toString(),
                    fragmentManager = parentFragmentManager,
                )

                SwipeAction.Archive -> {
                    onArchive(item.messageReference)
                }

                SwipeAction.Delete -> {
                    onDelete(listOf(item.messageReference), item.threadCount)
                }

                SwipeAction.Spam -> {
                    onSpam(listOf(item.messageReference), item.threadCount)
                }

                SwipeAction.Move -> {
                    val messageReference = item.messageReference
                    resetSwipedView(messageReference)
                    onMove(messageReference)
                }
            }
        }

        override fun onSwipeEnded(item: MessageListItem) {
            swipeRefreshLayout?.isEnabled = isPullToRefreshAllowed
            if (itemSelectedOnSwipeStart && !isMessageSelected(item)) {
                selectMessage(item)
            }
        }
    }

    private fun notifyItemChanged(item: MessageListItem) {
        val position = adapter.getPosition(item) ?: return
        adapter.notifyItemChanged(position)
    }

    private val swipeActionSupportProvider = SwipeActionSupportProvider { item, action ->
        when (action) {
            SwipeAction.None -> false
            SwipeAction.ToggleSelection -> true
            SwipeAction.ToggleRead -> !isOutbox
            SwipeAction.ToggleStar -> !isOutbox
            SwipeAction.Archive, SwipeAction.ArchiveDisabled, SwipeAction.ArchiveSetupArchiveFolder -> {
                !isOutbox && item.folderId != item.account.archiveFolderId
            }

            SwipeAction.Delete -> true
            SwipeAction.Move -> !isOutbox && messagingController.isMoveCapable(item.account.id)
            SwipeAction.Spam -> {
                !isOutbox && item.account.hasSpamFolder() &&
                    item.folderId != item.account.spamFolderId
            }
        }
    }

    override fun filterInAppNotificationEvents(notification: InAppNotification): Boolean {
        val accountId = notification.accountId
        return notification !is SentFolderNotFoundNotification &&
            accountId != null &&
            accountId in accountIds
    }

    override fun onNotificationActionClicked(action: NotificationAction) = onNotificationActionClick(action)

    override fun onNotificationActionClick(action: NotificationAction) {
        when (action) {
            is NotificationAction.UpdateIncomingServerSettings ->
                FeatureLauncherActivity.launch(
                    context = requireContext(),
                    target = FeatureLauncherTarget.AccountEditIncomingSettings(action.accountId),
                )

            is NotificationAction.UpdateOutgoingServerSettings ->
                FeatureLauncherActivity.launch(
                    context = requireContext(),
                    target = FeatureLauncherTarget.AccountEditOutgoingSettings(action.accountId),
                )

            is NotificationAction.OpenNotificationCentre ->
                errorNotificationsDialogFragmentFactory.show(fragmentManager = childFragmentManager)

            else -> Unit
        }
    }

    internal inner class MessageListActivityListener : SimpleMessagingListener() {
        private val lock = Any()

        @GuardedBy("lock")
        private var folderCompleted = 0

        @GuardedBy("lock")
        private var folderTotal = 0

        override fun remoteSearchFailed(folderServerId: String?, err: String?) {
            handler.post {
                if (senderAddress != null) {
                    updateSenderServerSearch(SenderServerSearchStatus.Failed)
                }

                activity?.let { activity ->
                    Toast.makeText(activity, R.string.remote_search_error, Toast.LENGTH_LONG).show()
                }
            }
        }

        override fun remoteSearchStarted(folderId: FolderId) {
            handler.progress(true)
            if (!showsServerSearchInTitle) {
                handler.updateFooter(getString(R.string.remote_search_sending_query))
            }
        }

        override fun enableProgressIndicator(enable: Boolean) {
            handler.progress(enable)
        }

        override fun remoteSearchFinished(
            folderId: FolderId,
            numResults: Int,
            maxResults: Int,
            extraResults: List<String>?,
        ) {
            handler.progress(false)
            handler.remoteSearchFinished()
            handler.post { updateSenderServerSearch(senderServerSearch.finished()) }

            extraSearchResults = extraResults
            if (extraResults != null && extraResults.isNotEmpty()) {
                handler.updateFooter(String.format(getString(R.string.load_more_messages_fmt), maxResults))
            } else {
                handler.updateFooter(null)
            }
        }

        override fun remoteSearchServerQueryComplete(folderId: FolderId, numResults: Int, maxResults: Int) {
            handler.progress(true)
            handler.post { updateSenderServerSearch(senderServerSearch.withFolderSearched(numResults)) }

            val footerText = if (maxResults != 0 && numResults > maxResults) {
                resources.getQuantityString(
                    R.plurals.remote_search_downloading_limited,
                    maxResults,
                    maxResults,
                    numResults,
                )
            } else {
                resources.getQuantityString(R.plurals.remote_search_downloading, numResults, numResults)
            }

            if (!showsServerSearchInTitle) {
                handler.updateFooter(footerText)
            }
            informUserOfStatus()
        }

        /**
         * The sender view says how its server search is going under the address. It searches folder after folder,
         * so the footer would also show a count for each one - mostly "Fetching 0 results".
         */
        private val showsServerSearchInTitle: Boolean
            get() = senderAddress != null

        private fun informUserOfStatus() {
            handler.refreshTitle()
        }

        override fun synchronizeMailboxStarted(accountId: AccountId, folderId: FolderId) {
            if (updateForMe(accountId, folderId)) {
                handler.progress(true)
                handler.folderLoading(folderId, true)

                synchronized(lock) {
                    folderCompleted = 0
                    folderTotal = 0
                }

                informUserOfStatus()
            }
        }

        override fun synchronizeMailboxHeadersProgress(
            accountId: AccountId,
            folderServerId: String,
            completed: Int,
            total: Int,
        ) {
            synchronized(lock) {
                folderCompleted = completed
                folderTotal = total
            }

            informUserOfStatus()
        }

        override fun synchronizeMailboxHeadersFinished(
            accountId: AccountId,
            folderServerId: String,
            total: Int,
            completed: Int,
        ) {
            synchronized(lock) {
                folderCompleted = 0
                folderTotal = 0
            }

            informUserOfStatus()
        }

        override fun synchronizeMailboxProgress(accountId: AccountId, folderId: FolderId, completed: Int, total: Int) {
            synchronized(lock) {
                folderCompleted = completed
                folderTotal = total
            }

            informUserOfStatus()
        }

        override fun synchronizeMailboxFinished(accountId: AccountId, folderId: FolderId) {
            if (updateForMe(accountId, folderId)) {
                handler.progress(false)
                handler.folderLoading(folderId, false)
            }
        }

        override fun synchronizeMailboxFailed(accountId: AccountId, folderId: FolderId, message: String?) {
            if (updateForMe(accountId, folderId)) {
                handler.progress(false)
                handler.folderLoading(folderId, false)
            }
        }

        override fun checkMailFinished(context: Context?, accountId: AccountId?) {
            handler.progress(false)
        }

        private fun updateForMe(accountId: AccountId?, folderId: FolderId): Boolean {
            if (accountId == null || accountId !in accountIds) return false

            val folderIds = localSearch.folderIds
            return folderIds.isEmpty() || folderId in folderIds
        }

        fun getFolderCompleted(): Int {
            synchronized(lock) {
                return folderCompleted
            }
        }

        fun getFolderTotal(): Int {
            synchronized(lock) {
                return folderTotal
            }
        }
    }

    internal inner class ActionModeCallback : ActionMode.Callback {
        private var selectAll: MenuItem? = null
        private var markAsRead: MenuItem? = null
        private var markAsUnread: MenuItem? = null
        private var flag: MenuItem? = null
        private var unflag: MenuItem? = null
        private var disableMarkAsRead = false
        private var disableFlag = false

        override fun onPrepareActionMode(mode: ActionMode, menu: Menu): Boolean {
            selectAll = menu.findItem(R.id.select_all)
            markAsRead = menu.findItem(R.id.mark_as_read)
            markAsUnread = menu.findItem(R.id.mark_as_unread)
            flag = menu.findItem(R.id.flag)
            unflag = menu.findItem(R.id.unflag)

            // we don't support cross account actions atm
            if (!isSingleAccountMode) {
                val accounts = accountUuidsForSelected.mapNotNull { accountUuid ->
                    accountManager.findById(AccountIdFactory.of(accountUuid))
                }

                menu.findItem(R.id.move).isVisible = true
                menu.findItem(R.id.copy).isVisible = true

                // Disable archive/spam options here and maybe enable below when checking account capabilities
                menu.findItem(R.id.archive).isVisible = false
                menu.findItem(R.id.spam).isVisible = false

                for (account in accounts) {
                    setContextCapabilities(account, menu)
                }
            }

            menu.findItem(R.id.unsubscribe).isVisible = isSelectionUnsubscribable()
            updateMoveActions(menu)

            return true
        }

        /**
         * Offers the reader's pinned folders, and the folder picker, for what is selected.
         *
         * Only while the selection is all from one account: a folder belongs to one account, and mail cannot be
         * moved between accounts. A list that spans accounts - the unified inbox, a sender's list - otherwise hides
         * moving altogether, even when everything selected could be moved.
         */
        private fun updateMoveActions(menu: Menu) {
            val selectedAccount = accountUuidsForSelected.singleOrNull()
                ?.let { accountManager.findById(AccountIdFactory.of(it)) }
            if (selectedAccount == null || isOutbox || !messagingController.isMoveCapable(selectedAccount.id)) {
                pinnedFolderMenu.removeFrom(menu)
                return
            }

            menu.findItem(R.id.move).isVisible = true

            pinnedFolderMenu.addTo(
                menu = menu,
                accountId = selectedAccount.id,
                currentFolderId = adapter.selectedMessages.map { it.folderId }.distinct().singleOrNull(),
                title = moveToTitle(::getString),
                // The selection toolbar already holds delete, read and archive, so one pinned folder fits beside
                // them; the rest are in the overflow menu with the folder picker.
                alwaysShown = 1,
                onFolderChosen = { folderId ->
                    move(selectedMessages, folderId)
                    actionMode?.finish()
                },
            )
        }

        /**
         * Whether to offer unsubscribing for what is selected.
         *
         * Offered for a single message the classifier called a newsletter. That is a cheap test - the class is
         * already on the row - where the real one is not: knowing for certain means reading the message
         * headers, which is a database read per selected row and would run on every tap of a checkbox. The
         * exact check happens when the action is used, and says so plainly if there turns out to be no link.
         */
        private fun isSelectionUnsubscribable(): Boolean {
            val selected = adapter.selectedMessages.singleOrNull() ?: return false

            return selected.classification == MessageClass.NEWSLETTER
        }

        private val accountUuidsForSelected: Set<String>
            get() = adapter.selectedMessages.mapToSet { it.account.id.toString() }

        override fun onDestroyActionMode(mode: ActionMode) {
            actionMode = null
            selectAll = null
            markAsRead = null
            markAsUnread = null
            flag = null
            unflag = null

            adapter.clearSelected()
        }

        override fun onCreateActionMode(mode: ActionMode, menu: Menu): Boolean {
            mode.menuInflater.inflate(R.menu.message_list_context_menu, menu)

            setContextCapabilities(account, menu)
            return true
        }

        private fun setContextCapabilities(account: LegacyAccount?, menu: Menu) {
            if (!isSingleAccountMode || account == null) {
                // We don't support cross-account copy/move operations right now
                menu.findItem(R.id.move).isVisible = false
                menu.findItem(R.id.copy).isVisible = false

                if (account?.hasArchiveFolder() == true) {
                    menu.findItem(R.id.archive).isVisible = true
                }

                if (account?.hasSpamFolder() == true) {
                    menu.findItem(R.id.spam).isVisible = true
                }
            } else if (isOutbox) {
                menu.findItem(R.id.mark_as_read).isVisible = false
                menu.findItem(R.id.mark_as_unread).isVisible = false
                menu.findItem(R.id.archive).isVisible = false
                menu.findItem(R.id.copy).isVisible = false
                menu.findItem(R.id.flag).isVisible = false
                menu.findItem(R.id.unflag).isVisible = false
                menu.findItem(R.id.spam).isVisible = false
                menu.findItem(R.id.move).isVisible = false

                disableMarkAsRead = true
                disableFlag = true

                if (account.hasDraftsFolder()) {
                    menu.findItem(R.id.move_to_drafts).isVisible = true
                }
            } else {
                if (!messagingController.isCopyCapable(account.id)) {
                    menu.findItem(R.id.copy).isVisible = false
                }

                if (!messagingController.isMoveCapable(account.id)) {
                    menu.findItem(R.id.move).isVisible = false
                    menu.findItem(R.id.archive).isVisible = false
                    menu.findItem(R.id.spam).isVisible = false
                } else {
                    if (!account.hasArchiveFolder() || isArchiveFolder) {
                        menu.findItem(R.id.archive).isVisible = false
                    }

                    if (!account.hasSpamFolder() || isSpamFolder) {
                        menu.findItem(R.id.spam).isVisible = false
                    }
                }
            }
        }

        fun showSelectAll(show: Boolean) {
            selectAll?.isVisible = show
        }

        fun showMarkAsRead(show: Boolean) {
            if (!disableMarkAsRead) {
                markAsRead?.isVisible = show
                markAsUnread?.isVisible = !show
            }
        }

        fun showFlag(show: Boolean) {
            if (!disableFlag) {
                flag?.isVisible = show
                unflag?.isVisible = !show
            }
        }

        override fun onActionItemClicked(mode: ActionMode, item: MenuItem): Boolean {
            // In the following we assume that we can't move or copy mails to the same folder. Also that spam isn't
            // available if we are in the spam folder, same for archive.

            val endSelectionMode = when (item.itemId) {
                R.id.delete -> {
                    onDelete(selectedMessages, selectedMessagesCount)
                    true
                }

                R.id.mark_as_read -> {
                    setFlagForSelected(Flag.SEEN, true)
                    false
                }

                R.id.mark_as_unread -> {
                    setFlagForSelected(Flag.SEEN, false)
                    false
                }

                R.id.flag -> {
                    setFlagForSelected(Flag.FLAGGED, true)
                    false
                }

                R.id.unflag -> {
                    setFlagForSelected(Flag.FLAGGED, false)
                    false
                }

                R.id.select_all -> {
                    selectAll()
                    false
                }

                R.id.unsubscribe -> {
                    onUnsubscribeSelected()
                    true
                }

                R.id.archive -> {
                    onArchive(selectedMessages)
                    // TODO: Only finish action mode if all messages have been moved.
                    true
                }

                R.id.spam -> {
                    onSpam(selectedMessages, selectedMessagesCount)
                    // TODO: Only finish action mode if all messages have been moved.
                    true
                }

                R.id.move -> {
                    onMove(selectedMessages)
                    true
                }

                R.id.move_to_drafts -> {
                    onMoveToDraftsFolder(selectedMessages)
                    true
                }

                R.id.copy -> {
                    onCopy(selectedMessages)
                    true
                }

                else -> return false
            }

            if (endSelectionMode) {
                mode.finish()
            }

            return true
        }
    }

    private enum class FolderOperation {
        COPY,
        MOVE,
    }

    @Suppress("detekt.UnnecessaryAnnotationUseSiteTarget") // https://github.com/detekt/detekt/issues/8212
    private enum class Error(@param:StringRes val errorText: Int) {
        FolderNotFound(R.string.message_list_error_folder_not_found),
    }

    companion object {
        /**
         * Starts the list as [savedSearchId]'s saved search with its chips set to [searchFilters], or as a search
         * with those chips; see [SavedSearch].
         */
        fun applySavedSearch(
            fragment: MessageListFragmentBridgeContract,
            searchFilters: String?,
            savedSearchId: String?,
        ) {
            if (searchFilters == null && savedSearchId == null) return
            (fragment as? Fragment)?.arguments?.apply {
                putString(ARG_SEARCH_FILTERS, searchFilters)
                putString(ARG_SAVED_SEARCH_ID, savedSearchId)
            }
        }

        protected const val ARG_SEARCH_FILTERS = "searchFilters"
        protected const val ARG_SAVED_SEARCH_ID = "savedSearchId"
        protected const val ARG_SEARCH = "searchObject"
        protected const val ARG_THREADED_LIST = "showingThreadedList"
        protected const val ARG_IS_THREAD_DISPLAY = "isThreadedDisplay"
        protected const val ARG_ACTIVE_MESSAGE = "activeMessage"

        protected const val STATE_SELECTED_ACCOUNT_IDS = "selectedAccountIds"
        protected const val STATE_SELECTED_MESSAGE_IDS = "selectedMessageIds"
        protected const val STATE_ACTIVE_MESSAGES = "activeMessages"
        protected const val STATE_ACTIVE_MESSAGE = "activeMessage"
        protected const val STATE_REMOTE_SEARCH_PERFORMED = "remoteSearchPerformed"
        protected const val STATE_SEARCH_VIEW_QUERY = "searchViewQuery"
        protected const val STATE_SEARCH_VIEW_ICONIFIED = "searchViewIconified"
    }
}

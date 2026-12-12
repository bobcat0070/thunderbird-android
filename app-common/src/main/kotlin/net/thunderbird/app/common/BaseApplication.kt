package net.thunderbird.app.common

import android.app.Application
import android.content.Context
import android.content.res.Configuration
import android.content.res.Resources
import androidx.lifecycle.ProcessLifecycleOwner
import app.k9mail.feature.widget.message.list.MessageListWidgetManager
import app.k9mail.legacy.di.DI
import com.fsck.k9.Core
import com.fsck.k9.K9
import com.fsck.k9.MessagingListenerProvider
import com.fsck.k9.controller.LostSentMessageRecovery
import com.fsck.k9.controller.MessagingController
import com.fsck.k9.job.WorkManagerConfigurationProvider
import com.fsck.k9.mailstore.MessageReclassifier
import com.fsck.k9.notification.NotificationChannelManager
import com.fsck.k9.ui.base.AppLanguageManager
import com.fsck.k9.ui.base.extensions.currentLocale
import com.fsck.k9.ui.messageview.RemoteImageSenderStore
import com.fsck.k9.ui.settings.account.PinnedFolderStore
import java.util.Locale
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.MainScope
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.drop
import kotlinx.coroutines.flow.flowOn
import kotlinx.coroutines.flow.launchIn
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.onEach
import kotlinx.coroutines.launch
import net.thunderbird.app.common.feature.LoggerLifecycleObserver
import net.thunderbird.app.common.feature.blocklist.DomainBlocklistScheduler
import net.thunderbird.app.common.feature.impersonation.VerifiedSenderDomainsScheduler
import net.thunderbird.app.common.feature.mailboxstorage.MailboxStorageMessagingListener
import net.thunderbird.app.common.feature.mailscan.RecentMailDownloadScheduler
import net.thunderbird.app.common.feature.sentcheck.SentCheckMessagingListener
import net.thunderbird.app.common.feature.sentcheck.SentCheckScheduler
import net.thunderbird.app.common.feature.spamdigest.PendingSpamDigestImport
import net.thunderbird.app.common.feature.spamdigest.SpamArrivalMessagingListener
import net.thunderbird.app.common.feature.spamdigest.SpamDigestCatchUpListener
import net.thunderbird.app.common.feature.todaysummary.TodaySummaryScheduler
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.components.core.logging.file.FileLogSink
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.preference.GeneralSettingsManager
import net.thunderbird.core.ui.theme.manager.ThemeManager
import net.thunderbird.feature.blocklist.internal.DefaultBlocklistUpdater
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.PinnedFolderRepository
import net.thunderbird.feature.spamdigest.SpamDigestScheduler
import org.koin.android.ext.android.get
import org.koin.android.ext.android.inject
import org.koin.core.module.Module
import org.koin.core.qualifier.named
import androidx.work.Configuration as WorkManagerConfiguration

private const val TAG = "BaseApplication"

abstract class BaseApplication : Application(), WorkManagerConfiguration.Provider {

    private val messagingController: MessagingController by inject()
    private val messagingListenerProvider: MessagingListenerProvider by inject()
    private val themeManager: ThemeManager by inject()
    private val appLanguageManager: AppLanguageManager by inject()
    private val notificationChannelManager: NotificationChannelManager by inject()
    private val messageListWidgetManager: MessageListWidgetManager by inject()
    private val workManagerConfigurationProvider: WorkManagerConfigurationProvider by inject()
    private val messageReclassifier: MessageReclassifier by inject()
    private val spamDigestScheduler: SpamDigestScheduler by inject()
    private val verifiedSenderDomainsScheduler: VerifiedSenderDomainsScheduler by inject()
    private val recentMailDownloadScheduler: RecentMailDownloadScheduler by inject()
    private val todaySummaryScheduler: TodaySummaryScheduler by inject()
    private val domainBlocklistUpdater: DefaultBlocklistUpdater by inject()
    private val domainBlocklistScheduler: DomainBlocklistScheduler by inject()
    private val generalSettingsManager: GeneralSettingsManager by inject()
    private val spamArrivalMessagingListener: SpamArrivalMessagingListener by inject()
    private val mailboxStorageMessagingListener: MailboxStorageMessagingListener by inject()
    private val sentCheckMessagingListener: SentCheckMessagingListener by inject()
    private val sentCheckScheduler: SentCheckScheduler by inject()
    private val spamDigestCatchUpListener: SpamDigestCatchUpListener by inject()
    private val pendingSpamDigestImport: PendingSpamDigestImport by inject()
    private val accountManager: LegacyAccountManager by inject()
    protected val logger: Logger by inject()
    private val syncDebugFileLogSink: FileLogSink by inject(named("syncDebug"))

    private val appCoroutineScope: CoroutineScope = MainScope()
    private var appLanguageManagerInitialized = false

    override fun attachBaseContext(base: Context?) {
        Core.earlyInit()

        // Start Koin early so it is ready by the time content providers are initialized.
        DI.start(this, listOf(provideAppModule()))

        super.attachBaseContext(base)
    }

    override fun onCreate() {
        super.onCreate()

        K9.init(this)
        Core.init(this)
        initializeAppLanguage()
        updateNotificationChannelsOnAppLanguageChanges()
        themeManager.init()
        messageListWidgetManager.init()

        messagingListenerProvider.listeners.forEach(messagingController::addListener)
        messagingController.addListener(spamArrivalMessagingListener)
        messagingController.addListener(spamDigestCatchUpListener)
        messagingController.addListener(mailboxStorageMessagingListener)
        messagingController.addListener(sentCheckMessagingListener)
        val originalHandler = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler(ExceptionHandler(originalHandler, logger, syncDebugFileLogSink))

        ProcessLifecycleOwner.get().lifecycle.addObserver(LoggerLifecycleObserver(syncDebugFileLogSink))

        reclassifyStoredMessages()

        // Messages that earlier builds lost on sending are put in Drafts, for the user to decide about.
        appCoroutineScope.launch(Dispatchers.IO) {
            get<LostSentMessageRecovery>().moveLostMessagesToDrafts()
            sentCheckScheduler.ensureScheduled()
        }

        // Opens the small stores screens read from first thing, so their files are read in the background now rather
        // than on the main thread when a screen first needs them: each first read held the screen for a moment.
        appCoroutineScope.launch(Dispatchers.IO) {
            get<RemoteImageSenderStore>()
            get<PinnedFolderStore>()
            get<PinnedFolderRepository>()
        }

        // Puts the spam digest back on the schedule if nothing is waiting to send it, as after the app's data was
        // restored onto a new device. Each digest schedules the next, so this does nothing on an ordinary launch.
        appCoroutineScope.launch(Dispatchers.IO) {
            spamDigestScheduler.ensureScheduled()
        }

        appCoroutineScope.launch(Dispatchers.IO) {
            verifiedSenderDomainsScheduler.ensureScheduled()
        }

        appCoroutineScope.launch(Dispatchers.IO) {
            recentMailDownloadScheduler.ensureScheduled()
        }

        // The summary of the day is set for its time at startup, and again whenever it is turned on or off or its
        // time changes.
        generalSettingsManager.getConfigFlow()
            .map { it.interaction.isTodaySummaryEnabled to it.interaction.todaySummaryTime }
            .distinctUntilChanged()
            .onEach { todaySummaryScheduler.update() }
            .flowOn(Dispatchers.IO)
            .launchIn(appCoroutineScope)

        // Blocklists already on the device are put to use at once; missing or old ones are fetched in the
        // background. A change of tier or threat list is acted on straight away.
        appCoroutineScope.launch(Dispatchers.IO) {
            domainBlocklistUpdater.loadFromDevice()
            domainBlocklistScheduler.ensureScheduled()
        }
        generalSettingsManager.getConfigFlow()
            .map { it.domainBlocklist }
            .distinctUntilChanged()
            .drop(1)
            .onEach {
                domainBlocklistUpdater.loadFromDevice()
                domainBlocklistScheduler.updateNow()
            }
            .flowOn(Dispatchers.IO)
            .launchIn(appCoroutineScope)

        // Spam settings imported before the accounts they name are applied once those accounts exist.
        accountManager.observeAll()
            .onEach { pendingSpamDigestImport.applyAvailable() }
            .flowOn(Dispatchers.IO)
            .launchIn(appCoroutineScope)
    }

    /**
     * Brings stored mail up to the current classification rules, when a new build has changed them.
     *
     * Here rather than on a schedule because it is a one-off after an upgrade, and here rather than lazily
     * when the message list asks, because a list that reshuffles under the reader is worse than one that was
     * already right when it opened. Costs one preference read when there is nothing to do, which is every
     * launch but the first after the rules change.
     */
    private fun reclassifyStoredMessages() {
        appCoroutineScope.launch(Dispatchers.IO) {
            messageReclassifier.reclassifyIfRulesChanged()
        }
    }

    abstract fun provideAppModule(): Module

    private fun initializeAppLanguage() {
        appLanguageManager.init()
        applyOverrideLocaleToConfiguration()
        appLanguageManagerInitialized = true
        listenForAppLanguageChanges()
    }

    private fun applyOverrideLocaleToConfiguration() {
        appLanguageManager.getOverrideLocale()?.let { overrideLocale ->
            updateConfigurationWithLocale(superResources.configuration, overrideLocale)
        }
    }

    private fun listenForAppLanguageChanges() {
        appLanguageManager.overrideLocale
            .drop(1) // We already applied the initial value
            .onEach { overrideLocale ->
                val locale = overrideLocale ?: Locale.getDefault()
                updateConfigurationWithLocale(superResources.configuration, locale)
            }
            .launchIn(appCoroutineScope)
    }

    override fun onConfigurationChanged(newConfiguration: Configuration) {
        applyOverrideLocaleToConfiguration()
        super.onConfigurationChanged(superResources.configuration)
    }

    private fun updateConfigurationWithLocale(configuration: Configuration, locale: Locale) {
        logger.debug(tag = TAG) { "Updating application configuration with locale '$locale'" }

        val newConfiguration = Configuration(configuration).apply {
            currentLocale = locale
        }

        @Suppress("DEPRECATION")
        superResources.updateConfiguration(newConfiguration, superResources.displayMetrics)
    }

    private val superResources: Resources
        get() = super.getResources()

    // Creating a WebView instance triggers something that will cause the configuration of the Application's Resources
    // instance to be reset to the default, i.e. not containing our locale override. Unfortunately, we're not notified
    // about this event. So we're checking each time someone asks for the Resources instance whether we need to change
    // the configuration again. Luckily, right now (Android 11), the platform is calling this method right after
    // resetting the configuration.
    override fun getResources(): Resources {
        val resources = super.getResources()

        if (appLanguageManagerInitialized) {
            appLanguageManager.getOverrideLocale()?.let { overrideLocale ->
                if (resources.configuration.currentLocale != overrideLocale) {
                    logger.warn(tag = TAG) { "Resources configuration was reset. Re-applying locale override." }
                    appLanguageManager.applyOverrideLocale()
                    applyOverrideLocaleToConfiguration()
                }
            }
        }

        return resources
    }

    private fun updateNotificationChannelsOnAppLanguageChanges() {
        appLanguageManager.appLocale
            .distinctUntilChanged()
            .onEach { notificationChannelManager.updateChannels() }
            .launchIn(appCoroutineScope)
    }

    override val workManagerConfiguration: WorkManagerConfiguration
        get() = workManagerConfigurationProvider.getConfiguration()
}

package net.thunderbird.app.common.feature.spamdigest

import androidx.work.WorkerParameters
import com.fsck.k9.preferences.ExternalGlobalSettings
import net.thunderbird.app.common.feature.impersonation.LegacyKnownSendersSource
import net.thunderbird.app.common.feature.impersonation.LegacySenderChecksHistory
import net.thunderbird.app.common.feature.impersonation.LegacyStoredMailCounter
import net.thunderbird.app.common.feature.impersonation.SharedPreferencesVerifiedSenderDomainStore
import net.thunderbird.app.common.feature.impersonation.VerifiedSenderDomainScanner
import net.thunderbird.app.common.feature.impersonation.VerifiedSenderDomainStore
import net.thunderbird.app.common.feature.impersonation.VerifiedSenderDomainsScheduler
import net.thunderbird.app.common.feature.impersonation.VerifiedSenderDomainsWorker
import net.thunderbird.feature.impersonation.KnownSendersSource
import net.thunderbird.feature.impersonation.SenderChecksHistory
import net.thunderbird.feature.impersonation.StoredMailCounter
import net.thunderbird.feature.impersonation.internal.featureImpersonationDiModule
import net.thunderbird.feature.spamdigest.SpamAlertNotifier
import net.thunderbird.feature.spamdigest.SpamDigestAccounts
import net.thunderbird.feature.spamdigest.SpamDigestMailer
import net.thunderbird.feature.spamdigest.SpamDigestWorkNotification
import net.thunderbird.feature.spamdigest.SpamFolderBackgroundSync
import net.thunderbird.feature.spamdigest.SpamFolderReader
import net.thunderbird.feature.spamdigest.internal.featureSpamDigestDiModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

internal val appCommonFeatureSpamDigestDiModule = module {
    includes(featureSpamDigestDiModule)
    includes(featureImpersonationDiModule)

    factory<KnownSendersSource> {
        LegacyKnownSendersSource(
            accountManager = get(),
            recipientIndex = get(),
            verifiedSenderDomainStore = get(),
        )
    }
    factory<StoredMailCounter> {
        LegacyStoredMailCounter(accountManager = get(), messageStoreManager = get())
    }
    factory<SenderChecksHistory> {
        LegacySenderChecksHistory(
            accountManager = get(),
            messageStoreManager = get(),
            authenticationServerTrust = get(),
        )
    }
    single<VerifiedSenderDomainStore> { SharedPreferencesVerifiedSenderDomainStore(context = androidContext()) }
    factory { VerifiedSenderDomainScanner(accountManager = get(), messageStoreManager = get()) }
    factory { VerifiedSenderDomainsScheduler(workManager = get(), store = get(), clock = get()) }
    factory { (parameters: WorkerParameters) ->
        VerifiedSenderDomainsWorker(
            scanner = get(),
            store = get(),
            context = androidContext(),
            workerParams = parameters,
        )
    }

    factory {
        SpamSenderAssessor(
            authenticationServerTrust = get(),
            knownCorrespondents = get(),
            knownContacts = get(),
            recipientIndex = get(),
            impersonationChecker = get(),
            domainBlocklist = get(),
            plusAddressLeakChecker = get(),
        )
    }

    single {
        SpamDigestCatchUpListener(
            spamDigestScheduler = get(),
            logger = get(),
        )
    }

    single {
        SpamArrivalMessagingListener(
            accountManager = get(),
            messageStoreManager = get(),
            spamSenderAssessor = get(),
            spamArrivalListener = get(),
            clock = get(),
            logger = get(),
        )
    }

    factory<SpamAlertNotifier> {
        LegacySpamAlertNotifier(
            context = androidContext(),
            accountManager = get(),
            notificationChannelManager = get(),
            actionCreator = get(),
            resourceProvider = get(),
            logger = get(),
        )
    }

    single {
        PendingSpamDigestImport(
            context = androidContext(),
            settingsRepository = get(),
            accounts = get(),
            spamFolderBackgroundSync = get(),
        )
    }

    // Named, because several definitions bind ExternalGlobalSettings and Koin refuses a second unnamed one.
    factory(named("spamDigestExternalSettings")) {
        SpamDigestExternalSettings(settingsRepository = get(), accounts = get(), pendingImport = get())
    } bind ExternalGlobalSettings::class

    factory<SpamDigestWorkNotification> {
        LegacySpamDigestWorkNotification(context = androidContext(), notificationController = get())
    }

    factory<SpamFolderBackgroundSync> {
        LegacySpamFolderBackgroundSync(accountManager = get(), messageStoreManager = get())
    }

    factory<SpamDigestAccounts> {
        LegacySpamDigestAccounts(accountManager = get())
    }

    factory<SpamFolderReader> {
        LegacySpamFolderReader(
            accountManager = get(),
            messagingController = get(),
            messageStoreManager = get(),
            spamSenderAssessor = get(),
        )
    }

    factory<SpamDigestMailer> {
        LegacySpamDigestMailer(
            accountManager = get(),
            messagingController = get(),
            generalSettingsManager = get(),
            logger = get(),
        )
    }
}

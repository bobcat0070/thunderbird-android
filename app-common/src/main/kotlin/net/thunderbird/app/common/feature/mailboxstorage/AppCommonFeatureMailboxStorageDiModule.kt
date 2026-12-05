package net.thunderbird.app.common.feature.mailboxstorage

import com.fsck.k9.backend.BackendManager
import com.fsck.k9.mailstore.MailboxStorageStore
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.bind
import org.koin.dsl.module

/**
 * Binds the daily storage quota check, what it keeps for the account settings, and its notification.
 */
internal val appCommonFeatureMailboxStorageDiModule = module {
    single { SharedPreferencesMailboxStorageRecords(context = androidContext()) } bind MailboxStorageStore::class
    factory<MailboxStorageRecords> { get<SharedPreferencesMailboxStorageRecords>() }
    factory<StorageQuotaFetcher> {
        val backendManager = get<BackendManager>()
        StorageQuotaFetcher { accountId -> backendManager.getBackend(accountId).fetchStorageQuota() }
    }
    factory<MailboxNearlyFullNotifier> {
        LegacyMailboxNearlyFullNotifier(
            context = androidContext(),
            accountManager = get(),
            notificationChannelManager = get(),
            actionCreator = get(),
            resourceProvider = get(),
            logger = get(),
        )
    }
    factory {
        MailboxStorageChecker(records = get(), fetcher = get(), notifier = get(), clock = get())
    }
    single {
        MailboxStorageMessagingListener(
            accountManager = get(),
            mailboxStorageChecker = get(),
            logger = get(),
        )
    }
}

package net.thunderbird.app.common.feature.sentcheck

import androidx.work.WorkerParameters
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

/**
 * Binds the check that sent mail really went out, its schedule and its notification.
 */
internal val appCommonFeatureSentCheckDiModule = module {
    single<SentMailRecords> { SharedPreferencesSentMailRecords(context = androidContext()) }
    factory<SentMailbox> {
        LegacySentMailbox(
            accountManager = get(),
            messageStoreManager = get(),
            messagingController = get(),
            lostSentMessageRecovery = get(),
        )
    }
    factory<SentMailNotifier> {
        LegacySentMailNotifier(
            context = androidContext(),
            accountManager = get(),
            outboxFolderManager = get(),
            notificationChannelManager = get(),
            actionCreator = get(),
            resourceProvider = get(),
            logger = get(),
        )
    }
    single {
        SentMailChecker(records = get(), mailbox = get(), notifier = get(), clock = get(), logger = get())
    }
    factory { SentCheckScheduler(workManager = get(), checker = get()) }
    single { SentCheckMessagingListener(checker = get(), scheduler = get(), logger = get()) }
    factory { (parameters: WorkerParameters) ->
        SentCheckWorker(
            checker = get(),
            scheduler = get(),
            context = androidContext(),
            workerParams = parameters,
        )
    }
}

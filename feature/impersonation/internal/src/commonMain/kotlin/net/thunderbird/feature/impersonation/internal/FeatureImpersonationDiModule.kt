package net.thunderbird.feature.impersonation.internal

import net.thunderbird.feature.impersonation.FirstTimeSenderChecker
import net.thunderbird.feature.impersonation.ImpersonationChecker
import net.thunderbird.feature.impersonation.KnownSendersSource
import net.thunderbird.feature.impersonation.RecipientChecker
import net.thunderbird.feature.impersonation.ReplyToChecker
import org.koin.dsl.module

/**
 * Binds the impersonation, reply-to, recipient and first-time sender checks. [KnownSendersSource] and
 * [net.thunderbird.feature.impersonation.StoredMailCounter] are bound by the app.
 */
val featureImpersonationDiModule = module {
    single<ImpersonationChecker> {
        CachingImpersonationChecker(knownSendersSource = get(), clock = get())
    }
    single { Correspondents(knownSendersSource = get(), clock = get()) }
    single<ReplyToChecker> { CorrespondentsReplyToChecker(correspondents = get()) }
    single<RecipientChecker> { KnownSendersRecipientChecker(knownSendersSource = get()) }
    single<FirstTimeSenderChecker> {
        StoredMailFirstTimeSenderChecker(correspondents = get(), storedMailCounter = get())
    }
}

package net.thunderbird.app.common.feature.conversation

import net.thunderbird.feature.conversation.ConversationSource
import net.thunderbird.feature.conversation.internal.featureConversationDiModule
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

internal val appCommonFeatureConversationDiModule = module {
    includes(featureConversationDiModule)

    factory<ConversationSource> {
        LegacyConversationSource(
            context = androidContext(),
            messageListLoader = get(),
            localStoreProvider = get(),
            messagingController = get(),
            extractorFactory = get(),
            htmlSettingsProvider = get(),
            logger = get(),
        )
    }
}

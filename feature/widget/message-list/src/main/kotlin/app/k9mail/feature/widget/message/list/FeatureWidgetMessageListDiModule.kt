package app.k9mail.feature.widget.message.list

import org.koin.core.qualifier.named
import org.koin.dsl.module

val featureWidgetMessageListDiModule = module {
    factory<MessageListWidgetContent> {
        DefaultMessageListWidgetContent(
            context = get(),
            coreResourceProvider = get(),
        )
    }
    single {
        MessageListWidgetUpdater(
            context = get(),
            config = get(),
            content = get(),
            coroutineScope = get(named("AppCoroutineScope")),
            logger = get(),
        )
    }
    single {
        MessageListWidgetManager(
            context = get(),
            messageListRepository = get(),
            config = get(),
            widgetSettingsPreferenceManager = get(),
            coroutineScope = get(named("AppCoroutineScope")),
            logger = get(),
            updater = get(),
        )
    }
    factory {
        MessageListLoader(
            accountManager = get(),
            messageListRepository = get(),
            messageHelper = get(),
            messageListPreferencesManager = get(),
            outboxFolderManager = get(),
            generalSettingsManager = get(),
            logger = get(),
        )
    }
}

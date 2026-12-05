package com.fsck.k9.ui.messageview

import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

internal val messageViewUiDiModule = module {
    single { RemoteImageSenderStore(context = androidContext()) }
    single { LastSelectedFolderStore() }

    factory {
        createMessageViewRecipientFormatter(
            contactNameProvider = get(),
            resources = get(),
            messageListPreferencesManager = get(),
        )
    }
}

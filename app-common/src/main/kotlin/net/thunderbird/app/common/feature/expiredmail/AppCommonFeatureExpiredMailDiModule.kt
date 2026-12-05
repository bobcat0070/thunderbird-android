package net.thunderbird.app.common.feature.expiredmail

import net.thunderbird.feature.expiredmail.ExpiredMailSource
import net.thunderbird.feature.expiredmail.internal.featureExpiredMailDiModule
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

internal val appCommonFeatureExpiredMailDiModule = module {
    includes(featureExpiredMailDiModule)

    factory<ExpiredMailSource> {
        LegacyExpiredMailSource(
            context = androidContext(),
            accountManager = get(),
            messageStoreManager = get(),
            messagingController = get(),
            deliveredParcelMail = get(),
            clock = get(),
        )
    }
}

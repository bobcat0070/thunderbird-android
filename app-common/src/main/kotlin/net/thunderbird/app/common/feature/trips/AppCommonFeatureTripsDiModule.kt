package net.thunderbird.app.common.feature.trips

import net.thunderbird.feature.trips.TravelMailSource
import net.thunderbird.feature.trips.internal.featureTripsDiModule
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

internal val appCommonFeatureTripsDiModule = module {
    includes(featureTripsDiModule)

    factory<TravelMailSource> {
        LegacyTravelMailSource(
            context = androidContext(),
            accountManager = get(),
            messageStoreManager = get(),
            localStoreProvider = get(),
            messagingController = get(),
            messageExtractor = get(),
            logger = get(),
        )
    }
}

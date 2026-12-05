package net.thunderbird.app.common.feature

import app.k9mail.feature.launcher.FeatureLauncherExternalContract
import app.k9mail.feature.launcher.featureLauncherDiModule
import com.fsck.k9.preferences.ExternalGlobalSettings
import com.fsck.k9.preferences.FolderPinSettings
import net.thunderbird.app.common.feature.account.appCommonFeatureAccountDiModule
import net.thunderbird.app.common.feature.attachments.appCommonFeatureAttachmentsModule
import net.thunderbird.app.common.feature.blocklist.appCommonFeatureBlocklistModule
import net.thunderbird.app.common.feature.conversation.appCommonFeatureConversationModule
import net.thunderbird.app.common.feature.expiredmail.appCommonFeatureExpiredMailModule
import net.thunderbird.app.common.feature.funding.appCommonFeatureFundingDiModule
import net.thunderbird.app.common.feature.mail.appCommonFeatureMailDiModule
import net.thunderbird.app.common.feature.mailboxrules.appCommonFeatureMailboxRulesModule
import net.thunderbird.app.common.feature.newsletter.appCommonFeatureNewsletterModule
import net.thunderbird.app.common.feature.packages.appCommonFeaturePackagesModule
import net.thunderbird.app.common.feature.plusaddress.appCommonFeaturePlusAddressModule
import net.thunderbird.app.common.feature.settings.DefaultFolderPinSettings
import net.thunderbird.app.common.feature.settings.PackagesAndTripsExternalSettings
import net.thunderbird.app.common.feature.settings.RemoteImageSendersExternalSettings
import net.thunderbird.app.common.feature.spamdigest.appCommonFeatureSpamDigestModule
import net.thunderbird.app.common.feature.todaysummary.appCommonFeatureTodaySummaryModule
import net.thunderbird.app.common.feature.trips.appCommonFeatureTripsModule
import net.thunderbird.feature.account.avatar.featureAccountAvatarDiModule
import net.thunderbird.feature.mail.message.composer.internal.featureMailMessageComposerDiModule
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract
import net.thunderbird.feature.thundermail.internal.common.featureThundermailCommonDiModule
import org.koin.android.ext.koin.androidContext
import org.koin.core.qualifier.named
import org.koin.dsl.bind
import org.koin.dsl.module

internal val appCommonFeatureDiModule = module {
    includes(appCommonFeatureMailDiModule)
    includes(appCommonFeatureAccountDiModule)
    includes(appCommonFeatureFundingDiModule)
    includes(featureAccountAvatarDiModule)
    includes(featureLauncherDiModule)
    includes(featureMailMessageComposerDiModule)
    includes(featureThundermailCommonDiModule)
    includes(appCommonFeatureSpamDigestModule)
    includes(appCommonFeatureNewsletterModule)
    includes(appCommonFeatureAttachmentsModule)
    includes(appCommonFeaturePackagesModule)
    includes(appCommonFeatureExpiredMailModule)
    includes(appCommonFeatureMailboxRulesModule)
    includes(appCommonFeatureConversationModule)
    includes(appCommonFeatureTodaySummaryModule)
    includes(appCommonFeatureTripsModule)
    includes(appCommonFeatureBlocklistModule)
    includes(appCommonFeaturePlusAddressModule)

    factory<FeatureLauncherExternalContract.MessageListLauncher> {
        MessageListLauncher(
            context = androidContext(),
        )
    }

    single<NavigationDrawerExternalContract.DrawerConfigLoader> {
        NavigationDrawerConfigLoader(get())
    }

    single<NavigationDrawerExternalContract.DrawerConfigWriter> {
        NavigationDrawerConfigWriter(get())
    }

    single<NavigationDrawerExternalContract.DrawerShortcuts> {
        DefaultDrawerShortcuts(generalSettingsManager = get(), savedSearchStore = get())
    }

    // Settings this fork keeps outside the main storage, so that settings export carries them too. Named, because
    // several definitions bind ExternalGlobalSettings and Koin refuses a second unnamed one at startup.
    factory(named("remoteImageSendersExternalSettings")) {
        RemoteImageSendersExternalSettings(store = get())
    } bind ExternalGlobalSettings::class
    factory(named("packagesAndTripsExternalSettings")) {
        PackagesAndTripsExternalSettings(parcelMarks = get(), travelSenders = get())
    } bind ExternalGlobalSettings::class
    factory<FolderPinSettings> {
        DefaultFolderPinSettings(
            pinnedFolderStore = get(),
            pinnedFolderRepository = get(),
        )
    }
}

package net.thunderbird.app.common.feature

import app.k9mail.feature.launcher.FeatureLauncherExternalContract
import app.k9mail.feature.launcher.featureLauncherDiModule
import com.fsck.k9.preferences.ExternalGlobalSettings
import com.fsck.k9.preferences.FolderPinSettings
import net.thunderbird.app.common.feature.account.appCommonFeatureAccountDiModule
import net.thunderbird.app.common.feature.attachments.appCommonFeatureAttachmentsDiModule
import net.thunderbird.app.common.feature.blocklist.appCommonFeatureBlocklistDiModule
import net.thunderbird.app.common.feature.conversation.appCommonFeatureConversationDiModule
import net.thunderbird.app.common.feature.expiredmail.appCommonFeatureExpiredMailDiModule
import net.thunderbird.app.common.feature.funding.appCommonFeatureFundingDiModule
import net.thunderbird.app.common.feature.mail.appCommonFeatureMailDiModule
import net.thunderbird.app.common.feature.mailboxrules.appCommonFeatureMailboxRulesDiModule
import net.thunderbird.app.common.feature.mailboxstorage.appCommonFeatureMailboxStorageDiModule
import net.thunderbird.app.common.feature.newsletter.appCommonFeatureNewsletterDiModule
import net.thunderbird.app.common.feature.packages.appCommonFeaturePackagesDiModule
import net.thunderbird.app.common.feature.plusaddress.appCommonFeaturePlusAddressDiModule
import net.thunderbird.app.common.feature.sentcheck.appCommonFeatureSentCheckDiModule
import net.thunderbird.app.common.feature.settings.DefaultFolderPinSettings
import net.thunderbird.app.common.feature.settings.PackagesAndTripsExternalSettings
import net.thunderbird.app.common.feature.settings.RemoteImageSendersExternalSettings
import net.thunderbird.app.common.feature.spamdigest.appCommonFeatureSpamDigestDiModule
import net.thunderbird.app.common.feature.todaysummary.appCommonFeatureTodaySummaryDiModule
import net.thunderbird.app.common.feature.trips.appCommonFeatureTripsDiModule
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
    includes(appCommonFeatureSpamDigestDiModule)
    includes(appCommonFeatureMailboxStorageDiModule)
    includes(appCommonFeatureSentCheckDiModule)
    includes(appCommonFeatureNewsletterDiModule)
    includes(appCommonFeatureAttachmentsDiModule)
    includes(appCommonFeaturePackagesDiModule)
    includes(appCommonFeatureExpiredMailDiModule)
    includes(appCommonFeatureMailboxRulesDiModule)
    includes(appCommonFeatureConversationDiModule)
    includes(appCommonFeatureTodaySummaryDiModule)
    includes(appCommonFeatureTripsDiModule)
    includes(appCommonFeatureBlocklistDiModule)
    includes(appCommonFeaturePlusAddressDiModule)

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

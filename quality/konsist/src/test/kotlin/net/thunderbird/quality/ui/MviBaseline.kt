package net.thunderbird.quality.ui

/**
 * Existing violations of the MVI rules in [ValidateMviConventions], as `<path>::<name>`.
 *
 * Only remove entries: fix the code, then delete its line. The rules fail on new violations and on entries that no
 * longer match anything.
 */
internal object MviBaseline {
    val viewModelsWithoutBase = setOf(
        "components/ui/catalog/src/main/kotlin/net/thunderbird/components/ui/catalog/ui/CatalogViewModel.kt::CatalogViewModel",
        "components/ui/catalog/src/main/kotlin/net/thunderbird/components/ui/catalog/ui/page/CatalogPageViewModel.kt::CatalogPageViewModel",
        "feature/settings/import/src/main/kotlin/app/k9mail/feature/settings/import/ui/AuthViewModel.kt::AuthViewModel",
        "feature/settings/import/src/main/kotlin/app/k9mail/feature/settings/import/ui/PickAppViewModel.kt::PickAppViewModel",
        "feature/settings/import/src/main/kotlin/app/k9mail/feature/settings/import/ui/SettingsImportViewModel.kt::SettingsImportViewModel",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/choosefolder/ChooseFolderViewModel.kt::ChooseFolderViewModel",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/endtoend/AutocryptKeyTransferViewModel.kt::AutocryptKeyTransferViewModel",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/managefolders/FolderSettingsViewModel.kt::FolderSettingsViewModel",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/managefolders/ManageFoldersViewModel.kt::ManageFoldersViewModel",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messagedetails/MessageDetailsViewModel.kt::MessageDetailsViewModel",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messagelist/MessageListViewModel.kt::MessageListViewModel",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/messagesource/MessageHeadersViewModel.kt::MessageHeadersViewModel",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/settings/SettingsViewModel.kt::SettingsViewModel",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/settings/account/AccountSettingsViewModel.kt::AccountSettingsViewModel",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/ui/settings/general/GeneralSettingsViewModel.kt::GeneralSettingsViewModel",
    )

    val incompleteUiContracts = setOf(
        "components/ui/catalog/src/main/kotlin/net/thunderbird/components/ui/catalog/ui/CatalogContract.kt::CatalogContract",
        "components/ui/catalog/src/main/kotlin/net/thunderbird/components/ui/catalog/ui/page/CatalogPageContract.kt::CatalogPageContract",
    )

    val viewModelsOutsideUiPackage = setOf(
        "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/setup/AccountSetupCompositionViewModel.kt::AccountSetupCompositionViewModel",
        // Fork features, from before upstream added this rule.
        "feature/attachments/internal/src/main/kotlin/net/thunderbird/feature/attachments/internal/SenderAttachmentsViewModel.kt::SenderAttachmentsViewModel",
        "feature/conversation/internal/src/main/kotlin/net/thunderbird/feature/conversation/internal/ConversationViewModel.kt::ConversationViewModel",
        "feature/expiredmail/internal/src/main/kotlin/net/thunderbird/feature/expiredmail/internal/ExpiredMailViewModel.kt::ExpiredMailViewModel",
        "feature/mailboxrules/internal/src/main/kotlin/net/thunderbird/feature/mailboxrules/internal/MailboxRulesViewModel.kt::MailboxRulesViewModel",
        "feature/newsletter/internal/src/main/kotlin/net/thunderbird/feature/newsletter/internal/NewsletterSendersViewModel.kt::NewsletterSendersViewModel",
        "feature/packages/internal/src/main/kotlin/net/thunderbird/feature/packages/internal/CarrierAccounts.kt::CarrierAccountsViewModel",
        "feature/packages/internal/src/main/kotlin/net/thunderbird/feature/packages/internal/PackagesViewModel.kt::PackagesViewModel",
        "feature/plusaddress/internal/src/main/kotlin/net/thunderbird/feature/plusaddress/internal/PlusAddressesViewModel.kt::PlusAddressesViewModel",
        "feature/trips/internal/src/main/kotlin/net/thunderbird/feature/trips/internal/TravelSendersScreen.kt::TravelSendersViewModel",
        "feature/trips/internal/src/main/kotlin/net/thunderbird/feature/trips/internal/TripsViewModel.kt::TripsViewModel",
    )

    val screensOutsideUiPackage = setOf(
        "feature/onboarding/migration/api/src/main/kotlin/app/k9mail/feature/onboarding/migration/api/OnboardingMigrationManager.kt::OnboardingMigrationScreen",
        "feature/onboarding/migration/noop/src/main/kotlin/app/k9mail/feature/onboarding/migration/noop/NoOpOnboardingMigrationManager.kt::OnboardingMigrationScreen",
        "feature/onboarding/migration/thunderbird/src/main/kotlin/app/k9mail/feature/onboarding/migration/thunderbird/TbOnboardingMigrationManager.kt::OnboardingMigrationScreen",
        "feature/onboarding/migration/thunderbird/src/main/kotlin/app/k9mail/feature/onboarding/migration/thunderbird/TbOnboardingMigrationScreen.kt::TbOnboardingMigrationScreen",
        "legacy/ui/legacy/src/main/java/com/fsck/k9/activity/setup/AccountSetupComposition.kt::AccountSetupCompositionScreen",
        // Fork features, from before upstream added this rule.
        "feature/attachments/internal/src/main/kotlin/net/thunderbird/feature/attachments/internal/SenderAttachmentsScreen.kt::SenderAttachmentsScreen",
        "feature/conversation/internal/src/main/kotlin/net/thunderbird/feature/conversation/internal/ConversationScreen.kt::ConversationScreen",
        "feature/expiredmail/internal/src/main/kotlin/net/thunderbird/feature/expiredmail/internal/ExpiredMailScreen.kt::ExpiredMailScreen",
        "feature/mailboxrules/internal/src/main/kotlin/net/thunderbird/feature/mailboxrules/internal/MailboxRulesScreen.kt::MailboxRulesScreen",
        "feature/newsletter/internal/src/main/kotlin/net/thunderbird/feature/newsletter/internal/NewsletterSendersScreen.kt::NewsletterSendersScreen",
        "feature/packages/internal/src/main/kotlin/net/thunderbird/feature/packages/internal/CarrierAccounts.kt::CarrierAccountsScreen",
        "feature/packages/internal/src/main/kotlin/net/thunderbird/feature/packages/internal/PackagesScreen.kt::PackagesScreen",
        "feature/plusaddress/internal/src/main/kotlin/net/thunderbird/feature/plusaddress/internal/PlusAddressesScreen.kt::PlusAddressesScreen",
        "feature/trips/internal/src/main/kotlin/net/thunderbird/feature/trips/internal/TravelSendersScreen.kt::TravelSendersScreen",
        "feature/trips/internal/src/main/kotlin/net/thunderbird/feature/trips/internal/TripsScreen.kt::TripsScreen",
    )

    val composablesTakingViewModel = setOf(
        "feature/account/oauth/src/main/kotlin/app/k9mail/feature/account/oauth/ui/AccountOAuthView.kt::AccountOAuthView",
        "feature/account/server/validation/src/main/kotlin/app/k9mail/feature/account/server/validation/ui/ServerValidationContent.kt::ServerValidationContent",
        "feature/account/setup/src/main/kotlin/app/k9mail/feature/account/setup/ui/autodiscovery/AccountAutoDiscoveryContent.kt::AccountAutoDiscoveryContent",
        "feature/account/setup/src/main/kotlin/app/k9mail/feature/account/setup/ui/autodiscovery/AccountAutoDiscoveryContent.kt::AutoDiscoveryContent",
        "feature/account/setup/src/main/kotlin/app/k9mail/feature/account/setup/ui/autodiscovery/AccountAutoDiscoveryContent.kt::ContentView",
    )
}

package net.thunderbird.feature.navigation.drawer.dropdown.domain.usecase

import app.k9mail.legacy.ui.folder.DisplayFolderRepository
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf
import kotlinx.coroutines.flow.map
import net.thunderbird.core.android.account.LegacyAccount
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.UnifiedAccountId
import net.thunderbird.feature.mail.folder.FolderRole
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.PinnedFolder
import net.thunderbird.feature.navigation.drawer.api.NavigationDrawerExternalContract.PinnedFolderRepository
import net.thunderbird.feature.navigation.drawer.dropdown.domain.DomainContract.UnifiedFolderRepository
import net.thunderbird.feature.navigation.drawer.dropdown.domain.DomainContract.UseCase
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.DisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.MailDisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.PinnedDisplayFolder
import net.thunderbird.feature.navigation.drawer.dropdown.domain.entity.UnifiedDisplayFolder
import app.k9mail.legacy.ui.folder.DisplayFolder as LegacyDisplayFolder

internal class GetDisplayFoldersForAccount(
    private val displayFolderRepository: DisplayFolderRepository,
    private val unifiedFolderRepository: UnifiedFolderRepository,
    private val pinnedFolderRepository: PinnedFolderRepository,
    private val accountManager: LegacyAccountManager,
) : UseCase.GetDisplayFoldersForAccount {
    override fun invoke(accountId: AccountId): Flow<List<DisplayFolder>> {
        if (accountId == UnifiedAccountId) {
            return combine(getUnifiedFoldersFlow(), getPinnedFoldersFlow()) { unifiedFolders, pinnedFolders ->
                unifiedFolders + pinnedFolders
            }.distinctUntilChanged()
        } else {
            return displayFolderRepository.getDisplayFoldersFlow(accountId).map { displayFolders ->
                displayFolders.map { displayFolder ->
                    MailDisplayFolder(
                        accountId = accountId,
                        folder = displayFolder.folder,
                        isInTopGroup = displayFolder.isInTopGroup,
                        unreadMessageCount = displayFolder.unreadMessageCount,
                        starredMessageCount = displayFolder.starredMessageCount,
                        pathDelimiter = displayFolder.pathDelimiter,
                    )
                }
            }
        }
    }

    private fun getUnifiedFoldersFlow(): Flow<List<UnifiedDisplayFolder>> {
        val unifiedFolderFlows = FolderRole.entries.map { role ->
            unifiedFolderRepository.getUnifiedDisplayFolderFlow(role)
        }

        return combine(unifiedFolderFlows) { unifiedFolders -> unifiedFolders.toList() }
    }

    /**
     * The pinned folders that still exist, in the order they were pinned.
     *
     * Pins naming an account that has since been removed are skipped before any of its folders are asked for,
     * because asking for a missing account's folders is an error rather than an empty list.
     */
    @OptIn(ExperimentalCoroutinesApi::class)
    private fun getPinnedFoldersFlow(): Flow<List<PinnedDisplayFolder>> {
        return combine(pinnedFolderRepository.getPinnedFoldersFlow(), accountManager.observeAll()) {
                pins,
                accounts,
            ->
            pins to accounts
        }.flatMapLatest { (pins, accounts) ->
            val accountsById = accounts.associateBy { it.id.toString() }
            val livePins = pins.filter { it.accountUuid in accountsById }
            if (livePins.isEmpty()) return@flatMapLatest flowOf(emptyList())

            val folderFlows = livePins.map { it.accountUuid }.distinct().map { accountUuid ->
                displayFolderRepository.getDisplayFoldersFlow(AccountIdFactory.of(accountUuid))
                    .map { folders -> accountUuid to folders }
            }

            combine(folderFlows) { foldersByAccount ->
                toPinnedDisplayFolders(livePins, accountsById, foldersByAccount.toMap())
            }
        }
    }

    private fun toPinnedDisplayFolders(
        pins: List<PinnedFolder>,
        accountsById: Map<String, LegacyAccount>,
        foldersByAccount: Map<String, List<LegacyDisplayFolder>>,
    ): List<PinnedDisplayFolder> {
        // With one account there is nothing to tell apart, and repeating its name on every pin is noise.
        val showAccountName = accountsById.size > 1

        return pins.mapNotNull { pin ->
            val accountId = AccountIdFactory.of(pin.accountUuid)
            // Pins keep the folder's legacy number, which is only unique within its account.
            val pinnedFolderId = LegacyFolderIdFactory.of(accountId.value, pin.folderId)
            val displayFolder = foldersByAccount[pin.accountUuid]?.firstOrNull { it.folder.id == pinnedFolderId }
                ?: return@mapNotNull null

            PinnedDisplayFolder(
                accountId = accountId,
                accountName = accountsById[pin.accountUuid]?.let { it.name ?: it.email }?.takeIf { showAccountName },
                folder = displayFolder.folder,
                unreadMessageCount = displayFolder.unreadMessageCount,
                starredMessageCount = displayFolder.starredMessageCount,
                pathDelimiter = displayFolder.pathDelimiter,
            )
        }
    }
}

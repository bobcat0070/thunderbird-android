package net.thunderbird.feature.search.legacy

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import assertk.assertions.isSameInstanceAs
import kotlin.test.Test
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.UnifiedAccountId
import net.thunderbird.feature.mail.folder.FolderRole
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.search.legacy.api.MessageSearchField
import net.thunderbird.feature.search.legacy.api.SearchAttribute
import net.thunderbird.feature.search.legacy.api.SearchCondition
import net.thunderbird.feature.search.legacy.serialization.LocalMessageSearchSerializer
import net.thunderbird.feature.search.legacy.sql.SqlWhereClause

private val ACCOUNT_ID = AccountIdFactory.create()
private val SENT_FOLDER_ID = LegacyFolderIdFactory.of(ACCOUNT_ID.value, 42L)
private val INBOX_FOLDER_ID = LegacyFolderIdFactory.of(ACCOUNT_ID.value, 7L)

class UnifiedFolderKindTest {

    @Test
    fun `the unified inbox should keep the view id everything already refers to`() {
        assertThat(UnifiedFolderKind.INBOX.searchId).isEqualTo("unified_folders")
    }

    @Test
    fun `a view id should map back to its unified folder`() {
        assertThat(UnifiedFolderKind.fromSearchId("unified_sent")).isEqualTo(UnifiedFolderKind.SENT)
        assertThat(UnifiedFolderKind.fromSearchId("unified_folders")).isEqualTo(UnifiedFolderKind.INBOX)
        assertThat(UnifiedFolderKind.fromSearchId("something_else")).isNull()
        assertThat(UnifiedFolderKind.fromSearchId(null)).isNull()
    }

    @Test
    fun `a unified folder search should name its folder by role`() {
        val search = createUnifiedFolderSearch(UnifiedFolderKind.SENT)

        assertThat(search.id).isEqualTo(UnifiedAccountId)
        assertThat(search.type)
            .isEqualTo(LocalMessageSearchType.Unified(UnifiedFolderSelection.Special(FolderRole.SENT)))
        // Across every account, not limited to one.
        assertThat(search.searchAllAccounts()).isEqualTo(true)
    }

    @Test
    fun `a unified folder should resolve to each account's own folder`() {
        val search = createUnifiedFolderSearch(UnifiedFolderKind.INBOX)

        val conditions = search.conditionsForAccount { role -> if (role == FolderRole.INBOX) INBOX_FOLDER_ID else null }

        assertThat(conditions?.condition)
            .isEqualTo(SearchCondition(MessageSearchField.FOLDER, SearchAttribute.EQUALS, INBOX_FOLDER_ID.toString()))
    }

    @Test
    fun `a search should map back to the unified folder it shows`() {
        UnifiedFolderKind.entries.forEach { kind ->
            assertThat(UnifiedFolderKind.fromSearch(createUnifiedFolderSearch(kind))).isEqualTo(kind)
        }
        assertThat(UnifiedFolderKind.fromSearch(LocalMessageSearch())).isNull()
    }

    @Test
    fun `a unified folder should survive being passed on as a serialized search`() {
        val search = createUnifiedFolderSearch(UnifiedFolderKind.TRASH)

        val restored = LocalMessageSearchSerializer.deserialize(LocalMessageSearchSerializer.serialize(search))

        assertThat(UnifiedFolderKind.fromSearch(restored)).isEqualTo(UnifiedFolderKind.TRASH)
    }

    @Test
    fun `a role should resolve to the folder the account uses for it`() {
        val resolved = specialFolder(UnifiedFolderKind.SENT).resolveSpecialFolders { kind ->
            if (kind == UnifiedFolderKind.SENT) SENT_FOLDER_ID else null
        }

        assertThat(resolved.condition)
            .isEqualTo(SearchCondition(MessageSearchField.FOLDER, SearchAttribute.EQUALS, SENT_FOLDER_ID.toString()))
    }

    @Test
    fun `an account without the folder should contribute no mail rather than all of it`() {
        // Dropping the condition instead would list every folder of that account in the unified Sent folder.
        val resolved = specialFolder(UnifiedFolderKind.ARCHIVE).resolveSpecialFolders { null }

        assertThat(resolved.condition)
            .isEqualTo(SearchCondition(MessageSearchField.FOLDER, SearchAttribute.EQUALS, "-1"))
    }

    @Test
    fun `a role inside a larger expression should resolve and keep the rest`() {
        // What a search typed while the unified Sent folder is open looks like.
        val tree = SearchConditionTreeNode.Builder(
            SearchCondition(MessageSearchField.SPECIAL_FOLDER, SearchAttribute.EQUALS, "SENT"),
        ).and(
            SearchConditionTreeNode.Builder(
                SearchCondition(MessageSearchField.SUBJECT, SearchAttribute.CONTAINS, "invoice"),
            ).not().build(),
        ).build()

        val resolved = tree.resolveSpecialFolders { SENT_FOLDER_ID }

        assertThat(resolved.getLeafSet().mapNotNull { it.condition }.sortedBy { it.field.fieldName })
            .containsExactly(
                SearchCondition(MessageSearchField.FOLDER, SearchAttribute.EQUALS, SENT_FOLDER_ID.toString()),
                SearchCondition(MessageSearchField.SUBJECT, SearchAttribute.CONTAINS, "invoice"),
            )
        assertThat(resolved.operator).isEqualTo(SearchConditionTreeNode.Operator.AND)
        assertThat(resolved.right?.operator).isEqualTo(SearchConditionTreeNode.Operator.NOT)
    }

    @Test
    fun `a search without a role should be returned untouched`() {
        val tree = SearchConditionTreeNode.Builder(
            SearchCondition(MessageSearchField.SUBJECT, SearchAttribute.CONTAINS, "invoice"),
        ).build()

        assertThat(tree.resolveSpecialFolders { SENT_FOLDER_ID }).isSameInstanceAs(tree)
    }

    @Test
    fun `an unresolved role should match nothing rather than reach the database`() {
        // A consumer that forgets to resolve gets an empty list, not a SQL error on a column that does not exist.
        val clause = SqlWhereClause.Builder().withConditions(specialFolder(UnifiedFolderKind.SENT)).build()

        assertThat(clause.selection).isEqualTo("0")
        assertThat(clause.selectionArgs).containsExactly()
    }

    @Test
    fun `a resolved role should become an ordinary folder condition`() {
        val clause = SqlWhereClause.Builder()
            .withConditions(specialFolder(UnifiedFolderKind.SENT).resolveSpecialFolders { SENT_FOLDER_ID })
            .build()

        assertThat(clause.selection).isEqualTo("folder_id = ?")
        assertThat(clause.selectionArgs).containsExactly("42")
    }

    private fun specialFolder(kind: UnifiedFolderKind): SearchConditionTreeNode = SearchConditionTreeNode.Builder(
        SearchCondition(MessageSearchField.SPECIAL_FOLDER, SearchAttribute.EQUALS, kind.name),
    ).build()
}

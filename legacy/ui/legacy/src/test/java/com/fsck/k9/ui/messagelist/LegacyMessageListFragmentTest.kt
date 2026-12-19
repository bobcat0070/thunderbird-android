package com.fsck.k9.ui.messagelist

import android.os.Bundle
import androidx.appcompat.view.ActionMode
import androidx.compose.runtime.Composable
import androidx.fragment.app.Fragment
import androidx.fragment.app.FragmentActivity
import androidx.fragment.app.commitNow
import app.k9mail.legacy.message.controller.MessageReference
import assertk.assertThat
import assertk.assertions.isEqualTo
import assertk.assertions.isNull
import com.fsck.k9.K9RobolectricTest
import com.fsck.k9.ui.R
import com.fsck.k9.ui.messagelist.MessageListFragmentBridgeContract.Companion.STATE_ACTIVE_MESSAGE
import com.fsck.k9.ui.messagelist.MessageListFragmentBridgeContract.MessageListFragmentListener
import net.thunderbird.core.android.account.LegacyAccountManager
import net.thunderbird.core.android.account.fake.FakeLegacyAccountManager
import net.thunderbird.core.android.common.contact.Contact
import net.thunderbird.core.android.common.contact.ContactRepository
import net.thunderbird.core.common.mail.EmailAddress
import net.thunderbird.core.featureflag.FeatureFlagProvider
import net.thunderbird.core.featureflag.FeatureFlagResult
import net.thunderbird.core.ui.theme.api.FeatureThemeProvider
import net.thunderbird.core.ui.theme.api.ThemeProvider
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.account.AccountIdFactory
import net.thunderbird.feature.account.avatar.AvatarMonogramCreator
import net.thunderbird.feature.blocklist.DomainBlocklist
import net.thunderbird.feature.impersonation.ImpersonationChecker
import net.thunderbird.feature.mail.folder.FolderId
import net.thunderbird.feature.mail.folder.LegacyFolderIdFactory
import net.thunderbird.feature.mail.message.classification.api.MessageClass
import net.thunderbird.feature.mail.message.list.LocalMessageUidPrefixProvider
import net.thunderbird.feature.plusaddress.PlusAddressLeakChecker
import net.thunderbird.feature.search.legacy.LocalMessageSearch
import org.junit.Before
import org.junit.Test
import org.koin.core.context.loadKoinModules
import org.koin.dsl.module
import org.robolectric.Robolectric

/**
 * Covers opening a message together with a new list, as a widget or a notification does.
 *
 * The message view closes when the list loaded beside it lacks its message. A list shows its first few messages before
 * the rest unless it knows the message being read is not among them, so it has to know that before it first loads.
 * That is when the activity starts; here it is only created.
 */
class LegacyMessageListFragmentTest : K9RobolectricTest() {
    private val activity by lazy { Robolectric.buildActivity(TestActivity::class.java).create().get() }

    @Before
    fun setUp() {
        loadKoinModules(
            module {
                single<LegacyAccountManager> { FakeLegacyAccountManager() }
                single<FeatureFlagProvider> { FeatureFlagProvider { FeatureFlagResult.Disabled } }
                single<ThemeProvider> { FakeThemeProvider() }
                single<FeatureThemeProvider> { FakeFeatureThemeProvider() }
                single<ContactRepository> { FakeContactRepository() }
                single<AvatarMonogramCreator> { AvatarMonogramCreator { _, _ -> "" } }
                single<ImpersonationChecker> { ImpersonationChecker { _, _ -> null } }
                single<DomainBlocklist> { DomainBlocklist { null } }
                single<PlusAddressLeakChecker> { PlusAddressLeakChecker { _, _ -> null } }
                single<LocalMessageUidPrefixProvider> { FakeLocalMessageUidPrefixProvider() }
            },
        )
    }

    @Test
    fun `a new list should know the message opened with it before it loads`() {
        val testSubject = createFragment(activeMessage = MESSAGE_REFERENCE)

        show(testSubject)

        assertThat(testSubject.activeMessage()).isEqualTo(MESSAGE_REFERENCE)
    }

    @Test
    fun `a new list opened without a message should have none being read`() {
        val testSubject = createFragment(activeMessage = null)

        show(testSubject)

        assertThat(testSubject.activeMessage()).isNull()
    }

    @Test
    fun `a restored list should not return to the message opened with it once that was closed`() {
        val closed = createFragment(activeMessage = null).also(::show)
        val testSubject = createFragment(activeMessage = MESSAGE_REFERENCE)
        testSubject.setInitialSavedState(activity.supportFragmentManager.saveFragmentInstanceState(closed))

        show(testSubject)

        assertThat(testSubject.activeMessage()).isNull()
    }

    private fun createFragment(activeMessage: MessageReference?): LegacyMessageListFragment {
        return LegacyMessageListFragmentFactory().newInstance(
            search = LocalMessageSearch(),
            isThreadDisplay = false,
            threadedList = false,
            activeMessage = activeMessage,
        )
    }

    private fun show(fragment: Fragment) {
        activity.supportFragmentManager.commitNow { replace(android.R.id.content, fragment) }
    }

    private fun Fragment.activeMessage(): MessageReference? {
        val state = Bundle().also(::onSaveInstanceState)
        return MessageReference.parse(state.getString(STATE_ACTIVE_MESSAGE))
    }

    class TestActivity : FragmentActivity(), MessageListFragmentListener {
        override fun onCreate(savedInstanceState: Bundle?) {
            setTheme(R.style.Theme_Legacy_Test)
            super.onCreate(savedInstanceState)
        }

        override fun setMessageListProgressEnabled(enable: Boolean) = Unit
        override fun setMessageListProgress(level: Int) = Unit
        override fun showThread(accountId: AccountId, threadRootId: Long) = Unit
        override fun showClassification(messageClass: MessageClass) = Unit
        override fun openMessage(messageReference: MessageReference) = Unit
        override fun setMessageListTitle(title: String, subtitle: String?) = Unit
        override fun onCompose(accountId: AccountId?) = Unit
        override fun startSearch(query: String, accountId: AccountId?, folderId: FolderId?) = false
        override fun startSupportActionMode(callback: ActionMode.Callback): ActionMode? = null
        override fun goBack() = Unit
    }

    private class FakeThemeProvider : ThemeProvider {
        override val appThemeResourceId = R.style.Theme_Legacy_Test
        override val appLightThemeResourceId = R.style.Theme_Legacy_Test
        override val appDarkThemeResourceId = R.style.Theme_Legacy_Test
        override val dialogThemeResourceId = R.style.Theme_Legacy_Test
        override val translucentDialogThemeResourceId = R.style.Theme_Legacy_Test
    }

    private class FakeFeatureThemeProvider : FeatureThemeProvider {
        @Composable
        override fun WithTheme(content: @Composable () -> Unit) = content()

        @Composable
        override fun WithTheme(darkTheme: Boolean, content: @Composable () -> Unit) = content()
    }

    private class FakeContactRepository : ContactRepository {
        override fun getContactFor(emailAddress: EmailAddress): Contact? = null
        override fun hasContactFor(emailAddress: EmailAddress) = false
        override fun hasAnyContactFor(emailAddresses: List<EmailAddress>) = false
        override fun getPhotoUri(emailAddress: String) = null
    }

    private class FakeLocalMessageUidPrefixProvider : LocalMessageUidPrefixProvider {
        override fun get() = "test"
    }

    private companion object {
        val MESSAGE_REFERENCE = AccountIdFactory.create().let { accountId ->
            MessageReference(accountId, folderId = LegacyFolderIdFactory.of(accountId.value, 1L), uid = "uid")
        }
    }
}

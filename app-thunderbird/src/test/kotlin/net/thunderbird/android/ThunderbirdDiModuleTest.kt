package net.thunderbird.android

import android.app.Activity
import android.app.Application
import android.app.NotificationManager
import android.content.Context
import android.content.res.AssetManager
import android.content.res.Configuration
import android.content.res.Resources
import android.util.DisplayMetrics
import androidx.lifecycle.LifecycleOwner
import androidx.work.WorkerParameters
import app.k9mail.core.ui.compose.common.window.FoldableStateObserver
import app.k9mail.feature.account.common.domain.entity.InteractionMode
import com.fsck.k9.contacts.bimi.BimiLogoLoader
import com.fsck.k9.contacts.bimi.VmcValidator
import com.fsck.k9.controller.UndoSendHold
import com.fsck.k9.job.MailSyncWorker
import com.fsck.k9.job.SyncDebugWorker
import com.fsck.k9.mail.Part
import com.fsck.k9.mailstore.AttachmentResolver
import com.fsck.k9.message.html.DisplayHtml
import com.fsck.k9.message.html.DisplayHtmlFactory
import com.fsck.k9.ui.helper.DisplayHtmlUiFactory
import com.fsck.k9.view.K9WebViewClient
import com.fsck.k9.view.MessageWebView
import kotlin.test.Test
import net.openid.appauth.AppAuthConfiguration
import net.thunderbird.app.common.feature.account.AccountRemoverWorker
import net.thunderbird.app.common.feature.blocklist.DomainBlocklistUpdateWorker
import net.thunderbird.app.common.feature.impersonation.VerifiedSenderDomainsWorker
import net.thunderbird.app.common.feature.mailscan.RecentMailDownloadWorker
import net.thunderbird.app.common.feature.sentcheck.SentCheckWorker
import net.thunderbird.app.common.feature.todaysummary.TodaySummaryWorker
import net.thunderbird.core.common.mail.html.HtmlSettings
import net.thunderbird.core.configstore.ConfigId
import net.thunderbird.feature.account.AccountId
import net.thunderbird.feature.changelog.internal.ui.ChangelogViewModel
import net.thunderbird.feature.mail.message.list.ui.dialog.SetupArchiveFolderDialogContract
import net.thunderbird.feature.mail.message.reader.api.css.CssClassNameProvider
import net.thunderbird.feature.mail.message.reader.api.ui.MessageReaderViewContract
import net.thunderbird.feature.navigation.changelog.api.ChangeLogMode
import net.thunderbird.feature.spamdigest.internal.SpamDigestWorker
import net.thunderbird.feature.thundermail.internal.common.ui.ThundermailContract
import org.koin.core.KoinApplication
import org.koin.core.annotation.KoinExperimentalAPI
import org.koin.test.verify.definition
import org.koin.test.verify.injectedParameters
import org.koin.test.verify.verify
import org.openintents.openpgp.OpenPgpApiManager

class ThunderbirdDiModuleTest {

    @OptIn(KoinExperimentalAPI::class)
    @Test
    fun testDependencyTree() {
        thunderbirdDiModule.verify(
            extraTypes = listOf(
                AccountId::class,
                AppAuthConfiguration::class,
                Application::class,
                AssetManager::class,
                Configuration::class,
                Context::class,
                DisplayMetrics::class,
                InteractionMode::class,
                NotificationManager::class,
                Resources::class,
                ConfigId::class,
            ),
            injections = injectedParameters(
                definition<AccountRemoverWorker>(WorkerParameters::class),
                definition<BimiLogoLoader>(VmcValidator::class),
                // Its delay and clock are lambdas, supplied where it is declared.
                definition<UndoSendHold>(Function0::class, Function2::class),
                definition<ChangelogViewModel>(ChangeLogMode::class),
                definition<DisplayHtml>(
                    HtmlSettings::class,
                    CssClassNameProvider::class,
                    List::class,
                ),
                definition<DisplayHtmlFactory>(List::class),
                definition<DisplayHtmlUiFactory>(List::class),
                definition<FoldableStateObserver>(Activity::class),
                definition<K9WebViewClient>(AttachmentResolver::class, MessageWebView.OnPageFinishedListener::class),
                definition<MailSyncWorker>(WorkerParameters::class),
                definition<SpamDigestWorker>(WorkerParameters::class),
                definition<SyncDebugWorker>(WorkerParameters::class),
                definition<VerifiedSenderDomainsWorker>(WorkerParameters::class),
                definition<RecentMailDownloadWorker>(WorkerParameters::class),
                definition<SentCheckWorker>(WorkerParameters::class),
                definition<TodaySummaryWorker>(WorkerParameters::class),
                definition<DomainBlocklistUpdateWorker>(WorkerParameters::class),
                definition<OpenPgpApiManager>(LifecycleOwner::class),
                definition<SetupArchiveFolderDialogContract.ViewModel>(SetupArchiveFolderDialogContract.State::class),
                definition<ThundermailContract.ViewModel>(ThundermailContract.State::class),
                definition<MessageReaderViewContract.ViewModel<Part>>(MessageReaderViewContract.State::class),
                definition<ThundermailContract.ViewModel>(ThundermailContract.State::class),
            ),
        )
    }

    /**
     * Loads the modules the way the app does at startup, where Koin refuses a second definition for the same
     * type. [testDependencyTree] only checks that every dependency can be resolved, so a duplicate registration
     * passes it and then stops the app from starting on a device.
     */
    @Test
    fun testModulesLoadWithoutConflictingDefinitions() {
        KoinApplication.init().apply {
            allowOverride(false)
            modules(thunderbirdDiModule)
        }
    }
}

package com.fsck.k9

import android.content.ComponentName
import android.content.Context
import android.content.pm.PackageManager
import com.fsck.k9.core.BuildConfig
import com.fsck.k9.job.K9JobManager
import com.fsck.k9.mail.internet.BinaryTempFileBody
import com.fsck.k9.notification.NotificationController
import kotlin.getValue
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import net.thunderbird.components.core.logging.Logger
import net.thunderbird.core.android.account.LegacyAccountManager
import org.koin.core.component.KoinComponent
import org.koin.core.component.inject
import org.koin.core.qualifier.named

private const val TAG = "Core"

object Core : KoinComponent {
    private val context: Context by inject()
    private val appConfig: AppConfig by inject()
    private val jobManager: K9JobManager by inject()
    private val appCoroutineScope: CoroutineScope by inject(named("AppCoroutineScope"))

    private val accountManager: LegacyAccountManager by inject()
    private val notificationController: NotificationController by inject()
    private val logger: Logger by inject()

    /**
     * This should be called from [Application.attachBaseContext()][android.app.Application.attachBaseContext] before
     * calling through to the super class's `attachBaseContext()` implementation and before initializing the dependency
     * injection library.
     */
    fun earlyInit() {
        if (BuildConfig.DEBUG) {
            enableStrictMode()
        }
    }

    fun init(context: Context) {
        BinaryTempFileBody.setTempDirectory(context.cacheDir)

        setServicesEnabled(context)

        restoreNotifications()
    }

    /**
     * Called throughout the application when the number of accounts has changed. This method
     * enables or disables the Compose activity, the boot receiver and the service based on
     * whether any accounts are configured.
     */
    @JvmStatic
    fun setServicesEnabled(context: Context) {
        val appContext = context.applicationContext
        val acctLength = accountManager.findAll().size
        val enable = acctLength > 0

        setServicesEnabled(appContext, enable)
    }

    fun setServicesEnabled() {
        setServicesEnabled(context)
    }

    private fun setServicesEnabled(context: Context, enabled: Boolean) {
        val pm = context.packageManager

        for (clazz in appConfig.componentsToDisable) {
            val alreadyEnabled = pm.getComponentEnabledSetting(ComponentName(context, clazz)) ==
                PackageManager.COMPONENT_ENABLED_STATE_ENABLED

            if (enabled != alreadyEnabled) {
                pm.setComponentEnabledSetting(
                    ComponentName(context, clazz),
                    if (enabled) {
                        PackageManager.COMPONENT_ENABLED_STATE_ENABLED
                    } else {
                        PackageManager.COMPONENT_ENABLED_STATE_DISABLED
                    },
                    PackageManager.DONT_KILL_APP,
                )
            }
        }

        if (enabled) {
            jobManager.scheduleAllMailJobs()
        }
    }

    /**
     * Best effort: notifications that cannot be brought back are simply not shown again. Nothing may escape this
     * coroutine, which runs on the app-wide scope - on a device that crashes the app at startup, and in unit tests
     * it outlives the test that started the app and fails whichever test runs next.
     */
    @Suppress("TooGenericExceptionCaught")
    private fun restoreNotifications() {
        appCoroutineScope.launch(Dispatchers.IO) {
            try {
                val accountIds = accountManager.findAll().map { it.id }
                notificationController.restoreNewMailNotifications(accountIds)
            } catch (e: Exception) {
                logger.error(TAG, e) { "Failed to restore new mail notifications" }
            }
        }
    }
}

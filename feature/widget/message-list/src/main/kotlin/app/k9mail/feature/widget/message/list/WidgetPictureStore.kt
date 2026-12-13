package app.k9mail.feature.widget.message.list

import android.content.Context
import android.content.Intent
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.net.Uri
import androidx.annotation.WorkerThread
import androidx.core.content.FileProvider
import java.io.ByteArrayOutputStream
import java.io.File

/**
 * Hands the home screen the widget's sender pictures as files it may read, rather than as bitmaps inside the widget
 * update.
 *
 * On Android 17 the bitmaps of a list's rows travel in one shared list, and each row names its picture by its
 * position there. After a refresh that put a new message at the top, every row showed the picture of the row below
 * it, and a single refresh doubled the widget's picture memory - which has a limit past which refreshes are dropped.
 * A link to a file takes next to no memory. Later updates of Android 17 put links into that list as well, so they no
 * longer keep the pictures on the right rows by themselves: [MessageListWidgetUpdater] sees to that.
 *
 * The files are read through [WidgetPictureFileProvider], which is not exported: only the home screen is granted
 * each picture, and the grant is taken back when the picture is deleted.
 */
internal class WidgetPictureStore(private val context: Context) {
    private val directory = File(context.cacheDir, DIRECTORY)
    private val authority = "${context.packageName}$AUTHORITY_SUFFIX"

    /**
     * Found again on each refresh rather than once, so a home screen the user switches to gets the pictures and the
     * one they left gets no new ones.
     */
    private var homeScreenPackages: List<String>? = null

    /**
     * The link to [picture] for the widget row, readable by the home screen.
     */
    @WorkerThread
    fun getPictureUri(picture: Bitmap): Uri {
        val bytes = ByteArrayOutputStream().use { output ->
            picture.compress(Bitmap.CompressFormat.PNG, PNG_QUALITY, output)
            output.toByteArray()
        }

        val file = storePicture(directory, bytes, now = System.currentTimeMillis())
        val uri = FileProvider.getUriForFile(context, authority, file)
        val packages = homeScreenPackages ?: findHomeScreenPackages().also { homeScreenPackages = it }
        for (packageName in packages) {
            context.grantUriPermission(packageName, uri, Intent.FLAG_GRANT_READ_URI_PERMISSION)
        }

        return uri
    }

    /**
     * Deletes the pictures no row has used for a while, so the directory holds little more than the current list's,
     * and takes back the home screen's access to them. Called at the start of each refresh.
     */
    @WorkerThread
    fun removeUnusedPictures() {
        homeScreenPackages = null

        val removed = removePicturesOlderThan(directory, cutoff = System.currentTimeMillis() - MAX_UNUSED_MILLIS)
        for (file in removed) {
            // The system keeps a grant until it is taken back or the phone restarts, whether or not the file is
            // still there; with a new file for every changed picture, they would otherwise pile up.
            context.revokeUriPermission(
                FileProvider.getUriForFile(context, authority, file),
                Intent.FLAG_GRANT_READ_URI_PERMISSION,
            )
        }
    }

    private fun findHomeScreenPackages(): List<String> {
        val homeIntent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME)
        val packageManager = context.packageManager

        val defaultHomeScreen = packageManager.resolveActivity(homeIntent, PackageManager.MATCH_DEFAULT_ONLY)
            ?.activityInfo
            ?.packageName
        val installedHomeScreens = packageManager.queryIntentActivities(homeIntent, 0).map { resolveInfo ->
            val applicationInfo = resolveInfo.activityInfo.applicationInfo
            HomeScreenApp(
                packageName = resolveInfo.activityInfo.packageName,
                isPreinstalled = applicationInfo.flags and PREINSTALLED_FLAGS != 0,
            )
        }

        return homeScreensToGrant(defaultHomeScreen, installedHomeScreens)
    }

    private companion object {
        const val DIRECTORY = "widget_pictures"
        const val AUTHORITY_SUFFIX = ".widget.pictures"
        const val PNG_QUALITY = 100
        const val MAX_UNUSED_MILLIS = 2L * 24 * 60 * 60 * 1000
        const val PREINSTALLED_FLAGS = ApplicationInfo.FLAG_SYSTEM or ApplicationInfo.FLAG_UPDATED_SYSTEM_APP
    }
}

/**
 * An installed app that can be the home screen.
 *
 * @param isPreinstalled whether it came with the phone, rather than being installed by the user or another app.
 */
internal data class HomeScreenApp(val packageName: String, val isPreinstalled: Boolean)

/**
 * The apps to let read the widget's pictures: the home screen the user has chosen, which is where the widget sits.
 *
 * Only while none is chosen - the system then answers with its own chooser - the ones that came with the phone. Any
 * app can say it is a home screen without the user ever using it as one, so granting every app that says so would
 * hand sender pictures to apps that have nothing to do with the widget. A home screen the user installed is chosen as
 * the default as soon as it is used, since the chooser would otherwise come up at every press of the home button.
 */
internal fun homeScreensToGrant(defaultHomeScreen: String?, installedHomeScreens: List<HomeScreenApp>): List<String> {
    if (defaultHomeScreen != null && defaultHomeScreen != SYSTEM_CHOOSER_PACKAGE) {
        return listOf(defaultHomeScreen)
    }

    return installedHomeScreens
        .filter { it.isPreinstalled }
        .map { it.packageName }
        .distinct()
}

/**
 * What [PackageManager.resolveActivity] names when no home screen is chosen and it would show the chooser.
 */
private const val SYSTEM_CHOOSER_PACKAGE = "android"

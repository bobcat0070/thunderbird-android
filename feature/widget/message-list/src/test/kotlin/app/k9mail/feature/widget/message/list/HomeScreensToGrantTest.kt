package app.k9mail.feature.widget.message.list

import assertk.assertThat
import assertk.assertions.containsExactly
import assertk.assertions.isEmpty
import org.junit.Test

class HomeScreensToGrantTest {
    private val preinstalled = HomeScreenApp("com.example.launcher", isPreinstalled = true)
    private val installedByUser = HomeScreenApp("org.example.homescreen", isPreinstalled = false)

    @Test
    fun `the chosen home screen should be the only one granted`() {
        val testSubject = homeScreensToGrant(
            defaultHomeScreen = installedByUser.packageName,
            installedHomeScreens = listOf(preinstalled, installedByUser),
        )

        assertThat(testSubject).containsExactly(installedByUser.packageName)
    }

    @Test
    fun `with no home screen chosen only those that came with the phone should be granted`() {
        val testSubject = homeScreensToGrant(
            defaultHomeScreen = "android",
            installedHomeScreens = listOf(preinstalled, installedByUser),
        )

        assertThat(testSubject).containsExactly(preinstalled.packageName)
    }

    @Test
    fun `with no answer about the home screen only those that came with the phone should be granted`() {
        val testSubject = homeScreensToGrant(
            defaultHomeScreen = null,
            installedHomeScreens = listOf(installedByUser, preinstalled, preinstalled),
        )

        assertThat(testSubject).containsExactly(preinstalled.packageName)
    }

    @Test
    fun `an app installed by the user that only says it is a home screen should not be granted`() {
        val testSubject = homeScreensToGrant(
            defaultHomeScreen = "android",
            installedHomeScreens = listOf(installedByUser),
        )

        assertThat(testSubject).isEmpty()
    }
}

plugins {
    id(ThunderbirdPlugins.Library.android)
}

dependencies {
    implementation(projects.legacy.core)
    implementation(projects.legacy.ui.legacy)

    testImplementation(projects.core.android.account.fake)
    testImplementation(libs.assertk)
    testImplementation(libs.robolectric)
}

android {
    namespace = "app.k9mail.feature.widget.message.list"

    testOptions {
        unitTests {
            isIncludeAndroidResources = true
        }
    }
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

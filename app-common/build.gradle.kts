plugins {
    id(ThunderbirdPlugins.Library.androidCompose)
    alias(libs.plugins.tb.piisafe)
}

android {
    namespace = "net.thunderbird.app.common"

    buildFeatures {
        buildConfig = true
    }
}

dependencies {
    implementation(projects.appComposition)

    api(projects.legacy.common)
    api(projects.legacy.ui.legacy)

    api(projects.feature.account.core)
    api(projects.feature.account.internal)
    api(projects.feature.launcher)
    api(projects.feature.navigation.drawer.api)

    implementation(projects.legacy.core)
    implementation(projects.legacy.ui.base)
    implementation(projects.core.android.account)
    implementation(projects.core.android.common)

    implementation(libs.tb.mobile.components.core.logging.file)
    implementation(libs.filekit.core)
    implementation(projects.core.logging.internal)
    implementation(projects.legacy.logging)
    implementation(projects.core.configstore.api)
    implementation(projects.core.configstore.implBackend)

    implementation(projects.core.featureflag)
    implementation(projects.core.file)
    implementation(libs.kotlinx.serialization.json)

    implementation(projects.core.ui.setting.api)
    implementation(projects.core.ui.setting.implDialog)
    implementation(projects.core.ui.legacy.theme2.common)

    implementation(projects.feature.account.avatar.api)
    implementation(projects.feature.account.avatar.impl)
    implementation(projects.feature.account.settings.api)
    implementation(projects.feature.account.setup)
    implementation(projects.feature.funding.api)
    implementation(projects.feature.mail.account.api)
    implementation(projects.feature.mail.message.composer.internal)
    implementation(projects.feature.migration.provider)
    implementation(projects.feature.notification.api)
    implementation(projects.feature.spamdigest.api)
    implementation(projects.feature.spamdigest.internal)
    implementation(projects.feature.impersonation.api)
    implementation(projects.feature.blocklist.api)
    implementation(projects.feature.blocklist.internal)
    implementation(projects.feature.impersonation.internal)
    implementation(projects.feature.newsletter.api)
    implementation(projects.feature.newsletter.internal)
    implementation(projects.feature.attachments.api)
    implementation(projects.feature.attachments.internal)
    implementation(projects.feature.expiredmail.api)
    implementation(projects.feature.expiredmail.internal)
    implementation(projects.feature.mailboxrules.api)
    implementation(projects.feature.mailboxrules.internal)
    implementation(projects.feature.conversation.api)
    implementation(projects.feature.conversation.internal)
    implementation(projects.feature.todaysummary.api)
    implementation(projects.feature.todaysummary.internal)
    implementation(libs.appauth)
    implementation(libs.okhttp)
    implementation(projects.feature.packages.api)
    implementation(projects.feature.packages.internal)
    implementation(projects.feature.trips.api)
    implementation(projects.feature.trips.internal)
    implementation(projects.feature.plusaddress.api)
    implementation(projects.feature.plusaddress.internal)
    implementation(projects.feature.mail.message.classification.api)
    implementation(projects.feature.widget.messageList)

    implementation(projects.feature.mail.message.api)
    implementation(projects.feature.mail.message.export.api)
    implementation(projects.feature.mail.message.export.implEml)
    implementation(projects.feature.mail.message.list.api)
    implementation(projects.feature.mail.message.reader.api)

    implementation(projects.mail.protocols.imap)
    implementation(projects.backend.imap)

    implementation(projects.feature.thundermail.api)
    implementation(projects.feature.thundermail.internal)

    implementation(libs.androidx.core.splashscreen)
    implementation(libs.androidx.work.runtime)
    implementation(libs.androidx.lifecycle.process)

    implementation(libs.okio)

    testImplementation(projects.core.android.account.fake)
    testImplementation(projects.feature.account.fake)
    testImplementation(projects.core.testing)
    testImplementation(projects.core.android.testing)
    testImplementation(projects.core.configstore.testing)
    testImplementation(projects.legacy.storage)

    testImplementation(libs.mockito.kotlin)
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

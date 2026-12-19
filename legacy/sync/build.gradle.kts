plugins {
    id(ThunderbirdPlugins.Library.jvm)
}

dependencies {
    api(projects.mail.common)
    api(projects.backend.api)
    api(projects.core.android.account)
    api(projects.core.common)
    api(projects.core.logging.api)
    api(projects.feature.mail.folder.api)
    api(projects.feature.mail.account.api)
    api(projects.feature.search.implLegacy)
    api(projects.legacy.mailstore)
    api(projects.legacy.message)
    api(projects.legacy.messageStore)
    api(projects.legacy.syncCommands)
    api(projects.legacy.syncPush)
    api(projects.legacy.syncStore)
    api(libs.tb.mobile.components.core.outcome)
    api(libs.androidx.annotation)
    api(libs.koin.core)

    implementation(projects.core.featureflag)
    implementation(projects.feature.mail.message.list.api)
    implementation(projects.feature.notification.api)
    implementation(libs.kotlinx.coroutines.core)
    implementation(libs.commons.io)

    testImplementation(projects.core.testing)
    testImplementation(projects.core.android.account.fake)
    testImplementation(projects.feature.account.fake)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.tb.mobile.components.core.logging.testing)
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

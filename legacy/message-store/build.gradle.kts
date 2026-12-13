plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(projects.legacy.sqlite)
    api(projects.legacy.mailstore)
    api(projects.core.preference.api)
    api(projects.core.logging.api)
    implementation(projects.core.common)
    implementation(projects.legacy.message)
    implementation(projects.mail.common)
    implementation(projects.feature.mail.folder.api)
    implementation(projects.feature.mail.account.api)
    implementation(projects.feature.search.implLegacy)

    testImplementation(projects.core.testing)
    testImplementation(projects.feature.mail.message.list.api)
    testImplementation(libs.androidx.sqlite.bundled)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.tb.mobile.components.core.logging.testing)
}

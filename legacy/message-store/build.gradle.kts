plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(projects.legacy.sqlite)
    api(projects.legacy.mailstore)
    implementation(projects.legacy.message)
    implementation(projects.mail.common)
    implementation(projects.feature.mail.folder.api)
    implementation(projects.feature.mail.account.api)
    implementation(projects.feature.search.implLegacy)

    testImplementation(projects.core.testing)
    testImplementation(projects.legacy.mailstore)
    testImplementation(projects.feature.mail.message.list.api)
    testImplementation(libs.androidx.sqlite.bundled)
}

plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(projects.legacy.sqlite)
    api(projects.legacy.mailstore)
    api(projects.legacy.message)
    api(projects.feature.mail.message.list.api)

    implementation(projects.core.common)
    implementation(projects.feature.search.implLegacy)
    implementation(projects.mail.common)

    testImplementation(projects.core.testing)
    testImplementation(projects.mail.testing)
    testImplementation(libs.androidx.sqlite.bundled)
}

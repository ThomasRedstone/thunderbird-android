plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(projects.legacy.sqlite)
    implementation(projects.core.common)

    testImplementation(projects.core.testing)
    testImplementation(projects.legacy.mailstore)
    testImplementation(projects.feature.mail.message.list.api)
    testImplementation(libs.androidx.sqlite.bundled)
}

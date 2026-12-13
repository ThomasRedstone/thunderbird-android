plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(projects.legacy.sqlite)
    api(projects.core.logging.api)
    api(projects.feature.account.api)
    api(projects.feature.mail.message.list.api)
    api(projects.mail.common)

    implementation(projects.legacy.mailstore)

    testImplementation(projects.core.testing)
    testImplementation(libs.tb.mobile.components.core.logging.testing)
    testImplementation(projects.feature.account.fake)
    testImplementation(libs.androidx.sqlite.bundled)
}

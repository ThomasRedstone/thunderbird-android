plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(projects.legacy.sqlite)

    implementation(projects.legacy.mailstore)
    implementation(projects.legacy.message)
    implementation(projects.core.common)
    implementation(projects.feature.account.api)
    implementation(projects.feature.mail.message.list.api)
    implementation(projects.mail.common)

    implementation(libs.mime4j.core)
    implementation(libs.commons.io)

    testImplementation(projects.core.testing)
    testImplementation(projects.mail.testing)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.tb.mobile.components.core.logging.testing)
    testImplementation(libs.androidx.sqlite.bundled)
}

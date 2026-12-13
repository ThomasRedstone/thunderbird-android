plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(projects.legacy.sqlite)
    api(projects.legacy.mailstore)
    api(projects.legacy.message)
    api(projects.backend.api)
    api(projects.core.android.account)
    api(projects.feature.mail.message.reader.html)
    api(projects.mail.common)
    api(projects.core.preference.api)
    api(projects.core.logging.api)
    api(projects.feature.account.api)
    api(projects.feature.mail.message.list.api)

    implementation(projects.core.common)
    implementation(projects.feature.mail.folder.api)
    implementation(projects.feature.mail.account.api)
    implementation(projects.feature.search.implLegacy)
    implementation(libs.mime4j.core)
    implementation(libs.commons.io)
    implementation(libs.androidx.annotation)

    testImplementation(projects.core.testing)
    testImplementation(projects.mail.testing)
    testImplementation(projects.feature.account.fake)
    testImplementation(libs.androidx.sqlite.bundled)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.tb.mobile.components.core.logging.testing)
}

plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(projects.library.htmlCleaner)
    api(projects.feature.mail.message.reader.api)
    implementation(projects.core.common)
    implementation(libs.jsoup)
    implementation(libs.koin.core)

    testImplementation(projects.core.testing)
}

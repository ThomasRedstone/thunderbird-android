plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(projects.library.htmlCleaner)
    api(projects.feature.mail.message.reader.api)
    api(projects.mail.common)
    implementation(projects.core.common)
    implementation(projects.core.featureflag)
    implementation(libs.jsoup)
    implementation(libs.koin.core)

    testImplementation(projects.core.testing)
}

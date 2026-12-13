plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(libs.androidx.sqlite)
    api(projects.core.common)

    testImplementation(projects.core.testing)
    testImplementation(libs.androidx.sqlite.bundled)
}

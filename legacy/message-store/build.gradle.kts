plugins {
    id(ThunderbirdPlugins.Library.jvm)
    alias(libs.plugins.android.lint)
}

dependencies {
    api(projects.legacy.sqlite)

    testImplementation(projects.core.testing)
    testImplementation(libs.androidx.sqlite.bundled)
}

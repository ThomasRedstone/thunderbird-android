plugins {
    id(ThunderbirdPlugins.Library.jvm)
}

dependencies {
    implementation(projects.legacy.message)

    implementation(projects.core.common)
    implementation(projects.core.android.account)
    implementation(projects.feature.mail.account.api)
    implementation(projects.feature.mail.folder.api)
    implementation(projects.feature.search.implLegacy)

    implementation(projects.mail.common)

    testImplementation(projects.core.android.account.fake)
    testImplementation(libs.mockito.kotlin)
    testImplementation(libs.turbine)
    testImplementation(projects.feature.account.fake)
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 7
}

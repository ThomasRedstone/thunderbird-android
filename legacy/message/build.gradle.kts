plugins {
    id(ThunderbirdPlugins.Library.jvm)
}

dependencies {
    api(libs.jetbrains.annotations)

    implementation(projects.feature.account.api)
    implementation(projects.feature.search.implLegacy)

    implementation(projects.mail.common)
    implementation(projects.backend.api)
}

codeCoverage {
    branchCoverage = 50
    lineCoverage = 33
}

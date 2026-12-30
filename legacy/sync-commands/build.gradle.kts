plugins {
    id(ThunderbirdPlugins.Library.jvm)
}

dependencies {
    api(projects.core.common)
    api(projects.feature.account.api)
    api(projects.feature.mail.folder.api)
    api(projects.feature.mail.message.api)

    implementation(libs.moshi)
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

plugins {
    id(ThunderbirdPlugins.Library.jvm)
}

dependencies {
    api(projects.backend.api)
    api(projects.backend.imap)
    api(projects.backend.pop3)
    api(projects.core.android.account)

    implementation(projects.core.common)
    implementation(projects.feature.account.api)
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

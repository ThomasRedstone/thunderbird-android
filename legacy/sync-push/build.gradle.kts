plugins {
    id(ThunderbirdPlugins.Library.jvm)
}

dependencies {
    api(projects.core.common)
    api(projects.core.logging.api)
    api(projects.core.android.account)
    api(projects.core.preference.api)
    api(projects.backend.api)
    api(projects.feature.account.api)
    api(projects.feature.mail.account.api)
    api(projects.feature.mail.folder.api)
    api(libs.tb.mobile.components.core.outcome)

    testImplementation(projects.core.testing)
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

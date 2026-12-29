plugins {
    id(ThunderbirdPlugins.Library.jvm)
}

dependencies {
    api(projects.core.common)
    api(projects.feature.account.api)
    api(projects.feature.mail.message.api)
    api(projects.legacy.message)
    api(projects.legacy.syncCommands)
    api(projects.mail.common)
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

plugins {
    id(ThunderbirdPlugins.Library.jvm)
}

dependencies {
    api(projects.core.android.account)
    api(projects.feature.mail.account.fake)
}

codeCoverage {
    lineCoverage = 0
}

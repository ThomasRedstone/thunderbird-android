plugins {
    id(ThunderbirdPlugins.Library.kmp)
}

kotlin {
    android {
        namespace = "net.thunderbird.core.oauth"
    }
}

codeCoverage {
    lineCoverage = 0
}

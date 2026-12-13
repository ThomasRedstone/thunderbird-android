plugins {
    id(ThunderbirdPlugins.Library.kmp)
}

kotlin {
    explicitApi()

    android {
        namespace = "net.thunderbird.feature.mail.message.composer.response"
    }
}

codeCoverage {
    lineCoverage = 0
}

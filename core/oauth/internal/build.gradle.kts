plugins {
    id(ThunderbirdPlugins.Library.kmp)
}

kotlin {
    android {
        namespace = "net.thunderbird.core.oauth.internal"
    }
    sourceSets {
        commonMain.dependencies {
            api(projects.core.oauth.api)
        }
        commonTest.dependencies {
            implementation(projects.core.testing)
        }
    }
}

codeCoverage {
    lineCoverage = 0
}

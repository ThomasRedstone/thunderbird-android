plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "net.thunderbird.feature.account.avatar.impl"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.common)
            implementation(projects.core.ui.compose.common)
            implementation(projects.core.file)

            implementation(projects.feature.account.avatar.api)
        }
        jvmTest.dependencies {
            implementation(projects.core.testing)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "net.thunderbird.feature.account.avatar.impl.resources"
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

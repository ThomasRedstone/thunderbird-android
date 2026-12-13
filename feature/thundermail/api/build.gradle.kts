plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "net.thunderbird.feature.thundermail"
    }

    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.featureflag)
            implementation(projects.core.ui.navigation)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "net.thunderbird.feature.thundermail.resources"
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    explicitApi()

    android {
        namespace = "net.thunderbird.feature.mail.folder.picker"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.feature.mail.folder.api)
        }
    }
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

compose.resources {
    publicResClass = true
    packageOfResClass = "net.thunderbird.feature.mail.folder.picker.resources"
}

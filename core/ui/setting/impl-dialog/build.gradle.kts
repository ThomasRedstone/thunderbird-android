plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "net.thunderbird.core.ui.setting.dialog"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.ui.setting.api)
            implementation(projects.core.ui.setting.component)
        }
        androidHostTest.dependencies {
            implementation(projects.core.ui.compose.testing)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "net.thunderbird.core.ui.setting.dialog.resources"
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

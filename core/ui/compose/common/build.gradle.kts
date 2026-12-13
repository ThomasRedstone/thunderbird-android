plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "app.k9mail.core.ui.compose.common"
    }
    sourceSets {
        commonMain.dependencies {
            api(projects.core.ui.contract)

            implementation(projects.core.common)
        }
        androidMain.dependencies {
            implementation(libs.androidx.window)
        }
        androidHostTest.dependencies {
            implementation(projects.core.ui.compose.testing)
            implementation(projects.core.android.testing)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "app.k9mail.core.ui.compose.common.resources"
}

codeCoverage {
    branchCoverage = 2
    lineCoverage = 8
}

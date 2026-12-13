plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "app.k9mail.feature.account.oauth"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.common)
            implementation(projects.core.ui.contract)
            implementation(projects.core.ui.compose.common)

            implementation(projects.mail.common)

            implementation(projects.feature.account.common)

            implementation(libs.jetbrains.compose.material3)
        }
        androidMain.dependencies {
            implementation(libs.appauth)
        }
        androidHostTest.dependencies {
            implementation(projects.core.ui.compose.testing)

            implementation(libs.mockito.kotlin)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "app.k9mail.feature.account.oauth.resources"
}

codeCoverage {
    branchCoverage = 7
    lineCoverage = 5
}

plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "net.thunderbird.feature.account.server.settings"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.ui.contract)
            implementation(projects.core.common)
            implementation(projects.core.validation)

            implementation(projects.mail.common)
            implementation(projects.mail.protocols.imap)

            implementation(projects.feature.account.common)
            implementation(libs.jetbrains.compose.navigation.event)
        }
        androidMain.dependencies {
            implementation(libs.androidx.activity.compose)
            implementation(libs.androidx.biometric)
        }
        androidHostTest.dependencies {
            implementation(projects.core.ui.compose.testing)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "net.thunderbird.feature.account.server.settings.resources"
}

codeCoverage {
    branchCoverage = 1
    lineCoverage = 3
}

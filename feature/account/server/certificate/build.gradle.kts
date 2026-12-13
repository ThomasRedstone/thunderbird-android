plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "app.k9mail.feature.account.server.certificate"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.common)
            implementation(projects.core.ui.compose.common)
            implementation(projects.feature.account.common)

            implementation(projects.mail.common)
            implementation(libs.okio)
            implementation(libs.jetbrains.compose.navigation.event)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "app.k9mail.feature.account.server.certificate.resources"
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

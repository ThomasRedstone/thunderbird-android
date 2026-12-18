plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "app.k9mail.feature.account.edit"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.common)
            implementation(projects.core.validation)
            implementation(projects.core.ui.contract)
            implementation(projects.core.ui.navigation)

            implementation(projects.mail.common)

            implementation(projects.feature.account.api)
            implementation(projects.feature.account.common)
            implementation(projects.feature.account.oauth)
            implementation(projects.feature.account.server.settings)
            implementation(projects.feature.account.server.certificate)
            implementation(projects.feature.account.server.validation)

            implementation(libs.jetbrains.compose.navigation.event)
        }
        jvmTest.dependencies {
            implementation(projects.mail.protocols.imap)
        }
        androidHostTest.dependencies {
            implementation(projects.core.ui.compose.testing)
            implementation(projects.mail.protocols.imap)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "app.k9mail.feature.account.edit.resources"
}

codeCoverage {
    branchCoverage = 2
    lineCoverage = 8
}

plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "app.k9mail.feature.account.server.validation"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.ui.contract)
            implementation(projects.core.common)

            implementation(projects.mail.common)
            implementation(projects.mail.protocols.imap)
            implementation(projects.mail.protocols.pop3)
            implementation(projects.mail.protocols.smtp)

            implementation(projects.feature.account.common)
            implementation(projects.feature.account.oauth)
            implementation(projects.feature.account.server.certificate)

            implementation(libs.jetbrains.compose.navigation.event)
        }
        androidHostTest.dependencies {
            implementation(projects.core.ui.compose.testing)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "app.k9mail.feature.account.server.validation.resources"
}

codeCoverage {
    branchCoverage = 13
    lineCoverage = 6
}

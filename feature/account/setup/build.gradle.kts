plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "app.k9mail.feature.account.setup"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.common)
            implementation(projects.core.validation)
            implementation(projects.core.ui.contract)
            implementation(projects.core.ui.navigation)

            implementation(projects.mail.common)
            implementation(projects.mail.protocols.imap)
            implementation(projects.mail.protocols.pop3)
            implementation(projects.mail.protocols.smtp)
            implementation(projects.feature.account.api)
            implementation(projects.feature.mail.folder.api)

            implementation(projects.feature.autodiscovery.service)
            implementation(projects.feature.autodiscovery.demo)

            implementation(projects.feature.thundermail.api)

            api(projects.feature.account.common)
            implementation(projects.feature.account.oauth)
            implementation(projects.feature.account.server.settings)
            implementation(projects.feature.account.server.certificate)
            api(projects.feature.account.server.validation)

            implementation(libs.jetbrains.compose.navigation.event)
        }
        androidMain.dependencies {
            // Not referenced by the sources; kept so the Android app graph still includes it.
            implementation(projects.feature.settings.import)
        }
        androidHostTest.dependencies {
            implementation(projects.core.ui.compose.testing)
            implementation(projects.core.featureflag)

            implementation(project.dependencies.platform(libs.forkhandles.bom))
            implementation(libs.forkhandles.fabrikate4k)
        }
        jvmTest.dependencies {
            implementation(project.dependencies.platform(libs.forkhandles.bom))
            implementation(libs.forkhandles.fabrikate4k)
            implementation(libs.tb.mobile.components.ui.testing)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "app.k9mail.feature.account.setup.resources"
}

codeCoverage {
    branchCoverage = 3
    lineCoverage = 4
}

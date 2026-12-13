plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "app.k9mail.feature.onboarding.main"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.common)
            implementation(projects.core.ui.navigation)
            implementation(projects.feature.onboarding.welcome)
            implementation(projects.feature.account.setup)
            implementation(projects.feature.onboarding.permissions)
            implementation(projects.feature.onboarding.migration.api)
            implementation(projects.feature.thundermail.api)
        }
        androidMain.dependencies {
            implementation(projects.feature.settings.import)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "app.k9mail.feature.onboarding.main.resources"
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

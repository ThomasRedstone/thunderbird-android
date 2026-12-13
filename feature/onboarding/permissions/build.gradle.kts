plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "app.k9mail.feature.onboarding.permissions"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.common)
            implementation(projects.core.android.permissions)
            implementation(projects.core.ui.contract)
            implementation(projects.feature.account.common)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "app.k9mail.feature.onboarding.permissions.resources"
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

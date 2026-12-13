plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "app.k9mail.feature.account.common"
    }
    sourceSets {
        commonMain.dependencies {
            implementation(projects.core.common)
            implementation(projects.feature.account.api)
            implementation(projects.mail.common)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "app.k9mail.feature.account.common.resources"
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

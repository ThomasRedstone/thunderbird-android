plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "net.thunderbird.feature.settings.general"
    }
    sourceSets {
        commonMain.dependencies {
            api(projects.core.preference.api)
            implementation(projects.core.common)
            implementation(projects.core.ui.setting.api)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "net.thunderbird.feature.settings.general.resources"
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

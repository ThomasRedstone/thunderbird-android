plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "net.thunderbird.feature.navigation.drawer.api"
    }
    sourceSets {
        commonMain.dependencies {
            api(projects.feature.account.api)
            api(projects.feature.mail.folder.api)
        }
        androidMain.dependencies {
            implementation(libs.androidx.appcompat)
        }
    }
}

codeCoverage {
    lineCoverage = 0
}

plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "net.thunderbird.feature.navigation.drawer.dropdown"
    }
    sourceSets {
        commonMain.dependencies {
            api(projects.feature.navigation.drawer.api)

            implementation(projects.core.ui.contract)
            implementation(projects.core.ui.theme.api)

            implementation(projects.feature.account.avatar.api)
            implementation(projects.feature.account.avatar.impl)
            implementation(projects.feature.mail.account.api)
            implementation(projects.feature.mail.folder.api)
            implementation(projects.feature.notification.api)

            implementation(projects.core.featureflag)
        }
        androidMain.dependencies {
            implementation(projects.core.android.account)

            implementation(projects.feature.search.implLegacy)
            implementation(projects.legacy.mailstore)
            implementation(projects.legacy.message)
            implementation(projects.legacy.ui.folder)

            // Fakes used by the previews
            implementation(projects.feature.account.fake)
        }
        jvmTest.dependencies {
            implementation(libs.mockito.kotlin)
            implementation(projects.feature.account.fake)
        }
        androidHostTest.dependencies {
            implementation(projects.core.ui.compose.testing)
            implementation(projects.feature.account.fake)

            implementation(libs.mockito.kotlin)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "net.thunderbird.feature.navigation.drawer.dropdown.resources"
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 9
}

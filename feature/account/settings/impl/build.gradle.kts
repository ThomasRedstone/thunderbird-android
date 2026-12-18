import com.android.build.api.withAndroid
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "net.thunderbird.feature.account.settings"
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    applyDefaultHierarchyTemplate {
        common {
            group("commonJvm") {
                @Suppress("UnstableApiUsage")
                withAndroid()
                withJvm()
            }
        }
    }

    sourceSets {
        commonMain.dependencies {
            api(projects.feature.account.api)
            implementation(projects.feature.account.core)
            implementation(projects.feature.account.avatar.api)
            implementation(projects.feature.account.avatar.impl)

            implementation(projects.core.featureflag)
            implementation(projects.core.android.account)
            implementation(projects.feature.mail.account.api)
            api(projects.feature.mail.folder.api)
            implementation(projects.core.file)
            implementation(projects.core.validation)

            implementation(projects.core.ui.setting.api)
            implementation(projects.core.ui.setting.component)

            implementation(projects.core.ui.contract)
            implementation(projects.core.ui.navigation)
            implementation(projects.core.common)

            implementation(libs.uri)
            implementation(libs.koin.compose)
            implementation(libs.koin.compose.viewmodel)
        }

        androidMain.dependencies {
            api(projects.feature.account.settings.api)
            implementation(projects.feature.launcher)
            implementation(projects.legacy.ui.legacy)
            implementation(projects.core.ui.setting.implDialog)
        }

        androidHostTest.dependencies {
            implementation(projects.core.ui.compose.testing)
        }
    }
}

compose.resources {
    publicResClass = true
    packageOfResClass = "net.thunderbird.feature.account.settings.resources"
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 4
}

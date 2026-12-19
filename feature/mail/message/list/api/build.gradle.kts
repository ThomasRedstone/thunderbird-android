import com.android.build.api.withAndroid
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    android {
        namespace = "net.thunderbird.feature.mail.message.list"
        androidResources.enable = true
    }

    // Sources shared by Android and the JVM desktop target (the sort type mapping onto core.android.account).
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
            api(libs.tb.mobile.components.core.outcome)
            api(projects.core.ui.contract)

            implementation(projects.core.common)
            implementation(projects.core.featureflag)
            implementation(projects.core.preference.api)
            implementation(projects.feature.account.api)
            implementation(projects.feature.mail.account.api)
            implementation(projects.feature.mail.folder.api)
            implementation(projects.feature.notification.api)
        }
        commonTest.dependencies {
            implementation(libs.tb.mobile.components.ui.testing)
        }
        jvmTest.dependencies {
            implementation(libs.kotlinx.datetime)
        }
        getByName("commonJvmMain").dependencies {
            implementation(projects.core.android.account)
        }
        jvmMain.dependencies {
            implementation(projects.feature.mail.message.reader.api)
            implementation(libs.kotlinx.datetime)
        }
        androidMain.dependencies {
            implementation(libs.androidx.fragment)
        }
    }
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 0
}

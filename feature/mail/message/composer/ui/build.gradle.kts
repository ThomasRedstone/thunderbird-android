import com.android.build.api.withAndroid
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id(ThunderbirdPlugins.Library.kmpCompose)
}

kotlin {
    explicitApi()

    android {
        namespace = "net.thunderbird.feature.mail.message.composer.ui"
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
            api(projects.feature.mail.message.composer.response)
        }
        getByName("commonJvmMain").dependencies {
            api(projects.mail.common)
            api(projects.core.android.account)
            implementation(projects.core.common)
        }
        getByName("commonJvmTest").dependencies {
            implementation(libs.tb.mobile.components.core.logging.testing)
        }
    }
}

codeCoverage {
    lineCoverage = 0
}

compose.resources {
    packageOfResClass = "net.thunderbird.feature.mail.message.composer.ui.resources"
}

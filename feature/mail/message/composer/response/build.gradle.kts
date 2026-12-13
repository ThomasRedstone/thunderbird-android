import com.android.build.api.withAndroid
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id(ThunderbirdPlugins.Library.kmp)
}

kotlin {
    explicitApi()

    android {
        namespace = "net.thunderbird.feature.mail.message.composer.response"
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
        getByName("commonJvmMain").dependencies {
            api(projects.mail.common)
            api(projects.core.android.account)
        }
        getByName("commonJvmTest").dependencies {
            implementation(libs.mockito.kotlin)
        }
    }
}

codeCoverage {
    lineCoverage = 0
}

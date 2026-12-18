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
            api(projects.feature.mail.message.reader.html)
            implementation(projects.core.preference.api)
            implementation(projects.core.common)
            implementation(libs.mime4j.core)
        }
        getByName("commonJvmTest").dependencies {
            implementation(libs.tb.mobile.components.core.logging.testing)
            implementation(projects.core.common)
        }
    }
}

codeCoverage {
    lineCoverage = 0
}

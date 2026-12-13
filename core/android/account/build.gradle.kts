import com.android.build.api.withAndroid
import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id(ThunderbirdPlugins.Library.kmp)
    alias(libs.plugins.kotlin.parcelize)
}

kotlin {
    android {
        namespace = "net.thunderbird.core.android.account"

        compilerOptions {
            // Lets the parcelize plugin treat the shared CommonParcelize annotation as Parcelize.
            freeCompilerArgs.addAll(
                "-P",
                "plugin:org.jetbrains.kotlin.parcelize:additionalAnnotation=" +
                    "net.thunderbird.core.android.account.CommonParcelize",
            )
        }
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
            api(projects.feature.account.storage.api)
            implementation(projects.feature.notification.api)
            implementation(projects.core.common)
            implementation(projects.core.preference.api)
            implementation(projects.feature.mail.account.api)
            implementation(projects.feature.mail.folder.api)
        }
        getByName("commonJvmMain").dependencies {
            api(projects.mail.common)
            implementation(projects.backend.api)
        }
        jvmTest.dependencies {
            implementation(projects.feature.account.fake)
        }
    }
}

codeCoverage {
    branchCoverage = 0
    lineCoverage = 36
}

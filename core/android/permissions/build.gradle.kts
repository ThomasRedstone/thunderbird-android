plugins {
    id(ThunderbirdPlugins.Library.kmp)
}

kotlin {
    android {
        namespace = "app.k9mail.core.android.permissions"
    }
    sourceSets {
        androidHostTest.dependencies {
            implementation(libs.androidx.test.core)
            implementation(libs.robolectric)
        }
    }
}

codeCoverage {
    branchCoverage = 66
    lineCoverage = 71
}

plugins {
    alias(libs.plugins.android.application)
}

android {
    namespace = "tw.oaovertime"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "tw.oaovertime"
        minSdk = 26
        targetSdk = 37
        versionCode = 1
        versionName = "0.1-debug-dump"
    }

    buildTypes {
        release {
            optimization {
                enable = false
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.appcompat)
    implementation(libs.material)
    implementation(libs.androidx.webkit)
    implementation(libs.androidx.recyclerview)
    testImplementation(libs.junit)
}

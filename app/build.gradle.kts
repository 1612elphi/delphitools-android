plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.compose)
}

android {
    namespace = "com.delphi.delphitools"
    compileSdk {
        version = release(37)
    }

    defaultConfig {
        applicationId = "com.delphi.delphitools"
        minSdk = 30
        targetSdk = 37
        versionCode = 2
        versionName = "1.0"

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    val uploadKeystore = file("${System.getProperty("user.home")}/.android/dt-upload.jks")
    // locked keychain: unsigned release
    val pass = if (!uploadKeystore.exists()) "" else providers.exec {
        commandLine("security", "find-generic-password", "-s", "dt-android-upload", "-w")
        isIgnoreExitValue = true
    }.standardOutput.asText.get().trim()
    signingConfigs {
        if (pass.isNotEmpty()) {
            create("upload") {
                storeFile = uploadKeystore
                storePassword = pass
                keyAlias = "upload"
                keyPassword = pass
            }
        }
    }

    buildTypes {
        release {
            signingConfig = signingConfigs.findByName("upload")
            optimization {
                enable = true
                keepRules {
                    files.add(file("proguard-rules.pro"))
                }
            }
        }
        // debug-signed release, perf testing
        create("profile") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            matchingFallbacks += "release"
            // other abis: 134 mb
            ndk {
                abiFilters += "arm64-v8a"
            }
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_11
        targetCompatibility = JavaVersion.VERSION_11
    }
    buildFeatures {
        compose = true
    }
    externalNativeBuild {
        cmake {
            path = file("src/main/cpp/CMakeLists.txt")
        }
    }
}

dependencies {
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.window)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.ui.graphics)
    implementation(libs.androidx.compose.ui.tooling.preview)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.heifwriter)
    implementation(libs.zxing.core)
    implementation(libs.brotli.dec)
    implementation(libs.onnxruntime.android)
    testImplementation(libs.junit)
    // the android.jar stubs of org.json throw
    testImplementation(libs.org.json)
    androidTestImplementation(platform(libs.androidx.compose.bom))
    androidTestImplementation(libs.androidx.compose.ui.test.junit4)
    androidTestImplementation(libs.androidx.espresso.core)
    androidTestImplementation(libs.androidx.junit)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    debugImplementation(libs.androidx.compose.ui.tooling)
}
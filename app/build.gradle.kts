plugins {
    id("com.android.application")
}

android {
    namespace = "app.linkgrab"
    compileSdk = 37

    defaultConfig {
        applicationId = "app.linkgrab"
        minSdk = 24
        targetSdk = 35
        versionCode = 5
        versionName = "0.4"
    }

    // One APK per processor type: 64-bit phones, older 32-bit phones, PC emulator.
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a", "armeabi-v7a", "x86_64")
            isUniversalApk = false
        }
    }

    // The engine runs python and ffmpeg as programs, so they must exist as real files on the phone.
    packaging {
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols += "**/*.so"
        }
    }

    // The installed app is not debuggable, so saved logins cannot be read over USB. It is signed with this PC's
    // own key, which lets it update the earlier test version.
    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("debug")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

dependencies {
    val engine = "0.18.1"
    implementation("io.github.junkfood02.youtubedl-android:library:$engine")
    implementation("io.github.junkfood02.youtubedl-android:ffmpeg:$engine")
    implementation("androidx.core:core:1.19.1")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.10.2")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

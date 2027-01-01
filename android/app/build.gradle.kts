plugins {
    id("com.android.application")
}

// The native libraries (libarmsx3-core.so, libarmsx3-jni.so) come from scripts/build-core.sh
// into src/main/jniLibs/arm64-v8a/; Gradle only packages them.
val appVersion = "0.1.0"

android {
    namespace = "io.github.lorenzomontorsi.playsurf"
    compileSdk = 36

    defaultConfig {
        applicationId = "io.github.lorenzomontorsi.playsurf"
        // the core is built for API 33 (Android 13), as ARMSX3 builds it
        minSdk = 33
        targetSdk = 35
        versionCode = 1
        versionName = appVersion
        ndk { abiFilters += "arm64-v8a" }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    packaging {
        // extracted at install: the glue dlopen()s the core by path from nativeLibraryDir
        jniLibs { useLegacyPackaging = true }
    }

    signingConfigs {
        create("release") {
            val ks = System.getenv("PLAYSURF_KEYSTORE")
            if (ks != null) {
                storeFile = file(ks)
                storePassword = System.getenv("PLAYSURF_KEYSTORE_PASSWORD")
                keyAlias = System.getenv("PLAYSURF_KEY_ALIAS")
                keyPassword = System.getenv("PLAYSURF_KEY_PASSWORD")
            } else {
                initWith(getByName("debug"))
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("release")
        }
    }

    lint { abortOnError = false }
}

dependencies {
    implementation("androidx.annotation:annotation:1.9.1")
}

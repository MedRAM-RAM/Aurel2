import java.util.Properties

plugins {
    id("com.android.application")
}

dependencies {
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
}

/**
 * Release signing key: from keystore.properties (see keystore.properties.example; never
 * committed) or, in CI, from AUREL_KEYSTORE* environment variables. Without either,
 * release builds use app/debug.keystore. That key is public (it is in the repository), so it
 * only keeps builds updatable over each other until the real key is set up.
 */
val releaseKey: Map<String, String>? = run {
    val file = rootProject.file("keystore.properties")
    if (file.exists()) {
        val p = Properties().apply { file.inputStream().use(::load) }
        p.stringPropertyNames().associateWith { p.getProperty(it) }
    } else {
        System.getenv("AUREL_KEYSTORE")?.let { path ->
            mapOf(
                "storeFile" to path,
                "storePassword" to System.getenv("AUREL_KEYSTORE_PASSWORD").orEmpty(),
                "keyAlias" to System.getenv("AUREL_KEY_ALIAS").orEmpty(),
                "keyPassword" to System.getenv("AUREL_KEY_PASSWORD").orEmpty(),
            )
        }
    }
}

android {
    namespace = "com.aurel.home"
    compileSdk = 36

    defaultConfig {
        applicationId = "com.aurel.home"
        minSdk = 28
        targetSdk = 36
        // Bump both for every build: the updater compares versionName, Android needs a higher versionCode.
        versionCode = 111
        versionName = "1.10.0"
    }

    signingConfigs {
        getByName("debug") {
            storeFile = file("debug.keystore")
            storePassword = "android"
            keyAlias = "androiddebugkey"
            keyPassword = "android"
        }
        releaseKey?.let { key ->
            create("release") {
                storeFile = file(key.getValue("storeFile"))
                storePassword = key.getValue("storePassword")
                keyAlias = key.getValue("keyAlias")
                keyPassword = key.getValue("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
        }
    }

    // ARM64 phones only: one APK, and only arm64 binaries are built (native/build-all.sh arm64-v8a).
    splits {
        abi {
            isEnable = true
            reset()
            include("arm64-v8a")
            isUniversalApk = false
        }
    }

    packaging {
        jniLibs {
            // The daemons are executables disguised as lib*.so. They must be extracted to
            // nativeLibraryDir (the only exec-allowed location for targetSdk >= 29) and left unstripped.
            useLegacyPackaging = true
            keepDebugSymbols += "**/*.so"
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
}

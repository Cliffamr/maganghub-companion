plugins { id("com.android.application"); id("org.jetbrains.kotlin.android") }

val stableStore = System.getenv("MAGANG_SIGNING_STORE_FILE")
val stableStorePassword = System.getenv("MAGANG_SIGNING_STORE_PASSWORD")
val stableKeyAlias = System.getenv("MAGANG_SIGNING_KEY_ALIAS")
val stableKeyPassword = System.getenv("MAGANG_SIGNING_KEY_PASSWORD")
gradle.taskGraph.whenReady {
    if (allTasks.any { it.name.contains("Release") }) {
        check(listOf(stableStore, stableStorePassword, stableKeyAlias, stableKeyPassword).all { !it.isNullOrBlank() }
            && file(stableStore!!).isFile) { "Release signing credentials are required" }
    }
}

android {
    namespace = "dev.kalane.maganghub"
    compileSdk = 35
    defaultConfig {
        applicationId = "dev.kalane.maganghub"
        minSdk = 26
        targetSdk = 35
        versionCode = 26
        versionName = "0.12.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        ndk { abiFilters += listOf("arm64-v8a", "x86_64") }
    }
    signingConfigs {
        create("stable") {
            storeFile = stableStore?.let { file(it) }
            storeType = "PKCS12"
            storePassword = stableStorePassword
            keyAlias = stableKeyAlias
            keyPassword = stableKeyPassword
        }
    }
    buildTypes {
        debug {
            isDebuggable = true
            // Full CI signs the exercised debug build and release with the same persistent key.
            if (!stableStore.isNullOrBlank()) signingConfig = signingConfigs.getByName("stable")
        }
        release {
            isMinifyEnabled = false
            signingConfig = signingConfigs.getByName("stable")
        }
    }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }
    kotlinOptions { jvmTarget = "17" }
    testOptions { animationsDisabled = true }
    if (providers.gradleProperty("magangReleaseSmoke").orNull == "true") testBuildType = "release"
    lint { abortOnError = true }
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.work:work-runtime-ktx:2.10.1")
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.json:json:20240303")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.test.ext:junit:1.2.1")
    androidTestImplementation("androidx.test:core-ktx:1.6.1")
    androidTestImplementation("androidx.test.uiautomator:uiautomator:2.3.0")
    androidTestImplementation("androidx.work:work-testing:2.10.1")
}

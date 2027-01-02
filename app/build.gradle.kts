import java.util.Properties

plugins {
    id("com.android.application")
    id("org.jetbrains.kotlin.android")
    id("org.jetbrains.kotlin.plugin.compose")
}

val driverBaseUrl = (project.findProperty("XACHANDGO_DRIVER_BASE_URL") as String?)
    ?.takeIf { it.isNotBlank() }
    ?: System.getenv("XACHANDGO_DRIVER_BASE_URL")?.takeIf { it.isNotBlank() }
    ?: "https://raw.githubusercontent.com/Tiendat99/XachAndGo/main/drivers/"

val githubRepo = (project.findProperty("XACHANDGO_GITHUB_REPO") as String?)
    ?.takeIf { it.isNotBlank() }
    ?: System.getenv("XACHANDGO_GITHUB_REPO")?.takeIf { it.isNotBlank() }
    ?: "Tiendat99/XachAndGo"

val keystorePropsFile = rootProject.file("keystore.properties")
val keystoreProps = Properties().apply {
    if (keystorePropsFile.exists()) {
        keystorePropsFile.inputStream().use { load(it) }
    }
}
val envKeystorePath = System.getenv("XACHANDGO_KEYSTORE_PATH")?.takeIf { it.isNotBlank() }
val localTestKeystore = rootProject.file("keystore/local-release-test.jks")
val resolvedStoreFile = when {
    keystoreProps.getProperty("storeFile")?.isNotBlank() == true ->
        rootProject.file(keystoreProps.getProperty("storeFile"))
    !envKeystorePath.isNullOrBlank() ->
        file(envKeystorePath)
    localTestKeystore.exists() ->
        localTestKeystore
    else -> null
}
val isUsingLocalTestKeystore = resolvedStoreFile == localTestKeystore && localTestKeystore.exists()
val resolvedStorePassword = keystoreProps.getProperty("storePassword")?.takeIf { it.isNotBlank() }
    ?: System.getenv("XACHANDGO_KEYSTORE_PASSWORD")?.takeIf { it.isNotBlank() }
    ?: if (isUsingLocalTestKeystore) "xachandgo-local-test" else null
val resolvedKeyAlias = keystoreProps.getProperty("keyAlias")?.takeIf { it.isNotBlank() }
    ?: System.getenv("XACHANDGO_KEY_ALIAS")?.takeIf { it.isNotBlank() }
    ?: if (isUsingLocalTestKeystore) "xachandgo-test" else null
val resolvedKeyPassword = keystoreProps.getProperty("keyPassword")?.takeIf { it.isNotBlank() }
    ?: System.getenv("XACHANDGO_KEY_PASSWORD")?.takeIf { it.isNotBlank() }
    ?: if (isUsingLocalTestKeystore) "xachandgo-local-test" else null

if (resolvedStoreFile != null && !resolvedStoreFile.exists()) {
    throw GradleException("Configured release keystore file does not exist: ${resolvedStoreFile.absolutePath}")
}
if (resolvedStoreFile != null && !isUsingLocalTestKeystore &&
    (resolvedStorePassword == null || resolvedKeyAlias == null || resolvedKeyPassword == null)
) {
    throw GradleException(
        "Incomplete release signing credentials for ${resolvedStoreFile.name}. " +
            "Provide storePassword, keyAlias, and keyPassword via keystore.properties or XACHANDGO_KEYSTORE_* env vars."
    )
}
val strictSigning = (
    (project.findProperty("XACHANDGO_STRICT_SIGNING") as String?)
        ?: System.getenv("XACHANDGO_STRICT_SIGNING")
    )?.equals("true", ignoreCase = true) == true

android {
    namespace = "vn.xachandgo.adb"
    compileSdk = 35

    defaultConfig {
        applicationId = "vn.xachandgo.adb"
        minSdk = 29
        targetSdk = 35
        versionCode = 14
        versionName = "3.1.0"
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        // AGP 8.7.2 uses resourceConfigurations (androidResources.localeFilters requires AGP 8.8+).
        resourceConfigurations += listOf("en", "vi")

        val escapedDriverBaseUrl = driverBaseUrl
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r", "")
            .replace("\n", "")
        val escapedGithubRepo = githubRepo
            .replace("\\", "\\\\")
            .replace("\"", "\\\"")
            .replace("\r", "")
            .replace("\n", "")
        // Configure your GitHub raw driver repository URL via -PXACHANDGO_DRIVER_BASE_URL=... or here
        buildConfigField(
            "String",
            "DRIVER_BASE_URL",
            "\"$escapedDriverBaseUrl\""
        )
        buildConfigField(
            "String",
            "GITHUB_REPO",
            "\"$escapedGithubRepo\""
        )
    }

    dependenciesInfo {
        includeInApk = false
        includeInBundle = false
    }

    flavorDimensions += "distribution"
    productFlavors {
        create("github") {
            dimension = "distribution"
            isDefault = true
            buildConfigField("boolean", "SELF_UPDATE_ENABLED", "true")
        }
        create("fdroid") {
            dimension = "distribution"
            buildConfigField("boolean", "SELF_UPDATE_ENABLED", "false")
        }
    }

    signingConfigs {
        if (resolvedStoreFile != null && resolvedStoreFile.exists()) {
            create("release") {
                storeFile = resolvedStoreFile
                storePassword = resolvedStorePassword
                keyAlias = resolvedKeyAlias
                keyPassword = resolvedKeyPassword
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
            signingConfig = if (resolvedStoreFile != null && resolvedStoreFile.exists()) {
                if (strictSigning && isUsingLocalTestKeystore) {
                    throw GradleException(
                        "XACHANDGO_STRICT_SIGNING=true forbids signing with local-release-test.jks."
                    )
                }
                signingConfigs.getByName("release")
            } else if (strictSigning) {
                throw GradleException(
                    "XACHANDGO_STRICT_SIGNING=true requires a release keystore " +
                        "(configure keystore.properties or XACHANDGO_KEYSTORE_* env vars)."
                )
            } else {
                logger.warn("XachAndGo: No release keystore configured; signing release APK with debug key for testing.")
                signingConfigs.getByName("debug")
            }
        }
        debug {
            isMinifyEnabled = false
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    kotlinOptions {
        jvmTarget = "17"
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
        unitTests.isReturnDefaultValues = true
        unitTests.all {
            it.maxHeapSize = "1536m"
            it.testLogging {
                events("passed", "skipped", "failed")
                showExceptions = true
                showCauses = true
                showStackTraces = true
                exceptionFormat = org.gradle.api.tasks.testing.logging.TestExceptionFormat.FULL
            }
        }
    }

    lint {
        abortOnError = true
        checkReleaseBuilds = true
        warningsAsErrors = false
    }

    packaging {
        resources {
            excludes += setOf(
                "/META-INF/{AL2.0,LGPL2.1}",
                "META-INF/DEPENDENCIES",
                "META-INF/LICENSE*",
                "META-INF/NOTICE*"
            )
        }
    }
}

base {
    archivesName.set("XachAndGo")
}

dependencies {
    implementation("androidx.core:core-ktx:1.15.0")
    implementation("androidx.activity:activity-compose:1.9.3")
    implementation("androidx.lifecycle:lifecycle-viewmodel-compose:2.8.7")
    implementation("org.jetbrains.kotlinx:kotlinx-coroutines-android:1.9.0")

    implementation(platform("androidx.compose:compose-bom:2024.11.00"))
    implementation("androidx.compose.ui:ui")
    implementation("androidx.compose.ui:ui-tooling-preview")
    implementation("androidx.compose.material3:material3")

    // Standalone Wireless ADB (No Shizuku required)
    implementation("com.github.MuntashirAkon:libadb-android:3.1.1")
    implementation("org.conscrypt:conscrypt-android:2.5.3")

    // JVM & Robolectric Testing
    testImplementation("junit:junit:4.13.2")
    testImplementation("org.jetbrains.kotlinx:kotlinx-coroutines-test:1.9.0")
    testImplementation("org.robolectric:robolectric:4.14.1")
    testImplementation("org.conscrypt:conscrypt-openjdk-uber:2.5.2")
    testImplementation("androidx.test:core-ktx:1.6.1")
    testImplementation("androidx.test.ext:junit-ktx:1.2.1")
    testImplementation(platform("androidx.compose:compose-bom:2024.11.00"))
    testImplementation("androidx.compose.ui:ui-test-junit4")

    debugImplementation("androidx.compose.ui:ui-tooling")
    debugImplementation("androidx.compose.ui:ui-test-manifest")

    // Android Instrumented Testing (Device / Emulator)
    androidTestImplementation(platform("androidx.compose:compose-bom:2024.11.00"))
    androidTestImplementation("androidx.test.ext:junit-ktx:1.2.1")
    androidTestImplementation("androidx.test:runner:1.6.2")
    androidTestImplementation("androidx.test:rules:1.6.1")
    androidTestImplementation("androidx.compose.ui:ui-test-junit4")
}

configurations.matching { it.name.contains("UnitTest", ignoreCase = true) }.configureEach {
    exclude(group = "org.conscrypt", module = "conscrypt-android")
}

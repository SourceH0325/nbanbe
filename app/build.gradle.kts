import groovy.json.JsonSlurper
import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
}

@Suppress("UNCHECKED_CAST")
val versionInfo: Map<String, Any> = run {
    val file = rootProject.file("version-info.json")
    if (file.exists()) {
        JsonSlurper().parse(file) as Map<String, Any>
    } else {
        emptyMap()
    }
}

val appVersionCode: Int = (versionInfo["versionCode"] as? Number)?.toInt() ?: 1
val appVersionName: String = (versionInfo["versionName"] as? String)?.ifBlank { "1.0.0" } ?: "1.0.0"
val appDebugVersion: String = (versionInfo["debugVersion"] as? String)?.ifBlank { "$appVersionName-debug" } ?: "$appVersionName-debug"
val appReleaseVersion: String = (versionInfo["releaseVersion"] as? String)?.ifBlank { appVersionName } ?: appVersionName
val appGithubUrl: String = (versionInfo["githubUrl"] as? String)?.ifBlank { "https://github.com/SourceH0325/nbanbe" } ?: "https://github.com/SourceH0325/nbanbe"
val appGithubRepo: String = (versionInfo["githubRepo"] as? String)?.ifBlank { "SourceH0325/nbanbe" } ?: "SourceH0325/nbanbe"

fun escapeBuildConfig(value: String): String =
    value.replace("\\", "\\\\").replace("\"", "\\\"")

val keystorePropertiesFile = rootProject.file("keystore.properties")
val keystoreProperties = Properties().apply {
    if (keystorePropertiesFile.exists()) {
        keystorePropertiesFile.inputStream().use { load(it) }
    }
}
val releaseKeystoreFile = keystoreProperties.getProperty("storeFile")?.let { rootProject.file(it) }
val hasReleaseSigning = releaseKeystoreFile?.exists() == true &&
    !keystoreProperties.getProperty("storePassword").isNullOrBlank() &&
    !keystoreProperties.getProperty("keyAlias").isNullOrBlank() &&
    !keystoreProperties.getProperty("keyPassword").isNullOrBlank()

val requestedAbis: List<String> = (project.findProperty("abiFilter") as? String)
    ?.split(",")
    ?.map { it.trim() }
    ?.filter { it.isNotEmpty() }
    .orEmpty()

android {
    namespace = "com.example.nbanbe"
    compileSdk = 35

    defaultConfig {
        applicationId = "io.github.sourceh0325.nbanbe"
        minSdk = 29
        targetSdk = 35
        versionCode = appVersionCode
        versionName = appVersionName

        if (requestedAbis.isNotEmpty()) {
            ndk {
                abiFilters += requestedAbis
            }
        }

        buildConfigField("String", "DEBUG_VERSION", "\"${escapeBuildConfig(appDebugVersion)}\"")
        buildConfigField("String", "RELEASE_VERSION", "\"${escapeBuildConfig(appReleaseVersion)}\"")
        buildConfigField("String", "GITHUB_URL", "\"${escapeBuildConfig(appGithubUrl)}\"")
        buildConfigField("String", "GITHUB_REPO", "\"${escapeBuildConfig(appGithubRepo)}\"")

        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }

    signingConfigs {
        if (hasReleaseSigning) {
            create("release") {
                storeFile = releaseKeystoreFile
                storePassword = keystoreProperties.getProperty("storePassword")
                keyAlias = keystoreProperties.getProperty("keyAlias")
                keyPassword = keystoreProperties.getProperty("keyPassword")
            }
        }
    }

    buildTypes {
        debug {
            buildConfigField("String", "BUILD_CHANNEL", "\"Debug\"")
            buildConfigField("String", "ACTIVE_VERSION", "\"${escapeBuildConfig(appDebugVersion)}\"")
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = true
            signingConfig = signingConfigs.findByName("release") ?: signingConfigs.getByName("debug")
            buildConfigField("String", "BUILD_CHANNEL", "\"Release\"")
            buildConfigField("String", "ACTIVE_VERSION", "\"${escapeBuildConfig(appReleaseVersion)}\"")
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro"
            )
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

    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.ui)
    implementation(libs.androidx.ui.graphics)
    implementation(libs.androidx.ui.tooling.preview)
    implementation(libs.androidx.material3)
    implementation(libs.androidx.material.icons.extended)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.androidx.media)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.okhttp)
    implementation(libs.mozilla.geckoview)

    debugImplementation(libs.androidx.ui.tooling)
}

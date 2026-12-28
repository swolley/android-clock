import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.compose)
    alias(libs.plugins.ksp)
}

// The first version in CHANGELOG.md is the version of the app: the number and its notes cannot drift apart.
val appVersion: List<Int> = providers.fileContents(rootProject.layout.projectDirectory.file("CHANGELOG.md")).asText.get()
    .let { Regex("""^## (\d+)\.(\d+)\.(\d+)\s*$""", RegexOption.MULTILINE).find(it) }
    .let { requireNotNull(it) { "CHANGELOG.md has no '## x.y.z' heading" } }
    .groupValues.drop(1).map(String::toInt)
    .also { (_, minor, patch) -> require(minor < 100 && patch < 100) { "Minor and patch must be below 100" } }

android {
    namespace = "it.sveglialuoghi"
    compileSdk = 36

    defaultConfig {
        applicationId = "it.sveglialuoghi"
        minSdk = 26
        targetSdk = 36
        versionCode = appVersion.let { (major, minor, patch) -> major * 10_000 + minor * 100 + patch }
        versionName = appVersion.joinToString(".")
    }

    val keystoreProps = Properties().apply {
        val f = rootProject.file("keystore.properties")
        if (f.exists()) f.inputStream().use { load(it) }
    }

    signingConfigs {
        if (keystoreProps.isNotEmpty()) {
            create("release") {
                fun req(k: String) = requireNotNull(keystoreProps.getProperty(k)) {
                    "keystore.properties is missing the key '$k'"
                }
                storeFile = rootProject.file(req("storeFile"))
                storePassword = req("storePassword")
                keyAlias = req("keyAlias")
                keyPassword = req("keyPassword")
            }
        }
    }

    buildTypes {
        release {
            isMinifyEnabled = false
            if (keystoreProps.isNotEmpty()) signingConfig = signingConfigs.getByName("release")
        }
    }

    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_17
        targetCompatibility = JavaVersion.VERSION_17
    }

    buildFeatures {
        compose = true
        buildConfig = true
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }
}

kotlin {
    compilerOptions {
        jvmTarget.set(org.jetbrains.kotlin.gradle.dsl.JvmTarget.JVM_17)
    }
}

ksp {
    arg("room.schemaLocation", "$projectDir/schemas")
}

dependencies {
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material.icons.core)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.play.services.location)
    implementation(libs.kotlinx.coroutines.play.services)
    implementation(libs.androidx.work.runtime.ktx)
    implementation(libs.osmdroid.android)

    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.junit)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(libs.androidx.work.testing)
}

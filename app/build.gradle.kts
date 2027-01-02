import java.util.Properties

plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.kotlin.android)
    alias(libs.plugins.kotlin.kapt)
    alias(libs.plugins.hilt)
    alias(libs.plugins.ktlint)
    alias(libs.plugins.detekt)
}

val localProperties = Properties()
val localPropertiesFile = rootProject.file("local.properties")
if (localPropertiesFile.exists()) {
    localPropertiesFile.inputStream().use { localProperties.load(it) }
}

val djiAppKey =
    System.getenv("DJI_APP_KEY")
        ?.takeIf { it.isNotBlank() }
        ?: localProperties.getProperty("DJI_APP_KEY").orEmpty().trim()

if (djiAppKey.isBlank()) {
    throw GradleException(
        "DJI_APP_KEY lipsește. Copiază local.properties.example în local.properties " +
            "sau setează variabila de mediu DJI_APP_KEY.",
    )
}

android {
    namespace = "ro.agridrone.droneapp"
    compileSdk = 34

    defaultConfig {
        applicationId = "ro.agridrone.droneapp"
        minSdk = 23
        targetSdk = 34
        versionCode = 25
        versionName = "0.8.0"

        multiDexEnabled = true
        manifestPlaceholders["DJI_APP_KEY"] = djiAppKey

        ndk {
            abiFilters += listOf("armeabi-v7a", "arm64-v8a")
        }
    }

    buildTypes {
        debug {
            isMinifyEnabled = false
        }
        release {
            isMinifyEnabled = true
            isShrinkResources = false
            proguardFiles(
                getDefaultProguardFile("proguard-android-optimize.txt"),
                "proguard-rules.pro",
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

    composeOptions {
        kotlinCompilerExtensionVersion = libs.versions.composeCompiler.get()
    }

    testOptions {
        unitTests.isIncludeAndroidResources = true
    }

    packaging {
        resources {
            excludes +=
                setOf(
                    "META-INF/rxjava.properties",
                    "assets/location_map_gps_locked.png",
                    "assets/location_map_gps_3d.png",
                )
        }
        jniLibs {
            useLegacyPackaging = true
            keepDebugSymbols +=
                setOf(
                    "**/libdjivideo.so",
                    "**/libSDKRelativeJNI.so",
                    "**/libFlyForbid.so",
                    "**/libduml_vision_bokeh.so",
                    "**/libyuv2.so",
                    "**/libGroudStation.so",
                    "**/libFRCorkscrew.so",
                    "**/libUpgradeVerify.so",
                    "**/libFR.so",
                    "**/libDJIFlySafeCore.so",
                    "**/libdjifs_jni.so",
                    "**/libsfjni.so",
                    "**/libDJICommonJNI.so",
                    "**/libDJICSDKCommon.so",
                    "**/libDJIUpgradeCore.so",
                    "**/libDJIUpgradeJNI.so",
                    "**/libDJIWaypointV2Core.so",
                    "**/libAMapSDK_MAP_v6_9_2.so",
                    "**/libDJIMOP.so",
                    "**/libDJISDKLOGJNI.so",
                )
        }
    }
}

dependencies {
    implementation(project(":core:model"))
    implementation(project(":core:mission"))
    implementation(project(":core:data"))
    implementation(project(":drone:api"))
    implementation(project(":drone:dji"))
    debugImplementation(project(":drone:sim"))

    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.lifecycle.runtime.ktx)
    implementation(libs.androidx.lifecycle.viewmodel.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(platform(libs.androidx.compose.bom))
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.navigation.compose)
    implementation(libs.androidx.hilt.navigation.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.security.crypto)
    implementation(libs.kotlinx.coroutines.android)
    implementation(libs.maplibre.android)
    // Resursele AAR-ului DJI referă atribute din AppCompat și ConstraintLayout.
    implementation(libs.androidx.appcompat)
    implementation(libs.androidx.constraintlayout)

    implementation(libs.hilt.android)
    kapt(libs.hilt.compiler)

    testImplementation(libs.junit4)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
}

val robolectricSdk by configurations.creating

dependencies {
    robolectricSdk("org.robolectric:android-all-instrumented:14-robolectric-10818077-i6")
}

val copyRobolectricSdk by tasks.registering(Copy::class) {
    from(robolectricSdk)
    into(layout.buildDirectory.dir("robolectric-sdk"))
}

tasks.withType<Test>().configureEach {
    dependsOn(copyRobolectricSdk)
    systemProperty("robolectric.offline", "true")
    systemProperty(
        "robolectric.dependency.dir",
        layout.buildDirectory.dir("robolectric-sdk").get().asFile.absolutePath,
    )
}

detekt {
    buildUponDefaultConfig = true
    config.setFrom(rootProject.files("config/detekt/detekt.yml"))
}

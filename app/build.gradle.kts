plugins {
    alias(libs.plugins.android.application)
    alias(libs.plugins.compose.compiler)
    alias(libs.plugins.kotlin.serialization)
    alias(libs.plugins.ksp)
    alias(libs.plugins.roborazzi)
}

android {
    sourceSets["test"].kotlin.srcDir("../core/ui/src/shotSupport/kotlin")
    namespace = "it.micheledg.materialious"
    compileSdk = 36
    defaultConfig {
        applicationId = "it.micheledg.materialious"
        minSdk = 31
        targetSdk = 36
        // The release workflow derives both from the tag android-vX.Y.Z (code = major * 10000 + minor * 100 + patch);
        // a local build keeps the placeholders, which the in-app update check never offers an update over.
        versionCode = providers.environmentVariable("MATERIALIOUS_VERSION_CODE").map(String::toInt).getOrElse(1)
        versionName = providers.environmentVariable("MATERIALIOUS_VERSION_NAME").getOrElse("0.0.0")
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
    }
    buildTypes {
        debug {
            // A separate app next to a future release build.
            applicationIdSuffix = providers.gradleProperty("idSuffix").getOrElse(".debug")
            buildConfigField("boolean", "PROBES", "true")
        }
        release {
            // Left unsigned on purpose: bin/sign-release.sh signs the output with the release key,
            // the way fork-android.yml does, so no key or password is ever read by Gradle.
            isMinifyEnabled = true
            isShrinkResources = true
            proguardFiles(getDefaultProguardFile("proguard-android-optimize.txt"), "proguard-rules.pro")
            buildConfigField("boolean", "PROBES", "false")
        }
        // The release build (same R8 rules) signed with the debug key and a separate id, so it installs next to
        // both the debug and the owner's release app; bin/r8-smoke.sh runs it on an emulator.
        create("releaseLocal") {
            initWith(getByName("release"))
            signingConfig = signingConfigs.getByName("debug")
            applicationIdSuffix = ".local"
            matchingFallbacks += "release"
            buildConfigField("boolean", "PROBES", "true")
        }
    }
    // English is the default, Italian sits in values-it/.
    androidResources {
        generateLocaleConfig = true
    }
    ksp { arg("room.schemaLocation", "$projectDir/schemas") }
    compileOptions {
        sourceCompatibility = JavaVersion.VERSION_21
        targetCompatibility = JavaVersion.VERSION_21
    }
    buildFeatures {
        compose = true
        buildConfig = true
    }
    testOptions {
        unitTests {
            isIncludeAndroidResources = true
            // A log line from a background coroutine (RemoteController.refresh) must not become an uncaught exception that the
            // next runTest reports as UncaughtExceptionsBeforeTest.
            isReturnDefaultValues = true
            all {
                it.jvmArgs(
                    "--add-opens=java.base/java.lang=ALL-UNNAMED",
                    "--add-opens=java.base/java.io=ALL-UNNAMED",
                    "--add-opens=java.base/jdk.internal.access=ALL-UNNAMED",
                )
            }
        }
    }
    packaging {
        resources {
            excludes += "/META-INF/{AL2.0,LGPL2.1}"
        }
    }
}

// `./gradlew :app:recordRoborazziDebug` writes the design shots into design/shots/.
roborazzi {
    outputDir.set(rootProject.file("design/shots"))
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":core:network"))
    implementation(project(":feature:player"))
    implementation(project(":core:data"))
    implementation(project(":core:feed"))
    implementation(project(":core:ui"))
    implementation(project(":feature:search"))
    implementation(project(":feature:channel"))
    implementation(project(":feature:playlists"))
    implementation(project(":feature:history"))
    implementation(project(":feature:watch"))
    implementation(project(":feature:settings"))

    val composeBom = platform(libs.androidx.compose.bom)
    implementation(composeBom)
    implementation(libs.androidx.core.ktx)
    implementation(libs.androidx.activity.compose)
    implementation(libs.androidx.lifecycle.runtime.compose)
    implementation(libs.androidx.lifecycle.viewmodel.compose)
    implementation(libs.androidx.compose.ui)
    implementation(libs.androidx.compose.material3)
    implementation(libs.androidx.compose.material3.adaptive.navigation.suite)
    implementation(libs.androidx.compose.material.icons.extended)
    implementation(libs.androidx.navigation3.runtime)
    implementation(libs.androidx.navigation3.ui)
    implementation(libs.androidx.lifecycle.viewmodel.navigation3)
    // Casting to a Chromecast: the Cast framework (Play services) with Media3's CastPlayer.
    implementation(libs.androidx.media3.cast)
    implementation(libs.androidx.media3.session)
    implementation(libs.androidx.mediarouter)
    // The Cast framework drags in an old Fragment that lint rejects for the activity-result APIs.
    implementation(libs.androidx.fragment)
    implementation(libs.androidx.room.runtime)
    implementation(libs.androidx.room.ktx)
    ksp(libs.androidx.room.compiler)
    implementation(libs.androidx.datastore.preferences)
    implementation(libs.coil.compose)
    implementation(libs.coil.network.okhttp)
    debugImplementation(libs.androidx.compose.ui.test.manifest)
    implementation(libs.kotlinx.serialization.json)
    implementation(libs.kotlinx.coroutines.core)
    // Native libsodium for the login hash: 1 GiB of Argon2id memory lives outside the Java heap.
    implementation(libs.lazysodium.android) {
        artifact { type = "aar" }
        exclude(group = "net.java.dev.jna")
    }
    implementation(libs.jna) { artifact { type = "aar" } }

    testImplementation(libs.junit)
    testImplementation(testFixtures(project(":core:data")))
    testImplementation(libs.okhttp.mockwebserver)
    testImplementation(libs.robolectric)
    testImplementation(libs.androidx.test.core)
    testImplementation(libs.androidx.media3.test.utils)
    testImplementation(libs.kotlinx.coroutines.test)
    testImplementation(platform(libs.androidx.compose.bom))
    testImplementation(libs.androidx.compose.ui.test.junit4)
    testImplementation(libs.androidx.test.ext.junit)
    testImplementation(libs.coil.test)
    testImplementation(libs.roborazzi)
    testImplementation(libs.roborazzi.compose)
    testImplementation(libs.roborazzi.junit.rule)
}

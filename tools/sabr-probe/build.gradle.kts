plugins {
    alias(libs.plugins.kotlin.jvm)
    alias(libs.plugins.kotlin.serialization)
    application
}

kotlin { jvmToolchain(21) }

dependencies {
    implementation(project(":core:network"))
    implementation(project(":core:feed"))
    implementation(project(":playback:sabr"))
    implementation(libs.kotlinx.serialization.json)
    testImplementation(libs.junit)
}

application {
    mainClass.set("it.micheledg.materialious.probe.MainKt")
    // The login hash is Argon2id with a 1 GiB memory cost.
    applicationDefaultJvmArgs = listOf("-Xmx2500m")
}

tasks.test { useJUnit() }

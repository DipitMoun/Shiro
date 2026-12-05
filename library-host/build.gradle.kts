// Desktop only, temporary: the desktop anime library API, on the shared data module (same
// schema, migrations and adapters as Android). Goes away when the Android library screen is
// shared. Android never depends on this module.
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    `java-library`
}

kotlin {
    jvmToolchain(17)
}

dependencies {
    api(projects.extensionHost)
    api(projects.data)
    api("app.cash.sqldelight:coroutines-extensions-jvm:2.0.2")

    testImplementation(libs.bundles.test)
    testImplementation(kotlinx.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
}

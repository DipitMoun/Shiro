// Desktop only: the anime library, stored in the same SQLite schema as the Android app
// (data/src/main/sqldelightanime), through the JDBC driver. Android never depends on this module.
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
    alias(libs.plugins.sqldelight)
    `java-library`
}

kotlin {
    jvmToolchain(17)
}

sqldelight {
    databases {
        create("AnimeDatabase") {
            packageName.set("tachiyomi.mi.data")
            dialect(libs.sqldelight.dialects.sql)
            srcDirs.from(project.file("../data/src/main/sqldelightanime"))
        }
    }
}

// The column adapters the Android app registers, taken as is.
val dataAdaptersJvm by tasks.registering(Sync::class) {
    from("../data/src/main/java") {
        include("tachiyomi/data/DatabaseAdapter.kt")
    }
    into(layout.buildDirectory.dir("generated/data-adapters-jvm"))
}

sourceSets.main {
    kotlin.srcDir(dataAdaptersJvm)
}

dependencies {
    api(projects.extensionHost)
    implementation("app.cash.sqldelight:sqlite-driver:2.0.2")
    // sqlite-jdbc asks for slf4j 1.7; the 2.x API is binary compatible for its logging calls.
    implementation("org.slf4j:slf4j-api:2.0.5")
    api("app.cash.sqldelight:coroutines-extensions-jvm:2.0.2")

    testImplementation(libs.bundles.test)
    testImplementation(kotlinx.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
}

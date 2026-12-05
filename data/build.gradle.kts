import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id("mihon.library")
    kotlin("multiplatform")
    kotlin("plugin.serialization")
    alias(libs.plugins.sqldelight)
}

kotlin {
    androidTarget()
    // Desktop app: same database schema and repositories, JDBC SQLite driver.
    jvm()

    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain {
            dependencies {
                implementation(projects.sourceApi)
                implementation(projects.domain)
                implementation(projects.core.common)

                implementation(kotlinx.serialization.json)
                implementation(kotlinx.serialization.json.okio)

                api(libs.sqldelight.coroutines)
                // PagingSource in the database handlers. Android already ships it.
                api(androidx.paging.common)
            }
        }
        androidMain {
            dependencies {
                implementation(kotlinx.serialization.protobuf)

                api(libs.bundles.sqldelight)
            }
        }
        jvmMain {
            dependencies {
                api("app.cash.sqldelight:sqlite-driver:${libs.versions.sqldelight.get()}")
                // sqlite-jdbc asks for slf4j 1.7; the 2.x API is binary compatible for its logging calls.
                implementation("org.slf4j:slf4j-api:2.0.5")
            }
        }
        androidUnitTest {
            dependencies {
                implementation(libs.bundles.test)
            }
        }
        jvmTest {
            dependencies {
                implementation(libs.bundles.test)
            }
        }
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
        optIn.add("kotlinx.serialization.ExperimentalSerializationApi")
    }
}

android {
    namespace = "tachiyomi.data"

    defaultConfig {
        consumerProguardFiles("consumer-rules.pro")
    }
}

sqldelight {
    databases {
        create("Database") {
            packageName.set("tachiyomi.data")
            dialect(libs.sqldelight.dialects.sql)
            schemaOutputDirectory.set(project.file("./src/commonMain/sqldelight"))
            srcDirs.from(project.file("./src/commonMain/sqldelight"))
        }
        create("AnimeDatabase") {
            packageName.set("tachiyomi.mi.data")
            dialect(libs.sqldelight.dialects.sql)
            schemaOutputDirectory.set(project.file("./src/commonMain/sqldelightanime"))
            srcDirs.from(project.file("./src/commonMain/sqldelightanime"))
        }
    }
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
}

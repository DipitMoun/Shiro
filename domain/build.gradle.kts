import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id("mihon.library")
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

kotlin {
    androidTarget()
    // Desktop app. Extensions management, storage and source paging stay in androidMain
    // until the Explore screens are shared.
    jvm()

    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain {
            dependencies {
                implementation(projects.sourceApi)
                implementation(projects.core.common)

                implementation(project.dependencies.platform(kotlinx.coroutines.bom))
                implementation(kotlinx.coroutines.core)
                implementation(kotlinx.serialization.json)
            }
        }
        androidMain {
            dependencies {
                implementation(kotlinx.bundles.coroutines)
                implementation(kotlinx.bundles.serialization)

                implementation(libs.unifile)

                api(libs.sqldelight.android.paging)

                compileOnly(libs.compose.stablemarker)
            }
        }
        jvmMain {
            dependencies {
                // @Immutable on the models; same runtime the desktop app ships.
                compileOnly("org.jetbrains.compose.runtime:runtime-desktop:1.12.2")
            }
        }
        jvmTest {
            dependencies {
                implementation(libs.bundles.test)
                implementation(kotlinx.coroutines.test)
            }
        }
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    compilerOptions {
        freeCompilerArgs.addAll(
            "-Xexpect-actual-classes",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
        )
    }
}

android {
    namespace = "tachiyomi.domain"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
}

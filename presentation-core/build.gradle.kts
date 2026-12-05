import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id("mihon.library")
    id("mihon.library.compose")
    kotlin("multiplatform")
}

// Compose comes per platform so Android keeps exactly the androidx artifacts of its BOM (the
// APK must not change); desktop uses Compose Multiplatform, as the desktop app does. The shared
// code is compiled against each platform's Compose.
val cmp = libs.versions.jetbrains.compose.get()
// Same Material 3 as the desktop app gets from the Compose plugin (compose.material3).
val cmpMaterial3 = "1.10.0-alpha05"

kotlin {
    androidTarget()
    jvm()

    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain {
            dependencies {
                api(projects.core.common)
                api(projects.i18n)

                implementation(kotlinx.immutables)
            }
        }
        androidMain {
            dependencies {
                implementation(project.dependencies.platform(composeLibs.bom))
                implementation(composeLibs.activity)
                implementation(composeLibs.foundation)
                implementation(composeLibs.material3.core)
                implementation(composeLibs.material.icons)
                implementation(composeLibs.animation)
                implementation(composeLibs.animation.graphics)
                implementation(composeLibs.ui.tooling.preview)
                implementation(composeLibs.ui.util)

                implementation(androidx.paging.runtime)
                implementation(androidx.paging.compose)
            }
        }
        jvmMain {
            dependencies {
                implementation("org.jetbrains.compose.foundation:foundation:$cmp")
                implementation("org.jetbrains.compose.material3:material3:$cmpMaterial3")
                implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
                implementation("org.jetbrains.compose.animation:animation:$cmp")
                implementation("org.jetbrains.compose.ui:ui-tooling-preview:$cmp")
                implementation("org.jetbrains.compose.ui:ui-util:$cmp")
                // Lifted to the Compose version, as in the desktop app (Material 3 asks for 1.9.3).
                implementation("org.jetbrains.compose.material:material-ripple:$cmp")
            }
        }
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    compilerOptions {
        freeCompilerArgs.addAll(
            "-Xexpect-actual-classes",
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
            "-opt-in=androidx.compose.animation.graphics.ExperimentalAnimationGraphicsApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=kotlinx.coroutines.FlowPreview",
        )
    }
}

android {
    namespace = "tachiyomi.presentation.core"

    defaultConfig {
        testInstrumentationRunner = "androidx.test.runner.AndroidJUnitRunner"
        consumerProguardFiles("consumer-rules.pro")
    }
}

dependencies {
    "debugImplementation"(composeLibs.ui.tooling)
}

kotlin.sourceSets.named("jvmTest") {
    dependencies {
        implementation(libs.bundles.test)
    }
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
}

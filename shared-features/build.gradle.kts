import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id("mihon.library")
    id("mihon.library.compose")
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

// Screens shared by the Android app and the desktop app. Compose comes per platform, as in
// presentation-core: Android keeps the androidx artifacts of its BOM, desktop uses Compose
// Multiplatform.
val cmp = libs.versions.jetbrains.compose.get()
val cmpMaterial3 = "1.10.0-alpha05"

kotlin {
    androidTarget()
    jvm()

    applyDefaultHierarchyTemplate()

    sourceSets {
        commonMain {
            dependencies {
                api(projects.presentationCore)
                api(projects.domain)
                api(projects.sourceApi)
                api(projects.core.common)
                api(projects.i18n)
                api(projects.i18nAniyomi)

                implementation(kotlinx.immutables)
                implementation(kotlinx.serialization.json)
                api(projects.platformApi)
            }
        }
        androidMain {
            dependencies {
                // Social logic, compiled against the Matrix bindings Android ships.
                api(projects.socialCore)
                implementation(project.dependencies.platform(composeLibs.bom))
                implementation(composeLibs.foundation)
                implementation(composeLibs.material3.core)
                implementation(composeLibs.material.icons)
                implementation(composeLibs.animation)
                implementation(composeLibs.animation.graphics)
                // Swipe actions of the episode rows (already in the app).
                implementation(libs.swipe)
                implementation(composeLibs.ui.tooling.preview)
                implementation(composeLibs.ui.util)

                implementation(composeLibs.activity)
                // Monet theme colors (already in the app, the APK does not change).
                implementation(libs.material)
                api(libs.voyager.screenmodel)
                implementation(aniyomilibs.ffmpeg.kit)

                implementation(project.dependencies.platform(libs.coil.bom))
                implementation(libs.coil.compose)
                // Source listings (already in the app).
                implementation(androidx.paging.compose)
            }
        }
        jvmMain {
            dependencies {
                // Social logic, compiled against the desktop Matrix bindings.
                api(projects.socialCoreJvm)
                implementation("org.jetbrains.compose.foundation:foundation:$cmp")
                implementation("org.jetbrains.compose.material3:material3:$cmpMaterial3")
                implementation("org.jetbrains.compose.material:material-icons-extended:1.7.3")
                implementation("org.jetbrains.compose.animation:animation:$cmp")
                implementation("org.jetbrains.compose.ui:ui-tooling-preview:$cmp")
                implementation("org.jetbrains.compose.ui:ui-util:$cmp")
                implementation("org.jetbrains.compose.material:material-ripple:$cmp")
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
        freeCompilerArgs.addAll(
            "-Xexpect-actual-classes",
            "-opt-in=androidx.compose.animation.ExperimentalAnimationApi",
            "-opt-in=androidx.compose.foundation.ExperimentalFoundationApi",
            "-opt-in=androidx.compose.foundation.layout.ExperimentalLayoutApi",
            "-opt-in=androidx.compose.material3.ExperimentalMaterial3Api",
            "-opt-in=androidx.compose.ui.ExperimentalComposeUiApi",
            "-opt-in=kotlinx.coroutines.FlowPreview",
            "-opt-in=kotlinx.coroutines.ExperimentalCoroutinesApi",
            "-opt-in=kotlinx.serialization.ExperimentalSerializationApi",
        )
    }
}

android {
    namespace = "eu.kanade.shared"
}

dependencies {
    "debugImplementation"(composeLibs.ui.tooling)
}

tasks.named<Test>("jvmTest") {
    useJUnitPlatform()
}

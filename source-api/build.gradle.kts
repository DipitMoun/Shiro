import org.jetbrains.kotlin.gradle.ExperimentalKotlinGradlePluginApi

plugins {
    id("mihon.library")
    kotlin("multiplatform")
    kotlin("plugin.serialization")
}

kotlin {
    androidTarget()
    // Desktop app: extensions run on the JVM through extension-host.
    jvm()
    sourceSets {
        val commonMain by getting {
            dependencies {
                api(kotlinx.serialization.json)
                api(libs.injekt)
                api(libs.rxjava)
                api(libs.jsoup)
                api(aniyomilibs.nanohttpd)
                implementation(projects.core.common)
            }
        }
        val androidMain by getting {
            dependencies {
                api(libs.preferencektx)

                implementation(project.dependencies.platform(composeLibs.bom))
                implementation(composeLibs.runtime)

                // Workaround for https://youtrack.jetbrains.com/issue/KT-57605
                implementation(kotlinx.coroutines.android)
                implementation(project.dependencies.platform(kotlinx.coroutines.bom))
            }
        }
        val jvmMain by getting {
            dependencies {
                // androidx.preference.PreferenceScreen and the other Android classes, for the JVM.
                implementation(projects.androidCompat)
                // @Stable on the models; same runtime the desktop app ships.
                implementation("org.jetbrains.compose.runtime:runtime-desktop:1.12.2")
            }
        }
    }

    @OptIn(ExperimentalKotlinGradlePluginApi::class)
    compilerOptions {
        freeCompilerArgs.add("-Xexpect-actual-classes")
    }
}

android {
    namespace = "eu.kanade.tachiyomi.source"

    defaultConfig {
        consumerProguardFile("consumer-proguard.pro")
    }
}

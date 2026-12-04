import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    alias(libs.plugins.jetbrains.compose)
}

val shiroVersionName = providers.gradleProperty("shiro.versionName").get()
val shiroVersionCode = providers.gradleProperty("shiro.versionCode").get().toInt()

kotlin {
    jvmToolchain(17)
}

val buildInfoDir = layout.buildDirectory.dir("generated/buildinfo")

val generateBuildInfo by tasks.registering {
    val versionName = shiroVersionName
    val versionCode = shiroVersionCode
    inputs.property("versionName", versionName)
    inputs.property("versionCode", versionCode)
    outputs.dir(buildInfoDir)
    doLast {
        val file = buildInfoDir.get().file("shiro/desktop/BuildInfo.kt").asFile
        file.parentFile.mkdirs()
        file.writeText(
            """
            |package shiro.desktop
            |
            |object BuildInfo {
            |    const val VERSION_NAME: String = "$versionName"
            |    const val VERSION_CODE: Int = $versionCode
            |    const val DESKTOP_MANIFEST_URL: String = "https://github.com/DipitMoun/Shiro/releases/latest/download/desktop.json"
            |    const val RELEASES_PAGE_URL: String = "https://github.com/DipitMoun/Shiro/releases/latest"
            |}
            |
            """.trimMargin(),
        )
    }
}

sourceSets.main {
    kotlin.srcDir(generateBuildInfo)
}

dependencies {
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(libs.kotlinx.coroutines.swing)
    implementation(kotlinx.serialization.json)
    implementation(libs.okhttp.core)

    testImplementation(libs.bundles.test)
    testImplementation(kotlinx.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
}

compose.desktop {
    application {
        mainClass = "shiro.desktop.MainKt"
    }
}

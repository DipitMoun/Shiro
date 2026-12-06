import java.util.zip.ZipEntry
import java.util.zip.ZipFile
import java.util.zip.ZipOutputStream
import org.jetbrains.compose.desktop.application.dsl.TargetFormat

plugins {
    kotlin("jvm")
    kotlin("plugin.compose")
    kotlin("plugin.serialization")
    alias(libs.plugins.jetbrains.compose)
}

val shiroVersionName = providers.gradleProperty("shiro.versionName").get()
val shiroVersionCode = providers.gradleProperty("shiro.versionCode").get().toInt()

// libmpv runtime of the machine building the app (the CI builds each OS on its own runner).
val mpvRuntime: String = run {
    val os = System.getProperty("os.name").lowercase()
    val arm = System.getProperty("os.arch").lowercase().let { it == "aarch64" || it == "arm64" }
    when {
        os.contains("win") -> "windows-x64"
        os.contains("mac") -> if (arm) "macos-arm64" else "macos-x64"
        else -> "linux-x64"
    }
}

kotlin {
    jvmToolchain(17)
    compilerOptions {
        optIn.addAll(
            "kotlinx.coroutines.ExperimentalCoroutinesApi",
            "kotlinx.coroutines.FlowPreview",
            "kotlinx.serialization.ExperimentalSerializationApi",
        )
    }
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

// The shared social code is compiled here against the desktop Matrix bindings, not taken
// as the social-core jar: that jar is built against sdk-android, whose compiled interfaces
// differ from the JVM bindings (default methods, mangled internal names).
sourceSets.main {
    kotlin.srcDir(generateBuildInfo)
    kotlin.srcDir("../social-core/src/main/kotlin")
}

// The shared screens use material-icons-extended: about 35 MB for the few dozen icons drawn.
// The app ships only the icon classes its own code and the shared modules reference.
val iconsExtendedModule = "material-icons-extended-desktop"
val iconsExtended by configurations.creating {
    isCanBeConsumed = false
    isTransitive = false
}
// The project jars that may draw icons, resolved like the runtime classpath (without the icons).
val iconUsers by configurations.creating {
    isCanBeConsumed = false
    extendsFrom(configurations.implementation.get())
    exclude(group = "org.jetbrains.compose.material", module = iconsExtendedModule)
    attributes {
        val runtime = configurations.runtimeClasspath.get().attributes
        runtime.keySet().forEach { key ->
            @Suppress("UNCHECKED_CAST")
            attribute(key as Attribute<Any>, runtime.getAttribute(key)!!)
        }
    }
}
configurations.runtimeClasspath {
    exclude(group = "org.jetbrains.compose.material", module = iconsExtendedModule)
}

val slimIcons by tasks.registering {
    val root = rootDir.absolutePath
    val users = iconUsers.filter { it.absolutePath.startsWith(root) }
    val ownClasses = sourceSets.main.get().output.classesDirs
    val full = iconsExtended
    val core = iconUsers.filter { "material-icons-core" in it.name }
    inputs.files(core)
    val out = layout.buildDirectory.file("slim-icons/material-icons-extended-used.jar")
    inputs.files(users, ownClasses, full)
    outputs.file(out)
    doLast {
        val iconClass = Regex("androidx/compose/material/icons/[a-z/]+/[A-Za-z0-9_]+Kt")
        val used = mutableSetOf<String>()
        fun scan(bytes: ByteArray) {
            iconClass.findAll(String(bytes, Charsets.ISO_8859_1)).forEach { used += it.value }
        }
        (users.files + ownClasses.files).forEach { file ->
            when {
                file.isDirectory -> file.walk().filter { it.extension == "class" }.forEach { scan(it.readBytes()) }
                file.extension == "jar" -> ZipFile(file).use { zip ->
                    zip.entries().asSequence().filter { it.name.endsWith(".class") }
                        .forEach { scan(zip.getInputStream(it).readBytes()) }
                }
            }
        }
        val target = out.get().asFile
        target.parentFile.mkdirs()
        var kept = 0
        ZipOutputStream(target.outputStream()).use { slim ->
            ZipFile(full.singleFile).use { zip ->
                zip.entries().asSequence()
                    .filter { it.name.endsWith(".class") && it.name.removeSuffix(".class").substringBefore('$') in used }
                    .forEach { entry ->
                        slim.putNextEntry(ZipEntry(entry.name))
                        zip.getInputStream(entry).copyTo(slim)
                        slim.closeEntry()
                        kept++
                    }
            }
        }
        // Every referenced icon must be in the core set or in the slim jar, or the app crashes on that screen.
        fun classNames(jar: File) = ZipFile(jar).use { zip ->
            zip.entries().asSequence().map { it.name }.filter { it.endsWith(".class") }.map { it.removeSuffix(".class") }.toSet()
        }
        val available = classNames(target) + core.files.filter { "material-icons-core" in it.name }.flatMap(::classNames)
        val missing = used - available
        check(missing.isEmpty()) { "Icons referenced but not packaged: ${missing.sorted()}" }
        logger.lifecycle("Icons kept: $kept classes for ${used.size} referenced icons")
    }
}

dependencies {
    iconsExtended("org.jetbrains.compose.material:$iconsExtendedModule:1.7.3")
    runtimeOnly(files(slimIcons))
    implementation(compose.desktop.currentOs)
    implementation(compose.material3)
    implementation(kotlinx.immutables)
    // The core set only (under 1 MB): the extended one adds about 37 MB to the installers.
    implementation("org.jetbrains.compose.material:material-icons-core-desktop:1.7.3")
    implementation(libs.kotlinx.coroutines.swing)
    implementation(kotlinx.serialization.json)
    implementation(libs.okhttp.core)
    implementation(projects.platformApi)
    implementation(projects.matrixSdkJvm)
    implementation(projects.extensionHost)
    implementation(projects.libraryHost)
    // The Android screens, shared through KMP (library first), and the data layer they read.
    implementation(projects.sharedFeatures)
    implementation(projects.data)
    implementation(projects.domain)
    // Built-in player: mediamp over libmpv (LGPL build: -Dgpl=false, FFmpeg LGPL 2.1).
    // Only the libmpv of the OS being built is packaged; each CI runner builds its own.
    implementation("org.openani.mediamp:mediamp-api-desktop:0.5.3")
    implementation("org.openani.mediamp:mediamp-mpv-desktop:0.5.3") {
        listOf("windows-x64", "windows-arm64", "linux-x64", "macos-arm64", "macos-x64").forEach {
            exclude(group = "org.openani.mediamp", module = "mediamp-mpv-runtime-$it")
        }
    }
    runtimeOnly("org.openani.mediamp:mediamp-mpv-runtime-$mpvRuntime:0.5.3")
    // DPAPI, to keep the Matrix store key protected by the Windows account.
    implementation("net.java.dev.jna:jna-platform:5.17.0")

    testImplementation(libs.bundles.test)
    testImplementation(kotlinx.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
}

compose.desktop {
    application {
        mainClass = "shiro.desktop.MainKt"

        nativeDistributions {
            targetFormats(TargetFormat.Dmg, TargetFormat.Msi, TargetFormat.Deb)
            packageName = "Shiro"
            // jpackage refuses a major version of 0 on macOS; the app itself shows shiro.versionName.
            packageVersion = "1.0.$shiroVersionCode"
            vendor = "DipitMoun"
            description = "Anime, manga and Telegram channels with friends"
            // suggestRuntimeModules gives java.instrument and jdk.unsupported;
            // jdk.crypto.ec is needed for the TLS handshake with github.com.
            // jdk.httpserver receives the browser sign-in redirect on 127.0.0.1.
            modules("java.instrument", "jdk.unsupported", "jdk.crypto.ec", "jdk.httpserver")

            windows {
                menu = true
                shortcut = true
                perUserInstall = true
                upgradeUuid = "6270a8e8-2db3-4356-8d6c-dea8980bb798"
                iconFile.set(project.file("icons/shiro.ico"))
            }
            macOS {
                bundleID = "io.github.DipitMoun.shiro.desktop"
                // Built from icons/shiro.png with sips and iconutil on the macOS CI runner.
                val icns = project.file("icons/shiro.icns")
                if (icns.exists()) iconFile.set(icns)
            }
            linux {
                packageName = "shiro"
                iconFile.set(project.file("icons/shiro.png"))
            }
        }
    }
}

// Opens the built-in player on a local file (offline check of the libmpv surface).
tasks.register<JavaExec>("runPlayerHarness") {
    classpath = sourceSets.test.get().runtimeClasspath
    mainClass.set("shiro.desktop.anime.PlayerHarnessKt")
    args(providers.gradleProperty("file").getOrElse(""))
}

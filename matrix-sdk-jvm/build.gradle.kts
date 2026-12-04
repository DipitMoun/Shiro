import java.net.URI
import java.security.MessageDigest

// Desktop only: the Matrix Rust SDK built for Windows, macOS and Linux by
// .github/workflows/matrix-sdk-jvm.yml. Android keeps org.matrix.rustcomponents:sdk-android.
plugins {
    kotlin("jvm")
}

kotlin {
    jvmToolchain(17)
}

val sdkVersion = providers.gradleProperty("shiro.matrixSdkVersion").get()
val assetsUrl = "https://github.com/DipitMoun/Shiro/releases/download/matrix-sdk-jvm-v$sdkVersion"
val downloadDir = layout.buildDirectory.dir("matrix-sdk/$sdkVersion")
val bindingsZipName = "matrix-sdk-jvm-bindings-$sdkVersion.zip"
val nativesJarName = "matrix-sdk-jvm-natives-$sdkVersion.jar"
val generatedDir = layout.buildDirectory.dir("generated/matrix-sdk/kotlin")

fun sha256(file: File): String =
    MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

/** Downloads the published assets once and checks them against SHA256SUMS. */
val downloadMatrixSdk by tasks.registering {
    val dir = downloadDir
    val url = assetsUrl
    val names = listOf(bindingsZipName, nativesJarName)
    inputs.property("url", url)
    outputs.dir(dir)
    doLast {
        val target = dir.get().asFile.apply { mkdirs() }
        fun fetch(name: String): File {
            val file = File(target, name)
            if (!file.exists()) {
                logger.lifecycle("Downloading $url/$name")
                val part = File(target, "$name.part")
                try {
                    URI("$url/$name").toURL().openStream().use { input -> part.outputStream().use { input.copyTo(it) } }
                } catch (e: Exception) {
                    part.delete()
                    throw GradleException("Cannot download $url/$name (${e.message}). Has the Matrix SDK JVM workflow published it?", e)
                }
                part.renameTo(file)
            }
            return file
        }
        val sums = fetch("SHA256SUMS").readLines()
            .filter { it.isNotBlank() }
            .associate { line -> line.substringAfter(" ").trim().removePrefix("*") to line.substringBefore(" ") }
        for (name in names) {
            val file = fetch(name)
            val expected = sums[name] ?: throw GradleException("SHA256SUMS has no line for $name")
            if (sha256(file) != expected) {
                file.delete()
                throw GradleException("Checksum mismatch for $name")
            }
        }
    }
}

val unpackMatrixBindings by tasks.registering(Sync::class) {
    dependsOn(downloadMatrixSdk)
    from(downloadDir.map { zipTree(it.file(bindingsZipName)) })
    into(generatedDir)
}

sourceSets.main {
    kotlin.srcDir(unpackMatrixBindings)
}

// Generated code: its warnings are not ours to fix.
tasks.compileKotlin {
    compilerOptions.suppressWarnings.set(true)
}

dependencies {
    api(libs.jna)
    api(kotlinx.coroutines.core)
    runtimeOnly(files(downloadDir.map { it.file(nativesJarName) }).builtBy(downloadMatrixSdk))

    testImplementation(libs.bundles.test)
}

tasks.test {
    useJUnitPlatform()
}

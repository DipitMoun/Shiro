import java.io.FileOutputStream
import java.io.IOException
import java.net.HttpURLConnection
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
val generatedDir = layout.buildDirectory.dir("generated/matrix-sdk/kotlin")

/** The JNA folder of the system Gradle runs on: the natives jar of that system only (about 40 MB). */
val platformKey: String = run {
    val os = System.getProperty("os.name").lowercase()
    val arch = System.getProperty("os.arch").lowercase()
    val arm = arch == "aarch64" || arch == "arm64"
    when {
        os.startsWith("windows") -> "win32-x86-64"
        os.startsWith("mac") -> if (arm) "darwin-aarch64" else "darwin-x86-64"
        else -> "linux-x86-64"
    }
}
val nativesJarName = "matrix-sdk-jvm-natives-$sdkVersion-$platformKey.jar"

fun sha256(file: File): String =
    MessageDigest.getInstance("SHA-256").digest(file.readBytes()).joinToString("") { "%02x".format(it) }

/**
 * Downloads [url] into [part], resuming from what is already there: a slow or unstable
 * connection must never start a 40 MB file over. Retries until the whole length is in.
 */
fun downloadResuming(url: String, part: File, logger: org.gradle.api.logging.Logger) {
    var failures = 0
    while (true) {
        val have = if (part.exists()) part.length() else 0L
        val connection = URI(url).toURL().openConnection() as HttpURLConnection
        connection.connectTimeout = 30_000
        connection.readTimeout = 60_000
        if (have > 0) connection.setRequestProperty("Range", "bytes=$have-")
        try {
            val code = connection.responseCode
            val total: Long = when (code) {
                // Range past the end: the file is already whole.
                416 -> return
                206 -> {
                    val size = connection.getHeaderField("Content-Range")?.substringAfterLast('/')?.toLongOrNull() ?: -1L
                    FileOutputStream(part, true).use { connection.inputStream.copyTo(it) }
                    size
                }
                200 -> {
                    val size = connection.contentLengthLong
                    FileOutputStream(part, false).use { connection.inputStream.copyTo(it) }
                    size
                }
                else -> throw IOException("HTTP $code")
            }
            if (total < 0 || part.length() >= total) return
            throw IOException("connection closed at ${part.length()} of $total bytes")
        } catch (e: IOException) {
            failures++
            if (failures >= 20) throw e
            logger.lifecycle("Download interrupted (${e.message}), resuming at ${part.length()} bytes")
            Thread.sleep(minOf(30_000L, 2_000L * failures))
        } finally {
            connection.disconnect()
        }
    }
}

/** Downloads [names] once into [dir] and checks them against SHA256SUMS. */
fun fetchChecked(dir: File, url: String, names: List<String>, logger: org.gradle.api.logging.Logger) {
    dir.mkdirs()
    fun fetch(name: String, refresh: Boolean = false): File {
        val file = File(dir, name)
        if (refresh || !file.exists()) {
            logger.lifecycle("Downloading $url/$name")
            val part = File(dir, "$name.part")
            if (refresh) part.delete()
            try {
                downloadResuming("$url/$name", part, logger)
            } catch (e: Exception) {
                // The .part stays: the next build picks up where this one stopped.
                throw GradleException("Cannot download $url/$name (${e.message}). Has the Matrix SDK JVM workflow published it?", e)
            }
            file.delete()
            part.renameTo(file)
        }
        return file
    }
    fun sums(file: File) = file.readLines()
        .filter { it.isNotBlank() }
        .associate { line -> line.substringAfter(" ").trim().removePrefix("*") to line.substringBefore(" ") }
    var sums = sums(fetch("SHA256SUMS"))
    // An older SHA256SUMS may predate a file (the per-system jars were added later): read it again once.
    if (names.any { it !in sums }) sums = sums(fetch("SHA256SUMS", refresh = true))
    for (name in names) {
        val file = fetch(name)
        val expected = sums[name] ?: throw GradleException("SHA256SUMS has no line for $name")
        if (sha256(file) != expected) {
            file.delete()
            throw GradleException("Checksum mismatch for $name")
        }
    }
}

/** The generated Kotlin bindings (a few hundred KB): all compilation needs. */
val downloadMatrixBindings by tasks.registering {
    val dir = downloadDir
    val url = assetsUrl
    val name = bindingsZipName
    inputs.property("url", url)
    outputs.file(dir.map { it.file(name) })
    doLast { fetchChecked(dir.get().asFile, url, listOf(name), logger) }
}

/** The native library of this system, needed only to run the app or the load test. */
val downloadMatrixNatives by tasks.registering {
    val dir = downloadDir
    val url = assetsUrl
    val name = nativesJarName
    inputs.property("url", url)
    outputs.file(dir.map { it.file(name) })
    doLast { fetchChecked(dir.get().asFile, url, listOf(name), logger) }
}

val unpackMatrixBindings by tasks.registering(Sync::class) {
    dependsOn(downloadMatrixBindings)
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
    runtimeOnly(files(downloadDir.map { it.file(nativesJarName) }).builtBy(downloadMatrixNatives))

    testImplementation(libs.bundles.test)
}

tasks.test {
    useJUnitPlatform()
}

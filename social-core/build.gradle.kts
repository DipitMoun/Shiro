// Social code shared by the Android and desktop apps. Plain JVM: the compiler refuses
// any Android import here. Android-only parts stay in app behind interfaces.
plugins {
    kotlin("jvm")
    kotlin("plugin.serialization")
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

// The Matrix API is compiled against the classes of the very sdk-android version Android
// ships, taken from its AAR. compileOnly: each app brings its own runtime (sdk-android on
// Android, :matrix-sdk-jvm on desktop), so nothing is added to the APK.
val matrixSdkAar = configurations.detachedConfiguration(
    dependencies.create(libs.matrix.sdk.android.get()),
).apply { isTransitive = false }

val extractMatrixApi by tasks.registering(Copy::class) {
    from({ zipTree(matrixSdkAar.singleFile) }) {
        include("classes.jar")
        rename { "sdk-android-classes.jar" }
    }
    into(layout.buildDirectory.dir("matrix-api"))
}

val matrixApi = files(layout.buildDirectory.file("matrix-api/sdk-android-classes.jar")).builtBy(extractMatrixApi)

dependencies {
    api(projects.platformApi)
    api(platform(kotlinx.coroutines.bom))
    api(kotlinx.coroutines.core)
    implementation(kotlinx.serialization.json)
    implementation(libs.okhttp.core)

    compileOnly(matrixApi)

    testImplementation(matrixApi)
    testImplementation(libs.bundles.test)
    testImplementation(kotlinx.coroutines.test)
}

tasks.test {
    useJUnitPlatform()
}

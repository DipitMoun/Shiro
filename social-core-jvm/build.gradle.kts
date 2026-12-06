// The social-core sources compiled against the desktop Matrix bindings. The social-core jar
// is built against sdk-android, whose compiled interfaces differ from the JVM bindings
// (default methods, mangled internal names), so the desktop gets its own build of the same code.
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

sourceSets.main {
    kotlin.srcDir("../social-core/src/main/kotlin")
}

dependencies {
    api(projects.platformApi)
    api(projects.matrixSdkJvm)
    api(platform(kotlinx.coroutines.bom))
    api(kotlinx.coroutines.core)
    implementation(kotlinx.serialization.json)
    implementation(libs.okhttp.core)
}

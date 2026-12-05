package shiro.extensions

import org.junit.jupiter.api.Assumptions.assumeTrue
import org.junit.jupiter.api.Test
import java.io.File

/** Runs against real extension APKs when SHIRO_EXT_APK_DIR points to a folder of them. */
class ExtensionProbe {
    private val dir = System.getenv("SHIRO_EXT_APK_DIR")?.let(::File)

    @Test
    fun `manifests of real extensions`() {
        assumeTrue(dir?.isDirectory == true)
        dir!!.listFiles { f -> f.extension == "apk" }!!.sorted().forEach { apk ->
            val m = AxmlParser.fromApk(apk)
            println("${apk.name}: ${m.packageName} ${m.versionName} (${m.versionCode}) ${m.metaData} ${m.features}")
        }
    }
}

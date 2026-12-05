package shiro.extensions

import io.kotest.matchers.shouldBe
import io.kotest.matchers.shouldNotBe
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.io.TempDir
import java.io.File
import java.util.jar.JarEntry
import java.util.jar.JarOutputStream

class Probe {
    fun hello() = "hello from the jar"
}

class InMemoryJarClassLoaderTest {
    @TempDir lateinit var dir: File

    private fun jarWithProbe(): File {
        val name = Probe::class.java.name.replace('.', '/') + ".class"
        val bytes = Probe::class.java.classLoader.getResourceAsStream(name)!!.readBytes()
        val jar = File(dir, "ext.jar")
        JarOutputStream(jar.outputStream()).use { out ->
            out.putNextEntry(JarEntry(name)); out.write(bytes); out.closeEntry()
            out.putNextEntry(JarEntry("assets/info.txt")); out.write("asset".toByteArray()); out.closeEntry()
        }
        return jar
    }

    @Test
    fun `classes keep working after the jar file is deleted, so updates and uninstalls never hit a locked file`() {
        val jar = jarWithProbe()
        // The test class loader is not the parent: the class must come from the jar bytes.
        val loader = InMemoryJarClassLoader(jar, parent = ClassLoader.getPlatformClassLoader())
        val cls = loader.loadClass(Probe::class.java.name)
        cls.classLoader shouldBe loader
        jar.delete() shouldBe true
        cls.getMethod("hello").invoke(cls.getDeclaredConstructor().newInstance()) shouldBe "hello from the jar"
    }

    @Test
    fun `resources are served from memory too`() {
        val loader = InMemoryJarClassLoader(jarWithProbe(), parent = ClassLoader.getPlatformClassLoader())
        loader.getResourceAsStream("assets/info.txt")!!.readBytes().decodeToString() shouldBe "asset"
        loader.getResource("assets/info.txt") shouldNotBe null
        loader.getResource("missing.txt") shouldBe null
    }
}

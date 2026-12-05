package shiro.extensions

import java.io.ByteArrayInputStream
import java.io.File
import java.io.InputStream
import java.net.URL
import java.net.URLConnection
import java.net.URLStreamHandler
import java.util.Collections
import java.util.Enumeration
import java.util.jar.JarInputStream

/**
 * Loads an extension jar fully into memory. A URLClassLoader keeps its jar open, and
 * Windows then refuses to replace or delete the file: updating or uninstalling an
 * extension while the app runs would fail. Extensions weigh well under a megabyte.
 */
class InMemoryJarClassLoader(jar: File, parent: ClassLoader) : ClassLoader(parent) {
    private val entries: Map<String, ByteArray> = JarInputStream(jar.inputStream().buffered()).use { input ->
        buildMap {
            while (true) {
                val entry = input.nextJarEntry ?: break
                if (!entry.isDirectory) put(entry.name, input.readBytes())
            }
        }
    }
    private val tag = jar.name

    override fun findClass(name: String): Class<*> {
        val bytes = entries[name.replace('.', '/') + ".class"] ?: throw ClassNotFoundException(name)
        return defineClass(name, bytes, 0, bytes.size)
    }

    override fun findResource(name: String): URL? {
        val bytes = entries[name.removePrefix("/")] ?: return null
        return URL("shiro-ext", tag, -1, "/$name", BytesHandler(bytes))
    }

    override fun findResources(name: String): Enumeration<URL> =
        Collections.enumeration(listOfNotNull(findResource(name)))

    override fun getResourceAsStream(name: String): InputStream? =
        parent?.getResourceAsStream(name) ?: entries[name.removePrefix("/")]?.let(::ByteArrayInputStream)

    private class BytesHandler(private val bytes: ByteArray) : URLStreamHandler() {
        override fun openConnection(u: URL): URLConnection = object : URLConnection(u) {
            override fun connect() {}
            override fun getInputStream(): InputStream = ByteArrayInputStream(bytes)
            override fun getContentLengthLong(): Long = bytes.size.toLong()
        }
    }

    companion object {
        init {
            registerAsParallelCapable()
        }
    }
}

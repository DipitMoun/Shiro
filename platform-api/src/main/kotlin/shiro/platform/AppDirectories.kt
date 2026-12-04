package shiro.platform

import java.io.File

/** Where the app keeps its own files: kept data, and cache the system may clear. */
interface AppDirectories {
    val dataDir: File
    val cacheDir: File
}

package eu.kanade.shared

import java.io.File

/** Where the shared screens keep their files on desktop. The desktop app sets it at startup. */
object SharedDesktop {
    @Volatile
    var dataDir: File = File(System.getProperty("user.home"), ".shiro")
}

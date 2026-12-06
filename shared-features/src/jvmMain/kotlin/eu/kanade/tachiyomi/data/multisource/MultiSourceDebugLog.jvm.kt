package eu.kanade.tachiyomi.data.multisource

import eu.kanade.shared.SharedDesktop
import java.io.File

internal actual fun multiSourceDebugLogFile(): File = File(SharedDesktop.dataDir, "multisource-debug.log")

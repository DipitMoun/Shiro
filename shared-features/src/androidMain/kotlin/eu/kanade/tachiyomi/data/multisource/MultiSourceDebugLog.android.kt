package eu.kanade.tachiyomi.data.multisource

import android.app.Application
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.io.File

internal actual fun multiSourceDebugLogFile(): File = File(Injekt.get<Application>().filesDir, "multisource-debug.log")

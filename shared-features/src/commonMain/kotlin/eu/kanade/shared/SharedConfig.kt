package eu.kanade.shared

/** Build and device facts the shared screens need; each app fills them in at startup. */
object SharedConfig {
    /** False on debug and preview builds, which show unfinished options. */
    @Volatile
    var isReleaseBuild: Boolean = true

    /** Android 12+ wallpaper colors (Monet): the default theme when available. Never on desktop. */
    @Volatile
    var isDynamicColorAvailable: Boolean = false
}

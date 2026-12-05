package eu.kanade.shared

/** Build facts the shared screens need; the Android app fills them in at startup. */
object SharedConfig {
    /** False on debug and preview builds, which show unfinished options. */
    @Volatile
    var isReleaseBuild: Boolean = true
}

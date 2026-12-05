package tachiyomi.core.common.util.system

/** Monotonic milliseconds for measuring intervals (SystemClock.elapsedRealtime on Android). */
expect fun elapsedRealtimeMillis(): Long

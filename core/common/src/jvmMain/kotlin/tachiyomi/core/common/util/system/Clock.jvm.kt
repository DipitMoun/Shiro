package tachiyomi.core.common.util.system

actual fun elapsedRealtimeMillis(): Long = System.nanoTime() / 1_000_000

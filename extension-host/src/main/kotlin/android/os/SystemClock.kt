package android.os

object SystemClock {
    @JvmStatic fun elapsedRealtime(): Long = System.nanoTime() / 1_000_000
    @JvmStatic fun uptimeMillis(): Long = System.nanoTime() / 1_000_000
    @JvmStatic fun sleep(ms: Long) = Thread.sleep(ms)
}

class Looper private constructor() {
    companion object {
        private val main = Looper()
        @JvmStatic fun getMainLooper(): Looper = main
        @JvmStatic fun myLooper(): Looper? = main
    }
}

open class Handler(looper: Looper? = null) {
    open fun post(r: Runnable): Boolean { Thread(r).start(); return true }
    open fun postDelayed(r: Runnable, delayMillis: Long): Boolean { Thread { Thread.sleep(delayMillis); r.run() }.start(); return true }
}

class Bundle

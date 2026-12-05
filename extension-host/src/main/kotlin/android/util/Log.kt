package android.util

object Log {
    private fun out(level: String, tag: String?, msg: String?, tr: Throwable? = null): Int {
        System.err.println("$level/$tag: $msg" + (tr?.let { " ($it)" } ?: ""))
        return 0
    }
    @JvmStatic fun v(tag: String?, msg: String?) = out("V", tag, msg)
    @JvmStatic fun d(tag: String?, msg: String?) = out("D", tag, msg)
    @JvmStatic fun d(tag: String?, msg: String?, tr: Throwable?) = out("D", tag, msg, tr)
    @JvmStatic fun i(tag: String?, msg: String?) = out("I", tag, msg)
    @JvmStatic fun i(tag: String?, msg: String?, tr: Throwable?) = out("I", tag, msg, tr)
    @JvmStatic fun w(tag: String?, msg: String?) = out("W", tag, msg)
    @JvmStatic fun w(tag: String?, msg: String?, tr: Throwable?) = out("W", tag, msg, tr)
    @JvmStatic fun e(tag: String?, msg: String?) = out("E", tag, msg)
    @JvmStatic fun e(tag: String?, msg: String?, tr: Throwable?) = out("E", tag, msg, tr)
}

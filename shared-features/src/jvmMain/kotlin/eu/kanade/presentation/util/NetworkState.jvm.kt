package eu.kanade.presentation.util

import java.net.NetworkInterface

/** A PC is online when a non-loopback interface is up. */
internal actual fun isNetworkOnline(): Boolean = runCatching {
    NetworkInterface.getNetworkInterfaces().asSequence().any { it.isUp && !it.isLoopback }
}.getOrDefault(true)

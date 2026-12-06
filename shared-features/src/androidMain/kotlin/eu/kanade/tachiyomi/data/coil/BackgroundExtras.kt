package eu.kanade.tachiyomi.data.coil

import coil3.Extras
import coil3.getExtra
import coil3.request.ImageRequest
import coil3.request.Options

/** Asks the anime cover fetcher for the background picture of the work instead of its cover. */
fun ImageRequest.Builder.useBackground(enable: Boolean) = apply {
    extras[useBackgroundKey] = enable
}

val Options.useBackground: Boolean
    get() = getExtra(useBackgroundKey)

private val useBackgroundKey = Extras.Key(default = false)

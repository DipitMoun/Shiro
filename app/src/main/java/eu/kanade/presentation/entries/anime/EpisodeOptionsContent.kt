package eu.kanade.presentation.entries.anime

import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material.icons.outlined.Check
import androidx.compose.material.icons.outlined.Download
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material.icons.outlined.KeyboardArrowDown
import androidx.compose.material.icons.outlined.KeyboardArrowUp
import androidx.compose.material.icons.outlined.PlayArrow
import androidx.compose.material.icons.outlined.Refresh
import androidx.compose.material.icons.outlined.UnfoldMore
import androidx.compose.material3.Button
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.animesource.model.Hoster
import eu.kanade.tachiyomi.animesource.model.Video
import eu.kanade.tachiyomi.data.multisource.MultiSourceHosterNames
import eu.kanade.tachiyomi.ui.player.controls.components.sheets.HosterState

private val SheetHorizontal = 24.dp
private val CardShape = RoundedCornerShape(16.dp)

/**
 * How a version is shown: [name] is the player or host ("VidMoly"), [quality] the resolution
 * ("1080p"), [details] the rest (bitrate, size, languages, source).
 */
internal data class VersionLabel(val name: String, val quality: String?, val details: String?)

private val RESOLUTION = Regex("""\b(\d{3,4})p\b""", RegexOption.IGNORE_CASE)
private val DIMENSIONS = Regex("""\(?\b\d{3,4}\s*[x×]\s*\d{3,4}\b\)?""")
private val BITRATE = Regex("""\b\d+(?:[.,]\d+)?\s*(?:Mbps|kbps)\b""", RegexOption.IGNORE_CASE)
private val SEPARATORS = Regex("""\s*[-–|:•·]\s*""")

internal fun versionLabel(hosterName: String?, video: Video, sizeBytes: Long?): VersionLabel {
    val (sourceName, hoster) = hosterName
        ?.takeIf { it != Hoster.NO_HOSTER_LIST }
        ?.let(MultiSourceHosterNames::split)
        ?: (null to null)

    val title = video.videoTitle
    val resolution = video.resolution?.takeIf { it > 0 }
        ?: RESOLUTION.find(title)?.groupValues?.get(1)?.toIntOrNull()
    val quality = resolution?.let {
        when {
            it >= 2160 -> "4K"
            it >= 1440 -> "1440p"
            else -> "${it}p"
        }
    }

    // « myTV - VidMoly - 1080p (1920x1080) » : on garde « VidMoly », le reste est déjà affiché.
    var name = title
        .replace(DIMENSIONS, " ")
        .replace(RESOLUTION, " ")
        .replace(BITRATE, " ")
    listOfNotNull(hoster, sourceName).forEach { prefix ->
        name = name.replace(Regex("""^\s*${Regex.escape(prefix)}\b""", RegexOption.IGNORE_CASE), " ")
    }
    name = name.split(SEPARATORS).map { it.trim() }.filter { it.isNotEmpty() }.joinToString(" ")
    if (name.isBlank()) name = hoster ?: sourceName ?: "Vidéo"

    val details = buildList {
        val mbps = video.bitrate?.takeIf { it > 0 }?.let { it / 1_000_000.0 }?.takeIf { it >= 0.1 }
        if (mbps != null) {
            add(String.format(java.util.Locale.getDefault(), "%.1f Mbps", mbps))
        } else {
            BITRATE.find(title)?.value?.let { add(it) }
        }
        sizeBytes?.let { add(formatEstimatedSize(it)) }
        video.subtitleTracks.map { it.lang }.filter { it.isNotBlank() }.distinct()
            .takeIf { it.isNotEmpty() }?.let { add("ST " + it.joinToString(", ")) }
        video.audioTracks.map { it.lang }.filter { it.isNotBlank() }.distinct()
            .takeIf { it.isNotEmpty() }?.let { add("Audio " + it.joinToString(", ")) }
        listOfNotNull(sourceName, hoster)
            .filter { !it.equals(name, ignoreCase = true) }
            .distinct()
            .takeIf { it.isNotEmpty() }
            ?.let { add("via " + it.joinToString(", ")) }
    }.takeIf { it.isNotEmpty() }?.joinToString(" • ")

    return VersionLabel(name, quality, details)
}

@Composable
internal fun EpisodeOptionsHeader(
    episodeTitle: String,
    animeTitle: String?,
    onBack: (() -> Unit)? = null,
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(start = if (onBack != null) 8.dp else SheetHorizontal, end = SheetHorizontal),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        if (onBack != null) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Retour")
            }
            Spacer(Modifier.width(4.dp))
        }
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = episodeTitle,
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            if (!animeTitle.isNullOrBlank()) {
                Text(
                    text = animeTitle,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
    }
}

/** The version that will be played or downloaded; tapping it opens the list of versions. */
@Composable
internal fun SelectedVersionCard(label: VersionLabel, onClick: () -> Unit) {
    Surface(
        onClick = onClick,
        shape = CardShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SheetHorizontal),
    ) {
        Row(
            modifier = Modifier.padding(start = 16.dp, top = 14.dp, bottom = 14.dp, end = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Column(modifier = Modifier.weight(1f)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text(
                        text = label.name,
                        style = MaterialTheme.typography.titleSmall,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f, fill = false),
                    )
                    label.quality?.let {
                        Spacer(Modifier.width(8.dp))
                        QualityPill(it)
                    }
                }
                label.details?.let {
                    Spacer(Modifier.height(2.dp))
                    Text(
                        text = it,
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 2,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
            }
            Spacer(Modifier.width(8.dp))
            Icon(
                imageVector = Icons.Outlined.UnfoldMore,
                contentDescription = "Changer de version",
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
    }
}

@Composable
private fun QualityPill(text: String) {
    Surface(
        shape = RoundedCornerShape(6.dp),
        color = MaterialTheme.colorScheme.secondaryContainer,
        contentColor = MaterialTheme.colorScheme.onSecondaryContainer,
    ) {
        Text(
            text = text,
            style = MaterialTheme.typography.labelSmall,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp),
        )
    }
}

@Composable
internal fun PrimaryActions(onWatch: () -> Unit, onDownload: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SheetHorizontal),
        horizontalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        Button(
            onClick = onWatch,
            modifier = Modifier.weight(1f).height(52.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Icon(Icons.Outlined.PlayArrow, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Regarder", maxLines = 1)
        }
        FilledTonalButton(
            onClick = onDownload,
            modifier = Modifier.weight(1f).height(52.dp),
            contentPadding = PaddingValues(horizontal = 12.dp),
        ) {
            Icon(Icons.Outlined.Download, contentDescription = null, modifier = Modifier.size(20.dp))
            Spacer(Modifier.width(8.dp))
            Text("Télécharger", maxLines = 1)
        }
    }
}

@Composable
internal fun SecondaryAction(icon: ImageVector, text: String, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(role = Role.Button, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = SheetHorizontal),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Icon(
            imageVector = icon,
            contentDescription = null,
            modifier = Modifier.size(20.dp),
            tint = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(16.dp))
        Text(text = text, style = MaterialTheme.typography.bodyMedium)
    }
}

@Composable
internal fun SheetDivider() {
    HorizontalDivider(
        modifier = Modifier.padding(horizontal = SheetHorizontal, vertical = 4.dp),
        color = MaterialTheme.colorScheme.outlineVariant,
    )
}

/** Small status line while nothing is playable yet: how many players are still being searched. */
@Composable
internal fun SearchingLine(hosters: List<HosterState>) {
    val pending = hosters.count { it is HosterState.Loading }
    val text = when {
        hosters.isEmpty() -> "Recherche des lecteurs…"
        pending > 0 -> "Recherche d'une version : $pending lecteur${if (pending > 1) "s" else ""} en cours"
        else -> "Préparation de la vidéo…"
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .padding(horizontal = SheetHorizontal, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
        Spacer(Modifier.width(12.dp))
        Text(
            text = text,
            style = MaterialTheme.typography.bodyMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
    }
}

/**
 * Every player and its versions. Players that answer come first, the ones still searching
 * next, failed ones last (tap to retry).
 */
@Composable
internal fun VersionPicker(
    hosters: List<HosterState>,
    expanded: List<Boolean>,
    selected: Pair<Int, Int>,
    videoSizes: Map<String, Long>,
    onClickHoster: (Int) -> Unit,
    onClickVideo: (Int, Int) -> Unit,
) {
    val ordered = hosters.withIndex().sortedBy { (_, state) ->
        when (state) {
            is HosterState.Ready -> if (state.videoList.isEmpty()) 3 else 0
            is HosterState.Loading -> 1
            is HosterState.Idle -> 2
            is HosterState.Error -> 4
        }
    }
    val single = hosters.size == 1 && hosters.first().name == Hoster.NO_HOSTER_LIST

    Column(modifier = Modifier.fillMaxWidth()) {
        ordered.forEach { (hosterIdx, state) ->
            if (!single) {
                HosterRow(
                    state = state,
                    isExpanded = expanded.getOrNull(hosterIdx) ?: false,
                    onClick = { onClickHoster(hosterIdx) },
                )
            }
            AnimatedVisibility(
                visible = state is HosterState.Ready && (single || expanded.getOrNull(hosterIdx) == true),
                enter = expandVertically(),
                exit = shrinkVertically(),
            ) {
                (state as? HosterState.Ready)?.let { ready ->
                    Column {
                        ready.videoList.forEachIndexed { videoIdx, video ->
                            VersionRow(
                                label = versionLabel(state.name, video, videoSizes[video.videoUrl]),
                                videoState = ready.videoState.getOrNull(videoIdx),
                                selected = selected == (hosterIdx to videoIdx),
                                onClick = { onClickVideo(hosterIdx, videoIdx) },
                            )
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun HosterRow(state: HosterState, isExpanded: Boolean, onClick: () -> Unit) {
    val name = state.name.let(MultiSourceHosterNames::split).let { (source, hoster) ->
        if (source != null) "$hoster ($source)" else hoster
    }
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(enabled = state !is HosterState.Loading, onClick = onClick)
            .heightIn(min = 48.dp)
            .padding(horizontal = SheetHorizontal),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Text(
            text = name,
            style = MaterialTheme.typography.titleSmall,
            color = if (state is HosterState.Error) {
                MaterialTheme.colorScheme.onSurfaceVariant
            } else {
                MaterialTheme.colorScheme.onSurface
            },
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
            modifier = Modifier.weight(1f),
        )
        val status = when (state) {
            is HosterState.Loading -> "recherche…"
            is HosterState.Idle -> "toucher pour charger"
            is HosterState.Error -> "indisponible"
            is HosterState.Ready -> when (val n = state.videoList.size) {
                0 -> "aucune vidéo"
                1 -> "1 version"
                else -> "$n versions"
            }
        }
        Text(
            text = status,
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.width(12.dp))
        Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            when (state) {
                is HosterState.Loading -> CircularProgressIndicator(modifier = Modifier.size(16.dp), strokeWidth = 2.dp)
                is HosterState.Error -> Icon(
                    Icons.Outlined.Refresh,
                    contentDescription = "Réessayer",
                    tint = MaterialTheme.colorScheme.onSurfaceVariant,
                )
                is HosterState.Idle -> Icon(Icons.Outlined.KeyboardArrowDown, contentDescription = null)
                is HosterState.Ready -> if (state.videoList.isNotEmpty()) {
                    Icon(
                        if (isExpanded) Icons.Outlined.KeyboardArrowUp else Icons.Outlined.KeyboardArrowDown,
                        contentDescription = null,
                    )
                }
            }
        }
    }
}

@Composable
private fun VersionRow(label: VersionLabel, videoState: Video.State?, selected: Boolean, onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .heightIn(min = 52.dp)
            .padding(start = SheetHorizontal + 12.dp, end = SheetHorizontal, top = 6.dp, bottom = 6.dp),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                label.quality?.let {
                    QualityPill(it)
                    Spacer(Modifier.width(8.dp))
                }
                Text(
                    text = label.name,
                    style = MaterialTheme.typography.bodyMedium,
                    fontWeight = if (selected) FontWeight.SemiBold else FontWeight.Normal,
                    color = if (selected) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurface,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
            label.details?.let {
                Text(
                    text = it,
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
            }
        }
        Spacer(Modifier.width(12.dp))
        Box(modifier = Modifier.size(20.dp), contentAlignment = Alignment.Center) {
            when {
                videoState == Video.State.LOAD_VIDEO -> CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                )
                videoState == Video.State.ERROR -> Icon(
                    Icons.Outlined.ErrorOutline,
                    contentDescription = "Ne marche pas",
                    tint = MaterialTheme.colorScheme.error,
                )
                selected -> Icon(
                    Icons.Outlined.Check,
                    contentDescription = "Choisie",
                    tint = MaterialTheme.colorScheme.primary,
                )
            }
        }
    }
}

package eu.kanade.tachiyomi.ui.social

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.outlined.VisibilityOff
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.text.withLink
import androidx.compose.ui.text.withStyle
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil3.compose.AsyncImage
import eu.kanade.tachiyomi.data.social.home.MentionSegment
import eu.kanade.tachiyomi.data.social.home.WorkMention
import eu.kanade.tachiyomi.data.social.home.WorkMentions

/** A message text where the works named with `#` stand out, one tap opens them. */
@Composable
internal fun MentionText(
    text: String,
    mentions: List<WorkMention>,
    onOpenMention: (WorkMention) -> Unit,
    modifier: Modifier = Modifier,
) {
    val segments = androidx.compose.runtime.remember(text, mentions) { WorkMentions.segments(text, mentions) }
    val accent = MaterialTheme.colorScheme.primary
    val annotated = buildAnnotatedString {
        segments.forEach { segment ->
            when (segment) {
                is MentionSegment.Text -> append(segment.text)
                is MentionSegment.Work -> {
                    val link = androidx.compose.ui.text.LinkAnnotation.Clickable(
                        tag = segment.mention.workId,
                        styles = androidx.compose.ui.text.TextLinkStyles(SpanStyle(color = accent, fontWeight = FontWeight.SemiBold)),
                    ) { onOpenMention(segment.mention) }
                    withLink(link) { append(segment.mention.token) }
                }
            }
        }
    }
    Text(text = annotated, fontSize = 15.sp, lineHeight = 21.sp, modifier = modifier)
}

/** The works a message names, as small cards with their cover. */
@Composable
internal fun MentionCards(
    mentions: List<WorkMention>,
    onOpenMention: (WorkMention) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(
        modifier = modifier.horizontalScroll(rememberScrollState()),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        mentions.forEach { mention ->
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = MaterialTheme.colorScheme.surfaceContainerHigh,
                modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable { onOpenMention(mention) },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
                    MiniCover(mention.coverUrl, width = 30)
                    Text(
                        text = mention.title,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp).widthIn(max = 140.dp),
                    )
                }
            }
        }
    }
}

/** A small poster, 2:3. A work with no cover gets a plain block. */
@Composable
internal fun MiniCover(url: String?, width: Int) {
    val shape = RoundedCornerShape(6.dp)
    val size = Modifier.size(width = width.dp, height = (width * 1.45f).dp).clip(shape)
    if (url != null) {
        AsyncImage(
            model = url,
            contentDescription = null,
            contentScale = ContentScale.Crop,
            modifier = size.background(MaterialTheme.colorScheme.surfaceContainerHighest),
        )
    } else {
        Box(size.background(MaterialTheme.colorScheme.surfaceContainerHighest))
    }
}

/** What stands for a message about an episode the reader has not seen: touch to read it anyway. */
@Composable
internal fun SpoilerChip(label: String, onReveal: () -> Unit) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = MaterialTheme.colorScheme.surfaceContainerHighest,
        modifier = Modifier.clip(RoundedCornerShape(10.dp)).clickable(onClick = onReveal),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 8.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Icon(Icons.Outlined.VisibilityOff, contentDescription = null, modifier = Modifier.size(16.dp))
            Text("Spoiler · $label · toucher pour voir", fontSize = 12.sp)
        }
    }
}

/** The works that match what the user typed after `#`, to pick one. */
@Composable
internal fun MentionSuggestions(
    suggestions: List<WorkMention>,
    onPick: (WorkMention) -> Unit,
    modifier: Modifier = Modifier,
) {
    if (suggestions.isEmpty()) return
    Row(
        modifier = modifier
            .fillMaxWidth()
            .horizontalScroll(rememberScrollState())
            .padding(horizontal = 8.dp, vertical = 4.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        suggestions.forEach { work ->
            Surface(
                shape = RoundedCornerShape(12.dp),
                color = MaterialTheme.colorScheme.secondaryContainer,
                modifier = Modifier.clip(RoundedCornerShape(12.dp)).clickable { onPick(work) },
            ) {
                Row(verticalAlignment = Alignment.CenterVertically, modifier = Modifier.padding(end = 10.dp)) {
                    MiniCover(work.coverUrl, width = 28)
                    Text(
                        text = work.title,
                        fontSize = 12.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.padding(start = 8.dp).widthIn(max = 160.dp),
                    )
                }
            }
        }
    }
}

/**
 * Number of the episode or chapter a message is about, for a work that has none in the library
 * (a friend can write in a thread without having the work).
 */
@Composable
internal fun EpisodeNumberPicker(
    number: Int,
    isManga: Boolean,
    onChange: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    Row(modifier = modifier, verticalAlignment = Alignment.CenterVertically) {
        Text(if (isManga) "Chapitre" else "Épisode", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        IconButton(onClick = { onChange((number - 1).coerceAtLeast(1)) }, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.Remove, contentDescription = "Précédent", modifier = Modifier.size(16.dp))
        }
        Text(number.toString(), fontSize = 14.sp, fontWeight = FontWeight.SemiBold, modifier = Modifier.width(36.dp), maxLines = 1)
        IconButton(onClick = { onChange((number + 1).coerceAtMost(9999)) }, modifier = Modifier.size(32.dp)) {
            Icon(Icons.Filled.Add, contentDescription = "Suivant", modifier = Modifier.size(16.dp))
        }
    }
}

package eu.kanade.presentation.entries.components

import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Narrowest a button may get before its label stops fitting on two lines. */
private val MIN_BUTTON_WIDTH = 76.dp

/** Width of each button when they no longer fit side by side and the row scrolls. */
private val SCROLL_BUTTON_WIDTH = 80.dp

private val LocalScrollingRow = staticCompositionLocalOf { false }

/**
 * The row of actions under a work's cover. The buttons share the width while each one keeps
 * at least [MIN_BUTTON_WIDTH]; with more buttons than that allows (library, interval, music,
 * chat, sources, web view on a phone), the row scrolls sideways instead of squeezing the labels
 * letter by letter.
 */
@Composable
fun EntryActionRow(
    count: Int,
    modifier: Modifier = Modifier,
    content: @Composable RowScope.() -> Unit,
) {
    BoxWithConstraints(modifier.fillMaxWidth()) {
        val scrolling = count > 0 && maxWidth / count < MIN_BUTTON_WIDTH
        CompositionLocalProvider(LocalScrollingRow provides scrolling) {
            Row(
                modifier = if (scrolling) Modifier.horizontalScroll(rememberScrollState()) else Modifier.fillMaxWidth(),
                content = content,
            )
        }
    }
}

@Composable
fun RowScope.EntryActionButton(
    title: String,
    icon: ImageVector,
    color: Color,
    onClick: () -> Unit,
    onLongClick: (() -> Unit)? = null,
    loading: Boolean = false,
) {
    val sizing = if (LocalScrollingRow.current) Modifier.width(SCROLL_BUTTON_WIDTH) else Modifier.weight(1f)
    Column(
        modifier = sizing
            .heightIn(min = 64.dp)
            .clip(RoundedCornerShape(12.dp))
            .combinedClickable(role = Role.Button, onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 4.dp, vertical = 8.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        if (loading) {
            CircularProgressIndicator(modifier = Modifier.size(20.dp), strokeWidth = 2.dp, color = color)
        } else {
            Icon(imageVector = icon, contentDescription = null, tint = color, modifier = Modifier.size(20.dp))
        }
        Spacer(Modifier.height(6.dp))
        Text(
            text = title,
            color = color,
            fontSize = 12.sp,
            lineHeight = 15.sp,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
        )
    }
}

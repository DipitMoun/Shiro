package shiro.desktop.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.PathFillType
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Rail icons the core icon set lacks, drawn on the 24-unit Material grid. */
object NavIcons {
    private fun icon(name: String, block: ImageVector.Builder.() -> Unit) =
        ImageVector.Builder(name, 24.dp, 24.dp, 24f, 24f).apply(block).build()

    /** A screen with a play mark, in front of a second one: the anime library. */
    val AnimeLibrary: ImageVector = icon("AnimeLibrary") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            // back frame
            moveTo(4f, 6f); lineTo(2f, 6f); lineTo(2f, 20f)
            arcTo(2f, 2f, 0f, false, false, 4f, 22f)
            lineTo(18f, 22f); lineTo(18f, 20f); lineTo(4f, 20f); close()
            // front frame with a play triangle cut out
            moveTo(20f, 2f); lineTo(8f, 2f)
            arcTo(2f, 2f, 0f, false, false, 6f, 4f)
            lineTo(6f, 16f)
            arcTo(2f, 2f, 0f, false, false, 8f, 18f)
            lineTo(20f, 18f)
            arcTo(2f, 2f, 0f, false, false, 22f, 16f)
            lineTo(22f, 4f)
            arcTo(2f, 2f, 0f, false, false, 20f, 2f); close()
            moveTo(12f, 14.5f); lineTo(12f, 5.5f); lineTo(18f, 10f); close()
        }
    }

    /** An open book: the manga library. */
    val MangaLibrary: ImageVector = icon("MangaLibrary") {
        path(fill = SolidColor(Color.Black)) {
            moveTo(21f, 5f)
            curveTo(19.89f, 4.65f, 18.67f, 4.5f, 17.5f, 4.5f)
            curveTo(15.55f, 4.5f, 13.45f, 4.9f, 12f, 6f)
            curveTo(10.55f, 4.9f, 8.45f, 4.5f, 6.5f, 4.5f)
            curveTo(4.55f, 4.5f, 2.45f, 4.9f, 1f, 6f)
            lineTo(1f, 20.65f)
            curveTo(1f, 20.9f, 1.25f, 21.15f, 1.5f, 21.15f)
            curveTo(1.6f, 21.15f, 1.65f, 21.1f, 1.75f, 21.1f)
            curveTo(3.1f, 20.45f, 5.05f, 20f, 6.5f, 20f)
            curveTo(8.45f, 20f, 10.55f, 20.4f, 12f, 21.5f)
            curveTo(13.35f, 20.65f, 15.8f, 20f, 17.5f, 20f)
            curveTo(19.15f, 20f, 20.85f, 20.3f, 22.25f, 21.05f)
            curveTo(22.35f, 21.1f, 22.4f, 21.1f, 22.5f, 21.1f)
            curveTo(22.75f, 21.1f, 23f, 20.85f, 23f, 20.6f)
            lineTo(23f, 6f)
            curveTo(22.4f, 5.55f, 21.75f, 5.25f, 21f, 5f)
            close()
            moveTo(21f, 18.5f)
            curveTo(19.9f, 18.15f, 18.7f, 18f, 17.5f, 18f)
            curveTo(15.8f, 18f, 13.35f, 18.65f, 12f, 19.5f)
            lineTo(12f, 8f)
            curveTo(13.35f, 7.15f, 15.8f, 6.5f, 17.5f, 6.5f)
            curveTo(18.7f, 6.5f, 19.9f, 6.65f, 21f, 7f)
            lineTo(21f, 18.5f)
            close()
        }
    }

    /** A compass: exploring sources. */
    val Explore: ImageVector = icon("Explore") {
        path(fill = SolidColor(Color.Black), pathFillType = PathFillType.EvenOdd) {
            moveTo(12f, 2f)
            arcTo(10f, 10f, 0f, true, false, 12f, 22f)
            arcTo(10f, 10f, 0f, true, false, 12f, 2f); close()
            moveTo(14.19f, 14.19f); lineTo(6f, 18f); lineTo(9.81f, 9.81f); lineTo(18f, 6f); close()
            moveTo(12f, 10.9f)
            arcTo(1.1f, 1.1f, 0f, true, false, 12f, 13.1f)
            arcTo(1.1f, 1.1f, 0f, true, false, 12f, 10.9f); close()
        }
    }

    /** Three dots in a row: more. */
    val More: ImageVector = icon("More") {
        path(fill = SolidColor(Color.Black)) {
            listOf(5f, 12f, 19f).forEach { x ->
                moveTo(x, 10f)
                arcTo(2f, 2f, 0f, true, false, x, 14f)
                arcTo(2f, 2f, 0f, true, false, x, 10f); close()
            }
        }
    }

    /** Two people: social. */
    val Social: ImageVector = icon("Social") {
        path(fill = SolidColor(Color.Black)) {
            moveTo(16f, 11f)
            curveTo(17.66f, 11f, 18.99f, 9.66f, 18.99f, 8f)
            curveTo(18.99f, 6.34f, 17.66f, 5f, 16f, 5f)
            curveTo(14.34f, 5f, 13f, 6.34f, 13f, 8f)
            curveTo(13f, 9.66f, 14.34f, 11f, 16f, 11f); close()
            moveTo(8f, 11f)
            curveTo(9.66f, 11f, 10.99f, 9.66f, 10.99f, 8f)
            curveTo(10.99f, 6.34f, 9.66f, 5f, 8f, 5f)
            curveTo(6.34f, 5f, 5f, 6.34f, 5f, 8f)
            curveTo(5f, 9.66f, 6.34f, 11f, 8f, 11f); close()
            moveTo(8f, 13f)
            curveTo(5.67f, 13f, 1f, 14.17f, 1f, 16.5f)
            lineTo(1f, 19f); lineTo(15f, 19f); lineTo(15f, 16.5f)
            curveTo(15f, 14.17f, 10.33f, 13f, 8f, 13f); close()
            moveTo(16f, 13f)
            curveTo(15.71f, 13f, 15.38f, 13.02f, 15.03f, 13.05f)
            curveTo(16.19f, 13.89f, 17f, 15.02f, 17f, 16.5f)
            lineTo(17f, 19f); lineTo(23f, 19f); lineTo(23f, 16.5f)
            curveTo(23f, 14.17f, 18.33f, 13f, 16f, 13f); close()
        }
    }
}

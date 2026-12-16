package app.local1st.files.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.path
import androidx.compose.ui.unit.dp

/** Vertical DNA double helix: two strands with two crossings and rungs between them. */
val DnaHelixIcon: ImageVector by lazy {
    ImageVector.Builder(
        name = "DnaHelix",
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    ).apply {
        path(
            stroke = SolidColor(Color.Black),
            strokeLineWidth = 2f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        ) {
            // Strand 1: left at the top, right in the middle, left at the bottom.
            moveTo(7f, 2f)
            curveTo(7f, 5.64f, 17f, 8.36f, 17f, 12f)
            curveTo(17f, 15.64f, 7f, 18.36f, 7f, 22f)
            // Strand 2: the mirror image.
            moveTo(17f, 2f)
            curveTo(17f, 5.64f, 7f, 8.36f, 7f, 12f)
            curveTo(7f, 15.64f, 17f, 18.36f, 17f, 22f)
            // Rungs where the strands are apart: short at the ends, full width in the middle.
            moveTo(8.5f, 4.5f)
            lineTo(15.5f, 4.5f)
            moveTo(7f, 12f)
            lineTo(17f, 12f)
            moveTo(8.5f, 19.5f)
            lineTo(15.5f, 19.5f)
        }
    }.build()
}

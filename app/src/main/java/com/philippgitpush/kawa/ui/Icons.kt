package com.philippgitpush.kawa.ui

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** One line-icon set for the whole app: Tabler Icons (MIT), 24-grid, 1.75 stroke. */
object KawaIcons {
    val Play: ImageVector by lazy {
        tabler("Play", listOf("M7 4v16l13 -8l-13 -8"))
    }
    val Checks: ImageVector by lazy {
        tabler(
            "Checks",
            listOf(
                "M7 12l5 5l10 -10",
                "M2 12l5 5m5 -5l5 -5",
            ),
        )
    }

    val Check: ImageVector by lazy {
        tabler("Check", listOf("M5 12l5 5l10 -10"))
    }
    val AlertTriangle: ImageVector by lazy {
        tabler(
            "AlertTriangle",
            listOf(
                "M12 9v4",
                "M10.363 3.692l-8.389 14.509a1.98 1.98 0 0 0 1.642 2.799h16.768a1.98 1.98 0 0 0 1.642 -2.799l-8.389 -14.509a1.98 1.98 0 0 0 -3.274 0",
                "M12 16h.01",
            ),
        )
    }
    val ImagePlaceholder: ImageVector by lazy {
        tabler(
            "ImagePlaceholder",
            listOf(
                "M3 6a3 3 0 0 1 3 -3h12a3 3 0 0 1 3 3v12a3 3 0 0 1 -3 3h-12a3 3 0 0 1 -3 -3v-12z",
                "M15 8h.01",
                "M3 16l5 -5c.928 -.893 2.072 -.893 3 0l5 5",
                "M14 14l1 -1c.928 -.893 2.072 -.893 3 0l3 3",
            ),
        )
    }
    val Pause: ImageVector by lazy {
        tabler(
            "Pause",
            listOf(
                "M6 6a1 1 0 0 1 1 -1h2a1 1 0 0 1 1 1v12a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1l0 -12",
                "M14 6a1 1 0 0 1 1 -1h2a1 1 0 0 1 1 1v12a1 1 0 0 1 -1 1h-2a1 1 0 0 1 -1 -1l0 -12",
            ),
        )
    }
    val Search: ImageVector by lazy {
        tabler(
            "Search",
            listOf(
                "M3 10a7 7 0 1 0 14 0a7 7 0 1 0 -14 0",
                "M21 21l-6 -6",
            ),
        )
    }
    val Home: ImageVector by lazy {
        tabler(
            "Home",
            listOf(
                "M5 12l-2 0l9 -9l9 9l-2 0",
                "M5 12v7a2 2 0 0 0 2 2h10a2 2 0 0 0 2 -2v-7",
                "M9 21v-6a2 2 0 0 1 2 -2h2a2 2 0 0 1 2 2v6",
            ),
        )
    }
    val Heart: ImageVector by lazy {
        tabler(
            "Heart",
            listOf("M19.5 12.572l-7.5 7.428l-7.5 -7.428a5 5 0 1 1 7.5 -6.566a5 5 0 1 1 7.5 6.572"),
        )
    }
    val HeartFilled: ImageVector by lazy {
        tabler(
            "HeartFilled",
            listOf("M19.5 12.572l-7.5 7.428l-7.5 -7.428a5 5 0 1 1 7.5 -6.566a5 5 0 1 1 7.5 6.572"),
            filled = true,
        )
    }
    val Settings: ImageVector by lazy {
        tabler(
            "Settings",
            listOf(
                "M10.325 4.317c.426 -1.756 2.924 -1.756 3.35 0a1.724 1.724 0 0 0 2.573 1.066c1.543 -.94 3.31 .826 2.37 2.37a1.724 1.724 0 0 0 1.065 2.572c1.756 .426 1.756 2.924 0 3.35a1.724 1.724 0 0 0 -1.066 2.573c.94 1.543 -.826 3.31 -2.37 2.37a1.724 1.724 0 0 0 -2.572 1.065c-.426 1.756 -2.924 1.756 -3.35 0a1.724 1.724 0 0 0 -2.573 -1.066c-1.543 .94 -3.31 -.826 -2.37 -2.37a1.724 1.724 0 0 0 -1.065 -2.572c-1.756 -.426 -1.756 -2.924 0 -3.35a1.724 1.724 0 0 0 1.066 -2.573c-.94 -1.543 .826 -3.31 2.37 -2.37c1 .608 2.296 .07 2.572 -1.065",
                "M9 12a3 3 0 1 0 6 0a3 3 0 0 0 -6 0",
            ),
        )
    }
    val ArrowRight: ImageVector by lazy {
        tabler(
            "ArrowRight",
            listOf("M5 12l14 0", "M13 18l6 -6", "M13 6l6 6"),
        )
    }
    val Selector: ImageVector by lazy {
        tabler(
            "Selector",
            listOf("M8 9l4 -4l4 4", "M16 15l-4 4l-4 -4"),
        )
    }
    val Plus: ImageVector by lazy {
        tabler(
            "Plus",
            listOf("M12 5l0 14", "M5 12l14 0"),
        )
    }
    val User: ImageVector by lazy {
        tabler(
            "User",
            listOf(
                "M8 7a4 4 0 1 0 8 0a4 4 0 0 0 -8 0",
                "M6 21v-2a4 4 0 0 1 4 -4h4a4 4 0 0 1 4 4v2",
            ),
        )
    }
    val Trash: ImageVector by lazy {
        tabler(
            "Trash",
            listOf(
                "M4 7l16 0",
                "M10 11l0 6",
                "M14 11l0 6",
                "M5 7l1 12a2 2 0 0 0 2 2h8a2 2 0 0 0 2 -2l1 -12",
                "M9 7v-3a1 1 0 0 1 1 -1h4a1 1 0 0 1 1 1v3",
            ),
        )
    }
    val RewindBackward10: ImageVector by lazy {
        tabler(
            "RewindBackward10",
            listOf(
                "M7 9l-3 -3l3 -3",
                "M15.997 17.918a6.002 6.002 0 0 0 -.997 -11.918h-11",
                "M6 14v6",
                "M9 15.5v3a1.5 1.5 0 0 0 3 0v-3a1.5 1.5 0 0 0 -3 0",
            ),
        )
    }
    val SkipPrevious: ImageVector by lazy {
        tabler(
            "SkipPrevious",
            listOf("M21 5v14l-12 -7l12 -7", "M4 5l0 14"),
        )
    }
    val SkipNext: ImageVector by lazy {
        tabler(
            "SkipNext",
            listOf("M3 5v14l12 -7l-12 -7", "M20 5l0 14"),
        )
    }
    val ChevronsRight: ImageVector by lazy {
        tabler(
            "ChevronsRight",
            listOf("M7 7l5 5l-5 5", "M13 7l5 5l-5 5"),
        )
    }
    val Subtitles: ImageVector by lazy {
        tabler(
            "Subtitles",
            listOf(
                "M18 5a3 3 0 0 1 3 3v8a3 3 0 0 1 -3 3h-12a3 3 0 0 1 -3 -3v-8a3 3 0 0 1 3 -3l12 0",
                "M7 15h5",
                "M15 15h2",
                "M17 12h-3",
                "M11 12h-1",
            ),
        )
    }
    val Language: ImageVector by lazy {
        tabler(
            "Language",
            listOf(
                "M9 6.371c0 4.418 -2.239 6.629 -5 6.629",
                "M4 6.371h7",
                "M5 9c0 2.144 2.252 3.908 6 4",
                "M12 20l4 -9l4 9",
                "M19.1 18h-6.2",
                "M6.694 3l.793 .582",
            ),
        )
    }
    val BrandBilibili: ImageVector by lazy {
        tabler(
            "BrandBilibili",
            listOf(
                "M3 10a4 4 0 0 1 4 -4h10a4 4 0 0 1 4 4v6a4 4 0 0 1 -4 4h-10a4 4 0 0 1 -4 -4v-6",
                "M8 3l2 3",
                "M16 3l-2 3",
                "M9 13v-2",
                "M15 11v2",
            ),
        )
    }
    val Server: ImageVector by lazy {
        tabler(
            "Server",
            listOf(
                "M3 7a3 3 0 0 1 3 -3h12a3 3 0 0 1 3 3v2a3 3 0 0 1 -3 3h-12a3 3 0 0 1 -3 -3v-2",
                "M3 15a3 3 0 0 1 3 -3h12a3 3 0 0 1 3 3v2a3 3 0 0 1 -3 3h-12a3 3 0 0 1 -3 -3l0 -2",
                "M7 8l0 .01",
                "M7 16l0 .01",
            ),
        )
    }
    val Pencil: ImageVector by lazy {
        tabler(
            "Pencil",
            listOf(
                "M4 20h4l10.5 -10.5a2.828 2.828 0 1 0 -4 -4l-10.5 10.5v4",
                "M13.5 6.5l4 4",
            ),
        )
    }
    val Close: ImageVector by lazy {
        tabler(
            "Close",
            listOf("M18 6l-12 12", "M6 6l12 12"),
        )
    }
    val World: ImageVector by lazy {
        tabler(
            "World",
            listOf(
                "M3 12a9 9 0 1 0 18 0a9 9 0 0 0 -18 0",
                "M3.6 9h16.8",
                "M3.6 15h16.8",
                "M11.5 3a17 17 0 0 0 0 18",
                "M12.5 3a17 17 0 0 1 0 18",
            ),
        )
    }
    val Database: ImageVector by lazy {
        tabler(
            "Database",
            listOf(
                "M4 6a8 3 0 1 0 16 0a8 3 0 1 0 -16 0",
                "M4 6v6a8 3 0 0 0 16 0v-6",
                "M4 12v6a8 3 0 0 0 16 0v-6",
            ),
        )
    }
    val Terminal: ImageVector by lazy {
        tabler(
            "Terminal",
            listOf(
                "M5 7l5 5l-5 5",
                "M12 19h8",
            ),
        )
    }
}

private fun tabler(name: String, paths: List<String>, filled: Boolean = false): ImageVector {
    val builder = ImageVector.Builder(
        name = name,
        defaultWidth = 24.dp,
        defaultHeight = 24.dp,
        viewportWidth = 24f,
        viewportHeight = 24f,
    )
    for (path in paths) {
        builder.addPath(
            pathData = PathParser().parsePathString(path).toNodes(),
            fill = if (filled) SolidColor(Color.Black) else null,
            stroke = if (filled) null else SolidColor(Color.Black),
            strokeLineWidth = if (filled) 0f else 1.75f,
            strokeLineCap = StrokeCap.Round,
            strokeLineJoin = StrokeJoin.Round,
        )
    }
    return builder.build()
}

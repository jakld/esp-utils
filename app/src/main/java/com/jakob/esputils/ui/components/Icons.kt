package com.jakob.esputils.ui.components

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.unit.dp

/** One line style for all icons: 24 dp grid, 1.75 dp round strokes. */
object Icons {
    private fun icon(path: String): Lazy<ImageVector> = lazy {
        ImageVector.Builder(defaultWidth = 24.dp, defaultHeight = 24.dp, viewportWidth = 24f, viewportHeight = 24f)
            .addPath(
                pathData = PathParser().parsePathString(path).toNodes(),
                stroke = SolidColor(Color.White), strokeLineWidth = 1.75f,
                strokeLineCap = StrokeCap.Round, strokeLineJoin = StrokeJoin.Round,
            ).build()
    }

    val Power by icon("M12 3v9M6.3 7.2a8 8 0 1 0 11.4 0")
    val Mute by icon("M4 9.5v5h3.5L12 18.5v-13L7.5 9.5ZM16 9.5l5 5M21 9.5l-5 5")
    val Plus by icon("M12 5v14M5 12h14")
    val Minus by icon("M5 12h14")
    val Up by icon("M6 15l6-6 6 6")
    val Down by icon("M6 9l6 6 6-6")
    val Left by icon("M15 6l-6 6 6 6")
    val Right by icon("M9 6l6 6-6 6")
    val Back by icon("M19 12H5M11 6l-6 6 6 6")
    val Undo by icon("M9 7L4 12l5 5M4 12h10a5 5 0 0 1 5 5v1")
    val Home by icon("M4 11l8-7 8 7v8a1 1 0 0 1-1 1h-4v-6H9v6H5a1 1 0 0 1-1-1Z")
    val Menu by icon("M5 7h14M5 12h14M5 17h9")
    val Source by icon("M13 5h5a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2h-5M4 12h10M10.5 8.5L14 12l-3.5 3.5")
    val PlayPause by icon("M5 6v12l8-6ZM16.5 6.5v11M20 6.5v11")
    val Pause by icon("M9 6v12M15 6v12")
    val Stop by icon("M7 7h10v10H7Z")
    val Previous by icon("M18 6v12l-9-6ZM6 6v12")
    val Next by icon("M6 6v12l9-6ZM18 6v12")
    val Bluetooth by icon("M7 7.5l10 9-5 4.5V3l5 4.5-10 9")
    val Search by icon("M11 4a7 7 0 1 0 0 14 7 7 0 0 0 0-14ZM16.2 16.2L20.5 20.5")
    val Close by icon("M6 6l12 12M18 6L6 18")
    val Check by icon("M5 12.5l4.5 4.5L19 7.5")
    val More by icon("M12 5.5v.01M12 12v.01M12 18.5v.01")
    val Import by icon("M12 4v11M7.5 10.5L12 15l4.5-4.5M5 19.5h14")
    val Share by icon("M12 15V4M7.5 8.5L12 4l4.5 4.5M5 13v5.5a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1V13")
    val Edit by icon("M5 19l1-4L16.5 4.5l3 3L9 18ZM14.5 6.5l3 3")
    val Trash by icon("M5 7h14M10 7V4.5h4V7M7 7l.8 12.5h8.4L17 7M10.3 11v5M13.7 11v5")
    val Waves by icon("M12 18.5v.01M8.8 15.3a4.5 4.5 0 0 1 6.4 0M6 12.3a8.5 8.5 0 0 1 12 0M3.2 9.3a12.5 12.5 0 0 1 17.6 0")
    val Radar by icon("M12 12l5.5-5.5M12 12v.01M19.5 9.2A8 8 0 1 1 14.8 4.5M15.7 13.5A4 4 0 1 1 10.5 8.3")
    val Library by icon("M5 5v14M9.5 5v14M14 5.3l4.8 13.3M3.5 19h8")
    val Sun by icon("M12 8a4 4 0 1 0 0 8 4 4 0 0 0 0-8ZM12 2.5v2M12 19.5v2M2.5 12h2M19.5 12h2M5.3 5.3l1.4 1.4M17.3 17.3l1.4 1.4M18.7 5.3l-1.4 1.4M6.7 17.3l-1.4 1.4")
    val SunDim by icon("M12 9a3 3 0 1 0 0 6 3 3 0 0 0 0-6ZM12 4.5v.01M12 19.5v.01M4.5 12v.01M19.5 12v.01M6.7 6.7v.01M17.3 17.3v.01M17.3 6.7v.01M6.7 17.3v.01")
    val Led by icon("M8 13V9.5a4 4 0 0 1 8 0V13ZM6.5 13h11M10 13v6M14 13v6M12 2.5v.01M5 5.5l.01.01M19 5.5l.01.01")
    val Tv by icon("M4 5.5h16a1 1 0 0 1 1 1v9.5a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1V6.5a1 1 0 0 1 1-1ZM8.5 20h7")
    val Speaker by icon("M7 3.5h10a1 1 0 0 1 1 1v15a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-15a1 1 0 0 1 1-1ZM12 11a3.3 3.3 0 1 0 0 6.6 3.3 3.3 0 0 0 0-6.6ZM12 7v.01")
    val Projector by icon("M3 8h18v9H3ZM15.5 10a2.5 2.5 0 1 0 0 5 2.5 2.5 0 0 0 0-5ZM6 11h3M6 14h2M6 17v2M18 17v2")
    val Bulb by icon("M9.5 17.5h5M10.5 20.5h3M8.5 14.2a6 6 0 1 1 7 0c-.7.6-1 1.3-1 2.1h-5c0-.8-.3-1.5-1-2.1Z")
    val Remote by icon("M9 3h6a1.5 1.5 0 0 1 1.5 1.5v15A1.5 1.5 0 0 1 15 21H9a1.5 1.5 0 0 1-1.5-1.5v-15A1.5 1.5 0 0 1 9 3ZM12 7v.01M10.5 12v.01M13.5 12v.01M10.5 15v.01M13.5 15v.01")
    val Usb by icon("M8 3.5h8v6H8ZM6.5 9.5h11V14a5.5 5.5 0 0 1-11 0ZM12 19.5v2")
    val Keyboard by icon("M4 6h16a1.5 1.5 0 0 1 1.5 1.5v9A1.5 1.5 0 0 1 20 18H4a1.5 1.5 0 0 1-1.5-1.5v-9A1.5 1.5 0 0 1 4 6ZM6.5 10v.01M10 10v.01M14 10v.01M17.5 10v.01M8 14.5h8")
    val Mouse by icon("M12 3a6 6 0 0 1 6 6v6a6 6 0 0 1-12 0V9a6 6 0 0 1 6-6ZM12 7v3.5")
    val Slides by icon("M3 4.5h18M4.5 4.5V15h15V4.5M12 15v3M8.5 20.5L12 18l3.5 2.5M10.5 7.5v4.5l3.5-2.2Z")
    val Note by icon("M9 18.5a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0ZM20 16.5a2.5 2.5 0 1 1-5 0 2.5 2.5 0 0 1 5 0ZM9 18.5V6l11-2v12.5")
    val Text by icon("M5 6h14M5 10.5h14M5 15h9M5 19.5h5")
    val Enter by icon("M19 6v5a3 3 0 0 1-3 3H5M9 10l-4 4 4 4")
    val Backspace by icon("M8.5 6H20a1 1 0 0 1 1 1v10a1 1 0 0 1-1 1H8.5L3 12ZM12 9.5l5 5M17 9.5l-5 5")
    val Dark by icon("M4 5.5h16a1 1 0 0 1 1 1v11a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1v-11a1 1 0 0 1 1-1ZM7 15l10-6M7 11l5-3M12 16l5-3")
    val Antenna by icon("M12 12.5V21M12 9a1.7 1.7 0 1 0 0 3.4A1.7 1.7 0 0 0 12 9ZM8.2 14.5a5.3 5.3 0 0 1 0-7.6M15.8 6.9a5.3 5.3 0 0 1 0 7.6M5.4 17.2a9.2 9.2 0 0 1 0-13M18.6 4.2a9.2 9.2 0 0 1 0 13")
    val Tag by icon("M5.5 4h13A1.5 1.5 0 0 1 20 5.5v13a1.5 1.5 0 0 1-1.5 1.5h-13A1.5 1.5 0 0 1 4 18.5v-13A1.5 1.5 0 0 1 5.5 4ZM8 16V8l8 8V8")
    val Bars by icon("M4 20v-4M8 20V9M12 20v-7M16 20V4M20 20v-9")
    val Mic by icon("M12 3.5a3 3 0 0 1 3 3v5a3 3 0 0 1-6 0v-5a3 3 0 0 1 3-3ZM5.5 11.5a6.5 6.5 0 0 0 13 0M12 18v3")
    val Folder by icon("M3.5 6.5a1 1 0 0 1 1-1h5l2 2.5h8a1 1 0 0 1 1 1v9a1 1 0 0 1-1 1h-15a1 1 0 0 1-1-1Z")
    val File by icon("M7 3.5h7l4 4v12a1 1 0 0 1-1 1H7a1 1 0 0 1-1-1v-15a1 1 0 0 1 1-1ZM14 3.5v4h4")
    val Display by icon("M4 6h16a1.5 1.5 0 0 1 1.5 1.5v9A1.5 1.5 0 0 1 20 18H4a1.5 1.5 0 0 1-1.5-1.5v-9A1.5 1.5 0 0 1 4 6ZM6.5 10h6M6.5 14h3.5M17 10a2 2 0 1 0 0 4 2 2 0 0 0 0-4Z")
    val Battery by icon("M4 8h13a1.5 1.5 0 0 1 1.5 1.5v5A1.5 1.5 0 0 1 17 16H4a1.5 1.5 0 0 1-1.5-1.5v-5A1.5 1.5 0 0 1 4 8ZM21.5 11v2M6 11v2M9 11v2")
    val Info by icon("M12 3.5a8.5 8.5 0 1 0 0 17 8.5 8.5 0 0 0 0-17ZM12 11v5.5M12 7.8v.01")
    val Star by icon("M12 4l2.4 5.1 5.6.7-4.1 3.8 1.1 5.5L12 16.4 7 19.1l1.1-5.5L4 9.8l5.6-.7Z")
    val Play by icon("M8 5.5v13l10.5-6.5Z")
    val Link by icon("M10 14a4 4 0 0 0 5.7 0l3-3A4 4 0 0 0 13 5.300l-1 1M14 10a4 4 0 0 0-5.700 0l-3 3a4 4 0 0 0 5.700 5.700l1-1")
    val VolumeUp by icon("M4 9.5v5h3.5L12 18.5v-13L7.5 9.5ZM15.5 9a4.2 4.2 0 0 1 0 6M18 6.5a7.8 7.8 0 0 1 0 11")
    val VolumeDown by icon("M4 9.5v5h3.5L12 18.5v-13L7.5 9.5ZM15.5 9a4.2 4.2 0 0 1 0 6")
}

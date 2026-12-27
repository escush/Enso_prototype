package com.timmnery.enso.ui

import android.content.Context
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.timmnery.enso.R

/** 24칸 위에 한 가지 굵기의 선으로 그린 아이콘. */
class Glyph(data: String, val filled: Boolean = false) { val path: Path by lazy { PathParser().parsePathString(data).toPath() } }

object Ic {
    val palette = Glyph("M12 4a8 8 0 0 0 0 16c1.300 0 2-.8 2-1.800 0-1.700 1-2.200 2.400-2.200h1.300A2.400 2.400 0 0 0 20 13.500C20 8.200 16.400 4 12 4zM7.700 12.500h.01M9.500 8.500h.01M14.200 8.200h.01")
    val tab = Glyph("M4 8a2.500 2.500 0 0 1 2.500-2.500h11A2.500 2.500 0 0 1 20 8v8a2.500 2.500 0 0 1-2.500 2.500h-11A2.500 2.500 0 0 1 4 16zM11.500 5.500V10H20")
    val boxes = Glyph("M12 3.800l7.300 4.100v8.200L12 20.200l-7.300-4.100V7.900zM4.700 7.900L12 12l7.300-4.100M12 12v8.200")
    val wrench = Glyph("M20.47 8.63a1.27 1.27 0 0 1 -1.8 0l-1.05 -1.05a1.27 1.27 0 0 1 0 -1.79l2.39 -2.39a0.04 0.04 0 0 0 -0.01 -0.06C18.45 2.67 16.46 3.01 15.19 4.27c-1.21 1.2 -1.28 3.01 -0.84 4.59a1.27 1.27 0 0 1 -0.36 1.27l-8.11 7.54a1.91 1.91 0 1 0 2.7 2.7l7.6 -8.12a1.27 1.27 0 0 1 1.25 -0.36c1.57 0.42 3.35 0.34 4.55 -0.84c1.29 -1.27 1.57 -3.51 0.94 -4.8a0.04 0.04 0 0 0 -0.06 -0.01z")
    val spark = Glyph("M11 4.500l1.700 4.800L17.500 11l-4.800 1.700L11 17.500l-1.700-4.800L4.500 11l4.800-1.700zM18 15.500v4M16 17.500h4")
    val key = Glyph("M14.700 4.200a5.100 5.100 0 1 0 0 10.200 5.100 5.100 0 1 0 0-10.200zM11 13l-6.500 6.500M6.800 17.200l2.200 2.200M15.800 8.200h.01")
    val rights = Glyph("M4.500 7.500l1.600 1.600 2.800-3.200M4.500 16l1.600 1.600 2.800-3.200M12.500 8h7M12.500 16.500h7")
    val info = Glyph("M12 4a8 8 0 1 0 0 16 8 8 0 1 0 0-16zM12 11.500v4.500M12 8.200h.01")
    val back = Glyph("M15 5l-7 7 7 7")
    val forward = Glyph("M9 5l7 7-7 7")
    val down = Glyph("M6 9.5l6 6 6-6")
    val up = Glyph("M6 14.500l6-6 6 6")
    val reload = Glyph("M19.5 12a7.5 7.5 0 1 1-2.2-5.3L19.5 9M19.5 4.5V9H15")
    val close = Glyph("M6.5 6.5l11 11M17.5 6.5l-11 11")
    val plus = Glyph("M12 5.5v13M5.5 12h13")
    val minus = Glyph("M5.5 12h13")
    val check = Glyph("M5 12.5l4.5 4.5L19 7.5")
    val more = Glyph("M5.5 10.6a1.4 1.4 0 1 0 0 2.8 1.4 1.4 0 1 0 0-2.8zM12 10.6a1.4 1.4 0 1 0 0 2.8 1.4 1.4 0 1 0 0-2.8zM18.5 10.6a1.4 1.4 0 1 0 0 2.8 1.4 1.4 0 1 0 0-2.8z", filled = true)
    val sidebar = Glyph("M6.5 4.5h11a2.5 2.5 0 0 1 2.5 2.5v10a2.5 2.5 0 0 1-2.5 2.5h-11A2.5 2.5 0 0 1 4 17V7a2.5 2.5 0 0 1 2.5-2.5zM9.5 4.5v15")
    val search = Glyph("M11 4.5a6.5 6.5 0 1 0 0 13 6.5 6.5 0 1 0 0-13zM15.8 15.8L20 20")
    val globe = Glyph("M12 4a8 8 0 1 0 0 16 8 8 0 1 0 0-16zM4 12h16M12 4c2.4 2.3 3.4 5 3.4 8s-1 5.700-3.400 8c-2.400-2.300-3.400-5-3.400-8S9.600 6.300 12 4z")
    val lock = Glyph("M7.500 11h9a1.500 1.500 0 0 1 1.500 1.500v5a1.500 1.500 0 0 1-1.500 1.500h-9A1.500 1.500 0 0 1 6 17.500v-5A1.500 1.500 0 0 1 7.500 11zM8.500 11V8.500a3.500 3.500 0 0 1 7 0V11")
    val pin = Glyph("M9 4.500h6l-.7 5.500 2.700 3v1.500H7V13l2.700-3L9 4.500zM12 14.500V20")
    val star = Glyph("M12 4.200l2.400 4.900 5.400.8-3.900 3.800.9 5.400-4.800-2.600-4.800 2.600.9-5.400-3.900-3.800 5.400-.8L12 4.200z")
    val folder = Glyph("M4 8a2 2 0 0 1 2-2h3.300l2 2.200H18a2 2 0 0 1 2 2V16.500a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V8z")
    val split = Glyph("M6 5h12a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM12 5v14")
    val stack = Glyph("M6 5h12a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM4 12h16")
    val grid = Glyph("M6 5h12a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM12 5v14M4 12h16")
    val clock = Glyph("M12 4.200a7.800 7.800 0 1 0 0 15.600 7.800 7.800 0 1 0 0-15.600zM12 7.800V12l2.800 1.800")
    val download = Glyph("M12 4.500v10M7.800 10.500l4.200 4.200 4.200-4.200M5 19h14")
    val book = Glyph("M7 4.500h10v15l-5-3.600-5 3.600v-15z")
    val share = Glyph("M12 14.500v-10M8.200 8L12 4.200 15.800 8M6.500 11.500H6a1 1 0 0 0-1 1V18.500a1 1 0 0 0 1 1h12a1 1 0 0 0 1-1v-6a1 1 0 0 0-1-1h-.5")
    val keys = Glyph("M5.5 7h13A1.5 1.5 0 0 1 20 8.5v7a1.500 1.500 0 0 1-1.500 1.500h-13A1.500 1.500 0 0 1 4 15.500v-7A1.500 1.500 0 0 1 5.500 7zM7.500 10.300h.01M10.500 10.300h.01M13.500 10.300h.01M16.500 10.300h.01M8.500 13.700h7")
    val gear = Glyph("M5 8h7M17 8h2M5 16h2M12 16h7M14.500 5.800a2.200 2.200 0 1 0 0 4.400 2.200 2.200 0 1 0 0-4.400zM9.500 13.800a2.200 2.200 0 1 0 0 4.400 2.200 2.200 0 1 0 0-4.400z")
    val puzzle = Glyph("M10 5.500a2 2 0 0 1 4 0V7h3a1.500 1.500 0 0 1 1.500 1.500V11H17a2 2 0 0 0 0 4h1.500v2.500A1.500 1.500 0 0 1 17 19H7a1.500 1.500 0 0 1-1.500-1.500V8.500A1.500 1.500 0 0 1 7 7h3V5.500z")
    val shield = Glyph("M12 4l6.500 2.300v5c0 4-2.600 7-6.500 8.700-3.900-1.700-6.500-4.700-6.500-8.700v-5L12 4z")
    val sync = Glyph("M5 10.500a7.200 7.200 0 0 1 13-2.200M18.500 4.500v4h-4M19 13.500a7.200 7.200 0 0 1-13 2.200M5.500 19.500v-4h4")
    val qr = Glyph("M5 5h5v5H5zM14 5h5v5h-5zM5 14h5v5H5zM14 14h2v2h-2zM18.500 14v2.500M14 18.500h2.500M18.500 18.500h.5")
    val moon = Glyph("M19 14.200A7.500 7.500 0 0 1 9.800 5a7.500 7.500 0 1 0 9.200 9.200z")
    val brush = Glyph("M18.800 5.200c-3 .8-7.300 4.200-9 7.300l1.700 1.700c3.100-1.700 6.500-6 7.300-9zM9 13.500c-2 0-3 1.200-3.200 2.700-.1 1-.6 1.700-1.300 2.300 2.300.8 6 .3 6-2.700")
    val eye = Glyph("M3.500 12S6.500 6.500 12 6.500 20.500 12 20.500 12 17.500 17.500 12 17.500 3.500 12 3.500 12zM12 9.700a2.300 2.300 0 1 0 0 4.600 2.300 2.300 0 1 0 0-4.600z")
    val expand = Glyph("M14 5h5v5M19 5l-6 6M10 19H5v-5M5 19l6-6")
    val grip = Glyph("M19 10.500L10.500 19M19 15.500L15.500 19")
    val cover = Glyph("M4 9V6.500A1.500 1.500 0 0 1 5.500 5H8M16 5h2.500A1.500 1.500 0 0 1 20 6.500V9M20 15v2.500a1.500 1.500 0 0 1-1.500 1.500H16M8 19H5.500A1.500 1.500 0 0 1 4 17.500V15M9 9.500h6v5H9z")
    val rotate = Glyph("M4.500 12A7.500 7.500 0 0 1 17.300 6.700L19.500 9M19.500 4.500V9H15M19.500 12A7.500 7.500 0 0 1 6.700 17.300L4.500 15M4.500 19.500V15H9")
    val cast = Glyph("M4 9V7.500A1.500 1.500 0 0 1 5.500 6h13A1.500 1.500 0 0 1 20 7.500v9a1.500 1.500 0 0 1-1.500 1.500H14M4 12a6 6 0 0 1 6 6M4 15a3 3 0 0 1 3 3M4.100 17.900h.01")
    val captions = Glyph("M5.500 5.500h13A1.500 1.500 0 0 1 20 7v10a1.500 1.500 0 0 1-1.500 1.500h-13A1.500 1.500 0 0 1 4 17V7a1.500 1.500 0 0 1 1.500-1.500zM7 14.500h6M15.500 14.500H17M7 11h2M11.500 11H17")
    val pip = Glyph("M10 18.500H5.500A1.500 1.500 0 0 1 4 17V7a1.500 1.500 0 0 1 1.500-1.500h13A1.500 1.500 0 0 1 20 7v3.500M14 13.500h5.500a1 1 0 0 1 1 1V18a1 1 0 0 1-1 1H14a1 1 0 0 1-1-1v-3.500a1 1 0 0 1 1-1z")
    val play = Glyph("M8 5.500v13l10.500-6.500L8 5.500z", filled = true)
    val pause = Glyph("M7.500 5.500h3v13h-3zM13.500 5.500h3v13h-3z", filled = true)
    val next = Glyph("M6 6v12l8.500-6L6 6zM16 6h2v12h-2z", filled = true)
    val prev = Glyph("M18 6v12l-8.500-6L18 6zM6 6h2v12H6z", filled = true)
    val sound = Glyph("M5 10v4h3l4 3.500v-11L8 10H5zM15.500 9.500a3.500 3.500 0 0 1 0 5M17.800 7.200a6.800 6.800 0 0 1 0 9.600")
    val mute = Glyph("M5 10v4h3l4 3.500v-11L8 10H5zM16 10l4 4M20 10l-4 4")
    val twin = Glyph("M9.500 8.500H18a1.500 1.500 0 0 1 1.500 1.500v8.500a1.500 1.500 0 0 1-1.500 1.500H9.500A1.500 1.500 0 0 1 8 18.500V10a1.500 1.500 0 0 1 1.500-1.500zM5.200 15.200A1.200 1.200 0 0 1 4.500 14V6.500a2 2 0 0 1 2-2H14a1.200 1.200 0 0 1 1.200.700M13.750 11.500v5.500M11 14.250h5.500")
    val copy = Glyph("M9.500 8.500h8a1 1 0 0 1 1 1v8.500a1 1 0 0 1-1 1h-8a1 1 0 0 1-1-1V9.500a1 1 0 0 1 1-1zM15.500 8.500V6a1 1 0 0 0-1-1H6.500a1 1 0 0 0-1 1v8.500a1 1 0 0 0 1 1h2")
    val card = Glyph("M5.500 6h13A1.500 1.500 0 0 1 20 7.500v9a1.500 1.500 0 0 1-1.500 1.500h-13A1.500 1.500 0 0 1 4 16.500v-9A1.500 1.500 0 0 1 5.500 6zM4 10h16M7.500 14.500h3")
    val house = Glyph("M12 20.500c-3.800-3.900-6-7-6-10a6 6 0 0 1 12 0c0 3-2.200 6.100-6 10zM12 12.800a2.300 2.300 0 1 0 0-4.600 2.300 2.300 0 0 0 0 4.600z")
    val edit = Glyph("M5 19l.9-3.800L15.500 5.600a1.500 1.500 0 0 1 2.100 0l.8.8a1.500 1.500 0 0 1 0 2.100L8.800 18.100 5 19z")
    val trash = Glyph("M5 7h14M9.500 7V5h5v2M7 7l.8 12h8.400L17 7")
    val phone = Glyph("M8.500 4h7A1.500 1.500 0 0 1 17 5.500v13a1.500 1.500 0 0 1-1.500 1.500h-7A1.500 1.500 0 0 1 7 18.500v-13A1.500 1.500 0 0 1 8.500 4zM11 17.500h2")
    val mask = Glyph("M4 9c3-1.500 5-1 8 .5C15 8 17 7.500 20 9c0 5-2 7.500-4.500 7.500-1.800 0-2.500-1.500-3.500-1.500s-1.700 1.500-3.500 1.500C6 16.500 4 14 4 9z")
    val route = Glyph("M6.500 5a2 2 0 1 0 0 4 2 2 0 1 0 0-4zM17.500 15a2 2 0 1 0 0 4 2 2 0 1 0 0-4zM8.500 7H15a3 3 0 0 1 0 6H9a2 2 0 0 0 0 4h6.500")
    val image = Glyph("M6 5h12a2 2 0 0 1 2 2v10a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2V7a2 2 0 0 1 2-2zM4.500 16.500L9.500 12l3.500 3 2.500-2 4 3.500M15 8.500h.01")
    val text = Glyph("M5 6.500h14M12 6.500V18.500")
    val rss = Glyph("M6 5.500A12.500 12.500 0 0 1 18.500 18M6 11a7 7 0 0 1 7 7M6.800 17.200h.01")
    val menu = Glyph("M5 7h14M5 12h14M5 17h14")
    val translate = Glyph("M4.500 6.500h9M9 4.500v2M12 6.500c-.8 3.500-3.300 6.300-6.800 8M6.500 9.500c1.200 2.300 3 4 5.500 5M12.300 19.500l4-10 4 10M13.700 16.300h5.200")
    val film = Glyph("M6 5.500h12a2 2 0 0 1 2 2v9a2 2 0 0 1-2 2H6a2 2 0 0 1-2-2v-9a2 2 0 0 1 2-2zM10.200 9.300v5.400l4.600-2.700-4.600-2.700z")
    val photos = Glyph("M8.500 4.500h9a2 2 0 0 1 2 2v9M6.500 7.500h8a2 2 0 0 1 2 2v8a2 2 0 0 1-2 2h-8a2 2 0 0 1-2-2v-8a2 2 0 0 1 2-2zM4.800 17l3.400-3.500 2.800 2.700 2-1.700 3.200 2.800")
    val speak = Glyph("M5 14.500V12a7 7 0 0 1 14 0v2.500M5 13.500h1.500a1 1 0 0 1 1 1V18a1 1 0 0 1-1 1H6a1 1 0 0 1-1-1v-4.500zM19 13.500h-1.500a1 1 0 0 0-1 1V18a1 1 0 0 0 1 1h.5a1 1 0 0 0 1-1v-4.500z")
    val memo = Glyph("M6.500 4.500h11A1.500 1.500 0 0 1 19 6v8l-5 5.500H6.500A1.500 1.500 0 0 1 5 18V6a1.500 1.500 0 0 1 1.500-1.500zM14 19.300v-3.800a1.500 1.500 0 0 1 1.500-1.500H19M8.500 8.500h7M8.500 12h4")
    val capture = Glyph("M4.500 8.500v-2a2 2 0 0 1 2-2h2M15.500 4.500h2a2 2 0 0 1 2 2v2M19.500 15.500v2a2 2 0 0 1-2 2h-2M8.500 19.500h-2a2 2 0 0 1-2-2v-2M12 8.800a3.200 3.200 0 1 0 0 6.400 3.200 3.200 0 1 0 0-6.400z")
    val print = Glyph("M7.500 9V4.500h9V9M7.500 16H6a2 2 0 0 1-2-2v-3a2 2 0 0 1 2-2h12a2 2 0 0 1 2 2v3a2 2 0 0 1-2 2h-1.500M7.500 13.500h9v6h-9v-6z")
    val sort = Glyph("M4.500 7h15M7.500 12h9M10.500 17h3")
    val bell = Glyph("M6.500 16.500h11l-1.300-2V10.500a4.200 4.200 0 0 0-8.400 0v4l-1.300 2zM10.300 19a1.900 1.900 0 0 0 3.400 0M12 4.500v1.800")
    val ease = Glyph("M12 4.300a1.500 1.500 0 1 0 0 3a1.500 1.500 0 1 0 0-3zM5.500 9.500l6.500 1.500l6.500-1.500M12 11v3.500M12 14.500l-3 5M12 14.500l3 5")
    val hand = Glyph("M6 4.500h12a1.500 1.500 0 0 1 1.500 1.500v12a1.500 1.500 0 0 1-1.500 1.500H6A1.500 1.500 0 0 1 4.500 18V6A1.500 1.500 0 0 1 6 4.500zM4.500 11h15M12 13.500v3.500M10 15.200l2 2l2-2")
    val save = Glyph("M6.500 4.500h11v15L12 16l-5.500 3.500z")
    val file = Glyph("M7.500 4.500h6L18 9v9a1.500 1.500 0 0 1-1.500 1.500h-9A1.500 1.500 0 0 1 6 18V6a1.500 1.500 0 0 1 1.500-1.500zM13.500 4.500V9H18M9 13.200h6M9 16h4")
    val desktop = Glyph("M5.500 5h13A1.500 1.500 0 0 1 20 6.500v8a1.500 1.500 0 0 1-1.500 1.500h-13A1.500 1.500 0 0 1 4 14.500v-8A1.500 1.500 0 0 1 5.500 5zM9 19.500h6M12 16v3.500")
    val top = Glyph("M6 5h12M12 19.500V9M7.500 13.200L12 8.700l4.500 4.500")
    val bottom = Glyph("M6 19h12M12 4.500V15M7.500 10.800L12 15.300l4.500-4.500")
    val sweep = Glyph("M6 5h12a1.500 1.500 0 0 1 1.500 1.500v11A1.500 1.500 0 0 1 18 19H6a1.500 1.500 0 0 1-1.500-1.500v-11A1.500 1.500 0 0 1 6 5zM9.500 9.500l5 5M14.500 9.500l-5 5")
    val mic = Glyph("M12 4a2.500 2.500 0 0 1 2.500 2.500v5a2.500 2.500 0 0 1-5 0v-5A2.500 2.500 0 0 1 12 4zM6.500 11.500a5.500 5.500 0 0 0 11 0M12 17v3")
    val out = Glyph("M13 5h6v6M19 5l-8 8M17 14v3.500a1.500 1.500 0 0 1-1.500 1.500h-9A1.500 1.500 0 0 1 5 17.500v-9A1.500 1.500 0 0 1 6.500 7H10")
    val code = Glyph("M8.500 7.500L4 12l4.500 4.500M15.500 7.500L20 12l-4.500 4.500M13.300 5.500l-2.600 13")
    val sun = Glyph("M12 8a4 4 0 1 0 0 8 4 4 0 1 0 0-8zM12 3.500v1.500M12 19v1.500M3.500 12H5M19 12h1.500M6 6l1.100 1.100M16.900 16.900L18 18M18 6l-1.100 1.100M7.100 16.900L6 18")
    val drop = Glyph("M12 4.200c3 3.400 5.500 6.200 5.500 9.300a5.500 5.500 0 0 1-11 0c0-3.100 2.500-5.900 5.500-9.300z")
    val size = Glyph("M4 18L8.500 6.500 13 18M5.500 14.200h6M14.500 18l2.800-7 2.700 7M15.400 15.700h3.800")
    val fill = Glyph("M7.500 15.500v-8h8M7.500 7.500l9.500 9.500")
    val swap = Glyph("M4.500 8.500h14M15 5l3.500 3.500L15 12M19.500 15.500h-14M9 12l-3.500 3.500L9 19")
    val even = Glyph("M12 4.500v15M9 12H3.500M6.500 9.500L9 12l-2.500 2.500M15 12h5.500M17.500 9.500L15 12l2.500 2.500")
    val repeat = Glyph("M7 7.500h9.500a2.500 2.500 0 0 1 2.500 2.500v1.500M9.500 5L7 7.500 9.500 10M17 16.500H7.500A2.500 2.500 0 0 1 5 14v-1.500M14.500 19l2.500-2.500-2.500-2.500")
    val link = Glyph("M10.200 13.800a3.600 3.600 0 0 0 5.100 0l2.900-2.900a3.600 3.600 0 0 0-5.100-5.100l-1.300 1.300M13.800 10.200a3.600 3.600 0 0 0-5.100 0l-2.900 2.900a3.600 3.600 0 0 0 5.100 5.100l1.300-1.300")
    val home = Glyph("M5 11l7-6 7 6v7.500a.5.5 0 0 1-.5.5h-13a.5.5 0 0 1-.5-.5V11z")
}

@Composable
fun Icon(glyph: Glyph, tint: Color, size: Dp = 22.dp, label: String? = null, modifier: Modifier = Modifier, weight: Float = 1.7f) {
    Canvas((if (label != null) modifier.semantics { contentDescription = label } else modifier).size(size)) {
        scale(this.size.width / 24f, pivot = androidx.compose.ui.geometry.Offset.Zero) {
            if (glyph.filled) drawPath(glyph.path, tint) else drawPath(glyph.path, tint, style = Stroke(weight, cap = StrokeCap.Round, join = StrokeJoin.Round))
        }
    }
}

/** 젠의 스페이스 아이콘. 512칸 기준 그림이에요. */
object ZenIcons {
    @Volatile private var all: Map<String, Glyph>? = null
    fun load(context: Context): Map<String, Glyph> = all ?: context.resources.openRawResource(R.raw.zen_icons).bufferedReader().useLines { lines ->
        lines.filter { '\t' in it }.associate { it.substringBefore('\t') to Glyph(it.substringAfter('\t'), filled = true) }
    }.also { all = it }

    fun url(name: String) = "chrome://browser/skin/zen-icons/selectable/$name.svg"
    fun name(url: String) = url.takeIf { it.startsWith("chrome://") }?.substringAfterLast('/')?.removeSuffix(".svg")
}

@Composable
fun ZenIcon(glyph: Glyph, tint: Color, size: Dp, modifier: Modifier = Modifier) {
    Canvas(modifier.size(size)) { scale(this.size.width / 512f, pivot = androidx.compose.ui.geometry.Offset.Zero) { drawPath(glyph.path, tint) } }
}

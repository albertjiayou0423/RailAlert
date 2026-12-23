package cn.railalert

import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

object Panel {
    val black = Color(0xff0d0d0d)
    val white = Color.White
    val cyan = Color(0xff00b0f0)
    val green = Color(0xff00b050)
    val amber = Color(0xffffc000)
    val red = Color(0xffff0000)
    val blue = Color(0xff0070c0)
    val rule = Color(0xffa0a0a0)
    val inset = Color(0xff16232b)
    val ink = Color.Black
    val face = FontFamily.SansSerif
    val number = FontFamily.Monospace
    val strong = FontWeight.Bold
    val label = 16.sp
    val small = 13.sp
    val gap = 12.dp
    val line = 1.dp
    val lamp = 8.dp
    val control = 48.dp
    const val pulseMs = 840
    const val switchMs = 160
    // Logical drawing surface. Fit each run to its cell, including font scaling.
    const val width = 628f
    const val height = 356f
    const val portraitHeight = 920f
    const val portraitWidth = 460f
    const val left = 188f
    const val header = 64f
    const val timerBottom = 138f
    const val rail = 4f
    const val title = 47f
    const val digits = 58f
    const val metric = 30f
}

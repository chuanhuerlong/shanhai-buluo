package com.shanhai.tribe.core.render

import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.text.AnnotatedString
import androidx.compose.ui.text.TextMeasurer
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.drawText
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.TextUnit

/**
 * 在世界坐标系（withWorld 变换内）按世界单位字号居中绘制文字，
 * 文字随视口缩放保持与场景的相对比例一致。
 */
fun DrawScope.drawWorldText(
    tm: TextMeasurer,
    text: String,
    cx: Float,
    y: Float,
    sizeWorld: TextUnit,
    color: Color,
    bold: Boolean = false
) {
    val layout = tm.measure(
        AnnotatedString(text),
        TextStyle(color = color, fontSize = sizeWorld, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    )
    drawText(layout, topLeft = Offset(cx - layout.size.width / 2f, y))
}

/**
 * 带半透明深色底衬的世界文字：先画圆角衬底（含安全内边距）再画文字，
 * 保证叠加在场景贴图上的标签始终可读。
 */
fun DrawScope.drawWorldTextBacked(
    tm: TextMeasurer,
    text: String,
    cx: Float,
    y: Float,
    sizeWorld: TextUnit,
    color: Color,
    bold: Boolean = false,
    backing: Color = Color(0x99000000),
    padX: Float = 6f,
    padY: Float = 3f,
    corner: Float = 5f
) {
    val layout = tm.measure(
        AnnotatedString(text),
        TextStyle(color = color, fontSize = sizeWorld, fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal)
    )
    val w = layout.size.width + padX * 2f
    val h = layout.size.height + padY * 2f
    drawRoundRect(
        backing,
        topLeft = Offset(cx - w / 2f, y - padY),
        size = Size(w, h),
        cornerRadius = CornerRadius(corner, corner)
    )
    drawText(layout, topLeft = Offset(cx - layout.size.width / 2f, y))
}

package com.shanhai.tribe.core.render

import androidx.compose.ui.geometry.Offset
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

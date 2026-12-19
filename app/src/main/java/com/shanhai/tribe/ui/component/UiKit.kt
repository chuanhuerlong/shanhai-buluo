package com.shanhai.tribe.ui.component

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.ui.theme.C
import kotlinx.coroutines.launch

/**
 * 控件规范（美术包 UI-控件与布局.md）：
 * 按钮 = 贴图框 + 文字居中；按下缩放 0.96 + 亮度降低；禁用灰度 60% 不可点；
 * 血条/进度条按比例裁剪宽度显示（clipRect），不缩放填充色。
 */

/** 禁用灰度滤镜（饱和度 0） */
val uiGrayFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0f) })

/** 底槽暗化滤镜（饱和度 25%） */
val uiDimFilter = ColorFilter.colorMatrix(ColorMatrix().apply { setToSaturation(0.25f) })

/** 规范文字样式：宣纸色 + 深木描边 */
fun uiTextStyle(fontSize: TextUnit, color: Color, bold: Boolean = true): TextStyle = TextStyle(
    color = color,
    fontSize = fontSize,
    fontWeight = if (bold) FontWeight.Bold else FontWeight.Normal,
    shadow = Shadow(C.INK, Offset.Zero, 2f)
)

enum class UiBtnStyle(val art: String) {
    PRIMARY("btn_primary"), SECONDARY("btn_secondary"), ROUND("btn_round")
}

@Composable
fun UiButton(
    text: String,
    style: UiBtnStyle = UiBtnStyle.PRIMARY,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    width: Dp? = null,
    height: Dp = 48.dp,
    fontSize: TextUnit = 16.sp
) {
    val bmp = ArtAssets.ui(LocalContext.current, style.art)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .let { if (width != null) it.width(width) else it }
            .height(height)
            .graphicsLayer {
                val s = if (pressed && enabled) 0.96f else 1f
                scaleX = s
                scaleY = s
            }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            Image(
                bitmap = bmp, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
                colorFilter = if (enabled) null else uiGrayFilter,
                alpha = if (enabled) 1f else 0.6f
            )
        } else {
            Box(
                Modifier.fillMaxSize().background(
                    if (style == UiBtnStyle.PRIMARY) C.GOLD else C.JADE,
                    RoundedCornerShape(12.dp)
                )
            )
        }
        if (pressed && enabled) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.18f)))
        }
        Text(
            text,
            style = uiTextStyle(fontSize, if (enabled) C.TEXT else C.TEXT_DIM, true),
            textAlign = TextAlign.Center
        )
    }
}

/** 圆形按钮（ui_btn_round + 居中文字） */
@Composable
fun RoundButton(
    text: String,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    fontSize: TextUnit = 14.sp
) = UiButton(text, UiBtnStyle.ROUND, enabled, onClick, modifier.size(size), height = size, fontSize = fontSize)

/** 圆形按钮（ui_btn_round + 图标，图标缺失时回退文字） */
@Composable
fun RoundIconButton(
    iconId: String,
    fallbackText: String,
    contentDescription: String? = null,
    enabled: Boolean = true,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    size: Dp = 48.dp,
    iconSize: Dp = 22.dp
) {
    val frame = ArtAssets.ui(LocalContext.current, "btn_round")
    val icon = ArtAssets.icon(LocalContext.current, iconId)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .size(size)
            .graphicsLayer {
                val s = if (pressed && enabled) 0.96f else 1f
                scaleX = s
                scaleY = s
            }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (frame != null) {
            Image(
                bitmap = frame, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
                colorFilter = if (enabled) null else uiGrayFilter,
                alpha = if (enabled) 1f else 0.6f
            )
        } else {
            Box(Modifier.fillMaxSize().background(C.PANEL_LIGHT, CircleShape))
        }
        if (pressed && enabled) {
            Box(Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.18f), CircleShape))
        }
        if (icon != null) {
            Image(
                bitmap = icon, contentDescription = contentDescription, modifier = Modifier.size(iconSize),
                colorFilter = if (enabled) null else uiGrayFilter,
                alpha = if (enabled) 1f else 0.6f
            )
        } else {
            Text(fallbackText, style = uiTextStyle(14.sp, if (enabled) C.TEXT else C.TEXT_DIM, true))
        }
    }
}

/** 面板（ui_panel 贴图背景 + 内边距） */
@Composable
fun UiPanel(
    modifier: Modifier = Modifier,
    padding: Dp = 16.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val img = ArtAssets.ui(LocalContext.current, "panel")
    Box(modifier) {
        // matchParentSize：背景贴合 Box 实际尺寸，不参与 Box 测量，避免把面板撑成整屏
        if (img != null) {
            Image(bitmap = img, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        } else {
            Box(Modifier.matchParentSize().background(C.PANEL, RoundedCornerShape(12.dp)))
        }
        Column(Modifier.fillMaxWidth().padding(padding), content = content)
    }
}

/** 卡框（ui_card 贴图背景） */
@Composable
fun UiCard(
    modifier: Modifier = Modifier,
    padding: Dp = 10.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val img = ArtAssets.ui(LocalContext.current, "card")
    Box(modifier) {
        if (img != null) {
            Image(bitmap = img, contentDescription = null, modifier = Modifier.matchParentSize(), contentScale = ContentScale.FillBounds)
        } else {
            Box(Modifier.matchParentSize().background(C.PANEL, RoundedCornerShape(12.dp)))
        }
        Column(Modifier.fillMaxWidth().padding(padding), content = content)
    }
}

enum class UiBarKind(val art: String, val fallback: Color) {
    HP("hp_bar", C.HP),
    PROGRESS("progress_bar", C.GOLD)
}

/** 条形控件：贴图作底槽，填充按比例裁剪宽度显示（不缩放填充色） */
@Composable
fun UiBar(
    ratio: Float,
    kind: UiBarKind = UiBarKind.PROGRESS,
    modifier: Modifier = Modifier,
    height: Dp = 14.dp
) {
    val img = ArtAssets.ui(LocalContext.current, kind.art)
    Canvas(modifier.fillMaxWidth().height(height)) {
        val r = ratio.coerceIn(0f, 1f)
        val w = size.width.toInt()
        val h = size.height.toInt()
        if (img != null) {
            drawImage(
                img, dstOffset = IntOffset.Zero, dstSize = IntSize(w, h),
                alpha = 0.4f, colorFilter = uiDimFilter
            )
            clipRect(0f, 0f, size.width * r, size.height) {
                drawImage(img, dstOffset = IntOffset.Zero, dstSize = IntSize(w, h))
            }
        } else {
            drawRoundRect(C.HP_BG, cornerRadius = CornerRadius(size.height / 2f))
            clipRect(0f, 0f, size.width * r, size.height) {
                drawRoundRect(kind.fallback, cornerRadius = CornerRadius(size.height / 2f))
            }
        }
    }
}

/** 世界坐标条形控件（战斗/基地画布内使用），与 [UiBar] 相同的裁剪填充规则 */
fun DrawScope.drawUiBarWorld(
    img: ImageBitmap?,
    cx: Float,
    top: Float,
    w: Float,
    h: Float,
    ratio: Float
) {
    val r = ratio.coerceIn(0f, 1f)
    val left = cx - w / 2f
    if (img != null) {
        withTransform({
            translate(left, top)
            scale(w / img.width, h / img.height, Offset.Zero)
        }) {
            drawImage(img, alpha = 0.4f, colorFilter = uiDimFilter)
        }
        clipRect(left, top, left + w * r, top + h) {
            withTransform({
                translate(left, top)
                scale(w / img.width, h / img.height, Offset.Zero)
            }) {
                drawImage(img)
            }
        }
    } else {
        drawRect(C.HP_BG, topLeft = Offset(left, top), size = Size(w, h))
        drawRect(C.HP, topLeft = Offset(left, top), size = Size(w * r, h))
    }
}

/** 三星徽章（ui_stars）+ 星级数字，锁定态灰度 */
@Composable
fun StarsBadge(stars: Int, locked: Boolean = false, modifier: Modifier = Modifier, height: Dp = 22.dp) {
    val img = ArtAssets.ui(LocalContext.current, "stars")
    val aspect = img?.let { it.width / it.height.toFloat() } ?: 1.25f
    Box(modifier.height(height).aspectRatio(aspect), contentAlignment = Alignment.Center) {
        if (img != null) {
            Image(
                bitmap = img, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.FillBounds,
                colorFilter = if (locked) uiGrayFilter else null,
                alpha = if (locked) 0.55f else 1f
            )
        } else {
            Text(
                if (locked) "☆☆☆" else "★".repeat(stars.coerceIn(0, 3)),
                color = C.GOLD, fontSize = 12.sp, textAlign = TextAlign.Center
            )
        }
        Text("${stars.coerceIn(0, 3)}/3", style = uiTextStyle(10.sp, C.TEXT, true))
    }
}

/** 资源图标（缺失时回退色点） */
@Composable
fun ResIcon(
    id: String,
    contentDescription: String? = null,
    modifier: Modifier = Modifier,
    size: Dp = 16.dp,
    dimmed: Boolean = false
) {
    val bmp = ArtAssets.icon(LocalContext.current, id)
    if (bmp != null) {
        Image(
            bitmap = bmp, contentDescription = contentDescription, modifier = modifier.size(size),
            colorFilter = if (dimmed) uiGrayFilter else null,
            alpha = if (dimmed) 0.6f else 1f
        )
    } else {
        Box(modifier.size(size).background(C.GOLD, CircleShape))
    }
}

/** 消耗/奖励行：图标 + 数字，不足时数字变朱红 */
@Composable
fun CostRow(cost: Resources, affordable: Boolean = true, iconSize: Dp = 14.dp, textSize: TextUnit = 12.sp) {
    Row {
        if (cost.jade > 0) {
            ResIcon("lingyu", "灵玉", size = iconSize)
            Text(
                "${cost.jade}",
                color = if (affordable) C.TEXT else C.RED,
                fontSize = textSize, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 2.dp, end = 6.dp)
            )
        }
        if (cost.wood > 0) {
            ResIcon("lingmu", "灵木", size = iconSize)
            Text(
                "${cost.wood}",
                color = if (affordable) C.TEXT else C.RED,
                fontSize = textSize, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 2.dp, end = 6.dp)
            )
        }
        if (cost.dew > 0) {
            ResIcon("linglu", "灵露", size = iconSize)
            Text(
                "${cost.dew}",
                color = if (affordable) C.TEXT else C.RED,
                fontSize = textSize, fontWeight = FontWeight.Bold,
                modifier = Modifier.padding(start = 2.dp, end = 6.dp)
            )
        }
    }
}

/** 资源缺口描述（用于不足提示） */
fun gapStr(have: Resources, cost: Resources): String {
    val g = Resources(
        (cost.jade - have.jade).coerceAtLeast(0),
        (cost.wood - have.wood).coerceAtLeast(0),
        (cost.dew - have.dew).coerceAtLeast(0)
    )
    return buildString {
        if (g.jade > 0) append("玉${g.jade} ")
        if (g.wood > 0) append("木${g.wood} ")
        if (g.dew > 0) append("露${g.dew}")
    }.trim()
}

/** 资源不足抖动：返回 (当前偏移值, 触发函数)，配合 graphicsLayer { translationX } 使用 */
@Composable
fun rememberShake(): Pair<Float, () -> Unit> {
    val offset = remember { Animatable(0f) }
    val scope = rememberCoroutineScope()
    val trigger: () -> Unit = {
        scope.launch {
            offset.animateTo(6f, tween(40))
            repeat(3) {
                offset.animateTo(-6f, tween(60))
                offset.animateTo(6f, tween(60))
            }
            offset.animateTo(0f, tween(40))
        }
    }
    return offset.value to trigger
}

/** 异兽星级（icon_xingji 图标 ×n） */
@Composable
fun StarIcons(count: Int, size: Dp = 10.dp) {
    Row {
        repeat(count.coerceIn(0, 3)) {
            ResIcon("xingji", "星", size = size, modifier = Modifier.padding(end = 1.dp))
        }
    }
}

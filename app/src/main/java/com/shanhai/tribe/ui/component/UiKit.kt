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
import androidx.compose.foundation.layout.BoxWithConstraints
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
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.rememberTextMeasurer
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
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
import kotlin.math.roundToInt

/**
 * 控件规范（美术包 UI-控件与布局.md）：
 * 按钮 = 九宫格贴图框 + 文字安全区居中；按下缩放 0.96 + 亮度降低；禁用灰度 60% 不可点；
 * 血条/进度条按比例裁剪宽度显示（clipRect），不缩放填充色；
 * 全部控件框禁止 FillBounds 硬拉伸：角块保持源像素原样，边单向拉伸，中心填充。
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

/** 叠加在贴图上的文字底衬：半透明深色圆角 + 安全内边距（先衬后字，z 序保证文字在上） */
fun Modifier.textBacking(alpha: Float = 0.6f, corner: Int = 6, padH: Int = 6, padV: Int = 2): Modifier =
    this.background(Color.Black.copy(alpha = alpha), RoundedCornerShape(corner.dp))
        .padding(horizontal = padH.dp, vertical = padV.dp)

// ---------------- 九宫格（NineSlice） ----------------

/** 九宫格切割边距（源像素）：左 / 上 / 右 / 下 */
class NineSlice(val l: Int, val t: Int, val r: Int, val b: Int)

/** 主/次按钮 525×291：左右 90、上下 70 */
val SLICE_BTN = NineSlice(90, 70, 90, 70)

/** 圆形按钮 497×474：四边 80 */
val SLICE_ROUND = NineSlice(80, 80, 80, 80)

/** 面板 500×403：左右 70、上下 60 */
val SLICE_PANEL = NineSlice(70, 60, 70, 60)

/** 卡框 442×514：四边 60 */
val SLICE_CARD = NineSlice(60, 60, 60, 60)

/** 资源条 527×192：左右 70、上下 50 */
val SLICE_RESBAR = NineSlice(70, 50, 70, 50)

/** 血条/进度条 530×177：左右 60、上下 40 */
val SLICE_BAR = NineSlice(60, 40, 60, 40)

/** 按贴图名取九宫格边距 */
fun uiSlice(art: String): NineSlice = when (art) {
    "btn_primary", "btn_secondary" -> SLICE_BTN
    "btn_round" -> SLICE_ROUND
    "panel" -> SLICE_PANEL
    "card" -> SLICE_CARD
    "resource_bar" -> SLICE_RESBAR
    "hp_bar", "progress_bar" -> SLICE_BAR
    else -> NineSlice(0, 0, 0, 0)
}

/**
 * 九宫格绘制：4 角保持源像素原样，4 边沿对应方向拉伸，中心填充。
 * 切割边距随目标尺寸整体缩放（统一系数 s）：
 *  - 角块高度不超过目标高的 35%（切边距过大的贴图不会被角块吃掉）；
 *  - 中心区宽度至少保留 12.5%（圆钮/细条不被压碎）。
 */
fun DrawScope.drawNineSlice(
    img: ImageBitmap,
    slice: NineSlice,
    dstW: Float = size.width,
    dstH: Float = size.height,
    alpha: Float = 1f,
    colorFilter: ColorFilter? = null
) {
    val sw = img.width
    val sh = img.height
    if (dstW <= 0f || dstH <= 0f) return
    // 边距非法或图过小时退回整图拉伸
    if (slice.l + slice.r + slice.t + slice.b == 0 || sw <= slice.l + slice.r || sh <= slice.t + slice.b) {
        drawImage(
            img, dstOffset = IntOffset.Zero,
            dstSize = IntSize(dstW.roundToInt(), dstH.roundToInt()),
            alpha = alpha, colorFilter = colorFilter
        )
        return
    }
    val l = slice.l.toFloat(); val t = slice.t.toFloat()
    val r = slice.r.toFloat(); val b = slice.b.toFloat()
    val s = minOf(
        1f,
        dstW * 0.875f / (l + r),
        dstH * 0.35f / maxOf(t, b)
    )
    val cl = l * s; val ct = t * s; val cr = r * s; val cb = b * s
    val cw = dstW - cl - cr; val ch = dstH - ct - cb
    // 边界取整后再取差，避免相邻块出现 1px 缝隙/重叠
    val xs = intArrayOf(0, cl.roundToInt(), (cl + cw).roundToInt(), dstW.roundToInt())
    val ys = intArrayOf(0, ct.roundToInt(), (ct + ch).roundToInt(), dstH.roundToInt())
    val srcXs = intArrayOf(0, slice.l, sw - slice.r, sw)
    val srcYs = intArrayOf(0, slice.t, sh - slice.b, sh)
    for (row in 0..2) for (col in 0..2) {
        val dw = xs[col + 1] - xs[col]
        val dh = ys[row + 1] - ys[row]
        val ssw = srcXs[col + 1] - srcXs[col]
        val ssh = srcYs[row + 1] - srcYs[row]
        if (dw <= 0 || dh <= 0 || ssw <= 0 || ssh <= 0) continue
        drawImage(
            img,
            srcOffset = IntOffset(srcXs[col], srcYs[row]),
            srcSize = IntSize(ssw, ssh),
            dstOffset = IntOffset(xs[col], ys[row]),
            dstSize = IntSize(dw, dh),
            alpha = alpha, colorFilter = colorFilter
        )
    }
}

/** 九宫格贴图控件：替代 Image + FillBounds 的硬拉伸 */
@Composable
fun NineSliceImage(
    img: ImageBitmap,
    slice: NineSlice,
    modifier: Modifier = Modifier,
    alpha: Float = 1f,
    colorFilter: ColorFilter? = null
) {
    Canvas(modifier) { drawNineSlice(img, slice, alpha = alpha, colorFilter = colorFilter) }
}

// ---------------- 按钮 ----------------

enum class UiBtnStyle(val art: String) {
    PRIMARY("btn_primary"), SECONDARY("btn_secondary"), ROUND("btn_round")
}

/** 按钮文字：水平内边距 = 宽的 18%（两侧），垂直 = 高的 22%（上下），单行，超出自动缩字号；半透明底衬保证叠贴图可读 */
@Composable
private fun ButtonLabel(
    text: String,
    enabled: Boolean,
    fontSize: TextUnit,
    minFontSize: TextUnit = 7.sp
) {
    val style = uiTextStyle(fontSize, if (enabled) C.TEXT else C.TEXT_DIM, true)
    BoxWithConstraints(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        val density = LocalDensity.current
        val measurer = rememberTextMeasurer()
        val availW = with(density) { maxWidth.toPx() * 0.64f }
        val availH = with(density) { maxHeight.toPx() * 0.56f }
        val fs = remember(text, fontSize, enabled, availW, availH) {
            var f = fontSize
            var m = measurer.measure(text, style.copy(fontSize = f), maxLines = 1, softWrap = false)
            while (f.value > minFontSize.value && (m.size.width > availW || m.size.height > availH)) {
                f = f * 0.9f
                m = measurer.measure(text, style.copy(fontSize = f), maxLines = 1, softWrap = false)
            }
            f
        }
        Box(Modifier.fillMaxWidth(0.64f), contentAlignment = Alignment.Center) {
            Text(
                text,
                style = style.copy(fontSize = fs),
                maxLines = 1,
                softWrap = false,
                overflow = TextOverflow.Clip,
                textAlign = TextAlign.Center,
                modifier = Modifier.textBacking(alpha = 0.55f, corner = 6, padH = 6, padV = 1)
            )
        }
    }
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
    fontSize: TextUnit = 16.sp,
    /** true 时严格按 height（详情页等比缩放用，不被最小高度撑爆） */
    exactHeight: Boolean = false
) {
    // 按钮最小高度：主 52dp / 次 44dp（圆形按钮不限），过小调用点自动放大
    val minH = when (style) {
        UiBtnStyle.PRIMARY -> 52.dp
        UiBtnStyle.SECONDARY -> 44.dp
        UiBtnStyle.ROUND -> 0.dp
    }
    val bmp = ArtAssets.ui(LocalContext.current, style.art)
    val interaction = remember { MutableInteractionSource() }
    val pressed by interaction.collectIsPressedAsState()
    Box(
        modifier
            .let { if (width != null) it.width(width) else it }
            .height(if (exactHeight) height else maxOf(height, minH))
            .graphicsLayer {
                val s = if (pressed && enabled) 0.96f else 1f
                scaleX = s
                scaleY = s
            }
            .clickable(enabled = enabled, interactionSource = interaction, indication = null, onClick = onClick),
        contentAlignment = Alignment.Center
    ) {
        if (bmp != null) {
            NineSliceImage(
                bmp,
                uiSlice(style.art),
                Modifier.fillMaxSize(),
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
            Box(
                Modifier.fillMaxSize().background(
                    Color.Black.copy(alpha = 0.18f),
                    if (style == UiBtnStyle.ROUND) CircleShape else RoundedCornerShape(12.dp)
                )
            )
        }
        ButtonLabel(text, enabled, fontSize)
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
            NineSliceImage(
                frame, SLICE_ROUND, Modifier.fillMaxSize(),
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
            Text(
                fallbackText,
                style = uiTextStyle(14.sp, if (enabled) C.TEXT else C.TEXT_DIM, true),
                modifier = Modifier.textBacking(alpha = 0.55f, corner = 4, padH = 4, padV = 1)
            )
        }
    }
}

// ---------------- 面板 / 卡框 ----------------

/** 面板（ui_panel 九宫格背景 + 内边距：水平 24dp / 垂直 20dp） */
@Composable
fun UiPanel(
    modifier: Modifier = Modifier,
    paddingH: Dp = 24.dp,
    paddingV: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val img = ArtAssets.ui(LocalContext.current, "panel")
    Box(modifier) {
        // matchParentSize：背景贴合 Box 实际尺寸，不参与 Box 测量，避免把面板撑成整屏
        if (img != null) {
            NineSliceImage(img, SLICE_PANEL, Modifier.matchParentSize())
        } else {
            Box(Modifier.matchParentSize().background(C.PANEL, RoundedCornerShape(12.dp)))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = paddingH, vertical = paddingV), content = content)
    }
}

/** 卡框（ui_card 九宫格背景 + 内边距：水平 24dp / 垂直 20dp）；锁宽高比 0.86（贴图 442:514），不许任意拉伸 */
@Composable
fun UiCard(
    modifier: Modifier = Modifier,
    paddingH: Dp = 24.dp,
    paddingV: Dp = 20.dp,
    content: @Composable ColumnScope.() -> Unit
) {
    val img = ArtAssets.ui(LocalContext.current, "card")
    Box(modifier.aspectRatio(0.86f)) {
        if (img != null) {
            NineSliceImage(img, SLICE_CARD, Modifier.matchParentSize())
        } else {
            Box(Modifier.matchParentSize().background(C.PANEL, RoundedCornerShape(12.dp)))
        }
        Column(Modifier.fillMaxWidth().padding(horizontal = paddingH, vertical = paddingV), content = content)
    }
}

// ---------------- 条形控件 ----------------

enum class UiBarKind(val art: String, val fallback: Color) {
    HP("hp_bar", C.HP),
    PROGRESS("progress_bar", C.GOLD)
}

/** 条形控件：九宫格贴图作底槽，填充按比例裁剪宽度显示（不缩放填充色） */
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
        if (img != null) {
            val slice = uiSlice(kind.art)
            drawNineSlice(img, slice, alpha = 0.4f, colorFilter = uiDimFilter)
            clipRect(0f, 0f, size.width * r, size.height) {
                drawNineSlice(img, slice)
            }
        } else {
            drawRoundRect(C.HP_BG, cornerRadius = CornerRadius(size.height / 2f))
            clipRect(0f, 0f, size.width * r, size.height) {
                drawRoundRect(kind.fallback, cornerRadius = CornerRadius(size.height / 2f))
            }
        }
    }
}

/** 世界坐标条形控件（战斗/基地画布内使用），与 [UiBar] 相同的九宫格 + 裁剪填充规则 */
fun DrawScope.drawUiBarWorld(
    img: ImageBitmap?,
    cx: Float,
    top: Float,
    w: Float,
    h: Float,
    ratio: Float,
    slice: NineSlice = SLICE_BAR
) {
    val r = ratio.coerceIn(0f, 1f)
    val left = cx - w / 2f
    if (img != null) {
        withTransform({ translate(left, top) }) {
            drawNineSlice(img, slice, dstW = w, dstH = h, alpha = 0.4f, colorFilter = uiDimFilter)
            clipRect(0f, 0f, w * r, h) {
                drawNineSlice(img, slice, dstW = w, dstH = h)
            }
        }
    } else {
        drawRect(C.HP_BG, topLeft = Offset(left, top), size = Size(w, h))
        drawRect(C.HP, topLeft = Offset(left, top), size = Size(w * r, h))
    }
}

// ---------------- 徽章 / 图标 / 资源行 ----------------

/** 三星徽章（ui_stars）+ 星级数字，锁定态灰度；宽高比贴源图，不拉伸 */
@Composable
fun StarsBadge(stars: Int, locked: Boolean = false, modifier: Modifier = Modifier, height: Dp = 22.dp) {
    val img = ArtAssets.ui(LocalContext.current, "stars")
    val aspect = img?.let { it.width / it.height.toFloat() } ?: 1.25f
    Box(modifier.height(height).aspectRatio(aspect), contentAlignment = Alignment.Center) {
        if (img != null) {
            Image(
                bitmap = img, contentDescription = null, modifier = Modifier.fillMaxSize(),
                contentScale = ContentScale.Fit,
                colorFilter = if (locked) uiGrayFilter else null,
                alpha = if (locked) 0.55f else 1f
            )
        } else {
            Text(
                if (locked) "☆☆☆" else "★".repeat(stars.coerceIn(0, 3)),
                color = C.GOLD, fontSize = 12.sp, textAlign = TextAlign.Center
            )
        }
        Text(
            "${stars.coerceIn(0, 3)}/3",
            style = uiTextStyle(10.sp, C.TEXT, true),
            modifier = Modifier.textBacking(alpha = 0.55f, corner = 4, padH = 4, padV = 1)
        )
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
        if (cost.crystal > 0) {
            Text(
                "仙晶${cost.crystal}",
                color = if (affordable) C.GOLD else C.RED,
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
        (cost.dew - have.dew).coerceAtLeast(0),
        (cost.crystal - have.crystal).coerceAtLeast(0)
    )
    return buildString {
        if (g.jade > 0) append("玉${g.jade} ")
        if (g.wood > 0) append("木${g.wood} ")
        if (g.dew > 0) append("露${g.dew} ")
        if (g.crystal > 0) append("仙晶${g.crystal}")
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

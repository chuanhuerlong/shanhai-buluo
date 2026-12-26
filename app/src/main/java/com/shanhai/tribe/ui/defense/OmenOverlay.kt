package com.shanhai.tribe.ui.defense

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.DefenseConfig.Festival
import com.shanhai.tribe.core.config.DefenseConfig.OmenBuildingEffect
import com.shanhai.tribe.core.config.DefenseConfig.OmenEdge
import com.shanhai.tribe.core.config.DefenseConfig.OmenKind
import com.shanhai.tribe.core.config.DefenseConfig.QuakePattern
import com.shanhai.tribe.core.config.OmenArtAssets
import com.shanhai.tribe.ui.ArtAssets
import com.shanhai.tribe.core.engine.DefenseClock
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.theme.C
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * 兽潮征兆全屏 overlay（AppRoot 层，任意页面可见，不拦截触摸、不显示倒计时）：
 * - 环境段（T-15 在线分钟起数秒）：阴天变暗 + 节日差异化色调/粒子/建筑特效，淡入淡出；
 * - 地震段（T-5 在线分钟起至发动）：变体色调转淡保留，根容器间歇抖屏
 *   （偏移由 [quakeOffset] 计算、作用于 AppRoot 根容器），抖幅与节奏按节日分级
 *   （元宵轻、重阳中、中元强、除夕脚步震动最强）。
 * 全部表现参数在 DefenseConfig.Festival 字段中（色调/粒子/边缘/建筑特效/抖屏），
 * 本文件只负责按参数程序化绘制；设计与后期素材清单见 docs/兽潮征兆设计.md。
 * 文案只写现象，不写还剩多少分钟。
 */
@Composable
fun OmenOverlay(store: GameStore) {
    val omen = store.omen ?: return
    store.frame // 逐帧重组驱动粒子与淡入淡出
    val now = System.currentTimeMillis()
    val festival = omen.festival
    val env = omen.phase == DefenseClock.OmenPhase.ENV
    // 环境段淡入 1 秒、淡出最后 2 秒（按累计在线时钟，暂停时冻结）；地震段保持淡色调
    val envT = store.currentOnlineMs() - omen.phaseStartOnlineMs
    val alpha = if (env) {
        val dur = festival.omenEnvDurationMs
        when {
            envT < 1000 -> envT / 1000f
            envT > dur - 2000 -> ((dur - envT) / 2000f).coerceIn(0f, 1f)
            else -> 1f
        }
    } else {
        0.55f
    }
    if (alpha <= 0f) return
    // 环境段进度 0..1：驱动中秋月晕转红、中元灯火熄灭、冬至霜冻爬升等渐变；
    // 地震段视为已完成渐变（progress=1）
    val progress = if (env) {
        (envT.toFloat() / festival.omenEnvDurationMs).coerceIn(0f, 1f)
    } else {
        1f
    }
    // 征兆素材包：优先贴图绘制，缺任一关键素材回退程序化（见 OmenArtAssets.useArt）
    val context = LocalContext.current
    val art = remember(festival.id) {
        val slots = OmenArtAssets.SLOTS[festival.id].orEmpty() + OmenArtAssets.SLOTS["common"].orEmpty()
        val loaded = slots.mapValues { (_, file) -> ArtAssets.omen(context, file) }
        val available = loaded.filterValues { it != null }.map { slots[it.key]!! }.toSet()
        val commonOk = festival.omenBuildingEffect == OmenBuildingEffect.NONE ||
            OmenArtAssets.SLOTS["common"].orEmpty().values.all { it in available }
        if (commonOk && OmenArtAssets.useArt(festival.id, available)) {
            loaded.filterValues { it != null }.mapValues { it.value!! }
        } else {
            emptyMap()
        }
    }
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawOmen(festival, alpha, progress, now, art)
        }
        Surface(
            modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 96.dp),
            shape = RoundedCornerShape(16.dp),
            color = Color(0xB31A1210)
        ) {
            Text(
                if (env) festival.omenCaption else festival.quakeCaption,
                color = C.GOLD,
                fontSize = 15.sp,
                modifier = Modifier.padding(horizontal = 18.dp, vertical = 8.dp)
            )
        }
    }
}

/**
 * 地震抖屏偏移（像素）：间歇爆发期内抖动、爆发尾部衰减，平静期与非地震段为零。
 * 幅度取 Festival.quakeAmplitudeDp（元宵轻/重阳中/中元强/除夕最强），
 * 节奏取 Festival.quakePattern：除夕为年兽脚步节律（周期性重踏峰值、纵向为主），
 * 中元为不规则抽动，重阳为低频轰鸣，其余均匀抖动。
 */
fun quakeOffset(store: GameStore, density: Float): IntOffset {
    val omen = store.omen ?: return IntOffset.Zero
    val now = System.currentTimeMillis()
    val onlineMs = store.currentOnlineMs()
    if (!DefenseClock.quakeBurstActive(omen, onlineMs)) return IntOffset.Zero
    val festival = omen.festival
    val tInBurst = (onlineMs - omen.phaseStartOnlineMs) % DefenseConfig.QUAKE_PERIOD_MS
    val burst = festival.quakeBurstMs
    val decay = 1f - 0.6f * (tInBurst.toFloat() / burst)
    val amp = festival.quakeAmplitudeDp * density * decay
    val t = now / 1000.0
    val (x, y) = when (festival.quakePattern) {
        QuakePattern.FOOTSTEP -> {
            // 年兽脚印：约 0.85 秒一踏，峰值陡峭、踏间近乎平静，纵向为主
            val step = max(sin(2 * PI * t / 0.85), 0.0).pow(3)
            val fx = (sin(t * 61.0) * 0.35) * amp * (0.25 + 0.75 * step)
            val fy = (step - 0.35) * amp * 1.15 + sin(t * 53.0) * amp * 0.12
            fx to fy
        }
        QuakePattern.IRREGULAR -> {
            // 中元抽动：每 120ms 换一档强度，忽强忽弱
            val bucket = (now / 120).toInt()
            val gain = 0.35 + 0.85 * hash(bucket * 7 + 41)
            val fx = (sin(t * 57.0) + 0.7 * sin(t * 97.0)) / 1.7 * amp * gain
            val fy = (cos(t * 67.0) + 0.6 * sin(t * 83.0)) / 1.6 * amp * 0.8 * gain
            fx to fy
        }
        QuakePattern.RUMBLE -> {
            // 重阳落石轰鸣：低频大幅、纵向偏重
            val fx = (sin(t * 23.0) + 0.5 * sin(t * 41.0)) / 1.5 * amp
            val fy = (cos(t * 29.0) + 0.5 * sin(t * 47.0)) / 1.5 * amp * 0.9
            fx to fy
        }
        QuakePattern.STEADY -> {
            val fx = (sin(t * 47.0) + 0.6 * sin(t * 83.0)) / 1.6 * amp
            val fy = (cos(t * 59.0) + 0.6 * sin(t * 71.0)) / 1.6 * amp * 0.7
            fx to fy
        }
    }
    return IntOffset(x.toInt(), y.toInt())
}

// ---------------- 粒子与色调 ----------------

/** 确定性伪随机：同 seed 同布局，逐帧只随时间动 */
private fun hash(seed: Int): Float {
    var x = seed * 1103515245 + 12345
    x = x xor (x ushr 13)
    x *= 1274126177
    x = x xor (x ushr 16)
    return (x and 0xFFFFFF) / 0x1000000.toFloat()
}

private fun DrawScope.drawOmen(festival: Festival, alpha: Float, progress: Float, now: Long, art: Map<String, ImageBitmap> = emptyMap()) {
    val w = size.width
    val h = size.height
    val t = now / 1000f
    val tint = Color(festival.omenTintArgb)
    val particleColor = Color(festival.omenParticleColorArgb)
    val secondary = Color(festival.omenSecondaryColorArgb)
    val count = festival.omenParticleCount
    // 通用基底：阴天变暗 + 节日色调 overlay
    drawRect(Color(0xFF0A0E18).copy(alpha = festival.omenDarkness * alpha))
    drawRect(tint.copy(alpha = festival.omenTintAlpha * alpha))
    if (art.isNotEmpty()) {
        drawOmenSprites(festival, alpha, progress, t, art)
        drawBuildingEffect(festival, alpha, progress, t, art)
        drawEdgeEffect(festival, alpha, progress, t, art)
        return
    }
    when (festival.omenKind) {
        OmenKind.LANTERN -> {
            // 元宵：暖红夜色，灯笼摇曳（横向摆动+忽明忽暗）+ 火星上飘
            for (i in 0 until count) {
                val sway = sin(t * (1.1f + hash(i) * 0.9f) + i * 1.7f) * 22f
                val cx = hash(i * 3 + 1) * w + sway
                val cy = h * (0.15f + 0.7f * hash(i * 3 + 2)) + cos(t * 1.3f + i) * 8f
                val flicker = 0.45f + 0.55f * (0.5f + 0.5f * sin(t * (2f + hash(i) * 3f) + i * 1.7f))
                val r = (26f + 46f * hash(i * 3 + 3)) * flicker
                drawCircle(
                    Brush.radialGradient(
                        listOf(particleColor.copy(alpha = 0.50f * flicker * alpha), Color.Transparent),
                        center = Offset(cx, cy), radius = r
                    ),
                    radius = r, center = Offset(cx, cy)
                )
                // 灯笼本体：竖椭圆 + 上下沿
                drawOval(
                    secondary.copy(alpha = 0.85f * flicker * alpha),
                    topLeft = Offset(cx - 9f, cy - 13f), size = Size(18f, 26f)
                )
                drawLine(
                    particleColor.copy(alpha = 0.8f * flicker * alpha),
                    Offset(cx - 7f, cy - 13f), Offset(cx + 7f, cy - 13f), strokeWidth = 3f
                )
                drawLine(
                    particleColor.copy(alpha = 0.8f * flicker * alpha),
                    Offset(cx, cy + 13f), Offset(cx + sway * 0.2f, cy + 26f), strokeWidth = 2f
                )
            }
            // 火星：自灯笼区上飘的小亮点
            for (i in 0 until 40) {
                val rise = (hash(i + 5000) + t * (0.05f + 0.06f * hash(i + 5100))) % 1f
                val cx = hash(i + 5200) * w + sin(t * 2.2f + i * 2.4f) * 18f
                val cy = h * (0.95f - rise * 0.8f)
                val tw = 0.4f + 0.6f * (0.5f + 0.5f * sin(t * 6f + i * 3.1f))
                drawCircle(secondary.copy(alpha = 0.8f * tw * alpha), 1.8f + 1.6f * hash(i + 5300), Offset(cx, cy))
            }
        }
        OmenKind.MIST_FIRE -> {
            // 清明：青灰雾带 + 幽火 + 纸灰飘落
            drawMistBands(secondary, alpha, t, seedBase = 100)
            drawGhostFires(particleColor, alpha, t, seedBase = 200, count = 18)
            for (i in 0 until count) {
                val speed = 26f + 44f * hash(i + 5400)
                val x = (hash(i + 5500) * (w + 80f) + t * 34f) % (w + 80f) - 40f +
                    sin(t * 1.4f + i * 1.9f) * 26f
                val y = (hash(i + 5600) * h + t * speed) % (h + 24f) - 12f
                val s = 3f + 5f * hash(i + 5700)
                val rot = sin(t * (1f + hash(i + 5800)) + i) * s
                // 纸灰：灰白小片，翻转时横向压扁
                drawOval(
                    Color(0xFFD8DCD8).copy(alpha = (0.30f + 0.45f * hash(i + 5900)) * alpha),
                    topLeft = Offset(x - abs(rot) / 2, y - s / 4),
                    size = Size(abs(rot).coerceAtLeast(1.2f), s / 2)
                )
            }
        }
        OmenKind.RAIN -> {
            // 端午：墨绿雨幕 + 地面水纹扩散 + 蛇影游地
            for (i in 0 until count) {
                val speed = 620f + 420f * hash(i + 300)
                val x = (hash(i + 400) * (w + 200f) + t * 130f) % (w + 200f) - 100f
                val y = (hash(i + 500) * h + t * speed) % (h + 60f) - 30f
                drawLine(
                    particleColor.copy(alpha = 0.45f * alpha),
                    Offset(x, y), Offset(x - 9f, y + 30f), strokeWidth = 2f
                )
            }
            drawMistBands(secondary, alpha * 0.8f, t, seedBase = 600, lowOnly = true)
            // 水纹：底部椭圆环周期扩散淡出
            for (i in 0 until 16) {
                val phase = (hash(i + 6000) + t * 0.45f) % 1f
                val cx = hash(i + 6100) * w
                val cy = h * (0.82f + 0.15f * hash(i + 6200))
                val rx = 12f + phase * 64f
                drawOval(
                    particleColor.copy(alpha = 0.40f * (1f - phase) * alpha),
                    topLeft = Offset(cx - rx, cy - rx * 0.22f),
                    size = Size(rx * 2, rx * 0.44f),
                    style = Stroke(width = 2f)
                )
            }
            // 蛇影：贴地游动的墨绿波浪链（头大尾细）
            val snakeY = h * 0.9f
            val headX = ((t * 90f) % (w + 520f)) - 260f
            for (seg in 0 until 26) {
                val sx = headX - seg * 17f
                if (sx < -30f || sx > w + 30f) continue
                val sy = snakeY + sin(t * 5.2f - seg * 0.55f) * 15f
                val r = 13f * (1f - seg / 30f)
                drawCircle(
                    Color(0xFF06150E).copy(alpha = 0.72f * alpha),
                    r, Offset(sx, sy)
                )
                if (seg == 0) {
                    // 蛇头双目幽光
                    drawCircle(secondary.copy(alpha = 0.9f * alpha), 2.4f, Offset(sx + 7f, sy - 4f))
                    drawCircle(secondary.copy(alpha = 0.9f * alpha), 2.4f, Offset(sx + 7f, sy + 4f))
                }
            }
        }
        OmenKind.STARLIGHT -> {
            // 七夕：深蓝星空 + 星尘闪烁 + 双星相向坠落
            for (i in 0 until count) {
                val cx = hash(i + 700) * w
                val cy = hash(i + 800) * h * 0.85f
                val tw = 0.5f + 0.5f * sin(t * (1.5f + hash(i + 900) * 4f) + i * 2.3f)
                val a = (0.25f + 0.75f * tw) * alpha
                val r = 1.6f + 2.6f * hash(i + 1000)
                drawCircle(particleColor.copy(alpha = a), r, Offset(cx, cy))
                if (tw > 0.82f) {
                    val arm = r * 4.5f
                    drawLine(particleColor.copy(alpha = a * 0.7f), Offset(cx - arm, cy), Offset(cx + arm, cy), 1.5f)
                    drawLine(particleColor.copy(alpha = a * 0.7f), Offset(cx, cy - arm), Offset(cx, cy + arm), 1.5f)
                }
            }
            // 星尘：缓降的细尘
            for (i in 0 until 60) {
                val fall = (hash(i + 6300) + t * 0.03f) % 1f
                val cx = hash(i + 6400) * w + sin(t * 0.8f + i) * 14f
                val cy = fall * h
                drawCircle(secondary.copy(alpha = 0.45f * alpha), 1.4f, Offset(cx, cy))
            }
            // 双星坠：两颗亮星自左右上空相向坠向中央，拖尾渐亮
            val cycle = (t % 6f) / 6f
            val ease = cycle * cycle
            for (side in 0..1) {
                val fromX = if (side == 0) w * 0.12f else w * 0.88f
                val fromY = h * 0.08f
                val toX = w * 0.5f + if (side == 0) -26f else 26f
                val toY = h * 0.46f
                val cx = fromX + (toX - fromX) * ease
                val cy = fromY + (toY - fromY) * ease
                val tailX = fromX + (toX - fromX) * (ease * 0.72f)
                val tailY = fromY + (toY - fromY) * (ease * 0.72f)
                drawLine(
                    Brush.linearGradient(
                        listOf(Color.Transparent, particleColor.copy(alpha = 0.75f * alpha)),
                        start = Offset(tailX, tailY), end = Offset(cx, cy)
                    ),
                    Offset(tailX, tailY), Offset(cx, cy), strokeWidth = 3.5f
                )
                val glowR = 34f * (0.7f + 0.5f * ease)
                drawCircle(
                    Brush.radialGradient(
                        listOf(particleColor.copy(alpha = 0.65f * alpha), Color.Transparent),
                        center = Offset(cx, cy), radius = glowR
                    ),
                    radius = glowR, center = Offset(cx, cy)
                )
                drawCircle(Color.White.copy(alpha = 0.95f * alpha), 4.5f, Offset(cx, cy))
            }
        }
        OmenKind.GHOST_GATE -> {
            // 中元（环境最强）：黑紫夜色 + 血月 + 鬼门剪影 + 鬼火 + 阴风横纹
            // 血月
            val moonX = w * 0.8f
            val moonY = h * 0.15f
            val haloR = h * 0.36f * (1f + 0.05f * sin(t * 1.2f))
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFFB01030).copy(alpha = 0.45f * alpha), Color.Transparent),
                    center = Offset(moonX, moonY), radius = haloR
                ),
                radius = haloR, center = Offset(moonX, moonY)
            )
            drawCircle(Color(0xFFD81F3C).copy(alpha = 0.92f * alpha), h * 0.085f, Offset(moonX, moonY))
            drawCircle(Color(0xFF7A0A20).copy(alpha = 0.55f * alpha), h * 0.06f, Offset(moonX - h * 0.03f, moonY - h * 0.02f))
            // 鬼门：中央地平线上的黑门剪影，门缝透出幽光、随进度张开
            val gateW = w * 0.20f
            val gateH = h * 0.52f
            val gateX = w * 0.5f - gateW / 2
            val gateY = h * 0.94f - gateH
            val pillarW = gateW * 0.14f
            val gateColor = Color(0xFF050208).copy(alpha = 0.88f * alpha)
            drawRect(gateColor, topLeft = Offset(gateX, gateY), size = Size(pillarW, gateH))
            drawRect(gateColor, topLeft = Offset(gateX + gateW - pillarW, gateY), size = Size(pillarW, gateH))
            // 门楣（双层，上层更宽）
            drawRect(
                gateColor,
                topLeft = Offset(gateX - gateW * 0.08f, gateY - gateH * 0.07f),
                size = Size(gateW * 1.16f, gateH * 0.09f)
            )
            drawRect(
                gateColor,
                topLeft = Offset(gateX - gateW * 0.03f, gateY + gateH * 0.10f),
                size = Size(gateW * 1.06f, gateH * 0.06f)
            )
            // 门内幽光：进度越深张开越宽
            val innerW = gateW - pillarW * 2
            val openW = innerW * (0.15f + 0.85f * progress)
            val innerX = w * 0.5f - openW / 2
            drawRect(
                Brush.verticalGradient(
                    listOf(
                        particleColor.copy(alpha = 0.10f * alpha),
                        particleColor.copy(alpha = 0.42f * alpha)
                    ),
                    startY = gateY, endY = h * 0.94f
                ),
                topLeft = Offset(innerX, gateY + gateH * 0.16f),
                size = Size(openW, gateH * 0.84f)
            )
            drawGhostFires(particleColor, alpha, t, seedBase = 1100, count = count * 2 / 3)
            drawGhostFires(secondary, alpha * 0.8f, t, seedBase = 1200, count = count / 3)
            // 阴风横纹
            for (i in 0 until 14) {
                val y = hash(i + 1300) * h
                val x = ((hash(i + 1400) * w + t * (260f + 200f * hash(i + 1500))) % (w + 360f)) - 180f
                val len = 120f + 160f * hash(i + 1600)
                drawLine(
                    Color(0xFFB8E8C8).copy(alpha = 0.20f * alpha),
                    Offset(x, y), Offset(x + len, y + 6f * sin(t * 3f + i)), strokeWidth = 3f
                )
            }
        }
        OmenKind.MOON -> {
            // 中秋：银白月光 → 月晕泛红（随环境进度转红）+ 桂花飘落
            val cx = w * 0.82f
            val cy = h * 0.16f
            val haloR = h * 0.34f * (1f + 0.05f * sin(t * 1.4f))
            val haloColor = lerpColor(Color(0xFFE8EEF8), Color(0xFFFF3B30), progress)
            drawCircle(
                Brush.radialGradient(
                    listOf(haloColor.copy(alpha = (0.30f + 0.18f * progress) * alpha), Color.Transparent),
                    center = Offset(cx, cy), radius = haloR
                ),
                radius = haloR, center = Offset(cx, cy)
            )
            // 月晕环
            drawCircle(
                haloColor.copy(alpha = (0.25f + 0.35f * progress) * alpha),
                h * 0.16f, Offset(cx, cy), style = Stroke(width = 3f)
            )
            val moonColor = lerpColor(Color(0xFFF4F6FF), Color(0xFFFFD9C4), progress)
            drawCircle(moonColor.copy(alpha = 0.94f * alpha), h * 0.085f, Offset(cx, cy))
            drawCircle(secondary.copy(alpha = 0.55f * progress * alpha), h * 0.085f, Offset(cx, cy))
            // 桂花：金黄小瓣飘落摇曳
            for (i in 0 until count) {
                val speed = 34f + 52f * hash(i + 6500)
                val x = (hash(i + 6600) * (w + 60f) + t * 26f) % (w + 60f) - 30f +
                    sin(t * 1.8f + i * 2.1f) * 24f
                val y = (hash(i + 6700) * h + t * speed) % (h + 20f) - 10f
                val s = 2.4f + 2.6f * hash(i + 6800)
                drawCircle(particleColor.copy(alpha = (0.45f + 0.5f * hash(i + 6900)) * alpha), s, Offset(x, y))
                drawCircle(particleColor.copy(alpha = 0.5f * alpha), s * 0.6f, Offset(x + s, y + s * 0.5f))
            }
        }
        OmenKind.MOUNTAIN_DUST -> {
            // 重阳：土黄山雾 + 落石尘 + 偶发落石 streak
            drawMistBands(secondary, alpha * 0.9f, t, seedBase = 1700)
            for (i in 0 until count) {
                val speed = 90f + 190f * hash(i + 1800)
                val x = hash(i + 1900) * w + sin(t * 0.9f + i) * 14f
                val y = (hash(i + 2000) * h + t * speed) % (h + 20f) - 10f
                drawCircle(
                    particleColor.copy(alpha = (0.25f + 0.5f * hash(i + 2100)) * alpha),
                    2f + 4f * hash(i + 2200), Offset(x, y)
                )
            }
            // 落石：快速坠落的石块带尘尾
            for (i in 0 until 7) {
                val cycle = (hash(i + 7000) + t * (0.16f + 0.1f * hash(i + 7100))) % 1f
                val x = hash(i + 7200) * w + cycle * 60f
                val y = -30f + cycle * (h + 60f)
                drawLine(
                    particleColor.copy(alpha = 0.35f * alpha),
                    Offset(x - 14f, y - 64f), Offset(x, y), strokeWidth = 5f
                )
                drawCircle(Color(0xFF6B543A).copy(alpha = 0.85f * alpha), 6f + 5f * hash(i + 7300), Offset(x, y))
            }
            for (i in 0 until 8) {
                val cx = hash(i + 2300) * w
                val cy = h * (0.86f + 0.1f * hash(i + 2400))
                val r = (60f + 90f * hash(i + 2500)) * (1f + 0.12f * sin(t * 1.1f + i * 2f))
                drawCircle(
                    Brush.radialGradient(
                        listOf(secondary.copy(alpha = 0.30f * alpha), Color.Transparent),
                        center = Offset(cx, cy), radius = r
                    ),
                    radius = r, center = Offset(cx, cy)
                )
            }
        }
        OmenKind.SNOW -> {
            // 冬至：冰蓝夜色 + 雪花斜飘（霜冻爬建筑见建筑特效/边缘）
            for (i in 0 until count) {
                val speed = 70f + 150f * hash(i + 2600)
                val x = (hash(i + 2700) * (w + 160f) + t * (60f + 90f * hash(i + 2800))) % (w + 160f) - 80f
                val y = (hash(i + 2900) * h + t * speed) % (h + 16f) - 8f
                val sway = sin(t * 2f + i * 1.3f) * 10f
                drawCircle(
                    particleColor.copy(alpha = (0.35f + 0.55f * hash(i + 3000)) * alpha),
                    1.8f + 3.4f * hash(i + 3100), Offset(x + sway, y)
                )
            }
        }
        OmenKind.RED_MIST -> {
            // 除夕：暗红夜色 + 红雾 + 远处鞭炮火光 + 脚步尘震
            drawMistBands(secondary, alpha, t, seedBase = 3200)
            // 远处鞭炮：地平线附近随机闪烁的火光团 + 火星溅射
            for (i in 0 until count) {
                val bucket = (t * 2.2f + hash(i + 7400) * 10f).toInt()
                val on = hash(bucket * 31 + i * 7) > 0.55f
                if (!on) continue
                val cx = hash(i + 7500) * w
                val cy = h * (0.68f + 0.2f * hash(i + 7600))
                val r = 18f + 42f * hash(bucket * 13 + i)
                drawCircle(
                    Brush.radialGradient(
                        listOf(particleColor.copy(alpha = 0.55f * alpha), Color.Transparent),
                        center = Offset(cx, cy), radius = r
                    ),
                    radius = r, center = Offset(cx, cy)
                )
                for (s in 0 until 5) {
                    val ang = hash(bucket * 17 + i * 5 + s) * 2f * PI.toFloat()
                    val dist = r * (0.4f + 0.7f * hash(bucket * 19 + s))
                    drawCircle(
                        secondary.copy(alpha = 0.85f * alpha), 2f,
                        Offset(cx + cos(ang) * dist, cy + sin(ang) * dist * 0.6f)
                    )
                }
            }
            // 脚步尘震：底部尘团随脚步节律脉动（与 FOOTSTEP 抖屏同周期）
            val step = max(sin(2 * PI * t / 0.85), 0.0).pow(3).toFloat()
            for (i in 0 until 10) {
                val cx = hash(i + 3300) * w
                val cy = h * (0.9f + 0.07f * hash(i + 3400))
                val r = (50f + 80f * hash(i + 3500)) * (0.85f + 0.35f * step)
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFF8A4A3A).copy(alpha = 0.32f * alpha * (0.55f + 0.45f * step)), Color.Transparent),
                        center = Offset(cx, cy), radius = r
                    ),
                    radius = r, center = Offset(cx, cy)
                )
            }
        }
    }
    // 建筑特效（overlay 近似，不取建筑坐标）
    drawBuildingEffect(festival, alpha, progress, t)
    // 屏幕边缘效果
    drawEdgeEffect(festival, alpha, progress, t)
}

/**
 * 建筑特效 overlay 近似：以画面下部「建筑灯火」点阵模拟基地灯火——
 * 元宵忽明忽暗、中元随进度接连熄灭、冬至建筑边缘结霜。
 * 后期有建筑坐标接入时可改为逐建筑绘制（见 docs/兽潮征兆设计.md 素材清单）。
 */
private fun DrawScope.drawBuildingEffect(festival: Festival, alpha: Float, progress: Float, t: Float, art: Map<String, ImageBitmap> = emptyMap()) {
    val w = size.width
    val h = size.height
    if (art.isNotEmpty() && festival.omenBuildingEffect != OmenBuildingEffect.NONE) {
        drawBuildingEffectSprites(festival, alpha, progress, t, art)
        return
    }
    when (festival.omenBuildingEffect) {
        OmenBuildingEffect.NONE -> Unit
        OmenBuildingEffect.LANTERN_FLICKER -> {
            for (i in 0 until 34) {
                val cx = (0.06f + 0.88f * hash(i + 8000)) * w
                val cy = h * (0.62f + 0.3f * hash(i + 8100))
                val flicker = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * (3f + hash(i + 8200) * 4f) + i * 2.9f))
                val r = 12f + 14f * flicker
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFFFFB03A).copy(alpha = 0.45f * flicker * alpha), Color.Transparent),
                        center = Offset(cx, cy), radius = r
                    ),
                    radius = r, center = Offset(cx, cy)
                )
                drawCircle(Color(0xFFFFE2A8).copy(alpha = 0.9f * flicker * alpha), 2.6f, Offset(cx, cy))
            }
        }
        OmenBuildingEffect.LIGHTS_OUT -> {
            // 灯火按各自阈值随进度接连熄灭；熄灭前最后一瞬 sputter 闪烁
            for (i in 0 until 34) {
                val cx = (0.06f + 0.88f * hash(i + 8000)) * w
                val cy = h * (0.62f + 0.3f * hash(i + 8100))
                val threshold = 0.15f + 0.75f * hash(i + 8300)
                val lit = when {
                    progress < threshold - 0.08f -> 1f
                    progress < threshold ->
                        if (sin(t * 26f + i * 5.1f) > 0f) 0.85f else 0.08f
                    else -> 0f
                }
                if (lit <= 0f) {
                    // 熄灭后的冷灰余烬点
                    drawCircle(Color(0xFF3A3F4A).copy(alpha = 0.5f * alpha), 2.2f, Offset(cx, cy))
                } else {
                    val r = 13f * lit
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color(0xFFFFB03A).copy(alpha = 0.45f * lit * alpha), Color.Transparent),
                            center = Offset(cx, cy), radius = r
                        ),
                        radius = r, center = Offset(cx, cy)
                    )
                    drawCircle(Color(0xFFFFE2A8).copy(alpha = 0.9f * lit * alpha), 2.6f, Offset(cx, cy))
                }
            }
        }
        OmenBuildingEffect.FROST_EDGE -> {
            // 霜冻爬建筑：下部霜斑随进度扩张 + 冰晶闪点
            val frost = Color(festival.omenSecondaryColorArgb)
            for (i in 0 until 22) {
                val cx = hash(i + 8400) * w
                val cy = h * (0.66f + 0.32f * hash(i + 8500))
                val r = (26f + 58f * hash(i + 8600)) * (0.35f + 0.65f * progress)
                drawCircle(
                    Brush.radialGradient(
                        listOf(frost.copy(alpha = 0.34f * progress * alpha), Color.Transparent),
                        center = Offset(cx, cy), radius = r
                    ),
                    radius = r, center = Offset(cx, cy)
                )
            }
            for (i in 0 until 46) {
                val cx = hash(i + 8700) * w
                val cy = h * (0.6f + 0.38f * hash(i + 8800))
                val tw = 0.5f + 0.5f * sin(t * (2f + hash(i + 8900) * 3f) + i * 1.3f)
                if (hash(i + 8950) > progress + 0.15f) continue
                drawCircle(Color.White.copy(alpha = 0.75f * tw * alpha), 1.8f, Offset(cx, cy))
            }
        }
    }
}

/** 屏幕边缘效果：黑雾侵蚀/霜冻爬升随进度加深，其余为静态压边 */
private fun DrawScope.drawEdgeEffect(festival: Festival, alpha: Float, progress: Float, t: Float, art: Map<String, ImageBitmap> = emptyMap()) {
    if (art.isNotEmpty() && festival.omenEdge == OmenEdge.FROST_CREEP && art["frost_edge"] != null) {
        drawSprite(art["frost_edge"]!!, size.width / 2, size.height / 2, size.width, size.height,
            (0.35f + 0.65f * progress) * alpha)
        return
    }
    when (festival.omenEdge) {
        OmenEdge.NONE -> Unit
        OmenEdge.MIST -> drawEdgeVignette(Color(festival.omenSecondaryColorArgb), 0.28f * alpha)
        OmenEdge.VIGNETTE_DARK -> drawEdgeVignette(Color(0xFF30060A), 0.75f * alpha)
        OmenEdge.BLACK_MIST_ERODE -> {
            // 黑雾自边缘向内侵蚀：深度与浓度随进度增长，边缘带呼吸涌动
            val breathe = 0.9f + 0.1f * sin(t * 0.9f)
            val depth = (0.55f + 0.75f * progress) * breathe
            drawEdgeVignette(Color.Black, 0.88f * alpha, depthScale = depth)
            // 侵蚀前锋的黑雾团
            val w = size.width
            val h = size.height
            for (i in 0 until 18) {
                val side = i % 4
                val along = hash(i + 9000)
                val inset = (0.04f + 0.16f * progress * hash(i + 9100)) * breathe
                val cx = when (side) {
                    0 -> w * inset
                    1 -> w * (1f - inset)
                    else -> along * w
                }
                val cy = when (side) {
                    2 -> h * inset * 1.4f
                    3 -> h * (1f - inset * 1.4f)
                    else -> along * h
                }
                val r = (46f + 80f * hash(i + 9200)) * (0.7f + 0.6f * progress)
                val mist = art["black_mist"]
                if (mist != null) {
                    drawSprite(mist, cx, cy, r * 2.4f, r * 2.4f, 0.85f * alpha)
                } else {
                    drawCircle(
                        Brush.radialGradient(
                            listOf(Color.Black.copy(alpha = 0.55f * alpha), Color.Transparent),
                            center = Offset(cx, cy), radius = r
                        ),
                        radius = r, center = Offset(cx, cy)
                    )
                }
            }
        }
        OmenEdge.FROST_CREEP -> {
            val depth = 0.5f + 0.8f * progress
            drawEdgeVignette(Color(festival.omenSecondaryColorArgb), 0.60f * alpha, depthScale = depth)
            // 边缘冰晶：沿四边闪烁的霜点，进度越深出现越多
            val w = size.width
            val h = size.height
            for (i in 0 until 70) {
                if (hash(i + 9300) > progress + 0.2f) continue
                val side = i % 4
                val along = hash(i + 9400)
                val inset = 0.015f + 0.09f * progress * hash(i + 9500)
                val cx = when (side) {
                    0 -> w * inset
                    1 -> w * (1f - inset)
                    else -> along * w
                }
                val cy = when (side) {
                    2 -> h * inset * 1.5f
                    3 -> h * (1f - inset * 1.5f)
                    else -> along * h
                }
                val tw = 0.5f + 0.5f * sin(t * (2.4f + hash(i + 9600) * 3f) + i * 2.2f)
                drawCircle(Color.White.copy(alpha = 0.8f * tw * alpha), 2f, Offset(cx, cy))
            }
        }
    }
}

private fun lerpColor(a: Color, b: Color, f: Float): Color {
    val k = f.coerceIn(0f, 1f)
    return Color(
        red = a.red + (b.red - a.red) * k,
        green = a.green + (b.green - a.green) * k,
        blue = a.blue + (b.blue - a.blue) * k,
        alpha = a.alpha + (b.alpha - a.alpha) * k
    )
}

/** 横向漂移雾带 */
private fun DrawScope.drawMistBands(color: Color, alpha: Float, t: Float, seedBase: Int, lowOnly: Boolean = false) {
    val w = size.width
    val h = size.height
    for (i in 0 until 7) {
        val bandH = h * (0.10f + 0.10f * hash(seedBase + i))
        val yBase = if (lowOnly) h * (0.62f + 0.3f * hash(seedBase + 50 + i))
        else h * hash(seedBase + 50 + i)
        val drift = sin(t * 0.25f + i * 1.9f) * w * 0.06f
        drawOval(
            Brush.horizontalGradient(
                listOf(Color.Transparent, color.copy(alpha = 0.30f * alpha), Color.Transparent)
            ),
            topLeft = Offset(-w * 0.2f + drift, yBase),
            size = Size(w * 1.4f, bandH)
        )
    }
}

/** 上浮摇曳的幽火/鬼火 */
private fun DrawScope.drawGhostFires(color: Color, alpha: Float, t: Float, seedBase: Int, count: Int) {
    val w = size.width
    val h = size.height
    for (i in 0 until count) {
        val rise = (hash(seedBase + i) + t * (0.02f + 0.03f * hash(seedBase + 100 + i))) % 1f
        val cx = hash(seedBase + 200 + i) * w + sin(t * 1.6f + i * 2.1f) * 26f
        val cy = h * (1f - rise * 0.92f)
        val flicker = 0.5f + 0.5f * sin(t * (3f + hash(seedBase + 300 + i) * 4f) + i * 2.7f)
        val r = (10f + 20f * hash(seedBase + 400 + i)) * (0.7f + 0.5f * flicker)
        drawCircle(
            Brush.radialGradient(
                listOf(color.copy(alpha = 0.55f * flicker * alpha), Color.Transparent),
                center = Offset(cx, cy), radius = r
            ),
            radius = r, center = Offset(cx, cy)
        )
        drawCircle(Color.White.copy(alpha = 0.65f * flicker * alpha), 2.6f, Offset(cx, cy))
    }
}

/** 四边压暗/结霜的边缘晕影；[depthScale] 控制侵蚀/爬升深度 */
private fun DrawScope.drawEdgeVignette(color: Color, alpha: Float, depthScale: Float = 1f) {
    val w = size.width
    val h = size.height
    val ex = w * 0.22f * depthScale
    val ey = h * 0.30f * depthScale
    drawRect(
        Brush.horizontalGradient(listOf(color.copy(alpha = alpha), Color.Transparent)),
        size = Size(ex, h)
    )
    drawRect(
        Brush.horizontalGradient(listOf(Color.Transparent, color.copy(alpha = alpha))),
        topLeft = Offset(w - ex, 0f), size = Size(ex, h)
    )
    drawRect(
        Brush.verticalGradient(listOf(color.copy(alpha = alpha), Color.Transparent)),
        size = Size(w, ey)
    )
    drawRect(
        Brush.verticalGradient(listOf(Color.Transparent, color.copy(alpha = alpha))),
        topLeft = Offset(0f, h - ey), size = Size(w, ey)
    )
}

// ---------------- 征兆素材包贴图绘制（缺素材回退上方程序化） ----------------

/** 居中绘制贴图：[cx]/[cy] 中心，[w]/[h] 目标尺寸，[alpha] 整体透明度，可选染色 */
private fun DrawScope.drawSprite(
    img: ImageBitmap, cx: Float, cy: Float, w: Float, h: Float,
    alpha: Float, tint: Color? = null, rotationDeg: Float = 0f
) {
    val dstOffset = IntOffset((cx - w / 2).toInt(), (cy - h / 2).toInt())
    val dstSize = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1))
    val filter = tint?.let { ColorFilter.tint(it) }
    if (rotationDeg == 0f) {
        drawImage(img, dstOffset = dstOffset, dstSize = dstSize, alpha = alpha.coerceIn(0f, 1f), colorFilter = filter)
    } else {
        withTransform({ rotate(rotationDeg, Offset(cx, cy)) }) {
            drawImage(img, dstOffset = dstOffset, dstSize = dstSize, alpha = alpha.coerceIn(0f, 1f), colorFilter = filter)
        }
    }
}

/** 序列帧横向拼条取一帧居中绘制 */
private fun DrawScope.drawStripFrame(
    img: ImageBitmap, slot: String, phase: Float,
    cx: Float, cy: Float, w: Float, h: Float, alpha: Float
) {
    val spec = OmenArtAssets.STRIPS[slot] ?: return
    val frame = OmenArtAssets.stripFrame(slot, phase)
    drawImage(
        img,
        srcOffset = IntOffset(frame * spec.second, 0),
        srcSize = IntSize(spec.second, spec.third),
        dstOffset = IntOffset((cx - w / 2).toInt(), (cy - h / 2).toInt()),
        dstSize = IntSize(w.toInt().coerceAtLeast(1), h.toInt().coerceAtLeast(1)),
        alpha = alpha.coerceIn(0f, 1f)
    )
}

/** 雾带贴图横向平铺漂移（素材可平铺） */
private fun DrawScope.drawMistSprite(img: ImageBitmap, alpha: Float, t: Float, seedBase: Int, lowOnly: Boolean = false) {
    val w = size.width
    val h = size.height
    for (i in 0 until 5) {
        val bandH = h * (0.16f + 0.12f * hash(seedBase + i))
        val bandW = bandH * 4f
        val yBase = if (lowOnly) h * (0.66f + 0.26f * hash(seedBase + 50 + i))
        else h * (0.08f + 0.8f * hash(seedBase + 50 + i))
        val drift = (sin(t * 0.22f + i * 1.9f) * 0.5f + 0.5f) * bandW
        var x = -bandW + drift
        while (x < w) {
            drawSprite(img, x + bandW / 2, yBase, bandW, bandH, 0.75f * alpha)
            x += bandW
        }
    }
}

private fun DrawScope.drawOmenSprites(
    festival: Festival, alpha: Float, progress: Float, t: Float,
    art: Map<String, ImageBitmap>
) {
    val w = size.width
    val h = size.height
    val count = festival.omenParticleCount
    val particleColor = Color(festival.omenParticleColorArgb)
    val secondary = Color(festival.omenSecondaryColorArgb)
    fun img(slot: String) = art[slot]
    when (festival.omenKind) {
        OmenKind.LANTERN -> {
            val lit = img("lantern_lit")!!; val dark = img("lantern_dark")!!; val spark = img("spark")!!
            for (i in 0 until count) {
                val sway = sin(t * (1.1f + hash(i) * 0.9f) + i * 1.7f) * 22f
                val cx = hash(i * 3 + 1) * w + sway
                val cy = h * (0.15f + 0.7f * hash(i * 3 + 2)) + cos(t * 1.3f + i) * 8f
                val flicker = 0.45f + 0.55f * (0.5f + 0.5f * sin(t * (2f + hash(i) * 3f) + i * 1.7f))
                val lh = 54f + 70f * hash(i * 3 + 3)
                drawSprite(if (flicker > 0.42f) lit else dark, cx, cy, lh * 0.8f, lh,
                    alpha * (0.45f + 0.55f * flicker), rotationDeg = sway * 0.12f)
            }
            for (i in 0 until 40) {
                val rise = (hash(i + 5000) + t * (0.05f + 0.06f * hash(i + 5100))) % 1f
                val cx = hash(i + 5200) * w + sin(t * 2.2f + i * 2.4f) * 18f
                val cy = h * (0.95f - rise * 0.8f)
                val tw = 0.4f + 0.6f * (0.5f + 0.5f * sin(t * 6f + i * 3.1f))
                val s = 10f + 14f * hash(i + 5300)
                drawSprite(spark, cx, cy, s, s, 0.85f * tw * alpha, tint = secondary)
            }
        }
        OmenKind.MIST_FIRE -> {
            drawMistSprite(img("mist_band")!!, alpha, t, seedBase = 100)
            val fire = img("ghost_fire")!!
            for (i in 0 until 18) {
                val rise = (hash(200 + i) + t * (0.02f + 0.03f * hash(300 + i))) % 1f
                val cx = hash(400 + i) * w + sin(t * 1.6f + i * 2.1f) * 26f
                val cy = h * (1f - rise * 0.92f)
                val flicker = 0.5f + 0.5f * sin(t * (3f + hash(500 + i) * 4f) + i * 2.7f)
                val s = (30f + 44f * hash(600 + i)) * (0.75f + 0.45f * flicker)
                drawSprite(fire, cx, cy, s, s, (0.35f + 0.6f * flicker) * alpha, tint = particleColor)
            }
            val ashes = listOf(img("paper_ash1")!!, img("paper_ash2")!!, img("paper_ash3")!!)
            for (i in 0 until count) {
                val speed = 26f + 44f * hash(i + 5400)
                val x = (hash(i + 5500) * (w + 80f) + t * 34f) % (w + 80f) - 40f +
                    sin(t * 1.4f + i * 1.9f) * 26f
                val y = (hash(i + 5600) * h + t * speed) % (h + 24f) - 12f
                val s = 12f + 18f * hash(i + 5700)
                val squash = 0.35f + 0.65f * abs(sin(t * (1f + hash(i + 5800)) + i))
                drawSprite(ashes[i % 3], x, y, s * squash, s * 0.8f,
                    (0.4f + 0.55f * hash(i + 5900)) * alpha, rotationDeg = sin(t + i) * 40f)
            }
        }
        OmenKind.RAIN -> {
            val streak = img("rain_streak")!!
            for (i in 0 until count) {
                val speed = 620f + 420f * hash(i + 300)
                val x = (hash(i + 400) * (w + 200f) + t * 130f) % (w + 200f) - 100f
                val y = (hash(i + 500) * h + t * speed) % (h + 60f) - 30f
                drawSprite(streak, x, y, 9f, 54f, 0.55f * alpha, tint = particleColor)
            }
            val ripple = img("ripple_strip")!!
            for (i in 0 until 16) {
                val phase = (hash(i + 6000) + t * 0.45f) % 1f
                val cx = hash(i + 6100) * w
                val cy = h * (0.82f + 0.15f * hash(i + 6200))
                val rw = 60f + phase * 190f
                drawStripFrame(ripple, "ripple_strip", phase, cx, cy, rw, rw * 0.25f, 0.8f * alpha)
            }
            // 蛇影：蛇身段链 + 蛇头（贴地波浪游动）
            val head = img("snake_head")!!; val seg = img("snake_segment")!!
            val snakeY = h * 0.9f
            val headX = ((t * 90f) % (w + 560f)) - 280f
            for (sIdx in 12 downTo 1) {
                val sx = headX - sIdx * 34f
                if (sx < -60f || sx > w + 60f) continue
                val sy = snakeY + sin(t * 5.2f - sIdx * 0.55f) * 15f
                val taper = 1f - sIdx / 16f
                drawSprite(seg, sx, sy, 76f * taper, 38f * taper, 0.85f * alpha,
                    rotationDeg = cos(t * 5.2f - sIdx * 0.55f) * 14f)
            }
            if (headX > -80f && headX < w + 80f) {
                val hy = snakeY + sin(t * 5.2f) * 15f
                drawSprite(head, headX, hy, 84f, 63f, 0.92f * alpha, rotationDeg = cos(t * 5.2f) * 12f)
            }
        }
        OmenKind.STARLIGHT -> {
            val point = img("star_point")!!; val dust = img("stardust")!!
            for (i in 0 until count) {
                val cx = hash(i + 700) * w
                val cy = hash(i + 800) * h * 0.85f
                val tw = 0.5f + 0.5f * sin(t * (1.5f + hash(i + 900) * 4f) + i * 2.3f)
                val s = 12f + 26f * hash(i + 1000) * (0.5f + tw)
                drawSprite(point, cx, cy, s, s, (0.3f + 0.7f * tw) * alpha, tint = particleColor)
            }
            for (i in 0 until 60) {
                val fall = (hash(i + 6300) + t * 0.03f) % 1f
                val cx = hash(i + 6400) * w + sin(t * 0.8f + i) * 14f
                drawSprite(dust, cx, fall * h, 9f, 9f, 0.55f * alpha, tint = secondary)
            }
            val bright = img("bright_star")!!; val trail = img("star_trail")!!
            val cycle = (t % 6f) / 6f
            val ease = cycle * cycle
            for (side in 0..1) {
                val fromX = if (side == 0) w * 0.12f else w * 0.88f
                val fromY = h * 0.08f
                val toX = w * 0.5f + if (side == 0) -26f else 26f
                val toY = h * 0.46f
                val cx = fromX + (toX - fromX) * ease
                val cy = fromY + (toY - fromY) * ease
                val ang = Math.toDegrees(kotlin.math.atan2((toY - fromY).toDouble(), (toX - fromX).toDouble())).toFloat()
                val trailLen = 190f * (0.4f + 0.6f * ease)
                drawSprite(trail, cx - cos(Math.toRadians(ang.toDouble())).toFloat() * trailLen / 2,
                    cy - sin(Math.toRadians(ang.toDouble())).toFloat() * trailLen / 2,
                    trailLen, 34f, 0.85f * alpha, tint = particleColor, rotationDeg = ang)
                val s = 56f * (0.7f + 0.5f * ease)
                drawSprite(bright, cx, cy, s, s, 0.95f * alpha, tint = particleColor)
            }
        }
        OmenKind.GHOST_GATE -> {
            val moonX = w * 0.8f; val moonY = h * 0.15f
            val moonS = h * 0.42f * (1f + 0.04f * sin(t * 1.2f))
            drawSprite(img("blood_moon")!!, moonX, moonY, moonS, moonS, 0.96f * alpha)
            // 鬼门：门框 + 左右门扇随进度向两侧张开，门内幽光
            val gateW = w * 0.22f; val gateH = h * 0.62f
            val gateCx = w * 0.5f; val gateCy = h * 0.94f - gateH / 2
            val open = 0.12f + 0.88f * progress
            drawRect(
                Brush.verticalGradient(
                    listOf(particleColor.copy(alpha = 0.08f * alpha), particleColor.copy(alpha = 0.40f * alpha)),
                    startY = gateCy - gateH / 2, endY = h * 0.94f
                ),
                topLeft = Offset(gateCx - gateW * 0.34f * open, gateCy - gateH * 0.34f),
                size = Size(gateW * 0.68f * open, gateH * 0.84f)
            )
            val leafW = gateW * 0.34f; val leafH = gateH * 0.84f
            val leafCy = gateCy + gateH * 0.08f
            val slide = leafW * 0.82f * open
            drawSprite(img("gate_left")!!, gateCx - leafW / 2 - slide, leafCy, leafW, leafH, 0.96f * alpha)
            drawSprite(img("gate_right")!!, gateCx + leafW / 2 + slide, leafCy, leafW, leafH, 0.96f * alpha)
            drawSprite(img("gate_frame")!!, gateCx, gateCy, gateW, gateH, 0.97f * alpha)
            val green = img("ghost_fire_green")!!; val blue = img("ghost_fire_blue")!!
            for (i in 0 until count) {
                val rise = (hash(1100 + i) + t * (0.02f + 0.03f * hash(1200 + i))) % 1f
                val cx = hash(1300 + i) * w + sin(t * 1.6f + i * 2.1f) * 26f
                val cy = h * (1f - rise * 0.92f)
                val flicker = 0.5f + 0.5f * sin(t * (3f + hash(1400 + i) * 4f) + i * 2.7f)
                val s = (30f + 46f * hash(1500 + i)) * (0.75f + 0.45f * flicker)
                drawSprite(if (i % 3 == 2) blue else green, cx, cy, s, s, (0.35f + 0.6f * flicker) * alpha)
            }
            val wind = img("wind_streak")!!
            for (i in 0 until 10) {
                val y = hash(i + 1600) * h
                val x = ((hash(i + 1700) * w + t * (260f + 200f * hash(i + 1800))) % (w + 520f)) - 260f
                drawSprite(wind, x, y, 300f + 220f * hash(i + 1900), 38f, 0.5f * alpha)
            }
        }
        OmenKind.MOON -> {
            val cx = w * 0.82f; val cy = h * 0.16f
            val haloS = h * 0.72f * (1f + 0.05f * sin(t * 1.4f))
            val haloTint = lerpColor(Color(0xFFE8EEF8), Color(0xFFFF3B30), progress)
            drawSprite(img("moon_halo")!!, cx, cy, haloS, haloS,
                (0.55f + 0.45f * progress) * alpha, tint = haloTint)
            val moonS = h * 0.40f
            drawSprite(img("moon")!!, cx, cy, moonS, moonS, 0.96f * alpha)
            if (progress > 0.02f) {
                drawCircle(Color(0xFFFF5A40).copy(alpha = 0.30f * progress * alpha),
                    moonS * 0.36f, Offset(cx, cy))
            }
            val petals = listOf(img("osmanthus1")!!, img("osmanthus2")!!)
            for (i in 0 until count) {
                val speed = 34f + 52f * hash(i + 6500)
                val x = (hash(i + 6600) * (w + 60f) + t * 26f) % (w + 60f) - 30f +
                    sin(t * 1.8f + i * 2.1f) * 24f
                val y = (hash(i + 6700) * h + t * speed) % (h + 20f) - 10f
                val s = 11f + 13f * hash(i + 6800)
                drawSprite(petals[i % 2], x, y, s, s, (0.55f + 0.45f * hash(i + 6900)) * alpha,
                    tint = particleColor, rotationDeg = t * 40f + i * 37f)
            }
        }
        OmenKind.MOUNTAIN_DUST -> {
            drawMistSprite(img("mist_band")!!, alpha * 0.95f, t, seedBase = 1700)
            val rocks = listOf(img("rock1")!!, img("rock2")!!, img("rock3")!!)
            for (i in 0 until count / 2) {
                val speed = 90f + 190f * hash(i + 1800)
                val x = hash(i + 1900) * w + sin(t * 0.9f + i) * 14f
                val y = (hash(i + 2000) * h + t * speed) % (h + 20f) - 10f
                val s = 7f + 12f * hash(i + 2200)
                drawSprite(rocks[i % 3], x, y, s, s, (0.4f + 0.5f * hash(i + 2100)) * alpha,
                    tint = particleColor, rotationDeg = t * 60f + i * 53f)
            }
            for (i in 0 until 7) {
                val cycle = (hash(i + 7000) + t * (0.16f + 0.1f * hash(i + 7100))) % 1f
                val x = hash(i + 7200) * w + cycle * 60f
                val y = -30f + cycle * (h + 60f)
                drawLine(particleColor.copy(alpha = 0.35f * alpha),
                    Offset(x - 14f, y - 64f), Offset(x, y), strokeWidth = 5f)
                val s = 22f + 20f * hash(i + 7300)
                drawSprite(rocks[i % 3], x, y, s, s, 0.92f * alpha, rotationDeg = cycle * 260f + i * 40f)
            }
            val dust = img("dust_cloud")!!
            for (i in 0 until 8) {
                val cx = hash(i + 2300) * w
                val cy = h * (0.88f + 0.08f * hash(i + 2400))
                val dw = (190f + 220f * hash(i + 2500)) * (1f + 0.1f * sin(t * 1.1f + i * 2f))
                drawSprite(dust, cx, cy, dw, dw * 0.66f, 0.8f * alpha, tint = secondary)
            }
        }
        OmenKind.SNOW -> {
            val flakes = listOf(img("snowflake1")!!, img("snowflake2")!!, img("snowflake3")!!)
            for (i in 0 until count) {
                val speed = 70f + 150f * hash(i + 2600)
                val x = (hash(i + 2700) * (w + 160f) + t * (60f + 90f * hash(i + 2800))) % (w + 160f) - 80f
                val y = (hash(i + 2900) * h + t * speed) % (h + 16f) - 8f
                val sway = sin(t * 2f + i * 1.3f) * 10f
                val s = 10f + 18f * hash(i + 3100)
                drawSprite(flakes[i % 3], x + sway, y, s, s,
                    (0.4f + 0.6f * hash(i + 3000)) * alpha, tint = particleColor,
                    rotationDeg = t * (14f + hash(i + 3200) * 22f) + i * 31f)
            }
        }
        OmenKind.RED_MIST -> {
            drawMistSprite(img("red_mist")!!, alpha, t, seedBase = 3200)
            val strip = img("firecracker_strip")!!; val spark = img("spark")!!
            for (i in 0 until count) {
                val cycleLen = 1.4f
                val phase = (hash(i + 7400) + t / cycleLen) % 1f
                if (phase > 0.75f) continue
                val cx = hash(i + 7500) * w
                val cy = h * (0.66f + 0.22f * hash(i + 7600))
                val s = 90f + 130f * hash(i + 7700)
                drawStripFrame(strip, "firecracker_strip", phase / 0.75f, cx, cy, s, s, 0.92f * alpha)
            }
            for (i in 0 until 36) {
                val rise = (hash(i + 7800) + t * 0.09f) % 1f
                val cx = hash(i + 7900) * w + sin(t * 2.6f + i * 2.2f) * 20f
                val cy = h * (0.96f - rise * 0.5f)
                val s = 8f + 12f * hash(i + 7950)
                drawSprite(spark, cx, cy, s, s, 0.8f * alpha, tint = secondary)
            }
            // 年兽脚印：随脚步节律在底部交替压印淡出
            val stepCycle = (t / 0.85f) % 2f
            val foot = img("footprint")!!
            for (side in 0..1) {
                val local = (stepCycle - side + 2f) % 2f
                if (local > 1f) continue
                val press = max(sin(PI * local), 0.0).toFloat()
                val cx = w * (0.36f + side * 0.28f)
                val cy = h * 0.90f
                val s = 120f * (1.12f - 0.12f * press)
                drawSprite(foot, cx, cy, s, s, 0.75f * press * alpha,
                    rotationDeg = if (side == 0) -8f else 8f)
            }
        }
    }
}

/** 建筑特效贴图版：灯火点/冷灰余烬/霜斑（位置与程序化版同点阵） */
private fun DrawScope.drawBuildingEffectSprites(
    festival: Festival, alpha: Float, progress: Float, t: Float,
    art: Map<String, ImageBitmap>
) {
    val w = size.width
    val h = size.height
    when (festival.omenBuildingEffect) {
        OmenBuildingEffect.NONE -> Unit
        OmenBuildingEffect.LANTERN_FLICKER -> {
            val glow = art["lamp_glow"] ?: return
            for (i in 0 until 34) {
                val cx = (0.06f + 0.88f * hash(i + 8000)) * w
                val cy = h * (0.62f + 0.3f * hash(i + 8100))
                val flicker = 0.35f + 0.65f * (0.5f + 0.5f * sin(t * (3f + hash(i + 8200) * 4f) + i * 2.9f))
                val s = 30f + 34f * flicker
                drawSprite(glow, cx, cy, s, s, 0.85f * flicker * alpha)
            }
        }
        OmenBuildingEffect.LIGHTS_OUT -> {
            val glow = art["lamp_glow"] ?: return
            val ember = art["ember"] ?: return
            for (i in 0 until 34) {
                val cx = (0.06f + 0.88f * hash(i + 8000)) * w
                val cy = h * (0.62f + 0.3f * hash(i + 8100))
                val threshold = 0.15f + 0.75f * hash(i + 8300)
                val lit = when {
                    progress < threshold - 0.08f -> 1f
                    progress < threshold -> if (sin(t * 26f + i * 5.1f) > 0f) 0.85f else 0.08f
                    else -> 0f
                }
                if (lit <= 0f) {
                    drawSprite(ember, cx, cy, 18f, 18f, 0.7f * alpha)
                } else {
                    val s = 34f * lit
                    drawSprite(glow, cx, cy, s, s, 0.9f * lit * alpha)
                }
            }
        }
        OmenBuildingEffect.FROST_EDGE -> {
            val patch = art["frost_patch"] ?: return
            for (i in 0 until 22) {
                val cx = hash(i + 8400) * w
                val cy = h * (0.66f + 0.32f * hash(i + 8500))
                val s = (70f + 130f * hash(i + 8600)) * (0.35f + 0.65f * progress)
                drawSprite(patch, cx, cy, s, s, 0.75f * progress * alpha,
                    rotationDeg = hash(i + 8650) * 360f)
            }
        }
    }
}

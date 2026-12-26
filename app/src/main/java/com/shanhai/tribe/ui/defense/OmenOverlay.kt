package com.shanhai.tribe.ui.defense

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.DefenseConfig.OmenKind
import com.shanhai.tribe.core.engine.DefenseClock
import com.shanhai.tribe.ui.GameStore
import com.shanhai.tribe.ui.theme.C
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 兽潮征兆全屏 overlay（AppRoot 层，任意页面可见，不拦截触摸、不显示倒计时）：
 * - 环境段（T-15 在线分钟起数秒）：阴天变暗 + 节日变体粒子/色调，淡入淡出；
 * - 地震段（T-5 在线分钟起至发动）：变体色调转淡保留，根容器间歇抖屏
 *   （偏移由 [quakeOffset] 计算、作用于 AppRoot 根容器），克制不晕。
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
    val alpha = if (env) {
        val t = store.currentOnlineMs() - omen.phaseStartOnlineMs
        val dur = festival.omenEnvDurationMs
        when {
            t < 1000 -> t / 1000f
            t > dur - 2000 -> ((dur - t) / 2000f).coerceIn(0f, 1f)
            else -> 1f
        }
    } else {
        0.55f
    }
    if (alpha <= 0f) return
    Box(Modifier.fillMaxSize()) {
        Canvas(Modifier.fillMaxSize()) {
            drawOmen(festival.omenKind, festival.omenDarkness, alpha, now)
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
 * 地震抖屏偏移（像素）：间歇爆发期内按正弦叠加抖动、爆发尾部衰减，
 * 平静期与非地震段为零。幅度取 Festival.quakeAmplitudeDp（除夕最强）。
 */
fun quakeOffset(store: GameStore, density: Float): IntOffset {
    val omen = store.omen ?: return IntOffset.Zero
    val now = System.currentTimeMillis()
    val onlineMs = store.currentOnlineMs()
    if (!DefenseClock.quakeBurstActive(omen, onlineMs)) return IntOffset.Zero
    val tInBurst = (onlineMs - omen.phaseStartOnlineMs) % DefenseConfig.QUAKE_PERIOD_MS
    val burst = omen.festival.quakeBurstMs
    val decay = 1f - 0.6f * (tInBurst.toFloat() / burst)
    val amp = omen.festival.quakeAmplitudeDp * density * decay
    val t = now / 1000.0
    val x = (sin(t * 47.0) + 0.6 * sin(t * 83.0)) / 1.6 * amp
    val y = (cos(t * 59.0) + 0.6 * sin(t * 71.0)) / 1.6 * amp * 0.7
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

private fun DrawScope.drawOmen(kind: OmenKind, darkness: Float, alpha: Float, now: Long) {
    val w = size.width
    val h = size.height
    val t = now / 1000f
    // 通用基底：阴天变暗
    drawRect(Color(0xFF0A0E18).copy(alpha = darkness * alpha))
    when (kind) {
        OmenKind.LANTERN -> {
            // 灯火忽明忽暗：红橙光晕呼吸闪烁
            for (i in 0 until 26) {
                val cx = hash(i * 3 + 1) * w
                val cy = h * (0.15f + 0.7f * hash(i * 3 + 2))
                val flicker = 0.45f + 0.55f * (0.5f + 0.5f * sin(t * (2f + hash(i) * 3f) + i * 1.7f))
                val r = (26f + 46f * hash(i * 3 + 3)) * flicker
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFFFF5A2A).copy(alpha = 0.50f * flicker * alpha), Color.Transparent),
                        center = Offset(cx, cy), radius = r
                    ),
                    radius = r, center = Offset(cx, cy)
                )
                drawCircle(Color(0xFFFFC46B).copy(alpha = 0.8f * flicker * alpha), 4f, Offset(cx, cy))
            }
        }
        OmenKind.MIST_FIRE -> {
            drawMistBands(Color(0xFFB8C4C8), alpha, t, seedBase = 100)
            drawGhostFires(Color(0xFF7FE8C8), alpha, t, seedBase = 200, count = 18)
        }
        OmenKind.RAIN -> {
            // 雨幕：斜落雨线 + 底部水汽
            for (i in 0 until 90) {
                val speed = 620f + 420f * hash(i + 300)
                val x = (hash(i + 400) * (w + 200f) + t * 130f) % (w + 200f) - 100f
                val y = (hash(i + 500) * h + t * speed) % (h + 60f) - 30f
                drawLine(
                    Color(0xFFA8C8E8).copy(alpha = 0.45f * alpha),
                    Offset(x, y), Offset(x - 9f, y + 30f), strokeWidth = 2f
                )
            }
            drawMistBands(Color(0xFF9FB6C4), alpha * 0.8f, t, seedBase = 600, lowOnly = true)
        }
        OmenKind.STARLIGHT -> {
            drawRect(Color(0xFF0A1430).copy(alpha = 0.35f * alpha))
            for (i in 0 until 110) {
                val cx = hash(i + 700) * w
                val cy = hash(i + 800) * h * 0.85f
                val tw = 0.5f + 0.5f * sin(t * (1.5f + hash(i + 900) * 4f) + i * 2.3f)
                val a = (0.25f + 0.75f * tw) * alpha
                val r = 1.6f + 2.6f * hash(i + 1000)
                drawCircle(Color(0xFFFFF2C8).copy(alpha = a), r, Offset(cx, cy))
                if (tw > 0.82f) {
                    val arm = r * 4.5f
                    drawLine(Color(0xFFFFF2C8).copy(alpha = a * 0.7f), Offset(cx - arm, cy), Offset(cx + arm, cy), 1.5f)
                    drawLine(Color(0xFFFFF2C8).copy(alpha = a * 0.7f), Offset(cx, cy - arm), Offset(cx, cy + arm), 1.5f)
                }
            }
        }
        OmenKind.GHOST_GATE -> {
            // 边缘黑雾 + 鬼火 + 阴风横纹（最强）
            drawEdgeVignette(Color.Black, 0.85f * alpha)
            drawGhostFires(Color(0xFF8CFF9E), alpha, t, seedBase = 1100, count = 34)
            drawGhostFires(Color(0xFF6FD8FF), alpha * 0.8f, t, seedBase = 1200, count = 16)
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
            // 月晕月光泛红：右上血月 + 红色光晕 + 淡红罩
            drawRect(Color(0xFF3A0E12).copy(alpha = 0.30f * alpha))
            val cx = w * 0.82f
            val cy = h * 0.16f
            val haloR = h * 0.34f * (1f + 0.05f * sin(t * 1.4f))
            drawCircle(
                Brush.radialGradient(
                    listOf(Color(0xFFFF3B30).copy(alpha = 0.42f * alpha), Color.Transparent),
                    center = Offset(cx, cy), radius = haloR
                ),
                radius = haloR, center = Offset(cx, cy)
            )
            drawCircle(Color(0xFFFFD9C4).copy(alpha = 0.92f * alpha), h * 0.085f, Offset(cx, cy))
            drawCircle(Color(0xFFFF6B57).copy(alpha = 0.55f * alpha), h * 0.085f, Offset(cx, cy))
        }
        OmenKind.MOUNTAIN_DUST -> {
            drawMistBands(Color(0xFFB8A888), alpha * 0.9f, t, seedBase = 1700)
            // 落石尘：褐色尘粒坠落 + 底部尘团
            for (i in 0 until 70) {
                val speed = 90f + 190f * hash(i + 1800)
                val x = (hash(i + 1900) * w + sin(t * 0.9f + i) * 14f)
                val y = (hash(i + 2000) * h + t * speed) % (h + 20f) - 10f
                drawCircle(
                    Color(0xFFC8A878).copy(alpha = (0.25f + 0.5f * hash(i + 2100)) * alpha),
                    2f + 4f * hash(i + 2200), Offset(x, y)
                )
            }
            for (i in 0 until 8) {
                val cx = hash(i + 2300) * w
                val cy = h * (0.86f + 0.1f * hash(i + 2400))
                val r = (60f + 90f * hash(i + 2500)) * (1f + 0.12f * sin(t * 1.1f + i * 2f))
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFFA88860).copy(alpha = 0.30f * alpha), Color.Transparent),
                        center = Offset(cx, cy), radius = r
                    ),
                    radius = r, center = Offset(cx, cy)
                )
            }
        }
        OmenKind.SNOW -> {
            drawRect(Color(0xFF16283E).copy(alpha = 0.35f * alpha))
            // 寒风雪花：斜飘
            for (i in 0 until 120) {
                val speed = 70f + 150f * hash(i + 2600)
                val x = (hash(i + 2700) * (w + 160f) + t * (60f + 90f * hash(i + 2800))) % (w + 160f) - 80f
                val y = (hash(i + 2900) * h + t * speed) % (h + 16f) - 8f
                val sway = sin(t * 2f + i * 1.3f) * 10f
                drawCircle(
                    Color.White.copy(alpha = (0.35f + 0.55f * hash(i + 3000)) * alpha),
                    1.8f + 3.4f * hash(i + 3100), Offset(x + sway, y)
                )
            }
            // 冰霜边缘
            drawEdgeVignette(Color(0xFFD8EEFF), 0.55f * alpha)
        }
        OmenKind.RED_MIST -> {
            drawRect(Color(0xFF400A0A).copy(alpha = 0.38f * alpha))
            drawMistBands(Color(0xFFC8402E), alpha, t, seedBase = 3200)
            drawEdgeVignette(Color(0xFF30060A), 0.75f * alpha)
            // 沉重脚步的尘震：底部尘团随心跳般脉动
            val pulse = 0.5f + 0.5f * sin(t * (2 * PI / 1.6f).toFloat())
            for (i in 0 until 10) {
                val cx = hash(i + 3300) * w
                val cy = h * (0.9f + 0.07f * hash(i + 3400))
                val r = (50f + 80f * hash(i + 3500)) * (0.85f + 0.3f * pulse)
                drawCircle(
                    Brush.radialGradient(
                        listOf(Color(0xFF8A4A3A).copy(alpha = 0.32f * alpha * (0.6f + 0.4f * pulse)), Color.Transparent),
                        center = Offset(cx, cy), radius = r
                    ),
                    radius = r, center = Offset(cx, cy)
                )
            }
        }
    }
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

/** 四边压暗/结霜的边缘晕影 */
private fun DrawScope.drawEdgeVignette(color: Color, alpha: Float) {
    val w = size.width
    val h = size.height
    val ex = w * 0.22f
    val ey = h * 0.30f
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

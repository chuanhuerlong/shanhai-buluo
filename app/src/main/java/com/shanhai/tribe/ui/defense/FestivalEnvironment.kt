package com.shanhai.tribe.ui.defense

import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import com.shanhai.tribe.core.config.GameConfig
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

/**
 * 节日动态基地地图（S15，中元验证版）：原 60×60 基地地图不动，
 * 节日异象以动态环境层在原地图上逐渐生长，建筑/异兽/镜头全程连续，
 * 取代最后 4 秒全屏视频的硬切。视频只作美术参考提炼元素。
 *
 * 渲染分层（自下而上）：
 *  L2 远景（暗色山影/鬼门异象，世界坐标）→ L3 地面符文纹理（世界坐标、
 *  只绘可见区）→ L4 建筑异兽（原有 Y 排序，幽冥灯装饰进同一排序队列）
 *  → L6 前景低雾+鬼火粒子（屏幕坐标，OmenOverlay）→ L7 全局色调（屏幕坐标）。
 *
 * 扩展方式：[FestivalEnvConfig] 为统一配置，[REGISTRY] 注册 festivalId；
 * 本轮只注册中元，其余 8 节日暂保留视频不变，验证通过后逐个加配置。
 */
data class FestivalEnvConfig(
    val festivalId: String,
    /** 全局色调（夜幕幽蓝） */
    val toneColor: Color,
    val toneMaxAlpha: Float,
    /** 地面符文主色 */
    val runeColor: Color,
    /** 鬼火粒子色 */
    val particleColor: Color,
    /** 同屏粒子上限（控制透明过度绘制，100–200 量级） */
    val particleCap: Int = 160,
    /** 装饰灯火色 */
    val lanternColor: Color
)

/** 15 秒连续时序各层强度（0..1），纯函数可单测 */
data class EnvPhase(
    val tone: Float,
    val ground: Float,
    val backdrop: Float,
    val fog: Float,
    val decor: Float,
    /** 粒子密度 0..1（乘 particleCap 为目标同屏数） */
    val particle: Float,
    /** 高潮能量脉冲强度 0..1（T-4~0） */
    val pulse: Float
)

object FestivalEnvironment {

    val ZHONGYUAN = FestivalEnvConfig(
        festivalId = "zhongyuan",
        toneColor = Color(0xFF0B1030),
        toneMaxAlpha = 0.42f,
        runeColor = Color(0xFF5FD4FF),
        particleColor = Color(0xFF7FE7FF),
        particleCap = 160,
        lanternColor = Color(0xFF9BE8FF)
    )

    /** 已启用动态环境层的节日；未注册节日走原视频征兆 */
    val REGISTRY: Map<String, FestivalEnvConfig> = mapOf(ZHONGYUAN.festivalId to ZHONGYUAN)

    fun configFor(festivalId: String): FestivalEnvConfig? = REGISTRY[festivalId]

    /** 征兆表现模式：动态环境层 / 全屏视频 / 仅地震等待 */
    enum class OmenMode { DYNAMIC_ENV, VIDEO, QUAKE_ONLY }

    /**
     * 入口统一判定（手动触发/日历触发/断点恢复共用）：已注册动态层节日
     * 永远 DYNAMIC_ENV，即使视频映射残留也不播视频；其余有视频映射走 VIDEO。
     */
    fun resolveMode(festivalId: String, videoAssets: Map<String, String>): OmenMode = when {
        configFor(festivalId) != null -> OmenMode.DYNAMIC_ENV
        videoAssets.containsKey(festivalId) -> OmenMode.VIDEO
        else -> OmenMode.QUAKE_ONLY
    }

    private fun smoothstep(a: Float, b: Float, x: Float): Float {
        if (b <= a) return if (x >= b) 1f else 0f
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    private fun ramp(x: Float, vararg pts: Pair<Float, Float>): Float {
        if (x <= pts.first().first) return pts.first().second
        for (i in 1 until pts.size) {
            val (x1, y1) = pts[i]
            if (x <= x1) {
                val (x0, y0) = pts[i - 1]
                return y0 + (y1 - y0) * smoothstep(x0, x1, x)
            }
        }
        return pts.last().second
    }

    /**
     * 时序（elapsedSec 为征兆已进行秒数 0..15）：
     * T-15~13（0–2s）地震+能量波纹+色调初变+少量鬼火；
     * T-13~8（2–7s）地面符文淡入、远景显现、低雾增强、色调插值；
     * T-8~4（7–11s）幽冥灯装饰显现、鬼火密度爬升、光照变化；
     * T-4~0（11–15s）高潮：粒子峰值、地面能量脉冲、镜头轻震→开打。
     */
    fun phase(elapsedSec: Float): EnvPhase {
        val t = elapsedSec.coerceIn(0f, 15f)
        return EnvPhase(
            tone = ramp(t, 0f to 0f, 2f to 0.25f, 7f to 0.7f, 11f to 1f, 15f to 1f),
            ground = ramp(t, 0f to 0f, 2f to 0f, 7f to 1f, 15f to 1f),
            backdrop = ramp(t, 0f to 0f, 1.5f to 0f, 7f to 1f, 15f to 1f),
            fog = ramp(t, 0f to 0f, 2f to 0.15f, 7f to 0.6f, 11f to 0.9f, 15f to 1f),
            decor = ramp(t, 0f to 0f, 7f to 0f, 11f to 1f, 15f to 1f),
            particle = ramp(t, 0f to 0.06f, 2f to 0.22f, 7f to 0.55f, 11f to 0.8f, 15f to 1f),
            pulse = if (t < 11f) 0f else smoothstep(11f, 12f, t) *
                (0.55f + 0.45f * sin((t - 11f) * PI.toFloat() * 1.5f))
        )
    }

    /** 高潮镜头轻震幅度系数（最后 1.5 秒渐强，0..1），乘节日抖幅使用 */
    fun climaxShake(elapsedSec: Float): Float =
        smoothstep(13.5f, 15f, elapsedSec.coerceIn(0f, 15f)) * 0.45f

    // ---------------- 世界坐标层（基地 Canvas 内，相机变换之下） ----------------

    private val center: Offset get() {
        val (x, y) = GameConfig.gridToWorld(29.5f, 29.5f)
        return Offset(x, y)
    }

    /** L2 远景：北侧暗色山影 + 鬼门异象（世界坐标锚定，镜头移动时保持地理位置） */
    fun DrawScope.drawBackdrop(cfg: FestivalEnvConfig, alpha: Float, tSec: Float) {
        if (alpha <= 0.01f) return
        val c = center
        // 山影带：沿基地北缘的确定性山脊剪影
        val ridge = Path()
        val baseY = c.y - 760f
        ridge.moveTo(c.x - 1750f, baseY + 260f)
        var x = c.x - 1750f
        var i = 0
        while (x < c.x + 1750f) {
            val peak = 120f + 190f * (0.5f + 0.5f * sin(i * 2.39f)) +
                70f * sin(i * 5.71f)
            ridge.lineTo(x + 130f, baseY + 260f - peak)
            ridge.lineTo(x + 260f, baseY + 260f - peak * 0.35f)
            x += 260f; i++
        }
        ridge.lineTo(c.x + 1750f, baseY + 300f)
        ridge.close()
        drawPath(ridge, Color(0xFF101A3E).copy(alpha = 0.55f * alpha))
        // 鬼门：北缘中央双柱+横梁剪影，门内幽光呼吸
        val gateY = c.y - 700f
        val glow = 0.5f + 0.5f * sin(tSec * 1.7f)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(cfg.runeColor.copy(alpha = (0.20f + 0.14f * glow) * alpha), Color.Transparent),
                center = Offset(c.x, gateY + 90f), radius = 430f
            ),
            radius = 430f, center = Offset(c.x, gateY + 90f)
        )
        val sil = Color(0xFF0A0F2A).copy(alpha = 0.88f * alpha)
        // 双柱
        drawRect(sil, Offset(c.x - 235f, gateY - 40f), Size(52f, 330f))
        drawRect(sil, Offset(c.x + 183f, gateY - 40f), Size(52f, 330f))
        // 双层横梁（上长下短，微上翘用梯形近似）
        val beam1 = Path().apply {
            moveTo(c.x - 340f, gateY - 96f); lineTo(c.x + 340f, gateY - 96f)
            lineTo(c.x + 300f, gateY - 48f); lineTo(c.x - 300f, gateY - 48f); close()
        }
        drawPath(beam1, sil)
        drawRect(sil, Offset(c.x - 260f, gateY + 28f), Size(520f, 34f))
        // 门内幽火光幕
        drawRect(
            brush = Brush.verticalGradient(
                listOf(Color.Transparent, cfg.runeColor.copy(alpha = (0.10f + 0.10f * glow) * alpha),
                    Color.Transparent),
                startY = gateY - 40f, endY = gateY + 290f
            ),
            topLeft = Offset(c.x - 183f, gateY - 40f), size = Size(366f, 330f)
        )
    }

    /**
     * L3 地面幽蓝符文（世界坐标）：三重等距符文环（刻度缓转）+ 散布小符文
     * （确定性哈希位置，只绘可见区内）+ 地震/高潮能量波纹扩散环。
     */
    fun DrawScope.drawGround(
        cfg: FestivalEnvConfig, alpha: Float, tSec: Float,
        visible: Rect, pulse: Float, quakeWave: Float
    ) {
        if (alpha <= 0.01f && quakeWave <= 0.01f) return
        val c = center
        val col = cfg.runeColor
        if (alpha > 0.01f) {
            // 符文环：等距椭圆（ry=rx/2 与网格 48×24 同比例）
            for ((idx, rx) in listOf(520f, 880f, 1240f).withIndex()) {
                val a = alpha * (0.5f - idx * 0.1f) * (1f + 0.5f * pulse)
                drawOval(
                    col.copy(alpha = a.coerceAtMost(0.85f)),
                    topLeft = Offset(c.x - rx, c.y - rx / 2f),
                    size = Size(rx * 2f, rx),
                    style = Stroke(width = 5f - idx)
                )
                // 环上刻度符文（缓转，相邻环反向）
                val ticks = 24 + idx * 12
                val rot = tSec * 0.03f * (if (idx % 2 == 0) 1f else -1f)
                for (k in 0 until ticks) {
                    val ang = rot + k * 2f * PI.toFloat() / ticks
                    val px = c.x + rx * cos(ang); val py = c.y + rx / 2f * sin(ang)
                    if (!visible.contains(Offset(px, py))) continue
                    val s = 13f - idx * 2f
                    val diamond = Path().apply {
                        moveTo(px, py - s / 2f); lineTo(px + s, py)
                        lineTo(px, py + s / 2f); lineTo(px - s, py); close()
                    }
                    drawPath(diamond, col.copy(alpha = (a * 1.4f).coerceAtMost(0.9f)))
                }
            }
            // 散布小符文：网格哈希确定性位置，呼吸明暗，只绘可见区
            for (gx in 2 until GameConfig.GRID_N - 2 step 3) {
                for (gy in 2 until GameConfig.GRID_N - 2 step 3) {
                    val h = (gx * 73856093) xor (gy * 19349663)
                    if ((h and 3) != 0) continue
                    val (wx, wy) = GameConfig.gridToWorld(gx.toFloat(), gy.toFloat())
                    if (!visible.contains(Offset(wx, wy))) continue
                    val breathe = 0.5f + 0.5f * sin(tSec * 1.3f + (h % 17))
                    val s = 16f
                    val p = Path().apply {
                        moveTo(wx, wy - s / 2f); lineTo(wx + s, wy)
                        lineTo(wx, wy + s / 2f); lineTo(wx - s, wy); close()
                    }
                    drawPath(p, col.copy(alpha = alpha * (0.18f + 0.3f * breathe)),
                        style = Stroke(width = 2.5f))
                }
            }
        }
        // 能量波纹：地震期（quakeWave 0..1 进度）与高潮脉冲各扩散一圈
        if (quakeWave > 0.01f) {
            val rx = 200f + quakeWave * 1500f
            drawOval(
                col.copy(alpha = 0.5f * (1f - quakeWave)),
                topLeft = Offset(c.x - rx, c.y - rx / 2f),
                size = Size(rx * 2f, rx), style = Stroke(width = 7f)
            )
        }
        if (pulse > 0.01f) {
            val frac = ((tSec - 11f) * 0.5f).mod(1f)
            val rx = 300f + frac * 1300f
            drawOval(
                col.copy(alpha = 0.55f * pulse * (1f - frac)),
                topLeft = Offset(c.x - rx, c.y - rx / 2f),
                size = Size(rx * 2f, rx), style = Stroke(width = 8f)
            )
        }
    }

    /** 幽冥灯/祭祀火盆的网格位置（环绕基地中心两圈），深度=gx+gy 进 Y 排序 */
    val DECOR_CELLS: List<Pair<Int, Int>> = buildList {
        for (k in 0 until 12) {
            val ang = k * 2.0 * PI / 12.0
            add((29.5 + 15 * cos(ang)).toInt() to (29.5 + 15 * sin(ang)).toInt())
        }
        for (k in 0 until 4) {
            val ang = k * PI / 2.0 + PI / 4.0
            add((29.5 + 8 * cos(ang)).toInt() to (29.5 + 8 * sin(ang)).toInt())
        }
    }

    /** 单盏幽冥灯：石柱+灯笼+幽光晕，alpha 淡入，火光摇曳（程序化，无新素材） */
    fun DrawScope.drawLantern(cfg: FestivalEnvConfig, gx: Int, gy: Int, alpha: Float, tSec: Float) {
        if (alpha <= 0.01f) return
        val (wx, wy) = GameConfig.gridToWorld(gx.toFloat(), gy.toFloat())
        val flicker = 0.82f + 0.18f * sin(tSec * 6.3f + gx * 1.7f + gy * 2.9f)
        // 光晕
        drawCircle(
            brush = Brush.radialGradient(
                listOf(cfg.lanternColor.copy(alpha = 0.34f * alpha * flicker), Color.Transparent),
                center = Offset(wx, wy - 74f), radius = 92f
            ),
            radius = 92f, center = Offset(wx, wy - 74f)
        )
        // 石柱与底座
        drawRect(Color(0xFF2A3350).copy(alpha = alpha), Offset(wx - 7f, wy - 58f), Size(14f, 58f))
        drawOval(Color(0xFF232B45).copy(alpha = alpha),
            Offset(wx - 26f, wy - 10f), Size(52f, 20f))
        // 灯笼（幽蓝纸灯，上下盖+灯身+火芯）
        drawRect(Color(0xFF1B2342).copy(alpha = alpha), Offset(wx - 19f, wy - 96f), Size(38f, 7f))
        drawRoundRect(
            cfg.lanternColor.copy(alpha = 0.88f * alpha * flicker),
            topLeft = Offset(wx - 17f, wy - 89f), size = Size(34f, 34f),
            cornerRadius = androidx.compose.ui.geometry.CornerRadius(10f, 10f)
        )
        drawCircle(Color.White.copy(alpha = 0.85f * alpha * flicker),
            radius = 7f, center = Offset(wx, wy - 72f))
        drawRect(Color(0xFF1B2342).copy(alpha = alpha), Offset(wx - 19f, wy - 55f), Size(38f, 7f))
    }

    // ---------------- 屏幕坐标层（OmenOverlay 全屏 Canvas） ----------------

    /** L7 全局色调 + L6 低雾带（3 层不同速度/高度，避免整屏一张雾贴图的滤镜感） */
    fun DrawScope.drawScreenOverlay(cfg: FestivalEnvConfig, phase: EnvPhase, tSec: Float) {
        if (phase.tone > 0.01f) {
            drawRect(cfg.toneColor.copy(alpha = cfg.toneMaxAlpha * phase.tone))
            // 边缘暗角随色调加深
            drawRect(
                brush = Brush.radialGradient(
                    listOf(Color.Transparent, Color(0xFF05081C).copy(alpha = 0.5f * phase.tone)),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = size.width * 0.72f
                )
            )
        }
        if (phase.fog > 0.01f) {
            for (layer in 0 until 3) {
                val speed = 14f + layer * 11f
                val bandY = size.height * (0.52f + layer * 0.16f)
                val drift = (tSec * speed).mod(size.width * 1.4f) - size.width * 0.2f
                for (seg in 0 until 4) {
                    val cx = drift + seg * size.width * 0.36f +
                        60f * sin(tSec * 0.4f + seg * 2.1f + layer)
                    drawOval(
                        Color(0xFF8FB8D8).copy(alpha = 0.10f * phase.fog),
                        topLeft = Offset(cx - size.width * 0.22f, bandY - 34f - layer * 8f),
                        size = Size(size.width * 0.44f, 68f + layer * 16f)
                    )
                }
            }
        }
    }
}

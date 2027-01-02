package com.shanhai.tribe.ui.defense

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.ui.ArtAssets
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import kotlin.random.Random

/**
 * S22 中元地图变幻（用户真机反馈）：删掉一切圆圈/符文环/扩散环——与场景
 * 无关的几何符号全部移除。变幻改为有因果的电影级地质灾变，全程连续无硬切：
 *
 *  1. 山体崩塌：背景远山在黑化为刀山的同时崩塌——落石自山体滚落（重力
 *     加速+旋转）、山脚尘烟弥漫、碎石飞溅；只发生在背景山海区，不进菱形。
 *  2. 地面破裂：裂纹自裂隙锚点与大殿四周地面逐段蔓延（确定性分支网络，
 *     按蔓延距离逐帧显现、裂口随时间张开），钳制在基地菱形内。
 *  3. 岩浆喷涌：裂口深处先透暗红、继而岩浆光涌动（流动亮斑沿裂纹行进）、
 *     节点处岩浆池不规则胀缩、火星与熔岩滴喷溅升腾。
 *
 * 全部状态为 elapsedSec 确定性纯函数（防守期 t>15 保持全开持续涌动，
 * 成功渐退由调用方 alpha 等比缩放）。焦土裂纹纹理为生成美术素材
 * （zhongyuan_cracked_ground，无圆圈无符文），等距压扁平铺于菱形内，
 * 随变幻溶解渐入；程序化裂纹在其上蔓延，素材缺失时程序化独立成立。
 */
object ZhongyuanTransform {

    const val ASSET_CRACKED_GROUND = "zhongyuan_cracked_ground"

    private fun smoothstep(a: Float, b: Float, x: Float): Float {
        if (b <= a) return if (x >= b) 1f else 0f
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }

    // ---------------- 变幻阶段强度（纯函数，帧间连续） ----------------

    /** 山体崩塌强度：地震后 1.2s 起、3.5–9s 最盛、高潮后转入持续余崩 */
    fun collapseIntensity(tSec: Float): Float =
        smoothstep(1.0f, 4.2f, tSec) * (1f - 0.45f * smoothstep(11f, 14f, tSec))

    /** 地面破裂总进度 0..1：1.0s 第一道裂纹，9.5s 全网贯通 */
    fun crackProgress(tSec: Float): Float = smoothstep(1.0f, 9.5f, tSec)

    /** 岩浆涌动强度：裂口张开后 3.5s 起涌，11s 高潮峰值，防守全程保持 */
    fun lavaIntensity(tSec: Float): Float =
        smoothstep(3.5f, 8f, tSec) * (0.82f + 0.18f * smoothstep(10.5f, 12.5f, tSec))

    /** 焦土纹理溶解：2.5–10s 渐进吞没草地（不硬切） */
    fun scorchedAlpha(tSec: Float): Float = 0.68f * smoothstep(1.8f, 8.5f, tSec)

    // ---------------- 裂纹网络（确定性生成，菱形内） ----------------

    data class CrackSeg(
        val x0: Float, val y0: Float, val x1: Float, val y1: Float,
        /** 该段被裂纹前锋到达的时刻 */
        val revealSec: Float, val width: Float, val seed: Int
    )

    /** 裂纹源头：四处裂隙锚点 + 大殿四周地面（地震震中） */
    private val CRACK_SOURCES = listOf(
        21f to 30f, 38f to 26f, 27f to 40f, 34f to 19f,
        25f to 25f, 34f to 34f, 24f to 35f, 36f to 24f
    )

    /**
     * 分支裂纹网络：每源头 3 条主干随机游走（方向带惯性+抖动），主干中途
     * 概率分叉细枝；revealSec 随距源头路程递增——裂纹以有限速度蔓延，
     * 不是整张网同时淡入。全部节点经 clampToDiamond 钳制菱形内。
     */
    val CRACKS: List<CrackSeg> by lazy {
        val out = mutableListOf<CrackSeg>()
        CRACK_SOURCES.forEachIndexed { si, (sx, sy) ->
            val rnd = Random(9100 + si * 131)
            val startSec = 1.0f + si * 0.4f
            repeat(3) { branch ->
                var x = sx; var y = sy
                var ang = rnd.nextFloat() * 2f * PI.toFloat()
                var dist = 0f
                val steps = 13 + rnd.nextInt(7)
                repeat(steps) { step ->
                    ang += (rnd.nextFloat() - 0.5f) * 1.25f
                    val len = 0.75f + rnd.nextFloat() * 0.95f
                    val nx = x + cos(ang) * len
                    val ny = y + sin(ang) * len * 0.82f
                    val (cx, cy) = ZhongyuanMapEvent.clampToDiamond(nx, ny)
                    dist += len
                    out += CrackSeg(
                        x, y, cx, cy,
                        revealSec = startSec + dist * 0.3f,
                        width = (5.6f - step * 0.3f).coerceAtLeast(1.7f),
                        seed = si * 100 + branch * 20 + step
                    )
                    // 分叉细枝
                    if (step in 2..6 && rnd.nextFloat() < 0.55f) {
                        var bx = cx; var by = cy
                        var bang = ang + (if (rnd.nextBoolean()) 1f else -1f) *
                            (0.7f + rnd.nextFloat() * 0.6f)
                        var bdist = dist
                        repeat(3 + rnd.nextInt(3)) { bs ->
                            bang += (rnd.nextFloat() - 0.5f) * 0.7f
                            val bl = 1.1f + rnd.nextFloat() * 1.1f
                            val (bcx, bcy) = ZhongyuanMapEvent.clampToDiamond(
                                bx + cos(bang) * bl, by + sin(bang) * bl * 0.82f
                            )
                            bdist += bl
                            out += CrackSeg(
                                bx, by, bcx, bcy,
                                revealSec = startSec + bdist * 0.3f,
                                width = (2.6f - bs * 0.45f).coerceAtLeast(1.0f),
                                seed = si * 100 + 60 + branch * 10 + bs
                            )
                            bx = bcx; by = bcy
                        }
                    }
                    x = cx; y = cy
                }
            }
        }
        out
    }

    /** 某段裂纹在 t 时刻的显现比例 0..1（前锋扫过该段的过程，连续） */
    fun segReveal(seg: CrackSeg, tSec: Float): Float =
        smoothstep(seg.revealSec, seg.revealSec + 0.55f, tSec)

    /** 裂口张开度 0..1：显现后 2.5 秒内逐渐张开（岩浆随之涌出） */
    fun segOpen(seg: CrackSeg, tSec: Float): Float =
        smoothstep(seg.revealSec + 0.3f, seg.revealSec + 2.8f, tSec)

    // ---------------- 山体崩塌（背景区落石/尘烟） ----------------

    data class RockFall(
        /** 相对基地中心的世界坐标偏移（背景山体区） */
        val ox: Float, val oy: Float, val fallH: Float,
        val period: Float, val phase: Float, val size: Float, val seed: Int
    )

    /** 落石表：西北/东北高山、东西两侧山坡（背景区，不进菱形） */
    val ROCKS: List<RockFall> by lazy {
        val rnd = Random(4700)
        val zones = listOf(
            -1350f to -620f, -950f to -700f, 900f to -680f, 1350f to -580f,
            -1650f to -340f, 1650f to -380f, -1150f to -500f, 1180f to -510f
        )
        buildList {
            zones.forEachIndexed { zi, (zx, zy) ->
                repeat(7) { k ->
                    add(
                        RockFall(
                            ox = zx + (rnd.nextFloat() - 0.5f) * 420f,
                            oy = zy + (rnd.nextFloat() - 0.5f) * 150f,
                            fallH = 200f + rnd.nextFloat() * 260f,
                            period = 2.6f + rnd.nextFloat() * 2.2f,
                            phase = rnd.nextFloat(),
                            size = 10f + rnd.nextFloat() * 22f,
                            seed = zi * 10 + k
                        )
                    )
                }
            }
        }
    }

    /** 落石单周期进度：0 山体剥落 → 0.62 砸落山脚 → 1 尘烟散尽 */
    fun rockCycle(rock: RockFall, tSec: Float): Float {
        val start = 1.4f + rock.phase * 2.0f
        if (tSec < start) return -1f
        return ((tSec - start) / rock.period + rock.phase).mod(1f)
    }

    // ---------------- 岩浆节点（池/喷溅源，菱形内） ----------------

    /** 岩浆池节点 = 裂纹源头（裂口交汇处岩浆汇聚喷涌） */
    val LAVA_NODES: List<Pair<Float, Float>> = CRACK_SOURCES

    fun nodeActiveSec(index: Int): Float = 3.2f + index * 0.7f

    // ---------------- 绘制 ----------------

    private val center: Offset get() {
        val (x, y) = GameConfig.gridToWorld(29.5f, 29.5f)
        return Offset(x, y)
    }

    /**
     * 变幻地面层（建筑之前）：焦土纹理溶解 + 裂纹蔓延 + 岩浆涌动 +
     * 背景山体崩塌。alpha 为调用方总强度（防守保持/渐退缩放），
     * tSec 为征兆已用时（防守期传 12+elapsed 保持全开持续）。
     * 无任何圆圈/符文环/扩散环。
     */
    fun DrawScope.drawTransform(
        alpha: Float, tSec: Float, visible: Rect, context: Context
    ) {
        if (alpha <= 0.01f) return
        drawMountainCollapse(alpha, tSec, visible)
        drawScorchedGround(alpha, tSec, visible, context)
        drawCracks(alpha, tSec, visible)
        drawLavaNodes(alpha, tSec, visible)
    }

    /** 焦土裂纹纹理：等距压扁平铺、裁剪菱形内、溶解渐入（边缘羽化靠低 alpha） */
    private fun DrawScope.drawScorchedGround(
        alpha: Float, tSec: Float, visible: Rect, context: Context
    ) {
        val a = alpha * scorchedAlpha(tSec)
        if (a <= 0.01f) return
        val tex = ArtAssets.festival(context, ASSET_CRACKED_GROUND) ?: return
        // 菱形裁剪（格 -0.5..59.5 四顶点）
        val diamond = Path().apply {
            val top = GameConfig.gridToWorld(-0.5f, -0.5f)
            val right = GameConfig.gridToWorld(59.5f, -0.5f)
            val bottom = GameConfig.gridToWorld(59.5f, 59.5f)
            val left = GameConfig.gridToWorld(-0.5f, 59.5f)
            moveTo(top.first, top.second); lineTo(right.first, right.second)
            lineTo(bottom.first, bottom.second); lineTo(left.first, left.second)
            close()
        }
        val tileW = 1180f; val tileH = tileW / 2f // 等距压扁 2:1 与网格同比例
        val c = center
        clipPath(diamond) {
            var row = -2
            while (row <= 2) {
                var col = -2
                while (col <= 2) {
                    val x = c.x + col * tileW + (if (row % 2 == 0) 0f else tileW / 2f)
                    val y = c.y + row * tileH
                    val r = Rect(x - tileW / 2f, y - tileH / 2f, x + tileW / 2f, y + tileH / 2f)
                    if (r.overlaps(visible)) {
                        drawImage(
                            tex,
                            dstOffset = IntOffset(r.left.roundToInt(), r.top.roundToInt()),
                            dstSize = IntSize(r.width.roundToInt(), r.height.roundToInt()),
                            alpha = a, filterQuality = FilterQuality.High
                        )
                    }
                    col++
                }
                row++
            }
        }
    }

    /**
     * 地面破裂+岩浆涌动：每段裂纹三层描边——外层焦黑裂口（随张开变宽）、
     * 中层暗红熔岩、芯层亮橙岩浆光（流动亮斑沿裂纹行进，脉冲呼吸）。
     * 前锋未到处不绘制；显现过程逐帧推进，无整网淡入。
     */
    private fun DrawScope.drawCracks(alpha: Float, tSec: Float, visible: Rect) {
        val lava = lavaIntensity(tSec)
        for (seg in CRACKS) {
            val reveal = segReveal(seg, tSec)
            if (reveal <= 0.01f) continue
            val open = segOpen(seg, tSec)
            val (ax, ay) = GameConfig.gridToWorld(seg.x0, seg.y0)
            val (bx0, by0) = GameConfig.gridToWorld(seg.x1, seg.y1)
            val bx = ax + (bx0 - ax) * reveal
            val by = ay + (by0 - ay) * reveal
            if (!visible.contains(Offset(ax, ay)) && !visible.contains(Offset(bx, by))) continue
            val a = Offset(ax, ay); val b = Offset(bx, by)
            val w = seg.width * (2.2f + 5.2f * open)
            // 岩浆热晕（裂口周围地面被烤亮，宽而淡）
            if (lava > 0.02f) drawLine(Color(0xFFFF5A10).copy(alpha = 0.13f * alpha * lava * open),
                a, b, strokeWidth = w * 2.6f, cap = StrokeCap.Round)
            // 焦黑裂口（带暖色晕边）
            drawLine(Color(0xFF1A0D08).copy(alpha = 0.88f * alpha), a, b,
                strokeWidth = w, cap = StrokeCap.Round)
            drawLine(Color(0xFF3A1408).copy(alpha = 0.55f * alpha), a, b,
                strokeWidth = w * 0.62f, cap = StrokeCap.Round)
            if (lava > 0.02f && open > 0.05f) {
                val flow = 0.72f + 0.28f * sin(tSec * 2.1f + seg.seed * 1.37f)
                // 暗红熔岩层
                drawLine(Color(0xFFB83A08).copy(alpha = 0.85f * alpha * lava * open), a, b,
                    strokeWidth = w * 0.55f, cap = StrokeCap.Round)
                // 亮橙岩浆芯（涌动呼吸）
                drawLine(Color(0xFFFF7A18).copy(alpha = 0.9f * alpha * lava * open * flow), a, b,
                    strokeWidth = w * 0.3f, cap = StrokeCap.Round)
                // 流动亮斑：沿段行进的炽白熔岩滴（涌动感）
                val fp = (tSec * 0.45f + seg.seed * 0.618f).mod(1f)
                val fx = ax + (bx - ax) * fp; val fy = ay + (by - ay) * fp
                val fr = w * 0.17f * (0.6f + 0.4f * sin(PI.toFloat() * fp))
                drawCircle(Color(0xFFFFC46B).copy(alpha = 0.55f * alpha * lava * open),
                    radius = fr, center = Offset(fx, fy))
            }
        }
    }

    /**
     * 岩浆池+喷溅：节点处不规则熔岩池（多边形胀缩、 crust 暗斑漂移），
     * 熔岩滴抛物喷溅、火星升腾。池形为噪声多边形，绝非圆圈。
     */
    private fun DrawScope.drawLavaNodes(alpha: Float, tSec: Float, visible: Rect) {
        val lava = lavaIntensity(tSec)
        if (lava <= 0.02f) return
        LAVA_NODES.forEachIndexed { idx, (gx, gy) ->
            val act = smoothstep(nodeActiveSec(idx), nodeActiveSec(idx) + 2.2f, tSec)
            if (act <= 0.02f) return
            val (wx, wy) = GameConfig.gridToWorld(gx, gy)
            if (!visible.contains(Offset(wx, wy))) return
            val inten = alpha * lava * act
            val breathe = 0.88f + 0.12f * sin(tSec * 1.6f + idx * 2.3f)
            val rw = (58f + 30f * act) * breathe
            // 熔岩池：噪声多边形（等距压扁），外暗红内亮橙
            for ((scale, col, ca) in listOf(
                Triple(1f, Color(0xFF8A2406), 0.75f),
                Triple(0.72f, Color(0xFFE85A10), 0.85f),
                Triple(0.45f, Color(0xFFFFA63E), 0.9f)
            )) {
                val pool = Path()
                val n = 11
                for (k in 0 until n) {
                    val ang = k * 2f * PI.toFloat() / n
                    val noise = 0.78f + 0.34f * abs(sin(idx * 7.1f + k * 2.39f))
                    val px = wx + cos(ang) * rw * scale * noise
                    val py = wy + sin(ang) * rw * 0.5f * scale * noise
                    if (k == 0) pool.moveTo(px, py) else pool.lineTo(px, py)
                }
                pool.close()
                drawPath(pool, col.copy(alpha = ca * inten))
            }
            // 喷溅熔岩滴：抛物线飞溅后落回池面
            for (s in 0 until 7) {
                val cyc = (tSec / 1.15f + (idx * 7 + s) * 0.618f).mod(1f)
                val dir = sin((idx * 13 + s * 7) * 2.39f)
                val px = wx + dir * 52f * cyc
                val py = wy - (120f * cyc * (1f - cyc) * 2.2f) + 14f * cyc
                val r = (3.2f + 2.4f * sin((idx + s) * 3.1f)) * (1f - cyc * 0.45f)
                drawCircle(Color(0xFFFFB84E).copy(alpha = 0.9f * inten * (1f - cyc * 0.5f)),
                    radius = r.coerceAtLeast(1.2f), center = Offset(px, py))
            }
            // 火星升腾
            for (s in 0 until 9) {
                val cyc = (tSec / 2.6f + (idx * 11 + s) * 0.382f).mod(1f)
                val px = wx + sin((idx * 5 + s) * 2.7f + tSec * 0.9f) * (16f + 30f * cyc)
                val py = wy - cyc * 190f
                drawCircle(Color(0xFFFFD28A).copy(alpha = 0.75f * inten * (1f - cyc)),
                    radius = 2.4f * (1f - cyc * 0.6f), center = Offset(px, py))
            }
        }
    }

    /**
     * 山体崩塌（背景区）：落石自刀山山体剥落、重力加速滚落旋转，
     * 砸落山脚激起尘烟团与碎石；山腰持续尘烟弥漫。只在背景山海区，
     * 与菱形内事件互不越界（背景自身灾变）。
     */
    private fun DrawScope.drawMountainCollapse(alpha: Float, tSec: Float, visible: Rect) {
        val inten = alpha * collapseIntensity(tSec)
        if (inten <= 0.02f) return
        val c = center
        // 山腰尘烟带：不规则横向烟团缓慢扩散（崩塌扬尘）
        val dustZones = listOf(-1150f to -430f, 1050f to -450f, -1480f to -180f, 1480f to -220f)
        dustZones.forEachIndexed { zi, (zx, zy) ->
            for (k in 0 until 5) {
                val cyc = (tSec / 6.5f + (zi * 5 + k) * 0.2f).mod(1f)
                val px = c.x + zx + sin((zi * 9 + k) * 2.1f) * 190f + cyc * 130f
                val py = c.y + zy + cos((zi * 7 + k) * 1.7f) * 46f - cyc * 34f
                val rw = 130f + 190f * cyc
                drawOval(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF6B5546).copy(alpha = 0.20f * inten * (1f - cyc)),
                            Color.Transparent),
                        center = Offset(px, py), radius = rw
                    ),
                    topLeft = Offset(px - rw, py - rw * 0.32f),
                    size = Size(rw * 2f, rw * 0.64f)
                )
            }
        }
        // 落石
        for (rock in ROCKS) {
            val cyc = rockCycle(rock, tSec)
            if (cyc < 0f) continue
            val sx = c.x + rock.ox; val sy = c.y + rock.oy
            if (cyc < 0.62f) {
                // 滚落：重力加速（位移∝u²）+ 横向滚动 + 旋转
                val u = cyc / 0.62f
                val px = sx + sin(rock.seed * 2.39f) * 90f * u
                val py = sy + rock.fallH * u * u
                if (!visible.contains(Offset(px, py))) continue
                val fade = smoothstep(0f, 0.06f, cyc)
                rotate(degrees = u * (260f + rock.seed % 5 * 70f), pivot = Offset(px, py)) {
                    val s = rock.size
                    val poly = Path().apply {
                        moveTo(px - s, py + s * 0.55f)
                        lineTo(px - s * 0.45f, py - s * 0.8f)
                        lineTo(px + s * 0.35f, py - s)
                        lineTo(px + s, py - s * 0.2f)
                        lineTo(px + s * 0.6f, py + s * 0.75f)
                        close()
                    }
                    drawPath(poly, Color(0xFF5A4A3E).copy(alpha = 0.92f * inten * fade))
                    drawPath(poly, Color(0xFF9A8468).copy(alpha = 0.5f * inten * fade),
                        style = Stroke(width = 2f))
                }
                // 拖尾尘线
                drawLine(
                    Color(0xFF8A7460).copy(alpha = 0.28f * inten * fade),
                    Offset(px, py - rock.size - 26f * u), Offset(px, py - rock.size * 0.4f),
                    strokeWidth = rock.size * 0.7f, cap = StrokeCap.Round
                )
            } else {
                // 砸落：尘烟团扩散 + 碎石飞溅
                val u = (cyc - 0.62f) / 0.38f
                val px = sx + sin(rock.seed * 2.39f) * 90f
                val py = sy + rock.fallH
                if (!visible.contains(Offset(px, py))) continue
                val rw = rock.size * (1.6f + 3.4f * u)
                drawOval(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF7A6250).copy(alpha = 0.34f * inten * (1f - u)),
                            Color.Transparent),
                        center = Offset(px, py), radius = rw
                    ),
                    topLeft = Offset(px - rw, py - rw * 0.4f),
                    size = Size(rw * 2f, rw * 0.8f)
                )
                for (s in 0 until 4) {
                    val dir = sin((rock.seed * 7 + s * 3) * 2.1f)
                    val fx = px + dir * (30f + 70f * u)
                    val fy = py - 46f * u * (1f - u) * 2f
                    drawCircle(Color(0xFF5A4A40).copy(alpha = 0.8f * inten * (1f - u)),
                        radius = 3.5f, center = Offset(fx, fy))
                }
            }
        }
    }
}

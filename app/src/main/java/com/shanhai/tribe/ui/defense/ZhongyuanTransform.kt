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
 *  1. 山体实体崩塌（S23）：背景山切成带岩层断面的实物碎块，整块剥离
 *     倾倒、重力加速滚落、撞击弹跳、堆积山脚留存，露出断面伤疤；
 *     粒子只作撞击尘烟辅助。只发生在背景山海区，不进菱形。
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

    // ---------------- 山体实体崩塌（S23：背景山切成实物碎块） ----------------

    /**
     * 山体碎块实体：直接从地狱底图的山体上切下（素材即背景山本身，
     * 带烘焙岩层断面厚度），静止时与底图严丝合缝；崩塌时整块剥离、
     * 倾倒、重力加速滚落、撞击弹跳衰减、堆积山脚留存不消失，
     * 原位露出断面伤疤（暗岩内层+岩浆裂纹）。粒子只作撞击尘烟辅助，
     * 不再用落石粒子冒充崩塌。坐标为底图像素（2816×1408）。
     */
    data class MountainChunk(
        val id: String, val plateX: Float, val plateY: Float,
        val plateW: Float, val plateH: Float,
        /** 切口多边形（底图坐标，伤疤绘制用） */
        val poly: FloatArray,
        /** 剥离时刻（小块先掉、大块后倾倒） */
        val detachSec: Float,
        /** 坠落高度（底图 px，落点即山脚堆积处） */
        val fallPx: Float,
        /** 横向漂移（顺坡向外） */
        val driftX: Float,
        /** 静止堆积倾角 */
        val restRot: Float
    )

    val MOUNTAIN_CHUNKS: List<MountainChunk> = listOf(
        MountainChunk("mchunk_l_peak", 140f, 205f, 540f, 415f, floatArrayOf(150f,330f,208f,286f,262f,229f,330f,205f,406f,209f,456f,226f,520f,250f,550f,292f,590f,332f,640f,400f,609f,455f,584f,487f,540f,560f,446f,586f,361f,569f,250f,580f,227f,551f,158f,519f,140f,470f,118f,414f,130f,374f), 7.8f, 240f, -105f, -13.2f),
        MountainChunk("mchunk_l_slope", 520f, 320f, 506f, 376f, floatArrayOf(560f,400f,631f,372f,693f,345f,800f,320f,864f,385f,942f,421f,990f,470f,985f,542f,969f,577f,920f,650f,813f,652f,732f,658f,640f,660f,619f,633f,571f,590f,520f,540f,526f,499f,555f,449f), 9.0f, 200f, -60f, 10.5f),
        MountainChunk("mchunk_l_ridge", 800f, 225f, 444f, 399f, floatArrayOf(830f,300f,920f,259f,961f,264f,1040f,225f,1108f,292f,1151f,353f,1210f,400f,1161f,469f,1135f,509f,1120f,580f,1052f,594f,953f,605f,900f,590f,879f,551f,846f,491f,800f,450f,804f,403f,821f,357f), 7.0f, 224f, 82f, 14.9f),
        MountainChunk("mchunk_r_tall", 1800f, 0f, 356f, 706f, floatArrayOf(1840f,10f,1909f,19f,1957f,17f,2030f,0f,2065f,88f,2081f,185f,2110f,300f,2103f,396f,2064f,521f,2050f,620f,1973f,633f,1958f,630f,1880f,660f,1833f,548f,1847f,448f,1800f,360f,1801f,237f,1808f,117f), 9.5f, 192f, 97f, 11.6f),
        MountainChunk("mchunk_r_spire1", 2140f, 190f, 318f, 548f, floatArrayOf(2170f,300f,2195f,271f,2270f,245f,2310f,190f,2334f,259f,2394f,354f,2420f,430f,2396f,519f,2388f,606f,2380f,680f,2304f,675f,2288f,687f,2210f,700f,2174f,639f,2170f,540f,2140f,480f,2152f,427f,2142f,367f), 8.3f, 216f, 120f, -16.0f),
        MountainChunk("mchunk_r_spire2", 2470f, 215f, 328f, 533f, floatArrayOf(2510f,330f,2562f,289f,2600f,243f,2640f,215f,2655f,306f,2734f,372f,2760f,470f,2755f,537f,2752f,617f,2720f,700f,2647f,710f,2590f,725f,2540f,710f,2518f,639f,2493f,565f,2470f,500f,2485f,460f,2516f,375f), 7.5f, 208f, 105f, 13.8f),
        MountainChunk("mchunk_l_foot", 230f, 510f, 460f, 320f, floatArrayOf(280f,560f,374f,543f,472f,542f,540f,510f,592f,571f,632f,621f,660f,680f,623f,712f,609f,765f,560f,800f,503f,782f,417f,804f,320f,790f,287f,746f,264f,731f,230f,680f,267f,639f,272f,608f), 5.7f, 152f, -127f, -9.4f),
        MountainChunk("mchunk_r_foot", 1970f, 550f, 440f, 330f, floatArrayOf(2030f,600f,2135f,572f,2165f,562f,2270f,550f,2301f,624f,2365f,679f,2380f,730f,2316f,775f,2312f,796f,2260f,850f,2178f,858f,2124f,830f,2050f,830f,2031f,771f,2008f,747f,1970f,710f,2004f,685f,1992f,636f), 6.2f, 144f, 135f, 8.8f),
        MountainChunk("mchunk_l_shard", 640f, 210f, 264f, 284f, floatArrayOf(640f,250f,698f,242f,748f,231f,790f,210f,813f,250f,855f,297f,880f,340f,854f,377f,807f,409f,790f,470f,720f,465f,697f,425f,650f,430f,672f,390f,665f,312f), 5.0f, 264f, -75f, -20.9f),
        MountainChunk("mchunk_r_shard", 2030f, 330f, 254f, 314f, floatArrayOf(2050f,380f,2083f,362f,2129f,345f,2180f,330f,2207f,379f,2213f,450f,2260f,500f,2233f,550f,2183f,589f,2140f,620f,2108f,594f,2084f,548f,2030f,520f,2013f,459f,2038f,426f), 5.4f, 256f, 90f, 19.8f),
        MountainChunk("mchunk_l_shard2", 80f, 420f, 272f, 322f, floatArrayOf(90f,470f,147f,436f,211f,434f,240f,420f,250f,461f,304f,520f,330f,580f,278f,617f,241f,691f,220f,720f,198f,720f,139f,665f,80f,660f,96f,585f,103f,553f), 4.7f, 192f, -90f, 17.1f),
        MountainChunk("mchunk_r_shard2", 2360f, 470f, 262f, 332f, floatArrayOf(2380f,520f,2417f,483f,2494f,493f,2520f,470f,2534f,509f,2558f,570f,2600f,640f,2548f,683f,2496f,732f,2480f,780f,2427f,739f,2375f,698f,2360f,680f,2374f,627f,2355f,558f), 5.9f, 176f, 112f, -12.1f),
    )

    /** 碎块运动状态（底图 px 偏移/倾角/阶段强度，确定性纯函数） */
    data class ChunkState(
        val dx: Float, val dy: Float, val rot: Float,
        /** 剥离前震颤裂缝强度 0..1 */
        val tremble: Float,
        /** 已剥离比例 0..1（伤疤显露） */
        val detached: Float,
        /** 撞击尘烟强度 0..1（每次落地爆发后衰减） */
        val impact: Float,
        val landed: Boolean
    )

    private const val GRAVITY = 520f // 底图 px/s²（巨山慢镜重力，电影感）

    /** 坠落时长：由重力与高度决定，不是匀速动画 */
    fun fallDuration(chunk: MountainChunk): Float =
        kotlin.math.sqrt(2f * chunk.fallPx / GRAVITY)

    fun chunkState(chunk: MountainChunk, tSec: Float): ChunkState {
        val trembleStart = chunk.detachSec - 1.7f
        if (tSec < trembleStart) return ChunkState(0f, 0f, 0f, 0f, 0f, 0f, false)
        if (tSec < chunk.detachSec) {
            // 裂缝震动：振幅渐强、微倾，整块仍嵌在山体上
            val k = smoothstep(trembleStart, chunk.detachSec, tSec)
            val shake = sin(tSec * 34f + chunk.plateX) * 2.6f * k
            return ChunkState(shake, abs(shake) * 0.4f, chunk.restRot * 0.045f * k,
                k, k * 0.25f, 0f, false)
        }
        val tau = tSec - chunk.detachSec
        val tFall = fallDuration(chunk)
        val detached = smoothstep(0f, 0.35f, tau)
        if (tau < tFall) {
            // 倾倒坠落：位移∝τ² 重力加速，倾角加速打开，顺坡漂移
            val u = tau / tFall
            return ChunkState(
                dx = chunk.driftX * u * u,
                dy = 0.5f * GRAVITY * tau * tau,
                rot = chunk.restRot * (0.15f + 0.7f * u * u),
                tremble = 1f, detached = detached, impact = 0f, landed = false
            )
        }
        // 撞击山脚：两次弹跳衰减（抛物回弹）+ 倾角收敛，尘烟爆发衰减
        var bt = tau - tFall
        var bounceY = 0f; var impact = 0f
        val amps = floatArrayOf(0.075f, 0.032f, 0.012f)
        val durs = floatArrayOf(0.42f, 0.32f, 0.24f)
        for (i in amps.indices) {
            if (bt < durs[i]) {
                val u = bt / durs[i]
                bounceY = -chunk.fallPx * amps[i] * 4f * u * (1f - u)
                impact = (1f - u) * (1f - i * 0.35f)
                break
            }
            bt -= durs[i]
        }
        val settle = smoothstep(0f, 1.0f, tau - tFall)
        return ChunkState(
            dx = chunk.driftX, dy = chunk.fallPx + bounceY,
            rot = chunk.restRot * (0.85f + 0.15f * settle),
            tremble = 1f, detached = 1f, impact = impact, landed = true
        )
    }

    /** 全部碎块是否已堆积静止（防守期恒真，堆积留存） */
    fun allChunksLanded(tSec: Float): Boolean =
        MOUNTAIN_CHUNKS.all { chunkState(it, tSec).landed && chunkState(it, tSec).impact <= 0.01f }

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
        drawMountainCollapse(alpha, tSec, visible, context)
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

    // 底图 px -> 世界坐标（与 TerrainRenderer.plateRect 同标定）
    private fun plateToWorld(px: Float, py: Float): Offset {
        val c = center
        return Offset(
            c.x + (px - 1404f) / 670f * 1440f,
            c.y + (py - 700f) / 345.5f * 720f
        )
    }
    private val plateScaleX = 1440f / 670f
    private val plateScaleY = 720f / 345.5f

    /**
     * 山体实体崩塌（背景区）：碎块整块剥离倾倒滚落、撞击弹跳、堆积山脚
     * 留存；原位露出断面伤疤。尘烟仅在撞击点辅助。碎块静止时与底图山体
     * 重合（同素材），随 hellAlpha 同步显现，无贴图感跳变。
     */
    private fun DrawScope.drawMountainCollapse(
        alpha: Float, tSec: Float, visible: Rect, context: Context
    ) {
        if (alpha <= 0.02f) return
        // 1) 断面伤疤：烘焙岩层内层纹理（暗岩+岩浆脉、不规则侵蚀边），
        //    碎块离开后渐露——不是几何多边形、没有辐条线
        for (chunk in MOUNTAIN_CHUNKS) {
            val st = chunkState(chunk, tSec)
            if (st.detached <= 0.02f) continue
            val scar = ArtAssets.festival(context, chunk.id.replace("mchunk", "mscar")) ?: continue
            val origin = plateToWorld(chunk.plateX, chunk.plateY)
            val w = chunk.plateW * plateScaleX
            val h = chunk.plateH * plateScaleY
            if (!Rect(origin.x, origin.y, origin.x + w, origin.y + h).overlaps(visible)) continue
            drawImage(
                scar,
                dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                alpha = alpha * st.detached, filterQuality = FilterQuality.High
            )
        }
        // 2) 碎块实体（按底图 Y 排序，堆积后互相遮挡自然）
        for (chunk in MOUNTAIN_CHUNKS.sortedBy { it.plateY + it.plateH }) {
            val st = chunkState(chunk, tSec)
            val img = ArtAssets.festival(context, chunk.id) ?: continue
            val origin = plateToWorld(chunk.plateX + st.dx, chunk.plateY + st.dy)
            val w = chunk.plateW * plateScaleX
            val h = chunk.plateH * plateScaleY
            val rect = Rect(origin.x, origin.y, origin.x + w, origin.y + h)
            if (!rect.overlaps(visible)) continue
            val pivot = Offset(origin.x + w / 2f, origin.y + h * 0.62f)
            rotate(degrees = st.rot, pivot = pivot) {
                drawImage(
                    img,
                    dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                    dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                    alpha = alpha, filterQuality = FilterQuality.High
                )
                // 剥离前裂缝：碎块表面 jagged 裂纹随震颤显现
                if (st.tremble > 0.03f && st.detached < 0.9f) {
                    val rnd = Random(chunk.id.hashCode())
                    repeat(5) {
                        var px = origin.x + w * (0.2f + rnd.nextFloat() * 0.6f)
                        var py = origin.y + h * 0.12f
                        repeat(4) {
                            val nx = px + (rnd.nextFloat() - 0.5f) * w * 0.22f
                            val ny = py + h * (0.1f + rnd.nextFloat() * 0.12f)
                            drawLine(Color(0xFF0A0503).copy(alpha = 0.75f * alpha * st.tremble),
                                Offset(px, py), Offset(nx, ny),
                                strokeWidth = 3.6f, cap = StrokeCap.Round)
                            drawLine(Color(0xFFFF7A18).copy(alpha = 0.4f * alpha * st.tremble),
                                Offset(px, py), Offset(nx, ny),
                                strokeWidth = 1.5f, cap = StrokeCap.Round)
                            px = nx; py = ny
                        }
                    }
                }
            }
            // 3) 撞击尘烟+碎石飞溅（辅助，落点山脚）
            if (st.impact > 0.02f) {
                val foot = Offset(origin.x + w / 2f, origin.y + h * 0.94f)
                val rw = w * (0.34f + 0.5f * (1f - st.impact))
                drawOval(
                    brush = Brush.radialGradient(
                        listOf(Color(0xFF7A5A44).copy(alpha = 0.42f * alpha * st.impact),
                            Color.Transparent),
                        center = foot, radius = rw
                    ),
                    topLeft = Offset(foot.x - rw, foot.y - rw * 0.36f),
                    size = Size(rw * 2f, rw * 0.72f)
                )
                for (s in 0 until 7) {
                    val dir = sin((chunk.id.hashCode() + s * 7) * 2.1f)
                    val u = 1f - st.impact
                    drawCircle(
                        Color(0xFF4A382C).copy(alpha = 0.85f * alpha * st.impact),
                        radius = 4f + (s % 3) * 2.4f,
                        center = Offset(foot.x + dir * w * 0.42f * u,
                            foot.y - 90f * u * (1f - u) * 2f)
                    )
                }
            }
        }
        // 山腰余尘（崩塌扬尘，低强度辅助）
        val inten = alpha * collapseIntensity(tSec)
        if (inten > 0.02f) {
            val c = center
            val dustZones = listOf(-1150f to -430f, 1050f to -450f)
            dustZones.forEachIndexed { zi, (zx, zy) ->
                for (k in 0 until 4) {
                    val cyc = (tSec / 6.5f + (zi * 4 + k) * 0.25f).mod(1f)
                    val px = c.x + zx + sin((zi * 9 + k) * 2.1f) * 190f + cyc * 130f
                    val py = c.y + zy + cos((zi * 7 + k) * 1.7f) * 46f - cyc * 34f
                    val rw = 150f + 200f * cyc
                    drawOval(
                        brush = Brush.radialGradient(
                            listOf(Color(0xFF6B5546).copy(alpha = 0.13f * inten * (1f - cyc)),
                                Color.Transparent),
                            center = Offset(px, py), radius = rw
                        ),
                        topLeft = Offset(px - rw, py - rw * 0.32f),
                        size = Size(rw * 2f, rw * 0.64f)
                    )
                }
            }
        }
    }
}

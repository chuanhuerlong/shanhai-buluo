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
 * S24 顺序（用户定）：先天崩地裂、再变化九幽炼狱，因果分明——
 *  0–6.5s 天崩地裂（正常山海上发生）：地震→大地崩裂（裂纹蔓延张开、
 *     岩浆喷涌，菱形内主角）→山体破碎分级（只有最高的山断大块整块
 *     倾倒、落点避开菱形；其余山只掉碎片）→尘烟沉降。此时无鬼影、
 *     无黑化。
 *  6–11s 九幽炼狱：背景山海黑化刀山火海/森罗地狱（碎块/伤疤纹理由
 *     世界版交叉溶解为地狱版），鬼影/村民突变/锚点此时才登场
 *     （见 ZhongyuanMapEvent/FestivalEnvironment 时序）。
 * 电影质感：重力坠落、单次撞击沉降（无动画片式多次弹跳）、尘烟
 * 体积光、镜头慢推+冲击震，杜绝扁平夸张。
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

    /** 天崩地裂阶段终点（秒）：此前只有地质灾变，无黑化无鬼影 */
    const val CATACLYSM_END_SEC = 6.5f
    /** 九幽炼狱变化窗口（秒）：背景黑化与鬼影登场 */
    const val HELL_START_SEC = 6.0f
    const val HELL_END_SEC = 11.0f

    /** 山体崩塌强度：天崩地裂期 0.8s 起、2.5–5s 最盛、尘烟沉降后转余尘 */
    fun collapseIntensity(tSec: Float): Float =
        smoothstep(0.5f, 3.6f, tSec) * (1f - 0.55f * smoothstep(5.5f, 8f, tSec))

    /** 大地崩裂总进度 0..1：0.6s 第一道裂纹，5.2s 全网贯通（主角，先于黑化） */
    fun crackProgress(tSec: Float): Float = smoothstep(0.6f, 5.2f, tSec)

    /** 岩浆涌动强度：裂口张开后 2.0s 起涌，5s 峰值，防守全程保持 */
    fun lavaIntensity(tSec: Float): Float =
        smoothstep(2.0f, 5.0f, tSec) * (0.85f + 0.15f * smoothstep(10.5f, 12.5f, tSec))

    /** 焦土纹理溶解：崩裂后 3.0–8.0s 渐进吞没草地（不硬切） */
    fun scorchedAlpha(tSec: Float): Float = 0.78f * smoothstep(2.2f, 7.0f, tSec)

    // ---------------- 裂纹网络（确定性生成，菱形内） ----------------

    data class CrackSeg(
        val x0: Float, val y0: Float, val x1: Float, val y1: Float,
        /** 该段被裂纹前锋到达的时刻 */
        val revealSec: Float, val width: Float, val seed: Int
    )

    /** 裂纹源头：四处裂隙锚点 + 大殿四周地面（地震震中） */
    private val CRACK_SOURCES = listOf(
        16f to 22f, 44f to 20f, 20f to 42f, 42f to 40f,
        29f to 29f, 24f to 24f, 35f to 34f, 29f to 15f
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
            val startSec = 0.6f + si * 0.2f
            repeat(3) { branch ->
                var x = sx; var y = sy
                var ang = rnd.nextFloat() * 2f * PI.toFloat()
                var dist = 0f
                val steps = 18 + rnd.nextInt(9)
                repeat(steps) { step ->
                    ang += (rnd.nextFloat() - 0.5f) * 1.25f
                    val len = 1.0f + rnd.nextFloat() * 1.05f
                    val nx = x + cos(ang) * len
                    val ny = y + sin(ang) * len * 0.82f
                    val (cx, cy) = ZhongyuanMapEvent.clampToDiamond(nx, ny)
                    dist += len
                    out += CrackSeg(
                        x, y, cx, cy,
                        revealSec = startSec + dist * 0.085f,
                        width = (9.2f - step * 0.34f).coerceAtLeast(2.6f),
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
                                revealSec = startSec + bdist * 0.085f,
                                width = (3.4f - bs * 0.5f).coerceAtLeast(1.3f),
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
        smoothstep(seg.revealSec + 0.25f, seg.revealSec + 2.2f, tSec)

    // ---------------- 山体实体崩塌（S23：背景山切成实物碎块） ----------------

    /**
     * 山体碎块实体：直接从地狱底图的山体上切下（素材即背景山本身，
     * 带烘焙岩层断面厚度），静止时与底图严丝合缝；崩塌时整块剥离、
     * 倾倒、重力加速滚落、撞击弹跳衰减、堆积山脚留存不消失，
     * 原位露出断面伤疤（暗岩内层+岩浆裂纹）。粒子只作撞击尘烟辅助，
     * 不再用落石粒子冒充崩塌。坐标为底图像素（2816×1408）。
     */
    /** 山体破碎分级（S24 用户定）：只有最高的山断大块，其余只掉碎片 */
    enum class ChunkKind { BIG, SHARD }

    data class MountainChunk(
        val id: String, val kind: ChunkKind,
        val plateX: Float, val plateY: Float,
        val plateW: Float, val plateH: Float,
        /** 切口多边形（底图坐标，落点避菱形断言用） */
        val poly: FloatArray,
        /** 剥离时刻（碎片 1.9–3.5s 先掉、最高山大块 4.1s 断裂倾倒） */
        val detachSec: Float,
        /** 坠落高度（底图 px） */
        val fallPx: Float,
        /** 横向漂移（顺坡向外；大块向东落背景山脚，避开菱形） */
        val driftX: Float,
        /** 静止堆积倾角 */
        val restRot: Float
    ) {
        /** 世界版素材（天崩地裂期，正常山体） */
        val worldAsset: String get() = "wchunk_$id"
        /** 地狱版素材（九幽炼狱期，刀山碎块） */
        val hellAsset: String get() = "mchunk_$id"
        val worldScar: String get() = "wscar_$id"
        val hellScar: String get() = "mscar_$id"
    }

    val MOUNTAIN_CHUNKS: List<MountainChunk> = listOf(
        MountainChunk("r_tall", ChunkKind.BIG, 1800f, 0f, 340f, 690f, floatArrayOf(1840f,10f,1909f,19f,1957f,17f,2030f,0f,2065f,88f,2081f,185f,2110f,300f,2103f,396f,2064f,521f,2050f,620f,1973f,633f,1958f,630f,1880f,660f,1833f,548f,1847f,448f,1800f,360f,1801f,237f,1808f,117f), 4.1f, 170f, 310f, 7.0f),
        MountainChunk("shard_l_peak", ChunkKind.SHARD, 383f, 307f, 109f, 105f, floatArrayOf(475f,350f,470f,371f,454f,395f,423f,387f,399f,379f,383f,361f,394f,341f,399f,320f,422f,308f,452f,307f,459f,334f), 2.2f, 151f, -96f, -18f),
        MountainChunk("shard_l_ridge", ChunkKind.SHARD, 923f, 319f, 94f, 94f, floatArrayOf(1000f,360f,998f,381f,979f,396f,955f,388f,941f,379f,923f,369f,925f,351f,927f,326f,953f,319f,978f,324f,996f,339f), 2.8f, 151f, -160f, 14f),
        MountainChunk("shard_l_foot", ChunkKind.SHARD, 398f, 600f, 85f, 98f, floatArrayOf(463f,640f,466f,660f,448f,674f,423f,681f,409f,660f,398f,648f,400f,632f,408f,618f,423f,600f,442f,615f,463f,621f), 1.9f, 122f, -88f, 16f),
        MountainChunk("shard_l_far", ChunkKind.SHARD, 159f, 457f, 92f, 112f, floatArrayOf(227f,500f,234f,525f,216f,541f,193f,552f,179f,526f,170f,509f,159f,486f,173f,465f,195f,463f,217f,457f,228f,478f), 2.5f, 136f, -64f, -20f),
        MountainChunk("shard_mid_hill", ChunkKind.SHARD, 1076f, 261f, 108f, 89f, floatArrayOf(1167f,300f,1141f,312f,1137f,333f,1115f,324f,1088f,331f,1095f,306f,1076f,288f,1093f,273f,1113f,261f,1140f,261f,1145f,285f), 3.2f, 136f, -144f, 12f),
        MountainChunk("shard_r_spire1", ChunkKind.SHARD, 2236f, 391f, 98f, 100f, floatArrayOf(2317f,430f,2314f,454f,2296f,470f,2274f,474f,2254f,463f,2236f,444f,2246f,418f,2250f,391f,2275f,398f,2295f,393f,2311f,407f), 2.6f, 158f, 88f, -16f),
        MountainChunk("shard_r_spire2", ChunkKind.SHARD, 2574f, 432f, 105f, 106f, floatArrayOf(2662f,470f,2661f,498f,2642f,521f,2614f,507f,2588f,508f,2574f,483f,2576f,456f,2599f,444f,2615f,439f,2636f,432f,2660f,442f), 3.0f, 144f, 64f, 15f),
        MountainChunk("shard_r_foot", ChunkKind.SHARD, 2184f, 662f, 87f, 71f, floatArrayOf(2249f,690f,2254f,709f,2233f,716f,2215f,715f,2196f,714f,2184f,698f,2185f,681f,2196f,666f,2215f,662f,2232f,665f,2254f,670f), 2.0f, 115f, 104f, 10f),
        MountainChunk("shard_r_tallfrag", ChunkKind.SHARD, 1919f, 246f, 93f, 90f, floatArrayOf(1995f,280f,1991f,304f,1973f,316f,1955f,319f,1940f,307f,1919f,294f,1933f,270f,1943f,256f,1956f,246f,1971f,249f,1984f,261f), 3.5f, 172f, 152f, 20f),
        MountainChunk("shard_r_hill", ChunkKind.SHARD, 2435f, 609f, 108f, 84f, floatArrayOf(2526f,640f,2514f,657f,2497f,671f,2473f,676f,2459f,659f,2441f,649f,2435f,629f,2450f,612f,2474f,609f,2492f,618f,2509f,624f), 2.4f, 108f, 80f, -12f),
    )

    /** 底图坐标是否在基地菱形内（中心 1404,700 半宽 670 半高 345.5） */
    fun plateInDiamond(x: Float, y: Float): Boolean =
        abs(x - 1404f) / 670f + abs(y - 700f) / 345.5f < 1f

    /** 碎块堆积落点多边形（平移后）：大块与碎片全避开菱形（单测断言） */
    fun chunkLandedPoly(chunk: MountainChunk): List<Pair<Float, Float>> =
        (chunk.poly.indices step 2).map {
            (chunk.poly[it] + chunk.driftX) to (chunk.poly[it + 1] + chunk.fallPx)
        }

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
            val shake = sin(tSec * 26f + chunk.plateX) * 1.7f * k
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
        // 撞击山脚（电影物理）：巨岩不弹跳——单次沉降压实（微回弹 1.6%
        // 一次）+ 倾角阻尼收敛，冲击尘烟爆发后长衰减
        val bt = tau - tFall
        var bounceY = 0f; var impact = 0f
        if (bt < 0.55f) {
            val u = bt / 0.55f
            bounceY = -chunk.fallPx * 0.016f * 4f * u * (1f - u)
        }
        impact = kotlin.math.exp(-bt * 1.35f) // 尘烟长尾沉降，非瞬间消失
        val settle = smoothstep(0f, 1.4f, bt)
        return ChunkState(
            dx = chunk.driftX, dy = chunk.fallPx + bounceY,
            rot = chunk.restRot * (0.85f + 0.15f * settle),
            tremble = 1f, detached = 1f, impact = impact, landed = true
        )
    }

    /** 全部碎块是否已堆积静止（防守期恒真，堆积留存） */
    fun allChunksLanded(tSec: Float): Boolean =
        MOUNTAIN_CHUNKS.all { chunkState(it, tSec).landed && chunkState(it, tSec).impact <= 0.15f }

    // ---------------- 岩浆节点（池/喷溅源，菱形内） ----------------

    /** 岩浆池节点 = 裂纹源头（裂口交汇处岩浆汇聚喷涌） */
    val LAVA_NODES: List<Pair<Float, Float>> = CRACK_SOURCES

    fun nodeActiveSec(index: Int): Float = 2.4f + index * 0.45f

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
        alpha: Float, tSec: Float, visible: Rect, context: Context,
        hellAlpha: Float = 0f
    ) {
        if (alpha <= 0.01f) return
        drawMountainCollapse(alpha, tSec, visible, context, hellAlpha)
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
            val w = seg.width * (1.5f + 2.9f * open)
            // 岩浆热晕（裂口周围地面被烤亮，宽而淡）
            if (lava > 0.02f) drawLine(Color(0xFFFF5A10).copy(alpha = 0.20f * alpha * lava * open),
                a, b, strokeWidth = w * 3.0f, cap = StrokeCap.Round)
            // 抬升断层受光边（裂口一侧地层翘起，电影光影非扁平线条）
            drawLine(Color(0xFF8A6A4E).copy(alpha = 0.5f * alpha * open),
                Offset(a.x, a.y - w * 0.42f), Offset(b.x, b.y - w * 0.42f),
                strokeWidth = w * 0.22f, cap = StrokeCap.Round)
            // 焦黑裂口（带暖色晕边）
            drawLine(Color(0xFF1A0D08).copy(alpha = 0.88f * alpha), a, b,
                strokeWidth = w, cap = StrokeCap.Round)
            drawLine(Color(0xFF3A1408).copy(alpha = 0.55f * alpha), a, b,
                strokeWidth = w * 0.62f, cap = StrokeCap.Round)
            if (lava > 0.02f && open > 0.05f) {
                val flow = 0.72f + 0.28f * sin(tSec * 2.1f + seg.seed * 1.37f)
                // 暗红熔岩层
                drawLine(Color(0xFFB83A08).copy(alpha = 0.85f * alpha * lava * open), a, b,
                    strokeWidth = w * 0.34f, cap = StrokeCap.Round)
                // 亮橙岩浆芯（涌动呼吸）
                drawLine(Color(0xFFFF7A18).copy(alpha = 0.9f * alpha * lava * open * flow), a, b,
                    strokeWidth = w * 0.16f, cap = StrokeCap.Round)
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
            val rw = (54f + 28f * act) * breathe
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
        alpha: Float, tSec: Float, visible: Rect, context: Context,
        hellAlpha: Float = 0f
    ) {
        if (alpha <= 0.02f) return
        val hell = hellAlpha.coerceIn(0f, 1f)
        // 1) 断面伤疤：世界版（新鲜断面）→地狱版（岩浆脉）随黑化交叉溶解
        for (chunk in MOUNTAIN_CHUNKS) {
            val st = chunkState(chunk, tSec)
            if (st.detached <= 0.02f) continue
            val origin = plateToWorld(chunk.plateX, chunk.plateY)
            val w = chunk.plateW * plateScaleX
            val h = chunk.plateH * plateScaleY
            if (!Rect(origin.x, origin.y, origin.x + w, origin.y + h).overlaps(visible)) continue
            for ((asset, aMul) in listOf(chunk.worldScar to (1f - hell),
                                         chunk.hellScar to hell)) {
                if (aMul <= 0.01f) continue
                val scar = ArtAssets.festival(context, asset) ?: continue
                drawImage(
                    scar,
                    dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                    dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                    alpha = alpha * st.detached * aMul, filterQuality = FilterQuality.High
                )
            }
        }
        // 2) 碎块实体：静止时不绘制（底图山体本身即实物，零贴图感）；
        //    震颤分离起淡入，世界版→地狱版随九幽变化交叉溶解
        for (chunk in MOUNTAIN_CHUNKS.sortedBy { it.plateY + it.plateH }) {
            val st = chunkState(chunk, tSec)
            val emerge = maxOf(st.tremble, st.detached)
            if (emerge <= 0.02f) continue
            val origin = plateToWorld(chunk.plateX + st.dx, chunk.plateY + st.dy)
            val w = chunk.plateW * plateScaleX
            val h = chunk.plateH * plateScaleY
            val rect = Rect(origin.x, origin.y, origin.x + w, origin.y + h)
            if (!rect.overlaps(visible)) continue
            val pivot = Offset(origin.x + w / 2f, origin.y + h * 0.62f)
            rotate(degrees = st.rot, pivot = pivot) {
                for ((asset, aMul) in listOf(chunk.worldAsset to (1f - hell),
                                             chunk.hellAsset to hell)) {
                    if (aMul <= 0.01f) continue
                    val img = ArtAssets.festival(context, asset) ?: continue
                    drawImage(
                        img,
                        dstOffset = IntOffset(origin.x.roundToInt(), origin.y.roundToInt()),
                        dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                        alpha = alpha * emerge * aMul, filterQuality = FilterQuality.High
                    )
                }
                // 剥离前裂缝：碎块表面 jagged 裂纹随震颤显现（暗裂+微光）
                if (st.tremble > 0.03f && st.detached < 0.9f) {
                    val rnd = Random(chunk.id.hashCode())
                    repeat(5) {
                        var px = origin.x + w * (0.2f + rnd.nextFloat() * 0.6f)
                        var py = origin.y + h * 0.12f
                        repeat(4) {
                            val nx = px + (rnd.nextFloat() - 0.5f) * w * 0.22f
                            val ny = py + h * (0.1f + rnd.nextFloat() * 0.12f)
                            drawLine(Color(0xFF0A0503).copy(alpha = 0.8f * alpha * st.tremble),
                                Offset(px, py), Offset(nx, ny),
                                strokeWidth = 3.6f, cap = StrokeCap.Round)
                            px = nx; py = ny
                        }
                    }
                }
            }
            // 3) 撞击尘烟（体积尘团长衰减+碎石飞溅，辅助非主体）
            if (st.impact > 0.02f) {
                val foot = Offset(origin.x + w / 2f, origin.y + h * 0.94f)
                val grow = 1f - st.impact
                val rw = w * (0.30f + 0.85f * grow)
                val dustCol = if (hell > 0.5f) Color(0xFF5A4034) else Color(0xFF9A8468)
                drawOval(
                    brush = Brush.radialGradient(
                        listOf(dustCol.copy(alpha = 0.50f * alpha * st.impact),
                            Color.Transparent),
                        center = foot, radius = rw
                    ),
                    topLeft = Offset(foot.x - rw, foot.y - rw * 0.40f),
                    size = Size(rw * 2f, rw * 0.80f)
                )
                drawOval(
                    brush = Brush.radialGradient(
                        listOf(dustCol.copy(alpha = 0.32f * alpha * st.impact),
                            Color.Transparent),
                        center = Offset(foot.x, foot.y - rw * 0.35f), radius = rw * 0.7f
                    ),
                    topLeft = Offset(foot.x - rw * 0.7f, foot.y - rw * 0.35f - rw * 0.28f),
                    size = Size(rw * 1.4f, rw * 0.56f)
                )
                for (sp in 0 until 7) {
                    val dir = sin((chunk.id.hashCode() + sp * 7) * 2.1f)
                    val u = grow.coerceAtMost(0.55f) / 0.55f
                    drawCircle(
                        Color(0xFF4A382C).copy(alpha = 0.85f * alpha * st.impact),
                        radius = 4f + (sp % 3) * 2.4f,
                        center = Offset(foot.x + dir * w * 0.45f * u,
                            foot.y - 110f * u * (1f - u) * 2f)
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

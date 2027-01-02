package com.shanhai.tribe.ui.defense

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.ui.ArtAssets
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * S19 中元地图事件演出（用户澄清 + ChatGPT 路线）：征兆与地图联动——
 * 鬼影从地图里钻出来/边缘飞入/村民突变，鬼火黑雾纸钱从地图锚点冒出，
 * 而非屏幕上凭空渲染。全部实体走世界坐标 + gx+gy 深度进建筑同一
 * Y 排序队列（能被建筑遮挡）；状态为 elapsedSec 的确定性纯函数，
 * 与 15 秒倒计时同一时间基准，关掉全屏视频前 11 秒演出自成立。
 *
 * 时序（S20 无视频）：T-15~13 地震村民回头→T-13~10 裂隙/坟地先雾后鬼
 * 钻出→T-10~7 村民突变+边缘飞入+锚点依次亮鬼火→T-7~4 鬼影穿行建筑
 * 前后、纸钱从锚点扑镜→T-4~1.5 百鬼围城（14 只逼近大殿、锚点全开、
 * 岩浆喷涌、镜头轻震）→T-1.5~0 黑雾稍退、鬼影散入基地周围→自动开打。
 * 素材：生成图抠图 assets/art/festival/ghost_*.webp、villager_*.webp，
 * 缺失回退程序化幽影/村民色块。
 * S21 效果边界：全部实体/粒子位置经 [clampToDiamond] 钳制在基地菱形
 * 内（边缘飞入自菱形边缘进入、路径/散场不越界），不穿到背景山海去；
 * 背景本身另行黑化为刀山火海（FestivalEnvironment.hellAlpha）。
 */
object ZhongyuanMapEvent {

    const val ASSET_GHOST_CRAWL = "ghost_crawl"
    const val ASSET_GHOST_FLY = "ghost_fly"
    const val ASSET_GHOST_MUTANT = "ghost_mutant"
    const val ASSET_VILLAGER_OLD = "villager_old"
    const val ASSET_VILLAGER_FEMALE = "villager_female"
    val ALL_ASSETS = listOf(
        ASSET_GHOST_CRAWL, ASSET_GHOST_FLY, ASSET_GHOST_MUTANT,
        ASSET_VILLAGER_OLD, ASSET_VILLAGER_FEMALE
    )

    private fun smoothstep(a: Float, b: Float, x: Float): Float {
        if (b <= a) return if (x >= b) 1f else 0f
        val t = ((x - a) / (b - a)).coerceIn(0f, 1f)
        return t * t * (3f - 2f * t)
    }


    // ---------------- S21 效果边界：钳制在基地菱形内 ----------------

    /** 菱形内安全边距（格）：实体脚底距菱形四边至少 3 格 */
    const val BOUND_MIN = 3f
    const val BOUND_MAX = 56f
    /** 深度（gx+gy）下限：北侧留足精灵高度，鬼影头顶不探出菱形北边 */
    const val BOUND_DEPTH_MIN = 14f
    const val BOUND_DEPTH_MAX = 104f

    /**
     * 位置钳制进基地菱形（纯函数）：gx/gy 各钳 [BOUND_MIN, BOUND_MAX]，
     * 再钳深度和——动画只在菱形场景内活动，绝不穿到背景山海。
     */
    fun clampToDiamond(gx: Float, gy: Float): Pair<Float, Float> {
        var x = gx.coerceIn(BOUND_MIN, BOUND_MAX)
        var y = gy.coerceIn(BOUND_MIN, BOUND_MAX)
        val sum = x + y
        if (sum < BOUND_DEPTH_MIN) {
            val d = (BOUND_DEPTH_MIN - sum) / 2f; x += d; y += d
        } else if (sum > BOUND_DEPTH_MAX) {
            val d = (sum - BOUND_DEPTH_MAX) / 2f; x -= d; y -= d
        }
        return x.coerceIn(BOUND_MIN, BOUND_MAX) to y.coerceIn(BOUND_MIN, BOUND_MAX)
    }

    /** 位置是否在菱形安全区内（单测断言用） */
    fun insideDiamond(gx: Float, gy: Float): Boolean =
        gx in BOUND_MIN..BOUND_MAX && gy in BOUND_MIN..BOUND_MAX &&
            (gx + gy) in BOUND_DEPTH_MIN..BOUND_DEPTH_MAX

    // ---------------- 地图锚点：特效的来处 ----------------

    enum class AnchorType { GRAVE, BUILDING_SHADOW, CRACK, POND }

    data class Anchor(
        val type: AnchorType, val gx: Float, val gy: Float,
        /** 激活时刻（征兆 elapsedSec）：此前该锚点无任何特效 */
        val activationSec: Float, val seed: Int
    ) {
        val depth: Float get() = gx + gy
        fun world(): Offset {
            val (x, y) = GameConfig.gridToWorld(gx, gy)
            return Offset(x, y)
        }
    }

    /**
     * 锚点表：坟地/祭坛取残碑装饰位、地面裂隙取基地内空地、池塘取西南水边、
     * 建筑阴影取实际建筑背侧（gx-1,gy-1，北侧阴影）。激活依次爬升 2→8 秒。
     */
    fun anchors(buildingCells: List<Pair<Int, Int>>): List<Anchor> {
        val out = mutableListOf<Anchor>()
        // 坟地：残碑装饰位（DECOR 中 STELE 两处）+ 内圈火盆祭坛
        FestivalEnvironment.DECOR_CELLS.forEachIndexed { i, (gx, gy) ->
            when (FestivalEnvironment.DECOR_KINDS[i]) {
                FestivalEnvironment.DecorKind.STELE ->
                    out += Anchor(AnchorType.GRAVE, gx.toFloat(), gy.toFloat(), 3.0f + i * 0.22f, i)
                FestivalEnvironment.DecorKind.BRAZIER ->
                    out += Anchor(AnchorType.GRAVE, gx.toFloat(), gy.toFloat(), 4.2f + i * 0.18f, 40 + i)
                else -> {}
            }
        }
        // 地面裂隙：道路/荒地空地（基地核心外环）
        listOf(21f to 30f, 38f to 26f, 27f to 40f, 34f to 19f).forEachIndexed { i, (gx, gy) ->
            out += Anchor(AnchorType.CRACK, gx, gy, 2.2f + i * 1.1f, 80 + i)
        }
        // 水池：西南池塘边蓝鬼火低雾
        out += Anchor(AnchorType.POND, 17f, 37f, 5.0f, 90)
        out += Anchor(AnchorType.POND, 41f, 35f, 6.2f, 91)
        // 建筑阴影：取离中心较近的至多 6 栋建筑背侧，先蓝光后探头
        buildingCells
            .sortedBy { abs(it.first - 29) + abs(it.second - 29) }
            .take(6)
            .forEachIndexed { i, (gx, gy) ->
                out += Anchor(
                    AnchorType.BUILDING_SHADOW,
                    (gx - 1).toFloat(), (gy - 1).toFloat(),
                    3.6f + i * 0.7f, 100 + i
                )
            }
        // S21：锚点全部钳制在菱形内，特效来处不越界
        return out.map { a ->
            val (cx, cy) = clampToDiamond(a.gx, a.gy); a.copy(gx = cx, gy = cy)
        }
    }

    /** 锚点强度 0..1：激活后 1.6 秒爬升，高潮全开，散场（13.5s 后）稍退不消失 */
    fun anchorIntensity(a: Anchor, elapsedSec: Float): Float =
        smoothstep(a.activationSec, a.activationSec + 1.6f, elapsedSec) *
            (1f - 0.45f * smoothstep(13.5f, 15f, elapsedSec))

    // ---------------- 村民：平时游走，征兆突变 ----------------

    data class VillagerState(
        val index: Int, val gx: Float, val gy: Float, val facingLeft: Boolean,
        val walking: Boolean, /** 0 正常 → 1 已突变（村民本体淡出） */
        val transform: Float, val alert: Float, val alpha: Float
    ) {
        val depth: Float get() = gx + gy
    }

    const val VILLAGER_COUNT = 4
    /** 突变时刻（村民 0/1/2）；村民 3 不突变，惊逃向大殿 */
    val TRANSFORM_AT = listOf(5.6f, 7.8f, 9.6f)

    // 游走环路（绕大殿的道路圈，格坐标），各村民相位错开
    private val WAYPOINTS = listOf(
        23f to 23f, 29f to 21f, 36f to 23f, 38f to 30f,
        35f to 37f, 29f to 39f, 22f to 36f, 21f to 29f
    )

    /** 平时游走位置：环路匀速+停留（速度曲线含停顿），纯函数 */
    fun villagerAmbientPos(index: Int, ambientSec: Float): Pair<Float, Float> {
        val n = WAYPOINTS.size
        val period = 64f // 一圈 64 秒
        val phase = ((ambientSec + index * period / VILLAGER_COUNT) % period + period) % period
        val seg = phase / period * n
        val i0 = seg.toInt() % n
        val frac = seg - seg.toInt()
        // 每段前 70% 行走、后 30% 停留
        val move = smoothstep(0f, 0.7f, frac)
        val (x0, y0) = WAYPOINTS[i0]
        val (x1, y1) = WAYPOINTS[(i0 + 1) % n]
        return (x0 + (x1 - x0) * move) to (y0 + (y1 - y0) * move)
    }

    /**
     * 村民状态。omenElapsed=null 为平时游走；征兆中位置冻结在征兆开始
     * 时刻（ambientSec-omenElapsed，保证突变前后坐标连续），地震期回头
     * 抖动（alert），到突变时刻黑雾包裹淡出；征兆结束恢复游走（战后恢复）。
     */
    fun villager(index: Int, ambientSec: Float, omenElapsed: Float?): VillagerState {
        if (omenElapsed == null) {
            val (gx, gy) = villagerAmbientPos(index, ambientSec)
            val (nx, _) = villagerAmbientPos(index, ambientSec + 0.5f)
            val (cx, cy) = clampToDiamond(gx, gy)
            return VillagerState(index, cx, cy, nx < gx, true, 0f, 0f, 1f)
        }
        val t = omenElapsed
        val (fx, fy) = villagerAmbientPos(index, ambientSec - t)
        val alert = smoothstep(0.2f, 1.2f, t)
        val transformAt = TRANSFORM_AT.getOrNull(index)
        val transform = if (transformAt == null) 0f
            else smoothstep(transformAt, transformAt + 1.1f, t)
        // 村民 3 惊逃：向大殿（29.5,29.5）小跑后躲藏淡出
        var gx = fx; var gy = fy
        if (index == 3) {
            val flee = smoothstep(2f, 6f, t)
            gx = fx + (29.5f - fx) * flee * 0.55f
            gy = fy + (29.5f - fy) * flee * 0.55f
        }
        val alpha = 1f - transform // S20 无视频段，村民不退场（突变者已转鬼、惊逃者躲大殿）
        val (cx, cy) = clampToDiamond(gx, gy)
        return VillagerState(index, cx, cy, fx > 29.5f, false, transform, alert, alpha)
    }

    // ---------------- 鬼影实体：三来源 ----------------

    enum class GhostSource { GROUND, EDGE, MUTANT }

    data class GhostSpawn(
        val source: GhostSource, val atSec: Float,
        /** 出生格坐标（MUTANT 时为村民冻结位，运行时注入） */
        val gx: Float, val gy: Float, val villagerIndex: Int = -1,
        /** 游荡目标偏移（格） */
        val wanderDx: Float, val wanderDy: Float, val seed: Int
    )

    /**
     * 出生表：地面钻出 8 / 边缘飞入 3 / 村民突变 3，共 14 只（S20 高潮补强）。
     * 数量爬升：5s 时 3 只 → 8s 时 7 只 → 11s 时 11 只 → 高潮 12s 后 14 只。
     */
    val SPAWNS: List<GhostSpawn> = listOf(
        GhostSpawn(GhostSource.GROUND, 2.6f, 21f, 30f, wanderDx = 3f, wanderDy = -2f, seed = 1),
        GhostSpawn(GhostSource.GROUND, 3.4f, 44f, 29f, wanderDx = -3f, wanderDy = 2f, seed = 2),
        GhostSpawn(GhostSource.GROUND, 4.4f, 27f, 40f, wanderDx = 2f, wanderDy = -3f, seed = 3),
        GhostSpawn(GhostSource.MUTANT, TRANSFORM_AT[0], 0f, 0f, villagerIndex = 0,
            wanderDx = -2f, wanderDy = 3f, seed = 4),
        GhostSpawn(GhostSource.EDGE, 6.4f, 3f, 24f, wanderDx = 16f, wanderDy = 5f, seed = 5), // S21 自菱形西边缘飞入,
        GhostSpawn(GhostSource.GROUND, 7.0f, 38f, 26f, wanderDx = -4f, wanderDy = 1f, seed = 6),
        GhostSpawn(GhostSource.MUTANT, TRANSFORM_AT[1], 0f, 0f, villagerIndex = 1,
            wanderDx = 3f, wanderDy = 2f, seed = 7),
        GhostSpawn(GhostSource.EDGE, 8.4f, 24f, 3f, wanderDx = 5f, wanderDy = 16f, seed = 8), // S21 自菱形北边缘飞入,
        GhostSpawn(GhostSource.GROUND, 9.0f, 15f, 30f, wanderDx = 4f, wanderDy = -1f, seed = 9),
        GhostSpawn(GhostSource.MUTANT, TRANSFORM_AT[2], 0f, 0f, villagerIndex = 2,
            wanderDx = -3f, wanderDy = -2f, seed = 10),
        // S20 高潮补强：无视频段，11–12.2s 再钻出/飞入 4 只凑满百鬼围城
        GhostSpawn(GhostSource.GROUND, 10.4f, 34f, 19f, wanderDx = -2f, wanderDy = 4f, seed = 11),
        GhostSpawn(GhostSource.EDGE, 11.0f, 56f, 34f, wanderDx = -16f, wanderDy = -4f, seed = 12), // S21 自菱形东边缘飞入,
        GhostSpawn(GhostSource.GROUND, 11.6f, 44f, 38f, wanderDx = -5f, wanderDy = -3f, seed = 13),
        GhostSpawn(GhostSource.GROUND, 12.2f, 18f, 20f, wanderDx = 5f, wanderDy = 4f, seed = 14)
    )

    data class GhostState(
        val spawn: GhostSpawn, val gx: Float, val gy: Float,
        /** 显现度 0..1（钻出/飞入/突变渐显） */
        val emerge: Float, val alpha: Float, val facingLeft: Boolean,
        /** 离地高度（格，飞行型更高） */
        val lift: Float
    ) {
        val depth: Float get() = gx + gy
    }

    /**
     * 鬼影状态（纯函数）：出生前不存在（null）；地面型由扁平钻出
     * （emerge 驱动纵向展开+抬升），边缘型自地图外飞入深度区，
     * 突变型继承村民冻结坐标同朝向显现；高潮（11–13.5s）向大殿逼近
     * 收拢成围城圈，散场（13.5–15s）向外散入基地周围并稍淡，无硬切。
     */
    fun ghost(spawn: GhostSpawn, elapsedSec: Float, ambientSec: Float): GhostState? {
        val t = elapsedSec
        if (t < spawn.atSec) return null
        val age = t - spawn.atSec
        val emerge = smoothstep(0f, 1.2f, age)
        // S20 无视频退场：散场只稍淡至 0.55，开打瞬间由战斗接管
        val fadeOut = 1f - 0.45f * smoothstep(13.5f, 15f, t)
        val (sx, sy) = if (spawn.source == GhostSource.MUTANT) {
            val v = villager(spawn.villagerIndex, ambientSec, t)
            v.gx to v.gy
        } else spawn.gx to spawn.gy
        // 游荡：出生后缓向目标偏移并正弦徘徊（沿建筑间穿行）
        val travel = smoothstep(0.8f, 5.5f, age)
        val sway = 0.7f * sin(age * 0.55f + spawn.seed * 1.93f)
        var gx = sx + spawn.wanderDx * travel + sway * 0.6f
        var gy = sy + spawn.wanderDy * travel + sway * 0.4f
        // 高潮逼近大殿：收拢到大殿周围围城圈（半径按 seed 错开 6–10 格）
        val siege = smoothstep(11f, 13.2f, t) * (1f - smoothstep(13.5f, 15f, t))
        if (siege > 0.01f) {
            val ang = spawn.seed * 2.39996f // 黄金角散布围城位
            val rad = 6.5f + (spawn.seed % 4) * 1.3f
            val tx = 29.5f + rad * cos(ang); val ty = 29.5f + rad * sin(ang)
            gx += (tx - gx) * siege * 0.72f
            gy += (ty - gy) * siege * 0.72f
        }
        // 散场：自围城位向外散入基地周围
        val disperse = smoothstep(13.5f, 15f, t)
        if (disperse > 0.01f) {
            gx += (gx - 29.5f) * disperse * 0.35f
            gy += (gy - 29.5f) * disperse * 0.35f
        }
        val lift = when (spawn.source) {
            GhostSource.EDGE -> 1.6f * emerge + 0.25f * sin(age * 1.7f + spawn.seed)
            GhostSource.GROUND -> 0.35f * emerge + 0.12f * sin(age * 1.3f + spawn.seed)
            GhostSource.MUTANT -> 0.5f * emerge + 0.15f * sin(age * 1.5f + spawn.seed)
        }
        // S21：游荡/围城/散场全程钳制菱形内，不穿背景
        val (cgx, cgy) = clampToDiamond(gx, gy)
        return GhostState(
            spawn, cgx, cgy, emerge,
            alpha = emerge * fadeOut * 0.94f,
            facingLeft = spawn.wanderDx < 0,
            lift = lift
        )
    }

    fun ghostsAt(elapsedSec: Float, ambientSec: Float): List<GhostState> =
        SPAWNS.mapNotNull { ghost(it, elapsedSec, ambientSec) }

    // ---------------- 锚点粒子：先有来源，再有运动 ----------------

    data class AnchoredParticle(
        val anchor: Anchor, val gx: Float, val gy: Float,
        val lift: Float, val alpha: Float, val size: Float, val kind: Int // 0 鬼火 1 纸钱
    )

    /**
     * 锚点粒子（确定性纯函数）：每锚点固定槽位循环，出生点恒为锚点
     * 坐标，鬼火上升摇曳、纸钱自锚点飘起放大扑向镜头（南移+放大）；
     * 锚点未激活或强度 0 时无粒子——无凭空出现。
     */
    fun anchoredParticles(
        anchors: List<Anchor>, elapsedSec: Float, maxTotal: Int = 200
    ): List<AnchoredParticle> {
        val out = mutableListOf<AnchoredParticle>()
        for (a in anchors) {
            val inten = anchorIntensity(a, elapsedSec)
            if (inten <= 0.02f) continue
            val slots = when (a.type) {
                AnchorType.GRAVE -> 7; AnchorType.CRACK -> 5
                AnchorType.BUILDING_SHADOW -> 4; AnchorType.POND -> 6
            }
            for (s in 0 until slots) {
                val life = 3.4f
                val cyc = ((elapsedSec - a.activationSec) / life +
                    (a.seed * 7 + s * 13) % 10 / 10f).mod(1f)
                if (cyc < 0f) continue
                val kind = if (a.type == AnchorType.GRAVE && s % 3 == 2) 1 else 0
                val drift = sin((a.seed + s) * 2.39f) * 1.4f * cyc
                val gx = a.gx + drift * 0.7f + if (kind == 1) cyc * 2.2f else 0f
                val gy = a.gy + drift * 0.45f + if (kind == 1) cyc * 3.0f else 0f
                val lift = if (kind == 1) cyc * 2.6f else cyc * 1.7f
                val env = sin(PI.toFloat() * cyc.coerceIn(0f, 1f))
                val (pgx, pgy) = clampToDiamond(gx, gy) // S21 粒子不越菱形
                out += AnchoredParticle(
                    a, pgx, pgy, lift,
                    alpha = inten * env * if (kind == 1) 0.9f else 0.95f,
                    size = if (kind == 1) 0.55f + cyc * 1.15f else 0.5f + 0.5f * env,
                    kind = kind
                )
                if (out.size >= maxTotal) return out
            }
        }
        return out
    }

    // ---------------- 绘制（世界坐标，相机变换之下） ----------------

    /** 锚点地面层：裂隙黑雾上涌/坟地地雾/建筑阴影蓝光/池边低雾（建筑之前） */
    fun DrawScope.drawAnchorGround(
        cfg: FestivalEnvConfig, anchors: List<Anchor>, elapsedSec: Float
    ) {
        for (a in anchors) {
            // 裂隙/坟地在鬼钻出前先冒雾：激活前 0.8 秒预兆
            val pre = smoothstep(a.activationSec - 0.8f, a.activationSec, elapsedSec)
            val inten = maxOf(anchorIntensity(a, elapsedSec), pre * 0.45f)
            if (inten <= 0.02f) continue
            val w = a.world()
            val breathe = 0.85f + 0.15f * sin(elapsedSec * 1.9f + a.seed)
            // 地面黑雾团（等距椭圆贴地扩散）
            val rw = (95f + 55f * inten) * breathe
            drawOval(
                brush = Brush.radialGradient(
                    listOf(Color(0xFF0A1226).copy(alpha = 0.52f * inten),
                        Color(0xFF16264A).copy(alpha = 0.28f * inten), Color.Transparent),
                    center = w, radius = rw
                ),
                topLeft = Offset(w.x - rw, w.y - rw / 2f), size = Size(rw * 2f, rw)
            )
            when (a.type) {
                AnchorType.CRACK -> {
                    // 地面裂口：暗裂线+岩浆裂光，鬼由此钻出
                    val crack = Path().apply {
                        moveTo(w.x - 62f, w.y + 8f); lineTo(w.x - 24f, w.y - 6f)
                        lineTo(w.x + 6f, w.y + 10f); lineTo(w.x + 40f, w.y - 8f)
                        lineTo(w.x + 68f, w.y + 4f)
                        moveTo(w.x - 6f, w.y + 2f); lineTo(w.x + 14f, w.y + 22f)
                        moveTo(w.x + 18f, w.y - 2f); lineTo(w.x + 30f, w.y - 20f)
                    }
                    drawPath(crack, Color.Black.copy(alpha = 0.75f * inten),
                        style = Stroke(width = 7f))
                    // S22 裂口透岩浆光（原幽蓝裂光改熔岩橙，与地面破裂同源）
                    drawPath(crack, Color(0xFFFF7A18).copy(alpha = 0.6f * inten * breathe),
                        style = Stroke(width = 2.4f))
                }
                AnchorType.BUILDING_SHADOW, AnchorType.POND -> {
                    // 建筑后/池边先亮蓝光（鬼探头/鬼火之源）
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(cfg.particleColor.copy(alpha = 0.30f * inten * breathe),
                                Color.Transparent),
                            center = Offset(w.x, w.y - 26f), radius = 78f
                        ),
                        radius = 78f, center = Offset(w.x, w.y - 26f)
                    )
                }
                AnchorType.GRAVE -> {
                    drawCircle(
                        brush = Brush.radialGradient(
                            listOf(cfg.lanternColor.copy(alpha = 0.22f * inten * breathe),
                                Color.Transparent),
                            center = Offset(w.x, w.y - 18f), radius = 66f
                        ),
                        radius = 66f, center = Offset(w.x, w.y - 18f)
                    )
                }
            }
        }
    }

    /** 单个锚点粒子（鬼火泪滴/纸钱片），进 Y 排序队列按锚点深度绘制 */
    fun DrawScope.drawAnchoredParticle(
        cfg: FestivalEnvConfig, p: AnchoredParticle, elapsedSec: Float, context: Context
    ) {
        if (p.alpha <= 0.02f) return
        val (wx, wy) = GameConfig.gridToWorld(p.gx, p.gy)
        val cy = wy - p.lift * GameConfig.TILE_H * 1.6f
        if (p.kind == 1) {
            val sheet = ArtAssets.festival(context, FestivalEnvironment.ASSET_PAPER_SHEET)
            val sz = 26f * p.size
            rotate(
                degrees = 36f * sin(elapsedSec * 1.4f + p.anchor.seed + p.gx),
                pivot = Offset(wx, cy)
            ) {
                if (sheet != null) {
                    drawImage(sheet,
                        dstOffset = IntOffset((wx - sz / 2f).roundToInt(), (cy - sz / 2f).roundToInt()),
                        dstSize = IntSize(sz.roundToInt(), sz.roundToInt()),
                        alpha = p.alpha, filterQuality = FilterQuality.Medium)
                } else {
                    drawRect(Color(0xFFE8D9A8).copy(alpha = p.alpha),
                        topLeft = Offset(wx - sz / 2f, cy - sz * 0.32f),
                        size = Size(sz, sz * 0.64f))
                }
            }
            return
        }
        val s = 4.6f * p.size
        val flick = 0.85f + 0.15f * sin(elapsedSec * 9f + p.anchor.seed * 3f + p.gx)
        drawCircle(cfg.particleColor.copy(alpha = p.alpha * 0.16f),
            radius = s * 3.2f * flick, center = Offset(wx, cy))
        val fh = s * 2.9f * flick
        val flame = Path().apply {
            moveTo(wx, cy - fh)
            quadraticBezierTo(wx + s * 1.05f, cy - fh * 0.25f, wx + s * 0.55f, cy + s * 0.5f)
            quadraticBezierTo(wx, cy + s * 0.9f, wx - s * 0.55f, cy + s * 0.5f)
            quadraticBezierTo(wx - s * 1.05f, cy - fh * 0.25f, wx, cy - fh)
            close()
        }
        drawPath(flame, cfg.particleColor.copy(alpha = p.alpha * 0.78f))
        drawCircle(Color.White.copy(alpha = p.alpha * 0.9f),
            radius = s * 0.4f, center = Offset(wx, cy))
    }

    /** 村民绘制（平时游走/征兆 alert 抖动/突变黑雾包裹），脚底锚定格中心 */
    fun DrawScope.drawVillager(v: VillagerState, elapsedSec: Float, context: Context) {
        if (v.alpha <= 0.02f) return
        val (wx, wy) = GameConfig.gridToWorld(v.gx, v.gy)
        val baseY = wy + GameConfig.TILE_H / 2f
        val bob = if (v.walking) abs(sin(elapsedSec * 5.2f + v.index * 1.7f)) * 4f else 0f
        val shake = if (v.alert > 0.01f && v.transform < 0.9f)
            sin(elapsedSec * 31f + v.index * 7f) * 2.2f * v.alert else 0f
        // 脚下影子；突变中脚下黑雾包裹（与鬼影重叠过渡，非换贴图）
        drawOval(Color.Black.copy(alpha = 0.28f * v.alpha),
            topLeft = Offset(wx - 20f, baseY - 7f), size = Size(40f, 14f))
        if (v.transform > 0.02f) {
            val rw = 34f + 42f * v.transform
            drawOval(
                brush = Brush.radialGradient(
                    listOf(Color(0xFF0A1226).copy(alpha = 0.72f * v.transform),
                        Color.Transparent),
                    center = Offset(wx, baseY - 30f), radius = rw
                ),
                topLeft = Offset(wx - rw, baseY - 30f - rw * 0.8f),
                size = Size(rw * 2f, rw * 1.6f)
            )
        }
        val asset = if (v.index % 2 == 0) ASSET_VILLAGER_OLD else ASSET_VILLAGER_FEMALE
        val img = ArtAssets.festival(context, asset)
        val h = 100f
        if (img == null) {
            drawCircle(Color(0xFFC8A878).copy(alpha = v.alpha), 11f,
                Offset(wx + shake, baseY - h + 12f - bob))
            drawRect(Color(0xFF6A7A8A).copy(alpha = v.alpha),
                Offset(wx - 13f + shake, baseY - h + 22f - bob), Size(26f, h - 22f))
            return
        }
        val w = h * img.width / img.height
        withTransform({
            translate(wx + shake, baseY - bob)
            scale(if (v.facingLeft) -1f else 1f, 1f, Offset.Zero)
            translate(-w / 2f, -h)
        }) {
            drawImage(img, dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                alpha = v.alpha, filterQuality = FilterQuality.High)
        }
        // 突变蓝裂光闪烁
        if (v.transform in 0.05f..0.95f) {
            drawCircle(
                brush = Brush.radialGradient(
                    listOf(Color(0xFF5FD4FF).copy(alpha = 0.35f * sin(PI.toFloat() * v.transform)),
                        Color.Transparent),
                    center = Offset(wx, baseY - 44f), radius = 52f
                ),
                radius = 52f, center = Offset(wx, baseY - 44f)
            )
        }
    }

    /** 鬼影绘制：钻出纵向展开（扁平→完整）、飞行离地、突变同坐标显现 */
    fun DrawScope.drawGhost(g: GhostState, elapsedSec: Float, context: Context) {
        if (g.alpha <= 0.02f) return
        val (wx, wy) = GameConfig.gridToWorld(g.gx, g.gy)
        val baseY = wy + GameConfig.TILE_H / 2f - g.lift * GameConfig.TILE_H * 1.5f
        // 地面雾影（钻出点黑雾托底，离地越高越淡）
        val shadowA = g.alpha * (0.5f - 0.22f * g.lift.coerceAtMost(1.6f)).coerceAtLeast(0.12f)
        drawOval(
            brush = Brush.radialGradient(
                listOf(Color(0xFF0A1226).copy(alpha = shadowA), Color.Transparent),
                center = Offset(wx, wy + 8f), radius = 58f
            ),
            topLeft = Offset(wx - 58f, wy + 8f - 29f), size = Size(116f, 58f)
        )
        val asset = when (g.spawn.source) {
            GhostSource.GROUND -> ASSET_GHOST_CRAWL
            GhostSource.EDGE -> ASSET_GHOST_FLY
            GhostSource.MUTANT -> ASSET_GHOST_MUTANT
        }
        val img = ArtAssets.festival(context, asset)
        val h = when (g.spawn.source) {
            GhostSource.GROUND -> 172f; GhostSource.EDGE -> 198f; GhostSource.MUTANT -> 176f
        }
        // 钻出展开：纵向 scaleY 0.25→1（地面型最明显），横向微胀
        val squash = when (g.spawn.source) {
            GhostSource.GROUND -> 0.25f + 0.75f * g.emerge
            else -> 0.72f + 0.28f * g.emerge
        }
        val sway = sin(elapsedSec * 1.6f + g.spawn.seed * 2.1f) * 3.2f
        if (img == null) {
            drawOval(Color(0xFF9FD8F0).copy(alpha = g.alpha * 0.75f),
                topLeft = Offset(wx - 26f + sway, baseY - h * squash),
                size = Size(52f, h * squash))
            return
        }
        val w = h * img.width / img.height
        withTransform({
            translate(wx + sway, baseY)
            scale((if (g.facingLeft) -1f else 1f) * (2f - squash).coerceAtMost(1.25f),
                squash, Offset.Zero)
            translate(-w / 2f, -h)
        }) {
            drawImage(img, dstSize = IntSize(w.roundToInt(), h.roundToInt()),
                alpha = g.alpha, filterQuality = FilterQuality.High)
        }
        // 鬼火眼光/周身幽光
        drawCircle(
            brush = Brush.radialGradient(
                listOf(Color(0xFF5FD4FF).copy(alpha = 0.20f * g.alpha), Color.Transparent),
                center = Offset(wx + sway, baseY - h * squash * 0.62f), radius = 62f
            ),
            radius = 62f, center = Offset(wx + sway, baseY - h * squash * 0.62f)
        )
    }
}

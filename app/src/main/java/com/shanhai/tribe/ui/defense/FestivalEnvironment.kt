package com.shanhai.tribe.ui.defense

import android.content.Context
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.FilterQuality
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.IntSize
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.ui.ArtAssets
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin

/**
 * 节日动态基地地图（S15 中元验证版 + S16 美术升级）：原 60×60 基地地图不动，
 * 节日异象以动态环境层在原地图上逐渐生长，建筑/异兽/镜头全程连续，
 * 取代最后 4 秒全屏视频的硬切。视频只作美术参考提炼元素。
 *
 * S16：全程序化剪影精细度不足（真机反馈与原视频差距大），改为分层美术素材
 * （AI 生成 + 抠图羽化，assets/art/festival/）：远景鬼门牌坊/百鬼/血月/山影、
 * 地面符文纸钱纹理、幽冥灯/火盆/残碑/纸钱装饰件、水墨雾层；程序化只保留
 * 符文环转动/能量波纹/光晕脉冲等动态。素材缺失时逐层回退 S15 程序化绘制。
 *
 * 渲染分层（自下而上）：
 *  L2 远景素材（世界坐标，轻微视差）→ L3 地面纹理+符文环（世界坐标、
 *  只绘可见区）→ L4 建筑异兽（原有 Y 排序，装饰件进同一排序队列，
 *  建筑带幽蓝光晕 rim）→ L6 前景雾层素材+鬼火/纸钱粒子（屏幕坐标，
 *  OmenOverlay）→ L7 全局色调（屏幕坐标）。
 *
 * S17：真机反馈 S16 生成素材仍不及原视频，改为把原视频本身融入动态地图——
 * 抽取百鬼过牌坊段（0–2s，8fps 共 16 帧，1280×720）作远景动态层 ping-pong
 * 慢放+帧间交叉淡化，羽化遮罩融边，建筑在前景遮挡；纸钱蓝火扑镜段
 * （2.0–3.25s 共 10 帧）作高潮前景层径向溶解显现后退场；尾帧吞屏不使用。
 * 视频帧缺失时回退 S16 静态远景素材，再缺失回退程序化剪影。
 *
 * S18（ChatGPT 方案 A）：全屏原视频主导 + 基地参与转场（已被 S19/S20 取代）。
 * S19 地图事件：鬼影三来源/锚点发射/村民突变（ZhongyuanMapEvent）。
 * S20（用户决定）：既然改为地图融合，突兀的全屏视频彻底不用——中元不播、
 * 不预加载、视频文件移出包；15 秒全程地图事件：地震村民回头→鬼影钻出
 * 锚点亮→突变飞入→百鬼围城逼近大殿（锚点/黑雾/纸钱峰值+符文脉冲+
 * 镜头轻震）→黑雾稍退、鬼影散入基地周围→自动开打，无吞屏硬切。
 * S21（用户决定）：效果边界钳制在基地菱形内（鬼影/村民/锚点粒子不穿
 * 背景，见 ZhongyuanMapEvent.clampToDiamond）；背景恢宏山海同步黑化为
 * 「刀山火海」「森罗地狱」（生成地狱底图与世界底图同标定溶解叠加）；
 * 整个防守过程保持暗黑风，防守成功后才渐退恢复，失败走重开流程。
 *
 * 扩展方式：[FestivalEnvConfig] 为统一配置，[REGISTRY] 注册 festivalId；
 * 本轮只注册中元，其余 8 节日暂保留原视频征兆不变。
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
    val particleCap: Int = 200,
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
        particleCap = 200,
        lanternColor = Color(0xFF9BE8FF)
    )

    /** 已启用动态环境层的节日；未注册节日走原视频征兆 */
    val REGISTRY: Map<String, FestivalEnvConfig> = mapOf(ZHONGYUAN.festivalId to ZHONGYUAN)

    fun configFor(festivalId: String): FestivalEnvConfig? = REGISTRY[festivalId]

    /** 征兆表现模式：地图事件全程演出（S20 中元，无视频）/ 全屏视频 / 仅地震等待 */
    enum class OmenMode { MAP_EVENT, VIDEO, QUAKE_ONLY }

    /**
     * 入口统一判定（手动触发/日历触发/断点恢复共用）：已注册地图事件配置的
     * 节日走 MAP_EVENT，即使残留视频映射也绝不播视频（S20 中元无视频）；
     * 其余有视频映射走 VIDEO。
     */
    fun resolveMode(festivalId: String, videoAssets: Map<String, String>): OmenMode = when {
        configFor(festivalId) != null -> OmenMode.MAP_EVENT
        videoAssets.containsKey(festivalId) -> OmenMode.VIDEO
        else -> OmenMode.QUAKE_ONLY
    }

    // ---------------- S20 地图事件状态机（纯函数可单测） ----------------

    /** 统一演出阶段，与 15 秒倒计时同一时间基准（elapsedSec 0..15），全程无视频 */
    enum class OmenStage { BASE, EARTHQUAKE, GHOST_EMERGE, MUTATION_SPREAD, SIEGE_CLIMAX, DISPERSE, BATTLE }

    fun stage(elapsedSec: Float): OmenStage = when {
        elapsedSec < 0f -> OmenStage.BASE
        elapsedSec < 2f -> OmenStage.EARTHQUAKE        // T-15~13 地震村民回头
        elapsedSec < 6f -> OmenStage.GHOST_EMERGE      // T-13~9 鬼影钻出锚点亮
        elapsedSec < 11f -> OmenStage.MUTATION_SPREAD  // T-9~4 突变+边缘飞入扩散
        elapsedSec < 13.5f -> OmenStage.SIEGE_CLIMAX   // T-4~1.5 百鬼围城逼近大殿
        elapsedSec < 15f -> OmenStage.DISPERSE         // T-1.5~0 黑雾稍退鬼影散开
        else -> OmenStage.BATTLE
    }

    /**
     * 演出各层强度（0..1，pushZoom 为镜头倍率）。S20 无视频：
     * videoAlpha 恒 0、preloadVideo/playVideo 恒 false（单测断言防回退）；
     * blackFog 只作边缘氛围峰值 0.55、永不吞满（无吞屏硬切）。
     */
    data class TransitionPhase(
        val stage: OmenStage,
        /** 边缘黑雾氛围：爬升至高潮 0.55 后稍退，永不吞满画面 */
        val blackFog: Float,
        /** 建筑剪影压暗：S20 不再使用，恒 0 */
        val silhouette: Float,
        /** 镜头轻推倍率（高潮 1.04，散场回 1.0，只作用绘制） */
        val pushZoom: Float,
        /** S20 无视频，恒 0 */
        val videoAlpha: Float,
        /** S20 无视频不预加载，恒 false */
        val preloadVideo: Boolean,
        /** S20 无视频不播放，恒 false */
        val playVideo: Boolean
    )

    fun transition(elapsedSec: Float): TransitionPhase {
        val t = elapsedSec
        val blackFog = 0.55f * smoothstep(6f, 11.5f, t) *
            (1f - 0.45f * smoothstep(13.5f, 15f, t))
        val pushZoom = 1f + 0.04f * smoothstep(9f, 12f, t) *
            (1f - smoothstep(13.5f, 15f, t))
        return TransitionPhase(
            stage = stage(t), blackFog = blackFog.coerceIn(0f, 1f),
            silhouette = 0f, pushZoom = pushZoom,
            videoAlpha = 0f, preloadVideo = false, playVideo = false
        )
    }

    // ---------------- S16 分层美术素材（assets/art/festival/<name>.webp） ----------------
    const val ASSET_HELL_PLATE = "zhongyuan_hell_plate" // S21 刀山火海地狱底图（与世界底图同标定）
    const val ASSET_BACKDROP = "zhongyuan_backdrop"   // 鬼门牌坊+百鬼+血月+幽冥山影
    const val ASSET_GROUND = "zhongyuan_ground"       // 等距幽蓝符文/纸钱地面纹理
    const val ASSET_FOG = "zhongyuan_fog"             // 水墨黑雾（亮度转 alpha）
    const val ASSET_PAPER_SHEET = "paper_sheet"       // 纸钱单张（飘落粒子）
    const val ASSET_DECOR_LANTERN = "decor_lantern_ghost"
    const val ASSET_DECOR_BRAZIER = "decor_brazier"
    const val ASSET_DECOR_STELE = "decor_stele"
    const val ASSET_DECOR_PAPER = "decor_paper"
    // S17 原视频序列帧：百鬼段远景 + 纸钱扑镜高潮前景（assets/art/festival/）
    const val VID_FRAME_COUNT = 16
    const val RUSH_FRAME_COUNT = 10
    fun vidAsset(i: Int) = "zhongyuan_vid_%02d".format(i)
    fun rushAsset(i: Int) = "zhongyuan_rush_%02d".format(i)
    val VID_ASSETS: List<String> = (0 until VID_FRAME_COUNT).map { vidAsset(it) }
    val RUSH_ASSETS: List<String> = (0 until RUSH_FRAME_COUNT).map { rushAsset(it) }

    val ALL_ASSETS: List<String> = listOf(
        ASSET_HELL_PLATE, ASSET_BACKDROP, ASSET_GROUND, ASSET_FOG, ASSET_PAPER_SHEET,
        ASSET_DECOR_LANTERN, ASSET_DECOR_BRAZIER, ASSET_DECOR_STELE, ASSET_DECOR_PAPER
    ) + VID_ASSETS + RUSH_ASSETS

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
     * 时序（elapsedSec 0..15，S20 全程地图事件、无视频段）：
     * 地震村民回头→鬼影钻出锚点亮→突变飞入→百鬼围城高潮（11–13.5s
     * 地面/装饰/粒子峰值+符文脉冲）→黑雾稍退散场（13.5–15s 各层回落
     * 但不消失）→开打。backdrop 恒 0（拆帧远景停用）。
     */
    fun phase(elapsedSec: Float): EnvPhase {
        val t = elapsedSec.coerceIn(0f, 15f)
        val recede = 1f - 0.35f * smoothstep(13.5f, 15f, t)
        return EnvPhase(
            tone = ramp(t, 0f to 0f, 2f to 0.25f, 6f to 0.55f, 11f to 0.9f, 13.5f to 1f) * recede,
            ground = ramp(t, 0f to 0f, 2f to 0f, 6f to 0.7f, 11f to 1f, 13.5f to 1f) * recede,
            backdrop = 0f,
            fog = ramp(t, 0f to 0f, 2f to 0.15f, 6f to 0.55f, 11f to 0.95f, 13.5f to 1f) * recede,
            decor = ramp(t, 0f to 0f, 6f to 0f, 9f to 0.85f, 11f to 1f, 13.5f to 1f) * recede,
            particle = ramp(t, 0f to 0.06f, 2f to 0.22f, 6f to 0.5f, 11f to 0.9f, 13.5f to 1f) * recede,
            pulse = if (t < 10.5f || t >= 14.8f) 0f
                else smoothstep(10.5f, 11.5f, t) * (1f - smoothstep(14f, 14.8f, t)) *
                    (0.6f + 0.4f * sin((t - 10.5f) * PI.toFloat() * 1.6f))
        )
    }

    /** 高潮镜头轻震（S20 百鬼围城 11–13.5s 渐强，散场回落，无视频段） */
    fun climaxShake(elapsedSec: Float): Float {
        val t = elapsedSec.coerceIn(0f, 15f)
        return smoothstep(10.8f, 12f, t) * (1f - smoothstep(13.5f, 14.5f, t)) * 0.4f
    }

    // ---------------- S21 暗黑持续：征兆→防守全程，成功后渐退 ----------------

    /** 暗黑阶段：无 / 征兆渐入 / 防守全程保持 / 成功后渐退恢复 */
    enum class DarkStage { NONE, OMEN, DEFENSE, RETREAT }

    /** 成功后渐退时长（秒）：刀山火海与基地暗色同步溶解回正常山海 */
    const val RETREAT_SEC = 4f

    /**
     * 地狱底图（刀山火海）溶解强度 0..1（纯函数）：征兆期随异象 2–11 秒
     * 渐进黑化（不硬切）、高潮全黑；防守全程恒 1 保持暗黑；成功后
     * [RETREAT_SEC] 秒渐退至 0；失败不退（重开流程清状态）。
     */
    fun hellAlpha(stage: DarkStage, tSec: Float): Float = when (stage) {
        DarkStage.NONE -> 0f
        DarkStage.OMEN -> smoothstep(2f, 11f, tSec)
        DarkStage.DEFENSE -> 1f
        DarkStage.RETREAT -> 1f - smoothstep(0f, RETREAT_SEC, tSec)
    }

    /**
     * 各阶段环境层强度：征兆用 [phase] 时序；防守全程保持高潮暗黑
     * （色调/地面/雾/装饰/鬼火残留，不随时间消退）；渐退期整体等比
     * 溶解至 0。纯函数可单测。
     */
    fun darkPhase(stage: DarkStage, tSec: Float): EnvPhase = when (stage) {
        DarkStage.NONE -> EnvPhase(0f, 0f, 0f, 0f, 0f, 0f, 0f)
        DarkStage.OMEN -> phase(tSec)
        DarkStage.DEFENSE -> EnvPhase(
            tone = 0.9f, ground = 0.85f, backdrop = 0f,
            fog = 0.75f, decor = 0.85f, particle = 0.65f, pulse = 0f
        )
        DarkStage.RETREAT -> {
            val k = hellAlpha(stage, tSec)
            EnvPhase(0.9f * k, 0.85f * k, 0f, 0.75f * k, 0.85f * k, 0.65f * k, 0f)
        }
    }

    /**
     * S17 视频远景帧位置（浮点帧号，ping-pong 于 0..15）：播放速度随时序爬升
     * （地震期 0.35× 慢放→转化期 0.55×→高潮 1.0× 原速），百鬼逐渐逼近感
     * 由帧内运动+远景矩形生长共同给出。纯函数可单测。
     */
    fun videoFramePos(elapsedSec: Float): Float {
        val t = elapsedSec.coerceIn(0f, 15f)
        // 分段积分：速率(帧/秒)=8fps×倍率
        val clock = when {
            t <= 2f -> t * 8f * 0.35f
            t <= 11f -> 2f * 8f * 0.35f + (t - 2f) * 8f * 0.55f
            else -> 2f * 8f * 0.35f + 9f * 8f * 0.55f + (t - 11f) * 8f * 1.0f
        }
        val span = (VID_FRAME_COUNT - 1).toFloat()
        val cycle = clock.mod(span * 2f)
        return if (cycle <= span) cycle else span * 2f - cycle
    }

    /** S17 高潮纸钱扑镜前景：帧位置（11s 起播 10 帧约 1.25s 后停末帧溶解）纯函数 */
    fun rushFramePos(elapsedSec: Float): Float =
        ((elapsedSec - 11f) * 8f).coerceIn(0f, (RUSH_FRAME_COUNT - 1).toFloat())

    /** S17 高潮前景透明度：11–12.3s 溶解显现→峰值→14.2–15s 退场不硬切。纯函数 */
    fun rushAlpha(elapsedSec: Float): Float {
        val t = elapsedSec.coerceIn(0f, 15f)
        if (t < 11f) return 0f
        return 0.62f * smoothstep(11f, 12.3f, t) * (1f - 0.82f * smoothstep(14.2f, 15f, t))
    }

    // ---------------- 世界坐标层（基地 Canvas 内，相机变换之下） ----------------

    private val center: Offset get() {
        val (x, y) = GameConfig.gridToWorld(29.5f, 29.5f)
        return Offset(x, y)
    }

    /** 远景素材世界矩形：宽 2750 居中基地，底边压到中心南 260（百鬼涌入基地），
     *  鬼门（图内约 0.47,0.45）落在北侧、血月（0.62,0.24）完整可见。纯函数可单测 */
    fun backdropRect(): Rect {
        val c = center
        val w = 2950f; val h = w * 9f / 16f
        return Rect(c.x - w / 2f, c.y + 300f - h, c.x + w / 2f, c.y + 300f)
    }

    /** 地面纹理世界矩形：等距压扁 2:1 覆盖基地核心区，径向渐隐融边。纯函数可单测 */
    fun groundRect(): Rect {
        val c = center
        val w = 2850f; val h = w / 2f
        return Rect(c.x - w / 2f, c.y - h / 2f, c.x + w / 2f, c.y + h / 2f)
    }

    /**
     * L2 远景（S16 素材）：鬼门牌坊+百鬼过门+血月+幽冥山影，世界坐标锚定北侧，
     * 随镜头轻微视差（反向 6%），门内幽光呼吸脉冲叠加；素材缺失回退程序化剪影。
     */
    fun DrawScope.drawBackdrop(
        cfg: FestivalEnvConfig, alpha: Float, tSec: Float,
        context: Context, visible: Rect
    ) {
        if (alpha <= 0.01f) return
        val r0 = backdropRect()
        // 生长：异象显现时远景由 0.90 缓涨至 1.04（视频镜头推近感），底边锚定
        val grow = 0.90f + 0.14f * alpha
        val r = Rect(
            r0.center.x - r0.width * grow / 2f, r0.bottom - r0.height * grow,
            r0.center.x + r0.width * grow / 2f, r0.bottom
        )
        // 轻微视差：镜头偏离基地中心时远景反向滞后，营造纵深（幅度封顶防露边）
        val px = ((visible.center.x - center.x) * -0.06f).coerceIn(-90f, 90f)
        val py = ((visible.center.y - center.y) * -0.04f).coerceIn(-50f, 50f)
        // S17 原视频百鬼段序列帧（ping-pong 慢放，帧间交叉淡化）；缺失回退静态远景
        val pos = videoFramePos(tSec)
        val i0 = pos.toInt().coerceIn(0, VID_FRAME_COUNT - 1)
        val frac = (pos - i0).coerceIn(0f, 1f)
        val dir = if (i0 >= VID_FRAME_COUNT - 1) -1 else 1
        val f0 = ArtAssets.festival(context, vidAsset(i0))
        val f1 = ArtAssets.festival(context, vidAsset((i0 + dir).coerceIn(0, VID_FRAME_COUNT - 1)))
        val dstOff = IntOffset((r.left + px).roundToInt(), (r.top + py).roundToInt())
        val dstSz = IntSize(r.width.roundToInt(), r.height.roundToInt())
        if (f0 != null) {
            drawImage(f0, dstOffset = dstOff, dstSize = dstSz,
                alpha = 0.98f * alpha, filterQuality = FilterQuality.High)
            if (f1 != null && frac > 0.02f) {
                drawImage(f1, dstOffset = dstOff, dstSize = dstSz,
                    alpha = 0.98f * alpha * frac, filterQuality = FilterQuality.High)
            }
        } else {
            val img = ArtAssets.festival(context, ASSET_BACKDROP)
            if (img == null) { drawBackdropProcedural(cfg, alpha, tSec); return }
            drawImage(img, dstOffset = dstOff, dstSize = dstSz,
                alpha = 0.97f * alpha, filterQuality = FilterQuality.High)
        }
        // 鬼门内幽光呼吸（图内门洞约 0.465,0.60）+ 高潮增强
        val glow = 0.5f + 0.5f * sin(tSec * 1.7f)
        val gate = Offset(r.left + px + r.width * 0.50f, r.top + py + r.height * 0.42f)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(cfg.runeColor.copy(alpha = (0.16f + 0.13f * glow) * alpha), Color.Transparent),
                center = gate, radius = 460f
            ),
            radius = 460f, center = gate
        )
    }

    /** S15 程序化远景（素材缺失兜底）：北侧山影 + 鬼门剪影 */
    private fun DrawScope.drawBackdropProcedural(cfg: FestivalEnvConfig, alpha: Float, tSec: Float) {
        val c = center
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
        drawRect(sil, Offset(c.x - 235f, gateY - 40f), Size(52f, 330f))
        drawRect(sil, Offset(c.x + 183f, gateY - 40f), Size(52f, 330f))
        val beam1 = Path().apply {
            moveTo(c.x - 340f, gateY - 96f); lineTo(c.x + 340f, gateY - 96f)
            lineTo(c.x + 300f, gateY - 48f); lineTo(c.x - 300f, gateY - 48f); close()
        }
        drawPath(beam1, sil)
        drawRect(sil, Offset(c.x - 260f, gateY + 28f), Size(520f, 34f))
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
     * L3 地面（S16 素材+程序化动态）：幽蓝符文/纸钱纹理贴图（世界坐标、径向渐隐、
     * 只绘可见区相交时）+ 三重等距符文环（刻度缓转，降透明作动态点缀）
     * + 散布小符文呼吸 + 地震/高潮能量波纹扩散环。
     */
    fun DrawScope.drawGround(
        cfg: FestivalEnvConfig, alpha: Float, tSec: Float,
        visible: Rect, pulse: Float, quakeWave: Float, context: Context
    ) {
        if (alpha <= 0.01f && quakeWave <= 0.01f) return
        val c = center
        val col = cfg.runeColor
        if (alpha > 0.01f) {
            val tex = ArtAssets.festival(context, ASSET_GROUND)
            val gr = groundRect()
            if (tex != null && gr.overlaps(visible)) {
                drawImage(
                    tex,
                    dstOffset = IntOffset(gr.left.roundToInt(), gr.top.roundToInt()),
                    dstSize = IntSize(gr.width.roundToInt(), gr.height.roundToInt()),
                    alpha = (0.46f * alpha * (1f + 0.25f * pulse)).coerceAtMost(0.6f), // S17 降地面层不遮百鬼
                    filterQuality = FilterQuality.High
                )
            }
            // 鬼门背光在地面的紫色反射（北侧向中心晕开，呼应血月/幽冥）
            drawOval(
                brush = Brush.radialGradient(
                    listOf(Color(0xFF7A4FD8).copy(alpha = 0.16f * alpha * (1f + 0.5f * pulse)),
                        Color.Transparent),
                    center = Offset(c.x, c.y - 430f), radius = 1050f
                ),
                topLeft = Offset(c.x - 1050f, c.y - 430f - 525f),
                size = Size(2100f, 1050f)
            )
            // 符文环：等距椭圆（ry=rx/2 与网格 48×24 同比例）
            for ((idx, rx) in listOf(520f, 880f, 1240f).withIndex()) {
                val a = alpha * (0.34f - idx * 0.07f) * (1f + 0.6f * pulse)
                drawOval(
                    col.copy(alpha = a.coerceAtMost(0.8f)),
                    topLeft = Offset(c.x - rx, c.y - rx / 2f),
                    size = Size(rx * 2f, rx),
                    style = Stroke(width = 5f - idx)
                )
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
                    drawPath(diamond, col.copy(alpha = (a * 1.5f).coerceAtMost(0.9f)))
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
            val frac = ((tSec - 10.5f) * 0.5f).mod(1f)
            val rx = 300f + frac * 1300f
            drawOval(
                col.copy(alpha = 0.55f * pulse * (1f - frac)),
                topLeft = Offset(c.x - rx, c.y - rx / 2f),
                size = Size(rx * 2f, rx), style = Stroke(width = 8f)
            )
        }
    }

    /** 装饰件网格位置（环绕基地中心两圈），深度=gx+gy 进 Y 排序 */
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

    enum class DecorKind(val asset: String, val heightWorld: Float, val glowRadius: Float) {
        LANTERN(ASSET_DECOR_LANTERN, 168f, 105f),
        BRAZIER(ASSET_DECOR_BRAZIER, 122f, 120f),
        STELE(ASSET_DECOR_STELE, 148f, 55f),
        PAPER(ASSET_DECOR_PAPER, 80f, 80f)
    }

    /** 与 DECOR_CELLS 一一对应的装饰种类（外圈灯/盆/碑/纸钱轮换，内圈火盆+灯） */
    val DECOR_KINDS: List<DecorKind> = listOf(
        DecorKind.LANTERN, DecorKind.BRAZIER, DecorKind.LANTERN, DecorKind.STELE,
        DecorKind.LANTERN, DecorKind.PAPER, DecorKind.LANTERN, DecorKind.BRAZIER,
        DecorKind.LANTERN, DecorKind.STELE, DecorKind.LANTERN, DecorKind.PAPER,
        DecorKind.BRAZIER, DecorKind.LANTERN, DecorKind.BRAZIER, DecorKind.LANTERN
    )

    /**
     * 单件装饰（S16 素材）：底边锚定格子中心，灯火光晕摇曳（火盆/灯最强），
     * alpha 淡入；素材缺失回退程序化幽冥灯。
     */
    fun DrawScope.drawDecor(
        cfg: FestivalEnvConfig, index: Int, gx: Int, gy: Int,
        alpha: Float, tSec: Float, context: Context
    ) {
        if (alpha <= 0.01f) return
        val kind = DECOR_KINDS.getOrElse(index) { DecorKind.LANTERN }
        val img = ArtAssets.festival(context, kind.asset)
        if (img == null) { drawLantern(cfg, gx, gy, alpha, tSec); return }
        val (wx, wy) = GameConfig.gridToWorld(gx.toFloat(), gy.toFloat())
        val baseY = wy + GameConfig.TILE_H / 2f
        val flicker = 0.82f + 0.18f * sin(tSec * 6.3f + gx * 1.7f + gy * 2.9f)
        // 地面光晕（灯火照亮周围地面）+ 火芯光晕
        val gr = kind.glowRadius
        drawOval(
            brush = Brush.radialGradient(
                listOf(cfg.lanternColor.copy(alpha = 0.30f * alpha * flicker), Color.Transparent),
                center = Offset(wx, baseY - 6f), radius = gr
            ),
            topLeft = Offset(wx - gr, baseY - 6f - gr / 2f),
            size = Size(gr * 2f, gr)
        )
        drawCircle(
            brush = Brush.radialGradient(
                listOf(cfg.lanternColor.copy(alpha = 0.26f * alpha * flicker), Color.Transparent),
                center = Offset(wx, baseY - kind.heightWorld * 0.72f), radius = gr * 0.85f
            ),
            radius = gr * 0.85f, center = Offset(wx, baseY - kind.heightWorld * 0.72f)
        )
        val h = kind.heightWorld
        val w = h * img.width / img.height
        drawImage(
            img,
            dstOffset = IntOffset((wx - w / 2f).roundToInt(), (baseY - h).roundToInt()),
            dstSize = IntSize(w.roundToInt(), h.roundToInt()),
            alpha = alpha, filterQuality = FilterQuality.High
        )
    }

    /** S15 程序化幽冥灯（素材缺失兜底）：石柱+灯笼+幽光晕，火光摇曳 */
    fun DrawScope.drawLantern(cfg: FestivalEnvConfig, gx: Int, gy: Int, alpha: Float, tSec: Float) {
        if (alpha <= 0.01f) return
        val (wx, wy) = GameConfig.gridToWorld(gx.toFloat(), gy.toFloat())
        val flicker = 0.82f + 0.18f * sin(tSec * 6.3f + gx * 1.7f + gy * 2.9f)
        drawCircle(
            brush = Brush.radialGradient(
                listOf(cfg.lanternColor.copy(alpha = 0.34f * alpha * flicker), Color.Transparent),
                center = Offset(wx, wy - 74f), radius = 92f
            ),
            radius = 92f, center = Offset(wx, wy - 74f)
        )
        drawRect(Color(0xFF2A3350).copy(alpha = alpha), Offset(wx - 7f, wy - 58f), Size(14f, 58f))
        drawOval(Color(0xFF232B45).copy(alpha = alpha),
            Offset(wx - 26f, wy - 10f), Size(52f, 20f))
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

    /**
     * L7 全局色调 + 北侧幽蓝天光 + L6 水墨雾层素材（S16：3 层不同高度/速度/
     * 透明度横向漂移，边缘羽化拼接；素材缺失回退程序化雾带）。
     */
    fun DrawScope.drawScreenOverlay(
        cfg: FestivalEnvConfig, phase: EnvPhase, tSec: Float, context: Context
    ) {
        if (phase.tone > 0.01f) {
            drawRect(cfg.toneColor.copy(alpha = cfg.toneMaxAlpha * phase.tone))
            // 北侧（屏幕上方）幽蓝天光，呼应鬼门方向
            drawRect(
                brush = Brush.verticalGradient(
                    listOf(cfg.runeColor.copy(alpha = 0.13f * phase.tone), Color.Transparent),
                    startY = 0f, endY = size.height * 0.55f
                )
            )
            // 边缘暗角随色调加深
            drawRect(
                brush = Brush.radialGradient(
                    listOf(Color.Transparent, Color(0xFF05081C).copy(alpha = 0.5f * phase.tone)),
                    center = Offset(size.width / 2f, size.height / 2f),
                    radius = size.width * 0.72f
                )
            )
        }
        // S20：纸钱扑镜拆帧前景停用（纸钱改由地图锚点发射，见 ZhongyuanMapEvent）
        val ra = 0f
        if (ra > 0.01f) {
            val rp = rushFramePos(tSec)
            val ri = rp.toInt().coerceIn(0, RUSH_FRAME_COUNT - 1)
            val rfrac = (rp - ri).coerceIn(0f, 1f)
            val zoom = 1.04f + 0.10f * smoothstep(11f, 15f, tSec)
            val rw = size.width * zoom; val rh = rw * 9f / 16f
            val roff = IntOffset(((size.width - rw) / 2f).roundToInt(),
                ((size.height - rh) / 2f).roundToInt())
            val rsz = IntSize(rw.roundToInt(), rh.roundToInt())
            ArtAssets.festival(context, rushAsset(ri))?.let {
                drawImage(it, dstOffset = roff, dstSize = rsz, alpha = ra,
                    filterQuality = FilterQuality.High)
            }
            if (rfrac > 0.02f && ri < RUSH_FRAME_COUNT - 1) {
                ArtAssets.festival(context, rushAsset(ri + 1))?.let {
                    drawImage(it, dstOffset = roff, dstSize = rsz, alpha = ra * rfrac,
                        filterQuality = FilterQuality.High)
                }
            }
        }
        if (phase.fog <= 0.01f) return
        val fogImg = ArtAssets.festival(context, ASSET_FOG)
        if (fogImg == null) { drawFogProcedural(phase, tSec); return }
        // 3 层雾：越靠下越浓越快；每层 2 份横向拼接（素材左右已羽化）
        val layers = listOf(
            Triple(0.40f, 16f, 0.20f),   // bandY 比例 / 漂移速度 px/s / alpha 系数
            Triple(0.60f, 27f, 0.27f),
            Triple(0.82f, 42f, 0.30f)
        )
        val fogW = size.width * 1.55f
        val fogH = size.height * 0.46f
        for ((li, layer) in layers.withIndex()) {
            val (bandY, speed, aMul) = layer
            val span = fogW * 0.82f
            val drift = -((tSec * speed + li * span * 0.37f) % span)
            for (copy in 0 until 3) {
                val x = drift + copy * span - fogW * 0.18f
                if (x > size.width) continue
                val y = size.height * bandY - fogH / 2f +
                    14f * sin(tSec * 0.35f + li * 2.2f + copy)
                withTransform({
                    if (li == 1) { // 中层镜像，避免三层纹理雷同
                        scale(-1f, 1f, Offset(x + fogW / 2f, y + fogH / 2f))
                    }
                }) {
                    drawImage(
                        fogImg,
                        dstOffset = IntOffset(x.roundToInt(), y.roundToInt()),
                        dstSize = IntSize(fogW.roundToInt(), fogH.roundToInt()),
                        alpha = (phase.fog * aMul).coerceAtMost(0.4f),
                        filterQuality = FilterQuality.Medium
                    )
                }
            }
        }
    }

    /** S15 程序化低雾带（素材缺失兜底） */
    private fun DrawScope.drawFogProcedural(phase: EnvPhase, tSec: Float) {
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

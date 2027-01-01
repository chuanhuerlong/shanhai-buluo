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
 * S18（ChatGPT 方案 A，用户选定）：放弃视频拆帧融地图（构图/透视/主体尺度
 * 全变、不还原），恢复全屏原视频主导 + 基地参与转场：地震→黑雾鬼火纸钱
 * 渐入→建筑剪影短暂保留+镜头轻推+黑雾吞满→全屏原视频（原始构图比例
 * 速度）→尾帧黑雾溶解回基地开打。本文件只保留纸钱/鬼火/黑雾辅助层与
 * 转场状态机，百鬼 16 帧远景融合停用（backdrop 恒 0、扑镜帧不再绘制）。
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

    /** 征兆表现模式：全屏视频+基地转场（S18 中元）/ 全屏视频 / 仅地震等待 */
    enum class OmenMode { VIDEO_TRANSITION, VIDEO, QUAKE_ONLY }

    /**
     * 入口统一判定（手动触发/日历触发/断点恢复共用）：已注册转场配置的节日
     * 走 VIDEO_TRANSITION（辅助层+全屏原视频）；其余有视频映射走 VIDEO。
     */
    fun resolveMode(festivalId: String, videoAssets: Map<String, String>): OmenMode = when {
        configFor(festivalId) != null && videoAssets.containsKey(festivalId) ->
            OmenMode.VIDEO_TRANSITION
        videoAssets.containsKey(festivalId) -> OmenMode.VIDEO
        else -> OmenMode.QUAKE_ONLY
    }

    // ---------------- S18 转场状态机（纯函数可单测） ----------------

    /** 统一转场阶段，与 15 秒倒计时同一时间基准（elapsedSec 0..15） */
    enum class OmenStage { BASE, EARTHQUAKE, FOG_BUILDUP, VIDEO_ENTER, VIDEO_PLAY, VIDEO_EXIT, BATTLE }

    fun stage(elapsedSec: Float): OmenStage = when {
        elapsedSec < 0f -> OmenStage.BASE
        elapsedSec < 2f -> OmenStage.EARTHQUAKE      // T-15~13 地震
        elapsedSec < 9f -> OmenStage.FOG_BUILDUP    // T-13~6 黑雾鬼火纸钱渐入扩散
        elapsedSec < 11f -> OmenStage.VIDEO_ENTER   // T-6~4 剪影+轻推+黑雾吞满
        elapsedSec < 14.5f -> OmenStage.VIDEO_PLAY  // T-4~0.5 全屏原视频
        elapsedSec < 15f -> OmenStage.VIDEO_EXIT    // T-0.5~0 黑雾溶解回基地
        else -> OmenStage.BATTLE
    }

    /** 转场各层强度（0..1，pushZoom 为镜头倍率 1.0..1.06），纯函数可单测 */
    data class TransitionPhase(
        val stage: OmenStage,
        /** 黑雾吞没度：9–11s 吞满，视频段退为边缘，14.5–15s 溶解回落 */
        val blackFog: Float,
        /** 建筑剪影压暗：9s 起 0.5s 内升至峰值后随黑雾吞没淡出 */
        val silhouette: Float,
        /** 镜头轻推倍率（只作用于绘制，不改玩家镜头状态） */
        val pushZoom: Float,
        /** 全屏视频不透明度：11s 黑雾满时显现，14.5s 起溶解 */
        val videoAlpha: Float,
        /** 视频预加载窗口（6s 起备好首帧，防 T-4 首帧停顿） */
        val preloadVideo: Boolean,
        /** 视频应播放（11s 起原速播放，同一时间基准） */
        val playVideo: Boolean
    )

    fun transition(elapsedSec: Float): TransitionPhase {
        val t = elapsedSec
        val blackFog = when {
            t < 9f -> 0.35f * smoothstep(6f, 9f, t)
            t < 11f -> 0.35f + 0.65f * smoothstep(9f, 11f, t)
            t < 14.5f -> 1f - 0.85f * smoothstep(11f, 11.6f, t) // 视频显现后只留边缘雾
            else -> (0.15f + 0.85f * smoothstep(14.5f, 14.8f, t)) *
                (1f - smoothstep(14.8f, 15f, t)) // 尾帧黑雾溶解回基地
        }
        val silhouette = if (t < 9f || t >= 11f) 0f
            else smoothstep(9f, 9.5f, t) * (1f - smoothstep(10.2f, 11f, t))
        val pushZoom = 1f + 0.06f * smoothstep(9f, 11f, t) *
            (1f - smoothstep(14.5f, 15f, t))
        val videoAlpha = when {
            t < 11f -> 0f
            t < 14.5f -> smoothstep(11f, 11.5f, t)
            else -> 1f - smoothstep(14.5f, 15f, t)
        }
        return TransitionPhase(
            stage = stage(t), blackFog = blackFog.coerceIn(0f, 1f),
            silhouette = silhouette, pushZoom = pushZoom,
            videoAlpha = videoAlpha,
            preloadVideo = t >= 6f && t < 15f,
            playVideo = t >= 11f && t < 15f
        )
    }

    // ---------------- S16 分层美术素材（assets/art/festival/<name>.webp） ----------------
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
        ASSET_BACKDROP, ASSET_GROUND, ASSET_FOG, ASSET_PAPER_SHEET,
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
     * 时序（elapsedSec 为征兆已进行秒数 0..15，S16 不变）：
     * T-15~13（0–2s）地震+能量波纹+色调初变+少量鬼火；
     * T-13~8（2–7s）地面符文淡入、远景显现、低雾增强、色调插值；
     * T-8~4（7–11s）幽冥灯装饰显现、鬼火密度爬升、光照变化；
     * T-4~0（11–15s）高潮：粒子峰值、地面能量脉冲、镜头轻震→开打。
     */
    fun phase(elapsedSec: Float): EnvPhase {
        val t = elapsedSec.coerceIn(0f, 15f)
        // S18：backdrop 恒 0（百鬼拆帧远景停用）；地面/装饰辅助层在视频段前
        // 随黑雾吞没退场，色调/雾/鬼火爬升至 VIDEO_ENTER 峰值后保持（视频盖住）。
        val auxOut = 1f - smoothstep(9f, 11f, t)
        return EnvPhase(
            tone = ramp(t, 0f to 0f, 2f to 0.25f, 6f to 0.55f, 9f to 0.85f, 11f to 1f, 15f to 1f),
            ground = ramp(t, 0f to 0f, 2f to 0f, 6f to 0.7f, 9f to 1f) * auxOut,
            backdrop = 0f,
            fog = ramp(t, 0f to 0f, 2f to 0.15f, 6f to 0.55f, 9f to 0.9f, 11f to 1f, 15f to 1f),
            decor = ramp(t, 0f to 0f, 6f to 0f, 9f to 1f) * auxOut,
            particle = ramp(t, 0f to 0.06f, 2f to 0.22f, 6f to 0.5f, 9f to 0.8f, 11f to 1f, 15f to 1f),
            pulse = if (t < 9f || t >= 11f) 0f else smoothstep(9f, 10f, t) *
                (0.55f + 0.45f * sin((t - 9f) * PI.toFloat() * 1.5f)) * auxOut
        )
    }

    /** 转场镜头轻震（VIDEO_ENTER 黑雾吞没期渐强，视频段不震保还原） */
    fun climaxShake(elapsedSec: Float): Float {
        val t = elapsedSec.coerceIn(0f, 15f)
        return smoothstep(9.5f, 11f, t) * (1f - smoothstep(11f, 11.4f, t)) * 0.45f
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
            val frac = ((tSec - 11f) * 0.5f).mod(1f)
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
        // S18：纸钱扑镜拆帧前景停用（视频本身全屏播放承担高潮）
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

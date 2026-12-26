package com.shanhai.tribe.core.config

import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 防守模式数值：农历时间线（一年 45 天）、累计在线时钟、节日兽潮压力系数、
 * 战力评估与预算钳制、统御值、重开 20% 折算。
 *
 * 累计前台在线时长推进、退出/后台暂停：1 游戏日 = 6 小时累计前台在线时长
 * （[DAY_ONLINE_MS]，时间尺度只写这一处常量），一年 45 游戏日 = 270 小时在线；
 * 关闭/切后台期间时钟冻结，不推进日期、不错过兽潮，回来从暂停处继续；
 * 节日兽潮在该日开始的累计在线时刻发动；
 * 兽潮到点直接发动（不弹确认），发动前只有征兆、没有倒计时。
 *
 * 兽潮战力预算 = 有效基准战力 × 节日压力系数 × 年份系数。
 * 有效基准以玩家实际防守战力为主，按大殿等级基准上下钳制：
 * 低于基准 75% 按 75% 算（躺平不减压），高于 130% 按 130% 算（超额准备有回报）。
 * 预算在 T-15 在线分钟征兆出现时锁定，错过征兆则发动时按当时状态锁定。
 */
object DefenseConfig {

    const val YEAR_DAYS = 45
    /** 防守战时长上限（秒），超时且大殿存活判守住 */
    const val DEFENSE_TIME = 300f
    /** 每个流逝游戏日的经营产出折算小时数 */
    const val DAY_PRODUCTION_HOURS = 2f

    // ---------------- 累计在线时钟 ----------------

    /**
     * 1 游戏日 = 6 小时累计前台在线时长（退出/后台暂停，只累计前台在线）。
     * 时间尺度只写这一处常量，改尺度改它即可；存档保存的是累计在线毫秒，
     * 调小尺度会使日期按新尺度前跳（产出结算封顶兜底），调大则高水位保日期不回退。
     */
    const val DAY_ONLINE_MS = 6L * 60 * 60 * 1000
    /** 环境征兆提前量：兽潮发动前 15 在线分钟（累计在线时钟计，暂停时冻结） */
    const val OMEN_ENV_LEAD_MS = 15L * 60 * 1000
    /** 环境征兆默认持续时长：阴天变暗 10 秒 */
    const val OMEN_ENV_DURATION_MS = 10_000L
    /** 地震抖屏提前量：兽潮发动前 5 在线分钟起间歇抖动至发动 */
    const val OMEN_QUAKE_LEAD_MS = 5L * 60 * 1000
    /** 抖屏间歇周期：每周期前段抖动、后段平静，避免持续晕眩 */
    const val QUAKE_PERIOD_MS = 10_000L
    /** 每周期抖动时长（除夕/中元更久，见 Festival.quakeBurstMs） */
    const val QUAKE_BURST_MS = 4_000L
    /**
     * 经营产出单次结算封顶：最多按 3 个游戏日量发放（日期与兽潮队列不封顶）。
     * 在线推进下正常逐日结算、基本不触发，只作尺度常量调小等异常跳变的兜底。
     */
    const val PRODUCTION_SETTLE_CAP_DAYS = 3

    /** 节日征兆的表现变体（overlay 粒子/色调，见 ui/defense/OmenOverlay 与 docs/兽潮征兆设计.md） */
    enum class OmenKind {
        LANTERN,      // 元宵：暖红夜色 + 灯笼摇曳火星 + 轻震
        MIST_FIRE,    // 清明：青灰雾 + 幽火 + 纸灰飘
        RAIN,         // 端午：墨绿雨幕 + 水纹 + 蛇影游地
        STARLIGHT,    // 七夕：深蓝星空 + 双星坠 + 星尘
        GHOST_GATE,   // 中元：黑紫鬼门 + 血月 + 鬼火 + 边缘黑雾侵蚀 + 建筑灯火熄灭 + 强震（环境最强）
        MOON,         // 中秋：银白月光转月晕泛红 + 桂花飘
        MOUNTAIN_DUST,// 重阳：土黄山雾 + 落石尘 + 中震
        SNOW,         // 冬至：冰蓝 + 雪花 + 霜冻爬建筑
        RED_MIST      // 除夕：暗红 + 远处鞭炮火光 + 年兽脚印震动（抖屏最强）
    }

    /** 征兆粒子类型（Canvas 程序化绘制，数量/颜色见 Festival 字段） */
    enum class OmenParticle {
        LANTERN_SWAY,   // 元宵：摇曳灯笼 + 上升火星
        PAPER_ASH,      // 清明：飘落纸灰（幽火另绘）
        RAIN_RIPPLE,    // 端午：雨线 + 地面水纹（蛇影另绘）
        STARDUST,       // 七夕：星尘（双星坠另绘）
        GHOST_FIRE,     // 中元：鬼火上浮
        OSMANTHUS,      // 中秋：桂花飘落
        ROCK_DUST,      // 重阳：落石尘坠落
        SNOWFLAKE,      // 冬至：雪花斜飘
        FIRECRACKER     // 除夕：远处鞭炮火光闪烁 + 火星
    }

    /** 征兆屏幕边缘效果 */
    enum class OmenEdge {
        NONE,
        MIST,             // 雾带压边
        VIGNETTE_DARK,    // 暗角压边（除夕）
        BLACK_MIST_ERODE, // 黑雾自边缘向内侵蚀、随进度加深（中元）
        FROST_CREEP       // 霜冻自边缘向内爬、随进度加深（冬至）
    }

    /** 征兆建筑特效（overlay 近似：不取建筑坐标，以全屏层模拟，见设计文档） */
    enum class OmenBuildingEffect {
        NONE,
        LANTERN_FLICKER, // 建筑灯火忽明忽暗（元宵）
        LIGHTS_OUT,      // 建筑灯火接连熄灭（中元）
        FROST_EDGE       // 建筑边缘结霜（冬至）
    }

    /** 地震抖屏节奏模式 */
    enum class QuakePattern {
        STEADY,    // 均匀间歇抖动
        RUMBLE,    // 低频轰鸣式抖动（重阳落石）
        IRREGULAR, // 不规则抽动（中元阴风鬼啸）
        FOOTSTEP   // 脚步节律：周期性重踏峰值（除夕年兽脚印，最强）
    }
    /** 冬至寒潮：防御塔攻击间隔倍率（攻速降低） */
    const val WINTER_TOWER_INTERVAL_MUL = 1.4f

    /** 敌方兽潮单位的攻击偏好 */
    enum class EnemyPref { HALL, RESOURCE, DEFENSE, NEAREST }

    /** 敌方单位种类（贴图复用异兽素材，靠红色标记区分） */
    enum class EnemyKind(
        val label: String,
        val artBeast: BeastType,
        val baseHp: Float,
        val baseAtk: Float,
        val speedCells: Float,
        val flying: Boolean,
        val pref: EnemyPref
    ) {
        SWARM("灯兽群", BeastType.NINE_TAIL_FOX, 50f, 10f, 2.0f, false, EnemyPref.NEAREST),
        RESOURCE_RAIDER("掠夺兽", BeastType.TAOTIE, 85f, 18f, 1.8f, false, EnemyPref.RESOURCE),
        TOWER_BREAKER("拆塔兽", BeastType.QIONGQI, 125f, 27f, 1.6f, false, EnemyPref.DEFENSE),
        HALL_RAIDER("冲殿兽", BeastType.XUANWU, 230f, 25f, 1.3f, false, EnemyPref.HALL),
        FLYING("飞兽", BeastType.ZHUQUE, 95f, 23f, 1.9f, true, EnemyPref.NEAREST),
        TANK("山兽", BeastType.XUANWU, 360f, 17f, 1.1f, false, EnemyPref.HALL),
        GHOST("幽魂", BeastType.YINGLONG, 80f, 20f, 1.9f, true, EnemyPref.NEAREST),
        BOSS_GHOST_KING("鬼王", BeastType.ZHULONG, 900f, 55f, 1.2f, false, EnemyPref.HALL),
        BOSS_NIAN("年兽", BeastType.TAOTIE, 1200f, 65f, 1.25f, false, EnemyPref.HALL)
    }

    data class Festival(
        val id: String,
        val name: String,
        /** 在 45 天年历中的天数 */
        val day: Int,
        /** 压力系数：1.0 = 兽潮战力与玩家防守战力持平 */
        val pressure: Float,
        val omen: String,
        /** 敌方构成权重 */
        val composition: Map<EnemyKind, Int>,
        /** Boss 占预算比例（0 表示无 Boss） */
        val bossKind: EnemyKind? = null,
        val bossShare: Float = 0f,
        /** 寒潮：防御塔攻速降低 */
        val winter: Boolean = false,
        /** 征兆表现变体 */
        val omenKind: OmenKind = OmenKind.LANTERN,
        /** 环境征兆文案（只写现象，不写还剩多久） */
        val omenCaption: String = "天色骤暗……",
        /** 地震征兆文案 */
        val quakeCaption: String = "大地在震颤……",
        /** 环境征兆持续时长（中元更久） */
        val omenEnvDurationMs: Long = OMEN_ENV_DURATION_MS,
        /** 环境征兆变暗程度 0..1（中元最暗） */
        val omenDarkness: Float = 0.45f,
        /** 抖屏幅度（dp）：元宵轻 < 重阳中 < 中元强 < 除夕最强 */
        val quakeAmplitudeDp: Float = 6f,
        /** 每周期抖动时长（除夕/中元更久） */
        val quakeBurstMs: Long = QUAKE_BURST_MS,
        // ---- 征兆差异化参数（程序化效果，改表现改这里；设计见 docs/兽潮征兆设计.md） ----
        /** 全屏色调 overlay 颜色（ARGB） */
        val omenTintArgb: Long = 0xFF0A0E18,
        /** 色调 overlay 强度 0..1（与 omenDarkness 叠加） */
        val omenTintAlpha: Float = 0.40f,
        /** 粒子类型 */
        val omenParticle: OmenParticle = OmenParticle.LANTERN_SWAY,
        /** 粒子数量 */
        val omenParticleCount: Int = 30,
        /** 粒子主色（ARGB） */
        val omenParticleColorArgb: Long = 0xFFFF5A2A,
        /** 粒子辅色（ARGB，次级粒子/光晕/建筑特效用） */
        val omenSecondaryColorArgb: Long = 0xFFFFC46B,
        /** 屏幕边缘效果 */
        val omenEdge: OmenEdge = OmenEdge.NONE,
        /** 建筑特效（overlay 近似） */
        val omenBuildingEffect: OmenBuildingEffect = OmenBuildingEffect.NONE,
        /** 抖屏节奏模式 */
        val quakePattern: QuakePattern = QuakePattern.STEADY
    )

    val FESTIVALS: List<Festival> = listOf(
        Festival(
            "yuanxiao", "元宵", 5, 0.35f, "灯火通明，灯兽群在夜色中聚集",
            mapOf(EnemyKind.SWARM to 70, EnemyKind.RESOURCE_RAIDER to 30),
            omenKind = OmenKind.LANTERN,
            omenCaption = "灯笼无风自摇，火星四散，夜色泛红……",
            quakeCaption = "地面轻轻一颤，灯火齐晃……",
            omenDarkness = 0.35f, quakeAmplitudeDp = 3f, quakeBurstMs = QUAKE_BURST_MS,
            omenTintArgb = 0xFF2A0E0A, omenTintAlpha = 0.45f,
            omenParticle = OmenParticle.LANTERN_SWAY, omenParticleCount = 26,
            omenParticleColorArgb = 0xFFFF5A2A, omenSecondaryColorArgb = 0xFFFFC46B,
            omenEdge = OmenEdge.NONE, omenBuildingEffect = OmenBuildingEffect.LANTERN_FLICKER,
            quakePattern = QuakePattern.STEADY
        ),
        Festival(
            "qingming", "清明", 10, 0.50f, "阴雨连绵，幽魂自荒冢飘出",
            mapOf(EnemyKind.GHOST to 45, EnemyKind.SWARM to 35, EnemyKind.RESOURCE_RAIDER to 20),
            omenKind = OmenKind.MIST_FIRE,
            omenCaption = "青灰雾起，幽火浮动，纸灰飘落……",
            quakeCaption = "雾中传来闷响，大地微震……",
            omenDarkness = 0.45f, quakeAmplitudeDp = 4f, quakeBurstMs = 3_000L,
            omenTintArgb = 0xFF16201E, omenTintAlpha = 0.45f,
            omenParticle = OmenParticle.PAPER_ASH, omenParticleCount = 46,
            omenParticleColorArgb = 0xFF7FE8C8, omenSecondaryColorArgb = 0xFFB8C4C8,
            omenEdge = OmenEdge.MIST, omenBuildingEffect = OmenBuildingEffect.NONE,
            quakePattern = QuakePattern.STEADY
        ),
        Festival(
            "duanwu", "端午", 15, 0.60f, "江水泛涨，水兽顺流而下",
            mapOf(EnemyKind.RESOURCE_RAIDER to 40, EnemyKind.SWARM to 35, EnemyKind.TANK to 25),
            omenKind = OmenKind.RAIN,
            omenCaption = "墨绿雨幕垂落，水纹层层扩散……",
            quakeCaption = "雨声里混着窸窣游动声，大地在震颤……",
            omenDarkness = 0.45f, quakeAmplitudeDp = 4.5f, quakeBurstMs = 3_000L,
            omenTintArgb = 0xFF0A2018, omenTintAlpha = 0.45f,
            omenParticle = OmenParticle.RAIN_RIPPLE, omenParticleCount = 90,
            omenParticleColorArgb = 0xFFA8C8E8, omenSecondaryColorArgb = 0xFF2E7D5B,
            omenEdge = OmenEdge.MIST, omenBuildingEffect = OmenBuildingEffect.NONE,
            quakePattern = QuakePattern.STEADY
        ),
        Festival(
            "qixi", "七夕", 19, 0.55f, "银河横空，双生异兽成对出没",
            mapOf(EnemyKind.FLYING to 45, EnemyKind.TOWER_BREAKER to 30, EnemyKind.SWARM to 25),
            omenKind = OmenKind.STARLIGHT,
            omenCaption = "深蓝夜空里双星坠落，星尘洒落……",
            quakeCaption = "星光摇曳，大地轻轻震颤……",
            omenDarkness = 0.35f, quakeAmplitudeDp = 3.5f, quakeBurstMs = 2_500L,
            omenTintArgb = 0xFF060E2A, omenTintAlpha = 0.45f,
            omenParticle = OmenParticle.STARDUST, omenParticleCount = 110,
            omenParticleColorArgb = 0xFFFFF2C8, omenSecondaryColorArgb = 0xFF9EC8FF,
            omenEdge = OmenEdge.NONE, omenBuildingEffect = OmenBuildingEffect.NONE,
            quakePattern = QuakePattern.STEADY
        ),
        Festival(
            "zhongyuan", "中元·鬼门开", 23, 1.10f, "鬼门大开，百鬼夜行，鬼王将至",
            mapOf(
                EnemyKind.SWARM to 25, EnemyKind.GHOST to 20, EnemyKind.RESOURCE_RAIDER to 15,
                EnemyKind.TOWER_BREAKER to 15, EnemyKind.HALL_RAIDER to 15, EnemyKind.FLYING to 10
            ),
            bossKind = EnemyKind.BOSS_GHOST_KING, bossShare = 0.25f,
            omenKind = OmenKind.GHOST_GATE,
            omenCaption = "鬼门洞开，血月当空，建筑灯火接连熄灭……",
            quakeCaption = "阴风呼啸，黑雾侵蚀，大地剧震……",
            omenEnvDurationMs = 20_000L, omenDarkness = 0.65f,
            quakeAmplitudeDp = 9f, quakeBurstMs = 5_500L,
            omenTintArgb = 0xFF12061E, omenTintAlpha = 0.55f,
            omenParticle = OmenParticle.GHOST_FIRE, omenParticleCount = 50,
            omenParticleColorArgb = 0xFF8CFF9E, omenSecondaryColorArgb = 0xFF6FD8FF,
            omenEdge = OmenEdge.BLACK_MIST_ERODE,
            omenBuildingEffect = OmenBuildingEffect.LIGHTS_OUT,
            quakePattern = QuakePattern.IRREGULAR
        ),
        Festival(
            "zhongqiu", "中秋", 28, 0.75f, "月华大盛，飞兽借月光夜袭",
            mapOf(EnemyKind.FLYING to 50, EnemyKind.GHOST to 20, EnemyKind.TOWER_BREAKER to 30),
            omenKind = OmenKind.MOON,
            omenCaption = "银白月光渐染月晕，桂花飘落，月色泛红……",
            quakeCaption = "月晕血红，大地在震颤……",
            omenDarkness = 0.35f, quakeAmplitudeDp = 5f, quakeBurstMs = 3_500L,
            omenTintArgb = 0xFF1A2233, omenTintAlpha = 0.40f,
            omenParticle = OmenParticle.OSMANTHUS, omenParticleCount = 60,
            omenParticleColorArgb = 0xFFFFE9A8, omenSecondaryColorArgb = 0xFFFF6B57,
            omenEdge = OmenEdge.NONE, omenBuildingEffect = OmenBuildingEffect.NONE,
            quakePattern = QuakePattern.STEADY
        ),
        Festival(
            "chongyang", "重阳", 33, 0.80f, "登高望远，山兽群自群山涌下",
            mapOf(EnemyKind.TANK to 45, EnemyKind.HALL_RAIDER to 30, EnemyKind.SWARM to 25),
            omenKind = OmenKind.MOUNTAIN_DUST,
            omenCaption = "土黄山雾涌下，落石尘扬……",
            quakeCaption = "山体轰鸣，落石滚滚，大地在震颤……",
            omenDarkness = 0.45f, quakeAmplitudeDp = 6.5f, quakeBurstMs = 4_500L,
            omenTintArgb = 0xFF2A1E0E, omenTintAlpha = 0.45f,
            omenParticle = OmenParticle.ROCK_DUST, omenParticleCount = 70,
            omenParticleColorArgb = 0xFFC8A878, omenSecondaryColorArgb = 0xFFA88860,
            omenEdge = OmenEdge.MIST, omenBuildingEffect = OmenBuildingEffect.NONE,
            quakePattern = QuakePattern.RUMBLE
        ),
        Festival(
            "dongzhi", "冬至", 39, 0.90f, "寒潮侵袭，防御塔机括迟滞",
            mapOf(EnemyKind.TANK to 35, EnemyKind.HALL_RAIDER to 30, EnemyKind.TOWER_BREAKER to 20, EnemyKind.SWARM to 15),
            winter = true,
            omenKind = OmenKind.SNOW,
            omenCaption = "冰蓝寒气漫上屋檐，雪花纷飞，霜冻爬上建筑……",
            quakeCaption = "冻土开裂，大地在震颤……",
            omenDarkness = 0.45f, quakeAmplitudeDp = 5.5f, quakeBurstMs = 3_500L,
            omenTintArgb = 0xFF0E1E33, omenTintAlpha = 0.45f,
            omenParticle = OmenParticle.SNOWFLAKE, omenParticleCount = 120,
            omenParticleColorArgb = 0xFFFFFFFF, omenSecondaryColorArgb = 0xFFD8EEFF,
            omenEdge = OmenEdge.FROST_CREEP,
            omenBuildingEffect = OmenBuildingEffect.FROST_EDGE,
            quakePattern = QuakePattern.STEADY
        ),
        Festival(
            "chuxi", "除夕", 45, 1.00f, "爆竹声中，年兽踏雪而来",
            mapOf(EnemyKind.SWARM to 60, EnemyKind.RESOURCE_RAIDER to 40),
            bossKind = EnemyKind.BOSS_NIAN, bossShare = 0.70f,
            omenKind = OmenKind.RED_MIST,
            omenCaption = "暗红夜色里远处鞭炮火光闪烁……",
            quakeCaption = "年兽的脚步由远及近，大地剧震……",
            omenEnvDurationMs = 15_000L, omenDarkness = 0.55f,
            quakeAmplitudeDp = 12f, quakeBurstMs = 6_500L,
            omenTintArgb = 0xFF2E0608, omenTintAlpha = 0.50f,
            omenParticle = OmenParticle.FIRECRACKER, omenParticleCount = 40,
            omenParticleColorArgb = 0xFFFFB03A, omenSecondaryColorArgb = 0xFFC8402E,
            omenEdge = OmenEdge.VIGNETTE_DARK, omenBuildingEffect = OmenBuildingEffect.NONE,
            quakePattern = QuakePattern.FOOTSTEP
        )
    )

    fun festivalOn(day: Int): Festival? = FESTIVALS.firstOrNull { it.day == day }

    fun festivalById(id: String): Festival? = FESTIVALS.firstOrNull { it.id == id }

    fun dateLabel(year: Int, day: Int): String {
        val f = festivalOn(day)
        return if (day == 1) "第${year}年 · 正月初一"
        else if (f != null) "第${year}年 · 第${day}天（${f.name}）"
        else "第${year}年 · 第${day}天"
    }

    fun yearCoefficient(year: Int): Float = 1f + 0.25f * (year - 1).coerceAtLeast(0)

    // ---------------- 统御值 ----------------

    /** 每只守卫异兽占用的统御值 */
    fun commandCost(type: BeastType): Int = when (type) {
        BeastType.NINE_TAIL_FOX -> 2
        BeastType.QIONGQI -> 3
        BeastType.TAOTIE -> 4
        BeastType.XUANWU -> 5
        BeastType.YINGLONG -> 4
        BeastType.ZHUQUE -> 4
        BeastType.ZHULONG -> 5
        BeastType.BAIZE -> 4
    }

    /** 统御值上限，随大殿等级提升 */
    fun commandCap(hallLevel: Int): Int = 8 + 4 * (hallLevel - 1).coerceAtLeast(0)

    // ---------------- 战力评估 ----------------

    /** 单位战力折算（守卫与敌方共用同一把尺） */
    fun unitPower(hp: Float, atk: Float): Float = hp / 8f + atk * 1.5f

    fun guardPower(state: PlayerState, type: BeastType): Float {
        val cfg = GameConfig.beastConfig(type)
        val bs = state.beast(type)
        return unitPower(
            cfg.hp(bs.level, bs.stars) * GameConfig.defenseHpBonus(state),
            cfg.atk(bs.level, bs.stars)
        )
    }

    /** 玩家实际防守战力：防御塔输出 + 建筑血量折算 + 统御上限内最强的守卫池 */
    fun playerDefensePower(state: PlayerState): Float {
        var power = 0f
        for (b in state.buildings) {
            if (!b.placed() || b.level <= 0) continue
            val cfg = GameConfig.buildingConfig(b.type)
            val hp = cfg.hp[(b.level - 1).coerceIn(0, cfg.hp.lastIndex)].toFloat()
            power += if (GameConfig.isTower(b.type)) {
                val dmg = cfg.damage.getOrElse(b.level - 1) { 0 }.toFloat()
                (dmg / cfg.atkInterval) * 8f + hp / 25f
            } else {
                hp / 50f
            }
        }
        // 守卫池：按战力从高到低装入统御上限
        val cap = commandCap(GameConfig.townHallLevel(state))
        var used = 0
        val pool = BeastType.entries
            .flatMap { t -> List(state.beast(t).count) { t } }
            .sortedByDescending { guardPower(state, it) }
        for (t in pool) {
            val cost = commandCost(t)
            if (used + cost > cap) continue
            used += cost
            power += guardPower(state, t)
        }
        return power
    }

    /** 大殿等级对应的基准防守战力（期望发育水平） */
    fun hallBaselinePower(hallLevel: Int): Float {
        val k = (hallLevel - 1).coerceAtLeast(0)
        return 150f + 180f * k + 40f * k * k
    }

    /** 有效基准：实际战力钳制在基准的 75%..130% */
    fun effectiveBasePower(state: PlayerState): Float {
        val baseline = hallBaselinePower(GameConfig.townHallLevel(state))
        return playerDefensePower(state).coerceIn(baseline * 0.75f, baseline * 1.30f)
    }

    /** 兽潮战力预算 = 有效基准 × 节日压力系数 × 年份系数（年份取节日所在年，排队补打时日历可能已翻年） */
    fun waveBudget(state: PlayerState, festival: Festival, year: Int = state.calendarYear): Float =
        effectiveBasePower(state) * festival.pressure * yearCoefficient(year)

    /** 守住奖励：按兽潮预算折算 */
    fun waveReward(budget: Float): Resources = Resources(
        jade = (budget * 0.9f).roundToInt(),
        wood = (budget * 0.6f).roundToInt(),
        dew = (budget * 0.35f).roundToInt()
    )

    // ---------------- 兽潮生成 ----------------

    data class EnemySpec(
        val kind: EnemyKind,
        val hp: Float,
        val atk: Float,
        /** 出场延迟（秒） */
        val spawnDelay: Float,
        val boss: Boolean = false
    ) {
        val power: Float get() = unitPower(hp, atk)
    }

    /** 敌方数值缩放：随大殿等级与年份成长，避免后期只堆数量 */
    fun enemyStatScale(hallLevel: Int, year: Int): Float =
        (1f + 0.22f * (hallLevel - 1).coerceAtLeast(0)) * (1f + 0.18f * (year - 1).coerceAtLeast(0))

    /**
     * 按预算生成兽潮：Boss 先占份额，其余按构成权重抽取，
     * 总战力约等于预算（最后一只可能略超）。确定性：同 seed 同构成。
     */
    fun generateWave(
        festival: Festival,
        budget: Float,
        hallLevel: Int,
        year: Int,
        seed: Long
    ): List<EnemySpec> {
        val rnd = Random(seed)
        val scale = enemyStatScale(hallLevel, year)
        val specs = mutableListOf<EnemySpec>()
        var remaining = budget

        val bossKind = festival.bossKind
        if (bossKind != null && festival.bossShare > 0f) {
            val bossBudget = budget * festival.bossShare
            // Boss 数值按份额反推（战力 = hp/8 + atk*1.5），小预算时等比缩小不超标
            val atk = minOf(bossKind.baseAtk * scale, bossBudget * 0.35f / 1.5f)
            val hp = ((bossBudget - atk * 1.5f) * 8f).coerceAtLeast(60f)
            specs.add(EnemySpec(bossKind, hp, atk, spawnDelay = 20f, boss = true))
            remaining -= unitPower(hp, atk)
        }

        val kinds = festival.composition.keys.toList()
        val weights = kinds.map { festival.composition[it] ?: 0 }
        val totalWeight = weights.sum().coerceAtLeast(1)
        var guard = 0
        while (remaining > 8f && guard < 300) {
            guard++
            var roll = rnd.nextInt(totalWeight)
            var kind = kinds.last()
            for (i in kinds.indices) {
                if (roll < weights[i]) {
                    kind = kinds[i]
                    break
                }
                roll -= weights[i]
            }
            val hp = kind.baseHp * scale
            val atk = kind.baseAtk * scale
            val power = unitPower(hp, atk)
            if (power > remaining * 1.6f && specs.size >= 3) break
            specs.add(EnemySpec(kind, hp, atk, spawnDelay = 0f))
            remaining -= power
        }
        if (specs.none { !it.boss }) {
            val kind = kinds.first()
            specs.add(EnemySpec(kind, kind.baseHp * scale, kind.baseAtk * scale, 0f))
        }
        // 分批出场：总出场时长约 45 秒，Boss 固定在 20 秒压阵
        val normals = specs.filter { !it.boss }
        val interval = if (normals.size <= 1) 0f else (45f / normals.size).coerceAtMost(4f)
        var idx = 0
        return specs.map { spec ->
            if (spec.boss) spec else spec.copy(spawnDelay = idx++ * interval)
        }
    }

    // ---------------- 重开 20% 折算 ----------------

    /** 资源每种保留 20%（向下取整） */
    fun retainedResources(r: Resources): Resources =
        Resources(r.jade / 5, r.wood / 5, r.dew / 5)

    /** 建筑随机保留座数：20% 四舍五入，至少 1 座（无建筑时 0） */
    fun retainedBuildingCount(total: Int): Int =
        if (total <= 0) 0 else (total * 0.2f).roundToInt().coerceAtLeast(1)

    /** 兵种等级折算：20% 四舍五入，最低 1 级 */
    fun retainedBeastLevel(level: Int): Int =
        (level * 0.2f).roundToInt().coerceAtLeast(1)

    /** 大殿是否已被摧毁（防守失败判定） */
    fun isHallDestroyed(destroyedTypes: Collection<BuildingType>): Boolean =
        BuildingType.TOWN_HALL in destroyedTypes
}

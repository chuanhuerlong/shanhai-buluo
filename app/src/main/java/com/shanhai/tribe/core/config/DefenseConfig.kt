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
 * 累计前台在线时长推进、退出/后台暂停：1 游戏日 = 2 小时累计前台在线时长（v2.0 双轨时钟）
 * （[DAY_ONLINE_MS]），一年 45 游戏日 = 90 小时在线；建造/研究/训练走真实时间离线运行；
 * 关闭/切后台期间时钟冻结，不推进日期、不错过兽潮，回来从暂停处继续；
 * 节日兽潮在该日开始的累计在线时刻发动；
 * 兽潮到点直接发动（不弹确认），发动前只有征兆、没有倒计时。
 *
 * 兽潮战力预算 = 有效基准战力 × 节日压力系数 × 年份系数。
 * 有效基准以玩家实际防守战力为主，按大殿等级基准上下钳制：
 * 低于基准 80% 按 80% 算（躺平不减压），高于 125% 按 125% 算（超额准备有回报，v2.0）。
 * 预算在发动前 15 秒征兆开始时锁定。
 */
object DefenseConfig {

    const val YEAR_DAYS = 45
    /** 防守战时长上限（秒），超时且大殿存活判守住 */
    const val DEFENSE_TIME = 300f
    /** 防守断点保护次数上限（v2.0：切后台/进程被杀暂停保留，限 3 次） */
    const val DEFENSE_BREAKPOINT_LIMIT = 3
    /** v2.0 废除游戏日额外产出（双通道遗留），产出只走 EconomyEngine 实时通道；保留常量=0 兼容旧引用 */
    const val DAY_PRODUCTION_HOURS = 0f

    // ---------------- 累计在线时钟 ----------------

    /**
     * 1 游戏日 = 2 小时累计前台在线时长（v2.0；兽潮时钟前台推进，退出/后台暂停）。
     * 时间尺度只写这一处常量，改尺度改它即可；存档保存的是累计在线毫秒，
     * 调小尺度会使日期按新尺度前跳（产出结算封顶兜底），调大则高水位保日期不回退。
     */
    const val DAY_ONLINE_MS = 2L * 60 * 60 * 1000
    /** v2.0 前旧尺度（6 小时/日），旧档迁移等比换算用 */
    const val OLD_DAY_ONLINE_MS = 6L * 60 * 60 * 1000
    /** 最终征兆总时长：发动前 15 秒开始（地震 2 秒 → 正常画面 → 最后过场视频） */
    const val FINAL_OMEN_MS = 15_000L
    /** 征兆开头地震抖屏持续时长 */
    const val OMEN_QUAKE_MS = 2_000L
    /** 过场视频时长（放在征兆最后一段，播完直接开打） */
    const val OMEN_VIDEO_MS = 4_000L
    /**
     * 九节日过场视频映射：festivalId → assets 路径（4 秒横版，征兆最后 4 秒全屏播放）。
     * S18 中元恢复原视频全屏主导（基地黑雾转场衔接，见 FestivalEnvironment 转场状态机）；
     * 视频文件缺失/播放失败时暗雾兜底过渡等待开打，不阻塞流程。
     */
    val OMEN_VIDEO_ASSETS: Map<String, String> = mapOf(
        "yuanxiao" to "video/yuanxiao_omen.mp4",
        "qingming" to "video/qingming_omen.mp4",
        "duanwu" to "video/duanwu_omen.mp4",
        "qixi" to "video/qixi_omen.mp4",
        "zhongqiu" to "video/zhongqiu_omen.mp4",
        "chongyang" to "video/chongyang_omen.mp4",
        "dongzhi" to "video/dongzhi_omen.mp4",
        "chuxi" to "video/chuxi_omen.mp4",
        "zhongyuan" to "video/zhongyuan_omen.mp4"
    )
    /**
     * 经营产出单次结算封顶：最多按 3 个游戏日量发放（日期与兽潮队列不封顶）。
     * 在线推进下正常逐日结算、基本不触发，只作尺度常量调小等异常跳变的兜底。
     */
    const val PRODUCTION_SETTLE_CAP_DAYS = 3

    /** 冬至寒潮：防御塔攻击间隔倍率（攻速降低） */
    const val WINTER_TOWER_INTERVAL_MUL = 1.25f // v5.0 冬至寒潮塔攻速间隔×1.25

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
        val pref: EnemyPref,
        /** 基础护甲（fix8-B 自拟：冲殿兽/山兽/Boss 为重甲>=30，玄龟炮+55%与破甲对其生效） */
        val armor: Float = 0f
    ) {
        SWARM("灯兽群", BeastType.NINE_TAIL_FOX, 50f, 10f, 2.0f, false, EnemyPref.NEAREST, armor = 0f),
        RESOURCE_RAIDER("掠夺兽", BeastType.TAOTIE, 85f, 18f, 1.8f, false, EnemyPref.RESOURCE, armor = 15f),
        TOWER_BREAKER("拆塔兽", BeastType.QIONGQI, 125f, 27f, 1.6f, false, EnemyPref.DEFENSE, armor = 20f),
        HALL_RAIDER("冲殿兽", BeastType.XUANWU, 230f, 25f, 1.3f, false, EnemyPref.HALL, armor = 35f),
        FLYING("飞兽", BeastType.ZHUQUE, 95f, 23f, 1.9f, true, EnemyPref.NEAREST, armor = 5f),
        TANK("山兽", BeastType.XUANWU, 360f, 17f, 1.1f, false, EnemyPref.HALL, armor = 45f),
        GHOST("幽魂", BeastType.YINGLONG, 80f, 20f, 1.9f, true, EnemyPref.NEAREST, armor = 0f),
        /** 妖术师（v5.0）：治疗友军，每次 min(4% 目标最大生命, 80)；自身攻击低 */
        SHAMAN("妖术师", BeastType.BAIZE, 90f, 8f, 1.7f, false, EnemyPref.NEAREST, armor = 5f),
        BOSS_GHOST_KING("鬼王", BeastType.ZHULONG, 900f, 55f, 1.2f, false, EnemyPref.HALL, armor = 30f),
        BOSS_NIAN("年兽", BeastType.TAOTIE, 1200f, 65f, 1.25f, false, EnemyPref.HALL, armor = 40f)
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
        /** 征兆地震抖幅（dp）：元宵轻 < 重阳中 < 中元强 < 除夕最强 */
        val quakeAmplitudeDp: Float = 6f,
        /** Boss 强度档（v5.0 BossTier）：中元鬼王/除夕年兽 1.25，其余无 Boss 为 1.0 */
        val bossTier: Float = 1f,
        /** 是否有节日征兆视频（普通兽潮无视频，仅地震） */
        val hasOmenVideo: Boolean = true
    )

    /**
     * 兽潮日历（v5.0）：固定游戏日 4、8、13、17、22、26、31、35、40、45。
     * 九节日征兆视频保留并映射：4元宵 8清明 13端午 17七夕 22冬至 26普通兽潮
     * （无视频、仅地震）31中元 35中秋 40重阳 45除夕。
     * 压力系数按文档锚点指数插值：4日0.85 → 17日1.00 → 22日冬至0.95（寒潮间隔×1.25，
     * 有效压力约1.19）→ 26日1.10 → 31日中元1.25 → 45日除夕1.20；
     * 8日≈0.89、13日≈0.95、35日≈1.24、40日≈1.22 为锚点间插值。
     */
    val FESTIVALS: List<Festival> = listOf(
        Festival(
            "yuanxiao", "元宵", 4, 0.85f, "灯火通明，灯兽群在夜色中聚集",
            mapOf(EnemyKind.SWARM to 65, EnemyKind.RESOURCE_RAIDER to 25, EnemyKind.SHAMAN to 10), quakeAmplitudeDp = 3f,
        ),
        Festival(
            "qingming", "清明", 8, 0.89f, "阴雨连绵，幽魂自荒冢飘出",
            mapOf(EnemyKind.GHOST to 40, EnemyKind.SWARM to 30, EnemyKind.RESOURCE_RAIDER to 20, EnemyKind.SHAMAN to 10), quakeAmplitudeDp = 4f,
        ),
        Festival(
            "duanwu", "端午", 13, 0.95f, "江水泛涨，水兽顺流而下",
            mapOf(EnemyKind.RESOURCE_RAIDER to 35, EnemyKind.SWARM to 30, EnemyKind.TANK to 25, EnemyKind.SHAMAN to 10), quakeAmplitudeDp = 4.5f,
        ),
        Festival(
            "qixi", "七夕", 17, 1.00f, "银河横空，双生异兽成对出没",
            mapOf(EnemyKind.FLYING to 40, EnemyKind.TOWER_BREAKER to 30, EnemyKind.SWARM to 20, EnemyKind.SHAMAN to 10), quakeAmplitudeDp = 3.5f,
        ),
        Festival(
            "dongzhi", "冬至", 22, 0.95f, "寒潮侵袭，防御塔机括迟滞（塔攻速间隔×1.25）",
            mapOf(EnemyKind.TANK to 35, EnemyKind.HALL_RAIDER to 30, EnemyKind.TOWER_BREAKER to 20, EnemyKind.SWARM to 15),
            winter = true, quakeAmplitudeDp = 5.5f,
        ),
        Festival(
            "putong", "普通兽潮", 26, 1.10f, "山野异兽无故躁动，成群压境",
            mapOf(
                EnemyKind.SWARM to 30, EnemyKind.RESOURCE_RAIDER to 20, EnemyKind.TOWER_BREAKER to 20,
                EnemyKind.HALL_RAIDER to 20, EnemyKind.SHAMAN to 10
            ),
            quakeAmplitudeDp = 6f, hasOmenVideo = false,
        ),
        Festival(
            "zhongyuan", "中元·鬼门开", 31, 1.25f, "鬼门大开，百鬼夜行，鬼王将至",
            mapOf(
                EnemyKind.SWARM to 22, EnemyKind.GHOST to 18, EnemyKind.RESOURCE_RAIDER to 13,
                EnemyKind.TOWER_BREAKER to 15, EnemyKind.HALL_RAIDER to 15, EnemyKind.FLYING to 10,
                EnemyKind.SHAMAN to 7
            ),
            bossKind = EnemyKind.BOSS_GHOST_KING, bossShare = 0.25f, bossTier = 1.25f,
            quakeAmplitudeDp = 9f, // S18 中元全屏原视频+基地黑雾转场
        ),
        Festival(
            "zhongqiu", "中秋", 35, 1.24f, "月华大盛，飞兽借月光夜袭",
            mapOf(EnemyKind.FLYING to 45, EnemyKind.GHOST to 20, EnemyKind.TOWER_BREAKER to 25, EnemyKind.SHAMAN to 10), quakeAmplitudeDp = 5f,
        ),
        Festival(
            "chongyang", "重阳", 40, 1.22f, "登高望远，山兽群自群山涌下",
            mapOf(EnemyKind.TANK to 40, EnemyKind.HALL_RAIDER to 30, EnemyKind.SWARM to 20, EnemyKind.SHAMAN to 10), quakeAmplitudeDp = 6.5f,
        ),
        Festival(
            "chuxi", "除夕", 45, 1.20f, "爆竹声中，年兽踏雪而来",
            mapOf(EnemyKind.SWARM to 55, EnemyKind.RESOURCE_RAIDER to 35, EnemyKind.SHAMAN to 10),
            bossKind = EnemyKind.BOSS_NIAN, bossShare = 0.70f, bossTier = 1.25f,
            quakeAmplitudeDp = 12f,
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

    /** 每只守卫异兽占用的统御值 = 人口权重（BeastConfig.housingSpace，总案 3.1/4.1） */
    fun commandCost(type: BeastType): Int = GameConfig.beastConfig(type).housingSpace

    /** 统御值上限（既有规则保留），随大殿等级提升 */
    fun commandCap(hallLevel: Int): Int = 8 + 4 * (hallLevel - 1).coerceAtLeast(0)

    /**
     * 守军上限（v5.0）：GarrisonCap = min(军营总人口上限, 15 + 10×TH)。
     * 与统御值同时生效、取更严者（见 DefenseEngine.commandCap）。
     */
    fun garrisonCap(hallLevel: Int): Int =
        minOf(GameConfig.campPopCap(hallLevel), 15 + 10 * hallLevel.coerceAtLeast(1))

    /** 守卫部署人口上限：统御值与 GarrisonCap 取更严 */
    fun deployCap(hallLevel: Int): Int = minOf(commandCap(hallLevel), garrisonCap(hallLevel))

    // ---------------- 战力评估 ----------------

    /**
     * 单位有效战力（v2.0）：P = HP×(1+基础护甲/100)/10 + DPS×1.8。
     * [dps] 为每秒伤害；敌方单位攻速按 1/s 口径以攻击力代入。
     * 重甲判定只读基础护甲，麒麟光环 +20 不计入（防反向坑害）。
     */
    fun unitPower(hp: Float, dps: Float, armor: Float = 0f): Float =
        hp * (1f + armor / 100f) / 10f + dps * 1.8f

    fun guardPower(state: PlayerState, type: BeastType): Float {
        val cfg = GameConfig.beastConfig(type)
        val bs = state.beast(type)
        // v5.0 双重门控：按有效等级/星级评估
        val lv = GameConfig.effectiveBeastLevel(state, bs.level)
        val st = GameConfig.effectiveBeastStars(state, bs.stars)
        val dps = cfg.atk(lv, st) / cfg.atkInterval
        return unitPower(
            cfg.hp(lv, st) * GameConfig.defenseHpBonus(state),
            dps, cfg.armor
        )
    }

    /**
     * 单座防御塔战力（v2.0）：输出塔 DPS×4.0 + HP/20；
     * 控场/召唤/光环塔（寒玉/机关俑/星盘）按同等级青鸾塔战力 70%/70%/85% 计，
     * 解决辅助塔计 0 分。
     */
    fun towerPower(type: BuildingType, level: Int): Float {
        val lv = level.coerceIn(1, 15)
        fun outputPower(t: BuildingType): Float {
            val cfg = GameConfig.buildingConfig(t)
            val dps = cfg.damage.getOrElse(lv - 1) { 0 }.toFloat() / cfg.atkInterval
            return dps * 4f + cfg.hp[lv - 1] / 20f
        }
        return when (type) {
            BuildingType.HANYU_TOWER, BuildingType.YONG_CAMP ->
                outputPower(BuildingType.QINGLUAN_TOWER) * 0.70f
            BuildingType.LINGYUN_DISK ->
                outputPower(BuildingType.QINGLUAN_TOWER) * 0.85f
            else -> outputPower(type)
        }
    }

    /** 玩家实际防守战力：防御塔战力 + 统御上限内最强的守卫池（v2.0，非塔建筑不计） */
    fun playerDefensePower(state: PlayerState): Float {
        var power = 0f
        for (b in state.buildings) {
            if (!b.placed() || b.level <= 0) continue
            if (GameConfig.isTower(b.type)) power += towerPower(b.type, b.level)
        }
        val cap = deployCap(GameConfig.townHallLevel(state)) // 统御与GarrisonCap取更严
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

    /** 大殿基准战力 P_base（v5.0）：550 + 620×(TH-1) + 210×(TH-1)²（TH1=550 / TH5=6390 / TH10=23140 / TH15=50390） */
    fun hallBaselinePower(hallLevel: Int): Float {
        val k = (hallLevel - 1).coerceAtLeast(0)
        return 550f + 620f * k + 210f * k * k
    }

    /** 有效基准：实际战力钳制在 P_base 的 0.95..1.35 倍（v5.0 高压钳制） */
    fun effectiveBasePower(state: PlayerState): Float {
        val baseline = hallBaselinePower(GameConfig.townHallLevel(state))
        return playerDefensePower(state).coerceIn(baseline * 0.95f, baseline * 1.35f)
    }

    /** 兽潮战力预算 WaveBudget = clamp(P_player, 0.95×P_base, 1.35×P_base) × Pressure × YearFactor */
    fun waveBudget(state: PlayerState, festival: Festival, year: Int = state.calendarYear): Float =
        effectiveBasePower(state) * festival.pressure * yearCoefficient(year)

    /**
     * 兽潮奖励（v5.0，以实际 WaveBudget 计算）：守住木×1.80 / 露×0.90 / 玉×0.15；
     * 大殿未毁但失败（超时未清完等非守住结算）发 35%；大殿归零 0%。
     * 中元/除夕首次击败额外灵玉 30×TH / 60×TH（由 DefenseFlow 按首胜记录发放）。
     */
    fun waveReward(budget: Float): Resources = Resources(
        jade = (budget * 0.15f).roundToInt(),
        wood = (budget * 1.80f).roundToInt(),
        dew = (budget * 0.90f).roundToInt()
    )

    /** 失败但大殿未毁的奖励（守住奖励的 35%） */
    fun waveFailReward(budget: Float): Resources = waveReward(budget) * 0.35f

    /** 中元/除夕首胜额外灵玉：中元 30×TH、除夕 60×TH，其余节日 0 */
    fun waveFirstWinJade(festival: Festival, hallLevel: Int): Int = when (festival.id) {
        "zhongyuan" -> 30 * hallLevel
        "chuxi" -> 60 * hallLevel
        else -> 0
    }

    // ---------------- Boss 规格（v5.0） ----------------

    /**
     * Boss 生命：(10000 + 2000×TH + 350×TH²) × EnemyScale × BossTier。
     * 注：文档锚点「TH15 年兽 273,435 HP」与公式不符（公式 TH15/Tier1.25/Scale=1
     * 为 148,438；带 EnemyScale(TH15,年1)=3.52 为 522,500），以公式为准。
     */
    fun bossHp(hallLevel: Int, year: Int, bossTier: Float): Float =
        (10_000f + 2_000f * hallLevel + 350f * hallLevel * hallLevel) *
            enemyStatScale(hallLevel, year) * bossTier

    /**
     * Boss 攻击 DPS：(0.032 × 30500) × (TH/15) × BossTier
     * （TH15/Tier1.25 = 1220，与文档锚点一致）；攻速 0.8/s，
     * 对城墙 ×2.0、对塔 ×1.5、对大殿 ×1.0（结算在 DefenseEngine）。
     */
    fun bossAttackDps(hallLevel: Int, bossTier: Float): Float =
        (0.032f * 30_500f) * (hallLevel / 15f) * bossTier

    /** Boss 攻速（次/秒） */
    const val BOSS_ATK_PER_SEC = 0.8f
    /** Boss 受击间隔保护（秒）：两次受伤结算至少间隔 0.5 秒（DoT 按累计结算） */
    const val BOSS_HURT_GUARD_SEC = 0.5f
    /** Boss 冲撞间隔（秒）与额外伤害（目标最大生命比例；大殿上限 2%） */
    const val BOSS_CHARGE_INTERVAL_SEC = 10f
    const val BOSS_CHARGE_FRAC = 0.03f
    const val BOSS_CHARGE_HALL_FRAC = 0.02f

    /** 同屏普通敌军上限（v5.0） */
    const val MAX_ON_SCREEN_ENEMIES = 120
    /** 溢出批次间隔（秒）与最大批次数 */
    const val OVERFLOW_BATCH_INTERVAL_SEC = 8f
    const val OVERFLOW_MAX_BATCHES = 3

    /** 溢出倍率：OverflowFactor = min(2.5, sqrt(RawCount/120))，RawCount<=120 时为 1 */
    fun overflowFactor(rawCount: Int): Float =
        if (rawCount <= MAX_ON_SCREEN_ENEMIES) 1f
        else minOf(2.5f, kotlin.math.sqrt(rawCount.toFloat() / MAX_ON_SCREEN_ENEMIES))

    /** 妖术师单次治疗量：min(4% 目标最大生命, 80) */
    fun shamanHealAmount(targetMaxHp: Float): Float = minOf(0.04f * targetMaxHp, 80f)

    // ---------------- 兽潮生成 ----------------

    data class EnemySpec(
        val kind: EnemyKind,
        val hp: Float,
        val atk: Float,
        /** 出场延迟（秒） */
        val spawnDelay: Float,
        val boss: Boolean = false,
        /** 基础护甲（取 EnemyKind.armor） */
        val armor: Float = kind.armor
    ) {
        val power: Float get() = unitPower(hp, atk, armor)
    }

    /**
     * 敌方单体缩放（v2.0 唯一口径）：Scale = 1 + 0.18×(TH-1) + 0.15×(Year-1)。
     * 先缩放单体 HP/攻击，再以缩放后单体战力除预算抽编队，杜绝数量与属性双重膨胀。
     */
    fun enemyStatScale(hallLevel: Int, year: Int): Float =
        1f + 0.18f * (hallLevel - 1).coerceAtLeast(0) + 0.15f * (year - 1).coerceAtLeast(0)

    /**
     * 按预算生成兽潮（v5.0）：Boss 按公式规格生成（HP/DPS 见 [bossHp]/[bossAttackDps]，
     * 不再按预算份额反推；bossShare 仅作普通敌军预算扣减口径，Boss 战力超出份额
     * 部分不扣普通预算，保证高压）；普通敌军按构成权重抽取至预算耗尽。
     * 同屏上限 120 只：RawCount>120 时单体 HP/攻击乘 OverflowFactor=
     * min(2.5, sqrt(RawCount/120)) 压缩数量；压缩后仍超 120 的部分切入第 2、3 批
     * （间隔 8 秒），预算不丢弃。确定性：同 seed 同构成。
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
            val hp = bossHp(hallLevel, year, festival.bossTier)
            // 攻速 0.8/s：单发攻击 = DPS / 0.8
            val atk = bossAttackDps(hallLevel, festival.bossTier) / BOSS_ATK_PER_SEC
            specs.add(EnemySpec(bossKind, hp, atk, spawnDelay = 20f, boss = true))
            remaining -= budget * festival.bossShare
        }

        val kinds = festival.composition.keys.toList()
        val weights = kinds.map { festival.composition[it] ?: 0 }
        val totalWeight = weights.sum().coerceAtLeast(1)
        val normals = mutableListOf<EnemySpec>()
        var guard = 0
        while (remaining > 8f && guard < 3000) {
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
            val power = unitPower(hp, atk, kind.armor)
            if (power > remaining * 1.6f && normals.size >= 3) break
            normals.add(EnemySpec(kind, hp, atk, spawnDelay = 0f))
            remaining -= power
        }
        if (normals.isEmpty()) {
            val kind = kinds.first()
            normals.add(EnemySpec(kind, kind.baseHp * scale, kind.baseAtk * scale, 0f))
        }

        // 同屏 120 上限与溢出转化：先按 OverflowFactor 强化单体并等比压缩数量
        val rawCount = normals.size
        val factor = overflowFactor(rawCount)
        val compressed: List<EnemySpec> = if (factor <= 1f) {
            normals
        } else {
            // 3 批 × 120 为硬上限：超出部分继续折算进单体强度，预算不丢弃
            val keep = (rawCount / factor).roundToInt()
                .coerceIn(1, MAX_ON_SCREEN_ENEMIES * OVERFLOW_MAX_BATCHES)
            val effFactor = rawCount.toFloat() / keep
            normals.take(keep).map { it.copy(hp = it.hp * effFactor, atk = it.atk * effFactor) }
        }
        // 分批出场：批内约 45 秒内陆续进场；超 120 的部分切第 2、3 批（间隔 8 秒）
        val batches = compressed.chunked(MAX_ON_SCREEN_ENEMIES).take(OVERFLOW_MAX_BATCHES)
        val result = mutableListOf<EnemySpec>()
        result.addAll(specs) // Boss 固定 20 秒压阵
        batches.forEachIndexed { batchIdx, batch ->
            val interval = if (batch.size <= 1) 0f else (45f / batch.size).coerceAtMost(4f)
            batch.forEachIndexed { idx, spec ->
                result.add(spec.copy(spawnDelay = batchIdx * OVERFLOW_BATCH_INTERVAL_SEC + idx * interval))
            }
        }
        return result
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

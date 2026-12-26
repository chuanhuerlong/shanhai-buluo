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

    /** 节日征兆的表现变体（overlay 粒子/色调，见 ui/defense/OmenOverlay） */
    enum class OmenKind {
        LANTERN,      // 元宵：灯火忽明忽暗 + 红光晕
        MIST_FIRE,    // 清明：雾起 + 幽火
        RAIN,         // 端午：雨幕水汽
        STARLIGHT,    // 七夕：星光闪烁
        GHOST_GATE,   // 中元：鬼火 + 边缘黑雾 + 阴风（最强）
        MOON,         // 中秋：月晕 + 月光泛红
        MOUNTAIN_DUST,// 重阳：山雾 + 落石尘
        SNOW,         // 冬至：寒风雪花 + 冰霜边缘
        RED_MIST      // 除夕：红雾 + 沉重脚步震动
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
        /** 抖屏幅度（dp，除夕最强） */
        val quakeAmplitudeDp: Float = 6f,
        /** 每周期抖动时长（除夕/中元更久） */
        val quakeBurstMs: Long = QUAKE_BURST_MS
    )

    val FESTIVALS: List<Festival> = listOf(
        Festival(
            "yuanxiao", "元宵", 5, 0.35f, "灯火通明，灯兽群在夜色中聚集",
            mapOf(EnemyKind.SWARM to 70, EnemyKind.RESOURCE_RAIDER to 30),
            omenKind = OmenKind.LANTERN, omenCaption = "灯火忽明忽暗，红光晕开……"
        ),
        Festival(
            "qingming", "清明", 10, 0.50f, "阴雨连绵，幽魂自荒冢飘出",
            mapOf(EnemyKind.GHOST to 45, EnemyKind.SWARM to 35, EnemyKind.RESOURCE_RAIDER to 20),
            omenKind = OmenKind.MIST_FIRE, omenCaption = "雾气漫起，幽火浮动……"
        ),
        Festival(
            "duanwu", "端午", 15, 0.60f, "江水泛涨，水兽顺流而下",
            mapOf(EnemyKind.RESOURCE_RAIDER to 40, EnemyKind.SWARM to 35, EnemyKind.TANK to 25),
            omenKind = OmenKind.RAIN, omenCaption = "雨幕垂落，水汽弥漫……"
        ),
        Festival(
            "qixi", "七夕", 19, 0.55f, "银河横空，双生异兽成对出没",
            mapOf(EnemyKind.FLYING to 45, EnemyKind.TOWER_BREAKER to 30, EnemyKind.SWARM to 25),
            omenKind = OmenKind.STARLIGHT, omenCaption = "星光异常闪烁……", omenDarkness = 0.35f
        ),
        Festival(
            "zhongyuan", "中元·鬼门开", 23, 1.10f, "鬼门大开，百鬼夜行，鬼王将至",
            mapOf(
                EnemyKind.SWARM to 25, EnemyKind.GHOST to 20, EnemyKind.RESOURCE_RAIDER to 15,
                EnemyKind.TOWER_BREAKER to 15, EnemyKind.HALL_RAIDER to 15, EnemyKind.FLYING to 10
            ),
            bossKind = EnemyKind.BOSS_GHOST_KING, bossShare = 0.25f,
            omenKind = OmenKind.GHOST_GATE, omenCaption = "鬼火飘摇，黑雾压境，阴风阵阵……",
            quakeCaption = "阴风呼啸，大地在震颤……",
            omenEnvDurationMs = 20_000L, omenDarkness = 0.65f,
            quakeAmplitudeDp = 9f, quakeBurstMs = 5_000L
        ),
        Festival(
            "zhongqiu", "中秋", 28, 0.75f, "月华大盛，飞兽借月光夜袭",
            mapOf(EnemyKind.FLYING to 50, EnemyKind.GHOST to 20, EnemyKind.TOWER_BREAKER to 30),
            omenKind = OmenKind.MOON, omenCaption = "月晕泛红，月光如血……"
        ),
        Festival(
            "chongyang", "重阳", 33, 0.80f, "登高望远，山兽群自群山涌下",
            mapOf(EnemyKind.TANK to 45, EnemyKind.HALL_RAIDER to 30, EnemyKind.SWARM to 25),
            omenKind = OmenKind.MOUNTAIN_DUST, omenCaption = "山雾涌下，落石尘扬……"
        ),
        Festival(
            "dongzhi", "冬至", 39, 0.90f, "寒潮侵袭，防御塔机括迟滞",
            mapOf(EnemyKind.TANK to 35, EnemyKind.HALL_RAIDER to 30, EnemyKind.TOWER_BREAKER to 20, EnemyKind.SWARM to 15),
            winter = true,
            omenKind = OmenKind.SNOW, omenCaption = "寒风骤起，雪花冰霜漫上屋檐……"
        ),
        Festival(
            "chuxi", "除夕", 45, 1.00f, "爆竹声中，年兽踏雪而来",
            mapOf(EnemyKind.SWARM to 60, EnemyKind.RESOURCE_RAIDER to 40),
            bossKind = EnemyKind.BOSS_NIAN, bossShare = 0.70f,
            omenKind = OmenKind.RED_MIST, omenCaption = "红雾弥漫，远处传来沉重的脚步声……",
            quakeCaption = "沉重的脚步声由远及近，大地在震颤……",
            omenEnvDurationMs = 15_000L, omenDarkness = 0.55f,
            quakeAmplitudeDp = 12f, quakeBurstMs = 6_000L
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

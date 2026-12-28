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
     * 视频文件缺失/播放失败时保持正常基地画面等待开打，不阻塞流程。
     */
    val OMEN_VIDEO_ASSETS: Map<String, String> = mapOf(
        "yuanxiao" to "video/yuanxiao_omen.mp4",
        "qingming" to "video/qingming_omen.mp4",
        "duanwu" to "video/duanwu_omen.mp4",
        "qixi" to "video/qixi_omen.mp4",
        "zhongyuan" to "video/zhongyuan_omen.mp4",
        "zhongqiu" to "video/zhongqiu_omen.mp4",
        "chongyang" to "video/chongyang_omen.mp4",
        "dongzhi" to "video/dongzhi_omen.mp4",
        "chuxi" to "video/chuxi_omen.mp4"
    )
    /**
     * 经营产出单次结算封顶：最多按 3 个游戏日量发放（日期与兽潮队列不封顶）。
     * 在线推进下正常逐日结算、基本不触发，只作尺度常量调小等异常跳变的兜底。
     */
    const val PRODUCTION_SETTLE_CAP_DAYS = 3

    /** 冬至寒潮：防御塔攻击间隔倍率（攻速降低） */
    const val WINTER_TOWER_INTERVAL_MUL = 1.22f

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
        val quakeAmplitudeDp: Float = 6f
    )

    val FESTIVALS: List<Festival> = listOf(
        Festival(
            "yuanxiao", "元宵", 5, 0.35f, "灯火通明，灯兽群在夜色中聚集",
            mapOf(EnemyKind.SWARM to 70, EnemyKind.RESOURCE_RAIDER to 30), quakeAmplitudeDp = 3f,
        ),
        Festival(
            "qingming", "清明", 10, 0.50f, "阴雨连绵，幽魂自荒冢飘出",
            mapOf(EnemyKind.GHOST to 45, EnemyKind.SWARM to 35, EnemyKind.RESOURCE_RAIDER to 20), quakeAmplitudeDp = 4f,
        ),
        Festival(
            "duanwu", "端午", 15, 0.60f, "江水泛涨，水兽顺流而下",
            mapOf(EnemyKind.RESOURCE_RAIDER to 40, EnemyKind.SWARM to 35, EnemyKind.TANK to 25), quakeAmplitudeDp = 4.5f,
        ),
        Festival(
            "qixi", "七夕", 19, 0.55f, "银河横空，双生异兽成对出没",
            mapOf(EnemyKind.FLYING to 45, EnemyKind.TOWER_BREAKER to 30, EnemyKind.SWARM to 25), quakeAmplitudeDp = 3.5f,
        ),
        Festival(
            "zhongyuan", "中元·鬼门开", 23, 1.10f, "鬼门大开，百鬼夜行，鬼王将至",
            mapOf(
                EnemyKind.SWARM to 25, EnemyKind.GHOST to 20, EnemyKind.RESOURCE_RAIDER to 15,
                EnemyKind.TOWER_BREAKER to 15, EnemyKind.HALL_RAIDER to 15, EnemyKind.FLYING to 10
            ),
            bossKind = EnemyKind.BOSS_GHOST_KING, bossShare = 0.25f,
            quakeAmplitudeDp = 9f,
        ),
        Festival(
            "zhongqiu", "中秋", 28, 0.75f, "月华大盛，飞兽借月光夜袭",
            mapOf(EnemyKind.FLYING to 50, EnemyKind.GHOST to 20, EnemyKind.TOWER_BREAKER to 30), quakeAmplitudeDp = 5f,
        ),
        Festival(
            "chongyang", "重阳", 33, 0.80f, "登高望远，山兽群自群山涌下",
            mapOf(EnemyKind.TANK to 45, EnemyKind.HALL_RAIDER to 30, EnemyKind.SWARM to 25), quakeAmplitudeDp = 6.5f,
        ),
        Festival(
            "dongzhi", "冬至", 39, 0.82f, "寒潮侵袭，防御塔机括迟滞",
            mapOf(EnemyKind.TANK to 35, EnemyKind.HALL_RAIDER to 30, EnemyKind.TOWER_BREAKER to 20, EnemyKind.SWARM to 15),
            winter = true, quakeAmplitudeDp = 5.5f,
        ),
        Festival(
            "chuxi", "除夕", 45, 1.05f, "爆竹声中，年兽踏雪而来",
            mapOf(EnemyKind.SWARM to 60, EnemyKind.RESOURCE_RAIDER to 40),
            bossKind = EnemyKind.BOSS_NIAN, bossShare = 0.70f,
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

    /** 统御值上限，随大殿等级提升 */
    fun commandCap(hallLevel: Int): Int = 8 + 4 * (hallLevel - 1).coerceAtLeast(0)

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
        val dps = cfg.atk(bs.level, bs.stars) / cfg.atkInterval
        return unitPower(
            cfg.hp(bs.level, bs.stars) * GameConfig.defenseHpBonus(state),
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

    /** 大殿基准战力（v2.0）：400 + 380×(TH-1) + 95×(TH-1)²（Lv.1=400 / Lv.5=3440 / Lv.10=11515 / Lv.15=25640） */
    fun hallBaselinePower(hallLevel: Int): Float {
        val k = (hallLevel - 1).coerceAtLeast(0)
        return 400f + 380f * k + 95f * k * k
    }

    /** 有效基准：实际战力钳制在基准的 80%..125%（v2.0） */
    fun effectiveBasePower(state: PlayerState): Float {
        val baseline = hallBaselinePower(GameConfig.townHallLevel(state))
        return playerDefensePower(state).coerceIn(baseline * 0.80f, baseline * 1.25f)
    }

    /** 兽潮战力预算 = clamp(玩家战力, 0.80基准, 1.25基准) × 压力 × (1+0.25×(年份-1)) */
    fun waveBudget(state: PlayerState, festival: Festival, year: Int = state.calendarYear): Float =
        effectiveBasePower(state) * festival.pressure * yearCoefficient(year)

    /**
     * 守住奖励（v2.0 对齐木4:露2:玉1）：木=预算×1.60 / 露=预算×0.85 / 玉=预算×0.40；
     * 中元/除夕首次守住额外仙晶 50/100（[firstClear] 由结算层判定）。
     */
    fun waveReward(budget: Float, festival: Festival? = null, firstClear: Boolean = false): Resources {
        val crystal = if (!firstClear) 0 else when (festival?.id) {
            "zhongyuan" -> 50
            "chuxi" -> 100
            else -> 0
        }
        return Resources(
            jade = (budget * 0.40f).roundToInt(),
            wood = (budget * 1.60f).roundToInt(),
            dew = (budget * 0.85f).roundToInt(),
            crystal = crystal
        )
    }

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
            // Boss 数值按份额反推（v2.0 战力 = hp×(1+甲/100)/10 + atk×1.8），小预算时等比缩小不超标
            val atk = minOf(bossKind.baseAtk * scale, bossBudget * 0.35f / 1.8f)
            val hp = ((bossBudget - atk * 1.8f) * 10f / (1f + bossKind.armor / 100f)).coerceAtLeast(60f)
            specs.add(EnemySpec(bossKind, hp, atk, spawnDelay = 20f, boss = true))
            remaining -= unitPower(hp, atk, bossKind.armor)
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
            val power = unitPower(hp, atk, kind.armor)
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
        Resources(r.jade / 5, r.wood / 5, r.dew / 5, r.crystal / 5)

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

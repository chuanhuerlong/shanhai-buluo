package com.shanhai.tribe.core.config

import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.ResourceType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.SkillType

/**
 * 数值表集中配置：建筑 / 异兽 / 阵型 / 关卡 / 每日任务 / 成就。
 * 全部数值只在此文件中维护。
 */
object GameConfig {

    // ---------------- 全局 ----------------
    const val BASE_W = 1200f
    const val BASE_H = 450f
    const val GROUND_Y = 360f
    /** 加速花费：剩余时间每满 1 分钟收 1 灵玉，至少 1 灵玉 */
    const val ACCEL_JADE_PER_MINUTE = 1
    /** 基地建筑槽位（横排 12 格） */
    val SLOT_POS: List<Pair<Float, Float>> = (0 until 12).map { (70f + it * 96f) to GROUND_Y }

    /** 仓库容量（由大殿等级决定） */
    val STORAGE_CAP: IntArray = intArrayOf(2000, 4000, 7000, 11000, 16000, 22000, 30000, 40000, 55000, 75000)

    // ---------------- 战斗全局 ----------------
    const val BATTLE_TIME = 180f
    const val BATTLE_DEW_MAX = 200f
    const val BATTLE_DEW_REGEN = 10f
    const val BATTLE_W = 2000f
    const val BATTLE_H = 900f
    const val BATTLE_GROUND = 700f
    const val DEPLOY_X_MAX = 420f

    // ---------------- 建筑 ----------------
    data class BuildingConfig(
        val name: String,
        val desc: String,
        /** 美术素材 id（assets/art/buildings/building_<art>.png） */
        val art: String,
        val maxLevel: Int,
        /** 每级血量，下标 = 等级-1 */
        val hp: IntArray,
        /** 升级到下一级的消耗，下标 = 当前等级-1 */
        val cost: Array<Resources>,
        /** 升级耗时(秒)，下标 = 当前等级-1 */
        val timeSec: IntArray,
        /** 每小时产量（资源建筑），下标 = 等级-1 */
        val producePerHour: IntArray = IntArray(0),
        val produceType: ResourceType? = null,
        /** 单发伤害（防御塔），下标 = 等级-1 */
        val damage: IntArray = IntArray(0),
        /** 攻击间隔(秒)（防御塔） */
        val atkInterval: Float = 1f,
        /** 射程（防御塔） */
        val range: Float = 0f,
        /** 溅射半径（雷鼓台） */
        val splash: Float = 0f,
        /** 每级解锁的异兽（异兽巢），下标 = 等级-1 */
        val unlockBeasts: Array<List<BeastType>> = emptyArray()
    )

    private fun genInt(base: Int, mul: Double, n: Int) = IntArray(n) { (base * Math.pow(mul, it.toDouble())).toInt() }
    private fun genCost(jade: Int, wood: Int, dew: Int, mul: Double, n: Int) =
        Array(n) { i ->
            val k = Math.pow(mul, i.toDouble())
            Resources((jade * k).toInt(), (wood * k).toInt(), (dew * k).toInt())
        }
    private fun genHp(base: Int, step: Int, n: Int) = IntArray(n) { base + step * it }
    private fun genTime(base: Int, mul: Double, n: Int) = IntArray(n) { (base * Math.pow(mul, it.toDouble())).toInt() }

    val BUILDINGS: Map<BuildingType, BuildingConfig> = mapOf(
        BuildingType.TOWN_HALL to BuildingConfig(
            name = "部落大殿", desc = "部落核心，决定仓库容量与建筑上限", art = "dadian", maxLevel = 10,
            hp = genHp(800, 400, 10),
            cost = genCost(800, 600, 0, 1.6, 10), timeSec = genTime(30, 1.5, 10)
        ),
        BuildingType.JADE_MINE to BuildingConfig(
            name = "灵石矿", desc = "产出灵玉", art = "lingshikuang", maxLevel = 10,
            hp = genHp(600, 200, 10),
            cost = genCost(250, 350, 0, 1.55, 10), timeSec = genTime(20, 1.4, 10),
            producePerHour = IntArray(10) { 200 * (it + 1) }, produceType = ResourceType.JADE
        ),
        BuildingType.WOOD_LODGE to BuildingConfig(
            name = "神木林", desc = "产出灵木", art = "shenmulin", maxLevel = 10,
            hp = genHp(600, 200, 10),
            cost = genCost(350, 250, 0, 1.55, 10), timeSec = genTime(20, 1.4, 10),
            producePerHour = IntArray(10) { 160 * (it + 1) }, produceType = ResourceType.WOOD
        ),
        BuildingType.DEW_SPRING to BuildingConfig(
            name = "灵泉", desc = "产出灵露", art = "lingquan", maxLevel = 10,
            hp = genHp(600, 200, 10),
            cost = genCost(400, 400, 0, 1.55, 10), timeSec = genTime(20, 1.4, 10),
            producePerHour = IntArray(10) { 120 * (it + 1) }, produceType = ResourceType.DEW
        ),
        BuildingType.BEAST_NEST to BuildingConfig(
            name = "异兽巢", desc = "解锁异兽兵种，容纳训练队列", art = "yishouchao", maxLevel = 6,
            hp = genHp(800, 300, 6),
            cost = genCost(900, 700, 0, 1.7, 6), timeSec = genTime(60, 1.5, 6),
            unlockBeasts = arrayOf(
                listOf(BeastType.NINE_TAIL_FOX),
                listOf(BeastType.QIONGQI),
                listOf(BeastType.TAOTIE, BeastType.XUANWU),
                listOf(BeastType.YINGLONG, BeastType.ZHUQUE),
                listOf(BeastType.ZHULONG),
                listOf(BeastType.BAIZE)
            )
        ),
        BuildingType.ALTAR to BuildingConfig(
            name = "祭坛", desc = "解锁异兽进化星级", art = "jitan", maxLevel = 6,
            hp = genHp(700, 250, 6),
            cost = genCost(600, 800, 0, 1.7, 6), timeSec = genTime(60, 1.5, 6)
        ),
        BuildingType.QINGLUAN_TOWER to BuildingConfig(
            name = "青鸾塔", desc = "单体远程，射速快", art = "qingluanta", maxLevel = 8,
            hp = genHp(350, 250, 8),
            cost = genCost(400, 300, 0, 1.6, 8), timeSec = genTime(30, 1.4, 8),
            damage = genInt(10, 1.35, 8), atkInterval = 0.8f, range = 200f
        ),
        BuildingType.LEI_DRUM to BuildingConfig(
            name = "雷鼓台", desc = "雷电溅射伤害", art = "leigutai", maxLevel = 8,
            hp = genHp(400, 300, 8),
            cost = genCost(500, 400, 0, 1.6, 8), timeSec = genTime(45, 1.4, 8),
            damage = genInt(28, 1.35, 8), atkInterval = 2.0f, range = 180f, splash = 60f
        ),
        BuildingType.XUANWU_CANNON to BuildingConfig(
            name = "玄龟炮", desc = "远程重炮，伤害极高", art = "xuangui", maxLevel = 8,
            hp = genHp(700, 350, 8),
            cost = genCost(600, 500, 0, 1.6, 8), timeSec = genTime(60, 1.4, 8),
            damage = genInt(85, 1.35, 8), atkInterval = 3.5f, range = 260f
        )
    )

    fun buildingConfig(type: BuildingType) = BUILDINGS[type]!!

    fun townHallLevel(state: PlayerState): Int =
        state.buildings.firstOrNull { it.type == BuildingType.TOWN_HALL }?.level ?: 1

    fun storageCap(state: PlayerState): Resources {
        val cap = STORAGE_CAP[(townHallLevel(state) - 1).coerceIn(0, STORAGE_CAP.lastIndex)]
        return Resources(cap, cap, cap)
    }

    fun nestLevel(state: PlayerState): Int =
        state.buildings.firstOrNull { it.type == BuildingType.BEAST_NEST }?.level ?: 0

    fun altarLevel(state: PlayerState): Int =
        state.buildings.firstOrNull { it.type == BuildingType.ALTAR }?.level ?: 0

    fun trainingQueueCap(state: PlayerState): Int = nestLevel(state) + 1

    /** 防御塔总等级（提供全局异兽生命加成 0.5%/级） */
    fun defenseTotalLevel(state: PlayerState): Int =
        state.buildings.filter {
            it.type == BuildingType.QINGLUAN_TOWER ||
                it.type == BuildingType.LEI_DRUM ||
                it.type == BuildingType.XUANWU_CANNON
        }.sumOf { it.level }

    fun defenseHpBonus(state: PlayerState): Float = 1f + defenseTotalLevel(state) * 0.005f

    // ---------------- 异兽 ----------------
    data class BeastConfig(
        val name: String,
        val desc: String,
        /** 美术素材 id（assets/art/beasts/beast_<art>.png） */
        val art: String,
        val skillName: String,
        val skillDesc: String,
        val skill: SkillType,
        val skillParam: Float,
        val baseHp: Float,
        val baseAtk: Float,
        val atkInterval: Float,
        val moveSpeed: Float,
        val range: Float,
        val trainDew: Int,
        val trainSec: Int,
        val unlockNestLevel: Int,
        val flying: Boolean = false,
        val ranged: Boolean = false
    ) {
        val maxLevel = 10
        val maxStars = 5

        fun hp(level: Int, stars: Int) = baseHp * hpMul(level, stars)
        fun atk(level: Int, stars: Int) = baseAtk * hpMul(level, stars)
        private fun hpMul(level: Int, stars: Int): Float =
            (Math.pow(1.12, (level - 1).toDouble()) * Math.pow(1.20, (stars - 1).toDouble())).toFloat()
    }

    val BEASTS: Map<BeastType, BeastConfig> = mapOf(
        BeastType.NINE_TAIL_FOX to BeastConfig(
            "九尾狐", "灵巧的近战刺客", "jiuweihu", "魅影", "攻击吸血 30%", SkillType.LIFESTEAL, 0.30f,
            90f, 26f, 1.2f, 150f, 30f, 35, 20, 1
        ),
        BeastType.QIONGQI to BeastConfig(
            "穷奇", "凶戾的狂暴战士", "qiongqi", "凶戾", "生命低于 50% 时攻速移速 +50%", SkillType.BERSERK, 0.50f,
            160f, 34f, 0.9f, 110f, 30f, 60, 30, 2
        ),
        BeastType.TAOTIE to BeastConfig(
            "饕餮", "吞噬万物的重装坦克", "taotie", "吞噬", "击杀目标回复 30% 最大生命", SkillType.DEVOUR, 0.30f,
            420f, 20f, 0.7f, 90f, 30f, 80, 45, 3
        ),
        BeastType.XUANWU to BeastConfig(
            "玄武", "身负龟甲的超重装", "xuanwu", "龟甲", "每 12 秒获得吸收 120 伤害的护盾", SkillType.SHIELD, 120f,
            650f, 16f, 0.6f, 70f, 30f, 110, 60, 3
        ),
        BeastType.YINGLONG to BeastConfig(
            "应龙", "呼风唤雨的飞龙", "yinglong", "行云布雨", "每 10 秒治疗周围友军 50 点", SkillType.HEAL, 50f,
            200f, 30f, 0.8f, 130f, 30f, 95, 50, 4, flying = true
        ),
        BeastType.ZHUQUE to BeastConfig(
            "朱雀", "浴火而生的飞行射手", "zhuque", "浴火", "攻击附加灼烧：4 秒内每秒 8 点伤害", SkillType.BURN, 8f,
            140f, 38f, 0.7f, 110f, 160f, 120, 70, 4, flying = true, ranged = true
        ),
        BeastType.ZHULONG to BeastConfig(
            "烛龙", "睁眼为昼的远程法师", "zhulong", "昼夜", "攻击直线贯穿，同时命中 2 个目标", SkillType.PIERCE, 2f,
            110f, 55f, 0.5f, 85f, 220f, 130, 80, 5, ranged = true
        ),
        BeastType.BAIZE to BeastConfig(
            "白泽", "通晓万物的祥瑞之兽", "baize", "祥瑞", "光环：周围友军攻击 +20%", SkillType.AURA, 0.20f,
            150f, 12f, 0.9f, 100f, 140f, 100, 55, 6, ranged = true
        )
    )

    fun beastConfig(type: BeastType) = BEASTS[type]!!

    fun isBeastUnlocked(state: PlayerState, type: BeastType): Boolean =
        nestLevel(state) >= beastConfig(type).unlockNestLevel

    /** 异兽升级消耗（等级 L → L+1） */
    fun beastUpgradeCost(level: Int): Resources {
        val k = Math.pow(1.5, (level - 1).toDouble())
        return Resources(0, 0, (60 * k).toInt())
    }

    fun beastUpgradeTimeSec(level: Int): Int = (30 * Math.pow(1.4, (level - 1).toDouble())).toInt()

    /** 进化消耗（当前星级 → 星级+1），需祭坛等级 >= 目标星级 */
    fun evolutionCost(stars: Int): Resources {
        val k = Math.pow(2.0, (stars - 1).toDouble())
        return Resources((300 * k).toInt(), (200 * k).toInt(), (200 * k).toInt())
    }

    // ---------------- 阵型 ----------------
    data class FormationSlot(
        val role: com.shanhai.tribe.core.model.SlotRole,
        val name: String,
        val hpMul: Float = 1f,
        val atkMul: Float = 1f,
        val rangeAdd: Float = 0f,
        val atkSpeedMul: Float = 1f
    )

    val FORMATION_SLOTS: List<FormationSlot> = listOf(
        FormationSlot(com.shanhai.tribe.core.model.SlotRole.VANGUARD, "先锋", hpMul = 1.25f),
        FormationSlot(com.shanhai.tribe.core.model.SlotRole.VANGUARD, "先锋", hpMul = 1.25f),
        FormationSlot(com.shanhai.tribe.core.model.SlotRole.CORE, "中坚", atkMul = 1.15f),
        FormationSlot(com.shanhai.tribe.core.model.SlotRole.CORE, "中坚", atkMul = 1.15f),
        FormationSlot(com.shanhai.tribe.core.model.SlotRole.REAR, "后阵", rangeAdd = 20f, atkSpeedMul = 1.10f)
    )

    /** 默认阵型（新档与旧档缺失 formation 字段时填充） */
    fun defaultFormation(): MutableList<BeastType?> =
        mutableListOf(
            BeastType.NINE_TAIL_FOX, BeastType.QIONGQI, BeastType.TAOTIE,
            BeastType.XUANWU, BeastType.ZHULONG
        )

    /**
     * 槽位合法性：后阵（REAR）仅限远程兵种；其余槽位不限。
     * 同兵种全局最多占 1 格（见 GameStore.assignFormation 与 README 阵型规则）。
     */
    fun isLegalForSlot(type: BeastType, slotIndex: Int): Boolean =
        FORMATION_SLOTS.getOrNull(slotIndex)?.let {
            it.role != com.shanhai.tribe.core.model.SlotRole.REAR || beastConfig(type).ranged
        } ?: false

    // ---------------- 关卡 ----------------
    data class EnemySpawn(val type: BuildingType, val level: Int, val x: Float)

    data class LevelConfig(
        val id: Int,
        val name: String,
        val chapter: Int,
        val enemyHpMul: Float,
        val timeLimitSec: Int,
        val spawns: List<EnemySpawn>,
        val reward: Resources
    )

    val CHAPTER_NAMES = listOf("青丘之丘", "雷泽之地", "昆仑之墟", "不周之巅")

    /** 章节背景素材 id（assets/art/backgrounds/bg_<id>.jpg），基地使用第一章背景 */
    val CHAPTER_BGS = listOf("qingqiu", "leize", "kunlun", "buzhou")
    const val BASE_BG = "qingqiu"

    fun chapterBg(chapter: Int): String = CHAPTER_BGS[(chapter - 1).coerceIn(0, CHAPTER_BGS.lastIndex)]

    private val LEVEL_NAMES = listOf(
        "狐鸣谷", "青丘边缘", "迷障林", "灵狐祭坛", "九尾洞窟", "青丘之巅",
        "雷泽入口", "沼泽迷雾", "雷鼓岗", "荒泽营地", "雷兽巢穴", "雷泽之心",
        "昆仑山门", "玉石阶", "悬圃园", "瑶池畔", "天梯关", "昆仑之墟",
        "不周山脚", "风雪隘口", "断崖栈道", "天柱残迹", "混沌裂隙", "不周之巅"
    )

    private fun tower(type: BuildingType, lv: Int) = EnemySpawn(type, lv, 0f)

    val LEVELS: List<LevelConfig> = buildList {
        for (id in 1..24) {
            val ch = (id - 1) / 6
            val k = (id - 1) % 6
            val towers = when (ch) {
                0 -> if (k < 2) listOf(
                    tower(BuildingType.QINGLUAN_TOWER, 1),
                    tower(BuildingType.QINGLUAN_TOWER, 1)
                ) else listOf(
                    tower(BuildingType.QINGLUAN_TOWER, 1 + k / 2),
                    tower(BuildingType.QINGLUAN_TOWER, 1 + k / 2),
                    tower(BuildingType.LEI_DRUM, 1)
                )
                1 -> listOf(
                    tower(BuildingType.QINGLUAN_TOWER, 2 + k / 2),
                    tower(BuildingType.QINGLUAN_TOWER, 2 + k / 2),
                    tower(BuildingType.LEI_DRUM, 2 + k / 3),
                    tower(BuildingType.LEI_DRUM, 2 + k / 3),
                    tower(BuildingType.XUANWU_CANNON, 1 + k / 4)
                )
                2 -> listOf(
                    tower(BuildingType.QINGLUAN_TOWER, 3 + k / 2),
                    tower(BuildingType.QINGLUAN_TOWER, 3 + k / 2),
                    tower(BuildingType.LEI_DRUM, 3 + k / 3),
                    tower(BuildingType.LEI_DRUM, 3 + k / 3),
                    tower(BuildingType.XUANWU_CANNON, 2 + k / 3),
                    tower(BuildingType.XUANWU_CANNON, 2 + k / 3)
                )
                else -> listOf(
                    tower(BuildingType.QINGLUAN_TOWER, 4 + k / 2),
                    tower(BuildingType.QINGLUAN_TOWER, 4 + k / 2),
                    tower(BuildingType.LEI_DRUM, 4 + k / 3),
                    tower(BuildingType.LEI_DRUM, 4 + k / 3),
                    tower(BuildingType.XUANWU_CANNON, 3 + k / 2),
                    tower(BuildingType.XUANWU_CANNON, 3 + k / 2)
                )
            }
            val spawns = buildList {
                towers.forEachIndexed { i, t ->
                    add(t.copy(x = 620f + i * 170f))
                }
                add(EnemySpawn(BuildingType.TOWN_HALL, ch + 1, 1740f))
            }
            add(
                LevelConfig(
                    id = id,
                    name = LEVEL_NAMES[id - 1],
                    chapter = ch + 1,
                    enemyHpMul = 1f + 0.35f * (id - 1),
                    timeLimitSec = BATTLE_TIME.toInt(),
                    spawns = spawns,
                    reward = Resources(150 + 45 * id, 130 + 40 * id, 50 + 15 * id)
                )
            )
        }
    }

    fun levelConfig(id: Int) = LEVELS.first { it.id == id }

    // ---------------- 每日任务 ----------------
    data class DailyTaskDef(
        val id: String,
        val name: String,
        val target: Int,
        val reward: Resources
    )

    val DAILY_TASKS: List<DailyTaskDef> = listOf(
        DailyTaskDef("win_1", "旗开得胜：战斗胜利 1 次", 1, Resources(0, 0, 40)),
        DailyTaskDef("win_3", "连战连捷：战斗胜利 3 次", 3, Resources(200, 0, 0)),
        DailyTaskDef("upgrade_1", "大兴土木：升级建筑 1 次", 1, Resources(0, 150, 0)),
        DailyTaskDef("upgrade_2", "能工巧匠：升级建筑 2 次", 2, Resources(250, 0, 0)),
        DailyTaskDef("train_1", "练兵秣马：训练异兽 1 只", 1, Resources(0, 0, 60)),
        DailyTaskDef("train_2", "兵强马壮：训练异兽 2 只", 2, Resources(200, 100, 0)),
        DailyTaskDef("collect_jade", "日进斗金：收集灵玉 800", 800, Resources(0, 0, 80)),
        DailyTaskDef("collect_wood", "积木成林：收集灵木 600", 600, Resources(0, 0, 60)),
        DailyTaskDef("collect_dew", "露水之缘：收集灵露 400", 400, Resources(150, 0, 0)),
        DailyTaskDef("destroy_6", "摧城拔寨：摧毁敌方建筑 6 座", 6, Resources(120, 120, 0))
    )

    fun todayTaskIds(epochDay: Long): List<String> {
        val start = (epochDay % DAILY_TASKS.size).toInt()
        return (0 until 4).map { DAILY_TASKS[(start + it) % DAILY_TASKS.size].id }
    }

    fun dailyTask(id: String) = DAILY_TASKS.first { it.id == id }

    // ---------------- 成就 ----------------
    data class AchievementDef(
        val id: String,
        val name: String,
        val desc: String,
        val reward: Resources,
        val predicate: (PlayerState) -> Boolean
    )

    private fun maxBeastLevel(s: PlayerState) = s.beasts.maxOfOrNull { it.level } ?: 1
    private fun maxBeastStars(s: PlayerState) = s.beasts.maxOfOrNull { it.stars } ?: 1
    private fun cleared(s: PlayerState) = s.levelStars.count { it.value > 0 }

    val ACHIEVEMENTS: List<AchievementDef> = listOf(
        AchievementDef("first_win", "首战告捷", "赢得第一场战斗", Resources(100, 0, 0)) { it.winsTotal >= 1 },
        AchievementDef("win_10", "百战勇士", "累计胜利 10 场", Resources(500, 0, 0)) { it.winsTotal >= 10 },
        AchievementDef("win_50", "百战不殆", "累计胜利 50 场", Resources(2000, 0, 500)) { it.winsTotal >= 50 },
        AchievementDef("three_star", "三星大师", "任意关卡获得三星", Resources(0, 0, 150)) { it.levelStars.values.any { s -> s >= 3 } },
        AchievementDef("all_three_star", "三星满贯", "全部关卡三星通关", Resources(5000, 0, 0)) { it.levelStars.size == 24 && it.levelStars.values.all { s -> s >= 3 } },
        AchievementDef("clear_10", "破关先锋", "通关 10 个关卡", Resources(600, 0, 0)) { cleared(it) >= 10 },
        AchievementDef("clear_24", "一统山海", "通关全部 24 个关卡", Resources(3000, 0, 0)) { cleared(it) >= 24 },
        AchievementDef("jade_10k", "家财万贯", "累计获得灵玉 10000", Resources(0, 800, 0)) { it.earnedTotal.jade >= 10000 },
        AchievementDef("wood_5k", "木秀于林", "累计获得灵木 5000", Resources(800, 0, 0)) { it.earnedTotal.wood >= 5000 },
        AchievementDef("dew_3k", "灵泉涌流", "累计获得灵露 3000", Resources(800, 0, 0)) { it.earnedTotal.dew >= 3000 },
        AchievementDef("max_beast", "百兽之王", "任意异兽达到 10 级", Resources(0, 0, 400)) { maxBeastLevel(it) >= 10 },
        AchievementDef("first_evolve", "进化之路", "完成首次进化", Resources(400, 0, 0)) { it.evolutionsTotal >= 1 },
        AchievementDef("five_star", "五星瑞兽", "任意异兽达到 5 星", Resources(1500, 0, 0)) { maxBeastStars(it) >= 5 },
        AchievementDef("defense_20", "铜墙铁壁", "防御建筑总等级达到 20", Resources(0, 600, 0)) { defenseTotalLevel(it) >= 20 },
        AchievementDef("upgrade_30", "建设达人", "累计升级建筑 30 次", Resources(1000, 0, 0)) { it.upgradesTotal >= 30 },
        AchievementDef("tasks_20", "勤劳致富", "累计完成每日任务 20 个", Resources(800, 0, 0)) { it.tasksDoneTotal >= 20 }
    )

    fun achievement(id: String) = ACHIEVEMENTS.first { it.id == id }
}

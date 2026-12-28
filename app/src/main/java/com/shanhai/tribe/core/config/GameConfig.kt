package com.shanhai.tribe.core.config

import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.ResourceType
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.SkillType

/**
 * 数值表集中配置：建筑 / 异兽 / 关卡 / 每日任务 / 成就。
 * 全部数值只在此文件中维护。
 */
object GameConfig {

    // ---------------- 全局 / 基地网格 ----------------
    /** 基地设计世界尺寸（60×60 等距菱形岛 + 外围远景边距） */
    const val BASE_W = 3600f
    const val BASE_H = 2025f
    /** 基地网格边长（格） */
    const val GRID_N = 60
    /** 菱形格世界尺寸：宽:高 = 2:1 */
    const val TILE_W = 48f
    const val TILE_H = 24f
    /** 网格原点：格(0,0) 中心的世界坐标 */
    const val GRID_OX = 1800f
    const val GRID_OY = 300f
    const val SQRT2 = 1.4142135f
    /**
     * 相机缩放范围（基地/进攻/防守共用），按用户 2026-12-27 两张真机截图
     * 尺寸锁定：缩小端空地菱形宽约占屏宽 53.6%、高约占屏高 60.4%，
     * 反推 zoom≈0.84；放大端大殿含平台宽约占屏宽 69.6%，反推 zoom≈15。
     */
    const val CAM_ZOOM_MIN = 0.84f
    const val CAM_ZOOM_MAX = 15f
    /** 长按进入移动模式：按住时长(ms) */
    const val LONG_PRESS_MS = 350L
    /** 长按位移阈值（dp，超出视为平移手势，长按取消） */
    const val LONG_PRESS_SLOP_DP = 12f
    /** 移动模式建筑放大倍率（配合投影加深的离地效果） */
    const val MOVE_LIFT_SCALE = 1.05f
    /** 非法落位回弹动画时长(ms) */
    const val MOVE_REVERT_MS = 180L
    /** 放置模式确认/取消按钮半径（世界单位） */
    const val PLACE_BTN_R = 26f
    /**
     * 地面砖贴图 384×384，顶面为 384×216（16:9）菱形；
     * 按 2:1 网格校正绘制高度，并补偿顶面中心相对贴图中心的偏移（顶面中心在 y=230/384）。
     */
    const val TILE_ART_H = TILE_H / (216f / 384f)
    const val TILE_ART_DY = -(230f / 384f - 0.5f) * TILE_ART_H
    /** 加速花费：仙晶（v2.0 与灵玉解耦），剩余每满 1 分钟收 1 仙晶，至少 1 */
    const val ACCEL_CRYSTAL_PER_MINUTE = 1
    /** 分支切换（v2.0）：耗灵木 10000 + 12 小时冷却，首次选择免费 */
    const val BRANCH_SWITCH_WOOD = 10_000
    const val BRANCH_SWITCH_COOLDOWN_MS = 12L * 3600 * 1000

    // ---------------- 基地网格换算 / 摆放 ----------------

    /** 格中心 → 世界坐标 */
    fun gridToWorld(gx: Int, gy: Int): Pair<Float, Float> =
        (GRID_OX + (gx - gy) * TILE_W / 2f) to (GRID_OY + (gx + gy) * TILE_H / 2f)

    fun gridToWorld(gx: Float, gy: Float): Pair<Float, Float> =
        (GRID_OX + (gx - gy) * TILE_W / 2f) to (GRID_OY + (gx + gy) * TILE_H / 2f)

    /** 世界坐标 → 网格浮点坐标（未取整，命中测试用） */
    fun worldToGridF(wx: Float, wy: Float): Pair<Float, Float> {
        val a = (wx - GRID_OX) / (TILE_W / 2f)   // gx - gy
        val b = (wy - GRID_OY) / (TILE_H / 2f)   // gx + gy
        return ((a + b) / 2f) to ((b - a) / 2f)
    }

    /** 建筑占格（宽×高，格） */
    fun footprint(type: BuildingType): Pair<Int, Int> = when (type) {
        BuildingType.TOWN_HALL -> 4 to 4
        BuildingType.BEAST_NEST -> 4 to 3
        BuildingType.BEAST_CAMP -> 4 to 4
        BuildingType.QINGLUAN_TOWER, BuildingType.HANYU_TOWER, BuildingType.YONG_CAMP,
        BuildingType.CHIZHANG_DING, BuildingType.LINGYUN_DISK -> 2 to 2
        BuildingType.WALL -> 1 to 1
        else -> 3 to 3
    }

    /** 实例占格：优先存档冗余值，缺失回退配置表 */
    fun footprintOf(b: BuildingState): Pair<Int, Int> =
        if (b.footprintW > 0 && b.footprintH > 0) b.footprintW to b.footprintH else footprint(b.type)

    /** 占地矩形中心的世界坐标 */
    fun buildingCenter(b: BuildingState): Pair<Float, Float> {
        val (fw, fh) = footprintOf(b)
        return gridToWorld(b.gridX + (fw - 1) / 2f, b.gridY + (fh - 1) / 2f)
    }

    /** 占地平台半宽/半高（世界单位） */
    fun buildingSlabHalf(b: BuildingState): Pair<Float, Float> {
        val (fw, fh) = footprintOf(b)
        return TILE_W * (fw + fh) / 4f to TILE_H * (fw + fh) / 4f
    }

    fun rectsOverlap(ax: Int, ay: Int, aw: Int, ah: Int, bx: Int, by: Int, bw: Int, bh: Int): Boolean =
        ax < bx + bw && bx < ax + aw && ay < by + bh && by < ay + ah

    /** 旧版横排槽位 → 网格坐标（存档迁移用）；越界/重叠由修复扫描兜底 */
    fun slotToGrid(slot: Int): Pair<Int, Int> =
        if (slot < 0) -1 to -1 else (4 + (slot % 12) * 3) to (25 + (slot % 2) * 4)

    /** 按序扫描找第一个可放空位（迁移修复用） */
    fun findFreeSpot(state: PlayerState, type: BuildingType, excludeUid: Int): Pair<Int, Int> {
        val (fw, fh) = footprint(type)
        for (gy in 0..GRID_N - fh) for (gx in 0..GRID_N - fw) {
            val free = state.buildings.none {
                it.uid != excludeUid && it.placed() &&
                    rectsOverlap(gx, gy, fw, fh, it.gridX, it.gridY, footprintOf(it).first, footprintOf(it).second)
            } && state.obstacles.none {
                rectsOverlap(gx, gy, fw, fh, it.gridX, it.gridY, it.type.footprint, it.type.footprint)
            }
            if (free) return gx to gy
        }
        return 0 to 0
    }

    // ---------------- 战斗全局 ----------------
    const val BATTLE_TIME = 180f
    // v2.0：删除战斗灵露（上限200/回复10每秒），统一战前兽营练兵制，部署只受兽营库存限制
    const val BATTLE_W = 2000f
    const val BATTLE_H = 1080f
    const val BATTLE_GRID_N = 18
    const val BATTLE_TILE_W = 64f
    const val BATTLE_TILE_H = 32f
    const val BATTLE_ORIGIN_X = BATTLE_W / 2f
    const val BATTLE_ORIGIN_Y = BATTLE_H / 2f + 10f
    /** 资源建筑被摧毁时返还的储量：每小时产量 × 8 小时（v2.0 战役校准） */
    const val BATTLE_RESOURCE_HOURS = 8f
    /** 大殿被摧毁时，对资源建筑战利品的额外加成 */
    const val BATTLE_HALL_LOOT_BONUS = 0.4f

    fun battleGridToWorld(gx: Int, gy: Int): Pair<Float, Float> =
        battleGridToWorld(gx.toFloat(), gy.toFloat())

    /** 战斗格中心 → 以战场中心为原点的世界坐标 */
    fun battleGridToWorld(gx: Float, gy: Float): Pair<Float, Float> =
        ((gx - gy) * BATTLE_TILE_W / 2f) to
            ((gx + gy - (BATTLE_GRID_N - 1)) * BATTLE_TILE_H / 2f)

    fun battleWorldToGridF(wx: Float, wy: Float): Pair<Float, Float> {
        val a = wx / (BATTLE_TILE_W / 2f)
        val b = wy / (BATTLE_TILE_H / 2f) + (BATTLE_GRID_N - 1)
        return ((a + b) / 2f) to ((b - a) / 2f)
    }

    enum class TargetPref { DEFENSE, RESOURCE, NEAREST, FOLLOW_ALLY }
    enum class AirGround { AIR, GROUND, BOTH }

    // ---------------- 建筑 ----------------
    /**
     * 建筑数值（总案定稿版，全建筑 Lv.1~15）：
     * - cost[i] = 达到 Lv.(i+1) 的造价（cost[0]=建造费，升到 Lv.(L+1) 用 cost[L]）；
     * - timeSec[i] = 达到 Lv.(i+1) 的耗时（timeSec[0]=建造耗时，升级耗时用 timeSec[L]）；
     * - hp[i]/damage[i]/producePerHour[i] = Lv.(i+1) 面板。
     * 大殿/异兽巢/升灵台/兽营/产出/存储建筑 hp 总案未给：自拟 Lv.1 基础值
     * （大殿 1000/巢 800/升灵台 700/兽营 900/产出 400/存储 350）按塔阶倍率曲线缩放。
     * 功能建筑造价锚定同级单座存储容量：普通级 25%、5/10/15 大阶 50% + 灵玉
     * （灵玉取资源建筑大阶额 100/650/2200；巢/兽营/大殿耗灵木、升灵台耗灵露）；
     * 耗时参照资源建筑表。存储建筑造价约为同级资源建筑 1.25×（总案 2.2 注）。
     */
    data class BuildingConfig(
        val name: String,
        val desc: String,
        /** 美术素材 id（assets/art/buildings/building_<art>.png） */
        val art: String,
        val maxLevel: Int,
        /** 每级血量，下标 = 等级-1 */
        val hp: IntArray,
        /** 达到该等级的消耗，下标 = 等级-1（cost[0]=建造，升 L→L+1 用 cost[L]） */
        val cost: Array<Resources>,
        /** 达到该等级的耗时(秒)，下标 = 等级-1（timeSec[0]=建造，升 L→L+1 用 timeSec[L]） */
        val timeSec: IntArray,
        /** 每小时产量（产出建筑），下标 = 等级-1 */
        val producePerHour: IntArray = IntArray(0),
        /** 产出/存储的资源类型（存储建筑 producePerHour 为空、仅用此字段归类容量） */
        val produceType: ResourceType? = null,
        /** 单发伤害（防御塔），下标 = 等级-1；机关俑营为木石甲士攻击，灵韵星盘为 0 */
        val damage: IntArray = IntArray(0),
        /** 攻击间隔(秒)（防御塔）= 1 / 总案攻速(/s) */
        val atkInterval: Float = 1f,
        /** 射程（防御塔，格数；1 格 = 40px） */
        val rangeCells: Float = 0f,
        /** 溅射半径（格数） */
        val splashCells: Float = 0f,
        /** 防御塔可攻击目标：空军 / 地面 / 无差别 */
        val airGround: AirGround = AirGround.BOTH,
        /** 每级解锁的异兽（异兽巢），下标 = 等级-1 */
        val unlockBeasts: Array<List<BeastType>> = emptyArray(),
        /** 能否对空（总案 5.1：玄龟炮/机关俑营/赤瘴鼎仅对地；灵韵星盘为辅助塔取 true） */
        val canHitAir: Boolean = true,
        /** 存储建筑单座容量，下标 = 等级-1（非存储建筑为空） */
        val storageCapEach: IntArray = IntArray(0),
        /** 产出建筑暂存上限，下标 = 等级-1（非产出建筑为空） */
        val bufferCap: IntArray = IntArray(0),
        /** 召唤物生命（机关俑营木石甲士），下标 = 等级-1 */
        val summonHp: IntArray = IntArray(0)
    )

    val BUILDINGS: Map<BuildingType, BuildingConfig> = mapOf(
        BuildingType.TOWN_HALL to BuildingConfig(
            name = "部落大殿", desc = "部落核心，决定防守统御与防御塔上限", art = "dadian", maxLevel = 15,
            hp = intArrayOf(1000, 1130, 1280, 1450, 1700, 1920, 2170, 2440, 2740, 3200, 3600, 4040, 4520, 5060, 5750),
            cost = arrayOf(
                Resources(0, 380, 0),
                Resources(0, 560, 0),
                Resources(0, 820, 0),
                Resources(0, 1220, 0),
                Resources(450, 1800, 0),
                Resources(0, 2660, 0),
                Resources(0, 3940, 0),
                Resources(0, 5830, 0),
                Resources(0, 8630, 0),
                Resources(3200, 12780, 0),
                Resources(0, 18910, 0),
                Resources(0, 27980, 0),
                Resources(0, 41420, 0),
                Resources(0, 61300, 0),
                Resources(22680, 90720, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000)
        ),
        BuildingType.JADE_MINE to BuildingConfig(
            name = "灵石矿", desc = "产出灵玉；升级中照常产出，Lv.11~15 每级 +2% 掠夺保护", art = "lingshikuang", maxLevel = 15,
            hp = intArrayOf(400, 452, 512, 580, 680, 768, 868, 976, 1096, 1280, 1440, 1616, 1808, 2024, 2300),
            cost = arrayOf(
                Resources(0, 60, 0),
                Resources(0, 90, 0),
                Resources(0, 130, 0),
                Resources(0, 190, 0),
                Resources(70, 290, 0),
                Resources(0, 430, 0),
                Resources(0, 630, 0),
                Resources(0, 930, 0),
                Resources(0, 1380, 0),
                Resources(510, 2040, 0),
                Resources(0, 3030, 0),
                Resources(0, 4480, 0),
                Resources(0, 6630, 0),
                Resources(0, 9810, 0),
                Resources(3630, 14510, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000),
            producePerHour = intArrayOf(10, 15, 21, 31, 45, 56, 71, 89, 112, 140, 165, 195, 230, 271, 320), produceType = ResourceType.JADE,
            bufferCap = intArrayOf(100, 150, 210, 310, 450, 560, 710, 890, 1120, 1400, 1650, 1950, 2300, 2710, 3200)
        ),
        BuildingType.WOOD_LODGE to BuildingConfig(
            name = "神木林", desc = "产出灵木；升级中照常产出，Lv.11~15 每级 +2% 掠夺保护", art = "shenmulin", maxLevel = 15,
            hp = intArrayOf(400, 452, 512, 580, 680, 768, 868, 976, 1096, 1280, 1440, 1616, 1808, 2024, 2300),
            cost = arrayOf(
                Resources(0, 60, 0),
                Resources(0, 90, 0),
                Resources(0, 130, 0),
                Resources(0, 190, 0),
                Resources(70, 290, 0),
                Resources(0, 430, 0),
                Resources(0, 630, 0),
                Resources(0, 930, 0),
                Resources(0, 1380, 0),
                Resources(510, 2040, 0),
                Resources(0, 3030, 0),
                Resources(0, 4480, 0),
                Resources(0, 6630, 0),
                Resources(0, 9810, 0),
                Resources(3630, 14510, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000),
            producePerHour = intArrayOf(40, 58, 85, 124, 180, 225, 281, 352, 440, 550, 643, 751, 878, 1027, 1200), produceType = ResourceType.WOOD,
            bufferCap = intArrayOf(400, 580, 850, 1240, 1800, 2250, 2810, 3520, 4400, 5500, 6430, 7510, 8780, 10270, 12000)
        ),
        BuildingType.DEW_SPRING to BuildingConfig(
            name = "灵泉", desc = "产出灵露；升级中照常产出，Lv.11~15 每级 +2% 掠夺保护", art = "lingquan", maxLevel = 15,
            hp = intArrayOf(400, 452, 512, 580, 680, 768, 868, 976, 1096, 1280, 1440, 1616, 1808, 2024, 2300),
            cost = arrayOf(
                Resources(0, 60, 0),
                Resources(0, 90, 0),
                Resources(0, 130, 0),
                Resources(0, 190, 0),
                Resources(70, 290, 0),
                Resources(0, 430, 0),
                Resources(0, 630, 0),
                Resources(0, 930, 0),
                Resources(0, 1380, 0),
                Resources(510, 2040, 0),
                Resources(0, 3030, 0),
                Resources(0, 4480, 0),
                Resources(0, 6630, 0),
                Resources(0, 9810, 0),
                Resources(3630, 14510, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000),
            producePerHour = intArrayOf(40, 58, 85, 124, 180, 225, 281, 352, 440, 550, 643, 751, 878, 1027, 1200), produceType = ResourceType.DEW,
            bufferCap = intArrayOf(400, 580, 850, 1240, 1800, 2250, 2810, 3520, 4400, 5500, 6430, 7510, 8780, 10270, 12000)
        ),
        BuildingType.DEW_STORAGE to BuildingConfig(
            name = "寒玉池", desc = "存储灵露（共 2 座）", art = "hanyuchi", maxLevel = 15,
            hp = intArrayOf(350, 395, 448, 508, 595, 672, 760, 854, 959, 1120, 1260, 1414, 1582, 1771, 2012),
            cost = arrayOf(
                Resources(0, 80, 0),
                Resources(0, 120, 0),
                Resources(0, 180, 0),
                Resources(0, 260, 0),
                Resources(100, 380, 0),
                Resources(0, 570, 0),
                Resources(0, 840, 0),
                Resources(0, 1240, 0),
                Resources(0, 1840, 0),
                Resources(680, 2730, 0),
                Resources(0, 4030, 0),
                Resources(0, 5970, 0),
                Resources(0, 8840, 0),
                Resources(0, 13080, 0),
                Resources(4840, 19350, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000),
            produceType = ResourceType.DEW,
            storageCapEach = intArrayOf(1500, 2800, 4500, 7500, 12000, 17500, 24000, 32000, 46000, 65000, 85000, 110000, 138000, 168000, 200000)
        ),
        BuildingType.WOOD_STORAGE to BuildingConfig(
            name = "储木坊", desc = "存储灵木（共 2 座）", art = "chumufang", maxLevel = 15,
            hp = intArrayOf(350, 395, 448, 508, 595, 672, 760, 854, 959, 1120, 1260, 1414, 1582, 1771, 2012),
            cost = arrayOf(
                Resources(0, 80, 0),
                Resources(0, 120, 0),
                Resources(0, 180, 0),
                Resources(0, 260, 0),
                Resources(100, 380, 0),
                Resources(0, 570, 0),
                Resources(0, 840, 0),
                Resources(0, 1240, 0),
                Resources(0, 1840, 0),
                Resources(680, 2730, 0),
                Resources(0, 4030, 0),
                Resources(0, 5970, 0),
                Resources(0, 8840, 0),
                Resources(0, 13080, 0),
                Resources(4840, 19350, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000),
            produceType = ResourceType.WOOD,
            storageCapEach = intArrayOf(1500, 2800, 4500, 7500, 12000, 17500, 24000, 32000, 46000, 65000, 85000, 110000, 138000, 168000, 200000)
        ),
        BuildingType.JADE_STORAGE to BuildingConfig(
            name = "藏玉阁", desc = "存储灵玉（共 2 座）", art = "cangyuge", maxLevel = 15,
            hp = intArrayOf(350, 395, 448, 508, 595, 672, 760, 854, 959, 1120, 1260, 1414, 1582, 1771, 2012),
            cost = arrayOf(
                Resources(0, 80, 0),
                Resources(0, 120, 0),
                Resources(0, 180, 0),
                Resources(0, 260, 0),
                Resources(100, 380, 0),
                Resources(0, 570, 0),
                Resources(0, 840, 0),
                Resources(0, 1240, 0),
                Resources(0, 1840, 0),
                Resources(680, 2730, 0),
                Resources(0, 4030, 0),
                Resources(0, 5970, 0),
                Resources(0, 8840, 0),
                Resources(0, 13080, 0),
                Resources(4840, 19350, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000),
            produceType = ResourceType.JADE,
            storageCapEach = intArrayOf(400, 750, 1200, 2000, 3000, 4500, 6200, 8500, 12500, 18000, 24000, 32000, 40000, 49000, 60000)
        ),
        BuildingType.BEAST_NEST to BuildingConfig(
            name = "异兽巢", desc = "解锁异兽兵种，容纳训练队列并加速训练", art = "yishouchao", maxLevel = 15,
            hp = intArrayOf(800, 904, 1024, 1160, 1360, 1536, 1736, 1952, 2192, 2560, 2880, 3232, 3616, 4048, 4600),
            cost = arrayOf(
                Resources(0, 380, 0),
                Resources(0, 560, 0),
                Resources(0, 820, 0),
                Resources(0, 1220, 0),
                Resources(450, 1800, 0),
                Resources(0, 2660, 0),
                Resources(0, 3940, 0),
                Resources(0, 5830, 0),
                Resources(0, 8630, 0),
                Resources(3200, 12780, 0),
                Resources(0, 18910, 0),
                Resources(0, 27980, 0),
                Resources(0, 41420, 0),
                Resources(0, 61300, 0),
                Resources(22680, 90720, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000),
            unlockBeasts = arrayOf(
                listOf(BeastType.NINE_TAIL_FOX),
                listOf(BeastType.QIONGQI),
                listOf(BeastType.TAOTIE),
                listOf(BeastType.BAIZE),
                listOf(BeastType.XUANWU),
                emptyList(),
                listOf(BeastType.YINGLONG),
                listOf(BeastType.ZHUQUE),
                emptyList(),
                listOf(BeastType.HUODAO),
                listOf(BeastType.ZHULONG),
                emptyList(),
                emptyList(),
                emptyList(),
                listOf(BeastType.QILIN)
            )
        ),
        BuildingType.ALTAR to BuildingConfig(
            name = "升灵台", desc = "升级异兽等级与进化星级，研究加速与科技", art = "shenglingtai", maxLevel = 15,
            hp = intArrayOf(700, 791, 896, 1015, 1190, 1344, 1519, 1708, 1918, 2240, 2520, 2828, 3164, 3542, 4025),
            cost = arrayOf(
                Resources(0, 0, 380),
                Resources(0, 0, 560),
                Resources(0, 0, 820),
                Resources(0, 0, 1220),
                Resources(450, 0, 1800),
                Resources(0, 0, 2660),
                Resources(0, 0, 3940),
                Resources(0, 0, 5830),
                Resources(0, 0, 8630),
                Resources(3200, 0, 12780),
                Resources(0, 0, 18910),
                Resources(0, 0, 27980),
                Resources(0, 0, 41420),
                Resources(0, 0, 61300),
                Resources(22680, 0, 90720)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000)
        ),
        BuildingType.BEAST_CAMP to BuildingConfig(
            name = "兽营", desc = "存放练好的异兽（人口容量=等级×10）；进攻调用、防守出场", art = "shouying", maxLevel = 15,
            hp = intArrayOf(900, 1017, 1152, 1305, 1530, 1728, 1953, 2196, 2466, 2880, 3240, 3636, 4068, 4554, 5175),
            cost = arrayOf(
                Resources(0, 380, 0),
                Resources(0, 560, 0),
                Resources(0, 820, 0),
                Resources(0, 1220, 0),
                Resources(450, 1800, 0),
                Resources(0, 2660, 0),
                Resources(0, 3940, 0),
                Resources(0, 5830, 0),
                Resources(0, 8630, 0),
                Resources(3200, 12780, 0),
                Resources(0, 18910, 0),
                Resources(0, 27980, 0),
                Resources(0, 41420, 0),
                Resources(0, 61300, 0),
                Resources(22680, 90720, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000)
        ),
        BuildingType.QINGLUAN_TOWER to BuildingConfig(
            name = "青鸾塔", desc = "单体高频速射，对空地", art = "qingluanta", maxLevel = 15,
            hp = intArrayOf(220, 249, 282, 319, 374, 422, 477, 537, 603, 704, 792, 889, 994, 1113, 1265),
            cost = arrayOf(
                Resources(0, 150, 0),
                Resources(0, 220, 0),
                Resources(0, 330, 0),
                Resources(0, 490, 0),
                Resources(180, 720, 0),
                Resources(0, 1070, 0),
                Resources(0, 1580, 0),
                Resources(0, 2330, 0),
                Resources(0, 3450, 0),
                Resources(1280, 5110, 0),
                Resources(0, 7560, 0),
                Resources(0, 11190, 0),
                Resources(0, 16570, 0),
                Resources(0, 24520, 0),
                Resources(9070, 36290, 0)
            ), timeSec = intArrayOf(60, 240, 720, 1800, 3600, 7200, 12600, 19800, 28800, 43200, 57600, 75600, 93600, 115200, 144000),
            damage = intArrayOf(36, 41, 47, 53, 60, 68, 77, 87, 99, 112, 127, 144, 164, 186, 211), atkInterval = 0.5556f, rangeCells = 6f,
            splashCells = 0f, airGround = AirGround.BOTH, canHitAir = true
        ),
        BuildingType.LEI_DRUM to BuildingConfig(
            name = "雷鼓台", desc = "链电群体溅射，对空地", art = "leigutai", maxLevel = 15,
            hp = intArrayOf(260, 294, 333, 377, 442, 499, 564, 634, 712, 832, 936, 1050, 1175, 1316, 1495),
            cost = arrayOf(
                Resources(0, 150, 0),
                Resources(0, 220, 0),
                Resources(0, 330, 0),
                Resources(0, 490, 0),
                Resources(180, 720, 0),
                Resources(0, 1070, 0),
                Resources(0, 1580, 0),
                Resources(0, 2330, 0),
                Resources(0, 3450, 0),
                Resources(1280, 5110, 0),
                Resources(0, 7560, 0),
                Resources(0, 11190, 0),
                Resources(0, 16570, 0),
                Resources(0, 24520, 0),
                Resources(9070, 36290, 0)
            ), timeSec = intArrayOf(60, 240, 720, 1800, 3600, 7200, 12600, 19800, 28800, 43200, 57600, 75600, 93600, 115200, 144000),
            damage = intArrayOf(64, 73, 83, 94, 107, 121, 138, 156, 177, 201, 228, 259, 293, 333, 378), atkInterval = 1.1111f, rangeCells = 5.5f,
            splashCells = 2.2f, airGround = AirGround.BOTH, canHitAir = true
        ),
        BuildingType.XUANWU_CANNON to BuildingConfig(
            name = "玄龟炮", desc = "远程破甲重炮，仅对地；核心 1 格 135% 伤害，对基础护甲≥30 额外 +40%", art = "xuangui", maxLevel = 15,
            hp = intArrayOf(320, 362, 410, 464, 544, 614, 694, 781, 877, 1024, 1152, 1293, 1446, 1619, 1840),
            cost = arrayOf(
                Resources(0, 150, 0),
                Resources(0, 220, 0),
                Resources(0, 330, 0),
                Resources(0, 490, 0),
                Resources(180, 720, 0),
                Resources(0, 1070, 0),
                Resources(0, 1580, 0),
                Resources(0, 2330, 0),
                Resources(0, 3450, 0),
                Resources(1280, 5110, 0),
                Resources(0, 7560, 0),
                Resources(0, 11190, 0),
                Resources(0, 16570, 0),
                Resources(0, 24520, 0),
                Resources(9070, 36290, 0)
            ), timeSec = intArrayOf(60, 240, 720, 1800, 3600, 7200, 12600, 19800, 28800, 43200, 57600, 75600, 93600, 115200, 144000),
            damage = intArrayOf(149, 169, 191, 214, 243, 277, 311, 354, 400, 454, 514, 580, 657, 746, 843), atkInterval = 2.8571f, rangeCells = 6.5f,
            splashCells = 2f, airGround = AirGround.GROUND, canHitAir = false
        ),
        BuildingType.HANYU_TOWER to BuildingConfig(
            name = "寒玉莲台", desc = "控场减速光环，对空地", art = "hanyuliantai", maxLevel = 15,
            hp = intArrayOf(250, 282, 320, 362, 425, 480, 542, 610, 685, 800, 900, 1010, 1130, 1265, 1438),
            cost = arrayOf(
                Resources(0, 0, 150),
                Resources(0, 0, 220),
                Resources(0, 0, 330),
                Resources(0, 0, 490),
                Resources(180, 0, 720),
                Resources(0, 0, 1070),
                Resources(0, 0, 1580),
                Resources(0, 0, 2330),
                Resources(0, 0, 3450),
                Resources(1280, 0, 5110),
                Resources(0, 0, 7560),
                Resources(0, 0, 11190),
                Resources(0, 0, 16570),
                Resources(0, 0, 24520),
                Resources(9070, 0, 36290)
            ), timeSec = intArrayOf(60, 240, 720, 1800, 3600, 7200, 12600, 19800, 28800, 43200, 57600, 75600, 93600, 115200, 144000),
            damage = intArrayOf(30, 34, 38, 44, 50, 56, 64, 72, 80, 92, 104, 118, 132, 150, 170), atkInterval = 2f, rangeCells = 4.5f,
            splashCells = 2.8f, airGround = AirGround.BOTH, canHitAir = true
        ),
        BuildingType.YONG_CAMP to BuildingConfig(
            name = "机关俑营", desc = "召唤木石甲士阻挡抗伤，仅对地", art = "jiguanyongying", maxLevel = 15,
            hp = intArrayOf(400, 452, 512, 580, 680, 768, 868, 976, 1096, 1280, 1440, 1616, 1808, 2024, 2300),
            cost = arrayOf(
                Resources(0, 150, 0),
                Resources(0, 220, 0),
                Resources(0, 330, 0),
                Resources(0, 490, 0),
                Resources(180, 720, 0),
                Resources(0, 1070, 0),
                Resources(0, 1580, 0),
                Resources(0, 2330, 0),
                Resources(0, 3450, 0),
                Resources(1280, 5110, 0),
                Resources(0, 7560, 0),
                Resources(0, 11190, 0),
                Resources(0, 16570, 0),
                Resources(0, 24520, 0),
                Resources(9070, 36290, 0)
            ), timeSec = intArrayOf(60, 240, 720, 1800, 3600, 7200, 12600, 19800, 28800, 43200, 57600, 75600, 93600, 115200, 144000),
            damage = intArrayOf(25, 29, 32, 36, 41, 46, 52, 59, 66, 75, 85, 95, 108, 121, 138), atkInterval = 1.25f, rangeCells = 2.5f,
            splashCells = 0f, airGround = AirGround.GROUND, canHitAir = false,
            summonHp = intArrayOf(260, 294, 333, 377, 442, 499, 564, 634, 712, 832, 936, 1050, 1175, 1316, 1495)
        ),
        BuildingType.CHIZHANG_DING to BuildingConfig(
            name = "赤瘴鼎", desc = "毒瘴破甲禁疗，仅对地；叠层上限 5 层、每层 7% 破甲", art = "chizhangding", maxLevel = 15,
            hp = intArrayOf(280, 316, 358, 406, 476, 538, 608, 683, 767, 896, 1008, 1131, 1266, 1417, 1610),
            cost = arrayOf(
                Resources(0, 150, 0),
                Resources(0, 220, 0),
                Resources(0, 330, 0),
                Resources(0, 490, 0),
                Resources(180, 720, 0),
                Resources(0, 1070, 0),
                Resources(0, 1580, 0),
                Resources(0, 2330, 0),
                Resources(0, 3450, 0),
                Resources(1280, 5110, 0),
                Resources(0, 7560, 0),
                Resources(0, 11190, 0),
                Resources(0, 16570, 0),
                Resources(0, 24520, 0),
                Resources(9070, 36290, 0)
            ), timeSec = intArrayOf(60, 240, 720, 1800, 3600, 7200, 12600, 19800, 28800, 43200, 57600, 75600, 93600, 115200, 144000),
            damage = intArrayOf(30, 34, 39, 44, 50, 58, 65, 74, 84, 95, 109, 124, 140, 160, 181), atkInterval = 1.25f, rangeCells = 5.5f,
            splashCells = 2.2f, airGround = AirGround.GROUND, canHitAir = false
        ),
        BuildingType.LINGYUN_DISK to BuildingConfig(
            name = "灵韵星盘", desc = "友塔光环增益（替代制，不叠加）", art = "lingyunxingpan", maxLevel = 15,
            hp = intArrayOf(240, 271, 307, 348, 408, 461, 521, 586, 658, 768, 864, 970, 1085, 1214, 1380),
            cost = arrayOf(
                Resources(0, 0, 150),
                Resources(0, 0, 220),
                Resources(0, 0, 330),
                Resources(0, 0, 490),
                Resources(180, 0, 720),
                Resources(0, 0, 1070),
                Resources(0, 0, 1580),
                Resources(0, 0, 2330),
                Resources(0, 0, 3450),
                Resources(1280, 0, 5110),
                Resources(0, 0, 7560),
                Resources(0, 0, 11190),
                Resources(0, 0, 16570),
                Resources(0, 0, 24520),
                Resources(9070, 0, 36290)
            ), timeSec = intArrayOf(60, 240, 720, 1800, 3600, 7200, 12600, 19800, 28800, 43200, 57600, 75600, 93600, 115200, 144000),
            damage = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), atkInterval = 1f, rangeCells = 4.5f,
            splashCells = 0f, airGround = AirGround.BOTH, canHitAir = true
        ),
        BuildingType.WALL to BuildingConfig(
            name = "城墙", desc = "1×1 引导敌军走向；数量上限 20×大殿等级，祸斗自爆对其额外 ×2", art = "chengqiang", maxLevel = 15,
            hp = intArrayOf(500, 565, 638, 721, 815, 921, 1041, 1176, 1329, 1502, 1697, 1918, 2167, 2449, 2767),
            cost = arrayOf(
                Resources(0, 50, 0),
                Resources(0, 70, 0),
                Resources(0, 110, 0),
                Resources(0, 160, 0),
                Resources(60, 240, 0),
                Resources(0, 360, 0),
                Resources(0, 530, 0),
                Resources(0, 780, 0),
                Resources(0, 1150, 0),
                Resources(420, 1700, 0),
                Resources(0, 2520, 0),
                Resources(0, 3730, 0),
                Resources(0, 5520, 0),
                Resources(0, 8170, 0),
                Resources(3020, 12100, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000)
        ),
        BuildingType.WORKER_HUT to BuildingConfig(
            name = "匠人小屋", desc = "建筑工人住所；匠人初始 2 名，大殿 Lv.5/10/14 各 +1（满编 5 名），同时施工数受匠人数限制", art = "jiangren", maxLevel = 15,
            hp = intArrayOf(600, 678, 766, 866, 978, 1105, 1249, 1412, 1595, 1802, 2037, 2302, 2601, 2939, 3321),
            cost = arrayOf(
                Resources(0, 200, 0),
                Resources(0, 300, 0),
                Resources(0, 440, 0),
                Resources(0, 650, 0),
                Resources(240, 960, 0),
                Resources(0, 1420, 0),
                Resources(0, 2100, 0),
                Resources(0, 3110, 0),
                Resources(0, 4600, 0),
                Resources(1700, 6810, 0),
                Resources(0, 10080, 0),
                Resources(0, 14920, 0),
                Resources(0, 22090, 0),
                Resources(0, 32690, 0),
                Resources(12100, 48380, 0)
            ), timeSec = intArrayOf(30, 120, 480, 1200, 2700, 5400, 9000, 14400, 21600, 32400, 43200, 57600, 72000, 86400, 108000)
        )
    )

    fun buildingConfig(type: BuildingType) = BUILDINGS[type]!!

    fun townHallLevel(state: PlayerState): Int =
        state.buildings.firstOrNull { it.type == BuildingType.TOWN_HALL }?.level ?: 1

    /** 匠人（建筑工人）总数（v2.0）：初始 2 名，大殿 Lv.5/10/14 各 +1，满编 5 名 */
    fun workerCap(state: PlayerState): Int {
        val hall = townHallLevel(state)
        return 2 + (if (hall >= 5) 1 else 0) + (if (hall >= 10) 1 else 0) + (if (hall >= 14) 1 else 0)
    }

    /** 正在施工（建造/升级）的建筑数 = 占用匠人数 */
    fun workersBusy(state: PlayerState): Int = state.buildings.count { it.buildStartAt > 0L }

    fun workerAvailable(state: PlayerState): Boolean = workersBusy(state) < workerCap(state)

    /**
     * 大殿等级门控（v2.0）：产出/存储/功能建筑与防御塔最高等级 = min(15, 大殿等级)；
     * 大殿自身不受限。城墙/匠人小屋同功能建筑口径。
     */
    fun maxLevelFor(state: PlayerState, type: BuildingType): Int =
        if (type == BuildingType.TOWN_HALL) 15 else minOf(15, townHallLevel(state))

    /**
     * 同类建筑数量上限：大殿/异兽巢/升灵台/兽营各 1；产出建筑各 1（总案 2.1）；
     * 存储建筑各 2（总案 2.1）；防御塔总案未定数量，保留旧式 2+(大殿-1)/2。
     */
    fun buildingMaxCount(type: BuildingType, hallLevel: Int): Int = when (type) {
        BuildingType.TOWN_HALL, BuildingType.BEAST_NEST, BuildingType.ALTAR, BuildingType.BEAST_CAMP,
        BuildingType.WORKER_HUT -> 1
        BuildingType.WALL -> 20 * hallLevel
        BuildingType.JADE_MINE, BuildingType.WOOD_LODGE, BuildingType.DEW_SPRING -> 1
        BuildingType.DEW_STORAGE, BuildingType.WOOD_STORAGE, BuildingType.JADE_STORAGE -> 2
        else -> 2 + (hallLevel - 1) / 2
    }

    /** 无存储建筑时的基础容量（总案 2.2 Lv.1 单座容量口径：露/木 1500、玉 400） */
    val BASE_STORAGE_CAP = Resources(jade = 400, wood = 1500, dew = 1500)

    /**
     * 仓库总容量 = 基础容量 + 各存储建筑单座容量之和（不再由大殿决定）。
     * 施工中（升级）按已完成等级计；建造中 level=0 不计。
     */
    fun storageCap(state: PlayerState): Resources {
        var cap = BASE_STORAGE_CAP
        for (b in state.buildings) {
            if (b.level <= 0) continue
            val cfg = buildingConfig(b.type)
            val each = cfg.storageCapEach.getOrNull(b.level - 1) ?: continue
            cap = when (cfg.produceType) {
                ResourceType.JADE -> cap.copy(jade = cap.jade + each)
                ResourceType.WOOD -> cap.copy(wood = cap.wood + each)
                ResourceType.DEW -> cap.copy(dew = cap.dew + each)
                ResourceType.CRYSTAL -> cap // 仙晶无仓库上限
                null -> cap
            }
        }
        return cap
    }

    /** 产出建筑暂存总上限（各产出建筑 bufferCap 之和，按已完成等级；level=0 不计） */
    fun producerBufferCap(state: PlayerState): Resources {
        var cap = Resources.ZERO
        for (b in state.buildings) {
            if (b.level <= 0) continue
            val cfg = buildingConfig(b.type)
            val each = cfg.bufferCap.getOrNull(b.level - 1) ?: continue
            cap = when (cfg.produceType) {
                ResourceType.JADE -> cap.copy(jade = cap.jade + each)
                ResourceType.WOOD -> cap.copy(wood = cap.wood + each)
                ResourceType.DEW -> cap.copy(dew = cap.dew + each)
                ResourceType.CRYSTAL -> cap // 仙晶无仓库上限
                null -> cap
            }
        }
        return cap
    }

    /**
     * Lv.11~15 产出建筑掠夺保护（总案 2.1）：每座每级（11 起）+2% 相对减免，
     * 全部产出建筑合计封顶 30%（v2.0：三座满级各 10%）。
     */
    fun lootProtection(state: PlayerState): Float {
        var pct = 0f
        for (b in state.buildings) {
            if (isResourceBuilding(b.type) && b.level >= 11) pct += (b.level - 10) * 0.02f
        }
        return pct.coerceAtMost(0.30f)
    }

    /**
     * PVP 可掠夺量（总案 2.3）：产出暂存 50% + 存储资源 15%×(1-掠夺保护)，
     * 单场上限为上一级双座总容量的 20%——此处按当前存储总容量 20% 近似并注明。
     * producerStored 是 resources 的暂存镜像子集，公式按总案字面口径计算。
     */
    fun lootable(state: PlayerState): Resources {
        val prot = 1f - lootProtection(state)
        val cap = storageCap(state)
        fun one(stored: Int, total: Int, capEach: Int): Int =
            minOf((stored * 0.5f + total * 0.15f * prot).toInt(), (capEach * 0.2f).toInt())
        return Resources(
            jade = one(state.producerStored.jade, state.resources.jade, cap.jade),
            wood = one(state.producerStored.wood, state.resources.wood, cap.wood),
            dew = one(state.producerStored.dew, state.resources.dew, cap.dew)
        )
    }

    /**
     * 防守战败保护盾（总案 2.3）：损失 ≥70% 或守军全灭 → 14h；
     * 损失 ≥30% 或守军阵亡 ≥50% → 8h。写 shieldUntilAt（取较晚者，不缩短已有盾）。
     * lossRatio/guardDeathRatio 为 0..1；返回本次授予的护盾小时数（0=未授予）。
     */
    fun applyDefenseShield(state: PlayerState, lossRatio: Float, guardDeathRatio: Float, now: Long): Int {
        val hours = when {
            lossRatio >= 0.70f || guardDeathRatio >= 1f -> 14
            lossRatio >= 0.30f || guardDeathRatio >= 0.50f -> 8
            else -> 0
        }
        if (hours > 0) state.shieldUntilAt = maxOf(state.shieldUntilAt, now + hours * 3600_000L)
        return hours
    }

    fun isShielded(state: PlayerState, now: Long): Boolean = state.shieldUntilAt > now

    fun nestLevel(state: PlayerState): Int =
        state.buildings.firstOrNull { it.type == BuildingType.BEAST_NEST }?.level ?: 0

    fun altarLevel(state: PlayerState): Int =
        state.buildings.firstOrNull { it.type == BuildingType.ALTAR && it.level > 0 }?.level ?: 0

    /** 兽营等级（未建/施工中/被摧毁为 0） */
    fun campLevel(state: PlayerState): Int =
        state.buildings.firstOrNull { it.type == BuildingType.BEAST_CAMP && it.level > 0 }?.level ?: 0

    /** 兽营人口容量：10 × 等级（Lv.1=10 … Lv.15=150 人口），无兽营为 0 */
    fun campCapacity(state: PlayerState): Int = campLevel(state) * 10

    /** 兽营现存异兽人口占用（只数 × 人口权重之和） */
    fun campBeastTotal(state: PlayerState): Int =
        state.beasts.sumOf { it.count * beastConfig(it.type).housingSpace }

    /** 兽营现存异兽只数 */
    fun campBeastCount(state: PlayerState): Int = state.beasts.sumOf { it.count }

    /**
     * 训练预队列上限（v2.0）：独立于营内人口，预队列上限 = 兽营容量，
     * 满营也可提前造第二波；训练完成时营满则留在队列等待入营。
     */
    fun trainingQueueCap(state: PlayerState): Int = campCapacity(state)

    /** 训练队列当前人口占用 */
    fun trainingQueuePopulation(state: PlayerState): Int =
        state.trainingQueue.sumOf { beastConfig(it.type).housingSpace }

    /** 防守统御值（人口）：8+4×(大殿等级-1)（Lv.1=8 … Lv.15=64） */
    fun commandCap(state: PlayerState): Int = 8 + 4 * (townHallLevel(state) - 1)

    /** 异兽巢训练加速（总案 3.2：+4%/级，Lv.15 +60%），返回加速比例 0..0.60 */
    fun nestTrainAccel(state: PlayerState): Float {
        val lv = nestLevel(state)
        if (lv <= 0) return 0f
        return if (lv >= 15) 0.60f else (lv - 1) * 0.04f
    }

    // ---------------- 升灵台门控 / 科技（总案 3.2/3.3） ----------------

    /** 星级对应的异兽等级上限：1★4 / 2★6 / 3★8 / 4★9 / 5★10 */
    fun starLevelCap(stars: Int): Int = intArrayOf(4, 6, 8, 9, 10)[(stars - 1).coerceIn(0, 4)]

    /** 升灵台等级 → 最高星级（下标 = 等级-1） */
    private val ALTAR_MAX_STARS = intArrayOf(1, 1, 2, 2, 2, 3, 3, 3, 4, 4, 4, 5, 5, 5, 5)
    /** 升灵台等级 → 异兽最高等级（下标 = 等级-1） */
    private val ALTAR_MAX_LEVEL = intArrayOf(4, 4, 6, 6, 6, 8, 8, 8, 9, 9, 9, 10, 10, 10, 10)
    /** 升灵台研究速度倍率（下标 = 等级-1） */
    private val ALTAR_RESEARCH_SPEED = floatArrayOf(
        1f, 1f, 1.05f, 1.05f, 1.10f, 1.12f, 1.15f, 1.18f, 1.20f, 1.25f, 1.28f, 1.30f, 1.35f, 1.40f, 1.50f
    )

    fun altarMaxStars(state: PlayerState): Int =
        ALTAR_MAX_STARS.getOrNull(altarLevel(state) - 1) ?: 0

    fun altarMaxBeastLevel(state: PlayerState): Int =
        ALTAR_MAX_LEVEL.getOrNull(altarLevel(state) - 1) ?: 0

    /** 升灵台研究速度倍率（无升灵台为 1） */
    fun altarResearchSpeed(state: PlayerState): Float =
        ALTAR_RESEARCH_SPEED.getOrNull(altarLevel(state) - 1) ?: 1f

    /** 进化到 stars+1 星所需的升灵台等级：[3,6,9,12][stars-1] */
    fun evolutionAltarReq(stars: Int): Int = intArrayOf(3, 6, 9, 12)[(stars - 1).coerceIn(0, 3)]

    /** 升灵台 Lv.5 科技【兽血沸腾】：异兽 HP +5% */
    fun altarTechHpBonus(state: PlayerState): Float = if (altarLevel(state) >= 5) 1.05f else 1f

    /** 升灵台 Lv.10 科技【灵甲护体】：受溅射伤害 -15% */
    fun splashDamageTakenMul(state: PlayerState): Float = if (altarLevel(state) >= 10) 0.85f else 1f

    /** 圣兽麒麟限带：升灵台 Lv.15【双生灵契】后 2 只，否则 1 只 */
    fun maxQilin(state: PlayerState): Int = if (altarLevel(state) >= 15) 2 else 1

    /** 防御塔总等级（提供全局异兽生命加成，v2.0 雪球封顶 +0.1%/级、硬封顶 +30%） */
    fun defenseTotalLevel(state: PlayerState): Int =
        state.buildings.filter { isTower(it.type) }.sumOf { it.level }

    fun defenseHpBonus(state: PlayerState): Float = 1f + minOf(0.30f, defenseTotalLevel(state) * 0.001f)

    // ---------------- 异兽 ----------------
    data class BeastConfig(
        val name: String,
        val desc: String,
        /** 美术素材 id（assets/art/beasts/beast_<art>.png） */
        val art: String,
        val skillName: String,
        val skillDesc: String,
        val skill: SkillType,
        /** 技能参数（百分比口径：0.30=30%；祸斗 6.5=650% 攻击力，烛龙 2=贯穿目标数，麒麟 0.8=践踏震慑秒数） */
        val skillParam: Float,
        val baseHp: Float,
        val baseAtk: Float,
        /** 攻击间隔(秒) = 1 / 总案攻速(/s) */
        val atkInterval: Float,
        /** 移速（格/秒，v2.0 统一格单位；1 格=40px 仅渲染换算） */
        val speedCells: Float,
        /** 射程（格；近战 1.15 格按建筑占位边缘判定） */
        val rangeCells: Float,
        val trainDew: Int,
        val trainSec: Int,
        val unlockNestLevel: Int,
        /** 人口权重（兽营/队列/统御均按此计） */
        val housingSpace: Int = 1,
        /** 基础护甲（物理减伤 = 100/(100+护甲)） */
        val armor: Float = 0f,
        val flying: Boolean = false,
        val ranged: Boolean = false,
        val targetPref: TargetPref = TargetPref.NEAREST,
        /** 原始贴图是否朝右；默认朝左，由呈现层按移动方向翻转 */
        val artFacesRight: Boolean = false
    ) {
        val maxLevel = 10
        val maxStars = 5
        /** 重甲判定（护甲 ≥ 30，玄龟炮/雷鼓 15B 克制对象） */
        val isHeavy: Boolean get() = armor >= 30f

        fun hp(level: Int, stars: Int) = baseHp * hpMul(level, stars)
        fun atk(level: Int, stars: Int) = baseAtk * hpMul(level, stars)
        val battleRangeCells: Float
            get() = if (ranged) rangeCells else 1.15f
        val battleSpeedCells: Float
            get() = speedCells
        private fun hpMul(level: Int, stars: Int): Float =
            (Math.pow(1.12, (level - 1).toDouble()) * Math.pow(1.20, (stars - 1).toDouble())).toFloat()
    }

    val BEASTS: Map<BeastType, BeastConfig> = mapOf(
        BeastType.NINE_TAIL_FOX to BeastConfig(
            "九尾狐", "灵巧的近战刺客", "jiuweihu", "魅影", "攻击吸血 25%；攻击资源建筑额外 +30% 伤害", SkillType.LIFESTEAL, 0.25f,
            85f, 11f, 0.8696f, 3.6f, 1.15f, 55, 15, 1,
            housingSpace = 1, armor = 0f, targetPref = TargetPref.RESOURCE
        ),
        BeastType.QIONGQI to BeastConfig(
            "穷奇", "凶戾的狂暴战士", "qiongqi", "凶戾", "生命低于 50% 时攻速、移速 +40%", SkillType.BERSERK, 0.40f,
            210f, 26f, 1.1111f, 2.9f, 1.15f, 110, 30, 2,
            housingSpace = 2, armor = 15f, targetPref = TargetPref.DEFENSE
        ),
        BeastType.TAOTIE to BeastConfig(
            "饕餮", "吞噬万物的重装坦克", "taotie", "吞噬", "击杀目标回复 30% 最大生命", SkillType.DEVOUR, 0.30f,
            520f, 28f, 1.4286f, 2.3f, 1.15f, 200, 55, 3,
            housingSpace = 4, armor = 35f, targetPref = TargetPref.RESOURCE
        ),
        BeastType.BAIZE to BeastConfig(
            "白泽", "通晓万物的祥瑞之兽", "baize", "祥瑞", "光环 3.5 格：友军攻击 +20%（不叠加）；每 3 秒治疗范围内血量百分比最低友军 12% 最大生命", SkillType.AURA, 0.20f,
            240f, 22f, 1.25f, 2.5f, 3.5f, 180, 50, 4,
            housingSpace = 3, armor = 10f, ranged = true, targetPref = TargetPref.FOLLOW_ALLY
        ),
        BeastType.XUANWU to BeastConfig(
            "玄武", "身负龟甲的超重装", "xuanwu", "龟甲", "开局即带、每 12 秒刷新吸收 25% 最大生命的护盾（不叠加，取高值）", SkillType.SHIELD, 0.25f,
            850f, 24f, 1.6667f, 1.9f, 1.15f, 320, 85, 5,
            housingSpace = 6, armor = 60f, targetPref = TargetPref.NEAREST, artFacesRight = true
        ),
        BeastType.YINGLONG to BeastConfig(
            "应龙", "呼风唤雨的飞龙", "yinglong", "行云布雨", "每 10 秒治疗周围 3.0 格内最多 4 名友军 12% 自身最大生命", SkillType.HEAL, 0.12f,
            340f, 34f, 1.25f, 3.2f, 1.15f, 260, 70, 7,
            housingSpace = 4, armor = 20f, flying = true, targetPref = TargetPref.NEAREST
        ),
        BeastType.ZHUQUE to BeastConfig(
            "朱雀", "浴火而生的飞行射手", "zhuque", "浴火", "攻击附加灼烧：4 秒内每秒 22% 自身攻击力（刷新不叠层）", SkillType.BURN, 0.22f,
            280f, 44f, 1.3333f, 2.9f, 4f, 290, 80, 8,
            housingSpace = 4, armor = 5f, flying = true, ranged = true, targetPref = TargetPref.NEAREST
        ),
        BeastType.HUODAO to BeastConfig(
            "祸斗", "破城自爆的灾兽", "huodao", "焚城", "接触防御塔/城墙时自爆：600% 攻击力 + 目标 15% 最大生命真实伤害（对城墙/塔额外 ×2）", SkillType.SELF_DESTRUCT, 6f,
            220f, 22f, 1.25f, 3.5f, 1.15f, 240, 60, 10,
            housingSpace = 3, armor = 10f, targetPref = TargetPref.DEFENSE
        ),
        BeastType.ZHULONG to BeastConfig(
            "烛龙", "睁眼为昼的远程法师", "zhulong", "昼夜", "攻击直线贯穿，同时命中最多 2 个目标（后目标 100% 伤害）", SkillType.PIERCE, 2f,
            260f, 68f, 1.6667f, 2.2f, 5.5f, 360, 100, 11,
            housingSpace = 5, armor = 5f, ranged = true, targetPref = TargetPref.DEFENSE
        ),
        BeastType.QILIN to BeastConfig(
            "麒麟", "镇守中枢的圣兽（限带 1 只，升灵台 15 级限带 2 只）", "qilin", "瑞御", "光环 3.5 格内友军护甲 +20（不触发敌方重甲判定，重甲只看基础护甲）；每 8 秒践踏 180% 攻击力范围伤害并震慑 0.6 秒", SkillType.HOLY, 0.8f,
            1100f, 82f, 1.25f, 2.5f, 2f, 720, 180, 15,
            housingSpace = 8, armor = 45f, ranged = true, targetPref = TargetPref.DEFENSE
        )
    )

    fun beastConfig(type: BeastType) = BEASTS[type]!!

    fun isBeastUnlocked(state: PlayerState, type: BeastType): Boolean =
        nestLevel(state) >= beastConfig(type).unlockNestLevel || type in state.retainedUnlocks

    /** 异兽升级消耗（等级 L → L+1）：灵露 = round10(150 × 1.55^(L-1))（总案 3.3） */
    fun beastUpgradeCost(level: Int): Resources {
        val dew = Math.round(150.0 * Math.pow(1.55, (level - 1).toDouble()) / 10.0) * 10
        return Resources(0, 0, dew.toInt())
    }

    /** 异兽升级耗时(秒)（等级 L → L+1）：15 分钟 × 1.60^(L-1)，未除升灵台研究速度 */
    fun beastUpgradeTimeSec(level: Int): Int =
        Math.round(900.0 * Math.pow(1.60, (level - 1).toDouble())).toInt()

    /** 进化消耗（当前星级 → 星级+1，玉/木/露，总案 3.3 表） */
    fun evolutionCost(stars: Int): Resources = when (stars) {
        1 -> Resources(450, 800, 1200)
        2 -> Resources(1800, 3500, 5000)
        3 -> Resources(6000, 12000, 16000)
        else -> Resources(18000, 36000, 48000)
    }

    /** 进化耗时(秒)（当前星级 → 星级+1：4h/12h/24h/48h，未除升灵台研究速度） */
    fun evolutionTimeSec(stars: Int): Int = intArrayOf(14400, 43200, 86400, 172800)[(stars - 1).coerceIn(0, 3)]

    // ---------------- 关卡 ----------------
    data class EnemySpawn(val type: BuildingType, val level: Int, val gx: Int, val gy: Int)

    data class LevelConfig(
        val id: Int,
        val name: String,
        val chapter: Int,
        val enemyHpMul: Float,
        val timeLimitSec: Int,
        val spawns: List<EnemySpawn>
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

    private fun tower(type: BuildingType, lv: Int, gx: Int, gy: Int) = EnemySpawn(type, lv, gx, gy)

    val LEVELS: List<LevelConfig> = buildList {
        for (id in 1..24) {
            val ch = (id - 1) / 6
            val k = (id - 1) % 6
            val towerLevel = 1 + ch
            val spawns = buildList {
                add(EnemySpawn(BuildingType.JADE_MINE, towerLevel, 1, 2))
                add(EnemySpawn(BuildingType.WOOD_LODGE, towerLevel, 13, 2))
                add(EnemySpawn(BuildingType.DEW_SPRING, towerLevel, 2, 13))
                add(tower(BuildingType.QINGLUAN_TOWER, towerLevel + k / 3, 6, 5))
                add(tower(BuildingType.QINGLUAN_TOWER, towerLevel + k / 3, 11, 5))
                if (k >= 2 || ch >= 1) add(tower(BuildingType.LEI_DRUM, towerLevel, 6, 12))
                if (ch >= 1) add(tower(BuildingType.XUANWU_CANNON, towerLevel, 12, 12))
                if (ch >= 2) {
                    add(tower(BuildingType.QINGLUAN_TOWER, towerLevel, 2, 7))
                    add(tower(BuildingType.QINGLUAN_TOWER, towerLevel, 14, 7))
                }
                if (ch >= 3) {
                    add(tower(BuildingType.LEI_DRUM, towerLevel, 8, 3))
                    add(tower(BuildingType.XUANWU_CANNON, towerLevel, 8, 14))
                }
                add(EnemySpawn(BuildingType.TOWN_HALL, towerLevel, 8, 8))
            }
            add(
                LevelConfig(
                    id = id,
                    name = LEVEL_NAMES[id - 1],
                    chapter = ch + 1,
                    enemyHpMul = 1f + 0.35f * (id - 1),
                    timeLimitSec = BATTLE_TIME.toInt(),
                    spawns = spawns
                )
            )
        }
    }

    fun levelConfig(id: Int) = LEVELS.first { it.id == id }

    /** 产出建筑（灵石矿/神木林/灵泉） */
    fun isResourceBuilding(type: BuildingType): Boolean =
        type == BuildingType.JADE_MINE || type == BuildingType.WOOD_LODGE || type == BuildingType.DEW_SPRING

    /** 存储建筑（藏玉阁/储木坊/寒玉池） */
    fun isStorageBuilding(type: BuildingType): Boolean =
        type == BuildingType.JADE_STORAGE || type == BuildingType.WOOD_STORAGE || type == BuildingType.DEW_STORAGE

    /** 七座防御塔（总案第五章） */
    fun isTower(type: BuildingType): Boolean =
        type == BuildingType.QINGLUAN_TOWER || type == BuildingType.LEI_DRUM ||
            type == BuildingType.XUANWU_CANNON || type == BuildingType.HANYU_TOWER ||
            type == BuildingType.YONG_CAMP || type == BuildingType.CHIZHANG_DING ||
            type == BuildingType.LINGYUN_DISK

    /**
     * 七塔 15 级分支专名（A to B，fix8 总案）；非塔返回 null。
     * 分支切换耗木 10000 + 12 小时冷却（v2.0，首次选择免费，见 GameStore.setBranch）。
     */
    fun branchNames(type: BuildingType): Pair<String, String>? = when (type) {
        BuildingType.QINGLUAN_TOWER -> "疾风凰影" to "碎空青羽"
        BuildingType.LEI_DRUM -> "九霄雷狱" to "轰天战鼓"
        BuildingType.XUANWU_CANNON -> "焚海龙炮" to "定海神针"
        BuildingType.HANYU_TOWER -> "玄冰净土" to "碎玉寒莲"
        BuildingType.YONG_CAMP -> "镇岳巨灵" to "千机战偶"
        BuildingType.CHIZHANG_DING -> "万蛊蚀心" to "焚天毒火"
        BuildingType.LINGYUN_DISK -> "周天星斗" to "聚宝司南"
        else -> null
    }

    /** 单座资源建筑的储量战利品 */
    fun resourceLoot(type: BuildingType, level: Int): Resources {
        if (!isResourceBuilding(type)) return Resources.ZERO
        val cfg = buildingConfig(type)
        val perHour = cfg.producePerHour.getOrElse(level - 1) { cfg.producePerHour.lastOrNull() ?: 0 }
        val amount = (perHour * BATTLE_RESOURCE_HOURS).toInt()
        return when (cfg.produceType) {
            ResourceType.JADE -> Resources(jade = amount)
            ResourceType.WOOD -> Resources(wood = amount)
            ResourceType.DEW -> Resources(dew = amount)
            ResourceType.CRYSTAL -> Resources.ZERO // 仙晶不可掠夺
            null -> Resources.ZERO
        }
    }

    /** 关卡详情中的理论战利品：资源建筑储量 + 大殿征服加成 */
    fun lootPreview(level: LevelConfig): Resources {
        var base = Resources.ZERO
        for (sp in level.spawns) base += resourceLoot(sp.type, sp.level)
        val bonus = if (level.spawns.any { it.type == BuildingType.TOWN_HALL }) base * BATTLE_HALL_LOOT_BONUS else Resources.ZERO
        return base + bonus
    }

    // ---------------- 每日任务 ----------------
    data class DailyTaskDef(
        val id: String,
        val name: String,
        val target: Int,
        val reward: Resources
    )

    val DAILY_TASKS: List<DailyTaskDef> = listOf(
        DailyTaskDef("win_1", "旗开得胜：战斗胜利 1 次", 1, Resources(0, 0, 1)),
        DailyTaskDef("win_3", "连战连捷：战斗胜利 3 次", 3, Resources(1, 0, 0)),
        DailyTaskDef("upgrade_1", "大兴土木：升级建筑 1 次", 1, Resources(0, 1, 0)),
        DailyTaskDef("upgrade_2", "能工巧匠：升级建筑 2 次", 2, Resources(1, 0, 0)),
        DailyTaskDef("train_1", "练兵秣马：训练异兽 1 只", 1, Resources(0, 0, 1)),
        DailyTaskDef("train_2", "兵强马壮：训练异兽 2 只", 2, Resources(0, 1, 0)),
        DailyTaskDef("collect_jade", "日进斗金：收集灵玉 10", 10, Resources(0, 0, 1)),
        DailyTaskDef("collect_wood", "积木成林：收集灵木 40", 40, Resources(0, 0, 1)),
        DailyTaskDef("collect_dew", "露水之缘：收集灵露 40", 40, Resources(1, 0, 0)),
        DailyTaskDef("destroy_6", "摧城拔寨：摧毁敌方建筑 6 座", 6, Resources(0, 1, 0))
    )

    /**
     * 每日任务奖励（v2.0 动态挂钩大殿等级，不再发加速货币）：
     * 木 150×大殿等级 / 露 100×大殿等级 / 玉 40×大殿等级。
     * DailyTaskDef.reward 仅作奖励类型标记（哪项为 1 即发哪项）。
     */
    fun dailyReward(state: PlayerState, def: DailyTaskDef): Resources {
        val hall = townHallLevel(state)
        return when {
            def.reward.wood > 0 -> Resources(wood = 150 * hall)
            def.reward.dew > 0 -> Resources(dew = 100 * hall)
            else -> Resources(jade = 40 * hall)
        }
    }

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
        AchievementDef("first_win", "首战告捷", "赢得第一场战斗", Resources(100, 0, 0, crystal = 20)) { it.winsTotal >= 1 },
        AchievementDef("win_10", "百战勇士", "累计胜利 10 场", Resources(500, 0, 0)) { it.winsTotal >= 10 },
        AchievementDef("win_50", "百战不殆", "累计胜利 50 场", Resources(2000, 0, 500)) { it.winsTotal >= 50 },
        AchievementDef("three_star", "三星大师", "任意关卡获得三星", Resources(0, 0, 150)) { it.levelStars.values.any { s -> s >= 3 } },
        AchievementDef("all_three_star", "三星满贯", "全部关卡三星通关", Resources(5000, 0, 0)) { it.levelStars.size == 24 && it.levelStars.values.all { s -> s >= 3 } },
        AchievementDef("clear_10", "破关先锋", "通关 10 个关卡", Resources(600, 0, 0)) { cleared(it) >= 10 },
        AchievementDef("clear_24", "一统山海", "通关全部 24 个关卡", Resources(3000, 0, 0, crystal = 200)) { cleared(it) >= 24 },
        AchievementDef("jade_10k", "家财万贯", "累计获得灵玉 10000", Resources(0, 800, 0)) { it.earnedTotal.jade >= 10000 },
        AchievementDef("wood_5k", "木秀于林", "累计获得灵木 5000", Resources(800, 0, 0)) { it.earnedTotal.wood >= 5000 },
        AchievementDef("dew_3k", "灵泉涌流", "累计获得灵露 3000", Resources(800, 0, 0)) { it.earnedTotal.dew >= 3000 },
        AchievementDef("max_beast", "百兽之王", "任意异兽达到 10 级", Resources(0, 0, 400)) { maxBeastLevel(it) >= 10 },
        AchievementDef("first_evolve", "进化之路", "完成首次进化", Resources(400, 0, 0)) { it.evolutionsTotal >= 1 },
        AchievementDef("five_star", "五星瑞兽", "任意异兽达到 5 星", Resources(1500, 0, 0, crystal = 100)) { maxBeastStars(it) >= 5 },
        AchievementDef("defense_20", "铜墙铁壁", "防御建筑总等级达到 20", Resources(0, 600, 0)) { defenseTotalLevel(it) >= 20 },
        AchievementDef("upgrade_30", "建设达人", "累计升级建筑 30 次", Resources(1000, 0, 0)) { it.upgradesTotal >= 30 },
        AchievementDef("tasks_20", "勤劳致富", "累计完成每日任务 20 个", Resources(800, 0, 0)) { it.tasksDoneTotal >= 20 }
    )

    fun achievement(id: String) = ACHIEVEMENTS.first { it.id == id }
}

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
    /** 加速花费：剩余时间每满 1 分钟收 1 灵玉，至少 1 灵玉 */
    const val ACCEL_JADE_PER_MINUTE = 1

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
    const val BATTLE_DEW_MAX = 200f
    const val BATTLE_DEW_REGEN = 10f
    const val BATTLE_W = 2000f
    const val BATTLE_H = 1080f
    const val BATTLE_GRID_N = 18
    const val BATTLE_TILE_W = 64f
    const val BATTLE_TILE_H = 32f
    const val BATTLE_ORIGIN_X = BATTLE_W / 2f
    const val BATTLE_ORIGIN_Y = BATTLE_H / 2f + 10f
    /** 资源建筑被摧毁时返还的储量：每小时产量 × 2 小时 */
    const val BATTLE_RESOURCE_HOURS = 2f
    /** 大殿被摧毁时，对资源建筑战利品的额外加成 */
    const val BATTLE_HALL_LOOT_BONUS = 0.2f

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
                Resources(0, 375, 0),
                Resources(0, 700, 0),
                Resources(0, 1125, 0),
                Resources(0, 1875, 0),
                Resources(100, 6000, 0),
                Resources(0, 4375, 0),
                Resources(0, 6000, 0),
                Resources(0, 8000, 0),
                Resources(0, 11500, 0),
                Resources(650, 32500, 0),
                Resources(0, 21250, 0),
                Resources(0, 27500, 0),
                Resources(0, 34500, 0),
                Resources(0, 42000, 0),
                Resources(2200, 100000, 0)
            ), timeSec = intArrayOf(30, 180, 540, 1200, 2100, 3600, 5400, 9000, 14400, 21600, 30600, 43200, 57600, 72000, 93600)
        ),
        BuildingType.JADE_MINE to BuildingConfig(
            name = "灵石矿", desc = "产出灵玉；升级中照常产出，Lv.11~15 每级 +2% 掠夺保护", art = "lingshikuang", maxLevel = 15,
            hp = intArrayOf(400, 452, 512, 580, 680, 768, 868, 976, 1096, 1280, 1440, 1616, 1808, 2024, 2300),
            cost = arrayOf(
                Resources(0, 60, 0),
                Resources(0, 140, 0),
                Resources(0, 270, 0),
                Resources(0, 520, 0),
                Resources(100, 950, 0),
                Resources(0, 1500, 0),
                Resources(0, 2200, 0),
                Resources(0, 3100, 0),
                Resources(0, 4400, 0),
                Resources(650, 6000, 0),
                Resources(0, 7800, 0),
                Resources(0, 10000, 0),
                Resources(0, 12500, 0),
                Resources(0, 15500, 0),
                Resources(2200, 18500, 0)
            ), timeSec = intArrayOf(30, 180, 540, 1200, 2100, 3600, 5400, 9000, 14400, 21600, 30600, 43200, 57600, 72000, 93600),
            producePerHour = intArrayOf(5, 8, 12, 18, 25, 33, 43, 55, 69, 85, 105, 127, 150, 175, 200), produceType = ResourceType.JADE,
            bufferCap = intArrayOf(40, 65, 100, 150, 220, 300, 400, 520, 660, 820, 1050, 1270, 1500, 1750, 2000)
        ),
        BuildingType.WOOD_LODGE to BuildingConfig(
            name = "神木林", desc = "产出灵木；升级中照常产出，Lv.11~15 每级 +2% 掠夺保护", art = "shenmulin", maxLevel = 15,
            hp = intArrayOf(400, 452, 512, 580, 680, 768, 868, 976, 1096, 1280, 1440, 1616, 1808, 2024, 2300),
            cost = arrayOf(
                Resources(0, 60, 0),
                Resources(0, 140, 0),
                Resources(0, 270, 0),
                Resources(0, 520, 0),
                Resources(100, 950, 0),
                Resources(0, 1500, 0),
                Resources(0, 2200, 0),
                Resources(0, 3100, 0),
                Resources(0, 4400, 0),
                Resources(650, 6000, 0),
                Resources(0, 7800, 0),
                Resources(0, 10000, 0),
                Resources(0, 12500, 0),
                Resources(0, 15500, 0),
                Resources(2200, 18500, 0)
            ), timeSec = intArrayOf(30, 180, 540, 1200, 2100, 3600, 5400, 9000, 14400, 21600, 30600, 43200, 57600, 72000, 93600),
            producePerHour = intArrayOf(20, 30, 45, 65, 90, 120, 155, 195, 245, 305, 370, 445, 525, 610, 700), produceType = ResourceType.WOOD,
            bufferCap = intArrayOf(160, 250, 380, 560, 800, 1100, 1450, 1850, 2350, 3000, 3700, 4450, 5250, 6100, 7000)
        ),
        BuildingType.DEW_SPRING to BuildingConfig(
            name = "灵泉", desc = "产出灵露；升级中照常产出，Lv.11~15 每级 +2% 掠夺保护", art = "lingquan", maxLevel = 15,
            hp = intArrayOf(400, 452, 512, 580, 680, 768, 868, 976, 1096, 1280, 1440, 1616, 1808, 2024, 2300),
            cost = arrayOf(
                Resources(0, 60, 0),
                Resources(0, 140, 0),
                Resources(0, 270, 0),
                Resources(0, 520, 0),
                Resources(100, 950, 0),
                Resources(0, 1500, 0),
                Resources(0, 2200, 0),
                Resources(0, 3100, 0),
                Resources(0, 4400, 0),
                Resources(650, 6000, 0),
                Resources(0, 7800, 0),
                Resources(0, 10000, 0),
                Resources(0, 12500, 0),
                Resources(0, 15500, 0),
                Resources(2200, 18500, 0)
            ), timeSec = intArrayOf(30, 180, 540, 1200, 2100, 3600, 5400, 9000, 14400, 21600, 30600, 43200, 57600, 72000, 93600),
            producePerHour = intArrayOf(20, 30, 45, 65, 90, 120, 155, 195, 245, 305, 370, 445, 525, 610, 700), produceType = ResourceType.DEW,
            bufferCap = intArrayOf(160, 250, 380, 560, 800, 1100, 1450, 1850, 2350, 3000, 3700, 4450, 5250, 6100, 7000)
        ),
        BuildingType.DEW_STORAGE to BuildingConfig(
            name = "寒玉池", desc = "存储灵露（共 2 座）", art = "hanyuchi", maxLevel = 15,
            hp = intArrayOf(350, 395, 448, 508, 595, 672, 760, 854, 959, 1120, 1260, 1414, 1582, 1771, 2012),
            cost = arrayOf(
                Resources(0, 80, 0),
                Resources(0, 180, 0),
                Resources(0, 340, 0),
                Resources(0, 650, 0),
                Resources(120, 1190, 0),
                Resources(0, 1880, 0),
                Resources(0, 2750, 0),
                Resources(0, 3880, 0),
                Resources(0, 5500, 0),
                Resources(810, 7500, 0),
                Resources(0, 9750, 0),
                Resources(0, 12500, 0),
                Resources(0, 15630, 0),
                Resources(0, 19380, 0),
                Resources(2750, 23120, 0)
            ), timeSec = intArrayOf(30, 180, 540, 1200, 2100, 3600, 5400, 9000, 14400, 21600, 30600, 43200, 57600, 72000, 93600),
            produceType = ResourceType.DEW,
            storageCapEach = intArrayOf(1500, 2800, 4500, 7500, 12000, 17500, 24000, 32000, 46000, 65000, 85000, 110000, 138000, 168000, 200000)
        ),
        BuildingType.WOOD_STORAGE to BuildingConfig(
            name = "储木坊", desc = "存储灵木（共 2 座）", art = "chumufang", maxLevel = 15,
            hp = intArrayOf(350, 395, 448, 508, 595, 672, 760, 854, 959, 1120, 1260, 1414, 1582, 1771, 2012),
            cost = arrayOf(
                Resources(0, 80, 0),
                Resources(0, 180, 0),
                Resources(0, 340, 0),
                Resources(0, 650, 0),
                Resources(120, 1190, 0),
                Resources(0, 1880, 0),
                Resources(0, 2750, 0),
                Resources(0, 3880, 0),
                Resources(0, 5500, 0),
                Resources(810, 7500, 0),
                Resources(0, 9750, 0),
                Resources(0, 12500, 0),
                Resources(0, 15630, 0),
                Resources(0, 19380, 0),
                Resources(2750, 23120, 0)
            ), timeSec = intArrayOf(30, 180, 540, 1200, 2100, 3600, 5400, 9000, 14400, 21600, 30600, 43200, 57600, 72000, 93600),
            produceType = ResourceType.WOOD,
            storageCapEach = intArrayOf(1500, 2800, 4500, 7500, 12000, 17500, 24000, 32000, 46000, 65000, 85000, 110000, 138000, 168000, 200000)
        ),
        BuildingType.JADE_STORAGE to BuildingConfig(
            name = "藏玉阁", desc = "存储灵玉（共 2 座）", art = "cangyuge", maxLevel = 15,
            hp = intArrayOf(350, 395, 448, 508, 595, 672, 760, 854, 959, 1120, 1260, 1414, 1582, 1771, 2012),
            cost = arrayOf(
                Resources(0, 80, 0),
                Resources(0, 180, 0),
                Resources(0, 340, 0),
                Resources(0, 650, 0),
                Resources(120, 1190, 0),
                Resources(0, 1880, 0),
                Resources(0, 2750, 0),
                Resources(0, 3880, 0),
                Resources(0, 5500, 0),
                Resources(810, 7500, 0),
                Resources(0, 9750, 0),
                Resources(0, 12500, 0),
                Resources(0, 15630, 0),
                Resources(0, 19380, 0),
                Resources(2750, 23120, 0)
            ), timeSec = intArrayOf(30, 180, 540, 1200, 2100, 3600, 5400, 9000, 14400, 21600, 30600, 43200, 57600, 72000, 93600),
            produceType = ResourceType.JADE,
            storageCapEach = intArrayOf(400, 750, 1200, 2000, 3000, 4500, 6200, 8500, 12500, 18000, 24000, 32000, 40000, 49000, 60000)
        ),
        BuildingType.BEAST_NEST to BuildingConfig(
            name = "异兽巢", desc = "解锁异兽兵种，容纳训练队列并加速训练", art = "yishouchao", maxLevel = 15,
            hp = intArrayOf(800, 904, 1024, 1160, 1360, 1536, 1736, 1952, 2192, 2560, 2880, 3232, 3616, 4048, 4600),
            cost = arrayOf(
                Resources(0, 375, 0),
                Resources(0, 700, 0),
                Resources(0, 1125, 0),
                Resources(0, 1875, 0),
                Resources(100, 6000, 0),
                Resources(0, 4375, 0),
                Resources(0, 6000, 0),
                Resources(0, 8000, 0),
                Resources(0, 11500, 0),
                Resources(650, 32500, 0),
                Resources(0, 21250, 0),
                Resources(0, 27500, 0),
                Resources(0, 34500, 0),
                Resources(0, 42000, 0),
                Resources(2200, 100000, 0)
            ), timeSec = intArrayOf(30, 180, 540, 1200, 2100, 3600, 5400, 9000, 14400, 21600, 30600, 43200, 57600, 72000, 93600),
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
                Resources(0, 0, 375),
                Resources(0, 0, 700),
                Resources(0, 0, 1125),
                Resources(0, 0, 1875),
                Resources(100, 0, 6000),
                Resources(0, 0, 4375),
                Resources(0, 0, 6000),
                Resources(0, 0, 8000),
                Resources(0, 0, 11500),
                Resources(650, 0, 32500),
                Resources(0, 0, 21250),
                Resources(0, 0, 27500),
                Resources(0, 0, 34500),
                Resources(0, 0, 42000),
                Resources(2200, 0, 100000)
            ), timeSec = intArrayOf(30, 180, 540, 1200, 2100, 3600, 5400, 9000, 14400, 21600, 30600, 43200, 57600, 72000, 93600)
        ),
        BuildingType.BEAST_CAMP to BuildingConfig(
            name = "兽营", desc = "存放练好的异兽（人口容量=等级×10）；进攻调用、防守出场", art = "shouying", maxLevel = 15,
            hp = intArrayOf(900, 1017, 1152, 1305, 1530, 1728, 1953, 2196, 2466, 2880, 3240, 3636, 4068, 4554, 5175),
            cost = arrayOf(
                Resources(0, 375, 0),
                Resources(0, 700, 0),
                Resources(0, 1125, 0),
                Resources(0, 1875, 0),
                Resources(100, 6000, 0),
                Resources(0, 4375, 0),
                Resources(0, 6000, 0),
                Resources(0, 8000, 0),
                Resources(0, 11500, 0),
                Resources(650, 32500, 0),
                Resources(0, 21250, 0),
                Resources(0, 27500, 0),
                Resources(0, 34500, 0),
                Resources(0, 42000, 0),
                Resources(2200, 100000, 0)
            ), timeSec = intArrayOf(30, 180, 540, 1200, 2100, 3600, 5400, 9000, 14400, 21600, 30600, 43200, 57600, 72000, 93600)
        ),
        BuildingType.QINGLUAN_TOWER to BuildingConfig(
            name = "青鸾塔", desc = "单体高频速射，对空地", art = "qingluanta", maxLevel = 15,
            hp = intArrayOf(220, 249, 282, 319, 374, 422, 477, 537, 603, 704, 792, 889, 994, 1113, 1265),
            cost = arrayOf(
                Resources(0, 150, 0),
                Resources(0, 300, 0),
                Resources(0, 560, 0),
                Resources(0, 1050, 0),
                Resources(2400, 9000, 0),
                Resources(0, 4000, 0),
                Resources(0, 5800, 0),
                Resources(0, 8200, 0),
                Resources(0, 11500, 0),
                Resources(15000, 55000, 0),
                Resources(0, 22000, 0),
                Resources(0, 30000, 0),
                Resources(0, 40000, 0),
                Resources(0, 52000, 0),
                Resources(60000, 200000, 0)
            ), timeSec = intArrayOf(60, 300, 900, 1800, 5400, 7200, 10800, 16200, 23400, 43200, 50400, 64800, 86400, 115200, 172800),
            damage = intArrayOf(42, 47, 54, 61, 71, 81, 91, 102, 115, 134, 151, 170, 190, 213, 242), atkInterval = 0.5f, rangeCells = 6f,
            splashCells = 0f, airGround = AirGround.BOTH, canHitAir = true
        ),
        BuildingType.LEI_DRUM to BuildingConfig(
            name = "雷鼓台", desc = "链电群体溅射，对空地", art = "leigutai", maxLevel = 15,
            hp = intArrayOf(260, 294, 333, 377, 442, 499, 564, 634, 712, 832, 936, 1050, 1175, 1316, 1495),
            cost = arrayOf(
                Resources(0, 150, 0),
                Resources(0, 300, 0),
                Resources(0, 560, 0),
                Resources(0, 1050, 0),
                Resources(2400, 9000, 0),
                Resources(0, 4000, 0),
                Resources(0, 5800, 0),
                Resources(0, 8200, 0),
                Resources(0, 11500, 0),
                Resources(15000, 55000, 0),
                Resources(0, 22000, 0),
                Resources(0, 30000, 0),
                Resources(0, 40000, 0),
                Resources(0, 52000, 0),
                Resources(60000, 200000, 0)
            ), timeSec = intArrayOf(60, 300, 900, 1800, 5400, 7200, 10800, 16200, 23400, 43200, 50400, 64800, 86400, 115200, 172800),
            damage = intArrayOf(62, 70, 79, 90, 105, 119, 135, 151, 170, 198, 223, 250, 280, 314, 356), atkInterval = 1.1765f, rangeCells = 4.5f,
            splashCells = 1.8f, airGround = AirGround.BOTH, canHitAir = true
        ),
        BuildingType.XUANWU_CANNON to BuildingConfig(
            name = "玄龟炮", desc = "超远破甲重炮，仅对地；对重甲（护甲≥30）额外 +55% 伤害", art = "xuangui", maxLevel = 15,
            hp = intArrayOf(320, 362, 410, 464, 544, 614, 694, 781, 877, 1024, 1152, 1293, 1446, 1619, 1840),
            cost = arrayOf(
                Resources(0, 150, 0),
                Resources(0, 300, 0),
                Resources(0, 560, 0),
                Resources(0, 1050, 0),
                Resources(2400, 9000, 0),
                Resources(0, 4000, 0),
                Resources(0, 5800, 0),
                Resources(0, 8200, 0),
                Resources(0, 11500, 0),
                Resources(15000, 55000, 0),
                Resources(0, 22000, 0),
                Resources(0, 30000, 0),
                Resources(0, 40000, 0),
                Resources(0, 52000, 0),
                Resources(60000, 200000, 0)
            ), timeSec = intArrayOf(60, 300, 900, 1800, 5400, 7200, 10800, 16200, 23400, 43200, 50400, 64800, 86400, 115200, 172800),
            damage = intArrayOf(180, 203, 230, 261, 306, 346, 391, 439, 493, 576, 648, 727, 814, 911, 1035), atkInterval = 3.3333f, rangeCells = 8f,
            splashCells = 2.2f, airGround = AirGround.GROUND, canHitAir = false
        ),
        BuildingType.HANYU_TOWER to BuildingConfig(
            name = "寒玉莲台", desc = "控场减速光环，对空地", art = "hanyuliantai", maxLevel = 15,
            hp = intArrayOf(250, 282, 320, 362, 425, 480, 542, 610, 685, 800, 900, 1010, 1130, 1265, 1438),
            cost = arrayOf(
                Resources(0, 0, 150),
                Resources(0, 0, 300),
                Resources(0, 0, 560),
                Resources(0, 0, 1050),
                Resources(2400, 0, 9000),
                Resources(0, 0, 4000),
                Resources(0, 0, 5800),
                Resources(0, 0, 8200),
                Resources(0, 0, 11500),
                Resources(15000, 0, 55000),
                Resources(0, 0, 22000),
                Resources(0, 0, 30000),
                Resources(0, 0, 40000),
                Resources(0, 0, 52000),
                Resources(60000, 0, 200000)
            ), timeSec = intArrayOf(60, 300, 900, 1800, 5400, 7200, 10800, 16200, 23400, 43200, 50400, 64800, 86400, 115200, 172800),
            damage = intArrayOf(28, 32, 36, 41, 48, 54, 61, 68, 77, 90, 101, 113, 127, 142, 161), atkInterval = 1.8182f, rangeCells = 4.5f,
            splashCells = 3f, airGround = AirGround.BOTH, canHitAir = true
        ),
        BuildingType.YONG_CAMP to BuildingConfig(
            name = "机关俑营", desc = "召唤木石甲士阻挡抗伤，仅对地", art = "jiguanyongying", maxLevel = 15,
            hp = intArrayOf(400, 452, 512, 580, 680, 768, 868, 976, 1096, 1280, 1440, 1616, 1808, 2024, 2300),
            cost = arrayOf(
                Resources(0, 150, 0),
                Resources(0, 300, 0),
                Resources(0, 560, 0),
                Resources(0, 1050, 0),
                Resources(2400, 9000, 0),
                Resources(0, 4000, 0),
                Resources(0, 5800, 0),
                Resources(0, 8200, 0),
                Resources(0, 11500, 0),
                Resources(15000, 55000, 0),
                Resources(0, 22000, 0),
                Resources(0, 30000, 0),
                Resources(0, 40000, 0),
                Resources(0, 52000, 0),
                Resources(60000, 200000, 0)
            ), timeSec = intArrayOf(60, 300, 900, 1800, 5400, 7200, 10800, 16200, 23400, 43200, 50400, 64800, 86400, 115200, 172800),
            damage = intArrayOf(24, 27, 31, 35, 41, 46, 52, 59, 66, 77, 86, 97, 108, 121, 138), atkInterval = 1.25f, rangeCells = 2.5f,
            splashCells = 0f, airGround = AirGround.GROUND, canHitAir = false,
            summonHp = intArrayOf(260, 294, 333, 377, 442, 499, 564, 634, 712, 832, 936, 1050, 1175, 1316, 1495)
        ),
        BuildingType.CHIZHANG_DING to BuildingConfig(
            name = "赤瘴鼎", desc = "毒瘴破甲禁疗，仅对地", art = "chizhangding", maxLevel = 15,
            hp = intArrayOf(280, 316, 358, 406, 476, 538, 608, 683, 767, 896, 1008, 1131, 1266, 1417, 1610),
            cost = arrayOf(
                Resources(20, 90, 0),
                Resources(40, 180, 0),
                Resources(70, 340, 0),
                Resources(130, 630, 0),
                Resources(2400, 5400, 0),
                Resources(480, 2400, 0),
                Resources(700, 3480, 0),
                Resources(980, 4920, 0),
                Resources(1380, 6900, 0),
                Resources(15000, 33000, 0),
                Resources(2640, 13200, 0),
                Resources(3600, 18000, 0),
                Resources(4800, 24000, 0),
                Resources(6250, 31200, 0),
                Resources(60000, 120000, 0)
            ), timeSec = intArrayOf(60, 300, 900, 1800, 5400, 7200, 10800, 16200, 23400, 43200, 50400, 64800, 86400, 115200, 172800),
            damage = intArrayOf(32, 36, 41, 46, 54, 61, 69, 78, 88, 102, 115, 129, 145, 162, 184), atkInterval = 1.5385f, rangeCells = 5f,
            splashCells = 2.2f, airGround = AirGround.GROUND, canHitAir = false
        ),
        BuildingType.LINGYUN_DISK to BuildingConfig(
            name = "灵韵星盘", desc = "友塔光环增益（替代制，不叠加）", art = "lingyunxingpan", maxLevel = 15,
            hp = intArrayOf(240, 271, 307, 348, 408, 461, 521, 586, 658, 768, 864, 970, 1085, 1214, 1380),
            cost = arrayOf(
                Resources(0, 0, 150),
                Resources(0, 0, 300),
                Resources(0, 0, 560),
                Resources(0, 0, 1050),
                Resources(2400, 0, 9000),
                Resources(0, 0, 4000),
                Resources(0, 0, 5800),
                Resources(0, 0, 8200),
                Resources(0, 0, 11500),
                Resources(15000, 0, 55000),
                Resources(0, 0, 22000),
                Resources(0, 0, 30000),
                Resources(0, 0, 40000),
                Resources(0, 0, 52000),
                Resources(60000, 0, 200000)
            ), timeSec = intArrayOf(60, 300, 900, 1800, 5400, 7200, 10800, 16200, 23400, 43200, 50400, 64800, 86400, 115200, 172800),
            damage = intArrayOf(0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0, 0), atkInterval = 1f, rangeCells = 4.5f,
            splashCells = 0f, airGround = AirGround.BOTH, canHitAir = true
        )
    )

    fun buildingConfig(type: BuildingType) = BUILDINGS[type]!!

    fun townHallLevel(state: PlayerState): Int =
        state.buildings.firstOrNull { it.type == BuildingType.TOWN_HALL }?.level ?: 1

    /**
     * 同类建筑数量上限：大殿/异兽巢/升灵台/兽营各 1；产出建筑各 1（总案 2.1）；
     * 存储建筑各 2（总案 2.1）；防御塔总案未定数量，保留旧式 2+(大殿-1)/2。
     */
    fun buildingMaxCount(type: BuildingType, hallLevel: Int): Int = when (type) {
        BuildingType.TOWN_HALL, BuildingType.BEAST_NEST, BuildingType.ALTAR, BuildingType.BEAST_CAMP -> 1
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
                null -> cap
            }
        }
        return cap
    }

    /**
     * Lv.11~15 产出建筑掠夺保护（总案 2.1）：每座每级（11 起）+2% 相对减免，
     * 全部产出建筑合计封顶 10%（存储掠夺比例 15% 最低压至 13.5%）。
     */
    fun lootProtection(state: PlayerState): Float {
        var pct = 0f
        for (b in state.buildings) {
            if (isResourceBuilding(b.type) && b.level >= 11) pct += (b.level - 10) * 0.02f
        }
        return pct.coerceAtMost(0.10f)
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

    /** 异兽巢训练队列人口上限：20+10×(等级-1)（Lv.1=20 … Lv.15=160），无巢为 0 */
    fun trainingQueueCap(state: PlayerState): Int {
        val lv = nestLevel(state)
        return if (lv <= 0) 0 else 20 + 10 * (lv - 1)
    }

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

    /** 防御塔总等级（提供全局异兽生命加成 0.5%/级） */
    fun defenseTotalLevel(state: PlayerState): Int =
        state.buildings.filter { isTower(it.type) }.sumOf { it.level }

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
        /** 技能参数（百分比口径：0.30=30%；祸斗 6.5=650% 攻击力，烛龙 2=贯穿目标数，麒麟 0.8=践踏震慑秒数） */
        val skillParam: Float,
        val baseHp: Float,
        val baseAtk: Float,
        /** 攻击间隔(秒) = 1 / 总案攻速(/s) */
        val atkInterval: Float,
        /** 移速（px/s，1 格 = 40px） */
        val moveSpeed: Float,
        /** 射程（px，近战 30） */
        val range: Float,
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
        /** 近战按建筑占位边缘 1.15 格判定，远程沿用原射程并换算为格 */
        val battleRangeCells: Float
            get() = if (ranged) range / BATTLE_TILE_W else 1.15f
        val battleSpeedCells: Float
            get() = moveSpeed / BATTLE_TILE_W
        private fun hpMul(level: Int, stars: Int): Float =
            (Math.pow(1.12, (level - 1).toDouble()) * Math.pow(1.20, (stars - 1).toDouble())).toFloat()
    }

    val BEASTS: Map<BeastType, BeastConfig> = mapOf(
        BeastType.NINE_TAIL_FOX to BeastConfig(
            "九尾狐", "灵巧的近战刺客", "jiuweihu", "魅影", "攻击吸血 30%；攻击资源建筑额外 +35% 伤害", SkillType.LIFESTEAL, 0.30f,
            90f, 14f, 0.8333f, 150f, 30f, 55, 15, 1,
            housingSpace = 1, armor = 0f, targetPref = TargetPref.RESOURCE
        ),
        BeastType.QIONGQI to BeastConfig(
            "穷奇", "凶戾的狂暴战士", "qiongqi", "凶戾", "生命低于 50% 时攻速、移速 +50%", SkillType.BERSERK, 0.50f,
            220f, 34f, 1.1111f, 115f, 30f, 110, 30, 2,
            housingSpace = 2, armor = 15f, targetPref = TargetPref.DEFENSE
        ),
        BeastType.TAOTIE to BeastConfig(
            "饕餮", "吞噬万物的重装坦克", "taotie", "吞噬", "击杀目标回复 30% 最大生命", SkillType.DEVOUR, 0.30f,
            480f, 26f, 1.4286f, 90f, 30f, 200, 55, 3,
            housingSpace = 4, armor = 35f, targetPref = TargetPref.RESOURCE
        ),
        BeastType.BAIZE to BeastConfig(
            "白泽", "通晓万物的祥瑞之兽", "baize", "祥瑞", "光环 3.5 格：友军攻击 +20%（不叠加）；每 3 秒治疗范围内血量百分比最低友军 10% 最大生命", SkillType.AURA, 0.20f,
            220f, 20f, 1.25f, 100f, 140f, 180, 50, 4,
            housingSpace = 3, armor = 10f, ranged = true, targetPref = TargetPref.FOLLOW_ALLY
        ),
        BeastType.XUANWU to BeastConfig(
            "玄武", "身负龟甲的超重装", "xuanwu", "龟甲", "开局即带、每 12 秒刷新吸收 20% 最大生命的护盾（不叠加，取高值）", SkillType.SHIELD, 0.20f,
            780f, 24f, 1.6667f, 75f, 30f, 320, 85, 5,
            housingSpace = 6, armor = 60f, targetPref = TargetPref.NEAREST, artFacesRight = true
        ),
        BeastType.YINGLONG to BeastConfig(
            "应龙", "呼风唤雨的飞龙", "yinglong", "行云布雨", "每 10 秒治疗周围 3.0 格内最多 4 名友军 12% 自身最大生命", SkillType.HEAL, 0.12f,
            350f, 38f, 1.25f, 130f, 30f, 260, 70, 7,
            housingSpace = 4, armor = 20f, flying = true, targetPref = TargetPref.NEAREST
        ),
        BeastType.ZHUQUE to BeastConfig(
            "朱雀", "浴火而生的飞行射手", "zhuque", "浴火", "攻击附加灼烧：4 秒内每秒 22% 自身攻击力（刷新不叠层）", SkillType.BURN, 0.22f,
            240f, 38f, 1.4286f, 115f, 160f, 290, 80, 8,
            housingSpace = 4, armor = 5f, flying = true, ranged = true, targetPref = TargetPref.NEAREST
        ),
        BeastType.HUODAO to BeastConfig(
            "祸斗", "破城自爆的灾兽", "huodao", "焚城", "接触防御塔/城墙时自爆，1.8 格内造成 650% 攻击力伤害（对防御塔额外 ×3）", SkillType.SELF_DESTRUCT, 6.5f,
            200f, 18f, 1.25f, 145f, 30f, 240, 60, 10,
            housingSpace = 3, armor = 10f, targetPref = TargetPref.DEFENSE
        ),
        BeastType.ZHULONG to BeastConfig(
            "烛龙", "睁眼为昼的远程法师", "zhulong", "昼夜", "攻击直线贯穿，同时命中最多 2 个目标（后目标 100% 伤害）", SkillType.PIERCE, 2f,
            220f, 68f, 1.8182f, 85f, 220f, 360, 100, 11,
            housingSpace = 5, armor = 5f, ranged = true, targetPref = TargetPref.DEFENSE
        ),
        BeastType.QILIN to BeastConfig(
            "麒麟", "镇守中枢的圣兽（限带 1 只，升灵台 15 级限带 2 只）", "qilin", "瑞御", "光环 3.5 格内友军护甲 +20；每 8 秒践踏 180% 攻击力范围伤害并震慑 0.6 秒", SkillType.HOLY, 0.8f,
            950f, 72f, 1.3333f, 100f, 80f, 720, 180, 15,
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
     * 分支允许在详情页随时切换（假设：无冷却/无费用，见 GameStore.setBranch）。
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
        DailyTaskDef("win_1", "旗开得胜：战斗胜利 1 次", 1, Resources(0, 0, 40)),
        DailyTaskDef("win_3", "连战连捷：战斗胜利 3 次", 3, Resources(200, 0, 0)),
        DailyTaskDef("upgrade_1", "大兴土木：升级建筑 1 次", 1, Resources(0, 150, 0)),
        DailyTaskDef("upgrade_2", "能工巧匠：升级建筑 2 次", 2, Resources(250, 0, 0)),
        DailyTaskDef("train_1", "练兵秣马：训练异兽 1 只", 1, Resources(0, 0, 60)),
        DailyTaskDef("train_2", "兵强马壮：训练异兽 2 只", 2, Resources(200, 100, 0)),
        // fix8 自拟下调：新产出 Lv.1 单座玉 5/h、木/露 20/h，按约 2 小时
        // 前台在线可达定目标（玉 10 / 木 40 / 露 40），奖励同步缩放并留有用下限
        DailyTaskDef("collect_jade", "日进斗金：收集灵玉 10", 10, Resources(0, 0, 15)),
        DailyTaskDef("collect_wood", "积木成林：收集灵木 40", 40, Resources(0, 0, 10)),
        DailyTaskDef("collect_dew", "露水之缘：收集灵露 40", 40, Resources(25, 0, 0)),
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

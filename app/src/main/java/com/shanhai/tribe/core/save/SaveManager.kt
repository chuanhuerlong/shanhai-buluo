package com.shanhai.tribe.core.save

import android.content.Context
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.BeastState
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingState
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.engine.ObstacleEngine
import com.shanhai.tribe.core.model.ObstacleState
import com.shanhai.tribe.core.model.ObstacleType
import com.shanhai.tribe.core.model.PendingBuilding
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.TrainingItem
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

/**
 * 本地存档：filesDir/save.json，org.json 手写序列化，带版本号迁移。
 * 坚持数据持久性：任何未知/缺失字段均回退默认值，不整档重建。
 */
object SaveManager {

    const val SAVE_FILE = "save.json"
    /** v7：基地 40×40→60×60 居中偏移迁移 + 兽营/升灵台 + 删除阵型；v6 及更旧档自动迁移 */
    const val SAVE_VERSION = 7

    fun save(context: Context, state: PlayerState) {
        val json = toJson(state)
        val f = File(context.filesDir, SAVE_FILE)
        val tmp = File(context.filesDir, "$SAVE_FILE.tmp")
        tmp.writeText(json.toString())
        if (!tmp.renameTo(f)) {
            f.writeText(json.toString())
            tmp.delete()
        }
    }

    fun load(context: Context): PlayerState {
        val f = File(context.filesDir, SAVE_FILE)
        if (!f.exists()) return newGame()
        return try {
            val json = JSONObject(f.readText())
            fromJson(json)
        } catch (e: Exception) {
            // 损坏存档：备份后重建，避免崩溃
            f.renameTo(File(context.filesDir, "$SAVE_FILE.bak"))
            newGame()
        }
    }

    fun newGame(): PlayerState {
        val s = PlayerState()
        var uid = 1
        fun add(type: BuildingType, gx: Int, gy: Int) {
            val (fw, fh) = GameConfig.footprint(type)
            s.buildings.add(
                BuildingState(uid++, type, 1, gridX = gx, gridY = gy, footprintW = fw, footprintH = fh)
            )
        }
        // 初始布局（60×60）：大殿居中，资源散落，异兽巢/兽营/升灵台靠后
        add(BuildingType.TOWN_HALL, 28, 30)
        add(BuildingType.JADE_MINE, 18, 34)
        add(BuildingType.WOOD_LODGE, 23, 40)
        add(BuildingType.DEW_SPRING, 36, 37)
        add(BuildingType.BEAST_NEST, 30, 22)
        add(BuildingType.BEAST_CAMP, 24, 24)
        add(BuildingType.ALTAR, 35, 25)
        s.nextUid = uid
        for (t in BeastType.entries) s.beasts.add(BeastState(t))
        s.beast(BeastType.NINE_TAIL_FOX).count = 2
        s.gridSize = GameConfig.GRID_N
        // 新局无防守进行中（重开新局同理，标记随重开落盘清除）
        s.defenseInProgressKey = 0
        // 累计在线时钟从 0 开始：第 1 年正月初一
        // 初始基地预置少量障碍物（杂草/树木/石块实体占格）
        ObstacleEngine.seedInitial(s, System.currentTimeMillis())
        s.clockOnlineMs = 0L
        s.clockScaleV2 = true
        s.clockMaxDayIndex = 0L
        s.lastProductionDayIndex = 0L
        return s
    }

    // ---------------- 序列化 ----------------

    fun toJson(s: PlayerState): JSONObject {
        val o = JSONObject()
        o.put("version", SAVE_VERSION)
        o.put("resources", putResources(s.resources))
        o.put("nextUid", s.nextUid)
        o.put("lastSeenAt", s.lastSeenAt)
        // levelStars 键为 Int，org.json 只接受 String 键，需显式转换
        val ls = JSONObject()
        s.levelStars.forEach { (k, v) -> ls.put(k.toString(), v) }
        o.put("levelStars", ls)
        o.put("dailyDate", s.dailyDate)
        o.put("dailyTaskIds", JSONArray(s.dailyTaskIds))
        o.put("dailyProgress", JSONObject(s.dailyProgress))
        o.put("dailyClaimed", JSONArray(s.dailyClaimed.toList()))
        o.put("achievements", JSONArray(s.achievements.toList()))
        o.put("buildings", JSONArray().also { a -> s.buildings.forEach { b -> a.put(JSONObject().apply {
            put("uid", b.uid); put("type", b.type.name); put("level", b.level)
            put("gridX", b.gridX); put("gridY", b.gridY)
            put("footprintW", b.footprintW); put("footprintH", b.footprintH)
            put("buildStartAt", b.buildStartAt); put("buildDurationMs", b.buildDurationMs)
            put("branch", b.branch); put("branchSwitchAt", b.branchSwitchAt)
        }) } })
        o.put("beasts", JSONArray().also { a -> s.beasts.forEach { b -> a.put(JSONObject().apply {
            put("type", b.type.name); put("level", b.level); put("stars", b.stars); put("count", b.count)
            put("upgradeStartAt", b.upgradeStartAt); put("upgradeDurationMs", b.upgradeDurationMs)
            put("evolving", b.evolving)
        }) } })
        o.put("trainingQueue", JSONArray().also { a -> s.trainingQueue.forEach { t -> a.put(JSONObject().apply {
            put("type", t.type.name); put("finishAt", t.finishAt); put("durationMs", t.durationMs)
        }) } })
        o.put("gridSize", s.gridSize)
        o.put("winsTotal", s.winsTotal)
        o.put("tasksDoneTotal", s.tasksDoneTotal)
        o.put("upgradesTotal", s.upgradesTotal)
        o.put("beastUpgradesTotal", s.beastUpgradesTotal)
        o.put("evolutionsTotal", s.evolutionsTotal)
        o.put("trainedTotal", s.trainedTotal)
        o.put("destroyedTotal", s.destroyedTotal)
        o.put("earnedTotal", putResources(s.earnedTotal))
        o.put("soundOn", s.soundOn)
        // 农历时间线 / 防守模式
        o.put("calendarYear", s.calendarYear)
        o.put("calendarDay", s.calendarDay)
        o.put("lastDefendedKey", s.lastDefendedKey)
        o.put("defendedKeys", JSONArray(s.defendedKeys.toList()))
        o.put("pendingDefenseKeys", JSONArray(s.pendingDefenseKeys))
        // 防守进行中标记（v6）：防守开始时写入落盘、正常结算后清除；
        // 启动读档发现未清除即判负重开（兽潮进行时退出）
        o.put("defenseInProgressKey", s.defenseInProgressKey)
        o.put("defenseBreakpointsUsed", s.defenseBreakpointsUsed)
        o.put("clockScaleV2", s.clockScaleV2)
        o.put("omenPopupEnabled", s.omenPopupEnabled)
        o.put("omenPopupDismissedKey", s.omenPopupDismissedKey)
        // 累计在线时钟（v5：累计前台在线毫秒；v4 锚点字段不再写出）
        o.put("clockOnlineMs", s.clockOnlineMs)
        o.put("clockMaxDayIndex", s.clockMaxDayIndex)
        o.put("lastProductionDayIndex", s.lastProductionDayIndex)
        o.put("lockedWaveBudget", s.lockedWaveBudget.toDouble())
        o.put("lockedWaveFestival", s.lockedWaveFestival)
        o.put("lockedWaveKey", s.lockedWaveKey)
        o.put("pendingBuildings", JSONArray().also { a -> s.pendingBuildings.forEach { pb -> a.put(JSONObject().apply {
            put("type", pb.type.name); put("level", pb.level)
        }) } })
        o.put("retainedUnlocks", JSONArray(s.retainedUnlocks.map { it.name }))
        o.put("defenseWinsTotal", s.defenseWinsTotal)
        o.put("obstacles", JSONArray().also { a -> s.obstacles.forEach { ob -> a.put(JSONObject().apply {
            put("uid", ob.uid); put("type", ob.type.name); put("gridX", ob.gridX); put("gridY", ob.gridY)
        }) } })
        o.put("obstacleNextSpawnAt", s.obstacleNextSpawnAt)
        // fix8：保护盾 / 产出暂存镜像（枚举一律按 name 存取，新枚举名自动兼容）
        o.put("shieldUntilAt", s.shieldUntilAt)
        o.put("producerStored", putResources(s.producerStored))
        // fix14 v5.0：战役每日重复计数 / 兽潮首胜 / 历史最高大殿 / 重开保护
        o.put("campaignDailyDate", s.campaignDailyDate)
        o.put("campaignRepeatToday", s.campaignRepeatToday)
        o.put("waveFirstWinFestivals", JSONArray(s.waveFirstWinFestivals.toList()))
        o.put("historicalMaxHall", s.historicalMaxHall)
        o.put("restartProtectionUntilAt", s.restartProtectionUntilAt)
        return o
    }

    fun fromJson(o: JSONObject): PlayerState {
        val s = PlayerState()
        migrate(o)
        s.resources = getResources(o.optJSONObject("resources"))
        s.nextUid = o.optInt("nextUid", 1)
        s.lastSeenAt = o.optLong("lastSeenAt", 0L)
        val ls = o.optJSONObject("levelStars")
        if (ls != null) for (k in ls.keys()) k.toIntOrNull()?.let { s.levelStars[it] = ls.optInt(k) }
        s.dailyDate = o.optString("dailyDate", "")
        s.dailyTaskIds = getStringList(o.optJSONArray("dailyTaskIds")).toMutableList()
        val dp = o.optJSONObject("dailyProgress")
        if (dp != null) for (k in dp.keys()) s.dailyProgress[k] = dp.optInt(k)
        s.dailyClaimed = getStringList(o.optJSONArray("dailyClaimed")).toMutableSet()
        s.achievements = getStringList(o.optJSONArray("achievements")).toMutableSet()
        o.optJSONArray("buildings")?.let { a ->
            for (i in 0 until a.length()) {
                val b = a.optJSONObject(i) ?: continue
                val type = enumOrDefault(b.optString("type"), BuildingType.TOWN_HALL)
                val (fw, fh) =
                    if (b.optInt("footprintW", 0) > 0 && b.optInt("footprintH", 0) > 0)
                        b.optInt("footprintW") to b.optInt("footprintH")
                    else GameConfig.footprint(type)
                var gx = b.optInt("gridX", -1)
                var gy = b.optInt("gridY", -1)
                if (gx < 0 || gy < 0) {
                    // v1 旧档：槽位制 → 网格迁移
                    val (mx, my) = GameConfig.slotToGrid(b.optInt("slot", -1))
                    gx = mx; gy = my
                }
                s.buildings.add(BuildingState(
                    uid = b.optInt("uid", 0),
                    type = type,
                    level = b.optInt("level", 1).coerceIn(1, GameConfig.buildingConfig(type).maxLevel),
                    gridX = gx, gridY = gy,
                    footprintW = fw, footprintH = fh,
                    buildStartAt = b.optLong("buildStartAt", 0L),
                    buildDurationMs = b.optLong("buildDurationMs", 0L),
                    // fix8：防御塔 15 级分支，旧档缺失默认 0 未选
                    branch = b.optInt("branch", 0).coerceIn(0, 2),
                    branchSwitchAt = b.optLong("branchSwitchAt", 0L)
                ))
            }
        }
        // v7 迁移：旧档 40×40 → 60×60，全部已摆放建筑居中偏移 +10 格；
        // 缺兽营/升灵台的旧档免费补建 Lv.1（找空位），保证异兽体系可用。
        // gridSize 已是 60 的存档不补建（兽营被摧毁后需花资源重建）。
        val savedGrid = o.optInt("gridSize", 40)
        if (savedGrid < GameConfig.GRID_N) {
            val off = (GameConfig.GRID_N - savedGrid) / 2
            for (b in s.buildings) if (b.placed()) { b.gridX += off; b.gridY += off }
            s.gridSize = GameConfig.GRID_N
            for (type in listOf(BuildingType.BEAST_CAMP, BuildingType.ALTAR)) {
                if (s.buildings.none { it.type == type }) {
                    val (gx, gy) = GameConfig.findFreeSpot(s, type, -1)
                    val (fw, fh) = GameConfig.footprint(type)
                    s.buildings.add(BuildingState(
                        uid = s.nextUid++, type = type, level = 1,
                        gridX = gx, gridY = gy, footprintW = fw, footprintH = fh
                    ))
                }
            }
        } else {
            s.gridSize = savedGrid
        }
        // 迁移修复：越界/重叠摆放重新找空位（坚持数据持久性，不删建筑）
        for (b in s.buildings) {
            val (fw, fh) = GameConfig.footprintOf(b)
            val inBounds = b.gridX >= 0 && b.gridY >= 0 &&
                b.gridX + fw <= GameConfig.GRID_N && b.gridY + fh <= GameConfig.GRID_N
            val overlap = s.buildings.any { o ->
                o.uid != b.uid && o.placed() &&
                    GameConfig.rectsOverlap(
                        b.gridX, b.gridY, fw, fh,
                        o.gridX, o.gridY, GameConfig.footprintOf(o).first, GameConfig.footprintOf(o).second
                    )
            }
            if (!inBounds || overlap) {
                val (nx, ny) = GameConfig.findFreeSpot(s, b.type, b.uid)
                b.gridX = nx; b.gridY = ny
            }
        }
        o.optJSONArray("beasts")?.let { a ->
            for (i in 0 until a.length()) {
                val b = a.optJSONObject(i) ?: continue
                val bType = enumOrDefault(b.optString("type"), BeastType.NINE_TAIL_FOX)
                if (s.beasts.any { it.type == bType }) continue // 重复条目只保留第一条
                s.beasts.add(BeastState(
                    type = bType,
                    level = b.optInt("level", 1).coerceIn(1, 15), // v5.0 异兽最高 15 级
                    stars = b.optInt("stars", 1).coerceIn(1, 5),
                    count = b.optInt("count", 0).coerceAtLeast(0),
                    upgradeStartAt = b.optLong("upgradeStartAt", 0L),
                    upgradeDurationMs = b.optLong("upgradeDurationMs", 0L),
                    // fix8：进化计时标记，旧档缺失默认 false（按升级处理）
                    evolving = b.optBoolean("evolving", false)
                ))
            }
        }
        o.optJSONArray("trainingQueue")?.let { a ->
            for (i in 0 until a.length()) {
                val t = a.optJSONObject(i) ?: continue
                s.trainingQueue.add(TrainingItem(
                    type = enumOrDefault(t.optString("type"), BeastType.NINE_TAIL_FOX),
                    finishAt = t.optLong("finishAt", 0L),
                    durationMs = t.optLong("durationMs", 0L)
                ))
            }
        }
        // 阵型已删除：旧档 formation 字段直接忽略
        s.winsTotal = o.optInt("winsTotal", 0)
        s.tasksDoneTotal = o.optInt("tasksDoneTotal", 0)
        s.upgradesTotal = o.optInt("upgradesTotal", 0)
        s.beastUpgradesTotal = o.optInt("beastUpgradesTotal", 0)
        s.evolutionsTotal = o.optInt("evolutionsTotal", 0)
        s.trainedTotal = o.optInt("trainedTotal", 0)
        s.destroyedTotal = o.optInt("destroyedTotal", 0)
        s.earnedTotal = getResources(o.optJSONObject("earnedTotal"))
        s.soundOn = o.optBoolean("soundOn", true)
        // 农历时间线 / 防守模式（旧存档缺失字段时取默认值：第 1 年正月初一）
        s.calendarYear = o.optInt("calendarYear", 1).coerceAtLeast(1)
        s.calendarDay = o.optInt("calendarDay", 1).coerceIn(1, 45)
        s.lastDefendedKey = o.optInt("lastDefendedKey", 0)
        s.defendedKeys = getIntList(o.optJSONArray("defendedKeys")).toMutableSet()
        if (s.defendedKeys.isEmpty() && s.lastDefendedKey != 0) s.defendedKeys.add(s.lastDefendedKey)
        s.pendingDefenseKeys = getIntList(o.optJSONArray("pendingDefenseKeys")).toMutableList()
        // 防守进行中标记（v6 新增）：旧档无此字段取 0 = 未进行，不判负
        s.defenseInProgressKey = o.optInt("defenseInProgressKey", 0)
        s.defenseBreakpointsUsed = o.optInt("defenseBreakpointsUsed", 0).coerceAtLeast(0)
        s.clockScaleV2 = o.optBoolean("clockScaleV2", false)
        s.omenPopupEnabled = o.optBoolean("omenPopupEnabled", true)
        s.omenPopupDismissedKey = o.optInt("omenPopupDismissedKey", 0)
        // 累计在线时钟（v4 锚点版/v3 及更旧存档无此字段：保持 -1，
        // DefenseClock 首次同步时迁移——保留存档当前日期/年份/已打/队列，
        // 累计在线时长从当前日期天序号起点开始计，锚点字段直接忽略）
        s.clockOnlineMs = o.optLong("clockOnlineMs", -1L)
        s.clockMaxDayIndex = o.optLong("clockMaxDayIndex", -1L)
        s.lastProductionDayIndex = o.optLong("lastProductionDayIndex", -1L)
        s.lockedWaveBudget = o.optDouble("lockedWaveBudget", 0.0).toFloat()
        s.lockedWaveFestival = o.optString("lockedWaveFestival", "")
        s.lockedWaveKey = o.optInt("lockedWaveKey", 0)
        o.optJSONArray("pendingBuildings")?.let { a ->
            for (i in 0 until a.length()) {
                val pb = a.optJSONObject(i) ?: continue
                s.pendingBuildings.add(PendingBuilding(
                    type = enumOrDefault(pb.optString("type"), BuildingType.JADE_MINE),
                    level = pb.optInt("level", 1).coerceAtLeast(1)
                ))
            }
        }
        s.retainedUnlocks = getStringList(o.optJSONArray("retainedUnlocks"))
            .mapNotNull { enumOrNull<BeastType>(it) }.toMutableSet()
        s.defenseWinsTotal = o.optInt("defenseWinsTotal", 0)
        // 障碍物（fix7）：旧档无此字段 → 预置少量并从现在起约 2 天生成一次
        val obsArr = o.optJSONArray("obstacles")
        if (obsArr == null) {
            ObstacleEngine.seedInitial(s, System.currentTimeMillis())
        } else {
            for (i in 0 until obsArr.length()) {
                val ob = obsArr.optJSONObject(i) ?: continue
                s.obstacles.add(ObstacleState(
                    uid = ob.optInt("uid", s.nextUid++),
                    type = enumOrDefault(ob.optString("type"), ObstacleType.WEED),
                    gridX = ob.optInt("gridX", 0), gridY = ob.optInt("gridY", 0)
                ))
            }
            // 与建筑重叠的障碍物（异常档）直接移除，不删建筑
            s.obstacles.removeAll { ob ->
                s.buildings.any { b -> b.placed() && GameConfig.rectsOverlap(
                    ob.gridX, ob.gridY, ob.type.footprint, ob.type.footprint,
                    b.gridX, b.gridY, GameConfig.footprintOf(b).first, GameConfig.footprintOf(b).second) }
            }
            s.obstacleNextSpawnAt = o.optLong("obstacleNextSpawnAt", 0L)
        }
        // fix8：保护盾 / 产出暂存镜像，旧档缺失取默认值（无盾 / 暂存 0）
        s.shieldUntilAt = o.optLong("shieldUntilAt", 0L)
        s.producerStored = getResources(o.optJSONObject("producerStored"))
        // fix14 v5.0 新字段，旧档缺失取默认值
        s.campaignDailyDate = o.optString("campaignDailyDate", "")
        s.campaignRepeatToday = o.optInt("campaignRepeatToday", 0).coerceAtLeast(0)
        s.waveFirstWinFestivals = getStringList(o.optJSONArray("waveFirstWinFestivals")).toMutableSet()
        s.historicalMaxHall = o.optInt("historicalMaxHall", 1).coerceIn(1, 15)
        s.restartProtectionUntilAt = o.optLong("restartProtectionUntilAt", 0L)
        // uid 防撞：nextUid 必须大于所有已有建筑/障碍物 uid
        val maxUid = (s.buildings.map { it.uid } + s.obstacles.map { it.uid }).maxOrNull() ?: 0
        if (s.nextUid <= maxUid) s.nextUid = maxUid + 1
        // 兼容旧档：补齐缺失的异兽条目（含新增祸斗/麒麟）
        for (t in BeastType.entries) s.beast(t)
        return s
    }

    private fun migrate(o: JSONObject) {
        // 预留：SAVE_VERSION 升级时按 o.getInt("version") 逐级迁移
    }

    private fun putResources(r: Resources) = JSONObject().apply {
        put("jade", r.jade); put("wood", r.wood); put("dew", r.dew)
    }

    private fun getResources(o: JSONObject?): Resources {
        if (o == null) return Resources.ZERO
        // fix12 删仙晶：旧档 crystal 字段直接忽略，不崩
        return Resources(o.optInt("jade", 0), o.optInt("wood", 0), o.optInt("dew", 0))
    }

    private fun getIntList(a: JSONArray?): List<Int> {
        if (a == null) return emptyList()
        return (0 until a.length()).map { a.optInt(it) }
    }

    private fun getStringList(a: JSONArray?): List<String> {
        if (a == null) return emptyList()
        return (0 until a.length()).map { a.optString(it) }
    }

    private inline fun <reified E : Enum<E>> enumOrDefault(name: String?, def: E): E =
        if (name.isNullOrEmpty()) def else E::class.java.enumConstants?.firstOrNull { it.name == name } ?: def

    private inline fun <reified E : Enum<E>> enumOrNull(name: String?): E? =
        if (name.isNullOrEmpty()) null else E::class.java.enumConstants?.firstOrNull { it.name == name }
}

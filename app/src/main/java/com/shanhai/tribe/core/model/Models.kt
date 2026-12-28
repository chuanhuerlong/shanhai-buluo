package com.shanhai.tribe.core.model

/** 资源类型：灵木(建造) / 灵露(练兵养成) / 灵玉(高阶材料)。fix12 删除仙晶，加速改收对应耗材×10 */
enum class ResourceType(val label: String) {
    JADE("灵玉"), WOOD("灵木"), DEW("灵露")
}

data class Resources(
    val jade: Int = 0,
    val wood: Int = 0,
    val dew: Int = 0
) {
    operator fun plus(o: Resources) =
        Resources(jade + o.jade, wood + o.wood, dew + o.dew)
    operator fun minus(o: Resources) =
        Resources(jade - o.jade, wood - o.wood, dew - o.dew)
    operator fun times(k: Float) =
        Resources((jade * k).toInt(), (wood * k).toInt(), (dew * k).toInt())
    /** 整数倍（fix12 加速耗材×10，精确不截断） */
    operator fun times(k: Int) =
        Resources(jade * k, wood * k, dew * k)

    fun get(t: ResourceType) = when (t) {
        ResourceType.JADE -> jade
        ResourceType.WOOD -> wood
        ResourceType.DEW -> dew
    }

    fun with(t: ResourceType, v: Int) = when (t) {
        ResourceType.JADE -> copy(jade = v)
        ResourceType.WOOD -> copy(wood = v)
        ResourceType.DEW -> copy(dew = v)
    }

    fun canAfford(c: Resources) =
        jade >= c.jade && wood >= c.wood && dew >= c.dew

    fun capAt(cap: Resources) =
        Resources(minOf(jade, cap.jade), minOf(wood, cap.wood), minOf(dew, cap.dew))

    /**
     * 只封顶增量、不没收超容量存量（fix8）：当前已超容量（如初始灵玉
     * 1500 > 基础容量 400、旧档库存）时原样保留，增量不再叠加；
     * 未超容量时最多涨到容量上限。
     */
    fun addCapped(gain: Resources, cap: Resources): Resources {
        fun one(cur: Int, add: Int, capEach: Int) =
            if (cur >= capEach) cur else minOf(capEach, cur + add)
        return Resources(
            one(jade, gain.jade, cap.jade),
            one(wood, gain.wood, cap.wood),
            one(dew, gain.dew, cap.dew)
        )
    }

    companion object {
        val ZERO = Resources()
    }
}

/** 异兽兵种 */
enum class BeastType { NINE_TAIL_FOX, QIONGQI, TAOTIE, XUANWU, YINGLONG, ZHUQUE, ZHULONG, BAIZE, HUODAO, QILIN }

/** 技能类型 */
enum class SkillType { LIFESTEAL, BERSERK, DEVOUR, SHIELD, HEAL, BURN, PIERCE, AURA, SELF_DESTRUCT, HOLY }

/** 建筑类型：大殿/资源/兵营/祭坛/防御塔 */
enum class BuildingType { TOWN_HALL, JADE_MINE, WOOD_LODGE, DEW_SPRING, BEAST_NEST, ALTAR, BEAST_CAMP, QINGLUAN_TOWER, LEI_DRUM, XUANWU_CANNON, DEW_STORAGE, WOOD_STORAGE, JADE_STORAGE, HANYU_TOWER, YONG_CAMP, CHIZHANG_DING, LINGYUN_DISK, WALL, WORKER_HUT }

/** 基地建筑实例（60×60 等距网格摆放） */
data class BuildingState(
    val uid: Int,
    val type: BuildingType,
    var level: Int = 1,
    /** 旧版横排槽位，仅存档迁移用，新版恒为 -1 */
    val slot: Int = -1,
    /** 网格左上格坐标（-1 表示未摆放） */
    var gridX: Int = -1,
    var gridY: Int = -1,
    /** 占格宽×高（存档冗余，避免日后 footprint 表变动导致旧档错位） */
    var footprintW: Int = 0,
    var footprintH: Int = 0,
    /** 建造/升级开始时间戳，0 表示已完成 */
    var buildStartAt: Long = 0L,
    /** 建造/升级总时长(毫秒)，用于显示进度 */
    var buildDurationMs: Long = 0L,
    /** 防御塔 15 级分支：0 未选 / 1=A / 2=B（总案 6.2） */
    var branch: Int = 0,
    /** 上次分支切换真实时间戳（v2.0：切换耗木 3000 + 12 小时冷却；0=从未切换，首次选择免费） */
    var branchSwitchAt: Long = 0L,
    // ---- 运行期表现字段：不落盘 ----
    /** 受击闪白/抖动 0..1，受击置 1 后由帧循环衰减 */
    var hitFlash: Float = 0f,
    /** 建造/升级完成时刻，驱动一次性 pop 动画（0 表示无） */
    var popStartAt: Long = 0L
) {
    fun placed() = gridX >= 0 && gridY >= 0
}

/** 训练队列条目 */
data class TrainingItem(
    val type: BeastType,
    val finishAt: Long,
    val durationMs: Long
)

/** 异兽养成状态（等级/星级/库存），数值成长见 GameConfig */
data class BeastState(
    val type: BeastType,
    var level: Int = 1,
    var stars: Int = 1,
    var count: Int = 0,
    /** 升级开始时间戳，0 表示空闲 */
    var upgradeStartAt: Long = 0L,
    var upgradeDurationMs: Long = 0L,
    /** true 表示当前 upgradeStartAt 计时是进化（星级+1、等级不重置），false 为升级 */
    var evolving: Boolean = false
)

/** 重开保留的待放置建筑（随机保留 20%，等级保留，免费放置） */
/** 基地障碍物类型：杂草/树木/石块（实体占格，阻挡建筑放置与移动落点） */
enum class ObstacleType(val label: String, val footprint: Int, val clearWood: Int) {
    WEED("杂草", 1, 20), TREE("树木", 2, 50), ROCK("石块", 2, 80)
}

/** 障碍物实例（建筑区内随机生成，点选花少量灵木铲除） */
data class ObstacleState(
    val uid: Int,
    val type: ObstacleType,
    var gridX: Int,
    var gridY: Int
)

/** 重开保留的待放置建筑（随机保留 20%，等级保留，免费放置） */
data class PendingBuilding(
    val type: BuildingType,
    val level: Int
)

/** 玩家全局状态（唯一存档根） */
data class PlayerState(
    var resources: Resources = Resources(1500, 1200, 300),
    var nextUid: Int = 1,
    var lastSeenAt: Long = 0L,
    /** 关卡星级：levelId -> 0..3 */
    var levelStars: MutableMap<Int, Int> = mutableMapOf(),
    var dailyDate: String = "",
    var dailyTaskIds: MutableList<String> = mutableListOf(),
    var dailyProgress: MutableMap<String, Int> = mutableMapOf(),
    var dailyClaimed: MutableSet<String> = mutableSetOf(),
    var achievements: MutableSet<String> = mutableSetOf(),
    var buildings: MutableList<BuildingState> = mutableListOf(),
    var beasts: MutableList<BeastState> = mutableListOf(),
    var trainingQueue: MutableList<TrainingItem> = mutableListOf(),
    /** 存档基地网格边长（v7 起 60；旧档 40 读档时居中偏移迁移） */
    var gridSize: Int = 60,
    var winsTotal: Int = 0,
    var tasksDoneTotal: Int = 0,
    var upgradesTotal: Int = 0,
    var beastUpgradesTotal: Int = 0,
    var evolutionsTotal: Int = 0,
    var trainedTotal: Int = 0,
    var destroyedTotal: Int = 0,
    var earnedTotal: Resources = Resources.ZERO,
    var soundOn: Boolean = true,
    // ---- 农历时间线 / 防守模式（旧存档缺失时取默认值） ----
    /** 当前年份（第 1 年起） */
    var calendarYear: Int = 1,
    /** 当前天数 1..45（一年压缩为 45 天，第 1 天正月初一） */
    var calendarDay: Int = 1,
    /** 已守住的节日键：year*100+day，0 表示无（兼容旧档，权威记录见 defendedKeys） */
    var lastDefendedKey: Int = 0,
    /** 已守住（或迁移时已过去）的节日键集合 year*100+day，防重复发动 */
    var defendedKeys: MutableSet<Int> = mutableSetOf(),
    /** 已到点未打的兽潮队列（节日键 year*100+day，按日期升序），打开后依次自动发动 */
    var pendingDefenseKeys: MutableList<Int> = mutableListOf(),
    /**
     * 防守进行中标记：正在打的兽潮节日键 year*100+day，0 表示无防守进行中。
     * 防守真正开始（进入防守战）时写入并立即落盘，正常结算（守住/大殿倒重开）后清除再落盘；
     * 下次启动读档发现标记未清除 = 兽潮进行时退出/进程被杀，直接判定防守失败重开
     * （保留 20%，同大殿被摧毁流程，见 DefenseFlow.checkAbandonedDefense）。
     * 切后台同进程返回不判负（标记只在新进程启动读档时判定）。
     * 旧存档无此字段时取默认值 0（未进行）。
     */
    var defenseInProgressKey: Int = 0,
    /** 防守断点保护已用次数（v2.0：切后台/进程被杀暂停保留，限 3 次；超限再中断才判负重开） */
    var defenseBreakpointsUsed: Int = 0,
    /** 双轨时钟尺度已迁移到 v2.0（1 游戏日=2 小时在线）；旧档首次同步按天序号等比换算不跳日 */
    var clockScaleV2: Boolean = false,
    /** 兽潮前 5 分钟弹窗倒计时提示开关（可关闭，v2.0） */
    var omenPopupEnabled: Boolean = true,
    /** 已关闭提示的节日键（同一场不再弹） */
    var omenPopupDismissedKey: Int = 0,
    // ---- 累计在线时钟（1 游戏日 = 6 小时累计前台在线时长，见 DefenseConfig.DAY_ONLINE_MS） ----
    /**
     * 累计前台在线毫秒：日期由 floor(clockOnlineMs / DAY_ONLINE_MS) 推导，
     * 退出/后台暂停不累加。-1 表示旧档（v4 锚点版/v3 手动版）未迁移，
     * DefenseClock 首次同步时按存档当前日期天序号起点初始化。
     */
    var clockOnlineMs: Long = -1L,
    /** 已到达过的最大绝对天序号，防日期回退（如日后调大 DAY_ONLINE_MS） */
    var clockMaxDayIndex: Long = -1L,
    /** 经营产出已结算到的绝对天序号（按在线流逝游戏日结算，封顶见 DefenseConfig） */
    var lastProductionDayIndex: Long = -1L,
    /** T-15 征兆时锁定的兽潮战力预算，0 表示未锁定 */
    var lockedWaveBudget: Float = 0f,
    /** 锁定预算对应的节日 id，空表示未锁定 */
    var lockedWaveFestival: String = "",
    /** 锁定预算对应的节日键 year*100+day，0 表示未锁定 */
    var lockedWaveKey: Int = 0,
    /** 重开保留的待放置建筑 */
    var pendingBuildings: MutableList<PendingBuilding> = mutableListOf(),
    /** 重开保留解锁的异兽兵种 */
    var retainedUnlocks: MutableSet<BeastType> = mutableSetOf(),
    var defenseWinsTotal: Int = 0,
    // ---- 基地障碍物（fix7；旧存档缺失时读档预置少量） ----
    /** 防守战败保护盾到期真实时间戳（总案 2.3：8h/14h 阶梯），0 表示无盾 */
    var shieldUntilAt: Long = 0L,
    /**
     * 产出建筑暂存镜像（总案 2.2 暂存上限封顶）：产出照常直接入 resources，
     * 本字段同步镜像其中「暂存」部分，PVP 掠夺按此 50% 计算（见 GameConfig.lootable）。
     */
    var producerStored: Resources = Resources.ZERO,
    var obstacles: MutableList<ObstacleState> = mutableListOf(),
    /** 下次障碍物生成的真实时间戳（约每 2 天一次，离线到期补生成有上限）；0 表示未初始化 */
    var obstacleNextSpawnAt: Long = 0L,
    // ---- fix14 v5.0 数值（旧存档缺失时取默认值） ----
    /** 战役重复通关每日计数日期（yyyy-MM-dd，真实日历日；与 dailyDate 独立） */
    var campaignDailyDate: String = "",
    /** 今日战役重复通关次数（前 10 次 100% 基础奖励，第 11 次起 50%；首通不计） */
    var campaignRepeatToday: Int = 0,
    /** 已首次击败的兽潮节日 id（中元/除夕首胜额外灵玉只发一次，跨年/重开保留） */
    var waveFirstWinFestivals: MutableSet<String> = mutableSetOf(),
    /** 历史最高大殿等级（重开后异兽有效等级/星级门控与匹配保护口径；只升不降） */
    var historicalMaxHall: Int = 1,
    /** 重开新手保护到期真实时间戳（重开后 12 小时内兽潮不发动、排队等待）；0 表示无 */
    var restartProtectionUntilAt: Long = 0L
) {
    fun beast(type: BeastType): BeastState =
        beasts.firstOrNull { it.type == type } ?: BeastState(type).also { beasts.add(it) }
}

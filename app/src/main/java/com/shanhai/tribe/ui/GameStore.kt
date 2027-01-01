package com.shanhai.tribe.ui

import android.content.Context
import android.os.SystemClock
import android.os.VibrationEffect
import android.os.Vibrator
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.geometry.Offset
import com.shanhai.tribe.core.audio.Audio
import com.shanhai.tribe.core.audio.SoundId
import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.TestMode
import com.shanhai.tribe.core.engine.BattleEngine
import com.shanhai.tribe.core.engine.DefenseEngine
import com.shanhai.tribe.core.engine.DefenseClock
import com.shanhai.tribe.core.engine.DefenseFlow
import com.shanhai.tribe.core.engine.EconomyEngine
import com.shanhai.tribe.core.engine.ObstacleEngine
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager
import com.shanhai.tribe.ui.component.gapStr

enum class Screen { BASE, CAMPAIGN, TASKS, BATTLE, DEFENSE }

/**
 * 建造放置模式：选中建筑类型 + 预览格位（左上格）；pendingIndex>=0 表示
 * 放置重开保留建筑。dirX/dirY 为城墙连续放置方向记忆（fix16）：拖预览
 * 拐弯即更新，放下一段后下一段沿该方向续放，不再固定东向。
 */
data class PlaceState(
    val type: BuildingType,
    val gx: Int,
    val gy: Int,
    val pendingIndex: Int = -1,
    val dirX: Int = 1,
    val dirY: Int = 0
)

/** 长按移动模式：uid + 原位 + 当前预览位；revertAt>0 表示回弹动画中 */
data class MoveState(
    val uid: Int,
    val fromGX: Int,
    val fromGY: Int,
    val curGX: Int,
    val curGY: Int,
    val revertFromGX: Int = 0,
    val revertFromGY: Int = 0,
    val revertAt: Long = 0L
)

/** 全局状态层：持有存档状态、战斗实例与导航，UI 的唯一数据源 */
class GameStore(private val context: Context) {

    var state by mutableStateOf(PlayerState())
        private set
    var screen by mutableStateOf(Screen.BASE)
    var battle by mutableStateOf<BattleEngine?>(null)
        private set
    var battleLevelId by mutableStateOf(1)
        private set
    /** 防守战实例（节日兽潮） */
    var defense by mutableStateOf<DefenseEngine?>(null)
        private set
    var defenseSpeed by mutableStateOf(1f)
    /** 防守结算是否已应用（守住奖励/建筑移除只应用一次） */
    private var defenseSettled = false
    /** 正在打的防守战节日键（0 表示无）；时钟同步时排除，防止重复排队 */
    private var activeDefenseKey = 0
    /** 最终征兆进行中的兽潮（发动前 15 秒：地震 2 秒 → 正常画面 → 过场视频），无则 null */
    var finalOmenInst by mutableStateOf<DefenseClock.FestivalInstance?>(null)
        private set
    /** 最终征兆剩余秒数（15→0，逐帧递减，overlay 按此判地震/视频段） */
    var finalOmenLeftSec by mutableStateOf(0f)
    /**
     * S21 中元暗黑持续：0 无 / 1 征兆+防守全程保持（刀山火海）/
     * 2 防守成功后渐退。失败不退、重开新局清零（现有流程）。
     */
    var zhongyuanDark by mutableStateOf(0)
    var zhongyuanRetreatSec by mutableStateOf(0f)
        private set
    /** 是否在前台（Activity onResume/onPause 驱动）；前台才累加在线时长 */
    private var foreground = false
    /** 上次累加在线时长的单调时钟时刻（elapsedRealtime，不受系统时钟影响） */
    private var lastOnlineElapsedMs = 0L
    /** 战斗暂停 / 倍速（1x / 2x） */
    var battlePaused by mutableStateOf(false)
    var battleSpeed by mutableStateOf(1f)
    /** 任务页初始标签：0 每日任务 / 1 成就 */
    var taskTab by mutableIntStateOf(0)
    var toast by mutableStateOf("")
    /**
     * 启动判负提示（兽潮进行时退出 → 防守失败重开）：进入主界面前判定完成，
     * AppRoot 以需手动关闭的面板展示（不自动消失、不写倒计时）。
     */
    var startupNotice by mutableStateOf("")
        private set
    /** 建造放置模式（底部菜单点选建筑后进入） */
    var place by mutableStateOf<PlaceState?>(null)
    /** 长按移动模式（拖动已摆放建筑） */
    var move by mutableStateOf<MoveState?>(null)
    var selectedBuildingUid by mutableStateOf<Int?>(null)
    /** 选中障碍物 uid（点选后右下出现铲除按钮） */
    var selectedObstacleUid by mutableStateOf<Int?>(null)
    /** 基地相机（世界空间缩放/平移，HUD 不随其变换） */
    var camZoom by mutableStateOf(0.9f)
    var camPan by mutableStateOf(Offset.Zero)
    /** 每帧自增，驱动进度条等逐帧 UI */
    var frame by mutableStateOf(0L)
        private set
    /** 战斗特效事件（飘字等），UI 每帧消费 */
    var battleFx by mutableStateOf<List<BattleEngine.BattleEvent>>(emptyList())
        private set

    private var lastEco = 0L
    private var lastSave = 0L


    init {
        // 测试版判定：applicationId 带 .test 后缀（正式版恒 false，存档亦独立）
        TestMode.enabled = context.packageName.endsWith(".test")
        state = SaveManager.load(context)
        // 兽潮进行时退出判负：新进程启动读档、进入主界面前先判定——
        // 存档中「防守进行中」标记未清除 = 上次在兽潮中退出/进程被杀，
        // 直接判定防守失败重开（保留 20%，同大殿被摧毁流程），不再补打该场；
        // 队列中尚未开始的兽潮随重开清空（现有重开逻辑）。无标记正常进入。
        // 切后台同进程返回不走这里（store 实例保留，见 MainActivity），防守继续。
        val abandoned = DefenseFlow.checkAbandonedDefense(state, seed = System.currentTimeMillis())
        if (abandoned != null) {
            state = abandoned.restartState
            startupNotice = abandoned.message
        }
        val now = System.currentTimeMillis()
        // 退出期间时间暂停：剔除离线间隔（小时产出不累计、建造/训练计时冻结），
        // 防守时钟只同步不累加——日期停在退出处，退出瞬间已排队的兽潮立即发动。
        EconomyEngine.onResume(state, now)
        EconomyEngine.tick(state, now)
        // 障碍物按真实时间约 2 天生成一次（离线到期补生成有上限）
        ObstacleEngine.spawnDue(state, now)
        DefenseClock.sync(state)
        lastOnlineElapsedMs = SystemClock.elapsedRealtime()
        saveNow()
        maybeLaunchDefense()
    }

    /**
     * Activity onResume：回到前台，重置在线累加基准（后台时长不计入），队列兽潮立即发动。
     * 切后台同进程返回不判负：防守战实例与进行中标记都在，回来继续打；
     * 判负只发生在新进程启动读档（init 的 checkAbandonedDefense）。
     */
    fun onForeground() {
        if (foreground) return
        foreground = true
        lastOnlineElapsedMs = SystemClock.elapsedRealtime()
        EconomyEngine.onResume(state, System.currentTimeMillis())
        if (ObstacleEngine.spawnDue(state, System.currentTimeMillis()) > 0) saveNow()
        DefenseClock.sync(state, activeDefenseKey)
        maybeLaunchDefense()
    }

    /**
     * Activity onPause：切后台/退出，累加到暂停瞬间、产出结算到暂停瞬间并落盘。
     * 之后时钟冻结；进程被杀时靠前台每 5 秒定时落盘兜底，累计在线时长最多丢约 6 秒
     * （5 秒落盘间隔 + 不足 1 秒的未累加余量）。
     * 防守进行中切后台：标记随落盘保留在存档中——同进程返回继续打不判负，
     * 进程被杀/退出后重进则启动读档发现标记判负重开。
     */
    fun onBackground() {
        if (foreground) {
            accumulateOnline()
            foreground = false
            EconomyEngine.onPause(state, System.currentTimeMillis())
        }
        saveNow()
    }

    /** 当前累计在线毫秒（含本秒未累加的前台余量） */
    fun currentOnlineMs(): Long {
        val base = state.clockOnlineMs.coerceAtLeast(0L)
        if (!foreground) return base
        return base + (SystemClock.elapsedRealtime() - lastOnlineElapsedMs).coerceAtLeast(0L)
    }

    /** 把自上次累加以来的前台时长喂给防守时钟（不发动兽潮） */
    private fun accumulateOnline(): DefenseClock.SyncResult {
        val elapsed = SystemClock.elapsedRealtime()
        val delta = (elapsed - lastOnlineElapsedMs).coerceAtLeast(0L)
        lastOnlineElapsedMs = elapsed
        return DefenseClock.advance(state, delta, activeDefenseKey)
    }

    /**
     * 时钟推进（前台每秒）：累加在线时长、日期推导、产出结算、到期兽潮排队。
     * 到点无论在哪个页面直接发动；
     * 战役战斗中/防守战中则排队，结算后立即发动。后台不调用，时钟暂停。
     */
    private fun clockTick() {
        if (!foreground) return
        if (SystemClock.elapsedRealtime() - lastOnlineElapsedMs < 1000) return
        val sync = accumulateOnline()
        if (sync.dayChanged || sync.newlyQueued.isNotEmpty() || sync.elapsedDays > 0) saveNow()
        maybeLaunchDefense()
    }

    /** 队列非空且不在战役/防守战斗中时，进入最终征兆（15 秒动画后自动开打，不弹确认、无开始按钮） */
    private fun maybeLaunchDefense() {
        if (defense != null || battle != null || screen == Screen.BATTLE || finalOmenInst != null) return
        // v5.0 重开 12 小时新手保护期内兽潮不发动（排队等待，保护结束后再打）
        if (System.currentTimeMillis() < state.restartProtectionUntilAt) return
        val inst = DefenseClock.peekQueue(state) ?: return
        beginFinalOmen(inst)
    }

    /**
     * 最终征兆（发动前 15 秒）：先地震抖屏 2 秒，之后正常基地画面，
     * 最后播放该节日过场视频（无视频则等待），结束自动发动防守、无开始按钮。
     * 预算在此刻锁定，征兆期间拆塔/派兵不减压。
     */
    private fun beginFinalOmen(inst: DefenseClock.FestivalInstance) {
        DefenseClock.lockBudget(state, inst)
        // S18 转场节日（中元）：基地参与转场，征兆开始切回基地画面保证连续
        if (com.shanhai.tribe.ui.defense.FestivalEnvironment.configFor(inst.festival.id) != null &&
            screen != Screen.BASE
        ) goto(Screen.BASE)
        finalOmenInst = inst
        finalOmenLeftSec = DefenseConfig.FINAL_OMEN_MS / 1000f
        // S21：中元征兆起背景黑化刀山火海，防守全程保持至成功后渐退
        if (com.shanhai.tribe.ui.defense.FestivalEnvironment.configFor(inst.festival.id) != null) {
            zhongyuanDark = 1; zhongyuanRetreatSec = 0f
        }
        showToast(if (com.shanhai.tribe.ui.defense.FestivalEnvironment.configFor(inst.festival.id) != null) "${inst.festival.name}兽潮将至 · 鬼门将开" else "${inst.festival.name}兽潮将至！")
        Audio.manager.play(SoundId.CLICK)
    }

    /** 每帧调用：战斗模拟 + 经济推进 + 定时存档 */
    fun frameTick(dtSec: Float) {
        frame += 1
        // S21：防守成功后暗黑渐退（基地/防守结算画面同步溶解回正常山海）
        if (zhongyuanDark == 2) {
            zhongyuanRetreatSec += dtSec.coerceAtMost(0.1f)
            if (zhongyuanRetreatSec >=
                com.shanhai.tribe.ui.defense.FestivalEnvironment.RETREAT_SEC) {
                zhongyuanDark = 0; zhongyuanRetreatSec = 0f
            }
        }
        // 最终征兆 15 秒（地震 2 秒 → 正常画面 → 过场视频）结束后自动开打，不得秒开
        finalOmenInst?.let { inst ->
            finalOmenLeftSec -= dtSec.coerceAtMost(0.1f) // 卡顿/切后台不跳过征兆
            if (finalOmenLeftSec <= 0f) {
                finalOmenInst = null
                startDefense(inst)
            }
        }
        val now = System.currentTimeMillis()
        clockTick()
        battle?.let { b ->
            if (!battlePaused) b.tick(dtSec * battleSpeed)
            drainBattleEvents(b)
        }
        defense?.let { d ->
            d.tick(dtSec * defenseSpeed)
            drainDefenseEvents(d)
            val r = d.result
            // 守住或失败但大殿未毁（35% 奖励）都结算；大殿归零走重开
            if (r != null && (r.won || r.hallAlive) && !defenseSettled) {
                defenseSettled = true
                // 守住结算：applyVictory 内清除进行中标记，随即落盘，之后退出不判负。
                // 大殿倒不在此清标记——重开新局落盘时才清除，结算画面退出仍判负。
                DefenseFlow.applyVictory(state, r, activeDefenseKey)
                saveNow()
                // S21：防守成功（守住/大殿未毁）后暗黑才渐退；大殿倒不退走重开
                if (zhongyuanDark == 1) { zhongyuanDark = 2; zhongyuanRetreatSec = 0f }
            }
        }
        if (now - lastEco >= 250) {
            lastEco = now
            // 建造完成音效（BuildDone）：比对 tick 前后的建筑等级，自然完工时补一发音效；
            // 加速路径在 click 处理器内同步完工并已播放，此处 diff 不会重复触发
            val lvlBefore = state.buildings.associate { it.uid to it.level }
            EconomyEngine.tick(state, now)
            for (b in state.buildings) {
                val prev = lvlBefore[b.uid] ?: continue
                if (b.level > prev) Audio.manager.play(if (prev == 0) SoundId.BUILD else SoundId.UPGRADE)
            }
            if (now - lastSave >= 5000) saveNow()
        }
        // 基地建筑受击抖动衰减（与战斗单位同节奏 4/s；基地暂无受击源，字段预留）
        for (b in state.buildings) {
            if (b.hitFlash > 0f) b.hitFlash = (b.hitFlash - dtSec * 4f).coerceAtLeast(0f)
        }
        // 移动回弹动画结束：清空移动状态（恢复相机手势）
        move?.let { m -> if (m.revertAt > 0L && now - m.revertAt >= GameConfig.MOVE_REVERT_MS) move = null }
    }

    private fun drainBattleEvents(b: BattleEngine) {
        if (b.events.isEmpty()) return
        val list = b.events.toList()
        b.events.clear()
        battleFx = list
        for (e in list) {
            when (e.kind) {
                BattleEngine.EventKind.HIT_UNIT -> {
                    Audio.manager.play(SoundId.HIT_UNIT)
                    // 受击闪白（表现层）：置 1 后由 Unit.tick 自身衰减
                    if (e.unitId >= 0) b.units.firstOrNull { it.id == e.unitId }?.hitFlash = 1f
                }
                BattleEngine.EventKind.HIT_BUILDING -> {
                    Audio.manager.play(SoundId.HIT_BUILDING)
                    b.buildings.firstOrNull { it.id == e.buildingId }?.hitFlash = 1f
                }
                BattleEngine.EventKind.BUILDING_DESTROYED -> Audio.manager.play(SoundId.EXPLODE)
                BattleEngine.EventKind.HEAL, BattleEngine.EventKind.SHIELD -> Audio.manager.play(SoundId.HEAL)
                BattleEngine.EventKind.WIN -> Audio.manager.play(SoundId.WIN)
                BattleEngine.EventKind.LOSE -> Audio.manager.play(SoundId.LOSE)
                BattleEngine.EventKind.DEPLOY -> Audio.manager.play(SoundId.DEPLOY)
                else -> {}
            }
        }
    }

    fun saveNow() {
        SaveManager.save(context, state)
        lastSave = System.currentTimeMillis()
    }

    fun showToast(msg: String) {
        toast = msg
    }

    fun dismissStartupNotice() {
        startupNotice = ""
    }

    fun goto(s: Screen) {
        Audio.manager.play(SoundId.CLICK)
        screen = s
        place = null
        move = null
        selectedBuildingUid = null
    }

    fun startBattle(levelId: Int) {
        battle = BattleEngine(GameConfig.levelConfig(levelId), state)
        battleLevelId = levelId
        battlePaused = false
        battleSpeed = 1f
        screen = Screen.BATTLE
    }

    fun leaveBattle() {
        battle = null
        battlePaused = false
        battleSpeed = 1f
        saveNow()
        screen = Screen.CAMPAIGN
        // 战役期间到点的兽潮已排队，结算离开后立即发动
        maybeLaunchDefense()
    }

    // ---------------- 防守模式 / 累计在线农历时间线 ----------------

    /** 到点自动发动一场兽潮：预算优先用征兆开始时锁定值 */
    private fun startDefense(inst: DefenseClock.FestivalInstance) {
        state.pendingDefenseKeys.remove(inst.key)
        activeDefenseKey = inst.key
        // 防守真正开始：写入「防守进行中」标记并随下方 saveNow 立即落盘（不能只存内存）；
        // 兽潮进行时退出/进程被杀，下次启动读档发现标记即判负重开，不再补打
        DefenseFlow.markDefenseStarted(state, inst.key)
        val budget = DefenseClock.budgetFor(state, inst)
        defense = DefenseEngine(state, inst.festival, budget, festivalYear = inst.year).also { it.start() } // 自动开打，无开始防守按钮
        defenseSettled = false
        defenseSpeed = 1f
        place = null
        move = null
        selectedBuildingUid = null
        screen = Screen.DEFENSE
        saveNow()
        showToast("${inst.festival.name}兽潮来袭！")
        Audio.manager.play(SoundId.CLICK)
    }

    fun deployGuard(type: BeastType, gx: Int, gy: Int): Boolean {
        val d = defense ?: return false
        return if (d.deployGuard(type, gx, gy)) {
            Audio.manager.play(SoundId.DEPLOY)
            true
        } else {
            when {
                state.beast(type).count <= 0 ->
                    showToast("兽营里没有${GameConfig.beastConfig(type).name}，先去异兽巢训练")
                d.isDeployBlocked(gx, gy) -> showToast("建筑占位上无法部署")
                else -> showToast("统御值不足（${d.commandUsed()}/${d.commandCap}）")
            }
            false
        }
    }

    private fun drainDefenseEvents(d: DefenseEngine) {
        if (d.events.isEmpty()) return
        val list = d.events.toList()
        d.events.clear()
        for (e in list) {
            when (e.kind) {
                DefenseEngine.EventKind.BUILDING_DESTROYED -> Audio.manager.play(SoundId.EXPLODE)
                DefenseEngine.EventKind.WIN -> Audio.manager.play(SoundId.WIN)
                DefenseEngine.EventKind.LOSE -> Audio.manager.play(SoundId.LOSE)
                else -> {}
            }
        }
    }

    /** 守住后离开（结算已在 frameTick 应用）；队列还有兽潮则立即连打下一场 */
    fun leaveDefense() {
        defense = null
        activeDefenseKey = 0
        accumulateOnline()
        saveNow()
        screen = Screen.BASE
        maybeLaunchDefense()
    }

    /**
     * 防守失败（大殿被摧毁）：按 20% 折算重开新局。
     * 重开新局标记为 0，随 saveNow 落盘清除——这是大殿倒的标记清除点。
     */
    fun restartAfterDefeat() {
        val now = System.currentTimeMillis()
        // 累计在线时长清零、第 1 年正月初一；在线累加基准同步重置
        state = DefenseFlow.buildRestartState(state, seed = now)
        defense = null
        defenseSettled = false
        activeDefenseKey = 0
        finalOmenInst = null
        zhongyuanDark = 0; zhongyuanRetreatSec = 0f // S21 重开新局恢复正常山海
        lastOnlineElapsedMs = SystemClock.elapsedRealtime()
        place = null
        move = null
        selectedBuildingUid = null
        saveNow()
        screen = Screen.BASE
        showToast("新局开始：保留了上一局 20% 的家底")
    }

    fun deploy(type: BeastType, gx: Int, gy: Int): Boolean {
        val b = battle ?: return false
        return if (b.deploy(type, gx, gy)) {
            true
        } else {
            if (state.beast(type).count <= 0) showToast("兽营里没有可部署的${GameConfig.beastConfig(type).name}")
            else if (b.started) showToast("战斗已经开始")
            else if (b.isDeployBlocked(gx, gy)) showToast("建筑占位及周围 1 格为红区，无法部署")
            else showToast("灵露不足")
            false
        }
    }

    // ---------------- 基地 ----------------

    /** 点选建造菜单卡片：进入放置模式，预览落在岛中心附近首个可放空位 */
    fun startPlace(type: BuildingType) {
        val (gx, gy) = EconomyEngine.placeableSpot(state, type)
        place = PlaceState(type, gx, gy)
        selectedBuildingUid = null
        move = null
        Audio.manager.play(SoundId.CLICK)
    }

    fun movePlaceTo(gx: Int, gy: Int) {
        val p = place ?: return
        // fix16 城墙方向记忆：拖/点预览换格时按位移主轴更新放置方向，
        // 拐弯后连续放置顺着新方向续放（见 confirmPlace）
        val (dirX, dirY) = if (p.type == BuildingType.WALL && p.pendingIndex == -1) {
            EconomyEngine.wallDirection(p.gx, p.gy, gx, gy, p.dirX, p.dirY)
        } else {
            p.dirX to p.dirY
        }
        place = p.copy(gx = gx, gy = gy, dirX = dirX, dirY = dirY)
    }

    /** 放置重开保留建筑：免费、等级保留、立即建成 */
    fun startPlacePending(index: Int) {
        val pb = state.pendingBuildings.getOrNull(index) ?: return
        val (gx, gy) = EconomyEngine.placeableSpot(state, pb.type)
        place = PlaceState(pb.type, gx, gy, pendingIndex = index)
        selectedBuildingUid = null
        move = null
        Audio.manager.play(SoundId.CLICK)
    }

    fun confirmPlace() {
        val p = place ?: return
        if (p.pendingIndex >= 0) {
            val pb = state.pendingBuildings.getOrNull(p.pendingIndex) ?: run { place = null; return }
            if (!EconomyEngine.canPlaceAt(state, pb.type, p.gx, p.gy)) {
                showToast("位置不可用，换个空位")
                return
            }
            val (fw, fh) = GameConfig.footprint(pb.type)
            state.buildings.add(
                com.shanhai.tribe.core.model.BuildingState(
                    uid = state.nextUid++, type = pb.type, level = pb.level,
                    gridX = p.gx, gridY = p.gy, footprintW = fw, footprintH = fh
                )
            )
            state.pendingBuildings.removeAt(p.pendingIndex)
            place = null
            saveNow()
            Audio.manager.play(SoundId.BUILD)
            showToast("${GameConfig.buildingConfig(pb.type).name} Lv.${pb.level} 已放置")
        } else if (build(p.type, p.gx, p.gy) && p.type == BuildingType.WALL) {
            // fix15 城墙连续新建 + fix16 方向记忆：放下一段直接进下一段
            // 放置，预览沿当前放置方向落到相邻可放格（拖预览拐弯后顺
            // 新方向续放，不再固定东向）；资源不足/到达上限/无处可放
            // 才退出并 toast，✕/取消手动退出
            val stop = EconomyEngine.wallContinueStopReason(state)
            val next = if (stop == null) {
                EconomyEngine.nextWallSpot(state, p.gx, p.gy, p.dirX, p.dirY)
            } else null
            if (stop == null && next != null) {
                place = PlaceState(
                    BuildingType.WALL, next.first, next.second,
                    dirX = p.dirX, dirY = p.dirY
                )
            } else {
                place = null
                showToast(stop ?: "附近没有可放城墙的位置，连续放置结束")
            }
        }
    }

    fun cancelPlace() {
        place = null
    }

    /** 长按建筑进入移动模式：震动反馈 */
    fun startMove(uid: Int) {
        val b = state.buildings.firstOrNull { it.uid == uid && it.placed() } ?: return
        move = MoveState(uid, b.gridX, b.gridY, b.gridX, b.gridY)
        selectedBuildingUid = null
        place = null
        Audio.manager.play(SoundId.CLICK)
        (context.getSystemService(Context.VIBRATOR_SERVICE) as? Vibrator)?.vibrate(
            VibrationEffect.createOneShot(30, VibrationEffect.DEFAULT_AMPLITUDE)
        )
    }

    fun moveDragTo(gx: Int, gy: Int) {
        move = move?.copy(curGX = gx, curGY = gy)
    }

    /**
     * 松手落位：位置合法则只改 gridX/gridY 并写存档（等级/施工状态/产出计时等字段不动），
     * 非法则启动回弹动画滑回原位。
     */
    fun dropMove() {
        val m = move ?: return
        val b = state.buildings.firstOrNull { it.uid == m.uid }
        if (b != null && EconomyEngine.canPlaceAt(state, b.type, m.curGX, m.curGY, ignoreUid = b.uid)) {
            b.gridX = m.curGX
            b.gridY = m.curGY
            move = null
            saveNow()
            Audio.manager.play(SoundId.CLICK)
        } else {
            move = m.copy(revertFromGX = m.curGX, revertFromGY = m.curGY, revertAt = System.currentTimeMillis())
        }
    }

    fun cancelMove() {
        val m = move ?: return
        // 已处于回弹动画中则保持原样
        if (m.revertAt == 0L) {
            move = m.copy(revertFromGX = m.curGX, revertFromGY = m.curGY, revertAt = System.currentTimeMillis())
        }
    }

    /** 放置确认建造；成功返回 true。城墙连续放置时不退出放置模式（confirmPlace 接管） */
    fun build(type: BuildingType, gx: Int, gy: Int): Boolean {
        val cfg = GameConfig.buildingConfig(type)
        return if (EconomyEngine.startBuild(state, type, gx, gy, System.currentTimeMillis())) {
            if (type != BuildingType.WALL) {
                place = null
                showToast("开始建造${cfg.name}")
            }
            Audio.manager.play(SoundId.BUILD)
            true
        } else {
            showToast(if (type != BuildingType.WALL && !GameConfig.workerAvailable(state)) "匠人都在施工（${GameConfig.workersBusy(state)}/${GameConfig.workerCap(state)}），等一处完工或升级大殿增员" else "无法建造：资源不足或位置不可用")
            false
        }
    }

    fun upgradeBuilding(uid: Int) {
        if (EconomyEngine.startUpgrade(state, uid, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.UPGRADE)
            showToast("开始升级")
        } else {
            showToast(when {
                !GameConfig.workerAvailable(state) -> "匠人都在施工（${GameConfig.workersBusy(state)}/${GameConfig.workerCap(state)}），等一处完工或升级大殿增员"
                else -> "无法升级：资源不足/正在施工/已达大殿门控上限（非大殿建筑不超过大殿等级）"
            })
        }
    }

    fun accelerateBuild(uid: Int) {
        val b = state.buildings.firstOrNull { it.uid == uid }
        if (EconomyEngine.accelerateBuild(state, uid, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.UPGRADE)
            showToast("加速完成，建造/升级已结束")
        } else if (b != null) {
            val cost = EconomyEngine.buildAccelerateCost(state, b)
            showToast("资源不足，无法加速：还差${gapStr(state.resources, cost)}（加速需该次耗材×10）")
        }
    }

    // ---------------- 养成 ----------------

    fun train(type: BeastType) {
        if (EconomyEngine.startTrain(state, type, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.TRAIN)
            showToast("开始训练${GameConfig.beastConfig(type).name}")
        } else {
            val housing = GameConfig.beastConfig(type).housingSpace
            showToast(when {
                GameConfig.campCapacity(state) <= 0 -> "没有兽营，先建造兽营存放异兽"
                GameConfig.trainingQueuePopulation(state) + housing > GameConfig.trainingQueueCap(state) ->
                    "预队列人口已满（上限 ${GameConfig.trainingQueueCap(state)}=兽营容量），升级兽营扩容"
                else -> "无法训练：未解锁/麒麟限带/灵露不足"
            })
        }
    }

    /** 批量训练：整批入队扣费（v2.0 预队列口径：预队列人口上限=兽营容量/灵露） */
    fun trainBatch(types: List<BeastType>): Boolean {
        return if (EconomyEngine.startTrainBatch(state, types, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.TRAIN)
            showToast("已加入训练队列 ${types.size} 只")
            saveNow()
            true
        } else {
            val batchPop = types.sumOf { GameConfig.beastConfig(it).housingSpace }
            showToast(when {
                GameConfig.campCapacity(state) <= 0 -> "没有兽营，先建造兽营存放异兽"
                GameConfig.trainingQueuePopulation(state) + batchPop > GameConfig.trainingQueueCap(state) ->
                    "预队列人口已满（上限 ${GameConfig.trainingQueueCap(state)}=兽营容量），整批无法入队"
                else -> "无法批量训练：未解锁/麒麟限带/灵露不足"
            })
            false
        }
    }

    /** 铲除选中障碍物（花少量灵木，测试版不扣） */
    fun clearSelectedObstacle() {
        val uid = selectedObstacleUid ?: return
        val ob = state.obstacles.firstOrNull { it.uid == uid } ?: run { selectedObstacleUid = null; return }
        if (ObstacleEngine.clearObstacle(state, uid)) {
            selectedObstacleUid = null
            Audio.manager.play(SoundId.BUILD)
            showToast("已铲除${ob.type.label}")
            saveNow()
        } else {
            showToast("灵木不足，铲除${ob.type.label}需 ${ob.type.clearWood} 灵木")
        }
    }

    /** 加速训练（fix9 整队完成）：费用=队列全部训练耗材（灵露）合计×10（fix12） */
    fun accelerateTrain() {
        if (EconomyEngine.accelerateTraining(state, 0, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.TRAIN)
            showToast("加速完成，整个训练队列已入营")
            saveNow()
        } else {
            val cost = EconomyEngine.trainingQueueAccelerateCost(state)
            showToast("灵露不足，无法加速：还差${gapStr(state.resources, cost)}（加速需整队耗材×10）")
        }
    }

    /**
     * 防御塔分支选择（v5.0 仅 Lv.15 解锁）：首次选择免费；之后每次切换耗灵木
     * [GameConfig.BRANCH_SWITCH_WOOD] 且 12 小时冷却（防星盘减费套利）。
     * 测试版不扣费但仍走冷却提示口径外——测试版直接切换便于验收。
     */
    fun setBranch(uid: Int, branch: Int) {
        val b = state.buildings.firstOrNull { it.uid == uid } ?: return
        if (!GameConfig.isTower(b.type) || b.level < 15 || branch !in 1..2) return
        if (b.branch == branch) return
        val now = System.currentTimeMillis()
        if (b.branch != 0 && !TestMode.enabled) {
            val cdLeft = b.branchSwitchAt + GameConfig.BRANCH_SWITCH_COOLDOWN_MS - now
            if (cdLeft > 0) {
                showToast("分支切换冷却中，还需 ${cdLeft / 3600000}时${(cdLeft % 3600000) / 60000}分")
                return
            }
            if (state.resources.wood < GameConfig.BRANCH_SWITCH_WOOD) {
                showToast("切换分支需灵木 ${GameConfig.BRANCH_SWITCH_WOOD}，当前 ${state.resources.wood}")
                return
            }
            state.resources -= Resources(wood = GameConfig.BRANCH_SWITCH_WOOD)
        }
        b.branch = branch
        if (!TestMode.enabled) b.branchSwitchAt = now
        saveNow()
        Audio.manager.play(SoundId.CLICK)
        val names = GameConfig.branchNames(b.type)
        val label = if (branch == 1) names?.first else names?.second
        showToast("${GameConfig.buildingConfig(b.type).name} 已切换为「${label ?: if (branch == 1) "A" else "B"}」")
    }

    /** 关闭兽潮五分钟征兆提示（只关本场；chief 面板可整体开关） */
    fun dismissOmenPopup(key: Int) {
        state.omenPopupDismissedKey = key
        saveNow()
    }

    fun toggleOmenPopup() {
        state.omenPopupEnabled = !state.omenPopupEnabled
        saveNow()
        showToast(if (state.omenPopupEnabled) "兽潮提前提示已开启" else "兽潮提前提示已关闭")
    }

    fun accelerateBeast(type: BeastType) {
        if (EconomyEngine.accelerateBeastUpgrade(state, type, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.UPGRADE)
            showToast("加速完成，升级已结束")
        } else {
            val cost = EconomyEngine.beastAccelerateCost(state, type)
            showToast("资源不足，无法加速：还差${gapStr(state.resources, cost)}（加速需该次耗材×10）")
        }
    }

    fun upgradeBeast(type: BeastType) {
        if (EconomyEngine.startBeastUpgrade(state, type, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.UPGRADE)
            showToast("开始升级${GameConfig.beastConfig(type).name}")
        } else {
            val busy = EconomyEngine.altarBusyBeast(state)
            showToast(when {
                GameConfig.altarLevel(state) < 1 -> "没有升灵台，先建造升灵台"
                busy != null -> "升灵台正忙：${GameConfig.beastConfig(busy).name}升级/进化中，一次只能进行一种"
                else -> "无法升级（已达当前星级/升灵台等级上限或资源不足）"
            })
        }
    }

    fun evolve(type: BeastType) {
        // 进化不再要求满级：扣费后计时（升灵台任务条显示进度），完成时星级+1
        if (EconomyEngine.evolve(state, type)) {
            Audio.manager.play(SoundId.EVOLVE)
            showToast("开始进化${GameConfig.beastConfig(type).name}，完成后晋升 ${state.beast(type).stars + 1} 星")
            saveNow()
        } else {
            val bs = state.beast(type)
            val busy = EconomyEngine.altarBusyBeast(state)
            showToast(
                if (busy != null) "升灵台正忙：${GameConfig.beastConfig(busy).name}升级/进化中，一次只能进行一种"
                else "进化条件不足：需升灵台 Lv.${GameConfig.evolutionAltarReq(bs.stars)}" +
                    "且资源足够（当前升灵台 Lv.${GameConfig.altarLevel(state)}）"
            )
        }
    }

    // ---------------- 任务 ----------------

    /**
     * 测试版专用：手动触发一场兽潮（最终征兆 15 秒：地震→正常画面→视频，之后自动发动，
     * 走正常防守流程与退出判负）。正式版无入口且此处直接拒绝。
     */
    fun debugTriggerDefense(festivalId: String) {
        if (!TestMode.enabled || defense != null || battle != null || finalOmenInst != null) return
        val festival = DefenseConfig.festivalById(festivalId) ?: return
        val year = state.calendarYear
        val inst = DefenseClock.FestivalInstance(
            festival = festival, year = year,
            key = DefenseClock.defendedKey(year, festival.day),
            dayIndex = DefenseClock.dayIndexOf(year, festival.day),
            triggerOnlineMs = currentOnlineMs()
        )
        beginFinalOmen(inst)
    }

    fun toggleSound() {
        state.soundOn = !state.soundOn
        saveNow()
        showToast(if (state.soundOn) "音效已开启" else "音效已关闭")
    }

    fun claimTask(id: String) {
        val r = EconomyEngine.claimTask(state, id)
        if (r.jade > 0 || r.wood > 0 || r.dew > 0) {
            Audio.manager.play(SoundId.COLLECT)
            showToast("领取奖励：${resStr(r)}")
        }
    }
}

fun resStr(r: Resources) = buildString {
    if (r.jade > 0) append("灵玉${r.jade} ")
    if (r.wood > 0) append("灵木${r.wood} ")
    if (r.dew > 0) append("灵露${r.dew} ")
}.trim()

package com.shanhai.tribe.ui

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.shanhai.tribe.core.audio.Audio
import com.shanhai.tribe.core.audio.SoundId
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.engine.BattleEngine
import com.shanhai.tribe.core.engine.EconomyEngine
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.save.SaveManager

enum class Screen { BASE, CAMPAIGN, BEAST, FORMATION, TASKS, BATTLE }

/** 全局状态层：持有存档状态、战斗实例与导航，UI 的唯一数据源 */
class GameStore(private val context: Context) {

    var state by mutableStateOf(PlayerState())
        private set
    var screen by mutableStateOf(Screen.BASE)
    var battle by mutableStateOf<BattleEngine?>(null)
        private set
    var battleLevelId by mutableStateOf(1)
        private set
    /** 战斗暂停 / 倍速（1x / 2x） */
    var battlePaused by mutableStateOf(false)
    var battleSpeed by mutableStateOf(1f)
    /** 任务页初始标签：0 每日任务 / 1 成就 */
    var taskTab by mutableIntStateOf(0)
    var toast by mutableStateOf("")
    /** 基地建造模式：选中待放置的建筑类型 */
    var buildMode by mutableStateOf<BuildingType?>(null)
    var selectedBuildingUid by mutableStateOf<Int?>(null)
    /** 每帧自增，驱动进度条等逐帧 UI */
    var frame by mutableStateOf(0L)
        private set
    /** 战斗特效事件（飘字等），UI 每帧消费 */
    var battleFx by mutableStateOf<List<BattleEngine.BattleEvent>>(emptyList())
        private set

    private var lastEco = 0L
    private var lastSave = 0L

    init {
        state = SaveManager.load(context)
        EconomyEngine.tick(state, System.currentTimeMillis())
        saveNow()
    }

    /** 每帧调用：战斗模拟 + 经济推进 + 定时存档 */
    fun frameTick(dtSec: Float) {
        frame += 1
        val now = System.currentTimeMillis()
        battle?.let { b ->
            if (!battlePaused) b.tick(dtSec * battleSpeed)
            drainBattleEvents(b)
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
                    // 事件无 buildingId：按 x 匹配受击建筑（建筑 x 唯一）
                    b.buildings.firstOrNull { kotlin.math.abs(it.x - e.x) < 0.5f }?.hitFlash = 1f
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

    fun goto(s: Screen) {
        Audio.manager.play(SoundId.CLICK)
        screen = s
        buildMode = null
        selectedBuildingUid = null
    }

    fun startBattle(levelId: Int) {
        battle = BattleEngine(GameConfig.levelConfig(levelId), state)
        battleLevelId = levelId
        screen = Screen.BATTLE
    }

    fun leaveBattle() {
        battle = null
        battlePaused = false
        battleSpeed = 1f
        saveNow()
        screen = Screen.CAMPAIGN
    }

    fun deploy(type: BeastType, x: Float): Boolean {
        val b = battle ?: return false
        return if (b.deploy(type, x)) {
            true
        } else {
            if (state.beast(type).count <= 0) showToast("没有可部署的${GameConfig.beastConfig(type).name}")
            else showToast("灵露不足")
            false
        }
    }

    // ---------------- 基地 ----------------

    fun build(type: BuildingType, slot: Int) {
        val cfg = GameConfig.buildingConfig(type)
        if (EconomyEngine.startBuild(state, type, slot, System.currentTimeMillis())) {
            buildMode = null
            Audio.manager.play(SoundId.BUILD)
            showToast("开始建造${cfg.name}")
        } else {
            showToast("无法建造：资源不足或位置被占用")
        }
    }

    fun upgradeBuilding(uid: Int) {
        if (EconomyEngine.startUpgrade(state, uid, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.UPGRADE)
            showToast("开始升级")
        } else {
            showToast("无法升级：资源不足或正在施工")
        }
    }

    fun accelerateBuild(uid: Int) {
        if (EconomyEngine.accelerateBuild(state, uid, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.UPGRADE)
            showToast("加速完成，建造/升级已结束")
        } else {
            showToast("灵玉不足，无法加速")
        }
    }

    // ---------------- 养成 ----------------

    fun train(type: BeastType) {
        if (EconomyEngine.startTrain(state, type, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.TRAIN)
            showToast("开始训练${GameConfig.beastConfig(type).name}")
        } else {
            showToast("无法训练：未解锁/队列已满/灵露不足")
        }
    }

    fun accelerateTrain(index: Int) {
        if (EconomyEngine.accelerateTraining(state, index, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.TRAIN)
            showToast("加速完成，训练已结束")
        } else {
            showToast("灵玉不足，无法加速")
        }
    }

    fun accelerateBeast(type: BeastType) {
        if (EconomyEngine.accelerateBeastUpgrade(state, type, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.UPGRADE)
            showToast("加速完成，升级已结束")
        } else {
            showToast("灵玉不足，无法加速")
        }
    }

    fun upgradeBeast(type: BeastType) {
        if (EconomyEngine.startBeastUpgrade(state, type, System.currentTimeMillis())) {
            Audio.manager.play(SoundId.UPGRADE)
            showToast("开始升级${GameConfig.beastConfig(type).name}")
        } else {
            showToast("无法升级")
        }
    }

    fun evolve(type: BeastType) {
        if (EconomyEngine.evolve(state, type)) {
            Audio.manager.play(SoundId.EVOLVE)
            showToast("进化成功！${GameConfig.beastConfig(type).name} 晋升 ${state.beast(type).stars} 星")
        } else {
            showToast("进化条件不足：需满级且祭坛等级足够")
        }
    }

    /**
     * 阵型指派规则（见 README）：
     * - 同兵种全局最多占 1 格：若 type 已在其他槽位，先清空原槽位；
     * - 目标槽位已占用时交换：拖拽源是槽位 → 两者互换；来源是列表 → 原占用者退回未指派。
     */
    fun assignFormation(target: Int, type: BeastType?) {
        if (type == null) {
            state.formation[target] = null
            return
        }
        val cur = state.formation.indexOf(type)
        if (cur == target) return
        val displaced = state.formation[target]
        if (cur >= 0) state.formation[cur] = displaced
        state.formation[target] = type
        Audio.manager.play(SoundId.CLICK)
    }

    // ---------------- 任务 ----------------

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
    if (r.dew > 0) append("灵露${r.dew}")
}.trim()

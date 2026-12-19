package com.shanhai.tribe.core.engine

import android.util.Log
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.GameConfig.LevelConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.SlotRole
import kotlin.math.abs

/**
 * 横版战斗模拟：玩家在左侧部署区部署异兽，异兽向右推进攻击敌方建筑，
 * 敌方防御塔反击。摧毁敌方大殿即胜利。纯逻辑固定时间步，UI 驱动 [tick]。
 */
class BattleEngine(
    val level: LevelConfig,
    private val state: PlayerState
) {
    // ---------------- 实体 ----------------

    /** 表现层状态机（不参与任何数值/胜负计算） */
    enum class UnitState { Spawn, March, Engage, Windup, Hit, Recover, Dead }

    class Unit(
        val id: Int,
        val type: BeastType,
        var x: Float,
        var y: Float,
        var hp: Float,
        val maxHp: Float,
        var shield: Float = 0f,
        val atk: Float,
        val interval: Float,
        var cooldown: Float = 0f,
        val speed: Float,
        val range: Float,
        val flying: Boolean,
        var skillCd: Float,
        val burnDps: Float = 0f
    ) {
        var burnLeft = 0f
        var dead = false
        var targetId: Int = -1
        // ---- 表现层字段：仅服务渲染/动画，不落盘 ----
        /** 朝向：1 右 / -1 左，由移动方向推导 */
        var facing: Int = 1
        var state: UnitState = UnitState.Spawn
        /** 当前状态已持续时间（秒） */
        var stateTime: Float = 0f
        /** 攻击动画进度 0→1，由攻击间隔驱动 */
        var attackAnimT: Float = 0f
        /** 受击闪白 0→1，受击置 1 后由 [tick] 衰减 */
        var hitFlash: Float = 0f

        fun tick(dt: Float) {
            stateTime += dt
            if (hitFlash > 0f) hitFlash = (hitFlash - dt * 4f).coerceAtLeast(0f)
        }

        fun switchState(next: UnitState) {
            if (next != state) {
                Log.d("ShanHai", "Unit#$id $type: $state -> $next")
                state = next
                stateTime = 0f
            }
        }
    }

    class Building(
        val id: Int,
        val type: com.shanhai.tribe.core.model.BuildingType,
        val x: Float,
        val y: Float,
        var hp: Float,
        val maxHp: Float,
        val damage: Float,
        val interval: Float,
        var cooldown: Float,
        val range: Float,
        val splash: Float
    ) {
        var burnLeft = 0f
        var burnDps = 0f
        var dead = false
        /** 受击闪白/抖动 0→1，受击置 1 后由 [tick] 衰减（4/s） */
        var hitFlash = 0f
    }

    class Projectile(
        val id: Int,
        var x: Float,
        val y: Float,
        val targetId: Int,
        val damage: Float,
        val speed: Float,
        val splash: Float,
        val fromUnit: Boolean
    ) {
        var dead = false
    }

    enum class EventKind { DEPLOY, HIT_BUILDING, HIT_UNIT, BUILDING_DESTROYED, UNIT_DIED, HEAL, SHIELD, BURN, WIN, LOSE }

    data class BattleEvent(
        val kind: EventKind,
        val x: Float,
        val y: Float,
        val value: Float = 0f,
        /** 关联单位 id（如 HIT_UNIT 的受击者），无关联为 -1 */
        val unitId: Int = -1
    )

    data class BattleResult(
        val won: Boolean,
        val stars: Int,
        val destroyed: Int,
        val reward: Resources,
        val deployed: Int,
        val lost: Int,
        val timeLeft: Float
    )

    // ---------------- 状态 ----------------
    val units = mutableListOf<Unit>()
    val buildings = mutableListOf<Building>()
    val projectiles = mutableListOf<Projectile>()
    val events = mutableListOf<BattleEvent>()
    var timeLeft = level.timeLimitSec.toFloat()
    var dew = 120f
    var deployedCount = 0
    var lostCount = 0
    var destroyedCount = 0
    var result: BattleResult? = null
    private var nextId = 1

    init {
        for (spawn in level.spawns) {
            val cfg = GameConfig.buildingConfig(spawn.type)
            val hp = cfg.hp[spawn.level - 1] * level.enemyHpMul
            val isTower = spawn.type != com.shanhai.tribe.core.model.BuildingType.TOWN_HALL
            buildings.add(Building(
                id = nextId++, type = spawn.type, x = spawn.x,
                y = GameConfig.BATTLE_GROUND - 95f,
                hp = hp, maxHp = hp,
                damage = if (isTower) cfg.damage[spawn.level - 1].toFloat() else 0f,
                interval = cfg.atkInterval, cooldown = if (isTower) 1.2f else 0f,
                range = cfg.range, splash = cfg.splash
            ))
        }
    }

    // ---------------- 部署 ----------------

    private fun formationBonus(): Map<BeastType, GameConfig.FormationSlot> {
        val map = mutableMapOf<BeastType, GameConfig.FormationSlot>()
        state.formation.forEachIndexed { i, type ->
            if (type != null && type !in map) map[type] = GameConfig.FORMATION_SLOTS[i]
        }
        return map
    }

    fun deployableTypes(): List<BeastType> = BeastType.entries.filter { canDeploy(it) }

    /**
     * 出生 y 分道：按阵型职责偏移（先锋前/底 +16，后阵后/顶 -16，中坚 0），
     * 仅表现层分道；战斗数值（目标选择/弹道/溅射）全部基于 x，不受影响。
     */
    private fun spawnY(flying: Boolean, slotIndex: Int): Float {
        val base = if (flying) GameConfig.BATTLE_GROUND - 130f else GameConfig.BATTLE_GROUND - 45f
        val lane = when (GameConfig.FORMATION_SLOTS.getOrNull(slotIndex)?.role) {
            SlotRole.VANGUARD -> 16f
            SlotRole.REAR -> -16f
            else -> 0f
        }
        return base + lane
    }

    fun canDeploy(type: BeastType): Boolean {
        if (result != null) return false
        val bs = state.beast(type)
        val cfg = GameConfig.beastConfig(type)
        return bs.count > 0 && GameConfig.isBeastUnlocked(state, type) && dew >= cfg.trainDew
    }

    fun deploy(type: BeastType, x: Float): Boolean {
        if (!canDeploy(type)) return false
        val tx = x.coerceIn(60f, GameConfig.DEPLOY_X_MAX)
        val cfg = GameConfig.beastConfig(type)
        val bs = state.beast(type)
        val slot = formationBonus()[type]
        val hp = (cfg.hp(bs.level, bs.stars) * GameConfig.defenseHpBonus(state) * (slot?.hpMul ?: 1f))
        val atk = cfg.atk(bs.level, bs.stars) * (slot?.atkMul ?: 1f)
        val interval = cfg.atkInterval / (slot?.atkSpeedMul ?: 1f)
        val range = cfg.range + (slot?.rangeAdd ?: 0f)
        val u = Unit(
            id = nextId++, type = type,
            x = tx, y = spawnY(cfg.flying, state.formation.indexOf(type)),
            hp = hp, maxHp = hp,
            atk = atk, interval = interval,
            speed = cfg.moveSpeed, range = range, flying = cfg.flying,
            skillCd = 4f
        )
        units.add(u)
        bs.count -= 1
        dew -= cfg.trainDew
        deployedCount += 1
        events.add(BattleEvent(EventKind.DEPLOY, tx, u.y))
        return true
    }

    // ---------------- 主循环 ----------------

    fun tick(dt: Float) {
        if (result != null) return
        timeLeft -= dt
        dew = (dew + GameConfig.BATTLE_DEW_REGEN * dt).coerceAtMost(GameConfig.BATTLE_DEW_MAX)

        tickBurns(dt)
        for (b in buildings) {
            if (b.hitFlash > 0f) b.hitFlash = (b.hitFlash - dt * 4f).coerceAtLeast(0f)
        }
        tickUnits(dt)
        tickBuildings(dt)
        tickProjectiles(dt)
        cleanupDead()
        checkEnd()
    }

    private fun tickBurns(dt: Float) {
        for (u in units) {
            if (u.burnLeft > 0) {
                u.burnLeft -= dt
                u.hp -= u.burnDps * dt
                if (u.hp <= 0) {
                    u.dead = true
                    u.switchState(UnitState.Dead)
                }
            }
        }
        for (b in buildings) {
            if (b.burnLeft > 0) {
                b.burnLeft -= dt
                b.hp -= b.burnDps * dt
                if (b.hp <= 0) b.dead = true
            }
        }
    }

    private fun tickUnits(dt: Float) {
        for (u in units) {
            if (u.dead) {
                u.switchState(UnitState.Dead)
                continue
            }
            u.tick(dt)
            val cfg = GameConfig.beastConfig(u.type)

            // 白泽光环：攻击加成按周围友军实时计算
            var auraMul = 1f
            if (cfg.skill == com.shanhai.tribe.core.model.SkillType.AURA) {
                for (o in units) {
                    if (!o.dead && abs(o.x - u.x) <= 150f && o !== u) { auraMul = 1f + cfg.skillParam; break }
                }
            }

            // 技能冷却
            u.skillCd -= dt
            when (cfg.skill) {
                com.shanhai.tribe.core.model.SkillType.SHIELD -> if (u.skillCd <= 0) {
                    u.shield += cfg.skillParam
                    u.skillCd = 12f
                    events.add(BattleEvent(EventKind.SHIELD, u.x, u.y, cfg.skillParam))
                }
                com.shanhai.tribe.core.model.SkillType.HEAL -> if (u.skillCd <= 0) {
                    for (o in units) {
                        if (!o.dead && abs(o.x - u.x) <= 120f) {
                            o.hp = (o.hp + cfg.skillParam).coerceAtMost(o.maxHp)
                            events.add(BattleEvent(EventKind.HEAL, o.x, o.y, cfg.skillParam))
                        }
                    }
                    u.skillCd = 10f
                }
                else -> {}
            }

            // 目标选择：最近的存活敌方建筑
            val target = buildings.firstOrNull { !it.dead && it.id == u.targetId }
                ?: buildings.filter { !it.dead }.minByOrNull { abs(it.x - u.x) }
            if (target == null) {
                u.facing = 1
                u.x += u.speed * dt
                u.switchState(if (u.hitFlash > 0f) UnitState.Engage else UnitState.March)
                continue
            }
            u.targetId = target.id

            val dist = target.x - u.x
            if (dist > u.range) {
                // 穷奇狂暴：半血加速
                val sp = if (cfg.skill == com.shanhai.tribe.core.model.SkillType.BERSERK && u.hp < u.maxHp * 0.5f)
                    u.speed * (1f + cfg.skillParam) else u.speed
                u.x += sp * dt
                u.facing = if (dist > 0) 1 else -1
                u.switchState(if (u.hitFlash > 0f) UnitState.Engage else UnitState.March)
                continue
            }

            // 攻击
            u.cooldown -= dt
            if (u.cooldown <= 0) {
                val dmg = u.atk * auraMul
                target.hp -= dmg
                events.add(BattleEvent(EventKind.HIT_BUILDING, target.x, target.y - 40f, dmg))
                u.cooldown = u.interval
                u.attackAnimT = 0f
                u.switchState(UnitState.Windup)

                // 九尾狐吸血
                if (cfg.skill == com.shanhai.tribe.core.model.SkillType.LIFESTEAL) {
                    u.hp = (u.hp + dmg * cfg.skillParam).coerceAtMost(u.maxHp)
                }
                // 朱雀灼烧
                if (cfg.skill == com.shanhai.tribe.core.model.SkillType.BURN) {
                    target.burnDps = cfg.skillParam
                    target.burnLeft = 4f
                    events.add(BattleEvent(EventKind.BURN, target.x, target.y - 40f, cfg.skillParam))
                }
                // 烛龙贯穿：同时命中直线下一个建筑
                if (cfg.skill == com.shanhai.tribe.core.model.SkillType.PIERCE) {
                    val second = buildings.filter { !it.dead && it !== target && it.x > target.x - 20f }
                        .minByOrNull { it.x - target.x }
                    if (second != null && second.x - target.x <= 120f) {
                        second.hp -= dmg
                        events.add(BattleEvent(EventKind.HIT_BUILDING, second.x, second.y - 40f, dmg))
                    }
                }
                if (target.hp <= 0) {
                    target.dead = true
                    destroyedCount += 1
                    events.add(BattleEvent(EventKind.BUILDING_DESTROYED, target.x, target.y, 0f))
                    // 饕餮吞噬：击杀回血
                    if (cfg.skill == com.shanhai.tribe.core.model.SkillType.DEVOUR) {
                        u.hp = (u.hp + u.maxHp * cfg.skillParam).coerceAtMost(u.maxHp)
                        events.add(BattleEvent(EventKind.HEAL, u.x, u.y, u.maxHp * cfg.skillParam))
                    }
                }
            } else when (u.state) {
                UnitState.Windup -> {
                    u.attackAnimT += dt / u.interval
                    if (u.attackAnimT >= 0.3f) u.switchState(UnitState.Hit)
                }
                UnitState.Hit -> {
                    u.attackAnimT += dt / u.interval
                    if (u.attackAnimT >= 0.5f) u.switchState(UnitState.Recover)
                }
                UnitState.Recover -> {
                    u.attackAnimT += dt / u.interval
                    if (u.attackAnimT >= 1f) u.switchState(UnitState.Engage)
                }
                else -> u.switchState(UnitState.Engage)
            }
        }
    }

    private fun tickBuildings(dt: Float) {
        for (b in buildings) {
            if (b.dead || b.range <= 0f) continue
            val target = units.filter { !it.dead && abs(it.x - b.x) <= b.range }
                .minByOrNull { abs(it.x - b.x) } ?: continue
            b.cooldown -= dt
            if (b.cooldown <= 0) {
                b.cooldown = b.interval
                projectiles.add(Projectile(
                    id = nextId++, x = b.x, y = b.y - 60f,
                    targetId = target.id, damage = b.damage, speed = 420f,
                    splash = b.splash, fromUnit = false
                ))
            }
        }
    }

    private fun tickProjectiles(dt: Float) {
        for (p in projectiles) {
            if (p.dead) continue
            val target = units.firstOrNull { it.id == p.targetId }
            if (target == null || target.dead) { p.dead = true; continue }
            val dx = target.x - p.x
            val step = p.speed * dt
            if (abs(dx) <= step) {
                p.x = target.x
                if (p.splash > 0f) {
                    // 雷鼓台溅射
                    for (u in units) {
                        if (!u.dead && abs(u.x - target.x) <= p.splash) damageUnit(u, p.damage)
                    }
                    events.add(BattleEvent(EventKind.HIT_UNIT, target.x, target.y, p.damage, target.id))
                } else {
                    damageUnit(target, p.damage)
                    events.add(BattleEvent(EventKind.HIT_UNIT, target.x, target.y, p.damage, target.id))
                }
                p.dead = true
            } else {
                p.x += if (dx > 0) step else -step
            }
        }
    }

    private fun damageUnit(u: Unit, dmg: Float) {
        if (u.shield > 0f) {
            val absorbed = minOf(u.shield, dmg)
            u.shield -= absorbed
            val rest = dmg - absorbed
            if (rest > 0f) u.hp -= rest
        } else {
            u.hp -= dmg
        }
        if (u.hp <= 0f) {
            u.dead = true
            u.switchState(UnitState.Dead)
        }
    }

    private fun cleanupDead() {
        units.filter { it.dead }.forEach {
            lostCount += 1
            events.add(BattleEvent(EventKind.UNIT_DIED, it.x, it.y, 0f))
        }
        units.removeAll { it.dead }
        buildings.removeAll { it.dead }
        projectiles.removeAll { it.dead }
    }

    private fun checkEnd() {
        val townHall = buildings.firstOrNull { it.type == com.shanhai.tribe.core.model.BuildingType.TOWN_HALL }
        if (townHall == null || townHall.dead) {
            finish(true)
            return
        }
        if (timeLeft <= 0f) {
            finish(false)
            return
        }
        // 无兵在场且库存耗尽（灵露会自动回复，不构成判负条件）
        if (units.isEmpty()) {
            val anyInStock = BeastType.entries.any {
                state.beast(it).count > 0 && GameConfig.isBeastUnlocked(state, it)
            }
            if (!anyInStock) finish(false)
        }
    }

    private fun finish(won: Boolean) {
        if (result != null) return
        val timeRatio = timeLeft / level.timeLimitSec
        var stars = 0
        if (won) {
            stars = 1
            if (timeRatio >= 0.4f) stars = 2
            if (stars >= 2 && (deployedCount == 0 || lostCount * 5 <= deployedCount)) stars = 3
        }
        result = BattleResult(
            won = won,
            stars = stars,
            destroyed = destroyedCount,
            reward = if (won) level.reward * stars.toFloat() else Resources.ZERO,
            deployed = deployedCount,
            lost = lostCount,
            timeLeft = timeLeft
        )
        events.add(BattleEvent(if (won) EventKind.WIN else EventKind.LOSE, 1000f, 400f, stars.toFloat()))
        applyResult()
    }

    /** 结算写入玩家状态（幂等） */
    private fun applyResult() {
        val r = result ?: return
        state.destroyedTotal += r.destroyed
        EconomyEngine.bumpTask(state, "destroy_6", r.destroyed)
        if (!r.won) return
        state.winsTotal += 1
        EconomyEngine.bumpTask(state, "win_1", 1)
        EconomyEngine.bumpTask(state, "win_3", 1)
        val best = state.levelStars[level.id] ?: 0
        if (r.stars > best) state.levelStars[level.id] = r.stars
        state.resources = state.resources + r.reward
        state.earnedTotal = state.earnedTotal + r.reward
    }
}

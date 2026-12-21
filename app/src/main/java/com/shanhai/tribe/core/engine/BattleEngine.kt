package com.shanhai.tribe.core.engine

import android.util.Log
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.GameConfig.AirGround
import com.shanhai.tribe.core.config.GameConfig.LevelConfig
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.SkillType
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt

/** 俯视网格战斗模拟：部署、寻路、目标偏好、塔防空与资源战利品均为确定性逻辑。 */
class BattleEngine(
    val level: LevelConfig,
    private val state: PlayerState
) {
    enum class UnitState { Spawn, March, Engage, Windup, Hit, Recover, Dead }

    class Unit(
        val id: Int,
        val type: BeastType,
        var gx: Float,
        var gy: Float,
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
        val x: Float get() = GameConfig.battleGridToWorld(gx, gy).first
        val y: Float get() = GameConfig.battleGridToWorld(gx, gy).second
        var burnLeft = 0f
        var dead = false
        var targetId: Int = -1
        var facing: Int = 1
        var state: UnitState = UnitState.Spawn
        var stateTime: Float = 0f
        var attackAnimT: Float = 0f
        var hitFlash: Float = 0f
        var path: List<Pair<Int, Int>> = emptyList()
        var pathIndex: Int = 0
        var repathTimer: Float = 0f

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
        val type: BuildingType,
        val level: Int,
        val gx: Int,
        val gy: Int,
        var hp: Float,
        val maxHp: Float,
        val damage: Float,
        val interval: Float,
        var cooldown: Float,
        val rangeCells: Float,
        val splashCells: Float,
        val airGround: AirGround
    ) {
        val fw: Int = GameConfig.footprint(type).first
        val fh: Int = GameConfig.footprint(type).second
        val centerX: Float = gx + (fw - 1) / 2f
        val centerY: Float = gy + (fh - 1) / 2f
        val x: Float get() = GameConfig.battleGridToWorld(centerX, centerY).first
        val y: Float get() = GameConfig.battleGridToWorld(centerX, centerY).second
        var burnLeft = 0f
        var burnDps = 0f
        var dead = false
        var hitFlash = 0f

        fun distanceTo(px: Float, py: Float): Float {
            val nx = px.coerceIn(gx.toFloat(), (gx + fw - 1).toFloat())
            val ny = py.coerceIn(gy.toFloat(), (gy + fh - 1).toFloat())
            return hypot(px - nx, py - ny)
        }
    }

    class Projectile(
        val id: Int,
        var x: Float,
        var y: Float,
        val targetId: Int,
        val damage: Float,
        val speed: Float,
        val splashCells: Float,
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
        val unitId: Int = -1,
        val buildingId: Int = -1
    )

    data class LootEntry(
        val source: String,
        val type: BuildingType,
        val level: Int,
        val amount: Resources
    )

    data class BattleResult(
        val won: Boolean,
        val stars: Int,
        val destroyed: Int,
        val reward: Resources,
        val deployed: Int,
        val lost: Int,
        val timeLeft: Float,
        val lootEntries: List<LootEntry>,
        val hallBonus: Resources
    )

    val units = mutableListOf<Unit>()
    val buildings = mutableListOf<Building>()
    val projectiles = mutableListOf<Projectile>()
    val events = mutableListOf<BattleEvent>()
    val lootEntries = mutableListOf<LootEntry>()
    var timeLeft = level.timeLimitSec.toFloat()
    var dew = 120f
    var deployedCount = 0
    var lostCount = 0
    var destroyedCount = 0
    var result: BattleResult? = null
        private set
    var started = false
        private set
    var hallDestroyed = false
        private set
    private var nextId = 1

    init {
        for (spawn in level.spawns) {
            val cfg = GameConfig.buildingConfig(spawn.type)
            val hp = cfg.hp[spawn.level - 1] * level.enemyHpMul
            val tower = GameConfig.isTower(spawn.type)
            buildings.add(
                Building(
                    id = nextId++, type = spawn.type, level = spawn.level,
                    gx = spawn.gx, gy = spawn.gy, hp = hp, maxHp = hp,
                    damage = if (tower) cfg.damage[spawn.level - 1].toFloat() else 0f,
                    interval = cfg.atkInterval,
                    cooldown = if (tower) 1.2f else 0f,
                    rangeCells = cfg.rangeCells,
                    splashCells = cfg.splashCells,
                    airGround = cfg.airGround
                )
            )
        }
    }

    private fun formationBonus(): Map<BeastType, GameConfig.FormationSlot> {
        val map = mutableMapOf<BeastType, GameConfig.FormationSlot>()
        state.formation.forEachIndexed { i, type ->
            if (type != null && type !in map) map[type] = GameConfig.FORMATION_SLOTS[i]
        }
        return map
    }

    fun deployableTypes(): List<BeastType> = BeastType.entries.filter { canDeploy(it) }

    fun canDeploy(type: BeastType): Boolean {
        // 部署阶段与战斗中均可部署增援，只要库存与灵露够
        if (result != null) return false
        val bs = state.beast(type)
        val cfg = GameConfig.beastConfig(type)
        return bs.count > 0 && GameConfig.isBeastUnlocked(state, type) && dew >= cfg.trainDew
    }

    fun isDeployBlocked(gx: Int, gy: Int): Boolean {
        if (gx !in 0 until GameConfig.BATTLE_GRID_N || gy !in 0 until GameConfig.BATTLE_GRID_N) return true
        for (b in buildings) {
            if (b.dead) continue
            if (gx >= b.gx - 1 && gx < b.gx + b.fw + 1 && gy >= b.gy - 1 && gy < b.gy + b.fh + 1) return true
        }
        return units.any { !it.dead && hypot(it.gx - gx, it.gy - gy) < 0.45f }
    }

    fun canDeployAt(gx: Int, gy: Int): Boolean = canDeployTypesAt(gx, gy)

    private fun canDeployTypesAt(gx: Int, gy: Int): Boolean =
        result == null && !isDeployBlocked(gx, gy)

    fun buildingAt(gx: Int, gy: Int): Building? = buildings.firstOrNull { b ->
        !b.dead && gx >= b.gx && gx < b.gx + b.fw && gy >= b.gy && gy < b.gy + b.fh
    }

    fun deploy(type: BeastType, gx: Int, gy: Int): Boolean {
        if (!canDeploy(type) || !canDeployAt(gx, gy)) return false
        val cfg = GameConfig.beastConfig(type)
        val bs = state.beast(type)
        val slot = formationBonus()[type]
        val hp = cfg.hp(bs.level, bs.stars) * GameConfig.defenseHpBonus(state) * (slot?.hpMul ?: 1f)
        val atk = cfg.atk(bs.level, bs.stars) * (slot?.atkMul ?: 1f)
        val interval = cfg.atkInterval / (slot?.atkSpeedMul ?: 1f)
        val range = cfg.battleRangeCells + (slot?.rangeAdd ?: 0f) / GameConfig.BATTLE_TILE_W
        val u = Unit(
            id = nextId++, type = type, gx = gx.toFloat(), gy = gy.toFloat(),
            hp = hp, maxHp = hp, atk = atk, interval = interval,
            speed = cfg.battleSpeedCells, range = range, flying = cfg.flying,
            skillCd = 4f, burnDps = cfg.skillParam
        )
        units.add(u)
        bs.count -= 1
        dew -= cfg.trainDew
        deployedCount += 1
        events.add(BattleEvent(EventKind.DEPLOY, u.x, u.y))
        return true
    }

    fun startCombat(): Boolean {
        if (started || result != null || deployedCount == 0) return false
        started = true
        for (u in units) u.switchState(UnitState.March)
        return true
    }

    fun tick(dt: Float) {
        if (result != null) return
        if (!started) {
            for (u in units) u.tick(dt)
            return
        }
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
            if (u.burnLeft > 0f) {
                u.burnLeft -= dt
                u.hp -= u.burnDps * dt
                if (u.hp <= 0f) {
                    u.dead = true
                    u.switchState(UnitState.Dead)
                }
            }
        }
        for (b in buildings) {
            if (b.burnLeft > 0f) {
                b.burnLeft -= dt
                b.hp -= b.burnDps * dt
                if (b.hp <= 0f) destroyBuilding(b)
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
            if (u.state == UnitState.Spawn && u.stateTime >= 0.25f) u.switchState(UnitState.March)

            u.skillCd -= dt
            when (cfg.skill) {
                SkillType.SHIELD -> if (u.skillCd <= 0f) {
                    u.shield += cfg.skillParam
                    u.skillCd = 12f
                    events.add(BattleEvent(EventKind.SHIELD, u.x, u.y, cfg.skillParam, u.id))
                }
                SkillType.HEAL -> if (u.skillCd <= 0f) {
                    for (o in units) {
                        if (!o.dead && hypot(o.gx - u.gx, o.gy - u.gy) <= 2.5f) {
                            o.hp = (o.hp + cfg.skillParam).coerceAtMost(o.maxHp)
                            events.add(BattleEvent(EventKind.HEAL, o.x, o.y, cfg.skillParam, o.id))
                        }
                    }
                    u.skillCd = 10f
                }
                else -> {}
            }

            val target = chooseTarget(u)
            if (target == null) {
                u.targetId = -1
                u.switchState(UnitState.March)
                continue
            }
            if (u.targetId != target.id) {
                u.targetId = target.id
                u.path = emptyList()
                u.pathIndex = 0
                u.repathTimer = 0f
            }

            val dist = target.distanceTo(u.gx, u.gy)
            if (dist > u.range) {
                moveToward(u, target, dt, cfg)
                continue
            }

            u.path = emptyList()
            u.pathIndex = 0
            attackBuilding(u, target, cfg, dt)
        }
    }

    private fun chooseTarget(u: Unit): Building? {
        val alive = buildings.filter { !it.dead }
        if (alive.isEmpty()) return null
        val pref = GameConfig.beastConfig(u.type).targetPref
        if (pref == GameConfig.TargetPref.FOLLOW_ALLY) {
            val ally = units.filter { !it.dead && it.id != u.id }
                .minByOrNull { hypot(it.gx - u.gx, it.gy - u.gy) }
            val allyTarget = ally?.targetId?.let { id -> alive.firstOrNull { it.id == id } }
            if (allyTarget != null) return allyTarget
        }
        val preferred = when (pref) {
            GameConfig.TargetPref.DEFENSE -> alive.filter { GameConfig.isTower(it.type) }
            GameConfig.TargetPref.RESOURCE -> alive.filter { GameConfig.isResourceBuilding(it.type) }
            else -> alive
        }
        return (preferred.ifEmpty { alive }).minByOrNull { it.distanceTo(u.gx, u.gy) }
    }

    private fun moveToward(u: Unit, target: Building, dt: Float, cfg: GameConfig.BeastConfig) {
        val speed = if (cfg.skill == SkillType.BERSERK && u.hp < u.maxHp * 0.5f)
            u.speed * (1f + cfg.skillParam) else u.speed
        if (u.flying) {
            val dx = target.centerX - u.gx
            val dy = target.centerY - u.gy
            val d = hypot(dx, dy)
            if (d > 0.0001f) {
                val step = minOf(d, speed * dt)
                u.gx += dx / d * step
                u.gy += dy / d * step
                updateFacing(u, dx, dy)
            }
            u.switchState(UnitState.March)
            return
        }

        u.repathTimer -= dt
        if (u.path.isEmpty() || u.repathTimer <= 0f) {
            u.path = findGroundPath(u, target)
            u.pathIndex = 0
            u.repathTimer = 0.6f
        }
        var remaining = speed * dt
        while (remaining > 0f && u.pathIndex < u.path.size) {
            val (nx, ny) = u.path[u.pathIndex]
            val dx = nx - u.gx
            val dy = ny - u.gy
            val d = hypot(dx, dy)
            if (d <= remaining) {
                u.gx = nx.toFloat()
                u.gy = ny.toFloat()
                remaining -= d
                u.pathIndex += 1
                updateFacing(u, dx, dy)
            } else {
                u.gx += dx / d * remaining
                u.gy += dy / d * remaining
                updateFacing(u, dx, dy)
                remaining = 0f
            }
        }
        u.switchState(if (u.hitFlash > 0f) UnitState.Engage else UnitState.March)
    }

    private fun updateFacing(u: Unit, dx: Float, dy: Float) {
        val screenDx = dx - dy
        if (abs(screenDx) > 0.001f) u.facing = if (screenDx > 0f) 1 else -1
    }

    private fun findGroundPath(u: Unit, target: Building): List<Pair<Int, Int>> {
        val n = GameConfig.BATTLE_GRID_N
        val start = (u.gx.roundToInt().coerceIn(0, n - 1)) to (u.gy.roundToInt().coerceIn(0, n - 1))
        val queue = ArrayDeque<Pair<Int, Int>>()
        val prev = mutableMapOf<Pair<Int, Int>, Pair<Int, Int>?>()
        val visited = mutableSetOf<Pair<Int, Int>>()
        queue.addLast(start)
        visited.add(start)
        prev[start] = null
        var goal: Pair<Int, Int>? = null
        var fallback: Pair<Int, Int> = start
        var fallbackDist = Float.MAX_VALUE
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            val (cx, cy) = cur
            val dist = target.distanceTo(cx.toFloat(), cy.toFloat())
            if (dist < fallbackDist) {
                fallbackDist = dist
                fallback = cur
            }
            if (dist <= u.range + 0.05f) {
                goal = cur
                break
            }
            for ((dx, dy) in DIRS) {
                val nx = cx + dx
                val ny = cy + dy
                if (nx !in 0 until n || ny !in 0 until n) continue
                val next = nx to ny
                if (!visited.add(next)) continue
                if (isGroundBlocked(nx, ny)) continue
                prev[next] = cur
                queue.addLast(next)
            }
        }
        val end = goal ?: fallback
        val path = mutableListOf<Pair<Int, Int>>()
        var cur: Pair<Int, Int>? = end
        while (cur != null && cur != start) {
            path.add(cur)
            cur = prev[cur]
        }
        path.reverse()
        return path
    }

    private fun isGroundBlocked(gx: Int, gy: Int): Boolean = buildings.any { b ->
        !b.dead && gx >= b.gx && gx < b.gx + b.fw && gy >= b.gy && gy < b.gy + b.fh
    }

    private fun attackBuilding(u: Unit, target: Building, cfg: GameConfig.BeastConfig, dt: Float) {
        u.cooldown -= dt
        if (u.cooldown > 0f) {
            when (u.state) {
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
            return
        }

        val aura = units.any { o ->
            !o.dead && o.id != u.id && o.type == BeastType.BAIZE &&
                hypot(o.gx - u.gx, o.gy - u.gy) <= 3f
        }
        val dmg = u.atk * if (aura) 1.2f else 1f
        target.hp -= dmg
        target.hitFlash = 1f
        events.add(BattleEvent(EventKind.HIT_BUILDING, target.x, target.y - 42f, dmg, buildingId = target.id))
        u.cooldown = u.interval
        u.attackAnimT = 0f
        u.switchState(UnitState.Windup)

        when (cfg.skill) {
            SkillType.LIFESTEAL -> u.hp = (u.hp + dmg * cfg.skillParam).coerceAtMost(u.maxHp)
            SkillType.BURN -> {
                target.burnDps = cfg.skillParam
                target.burnLeft = 4f
                events.add(BattleEvent(EventKind.BURN, target.x, target.y - 42f, cfg.skillParam, buildingId = target.id))
            }
            SkillType.PIERCE -> {
                val second = buildings.filter { !it.dead && it.id != target.id }
                    .minByOrNull { hypot(it.centerX - target.centerX, it.centerY - target.centerY) }
                if (second != null && hypot(second.centerX - target.centerX, second.centerY - target.centerY) <= 2f) {
                    second.hp -= dmg
                    second.hitFlash = 1f
                    events.add(BattleEvent(EventKind.HIT_BUILDING, second.x, second.y - 42f, dmg, buildingId = second.id))
                    if (second.hp <= 0f) destroyBuilding(second)
                }
            }
            else -> {}
        }
        if (target.hp <= 0f) {
            destroyBuilding(target)
            if (cfg.skill == SkillType.DEVOUR) {
                u.hp = (u.hp + u.maxHp * cfg.skillParam).coerceAtMost(u.maxHp)
                events.add(BattleEvent(EventKind.HEAL, u.x, u.y, u.maxHp * cfg.skillParam, u.id))
            }
        }
    }

    private fun tickBuildings(dt: Float) {
        for (b in buildings) {
            if (b.dead || b.rangeCells <= 0f) continue
            val target = units.filter { u ->
                !u.dead && hypot(u.gx - b.centerX, u.gy - b.centerY) <= b.rangeCells &&
                    when (b.airGround) {
                        AirGround.AIR -> u.flying
                        AirGround.GROUND -> !u.flying
                        AirGround.BOTH -> true
                    }
            }.minByOrNull { hypot(it.gx - b.centerX, it.gy - b.centerY) } ?: continue
            b.cooldown -= dt
            if (b.cooldown <= 0f) {
                b.cooldown = b.interval
                projectiles.add(
                    Projectile(
                        id = nextId++, x = b.x, y = b.y - 54f,
                        targetId = target.id, damage = b.damage, speed = 420f,
                        splashCells = b.splashCells, fromUnit = false
                    )
                )
            }
        }
    }

    private fun tickProjectiles(dt: Float) {
        for (p in projectiles) {
            if (p.dead) continue
            val target = units.firstOrNull { it.id == p.targetId }
            if (target == null || target.dead) {
                p.dead = true
                continue
            }
            val dx = target.x - p.x
            val dy = target.y - p.y
            val d = hypot(dx, dy)
            val step = p.speed * dt
            if (d <= step) {
                p.x = target.x
                p.y = target.y
                if (p.splashCells > 0f) {
                    val radius = p.splashCells * GameConfig.BATTLE_TILE_W
                    for (u in units) {
                        if (!u.dead && hypot(u.x - target.x, u.y - target.y) <= radius) {
                            damageUnit(u, p.damage)
                            events.add(BattleEvent(EventKind.HIT_UNIT, u.x, u.y, p.damage, u.id))
                        }
                    }
                } else {
                    damageUnit(target, p.damage)
                    events.add(BattleEvent(EventKind.HIT_UNIT, target.x, target.y, p.damage, target.id))
                }
                p.dead = true
            } else {
                p.x += dx / d * step
                p.y += dy / d * step
            }
        }
    }

    private fun damageUnit(u: Unit, dmg: Float) {
        if (u.shield > 0f) {
            val absorbed = minOf(u.shield, dmg)
            u.shield -= absorbed
            u.hp -= dmg - absorbed
        } else {
            u.hp -= dmg
        }
        if (u.hp <= 0f) {
            u.dead = true
            u.switchState(UnitState.Dead)
        }
    }

    private fun destroyBuilding(b: Building) {
        if (b.dead) return
        b.dead = true
        b.hp = 0f
        destroyedCount += 1
        events.add(BattleEvent(EventKind.BUILDING_DESTROYED, b.x, b.y, buildingId = b.id))
        if (b.type == BuildingType.TOWN_HALL) hallDestroyed = true
        if (GameConfig.isResourceBuilding(b.type)) {
            val amount = GameConfig.resourceLoot(b.type, b.level)
            lootEntries.add(LootEntry(GameConfig.buildingConfig(b.type).name, b.type, b.level, amount))
        }
    }

    private fun cleanupDead() {
        for (u in units) {
            if (u.dead) {
                lostCount += 1
                events.add(BattleEvent(EventKind.UNIT_DIED, u.x, u.y, unitId = u.id))
            }
        }
        units.removeAll { it.dead }
        projectiles.removeAll { it.dead }
    }

    /** 玩家主动结束战斗并结算：大殿已倒判胜，否则判负，战利品照常结算。 */
    fun endBattle() {
        if (!started || result != null) return
        finish(hallDestroyed)
    }

    private fun checkEnd() {
        // 大殿被摧毁只记录胜利条件，不立即结束，继续抢剩余资源
        if (buildings.all { it.dead }) {
            finish(true)
            return
        }
        if (timeLeft <= 0f) {
            finish(hallDestroyed)
            return
        }
        // 场上无异兽且无可部署库存/灵露不足时才结束
        if (units.isEmpty() && deployableTypes().isEmpty()) {
            finish(hallDestroyed)
            return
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
        val base = lootEntries.fold(Resources.ZERO) { acc, entry -> acc + entry.amount }
        val hallBonus = if (hallDestroyed) base * GameConfig.BATTLE_HALL_LOOT_BONUS else Resources.ZERO
        if (hallBonus.jade > 0 || hallBonus.wood > 0 || hallBonus.dew > 0) {
            lootEntries.add(LootEntry("大殿征服加成", BuildingType.TOWN_HALL, 1, hallBonus))
        }
        result = BattleResult(
            won = won, stars = stars, destroyed = destroyedCount,
            reward = base + hallBonus, deployed = deployedCount, lost = lostCount,
            timeLeft = timeLeft, lootEntries = lootEntries.toList(), hallBonus = hallBonus
        )
        events.add(BattleEvent(if (won) EventKind.WIN else EventKind.LOSE, 0f, 0f, stars.toFloat()))
        applyResult()
    }

    private fun applyResult() {
        val r = result ?: return
        state.destroyedTotal += r.destroyed
        EconomyEngine.bumpTask(state, "destroy_6", r.destroyed)
        state.resources = state.resources + r.reward
        state.earnedTotal = state.earnedTotal + r.reward
        if (!r.won) return
        state.winsTotal += 1
        EconomyEngine.bumpTask(state, "win_1", 1)
        EconomyEngine.bumpTask(state, "win_3", 1)
        val best = state.levelStars[level.id] ?: 0
        if (r.stars > best) state.levelStars[level.id] = r.stars
    }

    private companion object {
        val DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    }
}

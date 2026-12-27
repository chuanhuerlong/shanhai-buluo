package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.DefenseConfig
import com.shanhai.tribe.core.config.DefenseConfig.EnemyKind
import com.shanhai.tribe.core.config.DefenseConfig.EnemyPref
import com.shanhai.tribe.core.config.DefenseConfig.Festival
import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.config.GameConfig.AirGround
import com.shanhai.tribe.core.model.BeastType
import com.shanhai.tribe.core.model.BuildingType
import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources
import com.shanhai.tribe.core.model.SkillType
import kotlin.math.abs
import kotlin.math.hypot
import kotlin.math.roundToInt
import kotlin.random.Random

/**
 * 防守战模拟：兽潮从基地边缘进攻玩家自己的 60×60 基地布局。
 *
 * - 敌方单位按偏好选建筑（直扑大殿 / 抢资源 / 拆塔 / 最近），地面单位网格寻路绕建筑；
 * - 防御塔沿用攻击模式（青鸾塔只打空中、玄龟炮只打地面、雷鼓台无差别溅射），
 *   冬至寒潮时塔攻速降低；
 * - 玩家主动部署守卫异兽，与进攻训练共用同一池子（部署即从池中扣除，
 *   战死永久消失，存活者在结算时由 DefenseFlow 返还池中）；
 * - 同时在场守卫受统御值上限约束（随大殿等级提升）；
 * - 大殿被摧毁即防守失败；兽潮全灭或超时且大殿存活判守住。
 *
 * 引擎只读建筑布局、不直接改存档建筑；摧毁清单与奖励经 [DefenseResult] 交回上层结算。
 */
class DefenseEngine(
    private val state: PlayerState,
    val festival: Festival,
    val budget: Float,
    /** 本场节日所在年份（排队补打时日历可能已越过节日当天） */
    val festivalYear: Int = state.calendarYear,
    seed: Long = festivalYear * 1000L + festival.day
) {
    class DBuilding(
        val uid: Int,
        val type: BuildingType,
        val level: Int,
        val gx: Int,
        val gy: Int,
        val fw: Int,
        val fh: Int,
        var hp: Float,
        val maxHp: Float,
        val damage: Float,
        val interval: Float,
        val rangeCells: Float,
        val splashCells: Float,
        val airGround: AirGround
    ) {
        var cooldown: Float = 1.0f
        var dead: Boolean = false
        var hitFlash: Float = 0f
        val centerX: Float = gx + (fw - 1) / 2f
        val centerY: Float = gy + (fh - 1) / 2f

        fun distanceTo(px: Float, py: Float): Float {
            val nx = px.coerceIn(gx.toFloat(), (gx + fw - 1).toFloat())
            val ny = py.coerceIn(gy.toFloat(), (gy + fh - 1).toFloat())
            return hypot(px - nx, py - ny)
        }

        fun contains(px: Float, py: Float): Boolean =
            px >= gx - 0.5f && px < gx + fw - 0.5f && py >= gy - 0.5f && py < gy + fh - 0.5f
    }

    class Unit(
        val id: Int,
        val isGuard: Boolean,
        /** 贴图用异兽类型（敌方复用异兽素材，靠标记区分） */
        val beastType: BeastType,
        val enemyKind: EnemyKind?,
        var gx: Float,
        var gy: Float,
        var hp: Float,
        val maxHp: Float,
        val atk: Float,
        val interval: Float,
        val speed: Float,
        val range: Float,
        val flying: Boolean,
        val boss: Boolean = false
    ) {
        var cooldown: Float = 0f
        var shield: Float = 0f
        var skillCd: Float = 4f
        var burnLeft: Float = 0f
        var burnDps: Float = 0f
        var dead: Boolean = false
        var hitFlash: Float = 0f
        var facing: Int = 1
        var path: List<Pair<Int, Int>> = emptyList()
        var pathIndex: Int = 0
        var repathTimer: Float = 0f
        var targetKey: String = ""
        /** 守卫集结目标（部署点）；从兽营出场后先奔赴集结点再接敌，-1 表示无 */
        var rallyGx: Float = -1f
        var rallyGy: Float = -1f
    }

    class Projectile(
        val id: Int,
        var gx: Float,
        var gy: Float,
        val targetId: Int,
        val damage: Float,
        val splashCells: Float
    ) {
        var dead: Boolean = false
    }

    enum class EventKind { DEPLOY, HIT, BUILDING_DESTROYED, UNIT_DIED, WIN, LOSE }

    data class DefenseEvent(val kind: EventKind, val gx: Float, val gy: Float)

    data class DefenseResult(
        val won: Boolean,
        val destroyedUids: List<Int>,
        val destroyedTypes: List<BuildingType>,
        val guardDeaths: Int,
        /** 存活守卫（结算时返还异兽池） */
        val survivors: Map<BeastType, Int>,
        val enemiesKilled: Int,
        val reward: Resources,
        val timeLeft: Float
    )

    val buildings = mutableListOf<DBuilding>()
    val guards = mutableListOf<Unit>()
    val enemies = mutableListOf<Unit>()
    val projectiles = mutableListOf<Projectile>()
    val events = mutableListOf<DefenseEvent>()

    var started: Boolean = false
        private set
    var result: DefenseResult? = null
        private set
    var timeLeft: Float = DefenseConfig.DEFENSE_TIME
        private set
    var elapsed: Float = 0f
        private set
    var guardDeaths: Int = 0
        private set
    var enemiesKilled: Int = 0
        private set

    private var nextId = 1
    private val rnd = Random(seed)
    private val spawnQueue: MutableList<DefenseConfig.EnemySpec> =
        DefenseConfig.generateWave(
            festival, budget, GameConfig.townHallLevel(state), festivalYear, seed
        ).toMutableList()
    val totalEnemies: Int = spawnQueue.size
    val commandCap: Int = DefenseConfig.commandCap(GameConfig.townHallLevel(state))

    init {
        for (b in state.buildings) {
            if (!b.placed() || b.level <= 0) continue
            val cfg = GameConfig.buildingConfig(b.type)
            val lv = b.level.coerceIn(1, cfg.maxLevel)
            val hp = cfg.hp[lv - 1].toFloat()
            val tower = GameConfig.isTower(b.type)
            val interval = cfg.atkInterval *
                if (festival.winter && tower) DefenseConfig.WINTER_TOWER_INTERVAL_MUL else 1f
            val (fw, fh) = GameConfig.footprintOf(b)
            buildings.add(
                DBuilding(
                    uid = b.uid, type = b.type, level = lv,
                    gx = b.gridX, gy = b.gridY, fw = fw, fh = fh,
                    hp = hp, maxHp = hp,
                    damage = if (tower) cfg.damage[lv - 1].toFloat() else 0f,
                    interval = interval,
                    rangeCells = cfg.rangeCells,
                    splashCells = cfg.splashCells,
                    airGround = cfg.airGround
                )
            )
        }
    }

    // ---------------- 部署守卫 ----------------

    fun commandUsed(): Int = guards.filter { !it.dead }
        .sumOf { DefenseConfig.commandCost(it.beastType) }

    fun canDeploy(type: BeastType): Boolean {
        if (result != null) return false
        val bs = state.beast(type)
        return bs.count > 0 && GameConfig.isBeastUnlocked(state, type) &&
            commandUsed() + DefenseConfig.commandCost(type) <= commandCap
    }

    fun deployableTypes(): List<BeastType> = BeastType.entries.filter { canDeploy(it) }

    fun isDeployBlocked(gx: Int, gy: Int): Boolean {
        if (gx !in 0 until GameConfig.GRID_N || gy !in 0 until GameConfig.GRID_N) return true
        return buildings.any { !it.dead && gx >= it.gx && gx < it.gx + it.fw && gy >= it.gy && gy < it.gy + it.fh }
    }

    /** 部署守卫：从兽营扣除一只并自兽营出场奔赴部署点（战死永久消失，存活结算回营） */
    fun deployGuard(type: BeastType, gx: Int, gy: Int): Boolean {
        if (!canDeploy(type) || isDeployBlocked(gx, gy)) return false
        val cfg = GameConfig.beastConfig(type)
        val bs = state.beast(type)
        val hp = cfg.hp(bs.level, bs.stars) * GameConfig.defenseHpBonus(state)
        val camp = buildings.firstOrNull { it.type == BuildingType.BEAST_CAMP && !it.dead }
        // 出场点：兽营外围一圈空地中离部署点最近的一格（营内占位寻路不通）
        val spawn = camp?.let { c ->
            val cells = mutableListOf<Pair<Int, Int>>()
            for (x in c.gx - 1..c.gx + c.fw) { cells.add(x to c.gy - 1); cells.add(x to c.gy + c.fh) }
            for (y in c.gy..c.gy + c.fh - 1) { cells.add(c.gx - 1 to y); cells.add(c.gx + c.fw to y) }
            cells.filter { !isDeployBlocked(it.first, it.second) }
                .minByOrNull { hypot(it.first - gx.toFloat(), it.second - gy.toFloat()) }
        }
        val guard = Unit(
            id = nextId++, isGuard = true, beastType = type, enemyKind = null,
            gx = spawn?.first?.toFloat() ?: gx.toFloat(), gy = spawn?.second?.toFloat() ?: gy.toFloat(),
            hp = hp, maxHp = hp,
            atk = cfg.atk(bs.level, bs.stars), interval = cfg.atkInterval,
            speed = cfg.battleSpeedCells, range = cfg.battleRangeCells,
            flying = cfg.flying
        )
        if (spawn != null) { guard.rallyGx = gx.toFloat(); guard.rallyGy = gy.toFloat() }
        guards.add(guard)
        bs.count -= 1
        events.add(DefenseEvent(EventKind.DEPLOY, guard.gx, guard.gy))
        return true
    }

    fun start(): Boolean {
        if (started || result != null) return false
        started = true
        return true
    }

    val enemiesRemaining: Int get() = spawnQueue.size + enemies.count { !it.dead }
    val hallAlive: Boolean get() = buildings.none { it.type == BuildingType.TOWN_HALL && it.dead }

    // ---------------- 主循环 ----------------

    fun tick(dt: Float) {
        if (!started || result != null) return
        elapsed += dt
        timeLeft -= dt
        spawnDue()
        tickBurns(dt)
        for (b in buildings) if (b.hitFlash > 0f) b.hitFlash = (b.hitFlash - dt * 4f).coerceAtLeast(0f)
        tickEnemies(dt)
        tickGuards(dt)
        tickTowers(dt)
        tickProjectiles(dt)
        cleanup()
        checkEnd()
    }

    private fun spawnDue() {
        val due = spawnQueue.filter { it.spawnDelay <= elapsed }
        if (due.isEmpty()) return
        spawnQueue.removeAll(due)
        for (spec in due) {
            val (sx, sy) = edgeSpawnPoint()
            enemies.add(
                Unit(
                    id = nextId++, isGuard = false,
                    beastType = spec.kind.artBeast, enemyKind = spec.kind,
                    gx = sx, gy = sy, hp = spec.hp, maxHp = spec.hp,
                    atk = spec.atk, interval = 1.0f,
                    speed = spec.kind.speedCells,
                    range = 1.15f, flying = spec.kind.flying, boss = spec.boss
                )
            )
        }
    }

    private fun edgeSpawnPoint(): Pair<Float, Float> {
        val n = GameConfig.GRID_N - 1
        return when (rnd.nextInt(4)) {
            0 -> rnd.nextInt(n + 1).toFloat() to 0f
            1 -> rnd.nextInt(n + 1).toFloat() to n.toFloat()
            2 -> 0f to rnd.nextInt(n + 1).toFloat()
            else -> n.toFloat() to rnd.nextInt(n + 1).toFloat()
        }
    }

    private fun tickBurns(dt: Float) {
        for (u in enemies + guards) {
            if (u.dead) continue
            if (u.hitFlash > 0f) u.hitFlash = (u.hitFlash - dt * 4f).coerceAtLeast(0f)
            if (u.burnLeft > 0f) {
                u.burnLeft -= dt
                damageUnit(u, u.burnDps * dt)
            }
        }
    }

    // ---------------- 敌方 AI ----------------

    private fun tickEnemies(dt: Float) {
        for (e in enemies) {
            if (e.dead) continue
            e.cooldown -= dt
            // 守卫拦截：玄武嘲讽半径 3.5 格，其余守卫贴身 1.6 格内会被攻击
            val blocker = guards.filter { g ->
                !g.dead && canHit(e, g) &&
                    hypot(g.gx - e.gx, g.gy - e.gy) <= if (g.beastType == BeastType.XUANWU) 3.5f else 1.6f
            }.minByOrNull { hypot(it.gx - e.gx, it.gy - e.gy) }
            if (blocker != null) {
                engageUnit(e, blocker, dt)
                continue
            }
            val target = chooseBuildingTarget(e) ?: continue
            val dist = target.distanceTo(e.gx, e.gy)
            if (dist <= e.range) {
                if (e.cooldown <= 0f) {
                    e.cooldown = e.interval
                    target.hp -= e.atk
                    target.hitFlash = 1f
                    events.add(DefenseEvent(EventKind.HIT, target.centerX, target.centerY))
                    if (target.hp <= 0f) destroyBuilding(target)
                }
            } else {
                moveTowardBuilding(e, target, dt)
            }
        }
    }

    private fun chooseBuildingTarget(e: Unit): DBuilding? {
        val alive = buildings.filter { !it.dead }
        if (alive.isEmpty()) return null
        val pref = e.enemyKind?.pref ?: EnemyPref.NEAREST
        val preferred = when (pref) {
            EnemyPref.HALL -> alive.filter { it.type == BuildingType.TOWN_HALL }
            EnemyPref.RESOURCE -> alive.filter { GameConfig.isResourceBuilding(it.type) }
            EnemyPref.DEFENSE -> alive.filter { GameConfig.isTower(it.type) }
            EnemyPref.NEAREST -> alive
        }
        return (preferred.ifEmpty { alive }).minByOrNull { it.distanceTo(e.gx, e.gy) }
    }

    // ---------------- 守卫 AI（镜像岗位） ----------------

    private fun tickGuards(dt: Float) {
        for (g in guards) {
            if (g.dead) continue
            g.cooldown -= dt
            g.skillCd -= dt
            val cfg = GameConfig.beastConfig(g.beastType)
            when (cfg.skill) {
                SkillType.SHIELD -> if (g.skillCd <= 0f) {
                    g.shield += cfg.skillParam
                    g.skillCd = 12f
                }
                SkillType.HEAL -> if (g.skillCd <= 0f) {
                    for (o in guards) {
                        if (!o.dead && hypot(o.gx - g.gx, o.gy - g.gy) <= 2.5f) {
                            o.hp = (o.hp + cfg.skillParam).coerceAtMost(o.maxHp)
                        }
                    }
                    g.skillCd = 10f
                }
                else -> {}
            }

            // 自兽营出场：先奔赴部署集结点，到达后才接敌
            if (g.rallyGx >= 0f) {
                if (hypot(g.rallyGx - g.gx, g.rallyGy - g.gy) <= 0.35f) {
                    g.rallyGx = -1f; g.rallyGy = -1f; g.path = emptyList(); g.targetKey = ""
                } else {
                    moveTowardPoint(g, g.rallyGx, g.rallyGy, dt, stopDist = 0.2f)
                    continue
                }
            }
            // 白泽：优先治疗血量最低的友方异兽
            if (g.beastType == BeastType.BAIZE) {
                val patient = guards.filter { !it.dead && it.id != g.id && it.hp < it.maxHp }
                    .minByOrNull { it.hp / it.maxHp }
                if (patient != null) {
                    val d = hypot(patient.gx - g.gx, patient.gy - g.gy)
                    if (d <= 2.4f) {
                        if (g.cooldown <= 0f) {
                            g.cooldown = g.interval
                            patient.hp = (patient.hp + g.atk * 2f).coerceAtMost(patient.maxHp)
                            events.add(DefenseEvent(EventKind.HIT, patient.gx, patient.gy))
                        }
                    } else {
                        moveTowardPoint(g, patient.gx, patient.gy, dt, stopDist = 2.2f)
                    }
                    continue
                }
            }

            val target = chooseGuardTarget(g) ?: continue
            engageUnit(g, target, dt)
        }
    }

    /** 守卫选敌：按岗位镜像（护塔 / 拦截掠夺 / 点杀 Boss / 清杂兵 / 空中拦截 / 堵口） */
    private fun chooseGuardTarget(g: Unit): Unit? {
        val alive = enemies.filter { !it.dead && canHit(g, it) }
        if (alive.isEmpty()) return null
        fun nearest(list: List<Unit>): Unit? =
            list.minByOrNull { hypot(it.gx - g.gx, it.gy - g.gy) }
        return when (g.beastType) {
            BeastType.QIONGQI ->
                nearest(alive.filter { it.enemyKind?.pref == EnemyPref.DEFENSE }) ?: nearest(alive)
            BeastType.NINE_TAIL_FOX ->
                nearest(alive.filter { it.enemyKind?.pref == EnemyPref.RESOURCE }) ?: nearest(alive)
            BeastType.ZHULONG ->
                alive.maxByOrNull { if (it.boss) Float.MAX_VALUE else it.hp * it.atk }
            BeastType.TAOTIE ->
                alive.minByOrNull { it.hp }
            BeastType.YINGLONG, BeastType.ZHUQUE ->
                nearest(alive.filter { it.flying }) ?: nearest(alive)
            else -> nearest(alive) // 玄武堵口、白泽无治疗目标时攻击最近
        }
    }

    /** 地面近战打不到飞行单位；飞行与远程守卫可打空中 */
    private fun canHit(attacker: Unit, target: Unit): Boolean {
        if (!target.flying) return true
        if (attacker.flying) return true
        if (attacker.isGuard) return GameConfig.beastConfig(attacker.beastType).ranged
        return false
    }

    private fun engageUnit(attacker: Unit, target: Unit, dt: Float) {
        val d = hypot(target.gx - attacker.gx, target.gy - attacker.gy)
        if (d > attacker.range) {
            moveTowardPoint(attacker, target.gx, target.gy, dt, stopDist = attacker.range * 0.9f)
            return
        }
        if (attacker.cooldown > 0f) return
        attacker.cooldown = attacker.interval
        var dmg = attacker.atk
        if (attacker.isGuard) {
            val cfg = GameConfig.beastConfig(attacker.beastType)
            if (cfg.skill == SkillType.BERSERK && attacker.hp < attacker.maxHp * 0.5f) {
                dmg *= 1f + cfg.skillParam
            }
            val aura = guards.any { o ->
                !o.dead && o.id != attacker.id && o.beastType == BeastType.BAIZE &&
                    hypot(o.gx - attacker.gx, o.gy - attacker.gy) <= 3f
            }
            if (aura) dmg *= 1.2f
            // 远程守卫走弹道，近战直接命中
            if (cfg.ranged) {
                projectiles.add(Projectile(nextId++, attacker.gx, attacker.gy, target.id, dmg, 0f))
                return
            }
            damageUnit(target, dmg)
            events.add(DefenseEvent(EventKind.HIT, target.gx, target.gy))
            when (cfg.skill) {
                SkillType.LIFESTEAL ->
                    attacker.hp = (attacker.hp + dmg * cfg.skillParam).coerceAtMost(attacker.maxHp)
                SkillType.BURN -> {
                    target.burnDps = cfg.skillParam
                    target.burnLeft = 4f
                }
                SkillType.DEVOUR -> if (target.dead) {
                    attacker.hp = (attacker.hp + attacker.maxHp * cfg.skillParam)
                        .coerceAtMost(attacker.maxHp)
                }
                else -> {}
            }
        } else {
            damageUnit(target, dmg)
            events.add(DefenseEvent(EventKind.HIT, target.gx, target.gy))
        }
    }

    // ---------------- 防御塔 ----------------

    private fun tickTowers(dt: Float) {
        for (b in buildings) {
            if (b.dead || b.rangeCells <= 0f) continue
            b.cooldown -= dt
            if (b.cooldown > 0f) continue
            val target = enemies.filter { e ->
                !e.dead && hypot(e.gx - b.centerX, e.gy - b.centerY) <= b.rangeCells &&
                    when (b.airGround) {
                        AirGround.AIR -> e.flying
                        AirGround.GROUND -> !e.flying
                        AirGround.BOTH -> true
                    }
            }.minByOrNull { hypot(it.gx - b.centerX, it.gy - b.centerY) } ?: continue
            b.cooldown = b.interval
            projectiles.add(
                Projectile(nextId++, b.centerX, b.centerY, target.id, b.damage, b.splashCells)
            )
        }
    }

    private fun tickProjectiles(dt: Float) {
        for (p in projectiles) {
            if (p.dead) continue
            val target = enemies.firstOrNull { it.id == p.targetId }
            if (target == null || target.dead) {
                p.dead = true
                continue
            }
            val dx = target.gx - p.gx
            val dy = target.gy - p.gy
            val d = hypot(dx, dy)
            val step = 14f * dt
            if (d <= step) {
                if (p.splashCells > 0f) {
                    for (e in enemies) {
                        if (!e.dead && hypot(e.gx - target.gx, e.gy - target.gy) <= p.splashCells) {
                            damageUnit(e, p.damage)
                            events.add(DefenseEvent(EventKind.HIT, e.gx, e.gy))
                        }
                    }
                } else {
                    damageUnit(target, p.damage)
                    events.add(DefenseEvent(EventKind.HIT, target.gx, target.gy))
                }
                p.dead = true
            } else {
                p.gx += dx / d * step
                p.gy += dy / d * step
            }
        }
    }

    // ---------------- 移动与寻路 ----------------

    private fun moveTowardBuilding(u: Unit, target: DBuilding, dt: Float) {
        if (u.flying) {
            steer(u, target.centerX, target.centerY, dt)
            return
        }
        val key = "b${target.uid}"
        u.repathTimer -= dt
        if (u.targetKey != key || u.path.isEmpty() || u.repathTimer <= 0f) {
            u.targetKey = key
            u.path = findPath(u) { cx, cy -> target.distanceTo(cx.toFloat(), cy.toFloat()) <= u.range + 0.05f }
            u.pathIndex = 0
            u.repathTimer = 0.8f
        }
        followPath(u, dt)
    }

    private fun moveTowardPoint(u: Unit, tx: Float, ty: Float, dt: Float, stopDist: Float) {
        val d = hypot(tx - u.gx, ty - u.gy)
        if (d <= stopDist) return
        if (u.flying) {
            steer(u, tx, ty, dt)
            return
        }
        val key = "p${tx.roundToInt()},${ty.roundToInt()}"
        u.repathTimer -= dt
        if (u.targetKey != key || u.path.isEmpty() || u.repathTimer <= 0f) {
            u.targetKey = key
            u.path = findPath(u) { cx, cy -> hypot(cx - tx, cy - ty) <= stopDist + 0.4f }
            u.pathIndex = 0
            u.repathTimer = 0.8f
        }
        followPath(u, dt)
    }

    private fun steer(u: Unit, tx: Float, ty: Float, dt: Float) {
        val dx = tx - u.gx
        val dy = ty - u.gy
        val d = hypot(dx, dy)
        if (d < 0.0001f) return
        val speed = speedOf(u)
        val step = minOf(d, speed * dt)
        u.gx += dx / d * step
        u.gy += dy / d * step
        updateFacing(u, dx, dy)
    }

    private fun followPath(u: Unit, dt: Float) {
        var remaining = speedOf(u) * dt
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
    }

    private fun speedOf(u: Unit): Float {
        if (u.isGuard) {
            val cfg = GameConfig.beastConfig(u.beastType)
            if (cfg.skill == SkillType.BERSERK && u.hp < u.maxHp * 0.5f) {
                return u.speed * (1f + cfg.skillParam)
            }
        }
        return u.speed
    }

    private fun updateFacing(u: Unit, dx: Float, dy: Float) {
        val screenDx = dx - dy
        if (abs(screenDx) > 0.001f) u.facing = if (screenDx > 0f) 1 else -1
    }

    /** 网格 BFS：绕开建筑占位，到达满足 goal 的格子 */
    private fun findPath(u: Unit, goal: (Int, Int) -> Boolean): List<Pair<Int, Int>> {
        val n = GameConfig.GRID_N
        val start = u.gx.roundToInt().coerceIn(0, n - 1) to u.gy.roundToInt().coerceIn(0, n - 1)
        val queue = ArrayDeque<Pair<Int, Int>>()
        val prev = mutableMapOf<Pair<Int, Int>, Pair<Int, Int>?>()
        val visited = mutableSetOf<Pair<Int, Int>>()
        queue.addLast(start)
        visited.add(start)
        prev[start] = null
        var found: Pair<Int, Int>? = null
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (goal(cur.first, cur.second)) {
                found = cur
                break
            }
            for ((dx, dy) in DIRS) {
                val nx = cur.first + dx
                val ny = cur.second + dy
                if (nx !in 0 until n || ny !in 0 until n) continue
                val next = nx to ny
                if (!visited.add(next)) continue
                if (isGroundBlocked(nx, ny)) continue
                prev[next] = cur
                queue.addLast(next)
            }
        }
        val end = found ?: return emptyList()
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

    // ---------------- 伤害与结算 ----------------

    private fun damageUnit(u: Unit, dmg: Float) {
        if (u.dead) return
        var left = dmg
        if (u.shield > 0f) {
            val absorbed = minOf(u.shield, left)
            u.shield -= absorbed
            left -= absorbed
        }
        u.hp -= left
        u.hitFlash = 1f
        if (u.hp <= 0f) {
            u.dead = true
            events.add(DefenseEvent(EventKind.UNIT_DIED, u.gx, u.gy))
        }
    }

    private fun destroyBuilding(b: DBuilding) {
        if (b.dead) return
        b.dead = true
        b.hp = 0f
        events.add(DefenseEvent(EventKind.BUILDING_DESTROYED, b.centerX, b.centerY))
    }

    private fun cleanup() {
        val deadGuards = guards.count { it.dead }
        if (deadGuards > 0) {
            guardDeaths += deadGuards
            guards.removeAll { it.dead }
        }
        val deadEnemies = enemies.count { it.dead }
        if (deadEnemies > 0) {
            enemiesKilled += deadEnemies
            enemies.removeAll { it.dead }
        }
        projectiles.removeAll { it.dead }
    }

    private fun checkEnd() {
        if (result != null) return
        if (!hallAlive) {
            finish(false)
            return
        }
        if (spawnQueue.isEmpty() && enemies.isEmpty()) {
            finish(true)
            return
        }
        if (timeLeft <= 0f) finish(true)
    }

    private fun finish(won: Boolean) {
        if (result != null) return
        val destroyed = buildings.filter { it.dead }
        result = DefenseResult(
            won = won,
            destroyedUids = destroyed.map { it.uid },
            destroyedTypes = destroyed.map { it.type },
            guardDeaths = guardDeaths,
            survivors = guards.filter { !it.dead }.groupingBy { it.beastType }.eachCount(),
            enemiesKilled = enemiesKilled,
            reward = if (won) DefenseConfig.waveReward(budget) else Resources.ZERO,
            timeLeft = timeLeft.coerceAtLeast(0f)
        )
        events.add(DefenseEvent(if (won) EventKind.WIN else EventKind.LOSE, 20f, 20f))
    }

    private companion object {
        val DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    }
}

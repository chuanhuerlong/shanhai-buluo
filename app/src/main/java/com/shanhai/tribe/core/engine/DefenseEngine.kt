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
 * fix8-B：护甲公式/Debuff 上限（CombatMath/CombatStatus）、异兽技能按总案 4.2、
 * 七塔战斗行为与 5/10/15 进化（总案第六章，分支 branch 1=A/2=B，15 级未选默认 A）、
 * 防守统御按人口权重（housingSpace，总和 <= GameConfig.commandCap(state)）。
 * 守卫与进攻共用同一兽池：部署即扣除，战死永久消失，存活结算由 DefenseFlow 返还。
 * 机关俑营甲士为友方召唤（isSummon）：不占统御、不计守卫阵亡/存活返还。
 *
 * 引擎只读建筑布局、不直接改存档建筑；摧毁清单、损失比例与奖励经 [DefenseResult]
 * 交回上层结算（含战后护盾判定所需的建筑损失/守军损失比例）。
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
        val airGround: AirGround,
        /** 对空（BuildingConfig.canHitAir）；false = 仅对地 */
        val canHitAir: Boolean = true,
        /** 15 级进化分支 0未选/1=A/2=B */
        val branch: Int = 0
    ) {
        var cooldown: Float = 1.0f
        var dead: Boolean = false
        var hitFlash: Float = 0f
        val centerX: Float = gx + (fw - 1) / 2f
        val centerY: Float = gy + (fh - 1) / 2f
        val effBranch: Int get() = CombatMath.effectiveBranch(level, branch)
        var stackTargetId: Int = -1
        var atkStacks: Int = 0
        var shotCount: Int = 0
        var pulseCd: Float = 20f
        val reviveTimers = mutableListOf<Float>()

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
        val boss: Boolean = false,
        /** 基础护甲（守卫 BeastConfig.armor / 敌人 EnemyKind.armor / 甲士俑营等级） */
        val armor: Float = 0f,
        /** 圣兽（麒麟守卫） */
        val holy: Boolean = false,
        /** 机关俑营召唤甲士：不占统御、不计守卫生死 */
        val isSummon: Boolean = false,
        val summonTowerUid: Int = -1
    ) {
        var cooldown: Float = 0f
        var shield: Float = 0f
        var skillCd: Float = 4f
        val status = CombatStatus()
        /** 兼容旧字段 */
        val burnLeft: Float get() = status.burnLeft
        val burnDps: Float get() = status.burnDps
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
        var auraAtkMul: Float = 1f
        var auraArmor: Float = 0f
        var healCd: Float = 0f
        var stompCd: Float = 8f
        var lastHurtAt: Float = -99f
        var meleeReflect: Float = 0f
        var regenPerSec: Float = 0f
        var explodeAtkMul: Float = 0f
        var tauntCd: Float = 0f
        var isGiant: Boolean = false
        var tauntedById: Int = -1
        var tauntLeft: Float = 0f
        /** Boss 冲撞计时（v5.0 每 10 秒冲撞额外最大生命%伤害） */
        var bossChargeCd: Float = DefenseConfig.BOSS_CHARGE_INTERVAL_SEC
        /** Boss 受击保护：上次受伤结算时刻与保护期内累计待结算伤害 */
        var bossLastHurtAt: Float = -99f
        var bossPendingDamage: Float = 0f
        /** 妖术师治疗计时 */
        var shamanHealCd: Float = 2f

        val isHeavy: Boolean get() = CombatMath.isHeavy(armor)
        /** 圣兽/Boss：减疗上限 50% 等特殊判定 */
        val holyOrBoss: Boolean get() = holy || boss
    }

    data class ShotPayload(
        val towerType: BuildingType,
        val towerLevel: Int,
        val towerBranch: Int,
        val towerUid: Int,
        val heavyShot: Boolean = false,
        val missingHpFrac: Float = 0f,
        val fromGx: Float = 0f,
        val fromGy: Float = 0f,
        /** 灵韵15B 光环内击杀掉落 */
        val killDrop: Boolean = false
    )

    class Projectile(
        val id: Int,
        var gx: Float,
        var gy: Float,
        val targetId: Int,
        val damage: Float,
        val splashCells: Float,
        val payload: ShotPayload? = null
    ) {
        var dead: Boolean = false
    }

    class GroundZone(
        val gx: Float, val gy: Float, val radius: Float,
        var left: Float, val dps: Float, val healCut: Float
    )

    enum class EventKind { DEPLOY, HIT, BUILDING_DESTROYED, UNIT_DIED, WIN, LOSE }

    data class DefenseEvent(val kind: EventKind, val gx: Float, val gy: Float)

    data class DefenseResult(
        val won: Boolean,
        val destroyedUids: List<Int>,
        val destroyedTypes: List<BuildingType>,
        val guardDeaths: Int,
        /** 存活守卫（结算时返还异兽池，不含甲士） */
        val survivors: Map<BeastType, Int>,
        val enemiesKilled: Int,
        val reward: Resources,
        val timeLeft: Float,
        /** 战后护盾判定（总案 2.3）：建筑损失比例 / 守军损失比例 */
        val totalBuildings: Int = 0,
        val destroyedRatio: Float = 0f,
        val guardsDeployed: Int = 0,
        val guardLossRatio: Float = 0f,
        /** 大殿是否存活（v5.0：失败但大殿未毁发 35% 奖励、不重开；大殿归零才重开） */
        val hallAlive: Boolean = true
    )

    val buildings = mutableListOf<DBuilding>()
    val guards = mutableListOf<Unit>()
    val enemies = mutableListOf<Unit>()
    val projectiles = mutableListOf<Projectile>()
    val events = mutableListOf<DefenseEvent>()
    val zones = mutableListOf<GroundZone>()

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
    /** 守卫部署人口上限：统御值（8+4×(大殿-1)）与 GarrisonCap=min(军营人口,15+10×TH) 取更严（v5.0） */
    val commandCap: Int = DefenseConfig.deployCap(GameConfig.townHallLevel(state))
    private var guardsDeployedTotal = 0
    private val deployedByType = mutableMapOf<BeastType, Int>()
    private var lastShatterAt = -99f
    /** 灵韵15B 击杀掉落累计（灵露，结算封顶奖励 15%） */
    private var killDropDew = 0f

    init {
        for (b in state.buildings) {
            if (!b.placed() || b.level <= 0) continue
            val cfg = GameConfig.buildingConfig(b.type)
            val lv = b.level.coerceIn(1, cfg.hp.size.coerceAtLeast(1))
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
                    damage = if (tower) cfg.damage.getOrElse(lv - 1) { 0 }.toFloat() else 0f,
                    interval = interval,
                    rangeCells = cfg.rangeCells,
                    splashCells = cfg.splashCells,
                    airGround = cfg.airGround,
                    canHitAir = cfg.canHitAir,
                    branch = b.branch
                )
            )
        }
    }

    // ---------------- 部署守卫（统御按人口） ----------------

    fun commandUsed(): Int = guards.filter { !it.dead && !it.isSummon }
        .sumOf { GameConfig.beastConfig(it.beastType).housingSpace }

    fun holyDeployCap(): Int = GameConfig.maxQilin(state)

    fun canDeploy(type: BeastType): Boolean {
        if (result != null) return false
        val bs = state.beast(type)
        if (type == BeastType.QILIN && (deployedByType[type] ?: 0) >= holyDeployCap()) return false
        return bs.count > 0 && GameConfig.isBeastUnlocked(state, type) &&
            commandUsed() + GameConfig.beastConfig(type).housingSpace <= commandCap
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
        // v5.0 双重门控：有效等级/星级
        val effLevel = GameConfig.effectiveBeastLevel(state, bs.level)
        val effStars = GameConfig.effectiveBeastStars(state, bs.stars)
        val hp = cfg.hp(effLevel, effStars) * GameConfig.defenseHpBonus(state) *
            GameConfig.altarTechHpBonus(state)
        val camp = buildings.firstOrNull { it.type == BuildingType.BEAST_CAMP && !it.dead }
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
            atk = cfg.atk(effLevel, effStars), interval = cfg.atkInterval,
            speed = cfg.battleSpeedCells, range = cfg.battleRangeCells,
            flying = cfg.flying, armor = cfg.armor, holy = type == BeastType.QILIN
        )
        if (type == BeastType.XUANWU) {
            guard.shield = CombatMath.xuanwuShieldAmount(hp)
            guard.skillCd = 12f
        }
        guard.healCd = when (type) {
            BeastType.BAIZE -> 3f
            BeastType.YINGLONG -> 10f
            else -> 0f
        }
        if (spawn != null) { guard.rallyGx = gx.toFloat(); guard.rallyGy = gy.toFloat() }
        guards.add(guard)
        bs.count -= 1
        guardsDeployedTotal += 1
        deployedByType[type] = (deployedByType[type] ?: 0) + 1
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
        recomputeAuras()
        tickStatusesAndDots(dt)
        tickZones(dt)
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
                    atk = spec.atk,
                    interval = if (spec.boss) 1f / DefenseConfig.BOSS_ATK_PER_SEC else 1.0f,
                    speed = spec.kind.speedCells,
                    range = 1.15f, flying = spec.kind.flying, boss = spec.boss,
                    armor = spec.armor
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

    private fun recomputeAuras() {
        for (g in guards) {
            if (g.dead) continue
            g.auraAtkMul = if (guards.any { o ->
                    !o.dead && !o.isSummon && o.id != g.id && o.beastType == BeastType.BAIZE &&
                        hypot(o.gx - g.gx, o.gy - g.gy) <= CombatMath.BAIZE_AURA_CELLS
                }) CombatMath.BAIZE_AURA_ATK_MUL else 1f
            g.auraArmor = if (guards.any { o ->
                    !o.dead && !o.isSummon && o.beastType == BeastType.QILIN &&
                        hypot(o.gx - g.gx, o.gy - g.gy) <= CombatMath.QILIN_AURA_CELLS
                }) CombatMath.QILIN_AURA_ARMOR else 0f
        }
    }

    private fun tickStatusesAndDots(dt: Float) {
        for (u in enemies + guards) {
            if (u.dead) continue
            if (u.hitFlash > 0f) u.hitFlash = (u.hitFlash - dt * 4f).coerceAtLeast(0f)
            val st = u.status
            if (st.burnLeft > 0f && st.burnDps > 0f) damageUnit(u, st.burnDps * dt)
            if (!u.dead && st.poisonLeft > 0f && st.poisonDps > 0f) {
                damageUnit(u, st.poisonDps * dt, ignoreArmorFrac = st.poisonIgnoreArmor)
                if (!u.dead && st.poisonStacks >= 5) {
                    var trueDps = 0.012f * u.maxHp
                    if (u.holyOrBoss) trueDps = minOf(trueDps, 1.5f * st.poisonSrcAtk)
                    damageUnit(u, trueDps * dt, isTrue = true)
                }
                if (st.poisonSrcLevel >= 5 && st.poisonSrcBranch != 1) {
                    st.raiseArmorBreakFloor(0.20f, 0.2f)
                }
            }
            st.tick(dt)
            if (u.tauntLeft > 0f) { u.tauntLeft -= dt; if (u.tauntLeft <= 0f) u.tauntedById = -1 }
        }
    }

    private fun tickZones(dt: Float) {
        val it = zones.iterator()
        while (it.hasNext()) {
            val z = it.next()
            z.left -= dt
            if (z.left <= 0f) { it.remove(); continue }
            for (e in enemies) {
                if (!e.dead && !e.flying && hypot(e.gx - z.gx, e.gy - z.gy) <= z.radius) {
                    e.status.applyHealCut(z.healCut, 0.3f)
                    damageUnit(e, z.dps * dt)
                }
            }
        }
    }

    // ---------------- 敌方 AI ----------------

    private fun tickEnemies(dt: Float) {
        for (e in enemies) {
            if (e.dead) continue
            e.cooldown -= dt
            if (e.status.incapacitated) continue
            // v5.0 妖术师：每 2 秒治疗 4 格内血量百分比最低的友军 min(4%最大生命,80)
            if (e.enemyKind == EnemyKind.SHAMAN) {
                e.shamanHealCd -= dt
                if (e.shamanHealCd <= 0f) {
                    e.shamanHealCd = 2f
                    val patient = enemies.filter {
                        !it.dead && it.id != e.id && it.hp < it.maxHp &&
                            hypot(it.gx - e.gx, it.gy - e.gy) <= 4f
                    }.minByOrNull { it.hp / it.maxHp }
                    if (patient != null) {
                        healUnit(patient, DefenseConfig.shamanHealAmount(patient.maxHp))
                        events.add(DefenseEvent(EventKind.HIT, patient.gx, patient.gy))
                    }
                }
            }
            // 拦截：巨灵嘲讽优先；玄武嘲讽半径 3.5 格，其余守卫/甲士贴身 1.6 格
            val blocker = guards.filter { g ->
                !g.dead && canHit(e, g) &&
                    (g.id == e.tauntedById ||
                        hypot(g.gx - e.gx, g.gy - e.gy) <=
                        if (!g.isSummon && g.beastType == BeastType.XUANWU) 3.5f else 1.6f)
            }.let { list ->
                list.firstOrNull { it.id == e.tauntedById }
                    ?: list.minByOrNull { hypot(it.gx - e.gx, it.gy - e.gy) }
            }
            if (blocker != null) {
                engageUnit(e, blocker, dt)
                continue
            }
            val target = chooseBuildingTarget(e) ?: continue
            val dist = target.distanceTo(e.gx, e.gy)
            if (dist <= e.range) {
                if (e.cooldown <= 0f) {
                    e.cooldown = e.interval / (1f - CombatMath.clampSlowAtk(e.status.slowAtk))
                    // v5.0 Boss 对城墙 ×2.0、对塔 ×1.5、对大殿 ×1.0
                    val bossMul = if (!e.boss) 1f else when {
                        target.type == BuildingType.WALL -> 2.0f
                        GameConfig.isTower(target.type) -> 1.5f
                        else -> 1.0f
                    }
                    target.hp -= e.atk * (1f - e.status.atkCut) * bossMul
                    target.hitFlash = 1f
                    events.add(DefenseEvent(EventKind.HIT, target.centerX, target.centerY))
                    if (target.hp <= 0f) destroyBuilding(target)
                }
                // v5.0 Boss 冲撞：每 10 秒对当前目标额外造成最大生命 3%（大殿 2%）
                if (e.boss && !target.dead) {
                    e.bossChargeCd -= dt
                    if (e.bossChargeCd <= 0f) {
                        e.bossChargeCd = DefenseConfig.BOSS_CHARGE_INTERVAL_SEC
                        val frac = if (target.type == BuildingType.TOWN_HALL)
                            DefenseConfig.BOSS_CHARGE_HALL_FRAC else DefenseConfig.BOSS_CHARGE_FRAC
                        target.hp -= target.maxHp * frac
                        target.hitFlash = 1f
                        events.add(DefenseEvent(EventKind.HIT, target.centerX, target.centerY))
                        if (target.hp <= 0f) destroyBuilding(target)
                    }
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
        val target = (preferred.ifEmpty { alive }).minByOrNull { it.distanceTo(e.gx, e.gy) }
        // v5.0 封闭寻路：地面单位完全无路径时，自动攻击阻挡距离最短的城墙
        if (!e.flying && target != null && target.type != BuildingType.WALL &&
            !hasGroundPath(e, target)) {
            val wall = alive.filter { it.type == BuildingType.WALL }
                .minByOrNull { it.distanceTo(e.gx, e.gy) }
            if (wall != null) return wall
        }
        return target
    }

    /** 地面可达性检查（BFS，目标射程内任一格可达即有路径） */
    private fun hasGroundPath(u: Unit, target: DBuilding): Boolean {
        val n = GameConfig.GRID_N
        val start = u.gx.roundToInt().coerceIn(0, n - 1) to u.gy.roundToInt().coerceIn(0, n - 1)
        if (target.distanceTo(start.first.toFloat(), start.second.toFloat()) <= u.range + 0.05f) return true
        val queue = ArrayDeque<Pair<Int, Int>>()
        val visited = mutableSetOf(start)
        queue.addLast(start)
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            for ((dx, dy) in DIRS) {
                val nx = cur.first + dx; val ny = cur.second + dy
                if (nx !in 0 until n || ny !in 0 until n) continue
                val next = nx to ny
                if (!visited.add(next)) continue
                if (isGroundBlocked(nx, ny)) continue
                if (target.distanceTo(nx.toFloat(), ny.toFloat()) <= u.range + 0.05f) return true
                queue.addLast(next)
            }
        }
        return false
    }

    // ---------------- 守卫 AI ----------------

    private fun tickGuards(dt: Float) {
        for (g in guards) {
            if (g.dead) continue
            g.cooldown -= dt
            if (g.isSummon) { tickSummon(g, dt); continue }
            tickGuardSkills(g, dt)
            if (g.dead) continue
            if (g.rallyGx >= 0f) {
                if (hypot(g.rallyGx - g.gx, g.rallyGy - g.gy) <= 0.35f) {
                    g.rallyGx = -1f; g.rallyGy = -1f; g.path = emptyList(); g.targetKey = ""
                } else {
                    moveTowardPoint(g, g.rallyGx, g.rallyGy, dt, stopDist = 0.2f)
                    continue
                }
            }
            if (g.status.incapacitated) continue
            // 白泽：有伤员且不在光环内先靠拢治疗（治疗由 3 秒计时结算），无伤员攻击最近
            if (g.beastType == BeastType.BAIZE) {
                val patient = guards.filter { !it.dead && it.id != g.id && it.hp < it.maxHp }
                    .minByOrNull { it.hp / it.maxHp }
                if (patient != null &&
                    hypot(patient.gx - g.gx, patient.gy - g.gy) > CombatMath.BAIZE_AURA_CELLS) {
                    moveTowardPoint(g, patient.gx, patient.gy, dt, stopDist = 3.0f)
                    continue
                }
            }
            // 祸斗守卫：冲向敌方重甲（无重甲取最近）自爆
            if (g.beastType == BeastType.HUODAO) {
                val target = chooseGuardTarget(g) ?: continue
                if (hypot(target.gx - g.gx, target.gy - g.gy) <= g.range + 0.1f) {
                    explodeHuodaoGuard(g)
                } else {
                    moveTowardPoint(g, target.gx, target.gy, dt, stopDist = g.range * 0.9f)
                }
                continue
            }
            val target = chooseGuardTarget(g) ?: continue
            engageUnit(g, target, dt)
        }
    }

    private fun tickGuardSkills(g: Unit, dt: Float) {
        when (g.beastType) {
            BeastType.XUANWU -> {
                g.skillCd -= dt
                if (g.skillCd <= 0f) {
                    g.shield = CombatMath.refreshedShield(g.shield, g.maxHp)
                    g.skillCd = 12f
                }
            }
            BeastType.BAIZE -> {
                g.healCd -= dt
                if (g.healCd <= 0f) {
                    g.healCd = 3f
                    val patient = guards.filter {
                        !it.dead && hypot(it.gx - g.gx, it.gy - g.gy) <= CombatMath.BAIZE_AURA_CELLS
                    }.minByOrNull { it.hp / it.maxHp }
                    if (patient != null && patient.hp < patient.maxHp) {
                        healUnit(patient, 0.12f * patient.maxHp)
                        events.add(DefenseEvent(EventKind.HIT, patient.gx, patient.gy))
                    }
                }
            }
            BeastType.YINGLONG -> {
                g.healCd -= dt
                if (g.healCd <= 0f) {
                    g.healCd = 10f
                    val patients = guards.filter {
                        !it.dead && hypot(it.gx - g.gx, it.gy - g.gy) <= 3.0f
                    }.sortedBy { it.hp / it.maxHp }.take(4)
                    for (p in patients) healUnit(p, 0.12f * g.maxHp)
                }
            }
            BeastType.QILIN -> {
                g.stompCd -= dt
                if (g.stompCd <= 0f) {
                    g.stompCd = 8f
                    val dmg = 1.8f * g.atk * g.auraAtkMul
                    for (e in enemies) {
                        if (!e.dead && hypot(e.gx - g.gx, e.gy - g.gy) <= 2.0f) {
                            damageUnit(e, dmg, killer = g)
                            e.status.applyStun(0.6f)
                        }
                    }
                    events.add(DefenseEvent(EventKind.HIT, g.gx, g.gy))
                }
            }
            else -> {}
        }
    }

    private fun explodeHuodaoGuard(g: Unit) {
        // v5.0：6×攻击 + 8% 当前生命真伤；Boss 免疫祸斗百分比真伤（只吃 6×攻击）
        for (e in enemies) {
            if (!e.dead && hypot(e.gx - g.gx, e.gy - g.gy) <= CombatMath.HUODAO_RADIUS) {
                damageUnit(e, 6f * g.atk, killer = g)
                if (!e.dead && !e.boss) {
                    damageUnit(e, CombatMath.huodaoTrueDamage(e.hp), isTrue = true, killer = g)
                }
            }
        }
        events.add(DefenseEvent(EventKind.HIT, g.gx, g.gy))
        g.hp = 0f
        onUnitDied(g, null)
    }

    private fun tickSummon(g: Unit, dt: Float) {
        if (g.regenPerSec > 0f && elapsed - g.lastHurtAt >= 3f) {
            g.hp = (g.hp + g.regenPerSec * g.maxHp * dt).coerceAtMost(g.maxHp)
        }
        if (g.isGiant) {
            g.tauntCd -= dt
            if (g.tauntCd <= 0f) {
                g.tauntCd = 10f
                for (e in enemies) {
                    if (!e.dead && hypot(e.gx - g.gx, e.gy - g.gy) <= 3.5f) {
                        e.tauntedById = g.id; e.tauntLeft = 3f
                        e.status.applyStun(0.8f)
                    }
                }
            }
        }
        if (g.status.incapacitated) return
        val target = enemies.filter { !it.dead && !it.flying }
            .minByOrNull { hypot(it.gx - g.gx, it.gy - g.gy) } ?: return
        engageUnit(g, target, dt)
    }

    /** 守卫选敌：按岗位镜像（护塔/拦截掠夺/点杀Boss/清杂兵/空中拦截/重甲/堵口） */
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
            BeastType.TAOTIE -> alive.minByOrNull { it.hp }
            BeastType.YINGLONG, BeastType.ZHUQUE ->
                nearest(alive.filter { it.flying }) ?: nearest(alive)
            BeastType.HUODAO, BeastType.QILIN ->
                nearest(alive.filter { it.boss || it.isHeavy }) ?: nearest(alive)
            else -> nearest(alive)
        }
    }

    private fun canHit(attacker: Unit, target: Unit): Boolean {
        if (!target.flying) return true
        if (attacker.flying) return true
        if (attacker.isGuard && !attacker.isSummon) {
            return GameConfig.beastConfig(attacker.beastType).ranged
        }
        return false
    }

    /** 穷奇狂暴攻速（修正旧版误写为伤害加成）：<50% 血攻速+50%，减速 clamp 后叠乘 */
    private fun intervalOf(u: Unit): Float {
        var iv = u.interval
        if (u.isGuard && !u.isSummon && u.beastType == BeastType.QIONGQI &&
            u.hp < u.maxHp * 0.5f) iv /= 1.5f
        iv /= 1f - CombatMath.clampSlowAtk(u.status.slowAtk)
        return iv
    }

    private fun engageUnit(attacker: Unit, target: Unit, dt: Float) {
        val d = hypot(target.gx - attacker.gx, target.gy - attacker.gy)
        if (d > attacker.range) {
            moveTowardPoint(attacker, target.gx, target.gy, dt, stopDist = attacker.range * 0.9f)
            return
        }
        if (attacker.cooldown > 0f) return
        attacker.cooldown = intervalOf(attacker)
        if (!attacker.isGuard) {
            damageUnit(target, attacker.atk * (1f - attacker.status.atkCut), killer = attacker)
            events.add(DefenseEvent(EventKind.HIT, target.gx, target.gy))
            return
        }
        val dmg = attacker.atk * attacker.auraAtkMul * (1f - attacker.status.atkCut)
        val wasAlive = !target.dead
        damageUnit(target, dmg, killer = attacker)
        events.add(DefenseEvent(EventKind.HIT, target.gx, target.gy))
        if (attacker.isSummon) return
        val cfg = GameConfig.beastConfig(attacker.beastType)
        when (cfg.skill) {
            SkillType.LIFESTEAL -> healUnit(attacker, dmg * 0.25f)
            SkillType.BURN -> if (wasAlive) {
                target.status.applyBurn(CombatMath.burnDps(attacker.atk))
            }
            SkillType.PIERCE -> {
                val second = enemies.filter { !it.dead && it.id != target.id && canHit(attacker, it) }
                    .minByOrNull { hypot(it.gx - target.gx, it.gy - target.gy) }
                    ?.takeIf { hypot(it.gx - target.gx, it.gy - target.gy) <= 2f }
                if (second != null) damageUnit(second, dmg, killer = attacker)
            }
            else -> {}
        }
    }

    // ---------------- 防御塔（七塔） ----------------

    private fun lingyunAuraFor(b: DBuilding): CombatMath.LingyunAura? =
        CombatMath.bestLingyunAura(
            buildings.filter {
                !it.dead && it.type == BuildingType.LINGYUN_DISK && it.uid != b.uid &&
                    hypot(it.centerX - b.centerX, it.centerY - b.centerY) <= CombatMath.LINGYUN_AURA_CELLS
            }.map { CombatMath.lingyunAura(it.level, it.branch) }
        )

    private fun tickTowers(dt: Float) {
        for (b in buildings) {
            if (b.dead || b.type != BuildingType.LINGYUN_DISK) continue
            if (b.level >= 15 && b.effBranch == 1) {
                b.pulseCd -= dt
                if (b.pulseCd <= 0f) {
                    b.pulseCd = 20f
                    for (o in buildings) {
                        if (!o.dead && o.uid != b.uid && GameConfig.isTower(o.type) &&
                            hypot(o.centerX - b.centerX, o.centerY - b.centerY) <= CombatMath.LINGYUN_AURA_CELLS) {
                            o.cooldown = (o.cooldown - 2f).coerceAtLeast(0f)
                        }
                    }
                }
            }
        }
        for (b in buildings) {
            if (b.dead || !GameConfig.isTower(b.type)) continue
            when (b.type) {
                BuildingType.LINGYUN_DISK -> continue
                BuildingType.YONG_CAMP -> tickYongCamp(b, dt)
                BuildingType.HANYU_TOWER -> tickHanyu(b, dt)
                else -> tickShootingTower(b, dt)
            }
        }
    }

    private fun tickYongCamp(b: DBuilding, dt: Float) {
        val cfg = GameConfig.buildingConfig(b.type)
        val desired = CombatMath.yongSoldierCount(b.level, b.branch)
        val alive = guards.count { !it.dead && it.isSummon && it.summonTowerUid == b.uid }
        for (i in b.reviveTimers.indices) b.reviveTimers[i] -= dt
        b.reviveTimers.removeAll { it <= 0f }
        var toSpawn = desired - alive - b.reviveTimers.size
        while (toSpawn > 0) {
            spawnSummon(b, cfg)
            toSpawn--
        }
    }

    private fun spawnSummon(b: DBuilding, cfg: GameConfig.BuildingConfig) {
        val soldierHpBase = cfg.summonHp.getOrElse((b.level - 1).coerceIn(0, cfg.summonHp.lastIndex)) { 260 }.toFloat()
        val hpMul = when {
            b.level >= 15 && b.effBranch == 1 -> 2.2f
            b.level >= 15 -> 0.85f
            else -> 1f
        }
        val hp = soldierHpBase * hpMul
        val g = Unit(
            id = nextId++, isGuard = true, beastType = BeastType.TAOTIE, enemyKind = null,
            gx = b.centerX + (rnd.nextFloat() - 0.5f) * 2f,
            gy = b.centerY + (b.fh / 2f + 0.8f),
            hp = hp, maxHp = hp, atk = CombatMath.yongSoldierAtk(b.level), // v5.0 甲士18×1.09^(L-1)
            interval = if (b.interval > 0f) b.interval else 1.25f,
            speed = 1.8f, range = 1.15f, flying = false,
            armor = CombatMath.yongSoldierArmor(b.level, b.branch),
            isSummon = true, summonTowerUid = b.uid
        )
        if (b.level >= 10) { g.regenPerSec = 0.08f; g.meleeReflect = 0.15f }
        if (b.level >= 15 && b.effBranch == 1) { g.isGiant = true; g.tauntCd = 10f }
        if (b.level >= 15 && b.effBranch == 2) g.explodeAtkMul = 2.5f
        guards.add(g)
    }

    private fun tickHanyu(b: DBuilding, dt: Float) {
        if (b.level >= 15 && b.effBranch == 1) {
            for (e in enemies) {
                if (!e.dead && hypot(e.gx - b.centerX, e.gy - b.centerY) <= 3.0f) {
                    e.status.applySlow(0.35f, 0.20f, 0.3f)
                    e.status.applyVulnerable(0.20f, 0.3f)
                }
            }
        }
        b.cooldown -= dt
        if (b.cooldown > 0f) return
        val aura = lingyunAuraFor(b)
        b.cooldown = b.interval / (1f + (aura?.atkSpeedBonus ?: 0f))
        b.shotCount += 1
        val slowMove = if (b.level >= 5) 0.35f else 0.25f
        val slowAtk = if (b.level >= 5) 0.20f else 0f
        val freezeRoll = b.level >= 10 && b.shotCount % 3 == 0
        for (e in enemies) {
            if (e.dead || hypot(e.gx - b.centerX, e.gy - b.centerY) > 3.0f) continue
            if (!CombatMath.towerCanHit(b.canHitAir, e.flying)) continue
            e.status.applySlow(slowMove, slowAtk, 2.5f)
            if (freezeRoll && rnd.nextFloat() < 0.20f) {
                e.status.applyFreeze(if (e.holyOrBoss) 0.5f else 1.0f)
            }
            damageUnit(e, b.damage * (1f + (aura?.damageBonus ?: 0f)),
                killDrop = aura?.killDrop == true)
            events.add(DefenseEvent(EventKind.HIT, e.gx, e.gy))
        }
    }

    private fun tickShootingTower(b: DBuilding, dt: Float) {
        b.cooldown -= dt
        if (b.cooldown > 0f) return
        val aura = lingyunAuraFor(b)
        val range = b.rangeCells * (1f + (aura?.rangeBonus ?: 0f))
        val target = enemies.filter { e ->
            !e.dead && hypot(e.gx - b.centerX, e.gy - b.centerY) <= range &&
                CombatMath.towerCanHit(b.canHitAir, e.flying)
        }.minByOrNull { hypot(it.gx - b.centerX, it.gy - b.centerY) } ?: return

        b.shotCount += 1
        var atkSpeedMul = 1f + (aura?.atkSpeedBonus ?: 0f)
        if (b.type == BuildingType.QINGLUAN_TOWER && b.level >= 10) {
            atkSpeedMul *= 1f + 0.04f * b.atkStacks
        }
        b.cooldown = b.interval / atkSpeedMul

        var dmg = b.damage * (1f + (aura?.damageBonus ?: 0f))
        if (aura != null && aura.critChance > 0f && rnd.nextFloat() < aura.critChance) {
            dmg *= aura.critMul
        }
        var missingHpFrac = 0f
        var heavyShot = false
        when (b.type) {
            BuildingType.QINGLUAN_TOWER ->
                if (b.level >= 15 && b.effBranch == 1 && b.atkStacks >= 10 && b.shotCount % 5 == 0) {
                    dmg *= 1.5f
                    missingHpFrac = 0.03f
                }
            BuildingType.LEI_DRUM -> {
                val heavyEvery = if (b.level >= 15 && b.effBranch == 2) 3 else 4
                heavyShot = b.level >= 10 && b.shotCount % heavyEvery == 0
            }
            else -> {}
        }
        val payload = ShotPayload(
            b.type, b.level, b.branch, b.uid, heavyShot, missingHpFrac,
            b.centerX, b.centerY, killDrop = aura?.killDrop == true
        )
        projectiles.add(Projectile(nextId++, b.centerX, b.centerY, target.id, dmg, b.splashCells, payload))
        if (b.type == BuildingType.QINGLUAN_TOWER && b.level >= 5 && rnd.nextFloat() < 0.20f) {
            projectiles.add(Projectile(nextId++, b.centerX, b.centerY, target.id, dmg * 0.5f, 0f, payload))
        }
    }

    private fun tickProjectiles(dt: Float) {
        for (p in projectiles) {
            if (p.dead) continue
            val target = enemies.firstOrNull { it.id == p.targetId }
            if (target == null || target.dead) { p.dead = true; continue }
            val dx = target.gx - p.gx
            val dy = target.gy - p.gy
            val d = hypot(dx, dy)
            val step = 14f * dt
            if (d <= step) {
                resolveShot(p, target)
                p.dead = true
            } else {
                p.gx += dx / d * step
                p.gy += dy / d * step
            }
        }
    }

    private fun resolveShot(p: Projectile, target: Unit) {
        val pl = p.payload
        if (pl == null) { damageUnit(target, p.damage); return }
        when (pl.towerType) {
            BuildingType.QINGLUAN_TOWER -> {
                val tower = buildings.firstOrNull { it.uid == pl.towerUid }
                if (tower != null && tower.level >= 10) {
                    if (tower.stackTargetId == target.id) {
                        tower.atkStacks = minOf(10, tower.atkStacks + 1)
                    } else {
                        tower.stackTargetId = target.id
                        tower.atkStacks = 1
                    }
                }
                var dmg = p.damage
                if (pl.missingHpFrac > 0f) {
                    var bonus = (target.maxHp - target.hp) * pl.missingHpFrac
                    if (target.holyOrBoss) bonus = minOf(bonus, 2.0f * dmg / 1.5f)
                    dmg += bonus
                }
                val wasAlive = !target.dead
                damageUnit(target, dmg, killDrop = pl.killDrop)
                events.add(DefenseEvent(EventKind.HIT, target.gx, target.gy))
                if (tower != null && wasAlive && target.dead &&
                    tower.level >= 15 && tower.effBranch == 1) {
                    tower.atkStacks /= 2
                    tower.stackTargetId = -1
                }
                if (pl.towerLevel >= 15 &&
                    CombatMath.effectiveBranch(pl.towerLevel, pl.towerBranch) == 2) {
                    val dx = target.gx - pl.fromGx
                    val dy = target.gy - pl.fromGy
                    val len = hypot(dx, dy).coerceAtLeast(0.001f)
                    val ux = dx / len; val uy = dy / len
                    val pierced = enemies.filter { u ->
                        if (u.dead || u.id == target.id) return@filter false
                        val bx = u.gx - pl.fromGx; val by = u.gy - pl.fromGy
                        val along = bx * ux + by * uy
                        val perp = abs(bx * uy - by * ux)
                        along > len && along <= len + 3.5f && perp <= 0.8f
                    }.sortedBy { hypot(it.gx - pl.fromGx, it.gy - pl.fromGy) }.take(2)
                    for (u in pierced) {
                        val distCells = hypot(u.gx - pl.fromGx, u.gy - pl.fromGy)
                        val bonus = 1f + 0.04f * distCells
                        damageUnit(u, p.damage * bonus, killDrop = pl.killDrop)
                        events.add(DefenseEvent(EventKind.HIT, u.gx, u.gy))
                    }
                }
            }
            BuildingType.LEI_DRUM -> {
                val radius = 2.2f * if (pl.heavyShot) 1.3f else 1f
                val branchB = pl.towerLevel >= 15 &&
                    CombatMath.effectiveBranch(pl.towerLevel, pl.towerBranch) == 2
                val hit = enemies.filter { !it.dead && hypot(it.gx - target.gx, it.gy - target.gy) <= radius }
                for (u in hit) {
                    var dmg = p.damage
                    if (branchB && pl.heavyShot && CombatMath.isHeavy(u.armor)) dmg *= 1.35f
                    val arc = pl.towerLevel >= 15 && !branchB &&
                        u.status.electricLeft > 0f && u.status.electricCd <= 0f
                    damageUnit(u, dmg, shieldMul = if (branchB && pl.heavyShot) 2f else 1f,
                        isSplash = u.id != target.id, killDrop = pl.killDrop)
                    if (arc) {
                        u.status.electricCd = 1.5f
                        for (o in enemies) {
                            if (!o.dead && hypot(o.gx - u.gx, o.gy - u.gy) <= 1.5f) {
                                damageUnit(o, p.damage * 0.35f, isSplash = true, killDrop = pl.killDrop)
                            }
                        }
                    }
                    if (pl.towerLevel >= 15 && !branchB) u.status.applyElectric(4f)
                    if (pl.heavyShot) u.status.applyDiminishingStun(0.6f)
                    events.add(DefenseEvent(EventKind.HIT, u.gx, u.gy))
                }
                if (pl.towerLevel >= 5) {
                    val chain = enemies.filter { u ->
                        !u.dead && u !in hit && hypot(u.gx - target.gx, u.gy - target.gy) <= 2.5f
                    }.sortedBy { hypot(it.gx - target.gx, it.gy - target.gy) }.take(2)
                    for (u in chain) {
                        damageUnit(u, p.damage * 0.55f, isSplash = true, killDrop = pl.killDrop)
                        events.add(DefenseEvent(EventKind.HIT, u.gx, u.gy))
                    }
                }
            }
            BuildingType.XUANWU_CANNON -> {
                val branch = CombatMath.effectiveBranch(pl.towerLevel, pl.towerBranch)
                val ignore = if (pl.towerLevel >= 10) 0.25f else 0f
                val hit = enemies.filter {
                    !it.dead && !it.flying && hypot(it.gx - target.gx, it.gy - target.gy) <= 2.0f
                }
                for (u in hit) {
                    val dist = hypot(u.gx - target.gx, u.gy - target.gy)
                    var dmg = p.damage * CombatMath.xuanwuCannonMul(dist, u.armor)
                    if (pl.towerLevel >= 15 && branch == 2) {
                        if (u.holyOrBoss) dmg *= 1.35f
                        if (u.hp < u.maxHp * 0.12f) {
                            damageUnit(u, u.hp + u.shield + 1f, isTrue = true, killDrop = pl.killDrop)
                            events.add(DefenseEvent(EventKind.HIT, u.gx, u.gy))
                            continue
                        }
                    }
                    damageUnit(u, dmg, ignoreArmorFrac = ignore,
                        isSplash = u.id != target.id, killDrop = pl.killDrop)
                    events.add(DefenseEvent(EventKind.HIT, u.gx, u.gy))
                    if (pl.towerLevel >= 5 && !u.dead && !CombatMath.isHeavy(u.armor)) {
                        val dx = u.gx - target.gx; val dy = u.gy - target.gy
                        val d = hypot(dx, dy).coerceAtLeast(0.001f)
                        u.gx = (u.gx + dx / d * 0.8f).coerceIn(0f, GameConfig.GRID_N - 1f)
                        u.gy = (u.gy + dy / d * 0.8f).coerceIn(0f, GameConfig.GRID_N - 1f)
                        u.status.applyStun(0.25f)
                        u.path = emptyList(); u.targetKey = ""
                    }
                }
                if (pl.towerLevel >= 15 && branch == 1) {
                    zones.add(GroundZone(target.gx, target.gy, 2.2f, 5f, p.damage * 0.18f, 0.5f))
                }
            }
            BuildingType.CHIZHANG_DING -> {
                val branch = CombatMath.effectiveBranch(pl.towerLevel, pl.towerBranch)
                val radius = if (p.splashCells > 0f) p.splashCells else 2.2f
                val hit = enemies.filter {
                    !it.dead && !it.flying && hypot(it.gx - target.gx, it.gy - target.gy) <= radius
                }
                for (u in hit) {
                    applyChizhangPoison(u, p.damage, pl.towerLevel, branch)
                    events.add(DefenseEvent(EventKind.HIT, u.gx, u.gy))
                }
            }
            else -> damageUnit(target, p.damage, killDrop = pl.killDrop)
        }
    }

    private fun applyChizhangPoison(u: Unit, atk: Float, towerLevel: Int, branch: Int) {
        val st = u.status
        when {
            towerLevel >= 15 && branch == 1 ->
                st.applyPoisonStack(0.4f * atk, 4f, 0.25f, atk)
            towerLevel >= 15 && branch == 2 -> {
                st.applyPoison(0.4f * atk, 4f, 0.25f, towerLevel, branch, atk)
                st.raiseArmorBreakFloor(0.40f, 4f)
                st.applyAtkCut(0.25f, 4f)
                st.applyHealCut(1.0f, 4f)
            }
            else -> {
                st.applyPoison(0.4f * atk, 4f, 0.25f, towerLevel, branch, atk)
                if (towerLevel >= 5) st.raiseArmorBreakFloor(0.20f, 4f)
            }
        }
    }

    // ---------------- 移动与寻路 ----------------

    private fun moveTowardBuilding(u: Unit, target: DBuilding, dt: Float) {
        if (u.flying) { steer(u, target.centerX, target.centerY, dt); return }
        val key = "b${target.uid}"
        u.repathTimer -= dt
        if (u.targetKey != key || u.path.isEmpty() || u.repathTimer <= 0f) {
            u.targetKey = key
            u.path = findPath(u) { cx, cy -> target.distanceTo(cx.toFloat(), cy.toFloat()) <= u.range + 0.05f }
            u.pathIndex = 0
            u.repathTimer = 0.8f
        }
        followPath(u, dt)
        // 兜底直行：所在格已是寻路目标格（路径为空）但实际位置仍超射程时，
        // 朝建筑占位边缘最近点直行，否则单位会原地卡死（同 BattleEngine）
        if (u.pathIndex >= u.path.size && target.distanceTo(u.gx, u.gy) > u.range) {
            val tx = u.gx.coerceIn(target.gx.toFloat(), (target.gx + target.fw - 1).toFloat())
            val ty = u.gy.coerceIn(target.gy.toFloat(), (target.gy + target.fh - 1).toFloat())
            steerGround(u, tx, ty, dt)
        }
    }

    private fun moveTowardPoint(u: Unit, tx: Float, ty: Float, dt: Float, stopDist: Float) {
        val d = hypot(tx - u.gx, ty - u.gy)
        if (d <= stopDist) return
        if (u.flying) { steer(u, tx, ty, dt); return }
        val key = "p${tx.roundToInt()},${ty.roundToInt()}"
        u.repathTimer -= dt
        if (u.targetKey != key || u.path.isEmpty() || u.repathTimer <= 0f) {
            u.targetKey = key
            u.path = findPath(u) { cx, cy -> hypot(cx - tx, cy - ty) <= stopDist + 0.4f }
            u.pathIndex = 0
            u.repathTimer = 0.8f
        }
        followPath(u, dt)
        if (u.pathIndex >= u.path.size && hypot(tx - u.gx, ty - u.gy) > stopDist) {
            steerGround(u, tx, ty, dt)
        }
    }

    /** 地面直行一小步（不踏入建筑占格），寻路路径为空/走完时的兜底 */
    private fun steerGround(u: Unit, tx: Float, ty: Float, dt: Float) {
        val dx = tx - u.gx; val dy = ty - u.gy
        val d = hypot(dx, dy)
        if (d < 0.0001f) return
        val step = minOf(d, speedOf(u) * dt)
        val nx = u.gx + dx / d * step; val ny = u.gy + dy / d * step
        if (isGroundBlocked(nx.roundToInt(), ny.roundToInt())) return
        u.gx = nx; u.gy = ny
        updateFacing(u, dx, dy)
    }

    /** 穷奇狂暴移速+50%（<50%血）；减速上限 clamp */
    private fun speedOf(u: Unit): Float {
        var s = u.speed
        if (u.isGuard && !u.isSummon && u.beastType == BeastType.QIONGQI &&
            u.hp < u.maxHp * 0.5f) s *= 1.5f
        s *= 1f - CombatMath.clampSlowMove(u.status.slowMove)
        return s
    }

    private fun steer(u: Unit, tx: Float, ty: Float, dt: Float) {
        val dx = tx - u.gx
        val dy = ty - u.gy
        val d = hypot(dx, dy)
        if (d < 0.0001f) return
        val step = minOf(d, speedOf(u) * dt)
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
                u.gx = nx.toFloat(); u.gy = ny.toFloat()
                remaining -= d; u.pathIndex += 1
                updateFacing(u, dx, dy)
            } else {
                u.gx += dx / d * remaining
                u.gy += dy / d * remaining
                updateFacing(u, dx, dy)
                remaining = 0f
            }
        }
    }

    private fun updateFacing(u: Unit, dx: Float, dy: Float) {
        val screenDx = dx - dy
        if (abs(screenDx) > 0.001f) u.facing = if (screenDx > 0f) 1 else -1
    }

    private fun findPath(u: Unit, goal: (Int, Int) -> Boolean): List<Pair<Int, Int>> {
        val n = GameConfig.GRID_N
        val start = u.gx.roundToInt().coerceIn(0, n - 1) to u.gy.roundToInt().coerceIn(0, n - 1)
        val queue = ArrayDeque<Pair<Int, Int>>()
        val prev = mutableMapOf<Pair<Int, Int>, Pair<Int, Int>?>()
        val visited = mutableSetOf<Pair<Int, Int>>()
        queue.addLast(start); visited.add(start); prev[start] = null
        var found: Pair<Int, Int>? = null
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (goal(cur.first, cur.second)) { found = cur; break }
            for ((dx, dy) in DIRS) {
                val nx = cur.first + dx; val ny = cur.second + dy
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

    /**
     * 单位伤害统一入口：护甲公式 → 溅射减免科技（灵甲护体，仅守卫异兽）→ 护盾吸收。
     * [killDrop] 灵韵15B 光环内塔击杀掉落累计。
     */
    private fun damageUnit(
        u: Unit,
        raw: Float,
        ignoreArmorFrac: Float = 0f,
        isSplash: Boolean = false,
        isTrue: Boolean = false,
        shieldMul: Float = 1f,
        killer: Unit? = null,
        killDrop: Boolean = false
    ): Float {
        if (u.dead || raw <= 0f) return 0f
        // v5.0 Boss 受击间隔保护 0.5 秒：保护期内伤害累计、到期一次性结算（不丢伤害）
        if (u.boss && elapsed - u.bossLastHurtAt < DefenseConfig.BOSS_HURT_GUARD_SEC) {
            u.bossPendingDamage += raw
            return 0f
        }
        var effectiveRaw = raw
        if (u.boss) {
            effectiveRaw += u.bossPendingDamage
            u.bossPendingDamage = 0f
            u.bossLastHurtAt = elapsed
        }
        var dmg = if (isTrue) CombatMath.trueDamage(effectiveRaw, u.status.vulnerable)
        else CombatMath.damageAfterArmor(
            effectiveRaw, u.armor, u.status.armorBreak, u.status.vulnerable,
            ignoreArmorFrac, u.auraArmor
        )
        if (isSplash && u.isGuard && !u.isSummon) dmg *= GameConfig.splashDamageTakenMul(state)
        var left = dmg
        if (!isTrue && u.shield > 0f) {
            val absorbed = minOf(u.shield, left * shieldMul)
            u.shield -= absorbed
            left -= absorbed / shieldMul
        }
        u.hp -= left
        u.hitFlash = 1f
        u.lastHurtAt = elapsed
        // 甲士10级反弹近战伤害（敌方近战攻击甲士时）
        if (u.isSummon && u.meleeReflect > 0f && killer != null && !killer.isGuard && !killer.flying) {
            damageUnit(killer, raw * u.meleeReflect)
        }
        if (u.hp <= 0f) {
            if (killDrop && !u.isGuard) {
                killDropDew += DefenseConfig.unitPower(u.maxHp, u.atk) * 0.2f
            }
            onUnitDied(u, killer)
        }
        return dmg
    }

    private fun onUnitDied(u: Unit, killer: Unit?) {
        if (u.dead) return
        val wasFrozen = u.status.freezeLeft > 0f
        val poisonSrcLevel = u.status.poisonSrcLevel
        val poisonSrcBranch = u.status.poisonSrcBranch
        val poisonSrcAtk = u.status.poisonSrcAtk
        val hadPoison = u.status.poisonLeft > 0f
        u.dead = true
        u.hp = 0f
        events.add(DefenseEvent(EventKind.UNIT_DIED, u.gx, u.gy))
        // 饕餮吞噬：击杀回复 30% 最大生命
        if (killer != null && !killer.dead && killer.isGuard && !killer.isSummon &&
            killer.beastType == BeastType.TAOTIE) {
            healUnit(killer, 0.30f * killer.maxHp)
        }
        if (u.isSummon) {
            val camp = buildings.firstOrNull { it.uid == u.summonTowerUid && !it.dead }
            camp?.reviveTimers?.add(CombatMath.yongReviveSec(camp.level, camp.branch))
            if (u.explodeAtkMul > 0f) {
                for (e in enemies) {
                    if (!e.dead && hypot(e.gx - u.gx, e.gy - u.gy) <= 1.8f) {
                        damageUnit(e, u.atk * u.explodeAtkMul, isSplash = true)
                        val dx = e.gx - u.gx; val dy = e.gy - u.gy
                        val d = hypot(dx, dy).coerceAtLeast(0.001f)
                        e.gx = (e.gx + dx / d * 0.8f).coerceIn(0f, GameConfig.GRID_N - 1f)
                        e.gy = (e.gy + dy / d * 0.8f).coerceIn(0f, GameConfig.GRID_N - 1f)
                        e.path = emptyList(); e.targetKey = ""
                    }
                }
            }
        }
        // 寒玉15B 冰锥（敌人冻结中阵亡）
        if (!u.isGuard && wasFrozen && elapsed - lastShatterAt >= 2f) {
            val hanyu = buildings.firstOrNull {
                !it.dead && it.type == BuildingType.HANYU_TOWER && it.level >= 15 && it.effBranch == 2
            }
            if (hanyu != null) {
                lastShatterAt = elapsed
                for (o in enemies) {
                    if (!o.dead && o.id != u.id && hypot(o.gx - u.gx, o.gy - u.gy) <= 2.0f) {
                        damageUnit(o, hanyu.damage * 0.6f, isSplash = true)
                        o.status.applyFreeze(0.8f)
                    }
                }
            }
        }
        // 赤瘴10级传染
        if (!u.isGuard && hadPoison && poisonSrcLevel >= 10 && poisonSrcBranch != 1) {
            val next = enemies.filter { !it.dead && it.id != u.id && !it.flying &&
                hypot(it.gx - u.gx, it.gy - u.gy) <= 2.5f }
                .minByOrNull { hypot(it.gx - u.gx, it.gy - u.gy) }
            if (next != null) applyChizhangPoison(next, poisonSrcAtk, poisonSrcLevel, poisonSrcBranch)
        }
    }

    private fun healUnit(u: Unit, base: Float): Float {
        if (u.dead) return 0f
        val actual = CombatMath.healAmount(base, u.status.healCut, u.holyOrBoss)
        u.hp = (u.hp + actual).coerceAtMost(u.maxHp)
        return actual
    }

    private fun destroyBuilding(b: DBuilding) {
        if (b.dead) return
        b.dead = true
        b.hp = 0f
        events.add(DefenseEvent(EventKind.BUILDING_DESTROYED, b.centerX, b.centerY))
    }

    private fun cleanup() {
        // 守卫战死永久消失（甲士不计）；存活守卫结算返还
        val deadGuards = guards.count { it.dead && !it.isSummon }
        if (deadGuards > 0) guardDeaths += deadGuards
        guards.removeAll { it.dead }
        val deadEnemies = enemies.count { it.dead }
        if (deadEnemies > 0) enemiesKilled += deadEnemies
        enemies.removeAll { it.dead }
        projectiles.removeAll { it.dead }
    }

    private fun checkEnd() {
        if (result != null) return
        if (!hallAlive) { finish(false); return }
        if (spawnQueue.isEmpty() && enemies.isEmpty()) { finish(true); return }
        // v5.0：超时未清完兽潮判失败（大殿未毁发 35% 奖励、不重开，见 finish/DefenseFlow）
        if (timeLeft <= 0f) finish(false)
    }

    private fun finish(won: Boolean) {
        if (result != null) return
        // 结算前把本帧死亡计入（cleanup 可能尚未跑到）
        val pendingGuardDeaths = guards.count { it.dead && !it.isSummon }
        val pendingEnemyDeaths = enemies.count { it.dead }
        val totalGuardDeaths = guardDeaths + pendingGuardDeaths
        val destroyed = buildings.filter { it.dead }
        // v5.0 奖励：守住 100%；失败但大殿未毁 35%；大殿归零 0%
        var reward = when {
            won -> DefenseConfig.waveReward(budget)
            hallAlive -> DefenseConfig.waveFailReward(budget)
            else -> Resources.ZERO
        }
        if (won && killDropDew > 0f) {
            // 聚宝司南掉落：单场总掠夺上限 +15%
            val cap = (reward.dew + reward.wood + reward.jade) * 0.15f
            val drop = minOf(killDropDew, cap).roundToInt()
            if (drop > 0) reward += Resources(dew = drop / 2, wood = drop - drop / 2)
        }
        result = DefenseResult(
            won = won,
            destroyedUids = destroyed.map { it.uid },
            destroyedTypes = destroyed.map { it.type },
            guardDeaths = totalGuardDeaths,
            survivors = guards.filter { !it.dead && !it.isSummon }
                .groupingBy { it.beastType }.eachCount(),
            enemiesKilled = enemiesKilled + pendingEnemyDeaths,
            reward = reward,
            timeLeft = timeLeft.coerceAtLeast(0f),
            totalBuildings = buildings.size,
            destroyedRatio = if (buildings.isEmpty()) 0f
                else destroyed.size.toFloat() / buildings.size,
            guardsDeployed = guardsDeployedTotal,
            guardLossRatio = if (guardsDeployedTotal == 0) 0f
                else totalGuardDeaths.toFloat() / guardsDeployedTotal,
            hallAlive = hallAlive
        )
        events.add(DefenseEvent(if (won) EventKind.WIN else EventKind.LOSE, 20f, 20f))
    }

    private companion object {
        val DIRS = listOf(1 to 0, -1 to 0, 0 to 1, 0 to -1)
    }
}

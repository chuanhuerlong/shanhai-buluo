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
import kotlin.random.Random

/**
 * fix8-B 全局战斗数值层（进攻 BattleEngine / 防守 DefenseEngine 共用，单一口径）：
 * 护甲公式与 Debuff 硬上限集中 clamp，见数值总案 1.2 / 6.1。
 * 纯函数，便于单测（BalanceCombatTest）。
 */
object CombatMath {
    /** 百分比破甲总上限 55%（多来源乘算叠加后钳制） */
    const val ARMOR_BREAK_CAP = 0.55f
    /** 易伤上限 +30% */
    const val VULNERABLE_CAP = 0.30f
    /** 移速降低上限 65%（保底保留 35% 移速） */
    const val SLOW_MOVE_CAP = 0.65f
    /** 攻速降低上限 40% */
    const val SLOW_ATK_CAP = 0.40f
    /** 重甲判定：护甲 >= 30 */
    const val HEAVY_ARMOR = 30f
    /** 麒麟光环：+10 临时护甲（v5.0；不触发重甲判定，重甲只看基础护甲） */
    const val QILIN_AURA_ARMOR = 10f
    const val QILIN_AURA_CELLS = 3.5f
    /** 白泽光环：3.5 格攻击 +20%，不叠加 */
    const val BAIZE_AURA_CELLS = 3.5f
    const val BAIZE_AURA_ATK_MUL = 1.20f

    fun clampArmorBreak(v: Float): Float = v.coerceIn(0f, ARMOR_BREAK_CAP)
    fun clampVulnerable(v: Float): Float = v.coerceIn(0f, VULNERABLE_CAP)
    fun clampSlowMove(v: Float): Float = v.coerceIn(0f, SLOW_MOVE_CAP)
    fun clampSlowAtk(v: Float): Float = v.coerceIn(0f, SLOW_ATK_CAP)

    /** 减疗上限：普通单位 100% 禁疗，圣兽/Boss 最高 50% */
    fun clampHealCut(v: Float, holyOrBoss: Boolean): Float =
        v.coerceIn(0f, if (holyOrBoss) 0.50f else 1.0f)

    /** 多来源破甲乘算叠加：1-(1-a)(1-b)，再钳 55% 上限 */
    fun combineArmorBreak(a: Float, b: Float): Float =
        clampArmorBreak(1f - (1f - a.coerceIn(0f, 1f)) * (1f - b.coerceIn(0f, 1f)))

    /** 有效护甲 = max(0, (基础护甲+光环护甲) × (1-破甲))，破甲先钳上限 */
    fun effectiveArmor(armor: Float, armorBreak: Float, auraArmorBonus: Float = 0f): Float =
        ((armor + auraArmorBonus) * (1f - clampArmorBreak(armorBreak))).coerceAtLeast(0f)

    /**
     * 护甲物理减伤：实际 = 原始 × (1+易伤) × 100/(100+有效护甲)。
     * [ignoreArmorFrac] 为本次攻击自带无视护甲比例（玄龟炮10级/赤瘴鼎 25%），
     * 与目标身上破甲乘算叠加后总破甲钳 55%。
     */
    fun damageAfterArmor(
        raw: Float,
        armor: Float,
        armorBreak: Float = 0f,
        vulnerable: Float = 0f,
        ignoreArmorFrac: Float = 0f,
        auraArmorBonus: Float = 0f
    ): Float {
        val totalBreak = combineArmorBreak(armorBreak, ignoreArmorFrac)
        val eff = effectiveArmor(armor, totalBreak, auraArmorBonus)
        return raw * (1f + clampVulnerable(vulnerable)) * 100f / (100f + eff)
    }

    /** 真实伤害：无视护甲与护盾减伤（护盾吸收在结算层跳过），仍受易伤上限约束 */
    fun trueDamage(raw: Float, vulnerable: Float = 0f): Float =
        raw * (1f + clampVulnerable(vulnerable))

    /** 实际治疗 = 基础 × (1-减疗)，减疗按圣兽/Boss 上限钳制 */
    fun healAmount(base: Float, healCut: Float, holyOrBoss: Boolean): Float =
        base * (1f - clampHealCut(healCut, holyOrBoss))

    fun isHeavy(armor: Float): Boolean = armor >= HEAVY_ARMOR

    /** 玄武龟甲盾量：25% 最大生命（v2.0）；刷新取高不叠加 */
    fun xuanwuShieldAmount(maxHp: Float): Float = 0.25f * maxHp
    fun refreshedShield(current: Float, maxHp: Float): Float =
        maxOf(current, xuanwuShieldAmount(maxHp))

    /** 朱雀灼烧：每秒 22% 自身攻击力，4 秒，刷新不叠层 */
    fun burnDps(atk: Float): Float = 0.22f * atk
    const val BURN_DURATION = 4f

    /**
     * 祸斗自爆（v5.0 锁定定位）：6×自身攻击 + 目标 8% 当前生命真实伤害
     * （对 Boss 真伤上限 3% 当前生命、且 Boss 免疫祸斗百分比真伤时为 0，见结算层）；
     * 对城墙/防御塔总伤害 ×1.5。本函数返回总伤害（建筑无护甲口径直接用总值；
     * 单位结算时真伤部分以 [huodaoTrueDamage] 另行 isTrue 结算、其余走护甲）。
     */
    fun huodaoDamage(
        atk: Float, isTowerOrWall: Boolean,
        targetCurrentHp: Float = 0f, targetIsBoss: Boolean = false
    ): Float = (6f * atk + huodaoTrueDamage(targetCurrentHp, targetIsBoss)) *
        if (isTowerOrWall) 1.5f else 1f

    /** 祸斗百分比真伤：8% 目标当前生命；对 Boss 上限 3%（Boss 免疫时结算层传 0） */
    fun huodaoTrueDamage(targetCurrentHp: Float, targetIsBoss: Boolean = false): Float =
        (if (targetIsBoss) 0.03f else 0.08f) * targetCurrentHp.coerceAtLeast(0f)
    const val HUODAO_RADIUS = 1.8f

    /** 塔对空判定：canHitAir=false 的塔（玄龟炮/机关俑营/赤瘴鼎）仅对地 */
    fun towerCanHit(canHitAir: Boolean, targetFlying: Boolean): Boolean =
        !targetFlying || canHitAir

    /**
     * 玄龟炮溅射倍率（v2.0）：核心 1.0 格 135%、外圈 1.0~2.0 格 100%、圈外 0；
     * 对基础护甲>=30 额外 +40%（重甲判定只读基础护甲，麒麟光环不触发）。
     */
    fun xuanwuCannonMul(distCells: Float, targetArmor: Float): Float {
        val base = when {
            distCells <= 1.0f -> 1.35f
            distCells <= 2.0f -> 1.0f
            else -> return 0f
        }
        return base * if (isHeavy(targetArmor)) 1.40f else 1f
    }

    /** 15 级分支：未选（branch=0）默认 A（1） */
    fun effectiveBranch(level: Int, branch: Int): Int =
        if (level >= 15 && branch == 0) 1 else branch

    /** 灵韵星盘光环档位（替代制：高档整体替代低档，多座取最高档不叠加） */
    data class LingyunAura(
        val tier: Int,
        val atkSpeedBonus: Float,
        val rangeBonus: Float,
        val critChance: Float,
        val critMul: Float,
        val damageBonus: Float,
        /** 15B 击杀掉落（保留 10 级增益 + 掉落） */
        val killDrop: Boolean = false,
        /** 15A 周期缩短周围塔冷却 */
        val cooldownPulse: Boolean = false
    )

    fun lingyunAura(level: Int, branch: Int): LingyunAura = when {
        level >= 15 && effectiveBranch(level, branch) == 2 ->
            LingyunAura(3, 0.10f, 0.08f, 0.10f, 1.40f, 0f, killDrop = true)
        level >= 15 ->
            LingyunAura(4, 0.14f, 0.10f, 0.10f, 1.40f, 0.05f, cooldownPulse = true)
        level >= 10 -> LingyunAura(3, 0.10f, 0.08f, 0.10f, 1.40f, 0f)
        level >= 5 -> LingyunAura(2, 0.10f, 0.08f, 0f, 1f, 0f)
        else -> LingyunAura(1, 0.08f, 0f, 0f, 1f, 0f)
    }

    /** 多座灵韵光环重叠：仅取最高档（同档数值相同，任取其一；掉落/脉冲标记取并集） */
    fun bestLingyunAura(auras: List<LingyunAura>): LingyunAura? {
        if (auras.isEmpty()) return null
        val best = auras.maxByOrNull { it.tier }!!
        return best.copy(
            killDrop = auras.any { it.killDrop },
            cooldownPulse = auras.any { it.cooldownPulse }
        )
    }

    const val LINGYUN_AURA_CELLS = 4.5f

    /** 机关俑营甲士数量：2 名，5 级 3 名，15A 合体 1 尊，15B 上限 3 名（v2.0） */
    fun yongSoldierCount(level: Int, branch: Int): Int = when {
        level >= 15 && effectiveBranch(level, branch) == 1 -> 1
        level >= 15 -> 3
        level >= 5 -> 3
        else -> 2
    }

    /** 甲士复活秒数：12，5 级 9，15A 巨灵 10，15B 8（v2.0 由 5 回调至 8，防永卡近战） */
    fun yongReviveSec(level: Int, branch: Int): Float = when {
        level >= 15 && effectiveBranch(level, branch) == 1 -> 10f
        level >= 15 -> 8f
        level >= 5 -> 9f
        else -> 12f
    }

    /**
     * 甲士护甲（v5.0）：Lv.1 35 甲，每级 +1（上限 49）；15A 巨灵 65。
     * 甲士生命/攻击见 GameConfig 机关俑营 summonHp（380×1.09^(L-1)）与
     * [yongSoldierAtk]（18×1.09^(L-1)）。
     */
    fun yongSoldierArmor(level: Int, branch: Int): Float = when {
        level >= 15 && effectiveBranch(level, branch) == 1 -> 65f
        else -> minOf(49f, 35f + (level - 1).coerceAtLeast(0))
    }

    /** 甲士攻击（v5.0）：18 × 1.09^(塔等级-1) */
    fun yongSoldierAtk(level: Int): Float =
        (18.0 * Math.pow(1.09, (level - 1).coerceAtLeast(0).toDouble())).toFloat()

}

/**
 * 单位战斗状态（Debuff 集中管理）：所有施加入口在此 clamp 硬上限，
 * 计时到期自动清除。攻防两引擎的 Unit 共用。
 */
class CombatStatus {
    var armorBreak = 0f; private set
    private var armorBreakLeft = 0f
    var vulnerable = 0f; private set
    private var vulnerableLeft = 0f
    var slowMove = 0f; private set
    var slowAtk = 0f; private set
    private var slowLeft = 0f
    var healCut = 0f; private set
    private var healCutLeft = 0f
    /** 攻击力降低比例（赤瘴鼎 15B -25%） */
    var atkCut = 0f; private set
    private var atkCutLeft = 0f
    var burnDps = 0f; private set
    var burnLeft = 0f; private set
    /** 毒瘴：每秒伤害（已含层数）、剩余时间、无视护甲比例、层数（15A） */
    var poisonDps = 0f; private set
    var poisonLeft = 0f; private set
    var poisonIgnoreArmor = 0f; private set
    var poisonStacks = 0; private set
    /** 毒源塔等级/分支（10 级传染、15A 真伤封顶判定用） */
    var poisonSrcLevel = 0
    var poisonSrcBranch = 0
    var poisonSrcAtk = 0f
    /** 震慑/晕眩剩余（麒麟践踏、雷鼓重鼓、巨灵嘲讽） */
    var stunLeft = 0f; private set
    /** 冻结剩余（寒玉莲台；与 stun 同为无法行动，单独记供 15B 冰锥判定） */
    var freezeLeft = 0f; private set
    /** 雷鼓 15A 感电剩余与爆炸内置冷却 */
    var electricLeft = 0f; private set
    var electricCd = 0f
    /** 雷鼓重鼓晕眩递减：4 秒窗口内重复晕眩次数 */
    var recentStunCount = 0
    private var recentStunWindow = 0f

    val incapacitated: Boolean get() = stunLeft > 0f || freezeLeft > 0f

    fun applyArmorBreak(frac: Float, duration: Float) {
        armorBreak = CombatMath.combineArmorBreak(armorBreak, frac)
        armorBreakLeft = maxOf(armorBreakLeft, duration)
    }

    /** 直接设定破甲下限（毒瘴期间持续破甲等场景，取高不叠加） */
    fun raiseArmorBreakFloor(frac: Float, duration: Float) {
        armorBreak = maxOf(armorBreak, CombatMath.clampArmorBreak(frac))
        armorBreakLeft = maxOf(armorBreakLeft, duration)
    }

    fun applyVulnerable(v: Float, duration: Float) {
        vulnerable = maxOf(vulnerable, CombatMath.clampVulnerable(v))
        vulnerableLeft = maxOf(vulnerableLeft, duration)
    }

    fun applySlow(move: Float, atk: Float, duration: Float) {
        slowMove = maxOf(slowMove, CombatMath.clampSlowMove(move))
        slowAtk = maxOf(slowAtk, CombatMath.clampSlowAtk(atk))
        slowLeft = maxOf(slowLeft, duration)
    }

    fun applyHealCut(v: Float, duration: Float) {
        healCut = maxOf(healCut, v.coerceIn(0f, 1f))
        healCutLeft = maxOf(healCutLeft, duration)
    }

    fun applyAtkCut(v: Float, duration: Float) {
        atkCut = maxOf(atkCut, v.coerceIn(0f, 0.9f))
        atkCutLeft = maxOf(atkCutLeft, duration)
    }

    /** 灼烧刷新不叠层：取较高 dps、刷新持续时间 */
    fun applyBurn(dps: Float, duration: Float = CombatMath.BURN_DURATION) {
        burnDps = maxOf(burnDps, dps)
        burnLeft = maxOf(burnLeft, duration)
    }

    /** 普通毒瘴（非叠层）：取较高 dps 刷新 */
    fun applyPoison(dps: Float, duration: Float, ignoreArmor: Float, srcLevel: Int, srcBranch: Int, srcAtk: Float) {
        poisonDps = maxOf(poisonDps, dps)
        poisonLeft = maxOf(poisonLeft, duration)
        poisonIgnoreArmor = maxOf(poisonIgnoreArmor, ignoreArmor)
        poisonSrcLevel = srcLevel; poisonSrcBranch = srcBranch; poisonSrcAtk = srcAtk
    }

    /** 赤瘴鼎 15A 万蛊蚀心：叠层毒伤，每层 5% 破甲（上限 40%），最高 8 层 */
    fun applyPoisonStack(perStackDps: Float, duration: Float, ignoreArmor: Float, srcAtk: Float) {
        poisonStacks = minOf(5, poisonStacks + 1)
        poisonDps = perStackDps * poisonStacks
        poisonLeft = maxOf(poisonLeft, duration)
        poisonIgnoreArmor = maxOf(poisonIgnoreArmor, ignoreArmor)
        poisonSrcLevel = 15; poisonSrcBranch = 1; poisonSrcAtk = srcAtk
        raiseArmorBreakFloor(minOf(0.35f, 0.07f * poisonStacks), duration)
    }

    fun clearPoison() {
        poisonDps = 0f; poisonLeft = 0f; poisonStacks = 0; poisonIgnoreArmor = 0f
    }

    fun applyStun(duration: Float) { stunLeft = maxOf(stunLeft, duration) }
    /** 冻结免疫剩余（v2.0：冻结后内置 4 秒同目标免疫，防永冻） */
    var freezeImmuneLeft = 0f; private set
    fun applyFreeze(duration: Float) {
        if (freezeImmuneLeft > 0f) return
        freezeLeft = maxOf(freezeLeft, duration)
        freezeImmuneLeft = duration + 4f
    }
    fun applyElectric(duration: Float) { electricLeft = maxOf(electricLeft, duration) }

    /** 雷鼓重鼓晕眩：同一目标 4 秒内重复晕眩时长递减（每次减半） */
    fun applyDiminishingStun(base: Float) {
        val mul = Math.pow(0.5, recentStunCount.toDouble()).toFloat()
        applyStun(base * mul)
        recentStunCount += 1
        recentStunWindow = 4f
    }

    fun tick(dt: Float) {
        if (armorBreakLeft > 0f) { armorBreakLeft -= dt; if (armorBreakLeft <= 0f) armorBreak = 0f }
        if (vulnerableLeft > 0f) { vulnerableLeft -= dt; if (vulnerableLeft <= 0f) vulnerable = 0f }
        if (slowLeft > 0f) { slowLeft -= dt; if (slowLeft <= 0f) { slowMove = 0f; slowAtk = 0f } }
        if (healCutLeft > 0f) { healCutLeft -= dt; if (healCutLeft <= 0f) healCut = 0f }
        if (atkCutLeft > 0f) { atkCutLeft -= dt; if (atkCutLeft <= 0f) atkCut = 0f }
        if (burnLeft > 0f) { burnLeft -= dt; if (burnLeft <= 0f) burnDps = 0f }
        if (poisonLeft > 0f) { poisonLeft -= dt; if (poisonLeft <= 0f) clearPoison() }
        if (stunLeft > 0f) stunLeft -= dt
        if (freezeLeft > 0f) freezeLeft -= dt
        if (freezeImmuneLeft > 0f) freezeImmuneLeft -= dt
        if (electricLeft > 0f) electricLeft -= dt
        if (electricCd > 0f) electricCd -= dt
        if (recentStunWindow > 0f) { recentStunWindow -= dt; if (recentStunWindow <= 0f) recentStunCount = 0 }
    }
}

/**
 * 俯视网格战斗模拟（进攻）：部署、寻路、目标偏好、七塔战斗行为、异兽技能（总案 4.2）、
 * 护甲公式与 Debuff 上限（CombatMath/CombatStatus）均为确定性逻辑（固定种子随机）。
 * 敌方机关俑营召唤的木石甲士为 defenders，玩家异兽会被其拦截（祸斗除外，直扑防御塔）。
 */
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
        /** 基础护甲（BeastConfig.armor；甲士按俑营等级） */
        val armor: Float = 0f,
        /** 圣兽（麒麟）：减疗上限 50%、斩杀/冻结特殊判定 */
        val holy: Boolean = false,
        /** 敌方召唤甲士（机关俑营） */
        val isDefender: Boolean = false,
        val summonTowerId: Int = -1
    ) {
        val x: Float get() = GameConfig.battleGridToWorld(gx, gy).first
        val y: Float get() = GameConfig.battleGridToWorld(gx, gy).second
        val status = CombatStatus()
        /** 兼容旧表现层字段 */
        val burnLeft: Float get() = status.burnLeft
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
        /** 白泽光环攻击倍率 / 麒麟光环护甲（每帧重算，不叠加） */
        var auraAtkMul: Float = 1f
        var auraArmor: Float = 0f
        /** 白泽/应龙治疗计时、麒麟践踏计时 */
        var healCd: Float = 0f
        var stompCd: Float = 8f
        /** 甲士：脱战回血/反伤/自爆/嘲讽（俑营 10/15 级） */
        var lastHurtAt: Float = -99f
        var meleeReflect: Float = 0f
        var regenPerSec: Float = 0f
        var explodeAtkMul: Float = 0f
        var tauntCd: Float = 0f
        var isGiant: Boolean = false
        /** 被巨灵嘲讽的目标甲士 id 与剩余时间 */
        var tauntedById: Int = -1
        var tauntLeft: Float = 0f

        val isHeavy: Boolean get() = CombatMath.isHeavy(armor)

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
        val airGround: AirGround,
        /** 对空（BuildingConfig.canHitAir）；false = 仅对地 */
        val canHitAir: Boolean = true,
        /** 15 级进化分支 0未选/1=A/2=B（敌方关卡默认未选→A） */
        val branch: Int = 0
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
        val effBranch: Int get() = CombatMath.effectiveBranch(level, branch)
        /** 青鸾追风诀叠层与锁定目标、射击计数（雷鼓重鼓/寒玉涟漪/青鸾15A） */
        var stackTargetId: Int = -1
        var atkStacks: Int = 0
        var shotCount: Int = 0
        /** 灵韵15A 冷却脉冲计时 */
        var pulseCd: Float = 20f
        /** 机关俑营：待复活甲士计时队列 */
        val reviveTimers = mutableListOf<Float>()

        fun distanceTo(px: Float, py: Float): Float {
            val nx = px.coerceIn(gx.toFloat(), (gx + fw - 1).toFloat())
            val ny = py.coerceIn(gy.toFloat(), (gy + fh - 1).toFloat())
            return hypot(px - nx, py - ny)
        }
    }

    /** 塔射击载荷：命中时按塔种结算溅射/连锁/毒瘴等 */
    data class ShotPayload(
        val towerType: BuildingType,
        val towerLevel: Int,
        val towerBranch: Int,
        val towerId: Int,
        val heavyShot: Boolean = false,
        /** 青鸾15A 已损生命附加伤害（命中时按目标已损计算，封顶见结算） */
        val missingHpFrac: Float = 0f,
        val fromGx: Float = 0f,
        val fromGy: Float = 0f
    )

    class Projectile(
        val id: Int,
        var x: Float,
        var y: Float,
        val targetId: Int,
        val damage: Float,
        val speed: Float,
        val splashCells: Float,
        val fromUnit: Boolean,
        val payload: ShotPayload? = null
    ) {
        var dead = false
    }

    /** 地面持续区域（玄龟炮15A 熔岩火海） */
    class GroundZone(
        val gx: Float, val gy: Float, val radius: Float,
        var left: Float, val dps: Float, val healCut: Float
    )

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
    /** 敌方机关俑营甲士 */
    val defenders = mutableListOf<Unit>()
    val buildings = mutableListOf<Building>()
    val projectiles = mutableListOf<Projectile>()
    val events = mutableListOf<BattleEvent>()
    val lootEntries = mutableListOf<LootEntry>()
    val zones = mutableListOf<GroundZone>()
    var timeLeft = level.timeLimitSec.toFloat()
    // v2.0 删除战斗灵露：部署只受兽营库存与麒麟限带限制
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
    private var elapsed = 0f
    private var lastShatterAt = -99f
    private val deployedByType = mutableMapOf<BeastType, Int>()
    /** 本场部署异兽训练灵露合计（3 星重复通关灵露下限口径） */
    private var deployedTrainDew = 0
    private val rnd = Random(level.id * 7919L + 13L)

    init {
        for (spawn in level.spawns) {
            val cfg = GameConfig.buildingConfig(spawn.type)
            val lv = spawn.level.coerceIn(1, cfg.hp.size.coerceAtLeast(1))
            val hp = cfg.hp[lv - 1] * level.enemyHpMul
            val tower = GameConfig.isTower(spawn.type)
            buildings.add(
                Building(
                    id = nextId++, type = spawn.type, level = lv,
                    gx = spawn.gx, gy = spawn.gy, hp = hp, maxHp = hp,
                    damage = if (tower) cfg.damage.getOrElse(lv - 1) { 0 }.toFloat() else 0f,
                    interval = cfg.atkInterval,
                    cooldown = if (tower) 1.2f else 0f,
                    rangeCells = cfg.rangeCells,
                    splashCells = cfg.splashCells,
                    airGround = cfg.airGround,
                    canHitAir = cfg.canHitAir
                )
            )
        }
    }

    /** 圣兽限带：麒麟 1 只，升灵台 15 级双生灵契 2 只（按本场已部署计） */
    fun holyDeployCap(): Int = GameConfig.maxQilin(state)

    fun deployableTypes(): List<BeastType> = BeastType.entries.filter { canDeploy(it) }

    fun canDeploy(type: BeastType): Boolean {
        if (result != null) return false
        val bs = state.beast(type)
        val cfg = GameConfig.beastConfig(type)
        if (type == BeastType.QILIN && (deployedByType[type] ?: 0) >= holyDeployCap()) return false
        return bs.count > 0 && GameConfig.isBeastUnlocked(state, type)
    }

    fun isDeployBlocked(gx: Int, gy: Int): Boolean {
        if (gx !in 0 until GameConfig.BATTLE_GRID_N || gy !in 0 until GameConfig.BATTLE_GRID_N) return true
        for (b in buildings) {
            if (b.dead) continue
            if (gx >= b.gx - 1 && gx < b.gx + b.fw + 1 && gy >= b.gy - 1 && gy < b.gy + b.fh + 1) return true
        }
        return units.any { !it.dead && hypot(it.gx - gx, it.gy - gy) < 0.45f }
    }

    fun canDeployAt(gx: Int, gy: Int): Boolean = result == null && !isDeployBlocked(gx, gy)

    fun buildingAt(gx: Int, gy: Int): Building? = buildings.firstOrNull { b ->
        !b.dead && gx >= b.gx && gx < b.gx + b.fw && gy >= b.gy && gy < b.gy + b.fh
    }

    fun deploy(type: BeastType, gx: Int, gy: Int): Boolean {
        if (!canDeploy(type) || !canDeployAt(gx, gy)) return false
        val cfg = GameConfig.beastConfig(type)
        val bs = state.beast(type)
        // v5.0 异兽双重门控：有效等级=min(保存等级,当前大殿)，有效星级=min(保存星级,大殿表上限)
        val effLevel = GameConfig.effectiveBeastLevel(state, bs.level)
        val effStars = GameConfig.effectiveBeastStars(state, bs.stars)
        // 兽血沸腾科技（升灵台5级 HP+5%）以倍率口径叠加防御塔生命加成
        val hp = cfg.hp(effLevel, effStars) * GameConfig.defenseHpBonus(state) *
            GameConfig.altarTechHpBonus(state)
        val u = Unit(
            id = nextId++, type = type, gx = gx.toFloat(), gy = gy.toFloat(),
            hp = hp, maxHp = hp, atk = cfg.atk(effLevel, effStars), interval = cfg.atkInterval,
            speed = cfg.battleSpeedCells, range = cfg.battleRangeCells, flying = cfg.flying,
            skillCd = if (type == BeastType.XUANWU) 12f else 4f,
            armor = cfg.armor, holy = type == BeastType.QILIN
        )
        // 玄武开局即带 25% 最大生命护盾
        if (type == BeastType.XUANWU) u.shield = CombatMath.xuanwuShieldAmount(hp)
        u.healCd = when (type) {
            BeastType.BAIZE -> 3f
            BeastType.YINGLONG -> 10f
            else -> 0f
        }
        units.add(u)
        bs.count -= 1
        deployedCount += 1
        deployedTrainDew += cfg.trainDew
        deployedByType[type] = (deployedByType[type] ?: 0) + 1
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
        elapsed += dt
        timeLeft -= dt
        recomputeAuras()
        tickStatusesAndDots(dt)
        tickZones(dt)
        for (b in buildings) {
            if (b.hitFlash > 0f) b.hitFlash = (b.hitFlash - dt * 4f).coerceAtLeast(0f)
        }
        tickUnits(dt)
        tickDefenders(dt)
        tickBuildings(dt)
        tickProjectiles(dt)
        cleanupDead()
        checkEnd()
    }

    /** 白泽攻击光环（不叠加）与麒麟护甲光环（不叠加）每帧重算 */
    private fun recomputeAuras() {
        for (u in units) {
            if (u.dead) continue
            u.auraAtkMul = if (units.any { o ->
                    !o.dead && o.id != u.id && o.type == BeastType.BAIZE &&
                        hypot(o.gx - u.gx, o.gy - u.gy) <= CombatMath.BAIZE_AURA_CELLS
                }) CombatMath.BAIZE_AURA_ATK_MUL else 1f
            u.auraArmor = if (units.any { o ->
                    !o.dead && o.type == BeastType.QILIN &&
                        hypot(o.gx - u.gx, o.gy - u.gy) <= CombatMath.QILIN_AURA_CELLS
                }) CombatMath.QILIN_AURA_ARMOR else 0f
        }
    }

    private fun tickStatusesAndDots(dt: Float) {
        for (u in units + defenders) {
            if (u.dead) continue
            val st = u.status
            if (st.burnLeft > 0f && st.burnDps > 0f) damageUnit(u, st.burnDps * dt)
            if (!u.dead && st.poisonLeft > 0f && st.poisonDps > 0f) {
                damageUnit(u, st.poisonDps * dt, ignoreArmorFrac = st.poisonIgnoreArmor)
                // 万蛊蚀心叠满：每秒 1.2% 最大生命真实伤害（圣兽单跳封顶毒源攻击力 150%）
                if (!u.dead && st.poisonStacks >= 5) {
                    var trueDps = 0.012f * u.maxHp
                    if (u.holy) trueDps = minOf(trueDps, 1.5f * st.poisonSrcAtk)
                    damageUnit(u, trueDps * dt, isTrue = true)
                }
                if (st.poisonSrcLevel >= 5 && st.poisonSrcBranch != 1) {
                    // 蚀骨腐甲：中毒期间护甲 -20%（15B 为 -40%，施加时已写）
                    st.raiseArmorBreakFloor(0.20f, 0.2f)
                }
            }
            st.tick(dt)
            if (u.tauntLeft > 0f) { u.tauntLeft -= dt; if (u.tauntLeft <= 0f) u.tauntedById = -1 }
        }
        for (b in buildings) {
            if (b.dead || b.burnLeft <= 0f) continue
            b.burnLeft -= dt
            b.hp -= b.burnDps * dt
            if (b.burnLeft <= 0f) b.burnDps = 0f
            if (b.hp <= 0f) destroyBuilding(b)
        }
    }

    private fun tickZones(dt: Float) {
        val it = zones.iterator()
        while (it.hasNext()) {
            val z = it.next()
            z.left -= dt
            if (z.left <= 0f) { it.remove(); continue }
            for (u in units) {
                if (!u.dead && !u.flying && hypot(u.gx - z.gx, u.gy - z.gy) <= z.radius) {
                    u.status.applyHealCut(z.healCut, 0.3f)
                    damageUnit(u, z.dps * dt)
                }
            }
        }
    }

    // ---------------- 玩家异兽 ----------------

    private fun tickUnits(dt: Float) {
        for (u in units) {
            if (u.dead) { u.switchState(UnitState.Dead); continue }
            u.tick(dt)
            val cfg = GameConfig.beastConfig(u.type)
            if (u.state == UnitState.Spawn && u.stateTime >= 0.25f) u.switchState(UnitState.March)
            tickBeastSkills(u, dt)
            if (u.dead) continue
            if (u.status.incapacitated) { u.switchState(UnitState.Engage); continue }

            // 甲士拦截（祸斗无视，直扑防御塔）：嘲讽优先，其次 3.5 格内最近甲士
            if (u.type != BeastType.HUODAO) {
                val blocker = defenders.filter { d ->
                    !d.dead && (!d.flying) && (u.flying || cfg.ranged || !d.flying) &&
                        hypot(d.gx - u.gx, d.gy - u.gy) <= 3.5f
                }.let { list ->
                    list.firstOrNull { it.id == u.tauntedById }
                        ?: list.minByOrNull { hypot(it.gx - u.gx, it.gy - u.gy) }
                }
                if (blocker != null && canHitUnit(u, blocker)) {
                    engageDefender(u, blocker, cfg, dt)
                    continue
                }
            }

            val target = chooseTarget(u)
            if (target == null) {
                u.targetId = -1
                u.switchState(UnitState.March)
                continue
            }
            if (u.targetId != target.id) {
                u.targetId = target.id
                u.path = emptyList(); u.pathIndex = 0; u.repathTimer = 0f
            }
            val dist = target.distanceTo(u.gx, u.gy)
            // 祸斗接触防御塔（或无塔时任意建筑）即自爆
            if (u.type == BeastType.HUODAO && dist <= u.range + 0.1f) {
                explodeHuodao(u)
                continue
            }
            if (dist > u.range) {
                moveToward(u, target, dt, cfg)
                continue
            }
            u.path = emptyList(); u.pathIndex = 0
            attackBuilding(u, target, cfg, dt)
        }
    }

    private fun canHitUnit(attacker: Unit, target: Unit): Boolean {
        if (!target.flying) return true
        if (attacker.flying) return true
        return GameConfig.beastConfig(attacker.type).ranged
    }

    /** 异兽周期技能：玄武盾刷新 / 白泽治疗 / 应龙群疗 / 麒麟践踏 */
    private fun tickBeastSkills(u: Unit, dt: Float) {
        when (u.type) {
            BeastType.XUANWU -> {
                u.skillCd -= dt
                if (u.skillCd <= 0f) {
                    u.shield = CombatMath.refreshedShield(u.shield, u.maxHp)
                    u.skillCd = 12f
                    events.add(BattleEvent(EventKind.SHIELD, u.x, u.y, u.shield, u.id))
                }
            }
            BeastType.BAIZE -> {
                u.healCd -= dt
                if (u.healCd <= 0f) {
                    u.healCd = 3f
                    val patient = units.filter {
                        !it.dead && hypot(it.gx - u.gx, it.gy - u.gy) <= CombatMath.BAIZE_AURA_CELLS
                    }.minByOrNull { it.hp / it.maxHp }
                    if (patient != null && patient.hp < patient.maxHp) {
                        val healed = healUnit(patient, 0.12f * patient.maxHp)
                        events.add(BattleEvent(EventKind.HEAL, patient.x, patient.y, healed, patient.id))
                    }
                }
            }
            BeastType.YINGLONG -> {
                u.healCd -= dt
                if (u.healCd <= 0f) {
                    u.healCd = 10f
                    val patients = units.filter {
                        !it.dead && hypot(it.gx - u.gx, it.gy - u.gy) <= 3.0f
                    }.sortedBy { it.hp / it.maxHp }.take(4)
                    for (p in patients) {
                        val healed = healUnit(p, 0.12f * u.maxHp)
                        events.add(BattleEvent(EventKind.HEAL, p.x, p.y, healed, p.id))
                    }
                }
            }
            BeastType.QILIN -> {
                u.stompCd -= dt
                if (u.stompCd <= 0f) {
                    u.stompCd = 8f
                    val dmg = 1.8f * u.atk * u.auraAtkMul
                    for (d in defenders) {
                        if (!d.dead && hypot(d.gx - u.gx, d.gy - u.gy) <= 2.0f) {
                            damageUnit(d, dmg, killer = u)
                            d.status.applyStun(0.6f)
                        }
                    }
                    for (b in buildings) {
                        if (!b.dead && b.distanceTo(u.gx, u.gy) <= 2.0f) {
                            damageBuilding(b, dmg, u)
                        }
                    }
                    events.add(BattleEvent(EventKind.HIT_UNIT, u.x, u.y, dmg, u.id))
                }
            }
            else -> {}
        }
    }

    private fun explodeHuodao(u: Unit) {
        // v5.0：6×攻击 + 8% 目标当前生命真伤，对城墙/塔总伤害 ×1.5
        for (b in buildings) {
            if (!b.dead && b.distanceTo(u.gx, u.gy) <= CombatMath.HUODAO_RADIUS) {
                damageBuilding(b, CombatMath.huodaoDamage(u.atk, GameConfig.isTower(b.type) || b.type == BuildingType.WALL, b.hp), u)
            }
        }
        for (d in defenders) {
            if (!d.dead && hypot(d.gx - u.gx, d.gy - u.gy) <= CombatMath.HUODAO_RADIUS) {
                damageUnit(d, 6f * u.atk, killer = u)
                if (!d.dead) damageUnit(d, CombatMath.huodaoTrueDamage(d.hp), isTrue = true, killer = u)
            }
        }
        events.add(BattleEvent(EventKind.HIT_BUILDING, u.x, u.y, CombatMath.huodaoDamage(u.atk, true), u.id))
        u.hp = 0f
        u.dead = true
        u.switchState(UnitState.Dead)
    }

    private fun chooseTarget(u: Unit): Building? {
        val alive = buildings.filter { !it.dead }
        if (alive.isEmpty()) return null
        if (u.type == BeastType.HUODAO) {
            val towers = alive.filter { GameConfig.isTower(it.type) }
            return (towers.ifEmpty { alive }).minByOrNull { it.distanceTo(u.gx, u.gy) }
        }
        if (u.type == BeastType.QILIN) {
            // 最近高威胁防御塔：先塔后其他，按距离
            val towers = alive.filter { GameConfig.isTower(it.type) }
            return (towers.ifEmpty { alive }).minByOrNull { it.distanceTo(u.gx, u.gy) }
        }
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
        val target = (preferred.ifEmpty { alive }).minByOrNull { it.distanceTo(u.gx, u.gy) }
        // v5.0 封闭寻路：地面单位完全无路径时，自动攻击阻挡距离最短的城墙
        if (!u.flying && target != null && target.type != BuildingType.WALL &&
            !hasGroundPath(u, target)) {
            val wall = alive.filter { it.type == BuildingType.WALL }
                .minByOrNull { it.distanceTo(u.gx, u.gy) }
            if (wall != null) return wall
        }
        return target
    }

    /** 地面可达性检查（BFS，目标射程内任一格可达即有路径） */
    private fun hasGroundPath(u: Unit, target: Building): Boolean {
        val n = GameConfig.BATTLE_GRID_N
        val start = (u.gx.roundToInt().coerceIn(0, n - 1)) to (u.gy.roundToInt().coerceIn(0, n - 1))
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

    /** 穷奇狂暴：<50% 血攻速移速 +50%；减速上限 clamp 后叠乘 */
    private fun speedOf(u: Unit): Float {
        var s = u.speed
        if (u.type == BeastType.QIONGQI && u.hp < u.maxHp * 0.5f) s *= 1.5f
        s *= 1f - CombatMath.clampSlowMove(u.status.slowMove)
        return s
    }

    private fun intervalOf(u: Unit): Float {
        var iv = u.interval
        if (u.type == BeastType.QIONGQI && u.hp < u.maxHp * 0.5f) iv /= 1.5f
        iv /= 1f - CombatMath.clampSlowAtk(u.status.slowAtk)
        return iv
    }

    private fun moveToward(u: Unit, target: Building, dt: Float, cfg: GameConfig.BeastConfig) {
        val speed = speedOf(u)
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
        followPath(u, speed, dt)
        // 兜底直行：所在格已是寻路目标格（路径为空）但实际位置仍超射程时，
        // 朝建筑占位边缘最近点直行，否则单位会原地卡死（fix8 整合真回归）
        if (u.pathIndex >= u.path.size && target.distanceTo(u.gx, u.gy) > u.range) {
            val tx = u.gx.coerceIn(target.gx.toFloat(), (target.gx + target.fw - 1).toFloat())
            val ty = u.gy.coerceIn(target.gy.toFloat(), (target.gy + target.fh - 1).toFloat())
            steerGround(u, tx, ty, speed, dt)
        }
        u.switchState(if (u.hitFlash > 0f) UnitState.Engage else UnitState.March)
    }

    private fun moveTowardPoint(u: Unit, tx: Float, ty: Float, dt: Float, stopDist: Float) {
        val d = hypot(tx - u.gx, ty - u.gy)
        if (d <= stopDist) return
        if (u.flying) {
            val dx = tx - u.gx; val dy = ty - u.gy
            val step = minOf(d, speedOf(u) * dt)
            u.gx += dx / d * step; u.gy += dy / d * step
            updateFacing(u, dx, dy)
            return
        }
        val key = (tx.roundToInt() * 1000 + ty.roundToInt())
        u.repathTimer -= dt
        if (u.targetId != -key || u.path.isEmpty() || u.repathTimer <= 0f) {
            u.targetId = -key
            u.path = findPathTo(u) { cx, cy -> hypot(cx - tx, cy - ty) <= stopDist + 0.4f }
            u.pathIndex = 0
            u.repathTimer = 0.6f
        }
        followPath(u, speedOf(u), dt)
        if (u.pathIndex >= u.path.size && hypot(tx - u.gx, ty - u.gy) > stopDist) {
            steerGround(u, tx, ty, speedOf(u), dt)
        }
    }

    /** 地面直行一小步（不踏入建筑占格），寻路路径为空/走完时的兜底 */
    private fun steerGround(u: Unit, tx: Float, ty: Float, speed: Float, dt: Float) {
        val dx = tx - u.gx; val dy = ty - u.gy
        val d = hypot(dx, dy)
        if (d < 0.0001f) return
        val step = minOf(d, speed * dt)
        val nx = u.gx + dx / d * step; val ny = u.gy + dy / d * step
        if (isGroundBlocked(nx.roundToInt(), ny.roundToInt())) return
        u.gx = nx; u.gy = ny
        updateFacing(u, dx, dy)
    }

    private fun followPath(u: Unit, speed: Float, dt: Float) {
        var remaining = speed * dt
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

    private fun findGroundPath(u: Unit, target: Building): List<Pair<Int, Int>> =
        findPathTo(u) { cx, cy -> target.distanceTo(cx.toFloat(), cy.toFloat()) <= u.range + 0.05f }

    private fun findPathTo(u: Unit, goal: (Int, Int) -> Boolean): List<Pair<Int, Int>> {
        val n = GameConfig.BATTLE_GRID_N
        val start = (u.gx.roundToInt().coerceIn(0, n - 1)) to (u.gy.roundToInt().coerceIn(0, n - 1))
        val queue = ArrayDeque<Pair<Int, Int>>()
        val prev = mutableMapOf<Pair<Int, Int>, Pair<Int, Int>?>()
        val visited = mutableSetOf<Pair<Int, Int>>()
        queue.addLast(start); visited.add(start); prev[start] = null
        var found: Pair<Int, Int>? = null
        var fallback: Pair<Int, Int> = start
        var fallbackDist = Float.MAX_VALUE
        while (queue.isNotEmpty()) {
            val cur = queue.removeFirst()
            if (goal(cur.first, cur.second)) { found = cur; break }
            val dist = hypot(cur.first - u.gx, cur.second - u.gy)
            if (dist < fallbackDist) { /* 保持起点兜底即可 */ }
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
        val end = found ?: fallback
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

    /** 异兽普攻伤害（光环/攻切/九尾打资源+35% 在此口径） */
    private fun beastAtkDamage(u: Unit, targetBuilding: Building?): Float {
        var dmg = u.atk * u.auraAtkMul * (1f - u.status.atkCut)
        if (u.type == BeastType.NINE_TAIL_FOX && targetBuilding != null &&
            (GameConfig.isResourceBuilding(targetBuilding.type) ||
                GameConfig.isStorageBuilding(targetBuilding.type))) dmg *= 1.35f
        return dmg
    }

    private fun attackBuilding(u: Unit, target: Building, cfg: GameConfig.BeastConfig, dt: Float) {
        u.cooldown -= dt
        if (u.cooldown > 0f) {
            tickAttackAnim(u, dt)
            return
        }
        val dmg = beastAtkDamage(u, target)
        damageBuilding(target, dmg, u)
        u.cooldown = intervalOf(u)
        u.attackAnimT = 0f
        u.switchState(UnitState.Windup)
        when (cfg.skill) {
            SkillType.LIFESTEAL -> healUnit(u, dmg * 0.25f)
            SkillType.BURN -> {
                target.burnDps = maxOf(target.burnDps, CombatMath.burnDps(u.atk))
                target.burnLeft = CombatMath.BURN_DURATION
                events.add(BattleEvent(EventKind.BURN, target.x, target.y - 42f, target.burnDps, buildingId = target.id))
            }
            SkillType.PIERCE -> {
                val second = pierceSecondBuilding(u, target)
                if (second != null) damageBuilding(second, dmg, u)
            }
            else -> {}
        }
    }

    /** 烛龙贯穿：主目标后方直线上第二座建筑（100% 伤害），无则取主目标 2 格内最近 */
    private fun pierceSecondBuilding(u: Unit, primary: Building): Building? {
        val dx = primary.centerX - u.gx
        val dy = primary.centerY - u.gy
        val len = hypot(dx, dy).coerceAtLeast(0.001f)
        val ux = dx / len; val uy = dy / len
        val behind = buildings.filter { b ->
            if (b.dead || b.id == primary.id) return@filter false
            val bx = b.centerX - primary.centerX
            val by = b.centerY - primary.centerY
            val along = bx * ux + by * uy
            val perp = abs(bx * uy - by * ux)
            along > 0f && along <= 3.5f && perp <= 1.2f
        }.minByOrNull { hypot(it.centerX - primary.centerX, it.centerY - primary.centerY) }
        return behind ?: buildings.filter { !it.dead && it.id != primary.id }
            .minByOrNull { hypot(it.centerX - primary.centerX, it.centerY - primary.centerY) }
            ?.takeIf { hypot(it.centerX - primary.centerX, it.centerY - primary.centerY) <= 2f }
    }

    private fun engageDefender(u: Unit, target: Unit, cfg: GameConfig.BeastConfig, dt: Float) {
        val d = hypot(target.gx - u.gx, target.gy - u.gy)
        if (d > u.range) {
            moveTowardPoint(u, target.gx, target.gy, dt, stopDist = u.range * 0.9f)
            u.switchState(UnitState.March)
            return
        }
        u.cooldown -= dt
        if (u.cooldown > 0f) { tickAttackAnim(u, dt); return }
        val dmg = beastAtkDamage(u, null)
        val wasAlive = !target.dead
        damageUnit(target, dmg, killer = u)
        // 甲士 10 级反弹近战伤害 15%
        if (!cfg.ranged && target.meleeReflect > 0f && wasAlive) {
            damageUnit(u, dmg * target.meleeReflect)
        }
        u.cooldown = intervalOf(u)
        u.attackAnimT = 0f
        u.switchState(UnitState.Windup)
        when (cfg.skill) {
            SkillType.LIFESTEAL -> healUnit(u, dmg * 0.25f)
            SkillType.BURN -> target.status.applyBurn(CombatMath.burnDps(u.atk))
            SkillType.PIERCE -> {
                val second = defenders.filter { !it.dead && it.id != target.id }
                    .minByOrNull { hypot(it.gx - target.gx, it.gy - target.gy) }
                    ?.takeIf { hypot(it.gx - target.gx, it.gy - target.gy) <= 2f }
                if (second != null) damageUnit(second, dmg, killer = u)
            }
            else -> {}
        }
    }

    private fun tickAttackAnim(u: Unit, dt: Float) {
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
    }

    // ---------------- 敌方甲士 ----------------

    private fun tickDefenders(dt: Float) {
        for (d in defenders) {
            if (d.dead) continue
            d.tick(dt)
            // 脱战回血（俑营10级：3 秒未受击每秒回 8%）
            if (d.regenPerSec > 0f && elapsed - d.lastHurtAt >= 3f) {
                d.hp = (d.hp + d.regenPerSec * d.maxHp * dt).coerceAtMost(d.maxHp)
            }
            // 巨灵嘲讽：每 10 秒嘲讽 3.5 格内异兽并晕眩 0.8 秒
            if (d.isGiant) {
                d.tauntCd -= dt
                if (d.tauntCd <= 0f) {
                    d.tauntCd = 10f
                    for (u in units) {
                        if (!u.dead && hypot(u.gx - d.gx, u.gy - d.gy) <= 3.5f) {
                            u.tauntedById = d.id; u.tauntLeft = 3f
                            u.status.applyStun(0.8f)
                        }
                    }
                }
            }
            if (d.status.incapacitated) continue
            d.cooldown -= dt
            val target = units.filter { !it.dead && !it.flying }
                .minByOrNull { hypot(it.gx - d.gx, it.gy - d.gy) } ?: continue
            val dist = hypot(target.gx - d.gx, target.gy - d.gy)
            if (dist > d.range) {
                moveTowardPoint(d, target.gx, target.gy, dt, stopDist = d.range * 0.9f)
            } else if (d.cooldown <= 0f) {
                d.cooldown = d.interval / (1f - CombatMath.clampSlowAtk(d.status.slowAtk))
                damageUnit(target, d.atk * (1f - d.status.atkCut))
                events.add(BattleEvent(EventKind.HIT_UNIT, target.x, target.y, d.atk, target.id))
            }
        }
    }

    // ---------------- 敌方七塔 ----------------

    /** 塔当前灵韵光环（4.5 格内灵韵星盘取最高档，含自身？星盘不增益自身攻击——其无攻击） */
    private fun lingyunAuraFor(b: Building): CombatMath.LingyunAura? =
        CombatMath.bestLingyunAura(
            buildings.filter {
                !it.dead && it.type == BuildingType.LINGYUN_DISK && it.id != b.id &&
                    hypot(it.centerX - b.centerX, it.centerY - b.centerY) <= CombatMath.LINGYUN_AURA_CELLS
            }.map { CombatMath.lingyunAura(it.level, it.branch) }
        )

    private fun tickBuildings(dt: Float) {
        // 灵韵15A：每 20 秒缩短周围塔冷却 2 秒
        for (b in buildings) {
            if (b.dead || b.type != BuildingType.LINGYUN_DISK) continue
            if (b.level >= 15 && b.effBranch == 1) {
                b.pulseCd -= dt
                if (b.pulseCd <= 0f) {
                    b.pulseCd = 20f
                    for (o in buildings) {
                        if (!o.dead && o.id != b.id && GameConfig.isTower(o.type) &&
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
                BuildingType.YONG_CAMP -> { tickYongCamp(b, dt); continue }
                BuildingType.HANYU_TOWER -> tickHanyu(b, dt)
                else -> tickShootingTower(b, dt)
            }
        }
    }

    private fun tickYongCamp(b: Building, dt: Float) {
        val cfg = GameConfig.buildingConfig(b.type)
        val desired = CombatMath.yongSoldierCount(b.level, b.branch)
        val alive = defenders.count { !it.dead && it.summonTowerId == b.id }
        // 复活计时
        val it = b.reviveTimers.iterator()
        while (it.hasNext()) {
            val idx = b.reviveTimers.indexOf(it.next())
            b.reviveTimers[idx] -= dt
            if (b.reviveTimers[idx] <= 0f) it.remove()
        }
        var toSpawn = desired - alive - b.reviveTimers.size
        while (toSpawn > 0) {
            spawnDefender(b, cfg)
            toSpawn--
        }
    }

    private fun spawnDefender(b: Building, cfg: GameConfig.BuildingConfig) {
        val soldierHpBase = cfg.summonHp.getOrElse((b.level - 1).coerceIn(0, cfg.summonHp.lastIndex)) { 260 }.toFloat()
        val hpMul = when {
            b.level >= 15 && b.effBranch == 1 -> 2.2f
            b.level >= 15 -> 0.85f
            else -> 1f
        }
        val hp = soldierHpBase * hpMul * level.enemyHpMul
        val d = Unit(
            id = nextId++, type = BeastType.TAOTIE,
            gx = b.centerX + (rnd.nextFloat() - 0.5f) * 2f,
            gy = b.centerY + (b.fh / 2f + 0.8f),
            hp = hp, maxHp = hp,
            atk = CombatMath.yongSoldierAtk(b.level), interval = if (b.interval > 0f) b.interval else 1.25f, // v5.0 甲士18×1.09^(L-1)
            speed = 1.8f, range = 1.15f, flying = false, skillCd = 0f,
            armor = CombatMath.yongSoldierArmor(b.level, b.branch),
            isDefender = true, summonTowerId = b.id
        )
        if (b.level >= 10) { d.regenPerSec = 0.08f; d.meleeReflect = 0.15f }
        if (b.level >= 15 && b.effBranch == 1) { d.isGiant = true; d.tauntCd = 10f }
        if (b.level >= 15 && b.effBranch == 2) d.explodeAtkMul = 2.5f
        defenders.add(d)
    }

    /** 寒玉莲台：周期寒冰涟漪 3.0 格减速+伤害；15A 持续深度霜寒光环 */
    private fun tickHanyu(b: Building, dt: Float) {
        if (b.level >= 15 && b.effBranch == 1) {
            for (u in units) {
                if (!u.dead && hypot(u.gx - b.centerX, u.gy - b.centerY) <= 3.0f) {
                    u.status.applySlow(0.35f, 0.20f, 0.3f)
                    u.status.applyVulnerable(0.20f, 0.3f)
                }
            }
        }
        b.cooldown -= dt
        if (b.cooldown > 0f) return
        val aura = lingyunAuraFor(b)
        b.cooldown = b.interval / (1f + (aura?.atkSpeedBonus ?: 0f))
        b.shotCount += 1
        val slowMove = if (b.level >= 5) 0.35f else 0.25f
        val slowAtk = 0.20f
        val freezeRoll = b.level >= 10 && b.shotCount % 3 == 0
        for (u in units) {
            if (u.dead || hypot(u.gx - b.centerX, u.gy - b.centerY) > 3.0f) continue
            if (!CombatMath.towerCanHit(b.canHitAir, u.flying)) continue
            u.status.applySlow(slowMove, slowAtk, 2.5f)
            if (freezeRoll && rnd.nextFloat() < 0.20f) {
                u.status.applyFreeze(if (u.holy) 0.5f else 1.0f)
            }
            damageUnit(u, b.damage * (1f + (aura?.damageBonus ?: 0f)))
            events.add(BattleEvent(EventKind.HIT_UNIT, u.x, u.y, b.damage, u.id))
        }
    }

    private fun tickShootingTower(b: Building, dt: Float) {
        b.cooldown -= dt
        if (b.cooldown > 0f) return
        val aura = lingyunAuraFor(b)
        val range = b.rangeCells * (1f + (aura?.rangeBonus ?: 0f))
        val target = units.filter { u ->
            !u.dead && hypot(u.gx - b.centerX, u.gy - b.centerY) <= range &&
                CombatMath.towerCanHit(b.canHitAir, u.flying)
        }.minByOrNull { hypot(it.gx - b.centerX, it.gy - b.centerY) } ?: return

        b.shotCount += 1
        // 攻速：灵韵光环 + 青鸾追风诀叠层（10级，同目标每下+4%最高10层）
        var atkSpeedMul = 1f + (aura?.atkSpeedBonus ?: 0f)
        if (b.type == BuildingType.QINGLUAN_TOWER && b.level >= 10) {
            atkSpeedMul *= 1f + 0.04f * b.atkStacks
        }
        b.cooldown = b.interval / atkSpeedMul

        var dmg = b.damage * (1f + (aura?.damageBonus ?: 0f))
        // 灵韵暴击 10% 概率 140%
        if (aura != null && aura.critChance > 0f && rnd.nextFloat() < aura.critChance) {
            dmg *= aura.critMul
        }
        var missingHpFrac = 0f
        var heavyShot = false
        when (b.type) {
            BuildingType.QINGLUAN_TOWER -> {
                if (b.level >= 15 && b.effBranch == 1 && b.atkStacks >= 10 && b.shotCount % 5 == 0) {
                    dmg *= 1.5f
                    missingHpFrac = 0.03f
                }
            }
            BuildingType.LEI_DRUM -> {
                val heavyEvery = if (b.level >= 15 && b.effBranch == 2) 3 else 4
                heavyShot = b.level >= 10 && b.shotCount % heavyEvery == 0
            }
            else -> {}
        }
        val payload = ShotPayload(b.type, b.level, b.branch, b.id, heavyShot, missingHpFrac, b.centerX, b.centerY)
        projectiles.add(
            Projectile(nextId++, b.x, b.y - 54f, target.id, dmg, 420f, b.splashCells, false, payload)
        )
        // 青鸾5级副箭（v2.0）：20% 概率追加 50% 副箭
        if (b.type == BuildingType.QINGLUAN_TOWER && b.level >= 5 && rnd.nextFloat() < 0.20f) {
            projectiles.add(
                Projectile(nextId++, b.x, b.y - 54f, target.id, dmg * 0.5f, 460f, 0f, false, payload)
            )
        }
    }

    private fun tickProjectiles(dt: Float) {
        for (p in projectiles) {
            if (p.dead) continue
            val target = units.firstOrNull { it.id == p.targetId }
            if (target == null || target.dead) { p.dead = true; continue }
            val dx = target.x - p.x
            val dy = target.y - p.y
            val d = hypot(dx, dy)
            val step = p.speed * dt
            if (d <= step) {
                resolveShot(p, target)
                p.dead = true
            } else {
                p.x += dx / d * step
                p.y += dy / d * step
            }
        }
    }

    /** 塔弹命中结算：按塔种分发溅射/连锁/毒瘴/穿透 */
    private fun resolveShot(p: Projectile, target: Unit) {
        val pl = p.payload
        if (pl == null) {
            damageUnit(target, p.damage)
            return
        }
        when (pl.towerType) {
            BuildingType.QINGLUAN_TOWER -> {
                val tower = buildings.firstOrNull { it.id == pl.towerId }
                // 追风诀叠层：同目标叠加，换目标清零（15A 击杀保留一半转移）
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
                    if (target.holy) bonus = minOf(bonus, 2.0f * dmg / 1.5f)
                    dmg += bonus
                }
                val wasAlive = !target.dead
                damageUnit(target, dmg)
                events.add(BattleEvent(EventKind.HIT_UNIT, target.x, target.y, dmg, target.id))
                if (tower != null && wasAlive && target.dead &&
                    tower.level >= 15 && tower.effBranch == 1) {
                    tower.atkStacks /= 2
                    tower.stackTargetId = -1
                }
                // 15B 碎空青羽：穿透直线上最多 3 个敌人，距离每格 +4%（v2.0，穿透限 3 敌含主目标）
                if (pl.towerLevel >= 15 && CombatMath.effectiveBranch(pl.towerLevel, pl.towerBranch) == 2) {
                    val dx = target.gx - pl.fromGx
                    val dy = target.gy - pl.fromGy
                    val len = hypot(dx, dy).coerceAtLeast(0.001f)
                    val ux = dx / len; val uy = dy / len
                    val pierced = units.filter { u ->
                        if (u.dead || u.id == target.id) return@filter false
                        val bx = u.gx - pl.fromGx; val by = u.gy - pl.fromGy
                        val along = bx * ux + by * uy
                        val perp = abs(bx * uy - by * ux)
                        along > len && along <= len + 3.5f && perp <= 0.8f
                    }.sortedBy { hypot(it.gx - pl.fromGx, it.gy - pl.fromGy) }.take(2)
                    for (u in pierced) {
                        val distCells = hypot(u.gx - pl.fromGx, u.gy - pl.fromGy)
                        val bonus = 1f + 0.04f * distCells
                        damageUnit(u, p.damage * bonus)
                        events.add(BattleEvent(EventKind.HIT_UNIT, u.x, u.y, p.damage * bonus, u.id))
                    }
                }
            }
            BuildingType.LEI_DRUM -> {
                val radius = 2.2f * if (pl.heavyShot) 1.3f else 1f
                val branchB = pl.towerLevel >= 15 &&
                    CombatMath.effectiveBranch(pl.towerLevel, pl.towerBranch) == 2
                val hit = units.filter { !it.dead && hypot(it.gx - target.gx, it.gy - target.gy) <= radius }
                for (u in hit) {
                    var dmg = p.damage
                    if (branchB && pl.heavyShot && CombatMath.isHeavy(u.armor)) dmg *= 1.35f
                    // 15A 感电：已感电目标再受雷击爆炸电弧 35%（每目标 1.5 秒至多一次）
                    val arc = pl.towerLevel >= 15 && !branchB &&
                        u.status.electricLeft > 0f && u.status.electricCd <= 0f
                    damageUnit(u, dmg, shieldMul = if (branchB && pl.heavyShot) 2f else 1f, isSplash = u.id != target.id)
                    if (arc) {
                        u.status.electricCd = 1.5f
                        for (o in units) {
                            if (!o.dead && hypot(o.gx - u.gx, o.gy - u.gy) <= 1.5f) {
                                damageUnit(o, p.damage * 0.35f, isSplash = true)
                            }
                        }
                    }
                    if (pl.towerLevel >= 15 && !branchB) u.status.applyElectric(4f)
                    if (pl.heavyShot) u.status.applyDiminishingStun(0.6f)
                    events.add(BattleEvent(EventKind.HIT_UNIT, u.x, u.y, dmg, u.id))
                }
                // 5级余音绕梁：额外弹射 2 道闪电链各 55%
                if (pl.towerLevel >= 5) {
                    val chain = units.filter { u ->
                        !u.dead && u !in hit &&
                            hypot(u.gx - target.gx, u.gy - target.gy) <= 2.5f
                    }.sortedBy { hypot(it.gx - target.gx, it.gy - target.gy) }.take(2)
                    for (u in chain) {
                        damageUnit(u, p.damage * 0.55f, isSplash = true)
                        events.add(BattleEvent(EventKind.HIT_UNIT, u.x, u.y, p.damage * 0.55f, u.id))
                    }
                }
            }
            BuildingType.XUANWU_CANNON -> {
                val branch = CombatMath.effectiveBranch(pl.towerLevel, pl.towerBranch)
                val ignore = if (pl.towerLevel >= 10) 0.25f else 0f
                val hit = units.filter {
                    !it.dead && !it.flying && hypot(it.gx - target.gx, it.gy - target.gy) <= 2.0f
                }
                for (u in hit) {
                    val dist = hypot(u.gx - target.gx, u.gy - target.gy)
                    var dmg = p.damage * CombatMath.xuanwuCannonMul(dist, u.armor)
                    if (pl.towerLevel >= 15 && branch == 2) {
                        // 定海神针：对圣兽 +35%，血量低于 12% 斩杀
                        if (u.holy) dmg *= 1.35f
                        if (u.hp < u.maxHp * 0.12f) {
                            damageUnit(u, u.hp + u.shield + 1f, isTrue = true)
                            events.add(BattleEvent(EventKind.HIT_UNIT, u.x, u.y, dmg, u.id))
                            continue
                        }
                    }
                    damageUnit(u, dmg, ignoreArmorFrac = ignore, isSplash = u.id != target.id)
                    events.add(BattleEvent(EventKind.HIT_UNIT, u.x, u.y, dmg, u.id))
                    // 5级震荡波：击退轻中甲并打断（短暂震慑）
                    if (pl.towerLevel >= 5 && !u.dead && !CombatMath.isHeavy(u.armor)) {
                        val dx = u.gx - target.gx; val dy = u.gy - target.gy
                        val d = hypot(dx, dy).coerceAtLeast(0.001f)
                        u.gx = (u.gx + dx / d * 0.8f).coerceIn(0f, GameConfig.BATTLE_GRID_N - 1f)
                        u.gy = (u.gy + dy / d * 0.8f).coerceIn(0f, GameConfig.BATTLE_GRID_N - 1f)
                        u.status.applyStun(0.25f)
                        u.path = emptyList()
                    }
                }
                // 15A 焚海龙炮：熔岩火海 5 秒，每秒 18% 炮击伤害，治疗减半
                if (pl.towerLevel >= 15 && branch == 1) {
                    zones.add(GroundZone(target.gx, target.gy, 2.2f, 5f, p.damage * 0.18f, 0.5f))
                }
            }
            BuildingType.CHIZHANG_DING -> {
                val branch = CombatMath.effectiveBranch(pl.towerLevel, pl.towerBranch)
                val radius = if (p.splashCells > 0f) p.splashCells else 2.2f
                val hit = units.filter {
                    !it.dead && !it.flying && hypot(it.gx - target.gx, it.gy - target.gy) <= radius
                }
                for (u in hit) {
                    applyChizhangPoison(u, p.damage, pl.towerLevel, branch)
                    events.add(BattleEvent(EventKind.HIT_UNIT, u.x, u.y, p.damage * 0.4f, u.id))
                }
            }
            else -> damageUnit(target, p.damage)
        }
    }

    /** 赤瘴鼎毒瘴：4 秒共 160% 攻击（40%/秒），无视 25% 护甲；5/10/15 进化见总案 6.2 */
    private fun applyChizhangPoison(u: Unit, atk: Float, towerLevel: Int, branch: Int) {
        val st = u.status
        when {
            towerLevel >= 15 && branch == 1 ->
                st.applyPoisonStack(0.4f * atk, 4f, 0.25f, atk)
            towerLevel >= 15 && branch == 2 -> {
                st.applyPoison(0.4f * atk, 4f, 0.25f, towerLevel, branch, atk)
                st.raiseArmorBreakFloor(0.40f, 4f)
                st.applyAtkCut(0.25f, 4f)
                st.applyHealCut(1.0f, 4f) // 圣兽/Boss 在治疗结算钳至 50%
            }
            else -> {
                st.applyPoison(0.4f * atk, 4f, 0.25f, towerLevel, branch, atk)
                if (towerLevel >= 5) st.raiseArmorBreakFloor(0.20f, 4f)
            }
        }
    }

    // ---------------- 伤害结算 ----------------

    /**
     * 单位伤害统一入口：护甲公式（破甲/易伤 clamp）→ 溅射减免科技（灵甲护体，
     * 仅玩家异兽）→ 护盾吸收（真伤跳过护盾；雷鼓15B 重鼓护盾双倍）。
     * 返回实际造成的生命+护盾伤害。
     */
    private fun damageUnit(
        u: Unit,
        raw: Float,
        ignoreArmorFrac: Float = 0f,
        isSplash: Boolean = false,
        isTrue: Boolean = false,
        shieldMul: Float = 1f,
        killer: Unit? = null
    ): Float {
        if (u.dead || raw <= 0f) return 0f
        var dmg = if (isTrue) CombatMath.trueDamage(raw, u.status.vulnerable)
        else CombatMath.damageAfterArmor(
            raw, u.armor, u.status.armorBreak, u.status.vulnerable,
            ignoreArmorFrac, u.auraArmor
        )
        if (isSplash && !u.isDefender) dmg *= GameConfig.splashDamageTakenMul(state)
        var left = dmg
        if (!isTrue && u.shield > 0f) {
            val absorbed = minOf(u.shield, left * shieldMul)
            u.shield -= absorbed
            left -= absorbed / shieldMul
        }
        u.hp -= left
        u.hitFlash = 1f
        u.lastHurtAt = elapsed
        if (u.hp <= 0f) onUnitDied(u, killer)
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
        u.switchState(UnitState.Dead)
        // 饕餮吞噬：击杀回复 30% 最大生命（含甲士）
        if (killer != null && !killer.dead && killer.type == BeastType.TAOTIE) {
            val healed = healUnit(killer, 0.30f * killer.maxHp)
            events.add(BattleEvent(EventKind.HEAL, killer.x, killer.y, healed, killer.id))
        }
        // 甲士阵亡：排入俑营复活队列；15B 千机战偶自爆 250% 攻击并击退
        if (u.isDefender) {
            val camp = buildings.firstOrNull { it.id == u.summonTowerId && !it.dead }
            camp?.reviveTimers?.add(CombatMath.yongReviveSec(camp.level, camp.branch))
            if (u.explodeAtkMul > 0f) {
                for (o in units) {
                    if (!o.dead && hypot(o.gx - u.gx, o.gy - u.gy) <= 1.8f) {
                        damageUnit(o, u.atk * u.explodeAtkMul, isSplash = true)
                        val dx = o.gx - u.gx; val dy = o.gy - u.gy
                        val d = hypot(dx, dy).coerceAtLeast(0.001f)
                        o.gx = (o.gx + dx / d * 0.8f).coerceIn(0f, GameConfig.BATTLE_GRID_N - 1f)
                        o.gy = (o.gy + dy / d * 0.8f).coerceIn(0f, GameConfig.BATTLE_GRID_N - 1f)
                        o.path = emptyList()
                    }
                }
            }
        }
        // 寒玉15B 碎玉寒莲：冻结中阵亡炸裂冰锥（60% 寒冰伤害+0.8秒冻结，2秒内不连环）
        if (!u.isDefender && wasFrozen && elapsed - lastShatterAt >= 2f) {
            val hanyu = buildings.firstOrNull {
                !it.dead && it.type == BuildingType.HANYU_TOWER && it.level >= 15 && it.effBranch == 2
            }
            if (hanyu != null) {
                lastShatterAt = elapsed
                for (o in units) {
                    if (!o.dead && o.id != u.id && hypot(o.gx - u.gx, o.gy - u.gy) <= 2.0f) {
                        damageUnit(o, hanyu.damage * 0.6f, isSplash = true)
                        o.status.applyFreeze(0.8f)
                    }
                }
            }
        }
        // 赤瘴10级瘴气蔓延：中毒死亡传染 2.5 格内最近友军并刷新
        if (!u.isDefender && hadPoison && poisonSrcLevel >= 10 && poisonSrcBranch != 1) {
            val next = units.filter { !it.dead && it.id != u.id && !it.flying &&
                hypot(it.gx - u.gx, it.gy - u.gy) <= 2.5f }
                .minByOrNull { hypot(it.gx - u.gx, it.gy - u.gy) }
            if (next != null) applyChizhangPoison(next, poisonSrcAtk, poisonSrcLevel, poisonSrcBranch)
        }
    }

    /** 治疗统一入口：减疗 clamp（圣兽 50% 上限） */
    private fun healUnit(u: Unit, base: Float): Float {
        if (u.dead) return 0f
        val actual = CombatMath.healAmount(base, u.status.healCut, u.holy)
        u.hp = (u.hp + actual).coerceAtMost(u.maxHp)
        return actual
    }

    private fun damageBuilding(b: Building, dmg: Float, attacker: Unit?) {
        if (b.dead) return
        b.hp -= dmg
        b.hitFlash = 1f
        events.add(BattleEvent(EventKind.HIT_BUILDING, b.x, b.y - 42f, dmg, buildingId = b.id))
        if (b.hp <= 0f) {
            destroyBuilding(b)
            if (attacker != null && !attacker.dead && attacker.type == BeastType.TAOTIE) {
                val healed = healUnit(attacker, 0.30f * attacker.maxHp)
                events.add(BattleEvent(EventKind.HEAL, attacker.x, attacker.y, healed, attacker.id))
            }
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
        defenders.removeAll { it.dead }
        projectiles.removeAll { it.dead }
    }

    /** 玩家主动结束战斗并结算：大殿已倒判胜，否则判负，战利品照常结算。 */
    fun endBattle() {
        if (!started || result != null) return
        finish(hallDestroyed)
    }

    private fun checkEnd() {
        if (buildings.all { it.dead }) { finish(true); return }
        if (timeLeft <= 0f) { finish(hallDestroyed); return }
        if (units.isEmpty() && deployableTypes().isEmpty()) finish(hallDestroyed)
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
        // v5.0 战役奖励倍率：首通额外 ×1.5；重复通关前 10 次/日 100% 基础奖励、
        // 第 11 次起 50%（未通关不乘倍率、照常结算已摧毁战利品）。
        val firstClear = won && (state.levelStars[level.id] ?: 0) <= 0
        val repeatCountToday = if (won && !firstClear) nextCampaignRepeatCount() else 0
        val rewardMul = when {
            !won -> 1f
            firstClear -> 1.5f
            repeatCountToday <= 10 -> 1f
            else -> 0.5f
        }
        var reward = (base + hallBonus) * rewardMul
        if (won && !firstClear && stars >= 3) {
            // v5.0：3 星重复通关灵露不低于推荐编队练兵成本的 75%
            // （推荐编队口径自拟：本场部署异兽训练灵露合计）
            val trainCost = deployedTrainDew
            val dewFloor = (trainCost * 0.75f).roundToInt()
            if (reward.dew < dewFloor) reward = reward.copy(dew = dewFloor)
        }
        result = BattleResult(
            won = won, stars = stars, destroyed = destroyedCount,
            reward = reward, deployed = deployedCount, lost = lostCount,
            timeLeft = timeLeft, lootEntries = lootEntries.toList(), hallBonus = hallBonus
        )
        events.add(BattleEvent(if (won) EventKind.WIN else EventKind.LOSE, 0f, 0f, stars.toFloat()))
        applyResult()
    }

    /**
     * 战役重复通关每日计数（v5.0）：真实日历日刷新，返回本次是今日第几次重复通关
     * （1 起）并写入存档状态；首通不调用、不计数。
     */
    private fun nextCampaignRepeatCount(): Int {
        val today = EconomyEngine.todayStr(System.currentTimeMillis())
        if (state.campaignDailyDate != today) {
            state.campaignDailyDate = today
            state.campaignRepeatToday = 0
        }
        state.campaignRepeatToday += 1
        return state.campaignRepeatToday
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

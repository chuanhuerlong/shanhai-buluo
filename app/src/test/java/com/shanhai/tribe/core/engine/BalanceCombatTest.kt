package com.shanhai.tribe.core.engine

import com.shanhai.tribe.core.config.GameConfig
import com.shanhai.tribe.core.model.PlayerState
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

/**
 * fix8-B 数值平衡单测：护甲公式 / Debuff 硬上限 clamp / 异兽技能百分比 /
 * 玄龟炮仅对地+重甲加成 / 灵韵星盘替代制取最高档 / 战后护盾阶梯。
 * 全部走 CombatMath/CombatStatus 纯函数与状态机，不依赖引擎帧循环。
 */
class BalanceCombatTest {

    private fun assertClose(expected: Float, actual: Float, eps: Float = 0.01f) {
        assertEquals(expected.toDouble(), actual.toDouble(), eps.toDouble())
    }

    // ---------------- 护甲公式 ----------------

    @Test
    fun armor_formula() {
        // 实际 = 原始 × 100/(100+有效护甲)
        assertClose(100f, CombatMath.damageAfterArmor(100f, armor = 0f))
        assertClose(50f, CombatMath.damageAfterArmor(100f, armor = 100f))
        // 玄武护甲 60：100×100/160=62.5
        assertClose(62.5f, CombatMath.damageAfterArmor(100f, armor = 60f))
        // 有效护甲保底 0，不出现负护甲增伤
        assertClose(0f, CombatMath.effectiveArmor(-20f, 0f))
        assertClose(100f, CombatMath.damageAfterArmor(100f, armor = -20f))
    }

    @Test
    fun armor_break_cap_55_and_multiplicative() {
        // 破甲总上限 55%：护甲 100 破甲 90% 也只按 55% 算 → 有效护甲 45
        assertClose(0.55f, CombatMath.clampArmorBreak(0.9f))
        assertClose(45f, CombatMath.effectiveArmor(100f, armorBreak = 0.9f))
        // 多来源乘算：20% 与 25% → 1-0.8×0.75=40%
        assertClose(0.40f, CombatMath.combineArmorBreak(0.20f, 0.25f))
        // 乘算后仍钳 55%
        assertClose(0.55f, CombatMath.combineArmorBreak(0.40f, 0.40f))
        // 攻击自带无视护甲与目标破甲乘算叠加：破甲20% + 无视25% = 40%
        // 护甲100 → 有效60 → 100×100/160=62.5
        assertClose(
            62.5f,
            CombatMath.damageAfterArmor(100f, armor = 100f, armorBreak = 0.20f, ignoreArmorFrac = 0.25f)
        )
    }

    @Test
    fun vulnerable_and_slow_clamps() {
        assertClose(0.30f, CombatMath.clampVulnerable(0.8f))
        // 易伤上限 +30%：100 伤最多放大到 130
        assertClose(130f, CombatMath.damageAfterArmor(100f, armor = 0f, vulnerable = 0.8f))
        assertClose(0.65f, CombatMath.clampSlowMove(0.95f))
        assertClose(0.40f, CombatMath.clampSlowAtk(0.9f))
        // 状态施加入口同样 clamp
        val st = CombatStatus()
        st.applySlow(move = 0.95f, atk = 0.9f, duration = 2f)
        assertClose(0.65f, st.slowMove)
        assertClose(0.40f, st.slowAtk)
        st.applyVulnerable(0.8f, 2f)
        assertClose(0.30f, st.vulnerable)
        st.applyArmorBreak(0.4f, 2f)
        st.applyArmorBreak(0.4f, 2f)
        assertClose(0.55f, st.armorBreak)
        // 计时到期清除
        st.tick(2.1f)
        assertClose(0f, st.slowMove)
        assertClose(0f, st.vulnerable)
        assertClose(0f, st.armorBreak)
    }

    @Test
    fun heal_cut_caps() {
        // 普通单位可 100% 禁疗，圣兽/Boss 最高 50% 减疗
        assertClose(0f, CombatMath.healAmount(100f, healCut = 1f, holyOrBoss = false))
        assertClose(50f, CombatMath.healAmount(100f, healCut = 1f, holyOrBoss = true))
        assertClose(80f, CombatMath.healAmount(100f, healCut = 0.2f, holyOrBoss = true))
    }

    // ---------------- 异兽技能百分比 ----------------

    @Test
    fun xuanwu_shield_25_percent_refresh_takes_higher() {
        assertClose(250f, CombatMath.xuanwuShieldAmount(1000f)) // v2.0 25%
        // 刷新取高不叠加：剩 300 不被 250 覆盖，剩 50 补到 250
        assertClose(300f, CombatMath.refreshedShield(300f, 1000f))
        assertClose(250f, CombatMath.refreshedShield(50f, 1000f))
    }

    @Test
    fun zhuque_burn_22_percent_refresh_not_stack() {
        assertClose(22f, CombatMath.burnDps(100f))
        val st = CombatStatus()
        st.applyBurn(CombatMath.burnDps(100f))
        assertClose(22f, st.burnDps)
        assertClose(4f, st.burnLeft)
        st.tick(3f)
        // 同名灼烧刷新持续时间、不叠层：dps 不变，时长回到 4 秒
        st.applyBurn(CombatMath.burnDps(100f))
        assertClose(22f, st.burnDps)
        assertClose(4f, st.burnLeft)
        st.tick(4.1f)
        assertClose(0f, st.burnDps)
    }

    @Test
    fun huodao_self_destruct_tower_times_2() {
        // v5.0：6×攻击 + 8% 当前生命真伤，对城墙/塔 ×1.5；对 Boss 真伤上限 3%
        assertClose(600f, CombatMath.huodaoDamage(100f, isTowerOrWall = false))
        assertClose(680f, CombatMath.huodaoDamage(100f, isTowerOrWall = false, targetCurrentHp = 1000f))
        assertClose(1020f, CombatMath.huodaoDamage(100f, isTowerOrWall = true, targetCurrentHp = 1000f))
        assertClose(30f, CombatMath.huodaoTrueDamage(1000f, targetIsBoss = true))
        assertClose(1.8f, CombatMath.HUODAO_RADIUS)
    }

    @Test
    fun qilin_aura_armor_plus_20() {
        // v5.0 麒麟 +10 临时护甲
        assertClose(10f, CombatMath.QILIN_AURA_ARMOR)
        assertClose(3.5f, CombatMath.QILIN_AURA_CELLS)
        // 护甲 45 的麒麟在光环内有效护甲 55：100×100/155≈64.5
        assertClose(
            100f * 100f / 155f,
            CombatMath.damageAfterArmor(100f, armor = 45f, auraArmorBonus = CombatMath.QILIN_AURA_ARMOR)
        )
        // 光环护甲同样吃破甲：(45+10)×(1-0.5)=27.5
        assertClose(27.5f, CombatMath.effectiveArmor(45f, 0.5f, CombatMath.QILIN_AURA_ARMOR))
    }

    // ---------------- 玄龟炮：仅对地 + 核心/外圈 + 重甲加成 ----------------

    @Test
    fun xuanwu_cannon_ground_only_and_heavy_bonus() {
        // 玄龟炮/机关俑营/赤瘴鼎 canHitAir=false：打不到飞行单位
        assertFalse(CombatMath.towerCanHit(canHitAir = false, targetFlying = true))
        assertTrue(CombatMath.towerCanHit(canHitAir = false, targetFlying = false))
        // 青鸾/雷鼓/寒玉 canHitAir=true：对空地
        assertTrue(CombatMath.towerCanHit(canHitAir = true, targetFlying = true))
        assertTrue(CombatMath.towerCanHit(canHitAir = true, targetFlying = false))

        // 核心 1.0 格 135%，外圈 100%，圈外 0（v2.0）
        assertClose(1.35f, CombatMath.xuanwuCannonMul(0.5f, targetArmor = 0f))
        assertClose(1.0f, CombatMath.xuanwuCannonMul(1.5f, targetArmor = 0f))
        assertClose(0f, CombatMath.xuanwuCannonMul(2.5f, targetArmor = 0f))
        // 重甲（基础护甲>=30）额外 +40%（v2.0）
        assertTrue(CombatMath.isHeavy(30f))
        assertFalse(CombatMath.isHeavy(29f))
        assertClose(1.35f * 1.40f, CombatMath.xuanwuCannonMul(0.5f, targetArmor = 35f))
        assertClose(1.40f, CombatMath.xuanwuCannonMul(1.5f, targetArmor = 60f))
    }

    // ---------------- 灵韵星盘：替代制取最高档不叠加 ----------------

    @Test
    fun lingyun_aura_replacement_takes_highest() {
        val lv1 = CombatMath.lingyunAura(1, 0)
        assertClose(0.08f, lv1.atkSpeedBonus)
        val lv5 = CombatMath.lingyunAura(5, 0)
        assertClose(0.10f, lv5.atkSpeedBonus)
        assertClose(0.08f, lv5.rangeBonus)
        val lv10 = CombatMath.lingyunAura(10, 0)
        assertClose(0.10f, lv10.critChance)
        assertClose(1.40f, lv10.critMul)
        // 15A 替代为攻速+14%/伤害+5%/射程+10%/暴击；未选分支默认 A
        val lv15a = CombatMath.lingyunAura(15, 0)
        assertClose(0.14f, lv15a.atkSpeedBonus)
        assertClose(0.05f, lv15a.damageBonus)
        assertClose(0.10f, lv15a.rangeBonus)
        assertTrue(lv15a.cooldownPulse)
        // 15B 保留 10 级增益 + 击杀掉落
        val lv15b = CombatMath.lingyunAura(15, 2)
        assertClose(0.10f, lv15b.atkSpeedBonus)
        assertTrue(lv15b.killDrop)

        // 多座重叠只取最高档，不叠加：1级+10级 = 10级档（攻速仍 +10% 不是 +18%）
        val best = CombatMath.bestLingyunAura(listOf(lv1, lv10, lv5))!!
        assertEquals(lv10.tier, best.tier)
        assertClose(0.10f, best.atkSpeedBonus)
        // 两座 15A 也不叠加
        val best2 = CombatMath.bestLingyunAura(listOf(lv15a, lv15a))!!
        assertClose(0.14f, best2.atkSpeedBonus)
        assertTrue(CombatMath.bestLingyunAura(emptyList()) == null)
    }

    // ---------------- 机关俑营 / 战后护盾 ----------------

    @Test
    fun yong_camp_counts_revive_armor() {
        assertEquals(2, CombatMath.yongSoldierCount(1, 0))
        assertEquals(3, CombatMath.yongSoldierCount(5, 0))
        assertEquals(1, CombatMath.yongSoldierCount(15, 1)) // 镇岳巨灵合体
        assertEquals(3, CombatMath.yongSoldierCount(15, 2)) // 千机战偶上限 3（v2.0）
        assertClose(12f, CombatMath.yongReviveSec(1, 0))
        assertClose(9f, CombatMath.yongReviveSec(5, 0))
        assertClose(10f, CombatMath.yongReviveSec(15, 1))
        assertClose(8f, CombatMath.yongReviveSec(15, 2)) // v2.0 复活 8s
        // v5.0 甲士 35 甲每级+1 上限49，15A 巨灵 65；攻击 18×1.09^(L-1)
        assertClose(35f, CombatMath.yongSoldierArmor(1, 0))
        assertClose(44f, CombatMath.yongSoldierArmor(10, 0))
        assertClose(49f, CombatMath.yongSoldierArmor(15, 2))
        assertClose(65f, CombatMath.yongSoldierArmor(15, 1))
        assertClose(18f, CombatMath.yongSoldierAtk(1))
        assertClose(18f * 3.3417f, CombatMath.yongSoldierAtk(15))
    }

    @Test
    fun defense_shield_tiers() {
        val now = 1_000_000L
        // 损失 <30% 且守军阵亡 <50%：无盾
        val s1 = PlayerState()
        assertEquals(0, GameConfig.applyDefenseShield(s1, 0.2f, 0.4f, now))
        assertEquals(0L, s1.shieldUntilAt)
        // 建筑损失 >=30% 或守军阵亡 >=50%：8 小时
        val s2 = PlayerState()
        assertEquals(8, GameConfig.applyDefenseShield(s2, 0.3f, 0f, now))
        assertEquals(now + 8 * 3600_000L, s2.shieldUntilAt)
        val s3 = PlayerState()
        assertEquals(8, GameConfig.applyDefenseShield(s3, 0f, 0.5f, now))
        // 全推 >=70% 或守军全灭：14 小时
        val s4 = PlayerState()
        assertEquals(14, GameConfig.applyDefenseShield(s4, 0.7f, 0f, now))
        assertEquals(now + 14 * 3600_000L, s4.shieldUntilAt)
        val s5 = PlayerState()
        assertEquals(14, GameConfig.applyDefenseShield(s5, 0f, 1f, now))
    }
}

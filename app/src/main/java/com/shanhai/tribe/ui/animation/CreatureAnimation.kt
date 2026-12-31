package com.shanhai.tribe.ui.animation

import com.shanhai.tribe.core.engine.BattleEngine
import com.shanhai.tribe.core.model.BeastType
import kotlin.math.PI
import kotlin.math.sin

/**
 * 美术升级 S2：统一异兽动画系统（表现层）。
 * 战斗逻辑决定命中/伤害/生死；本层只把逻辑状态映射为动画状态与程序化姿态，
 * Spine 资源就绪的异兽走骨骼动画，其余走 PNG 精灵+程序化姿态（呼吸/起伏/前冲/闪白）。
 */

enum class CreatureAnimationState { IDLE, MOVE, ATTACK, SKILL, HIT, DEATH }

enum class CreatureRendererKind { SPINE, SPRITE }

/** 每种异兽的美术配置（配置驱动，新旧资源可切换，PNG 兜底永不删除） */
data class CreatureArtConfig(
    val beast: BeastType,
    val renderer: CreatureRendererKind = CreatureRendererKind.SPRITE,
    /** Spine 资源目录名 assets/creatures/<dir>/（skeleton.skel/.atlas/.png），null=无骨骼资源 */
    val spineDir: String? = null,
    val animations: Map<CreatureAnimationState, String> = DEFAULT_ANIMATIONS,
    /** 脚底锚点（相对精灵宽高 0..1） */
    val anchorX: Float = 0.5f,
    val anchorY: Float = 0.92f,
    val shadowScale: Float = 1f,
    /** Spine 骨骼单位→世界单位缩放（导出像素口径时约 0.16，S3 逐只标定） */
    val spineScale: Float = 0.16f
) {
    companion object {
        val DEFAULT_ANIMATIONS = mapOf(
            CreatureAnimationState.IDLE to "idle",
            CreatureAnimationState.MOVE to "walk",
            CreatureAnimationState.ATTACK to "attack",
            CreatureAnimationState.SKILL to "skill",
            CreatureAnimationState.HIT to "hit",
            CreatureAnimationState.DEATH to "death"
        )
    }
}

object CreatureArtConfigs {
    // S3：10 种异兽清单。当前无 Spine 编辑器导出资源，全部 SPRITE 程序化动画；
    // 任一异兽骨骼资源入 assets/creatures/<dir>/ 后把 renderer 改 SPINE 并填 spineDir 即切换。
    private val configs: Map<BeastType, CreatureArtConfig> =
        BeastType.entries.associateWith { CreatureArtConfig(it) }

    fun of(beast: BeastType): CreatureArtConfig = configs.getValue(beast)
    fun all(): Collection<CreatureArtConfig> = configs.values
}

/** 状态优先级：DEATH > HIT > SKILL > ATTACK > MOVE > IDLE（霸体等打断规则由战斗设计在映射前处理） */
object AnimationStateMapper {
    fun priority(state: CreatureAnimationState): Int = when (state) {
        CreatureAnimationState.DEATH -> 5
        CreatureAnimationState.HIT -> 4
        CreatureAnimationState.SKILL -> 3
        CreatureAnimationState.ATTACK -> 2
        CreatureAnimationState.MOVE -> 1
        CreatureAnimationState.IDLE -> 0
    }

    /** 多个候选状态取最高优先级；死亡锁定不可被覆盖 */
    fun resolve(candidates: Collection<CreatureAnimationState>): CreatureAnimationState =
        candidates.maxByOrNull { priority(it) } ?: CreatureAnimationState.IDLE

    /** 进攻战斗 UnitState → 动画状态 */
    fun fromBattle(state: BattleEngine.UnitState, dead: Boolean, hitFlash: Float): CreatureAnimationState {
        if (dead || state == BattleEngine.UnitState.Dead) return CreatureAnimationState.DEATH
        if (hitFlash > 0.6f) return CreatureAnimationState.HIT
        return when (state) {
            BattleEngine.UnitState.Spawn, BattleEngine.UnitState.Engage -> CreatureAnimationState.IDLE
            BattleEngine.UnitState.March -> CreatureAnimationState.MOVE
            BattleEngine.UnitState.Windup, BattleEngine.UnitState.Hit,
            BattleEngine.UnitState.Recover -> CreatureAnimationState.ATTACK
            BattleEngine.UnitState.Dead -> CreatureAnimationState.DEATH
        }
    }

    /** 防守单位无显式状态机：由移动/冷却/受击推导 */
    fun fromDefense(dead: Boolean, hitFlash: Float, moving: Boolean, attacking: Boolean): CreatureAnimationState =
        resolve(
            buildList {
                if (dead) add(CreatureAnimationState.DEATH)
                if (hitFlash > 0.6f) add(CreatureAnimationState.HIT)
                if (attacking) add(CreatureAnimationState.ATTACK)
                if (moving) add(CreatureAnimationState.MOVE)
                add(CreatureAnimationState.IDLE)
            }
        )

    fun isLooping(state: CreatureAnimationState): Boolean =
        state == CreatureAnimationState.IDLE || state == CreatureAnimationState.MOVE
}

/**
 * 程序化姿态参数（PNG 精灵动画）：由动画状态+时间推导，
 * 供 SpriteDraw.drawBeast 消费；Spine 路径不使用。
 */
data class CreaturePose(
    val bobAmp: Float = 0f,
    val bobHz: Float = 1.8f,
    val breathAmp: Float = 0.03f,
    val leanDeg: Float = 0f,
    val lunge: Float = 0f,
    val pop: Float = 1f,
    val alpha: Float = 1f,
    val flashAlpha: Float = 0f,
    /** 纵向压扁（受击/死亡）1=正常 */
    val squashY: Float = 1f
)

object CreaturePoseSolver {
    /**
     * @param t 动画时钟秒（全局 battleT + 单位相位偏移，避免同屏同步呼吸）
     * @param stateTime 当前状态已持续秒
     * @param attackPhase 攻击周期相位 0..1（Windup/Hit/Recover 归一）
     */
    fun solve(
        state: CreatureAnimationState,
        t: Float,
        stateTime: Float,
        attackPhase: Float = 0f,
        hitFlash: Float = 0f,
        flying: Boolean = false
    ): CreaturePose = when (state) {
        CreatureAnimationState.IDLE -> CreaturePose(
            bobAmp = if (flying) 3f else 0f, bobHz = 0.9f,
            breathAmp = 0.03f, flashAlpha = hitFlash * 0.7f
        )
        CreatureAnimationState.MOVE -> CreaturePose(
            bobAmp = if (flying) 3.5f else 2.5f, bobHz = 1.8f,
            leanDeg = 3f, breathAmp = 0.015f, flashAlpha = hitFlash * 0.7f
        )
        CreatureAnimationState.ATTACK -> {
            val p = attackPhase.coerceIn(0f, 1f)
            CreaturePose(
                // 前 40% 蓄力后仰，中段前冲，尾段回位
                leanDeg = if (p < 0.4f) 8f * (p / 0.4f) else 8f * (1f - (p - 0.4f) / 0.6f),
                lunge = when {
                    p < 0.4f -> 0f
                    p < 0.6f -> 14f * ((p - 0.4f) / 0.2f)
                    else -> 14f * (1f - (p - 0.6f) / 0.4f)
                },
                breathAmp = 0.01f, flashAlpha = hitFlash * 0.7f
            )
        }
        CreatureAnimationState.SKILL -> CreaturePose(
            pop = 1f + 0.12f * sin((stateTime * PI).toFloat()).coerceAtLeast(0f),
            leanDeg = -6f, breathAmp = 0.05f, flashAlpha = hitFlash * 0.7f
        )
        CreatureAnimationState.HIT -> CreaturePose(
            leanDeg = -7f, squashY = 0.92f, flashAlpha = 0.75f
        )
        CreatureAnimationState.DEATH -> {
            val p = (stateTime / 0.6f).coerceIn(0f, 1f)
            CreaturePose(alpha = 1f - p, squashY = 1f - 0.55f * p, leanDeg = 24f * p, breathAmp = 0f)
        }
    }
}

/** 深度排序键：层 → 世界 Y（脚底）→ 稳定 id（S6 规范） */
data class RenderDepth(val layer: Int, val worldY: Float, val stableId: Int) : Comparable<RenderDepth> {
    override fun compareTo(other: RenderDepth): Int =
        compareValuesBy(this, other, { it.layer }, { it.worldY }, { it.stableId })

    companion object {
        const val LAYER_GROUND = 0
        const val LAYER_WORLD = 1
        const val LAYER_EFFECT = 2
        const val LAYER_UI_WORLD = 3
    }
}

/**
 * 统一异兽渲染接口（S2）。实现：SpriteCreatureRenderer（PNG+程序化姿态）、
 * SpineCreatureRenderer（骨骼，资源缺失时自动回退精灵）。
 * update 由 GameLoop deltaTime 驱动，不由 Compose 重组驱动。
 */
interface CreatureRenderer {
    fun update(deltaTime: Float)
    fun play(state: CreatureAnimationState)
    fun dispose()
}

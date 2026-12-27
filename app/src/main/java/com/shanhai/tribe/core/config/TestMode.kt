package com.shanhai.tribe.core.config

import com.shanhai.tribe.core.model.PlayerState
import com.shanhai.tribe.core.model.Resources

/**
 * 测试版开关：仅 applicationId 带 .test 后缀的测试包在启动时置 true
 * （见 GameStore init 按 packageName 判定）。正式版恒为 false，
 * 无无限资源、无手动触发兽潮入口。测试版与正式版包名不同、存档独立。
 */
object TestMode {
    var enabled: Boolean = false

    fun canAfford(state: PlayerState, cost: Resources): Boolean =
        enabled || state.resources.canAfford(cost)

    fun spend(state: PlayerState, cost: Resources) {
        if (!enabled) state.resources -= cost
    }
}

package com.shanhai.tribe.core.audio

/**
 * 音效占位接口：游戏内所有音效经 [Audio.manager] 单点调用。
 * 当前提供 NoOp 空实现；接入真实音频时实现 [SoundManager] 并替换 [Audio.manager] 即可，
 * 无需改动任何调用方代码。
 */
enum class SoundId {
    CLICK, BUILD, UPGRADE, TRAIN, DEPLOY, HIT_UNIT, HIT_BUILDING, EXPLODE, HEAL, SHIELD, WIN, LOSE, COLLECT, EVOLVE
}

interface SoundManager {
    fun play(id: SoundId)
}

object NoOpSoundManager : SoundManager {
    override fun play(id: SoundId) = Unit
}

object Audio {
    var manager: SoundManager = NoOpSoundManager
}

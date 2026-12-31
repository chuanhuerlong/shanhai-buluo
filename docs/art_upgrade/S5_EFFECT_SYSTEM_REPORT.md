# S5 战斗特效系统报告

- `ui/animation/Effects.kt`：`ParticleSystem` 对象池+上限 240+生命周期+重力，burst/update/draw；`SpriteAnimationPlayer` 序列帧纯函数；`ScreenShake` 振幅指数衰减纯函数（与地震征兆共用口径）。
- 现有程序化弹道/血条/射程圈/受击闪白保留；特效由战斗事件驱动，不决定伤害。
- 单测覆盖粒子上限/回收、帧索引、震动衰减。序列帧素材（爆炸/烟雾图集）未制作，播放器接口已备。

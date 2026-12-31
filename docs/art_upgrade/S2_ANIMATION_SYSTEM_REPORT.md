# S2 统一异兽动画系统报告

- `ui/animation/CreatureAnimation.kt`：`CreatureAnimationState{IDLE,MOVE,ATTACK,SKILL,HIT,DEATH}`、优先级 DEATH>HIT>SKILL>ATTACK>MOVE>IDLE、死亡锁定；`AnimationStateMapper.fromBattle`（UnitState 映射）/`fromDefense`（移动/冷却/受击推导）；`CreatureArtConfig` 配置驱动（renderer/动画名/锚点/阴影/spineScale），10 种异兽全覆盖、当前全部 SPRITE 兜底。
- `CreaturePoseSolver`：程序化姿态纯函数（呼吸/起伏/蓄力后仰/前冲/受击压扁闪白/死亡淡出压扁），单位相位偏移避免同屏同步。
- 接入：进攻 `BattleScreen.drawBattleUnit` 改走映射+姿态（替代散落参数）；防守 `DefenseScreen.drawUnit` 此前静态贴图，现补呼吸/起伏/受击姿态。逻辑/表现分离不变，动画不决定伤害。
- `CreatureRenderer` 接口 + Spine 实现（S1）；精灵路径由 drawBeast+姿态承担。update 由帧时钟驱动，不由重组驱动。
- 单测：ArtUpgradeTest 覆盖映射/优先级/姿态/配置完整性。

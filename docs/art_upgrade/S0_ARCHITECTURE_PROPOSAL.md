# S0 架构提案 — 《山海部落》美术升级

- 日期：2026-12-31。基于 S0_PROJECT_AUDIT 与 S0_SPINE_COMPATIBILITY。S0 完成后停止，待人工确认再进 S1。

## 1. 推荐集成方案（核心决策）

**不用 SpineView，不用离屏 Bitmap，不迁移引擎。** 在现有单 Canvas 的 DrawScope 世界变换块内，经 `drawContext.canvas.nativeCanvas` 调用官方 `SkeletonRenderer.renderToCanvas`，把每只 Spine 异兽作为现有深度排序 drawables 列表中的一项绘制。

理由：官方明确支持 SpineView 之外渲染到 Canvas；本项目已有 nativeCanvas 先例（TerrainRenderer 高清草地）；Y 排序、摄像机变换、命中测试全部原样保留；逻辑/表现分离不被破坏。

```
GameStore.frameTick(dt)                      （现有，不动）
  └─ battle/defense.tick(dt)                 （现有引擎，不动）
  └─ AnimationController.update(dt)          （新增：按单位状态机映射动画）
       └─ 每单位 SpineCreatureInstance.update(dt) → AnimationState 推进+姿态应用
Canvas DrawScope（现有三画面）
  └─ withWorldCamera 变换块
       └─ drawables 深度列表（现有模式，进攻画面改为与防守一致的合并排序）
            ├─ 建筑 PNG（现有）
            ├─ 异兽：Spine → nativeCanvas.renderToCanvas / PNG → drawBeast（并存，配置切换）
            └─ 特效/弹道/血条（现有程序化，S5 扩展）
```

## 2. 模块划分（S1/S2 落地范围）

新增包 `ui/animation/`（表现层，不进 core，避免 core 依赖 Android Canvas/Spine）：

- `SpineAssetCache.kt`：种类级缓存 `AndroidTextureAtlas + SkeletonData`（共享不可变），预加载与释放；导出规范非预乘 alpha、.skel 二进制优先。
- `SpineCreatureInstance.kt`：每单位 `Skeleton + AnimationState`（或 AndroidSkeletonDrawable 构造共享版），`update(dt)`、`setAnimation(name, loop)`、镜像/缩放/锚点换算、dispose。
- `SpineRenderAdapter.kt`：`DrawScope.drawSpine(instance, worldX, worldY, scale, facing)`——nativeCanvas 取用、坐标翻转（Spine Y 向上→世界 Y 向下）、脚底锚点对齐、受击闪白（骨骼 tint 或叠加绘制，S1 定）。
- `CreatureRenderer.kt` + `AnimationController.kt` + `AnimationStateMapper.kt`（S2）：统一接口，PNG 实现包装现有 `SpriteDraw.drawBeast`，Spine 实现包装上两类；状态映射以现有 `UnitState{Spawn,March,Engage,Windup,Hit,Recover,Dead}` 为输入，映射 idle/walk/attack/hit/death，优先级与打断规则按方案 §5.3 并结合霸体等现有机制细化。
- 配置驱动：异兽配置（GameConfig.beastConfig 扩展或独立 `CreatureArtConfig`）声明 renderer 类型、动画名映射、锚点、缩放、阴影参数；新旧资源可切换，PNG 兜底永不删除。

## 3. 需要修改的现有文件清单（预估，S1 只动前两类）

| 文件 | 改动 | 阶段 |
|---|---|---|
| `app/build.gradle.kts` + 仓库配置 | 新增 spine-android 依赖（版本锁定）、Sonatype 仓库 | S1 |
| 新增 `ui/animation/*` | 上述适配模块 | S1/S2 |
| `ui/battle/BattleScreen.kt` | 单位绘制改走 CreatureRenderer；建筑/单位合并深度排序 | S2 |
| `ui/defense/DefenseScreen.kt` | 同上（已有合并排序，只换单位绘制） | S2 |
| `ui/GameStore.kt` | frameTick 内驱动 AnimationController.update(dt×倍速)、单位实例生命周期管理（部署创建/死亡回收/离场释放） | S2 |
| `core/config/GameConfig.kt` | 异兽美术配置字段（renderer/动画名/锚点/缩放） | S2/S3 |
| `ui/ArtAssets.kt` | 与 SpineAssetCache 统一预加载策略（顺带治理同步解码） | S2 |
| `core/engine/*` | **不改**（至多只读暴露状态，已足够） | — |
| 存档/数值/地图/摄像机 | **不改** | — |

## 4. 阶段建议（对方案的调整意见）

1. **S1 前置决策（人工）**：①是否购买 Spine Essential（或 Professional）许可证——决定能否分发与骨骼功能上限；②编辑器/runtime 版本锁定 4.2 还是 4.3；③测试异兽选哪只（建议九尾狐或穷奇：四足、轮廓清晰、动画需求典型）。
2. **S1 验证清单**（一只测试异兽，独立测试场景或测试版入口）：nativeCanvas 直绘与世界变换继承、锚点/镜像/缩放、Mesh/Clipping/Blend 实测、事件回调、10/30/50 实例帧耗时与内存、APK 体积增量、资源释放无泄漏。产出 S1_SPINE_POC_REPORT。
3. **S2**：统一接口+状态映射，先接进攻画面一只异兽，PNG 并存切换验证后再扩防守。
4. **S3**：逐只转换，产能为瓶颈；建议顺序按出场频率（穷奇/九尾狐/饕餮优先），每只验收后切换配置。无高质量骨骼的异兽保留 PNG 程序化动画（现有 drawBeast 效果不差）。
5. **S4 建筑**：维持 PNG 主体+部件动画；注意现有建筑为整图精灵，拆部件需重新出图（炮塔旋转等），工作量单列评估，不与 S3 并行抢产能。
6. **S5 特效**：以现有 BattleEvent 队列为驱动入口，序列帧+粒子+对象池；弹道程序化保留。
7. **S7 性能**：补真机/模拟器帧率基线（S0 未测项），再定优化目标。

## 5. 风险与对策（摘要）

- 授权：见兼容性报告 §3，先决策。
- 锚点错位复发：适配层坐标换算写单测（脚底锚点、镜像、缩放三组用例），验收截图对照占地菱形。
- 性能未知：S1 即测 50 实例，不等 S7。
- 产能：S3 逐只、PNG 兜底，不批量承诺。
- 版本锁定：规范文档写死编辑器版本与导出设置（非预乘、二进制 .skel、atlas 页尺寸上限）。

## 6. S0 验收自查

- 三份报告完整，含真实路径/类名/函数名 ✅
- 未修改生产代码、未新增依赖（仅新增 docs/art_upgrade/ 三文件；工作区原有 45 处未提交修改未触碰）✅
- 现有单测 185/185 通过并记录 ✅
- Spine 真实 API/版本/许可证已查官方文档核实 ✅
- 兼容性风险已说明 ✅
- **停止，等待人工确认（许可证决策 + 是否进 S1）。**

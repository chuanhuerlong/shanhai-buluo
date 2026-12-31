# S0 Spine 兼容性核实报告 — 《山海部落》

- 日期：2026-12-31。核实来源：Esoteric Software 官方 spine-android 文档（es.esotericsoftware.com/spine-android，2026-12-31 抓取）、Spine Runtimes License Agreement（2026-11-14 版）、Spine Editor License Agreement（2026-12-11 版）、spine-runtimes GitHub 仓库。未臆测 API；文档未明确处标注「S1 实测」。

## 1. 官方 Android Runtime 现状

- **存在官方 spine-android runtime**（2024-09-16 发布），构建于 spine-libgdx 之上，逻辑层复用 spine-libgdx 核心类，**渲染层不走 libGDX/OpenGL，而是 Android Canvas**（`Canvas.drawVertices` + BitmapShader）。这意味着接入不需要 libGDX 游戏框架、不需要 GLSurfaceView。
- 依赖：`com.esotericsoftware.spine:spine-android:4.2.+`（官方文档示例），Maven Central + Sonatype snapshots 仓库；**runtime 的 major.minor 必须与导出数据的 Spine 编辑器 major.minor 一致**，换大版本须重新导出全部骨骼数据。当前最新非 beta 为 4.3（spine-runtimes 4.3 分支，spine-libgdx 4.3.x；官方文档示例仍写 4.2.+，S1 选型时以编辑器版本为准锁定）。
- 最低 SDK 24；本项目 minSdk 26，满足。
- 官方示例全部为 Kotlin + Jetpack Compose（SimpleAnimation/PlayPause/AnimationStateEvents/DressUp/IKFollowing/DisableRendering 等），但示例的 Compose 接入方式是 `AndroidView { SpineView }`——**一个 View 一个骨骼**，与本项目单 Canvas 多单位+Y 排序的架构不匹配，**不能照搬 SpineView 路线**（方案也已禁止每异兽一个 View）。

## 2. 关键 API（官方文档核实）

| 类 | 作用 | 与本项目关系 |
|---|---|---|
| `SkeletonData` | 骨骼/插槽/附件/约束/皮肤/动画的共享蓝图；多 Skeleton 可共享同一 SkeletonData+Atlas，省内存与加载 | ✅ 共享成立，异兽种类级缓存 |
| `Skeleton` | 单实例姿态（骨骼变换、插槽、当前皮肤） | ✅ 每只异兽独立实例 |
| `AnimationState` + `AnimationStateData` | 轨道动画队列、混合（setAnimation/addAnimation/setEmptyAnimation/clearTrack）、默认/成对 mix 时间 | ✅ 状态机映射目标 |
| `AnimationState.AnimationStateListener` | start/interrupt/end/dispose/complete/event 回调 | ✅ 攻击事件表现挂点（不作伤害依据） |
| `AndroidTextureAtlas` | 加载 .atlas + PNG 页 | Atlas 纹理为 Bitmap（RGBA8888），无 GPU 压缩纹理 |
| `SkeletonDataUtils` | 从 assets 加载 SkeletonData | 加载入口 |
| `AndroidSkeletonDrawable` | 打包 Atlas+Skeleton+AnimationState；构造可传入共享 Atlas/SkeletonData；`update(dtSeconds)` 推进动画并应用姿态 | ✅ **S1 核心类**：可脱离 SpineView 独立使用 |
| `SkeletonRenderer` | 把 Skeleton 当前姿态转 `RenderCommand` 列表并渲染到 Canvas | ✅ **绘制入口** |
| `SkeletonDrawable.render()` / `renderToCanvas(canvas, commands)` / `renderToBitmap()` | 生成渲染命令、画到 android.graphics.Canvas 或 Bitmap | ✅ 官方明确支持「在 SpineView 之外渲染到 Canvas/Bitmap」 |

- **没有 Compose DrawScope 接口**（官方未提供，符合方案预期）。但本项目已有在 DrawScope 内取 `drawContext.canvas.nativeCanvas` 的先例（`TerrainRenderer.kt:115`），故适配路径为：DrawScope 世界变换块内 → nativeCanvas → `renderToCanvas`。变换矩阵由 Compose 的 drawContext 维护，nativeCanvas 绘制自动继承当前变换（clip/translate/scale），S1 需实测确认（含硬件加速层下 drawVertices 行为）。
- **不需要离屏 Bitmap**：官方 renderToCanvas 直绘是正道；renderToBitmap 仅作缩略图等场景。离屏方案性能差，不采用。
- 不需要自定义渲染适配器重写网格绘制：官方 SkeletonRenderer 已处理 Region/Mesh/Clipping 附件、插槽绘制顺序、混合模式（spine-libgdx 为参考实现、支持全部 Spine 特性；spine-android 渲染层基于同一 RenderCommand）。具体 BlendMode 在 Canvas 上的映射精度、Clipping 表现，S1 用测试骨骼实测（方案要求不得只验四边形）。
- 已知限制：**不支持预乘 alpha 导出的 atlas**（Android 技术限制，官方明示）——导出规范必须写死非预乘。
- 线程：文档未声明多线程安全；按主线程使用（与现有帧循环同线程），加载为 SpineView 异步、独立使用 AndroidSkeletonDrawable 时加载时机自理（建议预加载+缓存，避免首帧解码卡顿，与现有 ArtAssets 同步解码问题一并治理）。

## 3. 许可证（重要，先于技术选型）

- Spine Runtimes 本身免费集成，但**条件是产品使用者/集成者持有 Spine Editor 许可证**：Runtimes License Agreement（2026-11-14 版）规定，集成 runtime 的产品须满足「每个产品用户自备编辑器许可证，或集成者已获编辑器许可证并遵守 Editor License Agreement 第 2 节」；再分发须附许可证与版权声明；产品不得替代编辑器做骨骼编辑。
- Editor License 第 2 节要点：集成时须持有有效编辑器许可证（Trial 不算，§1.4.1 明示 Trial 不授予 runtime 权利）；Essential 档即可（官方论坛确认：只集成不编辑，Essential 足够，一次性付费、终身有效，论坛提及价格 $69，以官网现价为准）；年收入/融资超 $500,000 须 Enterprise（年费）。
- **对本项目的含义**：用户目前无 Spine 编辑器许可证的记录。S1 若仅做技术验证（不分发），评估用途免费（仓库 README：可免费评估 runtime 与示例）；**一旦把含 runtime 的 APK 分发（哪怕发给自己手机之外的人/上架），须先购 Essential 许可证**。自用测试包的边界建议购买后无争议。另：制作骨骼动画本身也需要编辑器（Essential 功能子集：无网格变形权重等高级功能？Essential 与 Professional 功能差异 S1 前须核对——若异兽需要 MeshAttachment 权重变形，可能需 Professional）。
- 替代路线（若不购许可证）：自研骨骼动画格式/运行时（clean-room，官方明示自写加载显示库不需要 runtime 许可证，但不得抄 runtime 代码）——工作量大，不推荐；或退回序列帧+程序化动画（现有 drawBeast 强化），零授权问题。**此决策点须人工确认后再进 S1。**

## 4. 与现有架构的兼容性逐项

| 问题 | 结论 |
|---|---|
| SkeletonData 共享 | ✅ 官方支持，种类级缓存 |
| Skeleton 独立实例 | ✅ 每单位一个 Skeleton+AnimationState（或 AndroidSkeletonDrawable） |
| AnimationState 更新 | ✅ `update(dt 秒)`，与 frameTick dt 直接对齐；倍速/暂停天然跟随 |
| 绘制目标 | ✅ android.graphics.Canvas（renderToCanvas），DrawScope 内 nativeCanvas 已有先例 |
| Compose DrawScope 接口 | ❌ 无官方接口，走 nativeCanvas 适配（薄封装，非重写渲染） |
| 自定义适配器 | 仅需薄适配层（坐标/锚点/镜像/缩放），不需自研网格渲染 |
| 离屏 Bitmap | 不需要 |
| Y 排序保留 | ✅ 在现有 drawables 深度列表里把 Spine 绘制作为一项插入，顺序完全自控（防守画面模式推广到进攻） |
| Atlas/透明 | ✅ 非预乘 alpha atlas；纹理 Bitmap 驻留，种类数×图集页数控制内存 |
| 网格变形/Clipping/Blend | 逻辑层全支持（参考实现）；Canvas 渲染层表现 S1 实测 |
| 镜像/缩放 | 骨骼 scaleX=-1 或根骨骼缩放；与现有 facing 语义对齐，S1 实测 |
| 事件 | AnimationStateListener.event 可用；只驱动表现 |
| minSdk | 24 ≤ 项目 26 ✅ |
| 依赖体积 | spine-android 拉入 spine-libgdx + libGDX 核心依赖（仅逻辑层使用，但依赖仍在包内）；APK 体积增量 S1 实测，混淆/裁剪（release 现未开 minify）后续评估 |

## 5. 风险

1. **授权风险（最高）**：无编辑器许可证分发含 runtime 的包即违规；Essential/Professional 功能差异影响骨骼制作上限。先决策再开工。
2. **美术产能风险**：10 种异兽×5 动画的骨骼绑定与动画制作是全项目最大工作量，AI 生成 PNG 无法直接变 Spine 骨骼（需切件分层+绑骨+K 帧）；S3 必须逐只推进、PNG 并存兜底。
3. **Canvas 渲染性能**：drawVertices 在硬件加速下的批量效率、数十单位同屏帧耗时，无官方基准，S1/S7 实测；纹理 RGBA8888 驻留内存。
4. **版本锁定**：编辑器与 runtime major.minor 强绑定，升级须全量重导出；选型时锁定 4.2 或 4.3 并写入规范。
5. **坐标系差异**：Spine 骨骼坐标 Y 轴向上、原点在脚底，与等距世界坐标（Y 向下）的翻转/锚点换算须在适配层一次做对并单测锁定（本项目已有多次锚点错位前科，fix15/fix16）。
6. 依赖引入 libGDX 传递依赖，与「不迁移 libGDX」原则的关系：仅用其逻辑类、不使用其渲染/框架，属官方 spine-android 的既定构成，非框架迁移；但包体积与方法数增量需记录。

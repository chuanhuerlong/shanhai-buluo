# S0 项目只读勘察报告 — 《山海部落》

- 日期：2026-12-31
- 阶段：S0（只读，未修改任何生产代码，未新增依赖）
- Git 状态：本地 HEAD `785f4ff`（fix10），工作区有 45 处未提交修改（fix11~fix16 全部成果以未提交形态存在，远端 main 已推至 f364b83）；本报告仅新增 `docs/art_upgrade/` 三个文件，未触碰既有修改。
- 单测：现有 185 项全部通过（手工工具链 `run_tests.py`，JUnit OK 185 tests，4.97s）。

## 1. 工程与依赖

- 单模块 Android 工程，`app/build.gradle.kts`：compileSdk/targetSdk 34，minSdk 26，Java/Kotlin JVM 17。
- 插件：AGP 8.3.2、Kotlin 2.2.10、Compose 编译器插件。
- 依赖仅：Compose BOM 2024.02.00（ui/foundation/material3）、core-ktx 1.12.0、activity-compose 1.9.3、JUnit 4.13.2。**无任何游戏引擎、无图片加载库、无动画库。**
- 双 flavor：formal（`com.shanhai.tribe`）/ test（`.test` 后缀并存）。
- 代码规模：主源码约 13,767 行 Kotlin。核心大文件：`core/engine/BattleEngine.kt` 1776 行、`ui/base/BaseScreen.kt` 1655 行、`core/engine/DefenseEngine.kt` 1394 行、`core/config/GameConfig.kt` 1360 行、`core/engine/EconomyEngine.kt` 834 行、`ui/GameStore.kt` 781 行、`ui/battle/BattleScreen.kt` 689 行。
- 分层：`core/`（config/model/engine/save/render，纯逻辑为主）+ `ui/`（Compose 屏幕与绘制）。逻辑与表现已基本分离，引擎类不依赖 Compose（仅 `Log`）。

## 2. Canvas 渲染入口与绘制顺序

全部画面为 Jetpack Compose `Canvas` + `DrawScope` 自绘，无 GLSurfaceView/SurfaceView/WebView。Canvas 入口共 6 处：

| 入口 | 文件 | 用途 |
|---|---|---|
| `BaseCanvas` | `ui/base/BaseScreen.kt:497` | 基地 |
| `BattleCanvas` | `ui/battle/BattleScreen.kt:247` | 进攻战斗 |
| `DefenseCanvas` | `ui/defense/DefenseScreen.kt:249` | 防守兽潮 |
| `CampaignCanvas` | `ui/campaign/CampaignScreen.kt:153` | 战役地图 |
| 九宫格/进度条 | `ui/component/UiKit.kt:191,422` | UI 组件 |

- 原生 Canvas 已有先例：`ui/base/TerrainRenderer.kt:115` 在 DrawScope 内取 `drawContext.canvas.nativeCanvas` 做 clipPath + 逐格绘制（高清棋盘格草地）。**这是 Spine 接入的关键先例：DrawScope 内可直接拿到 android.graphics.Canvas。**
- 基地绘制顺序（`BaseScreen.drawScene`，841 行）：地形后层（整张世界底图+高清草地）→ 建筑与障碍物按 `gridX+gridY` 深度排序的 drawables 列表 → 地形前层（现为 no-op）→ 移动/放置预览（最上层）。
- 进攻绘制顺序（`BattleScreen.drawBattleScene`，约 300 行）：地形后层 → 部署红区/射程圈 → 建筑（`sortedBy gx+gy`）→ 异兽单位（同序）→ 敌方甲士 → 弹道（程序化圆点）→ 地形前层 → 飘字。**注意：进攻画面建筑与单位分开排序，单位恒在建筑之上（无跨类深度交错）；防守画面（`DefenseScreen.kt:285-294`）建筑与单位合并进同一 drawables 列表排序（单位 +0.5 偏移），是三画面中深度处理最正确的。**
- 异兽绘制：`core/render/SpriteDraw.kt` 的 `DrawScope.drawBeast()`，脚底锚点、朝向翻转、呼吸缩放、正弦起伏、出场 pop、蓄力后仰、前冲位移、受击闪白（SrcIn tint 二次绘制），全部为程序化变换，无序列帧。
- 建筑绘制：`drawBuildingIso` 按占地菱形宽缩放 512×512 精灵，锚点按素材实测几何对齐（fix15/fix16）；施工中统一 `iso_construction.png`。
- 血条/射程圈/弹道/飘字：程序化绘制（drawCircle/drawPath/drawUiBarWorld）。

## 3. GameLoop 与 deltaTime

- 统一帧循环：`ui/AppRoot.kt:44-52`，`LaunchedEffect` + `withFrameNanos`，dt = 相邻帧纳秒差 / 1e9（秒，Float），调用 `GameStore.frameTick(dt)`。
- `GameStore.frameTick`（`ui/GameStore.kt:228`）：`frame += 1`（mutableState，驱动各 Canvas 在绘制块内订阅 `store.frame` 重绘）→ 征兆计时 → `battle.tick(dt * battleSpeed)`（可暂停 `battlePaused`）→ `defense.tick(dt * defenseSpeed)` → 经济 tick（250ms 节流，真实时间戳驱动）→ 自动存档（5s）。
- **动画更新与 Compose 重组的关系**：逻辑 tick 在帧循环协程内推进；重绘靠 `frame` 状态变化触发 Canvas 绘制块重执行。表现层动画时间多取自引擎内累计时间（如 `battleT = timeLimit - timeLeft`）或 `System.currentTimeMillis()`，无独立动画时钟。
- dt 无钳制（征兆计时单独 `coerceAtMost(0.1f)`）；切后台回来 dt 会跳变，战斗逻辑直接吃大 dt（经济/建造走真实时间戳不受影响）。
- 暂停/恢复：进攻有暂停与倍速；防守只有倍速。切后台无专门处理（靠 dt 跳变+真实时间戳结算）。

## 4. 摄像机与坐标变换

`core/render/Viewport.kt`（213 行）为统一视口层：

- `Viewport.create`：窗口世界高固定 1080、宽按屏幕宽高比钳制 16:9~21:9，letterbox 居中。
- `Viewport.fit/screenToWorld/worldToScreen`：设计世界↔屏幕等比适配与逆变换。
- `Camera(zoom, pan)`：绕设计世界中心缩放+平移；`clampedToBounds` 钳制可见矩形不越底图；`panDeltaForScreenDrag` 保证拖动 1:1 跟手（不除 zoom）；`unapplyCamera` 命中测试逆变换；`visibleDesignRect` 视口裁剪。
- `DrawScope.withWorld/withWorldCamera`：translate+scale 变换块，绘制代码全部在设计世界坐标内书写。
- 基地设计世界 3600×2025（`GameConfig.BASE_W/H`），缩放 0.84~15（`CAM_ZOOM_MIN/MAX`）；战斗设计世界与基地不同尺寸、同一套变换。
- **对 Spine 的意义**：DrawScope 内已套好完整世界变换，Spine 绘制只需在同一变换下把骨骼原点放到世界坐标即可，缩放/平移自动跟随。

## 5. 等距网格

- 基地 60×60（`GameConfig.GRID_N=60`），菱形格 48×24 世界单位（`TILE_W/TILE_H`，2:1）。
- 变换：`GameConfig.gridToWorld(gx,gy) = (GRID_OX + (gx-gy)*24, GRID_OY + (gx+gy)*12)`，逆变换 `worldToGridF`；战斗网格 18×18、格 64×32（`BATTLE_GRID_N/BATTLE_TILE_W/H`），同为 2:1 等距。
- 深度排序键统一为 `gx+gy`（等距深度），基地/防守用 drawables 列表合并排序，进攻分开排序（见 §2）。
- 建筑占位 footprint 表在 GameConfig，`BuildingState` 存档冗余 footprintW/H 防旧档错位。

## 6. 精灵加载、缓存、锚点、Y 排序

- 加载：`ui/ArtAssets.kt` 单例，`assets/art/<dir>/<name>.png|jpg|webp`，`BitmapFactory.decodeStream` 同步解码，`mutableMap<String, ImageBitmap?>` 内存缓存（连 null 一起缓存），**无释放机制、无尺寸采样、无异步加载**；首次绘制时在主线程解码。
- 资源目录：`assets/art/{backgrounds,beasts,buildings,buildings_iso,icons,map,terrain,tiles,ui}` + `assets/video`（九节日征兆视频）。assets 共 97 文件、30MB；PNG 83 张，其中 512×512 共 42 张（建筑 iso 21 + 异兽 12 + 其他）、384×384 共 20 张、256×256 共 12 张。
- 锚点：异兽脚底锚点（`drawBeast` 以 (x,y) 为脚底、图宽 w 固定 82 世界单位）；建筑按占地菱形宽+素材实测底座几何对齐（fix15 逐件实测，fix16 城墙单独修正）；阴影为程序化椭圆/圆，与本体分离绘制。
- Y 排序：`gx+gy` 深度键（见 §2/§5）；同深度无稳定次序键（依赖列表原序）。

## 7. 异兽与单位数据结构、状态

- 养成层：`core/model/Models.kt` — `BeastType` 10 种（九尾狐/穷奇/饕餮/玄武/应龙/朱雀/烛龙/白泽/祸斗/麒麟）、`BeastState`（等级/星级/库存/升级计时）、`BuildingType` 19 种、`BuildingState`（含运行期表现字段 hitFlash/popStartAt，不落盘）。
- 战斗层：`BattleEngine.Unit`（`BattleEngine.kt:347`）与 `DefenseEngine.Unit`（`DefenseEngine.kt:81`）为两套独立单位类（进攻/防守各一份，字段大体同构）。均含：网格浮点坐标 gx/gy、hp/maxHp、atk/interval/cooldown、speed/range/flying、护甲、状态效果 `CombatStatus`、facing、hitFlash。
- **动画状态已存在**：`BattleEngine.UnitState { Spawn, March, Engage, Windup, Hit, Recover, Dead }` + `stateTime` + `attackAnimT` + `switchState()`。表现层（`drawBattleUnit`）已按状态映射 pop/lean/lunge/bob/flash。防守侧单位状态同理（敌方+守卫）。
- 配置：`GameConfig.beastConfig(type)` 含 art 名、artFacesRight、数值曲线；异兽图 `assets/art/beasts/beast_<id>.png`，召唤单位 `unit_jiashi/unit_juling.png`。

## 8. 战斗攻击与伤害流程

- `BattleEngine.tick(dt)`（644 行）：状态/DoT → 地面区域 → 单位 → 甲士 → 建筑（塔）→ 弹道 → 清理死亡 → 胜负判定。`DefenseEngine.tick`（339 行）同构。
- 攻击：单位状态机 Windup（蓄力）→ Hit（命中帧，`attackAnimT>=0.3`）→ Recover；伤害在引擎内同步结算（`damageUnit/damageBuilding`，护甲/破甲/易伤/减疗等在 CombatMath），**不依赖动画帧**——与方案 §2.2 原则天然一致。
- 弹道：`Projectile` 实体（位置/目标/伤害/速度/溅射/ payload），`tickProjectiles` 推进、命中结算；绘制为程序化光点。
- 事件：`BattleEvent(EventKind, x, y, value, unitId, buildingId)` 队列，EventKind 含 DEPLOY/HIT_UNIT/HIT_BUILDING/UNIT_DIED/HEAL/SHIELD/BURN/WIN/LOSE；`GameStore.drainBattleEvents/drainDefenseEvents` 消费做音效/飘字。**这是特效系统的现成驱动入口。**
- 目标选择/冷却/技能：引擎内（tickUnits/tickBeastSkills/tickShootingTower 等），技能 10 种 SkillType。

## 9. 性能现状（可测部分）

- 单测 185/185 通过（JVM，4.97s）。
- 资源：assets 30MB，83 张 PNG 全量解码驻留缓存的理论上限约 42×512²×4B + 20×384²×4B + 12×256²×4B ≈ 44MB+11.8MB+3.1MB ≈ 59MB（实际按需加载，未全量触发）。
- 每帧绘制：基地全建筑+障碍物排序后逐个 drawImage（城墙上限 300 段时 drawables 列表可达数百项，每帧重建列表+排序）；战斗单位/建筑/弹道逐个绘制，无批处理、无对象池（drawables 列表、sortedBy 每帧分配）。
- **未测**：真机/模拟器帧率、帧耗时、内存峰值、单场最大对象数——本机无 KVM、bian 模拟器入站当前不可达，S0 无法实测，标注待 S1/S7 在模拟器与真机补测。已知上限推算：防守兽潮预算制、守卫≤统御上限，单场同屏单位量级为数十。
- 已知性能风险点：ArtAssets 主线程同步解码（首帧卡顿）、每帧列表分配与排序、512 精灵放大到 zoom 15 时的采样开销、drawBeast 闪白二次绘制。

## 10. 架构总结（S0 结论）

1. 逻辑/表现分离已成立：引擎纯逻辑+事件队列，表现层只读状态绘制；伤害不绑动画帧。Spine 接入不需要动战斗逻辑。
2. 渲染为单 Canvas + DrawScope + 世界变换块，深度排序有现成 drawables 模式（防守画面为范本）；DrawScope 内取 nativeCanvas 已有先例。
3. 帧循环统一（withFrameNanos→frameTick(dt)），dt 秒制，与 Spine `AnimationState.update(dt)` / `AndroidSkeletonDrawable.update(dt)` 语义直接对齐。
4. 单位动画状态机已存在（7 状态），S2 的状态映射有现成挂点。
5. 主要短板：资源加载同步无释放、每帧分配、进攻画面深度未跨类交错、无帧率实测数据。

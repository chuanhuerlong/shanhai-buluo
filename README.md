# 山海部落（ShanHai Tribe）

横版策略游戏：山海经题材的「经营 + 塔防」玩法，类似部落冲突的基地经营与横版关卡推进。
纯 Kotlin + Jetpack Compose 实现，游戏对象为**贴图素材 + Canvas 变换动画**（非骨骼 Rig），**不使用任何游戏引擎**。

## 功能总览

| 模块 | 内容 |
|---|---|
| 基地经营 | 横版地图 12 槽位摆放建筑；资源（灵石矿/神木林/灵泉）、兵营（异兽巢）、祭坛、防御塔（青鸾塔/雷鼓台/玄龟炮）均可建造升级；离线产出（时间戳结算，仓库容量封顶） |
| 战斗 | 横版关卡推进：左侧部署区消耗灵露部署异兽，自动向右推进攻击敌方建筑，敌方防御塔反击；摧毁敌方大殿获胜；三星评定（剩余时间≥40%、战损≤20%），战利品×星级 |
| 养成 | 8 种山海经异兽（九尾狐/穷奇/饕餮/玄武/应龙/朱雀/烛龙/白泽），各带专属技能；升级（1–10 级）+ 进化升星（最高 5 星，需祭坛等级）；训练产出库存供战斗部署 |
| 阵型 | 5 格阵型（先锋×2/中坚×2/后阵×1），拖拽指派 + 磁吸 + 交换，为出战异兽提供生命/攻击/射程/攻速加成 |
| 关卡 | 4 章 24 关（青丘之丘/雷泽之地/昆仑之墟/不周之巅），逐关解锁，星级累计 |
| 防守 | 农历时间线（一年 45 天）节日兽潮进攻自家基地布局：主动部署守卫异兽（与进攻共用异兽池、统御值上限随大殿等级）、建筑永久摧毁、大殿倒下游戏重来（保留 20% 家底） |
| 系统 | 每日任务（每日 4 项轮换）+ 成就 16 个（自动发放奖励）；本地 JSON 存档带版本迁移；音效占位接口 |

## 美术方案

- **素材**：`app/src/main/assets/art/` 共 **42 个文件**，全部为单张贴图（无序列帧）：backgrounds 4（1280×420 JPG）/ beasts 8（512×512 PNG，与 8 种异兽一一对应）/ buildings 9 / icons 12 / ui 9。素材清单与接入说明见 `assets/README-美术包.md`。
- **加载**：`core/render/ArtAssets.kt` 内存缓存——按 key 首次 `BitmapFactory.decodeStream` 后复用 `ImageBitmap`，每帧 `drawImage` 不重建 Bitmap。
- **动画 = 单张贴图 + 变换**（rotate / scale / translate / alpha），驱动字段由 BattleEngine 表现层状态机维护（不参与数值计算）：
  - 异兽（`BattleScreen.drawBeastSprite`）：出场缩放 pop、行进起伏 bob ±2、待机呼吸 ±3%、攻击蓄力后仰 8°→前冲 lunge 20、朝向水平翻转（`facing`）、受击闪白剪影（`hitFlash`×0.7 白剪影）。
  - 建筑：受击抖动 ±3 世界像素（`hitFlash` 置 1 后 4/s 衰减，相位用 id 推导、不用 Random）、施工生长（按 `buildStartAt/buildDurationMs` 进度 scale 0.6→1）、待机光效（sin 亮度/alpha 微脉冲 ≤±5%）、完工 pop（scale 1→1.1→1，400ms）。
- **非 Rig**：早期 Rig 骨骼框架（`BeastRigs.kt` / `Rig.kt`）已废弃并删除（全仓库零引用），现全部为 `drawBeastSprite` 内联变换；异兽脚底锚点绘制，朝左时水平翻转贴图，不设第二套图。

## 技术架构

```
app/src/main/assets/art/        贴图素材（42 文件，见上）
app/src/main/java/com/shanhai/tribe/
├── core/
│   ├── model/Models.kt        实体模型（PlayerState/建筑/异兽/资源）
│   ├── config/GameConfig.kt   数值表集中配置（建筑/异兽/阵型/关卡/任务/成就/全局常量）
│   ├── engine/EconomyEngine.kt 经济引擎：产出·离线收益·建造升级·训练·进化·任务成就（时间戳驱动，纯逻辑）
│   ├── engine/BattleEngine.kt  战斗引擎：横版战斗模拟（单位AI·塔攻击·弹道·技能·胜负），固定时间步纯逻辑
│   ├── render/Viewport.kt      世界↔屏幕等比变换（fit/letterbox/逆变换）
│   ├── render/ArtAssets.kt     贴图加载与缓存
│   ├── save/SaveManager.kt     JSON 存档（org.json，version 字段迁移，损坏自动备份重建）
│   └── audio/SoundManager.kt   音效占位接口（Audio.manager 单点接入）
└── ui/
    ├── GameStore.kt            全局状态层（状态+导航+帧循环驱动+音效分发）
    ├── AppRoot.kt              帧循环（withFrameNanos）+ 屏幕切换 + 全局提示
    ├── base/                   基地画面（Canvas 自绘 + 建造/升级/加速交互）
    ├── battle/                 战斗画面（Canvas 自绘 + 部署托盘 + 结算）
    ├── beast/                  异兽养成 + 阵型拖拽部署
    ├── campaign/               24 关战役地图
    ├── task/                   每日任务 / 成就
    └── component/NavBar.kt     共享底部导航
```

- **游戏循环**：UI 层 `LaunchedEffect + withFrameNanos` 驱动；引擎为纯逻辑（时间戳/固定步长），与 UI 解耦、可独立测试（JVM 无头重放，见下）。
- **数值表集中**：所有数值只在 `GameConfig.kt` 中维护，公式化生成逐级数值（如升级消耗 ×1.6/级、异兽 +12%/级）。
- **存档**：`filesDir/save.json`，自动保存（每 5 秒 + 退后台 `onStop` 立即落盘）；离线时长按时间戳结算产出（24 小时封顶、容量封顶），坚持升级不丢档。

## 关键数值设计

- **资源**：灵玉（建造货币）/ 灵木（建造）/ 灵露（训练异兽 + 战斗部署）。
- **建筑**：大殿决定仓库容量（Lv1 2000 → Lv10 75000）；资源建筑产量 200/160/120 每小时×等级；防御塔总等级提供异兽生命 +0.5%/级。
- **异兽**：生命/攻击每级 +12%，每星 +20% 全属性；技能：九尾狐吸血 30% · 穷奇半血狂暴 · 饕餮击杀回血 · 玄武周期性护盾 · 应龙群体治疗 · 朱雀灼烧 · 烛龙直线贯穿 · 白泽攻击光环。
- **关卡**：敌方塔组合与等级逐关增强，敌方血量系数 1 + 0.35×关号；奖励基数（玉/木/露）随关号增长，胜利按星级 ×1/×2/×3。
- **战斗**：时长 180 秒；灵露池上限 200、回复 10/秒，初始 120；部署消耗 = 异兽训练费用，且消耗库存（训练补充）。
- **加速花费**：剩余时间**每满 1 分钟收 1 灵玉，至少 1 灵玉**——常量 `GameConfig.ACCEL_JADE_PER_MINUTE = 1`（GameConfig.kt:22），计费公式 `EconomyEngine.accelerateCost`（EconomyEngine.kt:235）：`((剩余毫秒 / 60000).toInt().coerceAtLeast(1)) × ACCEL_JADE_PER_MINUTE`。
- **阵型**：5 格（先锋×2/中坚×2/后阵×1）。规则：**同兵种全局最多占 1 格（不允许重复）**——若该兵种已在其他槽位，先清空原槽位；目标槽位已占用则交换（拖拽源是槽位 → 互换，来源是列表 → 原占用者退回未指派）；**后阵仅限远程兵种（朱雀/烛龙/白泽）**。加成：先锋生命 +25%，中坚攻击 +15%，后阵射程 +20、攻速 +10%。战斗中按阵型顺序优先部署，出生位置按职责上下分道（纯表现层，不影响战斗数值）。
- **产量单位**：资源建筑产量为 **X/小时**（如灵玉矿 200/时·级），`EconomyEngine.tick` 按实际经过小时数换算并累积小数余数，资源不会秒满。

## 阵型页拖拽坐标方案

`FormationScreen` 为**纯 dp 布局页面（无世界/视口层），拖拽层统一使用窗口屏幕像素坐标**：槽位卡与列表项经 `boundsInWindow` 上报窗口矩形，指针偏移换算为窗口坐标后做包含/最近距离判定，幽灵贴图按窗口坐标回贴根 Box。**不引入 `Viewport.worldToScreen/screenToWorld`**——页面无等比世界映射需求，屏幕坐标即唯一坐标系，避免双层换算产生累积偏移（FormationScreen.kt:61-69）。世界 Canvas（基地/战斗）的触控才经 `Viewport.screenToWorld` 逆变换。

## 防守模式：农历兽潮（2026-12-26 落地）

单机可玩度补强：借鉴《饥荒》时间线，兽潮按中国传统节日进攻玩家自己的基地布局，让建筑占位、塔射程与布局真正有用。

- **农历时间线**：一年压缩为 45 天，第 1 天正月初一。基地页日历条显示日期与下一节日倒计时，「推进一天」结算一日经营产出并推进日期（出征/战役结算不推进日期）；节日提前 1 天预兆并锁定兽潮战力预算，节日当天必须迎战后才能继续推进。
- **节日排期与压力系数**（兽潮战力预算 = 有效基准战力 × 压力系数 × 年份系数；有效基准以玩家实际防守战力为主、按大殿等级基准钳制在 75%..130%）：元宵（第5天）0.35 / 清明（10）0.50 / 端午（15）0.60 / 七夕（19）0.55 / 中元·鬼门开（23）1.10 全年最大、全类型混编 + 鬼王 Boss / 中秋（28）0.75 / 重阳（33）0.80 / 冬至（39）0.90 寒潮塔攻速降低 / 除夕（45）1.00 年兽单体 Boss。年份系数第二年 1.25、第三年 1.5 递增。守住奖励按预算折算。
- **主动部署守卫**：防守异兽与进攻训练共用同一池子，训练了哪些才能派哪些，没训练就无异兽可派；同时在场受统御值上限约束（随大殿等级提升）；守卫战死永久消失，存活结算返还池中。守卫岗位镜像：玄武嘲讽堵口、穷奇猎杀拆塔型、烛龙点杀 Boss/高威胁、九尾狐拦截抢资源型、饕餮清杂兵吞噬回血、应龙/朱雀空中拦截、白泽治疗友军。敌方单位有攻击偏好（直扑大殿/抢资源/拆塔/最近），防御塔沿用空地攻击模式（青鸾塔只打空中、玄龟炮只打地面、雷鼓台无差别溅射）。法术系统未做。
- **失败惩罚**：防守中被摧毁的建筑永久摧毁，只能花资源重建（等级清零）；防守失败定义为大殿被摧毁，失败直接游戏重来。
- **重开保留 20%**：资源每种保留 20%；建筑随机保留 20% 座数（四舍五入、至少 1 座、不含大殿、等级保留，在建造菜单以待放置形式免费放置）；兵种等级按 20% 折算（四舍五入、最低 1 级、解锁保留）；大殿重开 1 级，日历回到第 1 年正月初一。
- **代码**：`core/config/DefenseConfig.kt`（日历/压力系数/战力评估/兽潮生成/折算）、`core/engine/DefenseEngine.kt`（防守模拟）、`core/engine/DefenseFlow.kt`（推进日期/锁定预算/结算/重开）、`ui/defense/DefenseScreen.kt`（防守界面）；存档版本 3，旧存档新字段取默认值。核心逻辑单测见 `DefenseTest`。

## 构建与运行

环境要求：JDK 17+、Android SDK（compileSdk 34）。

```bash
# Windows：构建 Debug APK
gradlew.bat :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk

# 单元测试（JVM 无头，含战斗指纹回归）
gradlew.bat testDebugUnitTest
```

- 版本组合：Gradle 8.7 + AGP 8.3.2 + Kotlin 2.2.10 + Compose BOM 2024.02.00
- minSdk 26 / targetSdk 34，强制横屏（`screenOrientation="landscape"`）

### 三档宽高比截图

Viewport 等比 letterbox 适配 16:9 ~ 21:9（世界 1200×450 / 2000×900 等比缩放居中，HUD 层 safeDrawing + 5% 边距）。真机（OPPO 2780×1264，density 560）三档分辨率实测基地界面（证据见 `docs/Stage5-验收证据/`）：

| 宽高比 | 分辨率 | 截图 |
|---|---|---|
| 16:9 | 2560×1440 | `docs/Stage5-验收证据/base_16x9_2560x1440.png` |
| 20:9 | 2400×1080 | `docs/Stage5-验收证据/base_20x9_2400x1080.png` |
| 21:9 | 2520×1080 | `docs/Stage5-验收证据/base_21x9_2520x1080.png` |
| 原生 ~22:10 | 2780×1264 | `docs/Stage5-验收证据/base_native_2780x1264.png` |

## 音效接入（占位接口）

所有音效经 `core/audio/SoundManager.kt` 的 `Audio.manager` 单点调用，当前实现为 `NoOpSoundManager` 空实现；接入真实音频（SoundPool/MediaPlayer）时实现 `SoundManager` 并替换 `Audio.manager`，**无需改动任何调用方代码**。六处关键游戏时刻均已接线：

| 游戏时刻 | 触发点 | SoundId |
|---|---|---|
| Spawn（部署） | `GameStore.drainBattleEvents` DEPLOY 事件 | `DEPLOY` |
| AttackHit（攻击命中） | HIT_UNIT / HIT_BUILDING 事件 | `HIT_UNIT` / `HIT_BUILDING` |
| SkillCast（技能施放） | HEAL / SHIELD 事件 | `HEAL` |
| Victory（胜利） | WIN 事件 | `WIN` |
| Defeat（失败） | LOSE 事件 | `LOSE` |
| BuildDone（建造/升级完成） | `GameStore.frameTick` 比对 `EconomyEngine.tick` 前后建筑等级，自然完工触发；加速路径在 click 处理器内已播放，diff 不重复 | `BUILD`（新建）/ `UPGRADE`（升级） |

其余 UI 动作：CLICK（导航）、BUILD/UPGRADE（开始建造/升级）、TRAIN（训练）、COLLECT（领取）、EVOLVE（进化）。灼烧 BURN / 贯穿 PIERCE 属伤害结算分支，不单独发技能音；战斗引擎通过 `BattleEvent` 事件流驱动音效与飘字。

## 动画验证方法

- **hash 对比法**：对同一动画场景截取前后帧，对目标区域做像素级 hash（如区域 MD5）对比——hash 不同即证明动画已改变画面；工程内确定性指纹（`FingerprintTest`/`ReplayFingerprintTest`，固定 dt=1/60 逐步 dump 事件流与单位状态做 MD5 + 逐字比对）即该思想的数值层版本，保证动画补丁不改动战斗数值。
- **非整数倍周期采样建议**：截图/采样间隔应**避免取动画周期的整数倍**（如周期 2s 的呼吸动画不能每 1s/2s 采样，否则每次拍到同一相位，误判为静态）；现有证据：待机呼吸用 t0 / t0+500ms 两张（`docs/Stage4-验收证据/06-07`，500ms 非 1.2s 周期的整数倍）；受击抖动用命中后 4ms/6ms/106ms 三帧命中窗（`docs/建筑动画-验收证据/战斗受击/`，红点标记 + logcat MARK 交叉对齐）。
- 周期动画验证惯例：只读取证代码（如 hitFlash>0.6 红点标记 + 窗口自拍）→ 取证后全部移除并校验 dex 无残留字符串。

## 存档兼容

`SaveManager.SAVE_VERSION` 当前为 1；未来升级在 `migrate()` 中按版本逐级迁移。缺失字段全部回退默认值；损坏存档自动备份为 `save.json.bak` 后重建，避免崩溃与整档丢失。美术/动画相关字段（hitFlash 等）均为运行期字段，不落盘。

## 交付自检表（对照原始需求）

| 需求 | 状态 |
|---|---|
| 基地经营（建造/升级/加速/12 槽位） | ✓ BaseScreen + EconomyEngine |
| 战斗（横版塔防/部署/三星结算） | ✓ BattleScreen + BattleEngine（确定性指纹回归） |
| 养成（8 异兽升级/进化/训练） | ✓ BeastScreen + EconomyEngine |
| 24 关（4 章逐关解锁） | ✓ GameConfig.LEVELS（1..24 公式生成） |
| 每日任务（每日 4 项轮换） | ✓ GameConfig.DAILY_TASKS（10 定义轮换 4）+ EconomyEngine.refreshDaily |
| 成就（16 个自动发放） | ✓ GameConfig.ACHIEVEMENTS + EconomyEngine.checkAchievements |
| 离线产出（时间戳结算/24h 封顶） | ✓ EconomyEngine.tick（OFFLINE_CAP_MS） |
| 数值集中配置 | ✓ 全部数值在 GameConfig.kt（含加速常量 ACCEL_JADE_PER_MINUTE） |
| 音效占位（六处关键时刻） | ✓ SoundManager 接口 + NoOp + Audio.manager 单点，六处均已接线 |
| README | ✓ 本文档 |

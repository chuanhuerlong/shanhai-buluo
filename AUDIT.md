# 《山海部落》现状审计报告

日期：2026-12-18 · 范围：全工程 18 个 .kt 文件（只读审计，未改任何代码）

---

## Q1. BattleScreen / BaseScreen 目前是怎么绘制的？

结论：**游戏对象 100% 通过 Compose `Canvas` + `DrawScope` 几何图元在"世界坐标"（Float 虚拟像素）中自绘**；UI 界面元素（HUD、按钮、卡片）用 dp 布局；全工程**没有任何 `Icon()` 组件**（grep `Icon(|painterResource|Image(|vectorResource` 零匹配）。

### 1.1 BattleScreen.kt（351 行）——战斗画面

| 位置（文件:行） | 内容 | 类型 |
|---|---|---|
| BattleScreen.kt:122 | `Text("⏱ …")` 计时器，**全工程唯一 emoji** | Compose Text（HUD，非游戏对象） |
| BattleScreen.kt:125 | `Modifier.width(88.dp)` 计时器宽度 | dp（HUD） |
| BattleScreen.kt:156-171 | `Canvas` + `pointerInput(battle){ detectTapGestures }`，点按换算为世界坐标 vx | 画布与输入 |
| BattleScreen.kt:189-192 | 天空 `drawRect(Brush.verticalGradient(...), size=Size(BATTLE_W, …))` | 世界坐标 Float |
| BattleScreen.kt:193-199 | 远山 `Path` + `drawPath` | 世界坐标 |
| BattleScreen.kt:201-202 | 地面两层 `drawRect(Offset(0f, BATTLE_GROUND), Size(...))` | 世界坐标 |
| BattleScreen.kt:204 | 部署区 `drawRect(C.DEPLOY_ZONE)` | 世界坐标 |
| BattleScreen.kt:211 | 建筑阴影 `drawRect(Offset(b.x-w/2-6f, b.y-6f), Size(w+12f, 14f))` | 世界坐标 |
| BattleScreen.kt:212 | 建筑主体 `drawRect(color, Offset(…, top), Size(w, 70f))` | 世界坐标 |
| BattleScreen.kt:213-216 | 屋顶三角 `Path`（moveTo/lineTo/close） | 世界坐标 |
| BattleScreen.kt:218 | 灼烧特效 `drawCircle(radius=22f, center=Offset(b.x, top+20f))` | 世界坐标 |
| BattleScreen.kt:221-222 | 建筑血条 2×`drawRect` | 世界坐标 |
| BattleScreen.kt:224 | 大殿名 `text(tm, "大殿", b.x, …)`（TextMeasurer + drawText） | 世界坐标文字 |
| BattleScreen.kt:230 | 异兽阴影 `drawCircle(radius=17f)` | 世界坐标 |
| BattleScreen.kt:231 | 异兽本体 `drawCircle(beastColor, radius=16f)` | 世界坐标 |
| BattleScreen.kt:232 | 异兽描边 `drawCircle(style=Stroke(2.4f))` | 世界坐标 |
| BattleScreen.kt:233 | 护盾环 `drawCircle(C.DEW, style=Stroke(2.5f))` | 世界坐标 |
| BattleScreen.kt:234 | 异兽单字 `text(tm, beastChar(u.type), …)` | 世界坐标文字 |
| BattleScreen.kt:236-237 | 异兽血条 2×`drawRect` | 世界坐标 |
| BattleScreen.kt:240-243 | 弹道 2×`drawCircle`（弹核+光晕） | 世界坐标 |
| BattleScreen.kt:245-256 | 飘字伤害 `text(...)` | 世界坐标文字 |
| BattleScreen.kt:258-263 | 部署引导提示 `text(...)` | 世界坐标文字 |
| BattleScreen.kt:276-314 | DeployTray 部署托盘：`padding(6.dp)`、`width(78.dp)`、`size(28.dp)`、`RoundedCornerShape` | **dp（UI）** |
| BattleScreen.kt:300-305 | 兵种卡 `Box(28.dp)` 纯色圆 + `Text(beastChar(type))` | dp + 单字文字 |
| BattleScreen.kt:332 | 结算星星 `"★".repeat(r.stars) + "☆".repeat(…)` | Unicode 字形（Text） |

### 1.2 BaseScreen.kt（432 行）——基地画面

| 位置（文件:行） | 内容 | 类型 |
|---|---|---|
| BaseScreen.kt:134 | 资源条 `Box` 10.dp 色块 | dp（HUD） |
| BaseScreen.kt:148-169 | `pointerInput(Unit){ detectTapGestures }`：逆变换 L149-151、建筑命中测试 L153-156（世界容差约 40×95）、建造槽点选 L163-168 | 输入（世界坐标命中） |
| BaseScreen.kt:191-194 | 天空 `drawRect` 渐变 | 世界坐标 |
| BaseScreen.kt:195 | 太阳 `drawCircle` | 世界坐标 |
| BaseScreen.kt:197-204 | 远山 `Path` + `drawPath` | 世界坐标 |
| BaseScreen.kt:206-207 | 地面 `drawRect`×2 | 世界坐标 |
| BaseScreen.kt:210-217 | 空槽位虚线圆（`PathEffect.dashPathEffect`） | 世界坐标 |
| BaseScreen.kt:222-302 | `drawBuilding` 按类型分支：大殿 L231-240（roundRect+屋顶 Path+旗杆+门）、灵玉矿 L241-247（菱形 Path）、灵木屋 L248-252（树干+两圆）、灵露泉 L253-257（椭圆+弧+气泡）、异兽巢 L258-261（弧形巢+蛋椭圆）、祭坛 L262-267（阶梯 roundRect）、防御塔 L268-287（矩形+城垛，雷鼓闪电 Path L276-280，玄龟炮圆 L）、施工中覆盖 L291-297 | 世界坐标 |
| BaseScreen.kt:300-301 | 建筑名/等级 `text(...)` | 世界坐标文字 |
| BaseScreen.kt:311-338 | 底栏 `NavBar` + 建造按钮 + `BuildModeBar`（dp） | dp（UI） |
| BaseScreen.kt:340-367 | 建造面板 BuildPanel：86.dp 卡片、30.dp 色块 Box L360、`"✓"` 字形 L361 | dp + 字形 |
| BaseScreen.kt:377-431 | 建筑信息面板：`"关闭 ✕"` L388 | dp + 字形 |

### 1.3 其他界面的字形使用（均非 emoji，是 Unicode 文本字形）

- CampaignScreen.kt:97 —— `"★".repeat(stars) + "☆".repeat(3-stars)` 关卡星级
- BeastScreen.kt:107 —— `"★${bs.stars}"` 星级文本
- TaskScreen.kt:135 —— `"✓"` / `"○"` 完成状态
- BaseScreen.kt:361 —— `"${cfg.name}✓"` 已拥有标记

---

## Q2. BattleEngine 每 tick 输出什么？单位是否有位置/朝向/状态机？

**结论：每 tick 输出 = 原地变更的可变实体列表 + 追加到事件队列 `events` 的 `BattleEvent` 列表。没有状态快照（snapshot），没有朝向，没有显式状态机。**

- 实体是 `mutableListOf` 原地修改（BattleEngine.kt:87-90）；渲染层每帧直接读同一批对象。
- 事件队列由 `GameStore.drainBattleEvents`（GameStore.kt:65-82）每帧清空：转存到 `battleFx` 供 UI 飘字（BattleScreen.kt:77-92）并按种类映射音效。
- `tick(dt)` 流程（BattleEngine.kt:162-173）：倒计时 → 灵露回复 → 灼烧结算 → 单位行动 → 建筑（塔）攻击 → 弹道推进 → 清理死亡实体 → 胜负判定。
- **单位有 x/y 位置，无朝向字段**（动画/移动只在 x 轴）；**无状态机枚举**——行为靠 `dead` 标志、`targetId`、`cooldown`/`skillCd` 隐式推导。
- **敌方没有 Unit 类**：敌人只有 `Building`（塔+大殿）；塔攻击 = 发射追踪 `Projectile`。

### 数据结构原文（BattleEngine.kt:19-84）

```kotlin
class Unit(
    val id: Int,
    val type: BeastType,
    var x: Float,
    var y: Float,
    var hp: Float,
    val maxHp: Float,
    var shield: Float = 0f,
    val atk: Float,
    val interval: Float,
    var cooldown: Float = 0f,
    val speed: Float,
    val range: Float,
    val flying: Boolean,
    var skillCd: Float,
    val burnDps: Float = 0f
) {
    var burnLeft = 0f
    var dead = false
    var targetId: Int = -1
}

class Building(          // 敌方建筑（也是"敌方单位"）
    val id: Int,
    val type: BuildingType,
    val x: Float,
    val y: Float,
    var hp: Float,
    val maxHp: Float,
    val damage: Float,
    val interval: Float,
    var cooldown: Float,
    val range: Float,
    val splash: Float
) {
    var burnLeft = 0f
    var burnDps = 0f
    var dead = false
}

class Projectile(
    val id: Int,
    var x: Float,
    val y: Float,
    val targetId: Int,
    val damage: Float,
    val speed: Float,
    val splash: Float,
    val fromUnit: Boolean
) {
    var dead = false
}

enum class EventKind { DEPLOY, HIT_BUILDING, HIT_UNIT, BUILDING_DESTROYED,
    UNIT_DIED, HEAL, SHIELD, BURN, WIN, LOSE }

data class BattleEvent(val kind: EventKind, val x: Float, val y: Float, val value: Float = 0f)

data class BattleResult(
    val won: Boolean, val stars: Int, val destroyed: Int,
    val reward: Resources, val deployed: Int, val lost: Int, val timeLeft: Float
)
```

---

## Q3. 是否存在 withFrameNanos 循环？谁调用 BattleEngine.step？

**存在。且 BattleEngine 没有 `step()` 方法——只有 `tick(dt: Float)`。**

调用链：

```
AppRoot.kt:29-37  LaunchedEffect(Unit) { while(true) { withFrameNanos { t ->
                        store.frameTick((t - last) / 1_000_000_000f) } } }
        ↓
GameStore.kt:51-63  frameTick(dtSec):
                        frame += 1                        // 驱动所有界面逐帧重组
                        battle?.tick(dtSec)               // 战斗模拟（BattleEngine.kt:162）
                        drainBattleEvents(b)              // 事件→UI 飘字+音效
                        每 250ms: EconomyEngine.tick      // 经济结算/离线收益/任务成就
                        每 5s:   SaveManager.save         // 自动存档
```

- `MainActivity.onStop → store.saveNow()` 另有兜底存档。
- 战斗引擎是纯逻辑固定时间步，由 UI 帧循环驱动；没有独立线程。

---

## Q4. 异兽、建筑在渲染时用的是什么图形？

**结论：全部为 DrawScope 几何图元 + 单字中文文本。无图标、无贴图、无 emoji。**

- **异兽（战斗）**：实心圆（`beastColor` 填充，BattleScreen.kt:231）+ 深色描边圆（:232）+ 椭圆阴影（:230）+ **单个汉字文本**（`beastChar`，Colors.kt:47-56：狐/穷/饕/玄/龙/雀/烛/泽）+ 矩形血条 + 可选灵露色护盾环（:233）。
- **敌方建筑（战斗）**：矩形主体 + 三角形屋顶 Path + 阴影矩形 + 血条 + 灼烧圆（BattleScreen.kt:211-224）。
- **基地建筑**：按类型分支几何拼装（BaseScreen.kt:222-302）——大殿=圆角矩形+屋顶三角+旗杆+门；灵玉矿=菱形 Path；灵木屋=树干+树冠圆；灵露泉=椭圆+弧线+气泡；异兽巢=弧形巢+蛋椭圆；祭坛=阶梯圆角矩形；防御塔=矩形+城垛+闪电 Path/炮管圆。
- **弹道**：双圆（弹核+光晕，BattleScreen.kt:240-243）。
- 颜色集中映射：`beastColor` Colors.kt:36-45、`buildingColor` Colors.kt:58-68、`beastChar` Colors.kt:47-56。

---

## Q5. 有没有 Viewport / 缩放 / safeDrawing / enableEdgeToEdge 代码？

**结论：没有任何 Viewport 类、相机、safeDrawing、enableEdgeToEdge、Insets/systemBars 处理（grep 零匹配）。**

唯一存在的缩放是**两个屏幕各自私有的等比变换函数**（纯函数，无抽象）：

- BattleScreen.kt:174-179 `transform(w, h)`：`scale = min(w/2000, h/900)`，居中 letterbox 偏移；绘制时 `translate(ox,oy){ scale(scale){ … } }`（:166-167），点击时用逆变换还原世界坐标（:159-160）。
- BaseScreen.kt:181-186 同构函数（虚拟 1200×450），应用于 :172-177。

两个 `transform()` + 两个 `DrawScope.text()`（BattleScreen.kt:266-269 / BaseScreen.kt:304-307）是**完全重复的代码**。

---

## Q6. 阵型界面如何交互？可拖拽吗？槽位坐标是 dp 还是世界坐标？

**结论：纯点击指派，不可拖拽，槽位没有任何坐标（既非 dp 定位也非世界坐标）。**

- 交互方式：点击上方 5 个槽位行（`Surface.clickable` → `selectedSlot = i`，FormationScreen.kt:60-64）→ 点击底部异兽芯片指派（`store.setFormation(i, type)`，:111）；"清空"芯片置 null（:99）。
- **全工程 grep `detectDragGestures|draggable` 零匹配**——没有任何拖拽手势。
- 槽位在 UI 上是 Compose `Column` 里自上而下的行布局（dp 排版，FormationScreen.kt:53-87），**与战斗世界坐标完全解耦**。
- 状态存储：`PlayerState.formation: MutableList<BeastType?>`（5 个索引）；战斗时由 `BattleEngine.formationBonus()`（BattleEngine.kt:117-123）把"兵种→槽位"映射换算为属性加成（同兵种取第一个出现的槽位），加成不随站位变化。

---

## 改造建议（按优先级）

### P0（结构性，建议最先做）
1. **抽取共享渲染基础设施**：`transform()` 与 `DrawScope.text()` 在 BaseScreen/BattleScreen 完全重复（4 处拷贝），应合并为一个 `Viewport`（世界→屏幕变换、逆变换、letterbox、文字绘制）工具类；后续任何相机/缩放改造都依赖它。
2. **给 Unit 补朝向与状态机**：`Unit` 只有 x/y，行为靠 `dead/targetId/cooldown` 隐式推导（BattleEngine.kt:19-39）。若要做转身/攻击动画，需加 `facing: Int`、`enum UnitState { IDLE, MOVE, ATTACK, SKILL, DEAD }`；当前全部移动仅在 x 轴，动画扩展会受限于此。

### P1（质量提升）
3. **Viewport 抽象与相机**：Q5 所示两套 transform 合并后，可引入相机平移/缩放，为更大的基地地图与战斗镜头抖动打基础。
4. **字形/emoji HUD 向量化**：⏱（BattleScreen.kt:122）、★☆✓✕○ 等依赖系统字体渲染，跨设备表现不一致；建议用 DrawScope 几何绘制或 painterResource 图标替代。
5. **异兽渲染向量化**：单字圆点（Q4）信息量低；可预定义每兵种的分段 Path/图元组合，替代 `beastChar` 单字。

### P2（锦上添花）
6. **阵型拖拽化**：当前纯点击且槽位无坐标（Q6）；可做战斗预演网格 + 世界坐标槽位的拖拽部署。
7. **文字布局缓存**：`DrawScope.text` 每帧对同一字符串重新 `TextMeasurer.measure`（BattleScreen.kt:266-269）；静态文本（建筑名、提示）可缓存 `TextLayoutResult`。
8. **状态可观察性改造**：`PlayerState` 字段变更依赖 `store.frame` 计数器强制重组（GameStore.kt:35、各屏幕根部读 `store.frame`）；可改为可变状态持有器（mutableStateOf 字段级）彻底消除该 hack。
9. **敌方 AI 深化**：当前塔只打最近单位、弹道必中（BattleEngine.kt:281-296）；可加仇恨优先级、闪避/格挡机制。

---

*审计结论：渲染与逻辑分层清晰（纯逻辑引擎 + Canvas 自绘 + 事件队列），但存在 4 处重复代码、单位模型无朝向/状态机、无统一 Viewport 抽象——三者是后续动画与相机扩展的主要障碍。*

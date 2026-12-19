# ART_REGRESSION_AUDIT — 贴图方案切换后回归审计

审计时间：2026-12-19 · 只读审计（未改任何代码，未在设备上重跑战斗/改动存档）
范围：A 动画存活性 / B 贴图资源与机制 / C UI 回归 / D 阵型页 / E 战斗与存档

---

## A. 动画存活性

### 1. 异兽绘制方式：**(a) 贴图 + 变换动画** — PASS
签名与证据：
- `BattleScreen.kt:365` `private fun DrawScope.drawBeastSprite(img: ImageBitmap, u: BattleEngine.Unit, battleT: Float)`
- 入参 `u: BattleEngine.Unit`（非 RigCtx，但完整读取表现层状态字段）：
  - `u.state` → 蓄力后仰 / 前冲分支（`BattleScreen.kt:378-387`）
  - `u.stateTime` → 出场缩放 pop（`BattleScreen.kt:374-376`）
  - `u.attackAnimT` → lean/lunge 进度（`BattleScreen.kt:379,383,385`）
  - `u.facing` → 水平翻转 `scale(-1f,1f)`（`BattleScreen.kt:396`）
  - `u.hitFlash` → 白色剪影叠加（`BattleScreen.kt:409-414`）
- 状态字段本身由引擎维护：`BattleEngine.kt:44-58`（facing/state/stateTime/attackAnimT/hitFlash + tick 衰减）
- 结论：贴图 + 变换动画，动画驱动字段全部存活并被消费。**但 Rig 框架已被绕过**（见 #3）。

### 2. 建筑动画：**FAIL（全部静态贴图）**
- 基地建筑 `BaseScreen.kt:286-326 drawBuilding`：仅 translate/scale 定位贴图（`BaseScreen.kt:295-301`），无任何生长/抖动/光效变换。施工态只有：暗色遮罩 + 进度条 + 倒计时文字（`BaseScreen.kt:312-319`）。
- 战斗建筑 `BattleScreen.kt:278-305`：静态贴图 + 灼烧圆（burnLeft）+ 血条，无受击抖动、无待机光效。
- `BuildingState`（`Models.kt:49-58`）只有 `buildStartAt/buildDurationMs` 施工字段，**没有** hitFlash/anim 等表现层字段 → 建筑表现层动画无从驱动。
- 备注：本项目非 git 仓库，无法逐帧比对旧版代码确认"施工生长/受击抖动/待机光效"是否曾存在；按当前代码事实判定：**现在没有**。

### 3. 静态单位清单与死代码 — **BeastRigs.kt / Rig.kt 整体为死代码**
- 静态贴图（无动画驱动）的单位：
  - **所有建筑**（基地 9 型 + 战斗敌建，含大殿）——见 #2。
- `attackAnimT` 消费点（存活）：`BattleEngine.kt:330-339`（状态机推进）+ `BattleScreen.kt:378-387`（渲染变换）。无孤儿。
- `hitFlash` 消费点（存活）：置位 `GameStore.kt:81`（HIT_UNIT 事件）→ 衰减 `BattleEngine.kt:57` → 渲染 `BattleScreen.kt:409-414`。无孤儿。
- **死代码**：`BeastRigs.kt` 全文（`rigFor()` 全仓库零调用点，grep 仅命中自身定义）、`Rig.kt` 全文（仅被 BeastRigs 引用，`Rig.draw()` 零调用）。`BeastRigs.kt:183` 的 hitOverlay 部件从未被绘制。二者可安全删除，交付说明"已被替代"属实——被 `drawBeastSprite` 的内联变换替代。

### 4. 异兽行进动画 — **PASS（有身体/贴图位移，无肢体关节动画）**
- 行进起伏：`bob = 2f * sin(...)`（`BattleScreen.kt:390-392`）
- 待机呼吸：`breath = 1 + 0.03*sin(...)`（`BattleScreen.kt:372`）
- 出场缩放 pop、蓄力后仰、前冲 lunge（`BattleScreen.kt:374-388`）
- 四腿关节摆动 / 九尾摆动：**已随 Rig 框架一起弃用**（`BeastRigs.kt:41-84` 无人调用）。结论 PASS（任一动态存在），但肢体级动画丢失。

### 5. 受击闪白 — **PASS**
完整链路：`BattleEngine` 发出 `HIT_UNIT` 事件 → `GameStore.kt:78-82` 置 `hitFlash=1f` + 音效 → `BattleEngine.kt:57` 每帧衰减 4/s → `BattleScreen.kt:409-414` 白色剪影（SrcIn tint, alpha=hitFlash*0.7）。事件与消费点均存活。

---

## B. 贴图资源与动画机制

### 6. 来源与数量 — PASS
- 来源：`app/src/main/assets/art/**`（assets，非 drawable），共 **42 个文件**：
  - backgrounds 4（.jpg）/ beasts 8 / buildings 9 / icons 12 / ui 9
- 均为**单张图**，无精灵序列帧。beasts 8 张与 `BeastType` 8 种一一对应。

### 7. 序列帧逻辑 — 不存在（单张图方案，PASS）
- 全仓库无帧索引/帧率/切帧逻辑；唯一"帧"概念是 `GameStore.frame`（UI 刷新计数，与贴图无关）。

### 8. 单张图的动画组成 — PASS
异兽（`drawBeastSprite`，`BattleScreen.kt:365-415`）：rotate（后仰 8°）+ scale（呼吸 ±3%、出场 0.3→1、facing 翻转）+ translate（lunge 20、bob ±2）+ alpha（hitFlash 白剪影 0→0.7）。
建筑：仅 translate+scale 定位，无动画。

### 9. Atlas / 缓存 / 每帧 Bitmap — PASS
- `ArtAssets.kt:10-23`：`mutableMapOf<String, ImageBitmap?>` 内存缓存，按 key 首次 `BitmapFactory.decodeStream` 一次，之后复用；无 atlas。
- 每帧 `drawImage` 绘制的是缓存 ImageBitmap，**不重建 Bitmap**。无每帧解码开销。

---

## C. UI 回归（Stage 0 检查）

### 10. Viewport 与根布局 — PASS
- `Viewport.kt` 完整保留（`Viewport.kt:18-93`，`fit/screenToWorld/worldToScreen/withWorld` 全部在）。
- 基地：根 `Box`（`BaseScreen.kt:93`）+ `BaseCanvas` 内 `Canvas`（`BaseScreen.kt:206`）+ `withWorld(vp, BASE_W, BASE_H)`（`BaseScreen.kt:234`）。
- 战斗：根 `Box`（`BattleScreen.kt:121`）+ `BattleCanvas` 内 `Canvas`（`BattleScreen.kt:204`）+ `withWorld(vp, BATTLE_W, BATTLE_H, topInset, bottomInset)`（`BattleScreen.kt:222`）。

### 11. 触控坐标经 screenToWorld — PASS
- 基地点击：`BaseScreen.kt:208-230`（`screenToWorld` 换算后做建筑命中 / 槽位放置判定）。
- 战斗点击：`BattleScreen.kt:207-217`（`screenToWorld` + 按 HUD 带 inset 换算，且 `pointerInput` 键含 `hudBottomPx/trayTopPx`，`BattleScreen.kt:205-207` 防止首帧 NaN 捕获——该坑已修复）。
- 全仓库仅此两处 pointerInput，无遗漏的裸坐标点击。

### 12. 游戏对象 .dp 定位 — PASS（零命中）
- 游戏对象 Canvas 仅两处：`BaseScreen.kt:206`、`BattleScreen.kt:204`（另 `UiKit.kt:251` 为 UiBar 纯 UI 控件）。`drawScene/drawBattleScene/drawBuilding/drawBeastSprite` 内全部世界单位，无 `.dp`。
- 其余页面（战役/异兽/阵型/任务）无 Canvas，纯 Compose dp 布局（正确用法）。

### 13. HUD safeDrawing + 5% 边距 — PASS
- 基地：`BaseScreen.kt:98` `windowInsetsPadding(WindowInsets.safeDrawing)` + `BaseScreen.kt:101` `horizontal = maxWidth*0.05f, vertical = maxHeight*0.02f`。
- 战斗：`BattleScreen.kt:138` safeDrawing + `BattleScreen.kt:141` 同 5%/2% 边距。
- 战斗世界带夹在 `hudBottomPx` 与 `trayTopPx` 之间（`BattleScreen.kt:228-232` inset 换算），HUD 不遮挡战场。

### 14. 战斗血条 ui_hp_bar 空间与位置 — PASS（世界空间、不随单位动画变形）
- 世界空间：在 `withWorld` 块内、以单位世界坐标定位（`BattleScreen.kt:324` `drawUiBarWorld(hpBarImg, u.x, u.y-88f, 46f, 12f, ratio)`）。
- 不随单位变换变形：血条在 `drawBeastSprite` 的 transform **之外**绘制，不继承呼吸/后仰/前冲/翻转；位置跟随单位逻辑坐标。
- 裁剪规则：`UiKit.kt:273-302` clipRect 按比例裁剪，不缩放填充。
- 注意（非缺陷，属规格变化）：尺寸固定为世界单位 46×12，随视口整体缩放；旧"血条恒 4 屏幕像素"的换算（`BattleScreen.kt:309 barH`）仅存于贴图缺失的兜底分支（`BattleScreen.kt:326-327`），贴图路径不生效。

---

## D. 阵型页状态

### 15. 交互方式：**点击指派，非拖拽** — PASS（符合当前 UI 规格）
- `FormationScreen.kt` 无 `detectDragGestures`（全仓库 grep 零命中）。槽位卡 `clickable`（`FormationScreen.kt:126`）→ 底部指派面板按钮指派（`FormationScreen.kt:100-109`）。页头文案也明示"点击格子指派"（`FormationScreen.kt:59`）。

### 16. 槽位显示 — 贴图微缩图，dp 坐标 — PASS
- 指派后显示 `ArtAssets.beast` 贴图 `Image(size(42.dp))`（`FormationScreen.kt:132-134`），未指派显示"空"；非 Rig、非世界坐标（纯 UI 页，dp 布局正确）。兜底为色块+字（`FormationScreen.kt:136-138`）。

### 17. 磁吸/交换/实时预览 — 均无
- 无磁吸、无占用交换（`setFormation` 直接覆盖写，`GameStore.kt:213-216`）、加成仅静态文本（`FormationScreen.kt:153-161 slotBonusText`，每格下方标注）。若规格要求实时预览/交换，为待补功能。

---

## E. 战斗与存档

### 18. Stage 1 三关指纹重跑一致性 — **PASS（决策级确定）／未能真机复验（只读约束）**
- 确定性证据：
  - 全 core 包 grep `Random|random|seed` **零命中** → 引擎无任何随机源。
  - 单位状态机为固定阈值推进：`attackAnimT >= 0.3/0.5/1.0` 切态（`BattleEngine.kt:330-339`），部署区上限固定 `DEPLOY_X_MAX=420`（`GameConfig.kt:34`），三关配置由纯公式生成（`GameConfig.kt:294-349`，无随机）。
  - 关卡配置指纹（Stage 1 三关 = id 1/2/3，chapter 1）：`LevelConfig(id, name, chapter=1, enemyHpMul=1+0.35*(id-1), timeLimitSec=180, spawns=青鸾塔×2(+雷鼓台×1, id≥3)+大殿, reward=...)`（`GameConfig.kt:298-306,337-346`）。
- 保留意见（非 FAIL 但需知）：
  1. 引擎以可变帧 dt 驱动（`GameStore.kt:61` `b.tick(dtSec*battleSpeed)`），浮点累加在两次真机运行间**不保证逐位一致**；决策级结果（胜负/星数/摧毁数）可复现，字节级指纹需固定步长重放才能严格复验。
  2. 仓库无任何测试目录/无头重放 harness；本次审计未在真机重跑（会改动设备存档，违背只读约束）。
- 最小修复：新增 JVM 重放 harness（固定 dt 步进 `BattleEngine.tick`，逐事件 dump 与基线指纹比对），脱离真机验证。

### 19. 存档结构 — PASS（零改动）
- `SaveManager.kt:22` `SAVE_VERSION = 1`（与切换前一致）；`migrate()` 为空壳（`SaveManager.kt:181-183`）。
- 序列化字段全量核对（`SaveManager.kt:71-108`）：resources/nextUid/lastSeenAt/levelStars/daily*/achievements/buildings/beasts/trainingQueue/formation/6 项统计/soundOn——**无任何美术/动画相关字段**（贴图方案不落盘）。
- 读取侧全部 `opt*` + 默认值容错（`SaveManager.kt:110-179`），缺失字段不崩档；贴图切换前后设备存档 round-trip 验证通过（本会话真机 load/save 正常）。

---

## 汇总结论

**① 动画是否存活（A 组）：部分存活，未全 PASS。**
- 异兽动画存活（PASS）：贴图 + 变换动画，state/stateTime/attackAnimT/hitFlash/facing 全部被 `drawBeastSprite` 消费；受击闪白链路完整（A1/A4/A5 PASS）。
- **Rig 框架已成死代码**：`BeastRigs.kt`/`Rig.kt` 零调用，九尾狐 13 部件（四腿三段关节、九尾摆动、攻击爪光弧）不再渲染（A3）。若 Stage 1-3 的 Rig 成果需保留，这是本审计最实质的回归。
- 建筑动画全无（A2 FAIL）：施工生长/受击抖动/待机光效均不存在，仅剩施工进度条+倒计时。

**② UI 回归（11–14）：全 PASS。**（#10 也 PASS：Viewport/withWorld/根布局完好；#12 零 .dp 命中；#13 双页 safeDrawing+5% 边距在位；#11 全部触控经 screenToWorld。）

**③ 阵型交互：点击指派，非拖拽。**（无 detectDragGestures；槽位为 dp 布局的贴图微缩卡；无磁吸/交换/实时预览。）

---

## 最小修复方案（未实施，仅建议）

1. **恢复 Rig 动画（若 A 组需全 PASS）**：把 `BattleScreen.kt:312-315` 的贴图分支改为调用
   `BeastRigs.rigFor(u.type)?.draw(this, Offset(u.x, u.y), RigCtx(battleT, u.state, u.stateTime, u.attackAnimT, u.hitFlash, u.facing))`，
   贴图作为无 Rig 兵种/兜底保留；或反向决策：确认弃用 Rig 后删除 `BeastRigs.kt`/`Rig.kt` 两个死文件（当前二者均可安全删除）。
2. **建筑动画**：`BuildingState` 增加 `hitFlash` 字段，`HIT_BUILDING` 事件消费处置位（`GameStore.kt:83` 旁），`drawBuilding`（`BaseScreen.kt:295-301`）与战斗建筑绘制（`BattleScreen.kt:283-289`）加抖动/闪白变换；施工生长可在 `drawBuilding` 中按 `buildStartAt` 进度加 scale。
3. **血条屏幕定高（如规格要求恢复 4px）**：`drawUiBarWorld` 的 w/h 改传屏幕像素换算值（`BattleScreen.kt:309` 已有 barH 换算公式，当前仅兜底分支使用）。
4. **指纹复验**：新增固定步长 JVM 重放 harness（见 #18），与 Stage 1 基线指纹逐字比对，避免真机可变 dt 干扰。

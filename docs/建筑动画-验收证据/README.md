# 建筑动画补丁 — 验收证据

补丁范围：三类建筑动画（受击抖动 / 施工生长 / 待机光效 + 完成 pop），不改变数值与存档结构。

## 1. 实现要点

- `BuildingState.hitFlash: Float`：运行期字段，不落盘；`HIT_BUILDING` 事件置 1，tick 按 4/s 衰减（与 `Unit.hitFlash` 同节奏）。
- 基地 `BaseScreen.kt` drawBuilding：
  - 受击抖动：`±3 * hitFlash * sin(t + uid 相位)`（世界像素，无 Random）
  - 施工生长：按 `buildStartAt / buildDurationMs` 进度 `scale 0.6 → 1`
  - 待机光效：`alpha = 1 + 0.05 * sin(t*1.2 + uid*0.7)`（≤ ±5%）
  - 完成 pop：完成事件后 400ms 内 `scale 1 → 1.1 → 1`
- 战斗 `BattleScreen.kt` 建筑绘制：
  - 受击抖动：`±3 * hitFlash * sin/cos(battleT*45/38 + id 相位)`，血条固定不抖
  - 待机光效同基地

## 2. 基地侧中间帧

`基地施工生长-中间帧.png`：矿洞施工中，缩放约 0.77（0.6→1 生长中段），倒计时 52s。
截图时刻由窗口自拍（PixelCopy）取得，文件名时间戳=请求时刻。

## 3. 战斗侧中间帧（受击抖动）

取证方式：调试版在 `hitFlash > 0.6` 时于被击建筑上方绘制纯红标记圆，
同时窗口连续自拍（文件名=请求时刻 ms），与 logcat `MARK` 日志交叉对齐。
取证代码已全部移除（见第 5 节）。

| 文件 | 内容 |
| --- | --- |
| 受击抖动中间帧-塔1命中106ms.png | 塔1 受击后 106ms，flash≈0.60，建筑上方可见红点标记（仅 hitFlash>0.6 绘制） |
| 受击抖动中间帧-塔1命中4ms-flash0.87.png | 塔1 受击后 4ms，flash=0.87，红点质心 (1169.1, 632.3) |
| 受击抖动中间帧-塔2命中6ms-flash0.82.png | 塔2 受击后 6ms，flash=0.82，红点质心 (1267.6, 633) |
| 对照-命中前176ms无抖动.png | 同场景命中前帧，无红点 |
| 4倍放大-红点标记与双塔.png / 4倍放大-对照帧.png | 塔区 4x 放大对比 |

logcat MARK 采样（585 条，覆盖 58 次受击）证实抖动量随 flash 衰减实时变化，
峰值为 `±3` 世界像素（例：`jx=-2.73 jy=-0.21 flash=1.0`）。
红点与精灵同一 draw 分支（`translate(b.x+jx, b.y+jy)` + marker），
三帧命中窗内截图即为受击抖动动画的中间帧。

## 4. 确定性指纹（补丁前后逐字一致）

`./gradlew :app:testDebugUnitTest --tests com.shanhai.tribe.FingerprintTest`：

```
Level 1: won=true stars=3 destroyed=3 deployed=5 lost=0 timeLeft=149.82 md5=fa9b734e94673e756632d7920c312882
Level 2: won=true stars=3 destroyed=3 deployed=5 lost=1 timeLeft=137.81 md5=15f35f466d25ced5361efe01704b38a1
Level 3: won=true stars=2 destroyed=4 deployed=5 lost=2 timeLeft=123.50 md5=804d5eb16d9f0e07d9f47766076cf2fc
```

## 5. 构建与清理

- `./gradlew :app:assembleDebug` → BUILD SUCCESSFUL（03:09）
- 取证代码（窗口自拍循环、MARK 日志、红点、`battleSelfCapture`）已全部移除，
  APK dex 校验无 `MARK ms=` / `cap_` / `PixelCopy` 残留字符串。
- 设备存档已恢复补丁前原始状态（TOWN_HALL Lv.5，jade 20/wood 16/dew 12 + 正常离线产出）。

# S9–S13 免费动画路线实施报告

日期：2027-01-01。前置：用户明确无法购买任何许可，要求免费解决方案（取代 S0–S8 的
Spine 骨骼路线）。本报告记录 S9–S13 代码落地情况；不改伤害/数值/存档/引擎逻辑，
只动表现层与删除 gradle 依赖。

## 路线

纯程序化骨骼 + 精灵图区域切片 + 序列帧对照，零第三方动画 runtime、零许可负担：

- **S9 去 Spine**：删除 `ui/animation/SpineAdapter.kt`、`app/build.gradle.kts` 的
  spine-android 依赖；`CreatureAnimation.kt` 中 `CreatureRendererKind.SPINE` 改为
  `SKELETON`（自研骨骼，默认）/ `SPRITE`（整图回退），删除 `spineDir`/`spineScale`
  字段，注释更新为免费路线。`grep -ri spine app/src app/build.gradle.kts` 无结果
  （仅 docs 历史报告保留）。
- **S11 骨骼求解器** `ui/animation/BoneSolver.kt`（纯 Kotlin，无 Android/Compose
  依赖）：`Bone(name,parent,restX,restY,restRotDeg)`、`Keyframe(time,dx,dy,rotDeg,scale)`、
  `Clip(duration,loop,tracks)`、`Rig(bones,clips)`（构造校验唯一名/父存在/无环，
  拓扑排序）；采样插值（段内 smoothstep，循环跨界无缝插值，非循环钳制）、
  世界变换求解（父子复合平移/旋转/均匀缩放）、动作切换混合
  `sampleBlendedWorld`（crossfade 权重）。坐标口径与 `SpriteDraw.drawBeast` 一致：
  脚底原点、x 右、y 下、单位为相对绘制宽 w 的比例。
- **S10/S13 异兽配置** `ui/animation/CreatureRigs.kt`：10 种异兽全部有骨架
  （root/body/head/tail/legF/legB，按体型增 tail2/wing/seg）+ 五动作片段
  （idle 2.4s 循环 / walk 0.6s 循环 / attack 0.55s / hit 0.3s / death 0.7s，
  skill 为 attack 幅度 ×1.6、时长 0.8s 的增强版）+ 部件切片绑定
  （srcRect 整图比例，配置驱动）。体型差异：九尾狐双层尾骨相位错开；
  穷奇/应龙/朱雀翼骨（飞行 walk 以扑翼为主）；玄武重甲 agility 0.35 少动、
  背蛇借 tail 骨、死亡只下沉小角度不翻倒；烛龙 seg 中段分段波浪；
  饕餮巨口大头切片、慢动；白泽/麒麟角鬃随头骨；祸斗火焰鬃/尾。
- **S12 绘制接入** `ui/animation/RigDraw.kt`：`DrawScope.drawBeastRig(img,x,y,w,t,
  facing,state,stateTime,rig,alpha,flash,pop,clipTime)` 按骨骼世界变换分片绘制
  （drawImage srcOffset/srcSize/dstOffset/dstSize + rotate/scale transform，
  每片绕骨骼静息点变换，静息姿态与整图重合）；脚底锚点/宽 w 与 drawBeast 一致，
  facing 镜像，死亡按 stateTime 淡出，受击闪白，非循环动作入场 0.15s 从 idle
  crossfade。BattleScreen（攻击片段与 attackAnimT 对齐命中帧）与 DefenseScreen
  （攻击按片段循环、受击按 hitFlash 反推）改走 rig 绘制，失败回退原 drawBeast。

## 序列帧对照结论

现有精灵为单张 512×512 整图，无多帧素材；把骨骼姿态烘焙成帧图需要离线渲染管线，
本机不可行。故按预案：实现 `FrameSequencePlayer` 纯逻辑（帧数/fps/循环/完成回调，
与既有 `SpriteAnimationPlayer` 纯函数口径一致，单测逐点对照），九尾狐配置
`steppedFps=12` 走序列帧步进路径——帧索引量化骨骼采样时刻
（`FrameSequencePlayer.steppedTime`），模拟 12fps 序列帧节奏，与其余 9 只连续骨骼
采样形成可实机对照。结论：两者共用同一套 clip/状态映射，差异仅采样量化；
若实机观感步进更佳，可给任意异兽改 `steppedFps` 切换，无需新素材。
未来若有真序列帧素材，`FrameSequencePlayer` 可直接驱动帧图播放。

## 覆盖范围与验证

- 单测：新增 `FreeAnimationTest`（9 个：层级复合、Rig 校验、关键帧插值/钳制、
  循环跨界、crossfade、10 异兽 rig+五动作齐全、体型特征、状态映射不变、
  FrameSequencePlayer 与 SpriteAnimationPlayer 对照）；`ArtUpgradeTest` 渲染类型
  断言更新为 SKELETON。全量 202 测试通过（原 193 + 新 9），
  工具链 `run_tests.py`（已加入 FreeAnimationTest）。
- 主源码以不含 spine 的 classpath 独立编译通过（36 个 kt 文件），证明零依赖残留。
  注：`run_tests.py` 的测试 classpath 仍含 deps.json 里的 spine jar（无害，
  父代理打包时可从 deps 清理）。
- 切片静息覆盖率离线核验（PIL 按配置切片合成 vs 原图 alpha>16 像素）：
  9 只 100%、烛龙 99.97%，静息姿态不漏画。

## 限制

- 切片区域按现有精灵目测标定，未经实机/模拟器截图验收（待父代理打包后验证）；
  切片重叠区在大幅度动作时可能出现像素拖拽/半透明边缘叠深，幅度已按 agility
  收敛，微调只需改 `CreatureRigs.kt` 数值。
- 均匀缩放骨骼不支持非均匀压扁（squash），受击/死亡以缩放+旋转近似。
- crossfade 基准固定为 idle（绘制层无上一状态记忆），攻击→受击等切换的入场
  混合从 idle 姿态起，0.15s 内完成。
- 防守侧无状态计时：攻击循环播放、受击时刻由 hitFlash 反推、死亡沿用原
  pose.alpha 淡出行为，与改前一致。
- 九尾狐序列帧为步进模拟而非真帧图（见对照结论）。

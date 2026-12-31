# S1 Spine 技术验证报告 — 《山海部落》

- 日期：2026-12-31。结论：**适配层代码就绪并编译通过；真骨骼渲染验证待编辑器导出资源**。

## 1. 实际依赖与 API（实测核对，非臆测）
- 依赖：`com.esotericsoftware.spine:spine-android:4.2.12`（Maven Central），传递 spine-libgdx 4.2.12 + gdx 1.14.0。已加入 `app/build.gradle.kts` 并解析进手工构建 deps（91 artifacts）。
- javap 实测 API：`AndroidSkeletonDrawable(AndroidTextureAtlas, SkeletonData)`、`update(float)`、`getSkeleton/getAnimationState/getAnimationStateData`、`AndroidTextureAtlas.fromAsset`、`SkeletonDataUtils.fromAsset`、`SkeletonRenderer.render(Skeleton)` + `renderToCanvas(Canvas, Array<RenderCommand>)`。与 S0 报告一致。
- 坐标：`Skeleton.setPosition/setScale`，`updateWorldTransform(Physics.update)`（4.2 需传 Physics 参数，已按实测签名写）。

## 2. 实现（ui/animation/SpineAdapter.kt）
- `SpineAssetCache`：种类级共享 Atlas+SkeletonData，资源缺失/加载失败返回 null 回退精灵，绝不崩。
- `SpineCreatureInstance`：每单位独立 Skeleton+AnimationState，defaultMix 0.12s，状态切换 `setAnimation(0,name,loop)`，动画不存在时静默保持；事件回调只驱动表现。
- `SpineRenderAdapter.drawSpine`：DrawScope 世界变换块内 nativeCanvas 直绘，Y 翻转（Spine Y 向上→世界 Y 向下）、facing 镜像、脚底锚点、alpha。
- 不用 SpineView、不用离屏 Bitmap、不迁移 libGDX 框架（仅其逻辑类随 runtime 传递）。

## 3. 构建验证
- Kotlin 编译通过（含适配层对真实 runtime 的引用）。
- 手工构建旧 d8（build-tools 34）对 spine-android 类 NPE（SkeletonRenderer$1）；换新版 r8/d8 8.7.18 后 dex 正常产出（3 dex）。工具链已更新 `build_manual.py`。
- APK 体积增量：gdx jar 2.19MB + spine-libgdx 0.29MB + spine-android aar 0.04MB（未压缩口径）。

## 4. 未验证项（真阻塞外的人工项）
- **无 Spine 编辑器许可证、无骨骼导出资源**（.skel/.atlas）：idle/walk/attack/hit/death 真渲染、Mesh/Clipping/Blend 表现、锚点/镜像实测、50 实例帧耗时，均待购证+制作一只测试异兽（建议九尾狐）后验证。评估用途免费；**含 runtime 的包购证前只本地验证、不外发**。
- 导出规范已写死：编辑器 4.2.x、非预乘 alpha、二进制 .skel、原点脚底、动画名 idle/walk/attack/skill/hit/death，资源放 `assets/creatures/<dir>/`，配置改 `CreatureArtConfigs` 即切换。

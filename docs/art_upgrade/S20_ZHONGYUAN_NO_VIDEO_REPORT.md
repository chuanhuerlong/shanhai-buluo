# S20 中元无视频全程地图事件（v1.0.6，先预览未发包）

用户决定：既然改为地图融合，那段突兀的视频就不用了。基于 S19 调整。

## 改动
- 中元彻底去掉全屏视频：`OMEN_VIDEO_ASSETS` 删 zhongyuan 映射、`hasOmenVideo=false`、
  `assets/video/zhongyuan_omen.mp4` 移出包（本地包内核实只剩 8 个节日 mp4）；
  其余 8 节日视频不变。`resolveMode` 改为注册地图事件配置即 MAP_EVENT，
  即使残留视频映射也绝不播；`transition()` 的 videoAlpha 恒 0、
  preloadVideo/playVideo 恒 false（单测全时序断言防回退），不播不预加载。
- 15 秒全程地图事件状态机：BASE→EARTHQUAKE（地震村民回头）→GHOST_EMERGE
  （鬼影钻出锚点亮）→MUTATION_SPREAD（村民突变+边缘飞入）→SIEGE_CLIMAX
  （11–13.5s 百鬼围城）→DISPERSE（13.5–15s 黑雾稍退鬼影散开）→BATTLE。
  无吞屏：边缘黑雾峰值 0.55 永不吞满，剪影压暗取消。
- 高潮补强弥补无视频：鬼影 10→14 只（11–12.2s 再钻出/飞入 4 只；地面 8/
  边缘 3/突变 3），高潮向大殿收拢成围城圈（半径 6.5–10.4 格）后散场向外
  散入基地周围；锚点全开（强度峰值 1.0，散场回落 0.55 不消失）；地面符文
  脉冲 10.5–14.8s；镜头轻推 1.04 + 轻震 11–13.5s；色调/雾/装饰/粒子峰值
  后稍退（×0.65）不硬切。村民/鬼影/锚点粒子不再有 11s 视频段退场。

## 验证
- 单测 225/225（新增围城逼近/散场/锚点全开断言；中元无视频断言：
  无映射、hasOmenVideo=false、映射总数 8、全时序不播不预加载）。
- 本地构建编译通过（v1.0.6，versionCode 7），包内核实 8 个节日 mp4、
  无 zhongyuan_omen.mp4。未上传双包（先预览）。
- 预览：真实素材合成六阶段拼图+GIF（非真机截图），见
  workspace/proactivity/s20-zhongyuan-no-video/。
- bian 模拟器未验收（Tailscale 额外验证阻塞，同 S19）。

## 局限
- 鬼影单图+程序化展开非序列帧、村民无腿部步态帧（同 S19）。
- GitHub 仓库旧 zhongyuan_omen.mp4 二进制仍在（连接器删不了），
  代码已不引用、新包不含；待 bian 恢复后补推删除与素材二进制。

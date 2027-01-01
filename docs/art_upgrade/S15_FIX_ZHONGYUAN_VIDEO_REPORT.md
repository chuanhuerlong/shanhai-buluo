# S15 修复：中元仍播视频（v1.0.1）

真机反馈 S15 包中元仍播放视频、未见动态地图。自查：源码与 S15 包 dex 均含 FestivalEnvironment 且 OmenOverlay 对 zhongyuan 提前返回动态层，逻辑本身无 key 不匹配；但包内仍保留 zhongyuan_omen.mp4 与视频映射、versionCode 恒为 1，旧包未覆盖/误装时无从区分且存在回退播视频路径。

修复（防回退、不可误装）：
- DefenseConfig 移除 zhongyuan 视频映射，Festival.hasOmenVideo=false，删除包内 assets/video/zhongyuan_omen.mp4（其余 8 节日视频不变）。
- FestivalEnvironment.resolveMode 统一入口判定（手动/日历/断点恢复共用），动态层优先于视频映射；OmenOverlay 改用该判定。
- versionCode 1→2、versionName 1.0.0→1.0.1；测试版面板标注 v1.0.1 中元=动态地图，触发 toast 标注「动态地图异象」。
- 集成单测补入口链路：festivalById→FestivalInstance→resolveMode、日历 instanceOfKey(day31)、其余节日 VIDEO、普通兽潮 QUAKE_ONLY、映射残留时动态层优先。单测 210/210。

# 山海部落 · 兽潮征兆素材包

共 44 件 PNG（透明通道，无烘焙文字），命名 `omen_<festival>_<name>.png`。
风格：金/玉绿/深木/宣纸/朱红基底 + 各节日色调，柔边光晕，横屏 1920×1080 基准。

## 接入说明

1. 把本包 `omen/` 文件夹整体放入工程 `app/src/main/assets/art/omen/`。
2. 代码已接入：`OmenOverlay` 优先加载贴图绘制（`ArtAssets.omen` 带缓存），
   粒子数量/颜色/色调仍走 `DefenseConfig.Festival` 配置；任一节日关键素材缺失时
   该节日自动回退程序化绘制，无素材也能正常运行。
3. 序列帧为横向拼条等宽：水纹 8 帧（单帧 256×64）、鞭炮 6 帧（单帧 256×256）。
4. 鬼门门扇为左右两张，靠中缝一侧带幽光边，张开动画向两侧滑动露出门内幽光。

## 文件清单

| 文件 | 尺寸 | 用途 |
|---|---|---|
| omen_chongyang_dust_cloud.png | 384×256 | 尘团 |
| omen_chongyang_mist_band.png | 1024×256 | 雾带（横向可平铺） |
| omen_chongyang_rock1.png | 96×96 | 重阳落石 |
| omen_chongyang_rock2.png | 96×96 | 重阳落石 |
| omen_chongyang_rock3.png | 96×96 | 重阳落石 |
| omen_chuxi_firecracker_strip.png | 1536×256 | 鞭炮火光序列帧 6 帧横向拼条 |
| omen_chuxi_footprint.png | 256×256 | 年兽脚印（脚步压印淡出） |
| omen_chuxi_red_mist.png | 1024×256 | 红雾带（横向可平铺） |
| omen_chuxi_spark.png | 24×24 | 火星粒子 |
| omen_common_ember.png | 32×32 | 通用冷灰余烬 |
| omen_common_lamp_glow.png | 64×64 | 通用建筑灯火点 |
| omen_dongzhi_frost_edge.png | 1920×1080 | 霜冻边缘框（全屏） |
| omen_dongzhi_frost_patch.png | 256×256 | 建筑霜斑 |
| omen_dongzhi_snowflake1.png | 32×32 | 冬至雪花 |
| omen_dongzhi_snowflake2.png | 32×32 | 冬至雪花 |
| omen_dongzhi_snowflake3.png | 32×32 | 冬至雪花 |
| omen_duanwu_rain_streak.png | 16×96 | 端午雨线 |
| omen_duanwu_ripple_strip.png | 2048×64 | 水纹环序列帧 8 帧横向拼条 |
| omen_duanwu_snake_head.png | 128×96 | 蛇影蛇头 |
| omen_duanwu_snake_segment.png | 128×64 | 蛇影蛇身段（链式拼接） |
| omen_qingming_ghost_fire.png | 96×96 | 幽火/鬼火团 |
| omen_qingming_mist_band.png | 1024×256 | 雾带（横向可平铺） |
| omen_qingming_paper_ash1.png | 48×48 | 清明纸灰片（翻转飘落） |
| omen_qingming_paper_ash2.png | 48×48 | 清明纸灰片（翻转飘落） |
| omen_qingming_paper_ash3.png | 48×48 | 清明纸灰片（翻转飘落） |
| omen_qixi_bright_star.png | 96×96 | 双星本体 |
| omen_qixi_star_point.png | 32×32 | 七夕星点 |
| omen_qixi_star_trail.png | 512×64 | 双星拖尾（右端为星头方向） |
| omen_qixi_stardust.png | 16×16 | 星尘 |
| omen_yuanxiao_lantern_dark.png | 128×160 | 元宵灯笼（暗态，忽明忽暗切换） |
| omen_yuanxiao_lantern_lit.png | 128×160 | 元宵灯笼（亮态） |
| omen_yuanxiao_spark.png | 32×32 | 火星粒子 |
| omen_zhongqiu_moon.png | 384×384 | 中秋月亮 |
| omen_zhongqiu_moon_halo.png | 768×768 | 中秋月亮 |
| omen_zhongqiu_osmanthus1.png | 32×32 | 桂花瓣 |
| omen_zhongqiu_osmanthus2.png | 32×32 | 桂花瓣 |
| omen_zhongyuan_black_mist.png | 512×512 | 黑雾团（边缘侵蚀） |
| omen_zhongyuan_blood_moon.png | 384×384 | 血月 |
| omen_zhongyuan_gate_frame.png | 768×1024 | 中元鬼门门框剪影 |
| omen_zhongyuan_gate_left.png | 256×896 | 鬼门左门扇（张开动画向左滑） |
| omen_zhongyuan_gate_right.png | 256×896 | 鬼门右门扇（张开动画向右滑） |
| omen_zhongyuan_ghost_fire_blue.png | 96×96 | 幽火/鬼火团 |
| omen_zhongyuan_ghost_fire_green.png | 96×96 | 幽火/鬼火团 |
| omen_zhongyuan_wind_streak.png | 512×64 | 阴风横纹 |

注：中元门扇为满幅门板（无透明像素），其余均为透明底。

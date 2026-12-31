# S3 异兽美术资源规范与清单

## 规范
- 风格：东方奇幻、卡通伪3D、斜角透视、光照/阴影方向统一、脚底接地、体型差异明确（四足/飞行/重甲/法术不共用同一骨骼）。
- Spine：编辑器 4.2.x 锁定；非预乘 alpha atlas；二进制 .skel；原点脚底、Y 向上；动画名 idle/walk/attack（远程 shoot、法术 cast 映射到 attack/skill 配置）/skill/hit/death；循环仅 idle/walk；事件名 hit 只驱动表现。
- 目录：`assets/creatures/<beast_dir>/skeleton.{skel,atlas,png}` + `CreatureArtConfigs` 改 renderer=SPINE、spineDir、spineScale 标定。新旧可切换，PNG 永不删除；无高质量骨骼的异兽保留 PNG 程序化动画，不用占位图降质替代。
- 逐只转换顺序建议（出场频率）：九尾狐→穷奇→饕餮→玄武→应龙→朱雀→烛龙→白泽→祸斗→麒麟。

## 清单（现状）
10 种异兽 PNG 精灵齐全（assets/art/beasts/beast_*.png，512 透明）+ 甲士/巨灵 unit_*.png；骨骼资源 0（待编辑器许可证与绑骨制作，产能瓶颈，见 S1 报告 §4）。数值未改动。

# 《山海部落》美术素材包

## 目录与对应关系
- beasts/ 8 异兽（512×512 透明 PNG，底部对齐）：beast_jiuweihu 九尾狐、beast_qiongqi 穷奇、beast_taotie 饕餮、beast_xuanwu 玄武、beast_yinglong 应龙、beast_zhuque 朱雀、beast_zhulong 烛龙、beast_baize 白泽
- buildings/ 9 建筑（512×512 透明 PNG，底部对齐）：building_dadian 大殿、building_lingshikuang 灵石矿、building_shenmulin 神木林、building_lingquan 灵泉、building_yishouchao 异兽巢、building_jitan 祭坛、building_qingluanta 青鸾塔、building_leigutai 雷鼓台、building_xuangui 玄龟炮
- backgrounds/ 4 章背景（1280×420 JPG）：bg_qingqiu 青丘之丘、bg_leize 雷泽之地、bg_kunlun 昆仑之墟、bg_buzhou 不周之巅
- icons/ 12 图标（256×256 透明 PNG）：icon_lingyu 灵玉、icon_lingmu 灵木、icon_linglu 灵露、icon_jinbi 金币、icon_zhandou 战斗、icon_fangyu 防御、icon_xingji 星级、icon_shengming 生命、icon_baoxiang 宝箱、icon_renwu 任务、icon_chengjiu 成就、icon_nengliang 能量

## 接入方式
1. 把 beasts/buildings/icons/backgrounds 四个目录拷到 app/src/main/assets/art/ 下。
2. 用同目录 ArtAssets.kt 加载（assets 读取 + 缓存，Canvas 里 drawImage）。
3. 数值表 core/config 里每个异兽/建筑配置加 art 字段，值就是上面文件名（不带扩展名）。
4. 战斗里异兽朝左时水平翻转绘制即可，不用第二套图。
5. 背景图横版铺满，地面线约在画面 82% 高度处，单位站位按此对齐。

## 说明
- 异兽/建筑为底部对齐，绘制时以脚底为锚点。
- 升级外观变化可用色调/光效叠加实现，不需多套图。

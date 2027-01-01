#!/usr/bin/env python3
"""离线把 512x512 异兽精灵按解剖多边形拆成部件 PNG（免费动画关节重做）。

原理：每只异兽定义有序部件多边形（512 坐标系，头朝右）；每个不透明像素
只归属第一个命中的部件（互斥分区，杜绝旧矩形切片重叠旋转时的重影蠕动），
未命中像素归 body。接缝防露洞：body 向外膨胀 9px 形成遮挡补边（underlap，
藏在部件之下），活动部件向 body 内膨胀 5px 形成重叠边（flap）；两处都只
限接缝窄带，颜色与邻域一致，旋转时不露透明洞、残影可忽略。
九尾狐：尾部区域按绕臀部枢轴的角度扇形切 9 条独立尾。
翼（穷奇/应龙/朱雀）：翼面按距翼根距离切 wing（翼根段）+ wingTip（翼尖段）。
输出：assets/art/beasts/parts/<art>_<bone>.png（裁剪到 bbox）
     + ui/animation/CreaturePartData.kt（bbox/枢轴/绘制序，比例坐标）
     + /tmp/parts_overlay.png 分区预览、/tmp/parts_recompose.png 静息重组校验
"""
import math, os
from pathlib import Path
from PIL import Image, ImageDraw, ImageFilter

ROOT = Path.home() / "workspace/shanhai-buluo"
SRC = ROOT / "app/src/main/assets/art/beasts"
OUT = SRC / "parts"
OUT.mkdir(parents=True, exist_ok=True)
S = 512

def R(x0, y0, x1, y1):  # 矩形多边形
    return [(x0, y0), (x1, y0), (x1, y1), (x0, y1)]

# 每只：art, BeastType, parts=[(bone, polygon, pivot, order)]（列表序=分区优先级）
# order 越小越先画（靠后）。body 不写多边形，吃剩余像素。
BEASTS = [
    ("jiuweihu", "NINE_TAIL_FOX", [
        ("legHL", R(150, 398, 212, 512), (190, 405), 1),
        ("legHR", R(205, 392, 272, 512), (238, 398), 5),
        ("legFL", R(352, 398, 408, 512), (372, 405), 1),
        ("legFR", R(308, 392, 360, 512), (332, 398), 5),
        ("head", [(288, 175), (512, 175), (512, 362), (352, 368), (310, 300)], (330, 352), 6),
        # 尾区最后占位（避开腿），之后按角度扇形细切 9 条
        ("__tails__", [(0, 100), (292, 130), (278, 300), (258, 512), (0, 512)], (268, 368), 0),
    ]),
    ("qiongqi", "QIONGQI", [
        ("tail", [(55, 305), (170, 315), (155, 475), (55, 475)], (158, 332), 0),
        ("wingFar", [(238, 118), (375, 138), (352, 278), (262, 262)], (332, 258), 1),
        ("__wing__", [(68, 112), (302, 150), (288, 368), (175, 362), (105, 298)], (278, 322), 2),
        ("legHL", R(128, 382, 188, 512), (162, 390), 1),
        ("legHR", R(182, 382, 245, 512), (215, 390), 5),
        ("legFL", R(292, 388, 348, 512), (320, 395), 1),
        ("legFR", R(342, 388, 410, 512), (372, 395), 5),
        ("head", [(328, 195), (512, 195), (512, 392), (352, 392), (332, 300)], (348, 322), 6),
    ]),
    ("taotie", "TAOTIE", [
        ("tail", [(55, 225), (152, 235), (148, 445), (55, 445)], (146, 360), 0),
        ("legHL", R(118, 425, 195, 512), (158, 432), 1),
        ("legHR", R(188, 425, 262, 512), (225, 432), 5),
        ("legFR", R(300, 438, 385, 512), (340, 445), 5),
        ("legFL", R(248, 438, 308, 512), (278, 445), 1),
        ("jaw", [(252, 358), (512, 358), (512, 462), (268, 462)], (272, 372), 7),
        ("head", [(232, 140), (512, 140), (512, 372), (252, 372)], (258, 330), 6),
    ]),
    ("baize", "BAIZE", [
        ("tail", [(58, 242), (198, 252), (188, 405), (58, 405)], (188, 330), 0),
        ("tail2", [(172, 182), (332, 188), (322, 338), (228, 322), (188, 268)], (205, 322), 1),
        ("legHL", R(162, 392, 218, 512), (192, 398), 1),
        ("legHR", R(212, 392, 272, 512), (242, 398), 5),
        ("legFL", R(352, 398, 405, 512), (376, 405), 1),
        ("legFR", R(308, 392, 360, 512), (334, 398), 5),
        ("head", [(252, 85), (512, 85), (512, 402), (350, 402), (308, 325), (272, 220)], (335, 322), 6),
    ]),
    ("xuanwu", "XUANWU", [
        ("legHL", R(88, 402, 155, 512), (125, 410), 1),
        ("legHR", R(148, 415, 215, 512), (182, 422), 5),
        ("legFL", R(285, 432, 345, 512), (315, 438), 1),
        ("legFR", R(338, 428, 425, 512), (378, 435), 5),
        ("head", [(352, 315), (512, 315), (512, 438), (368, 438)], (368, 388), 6),
        ("snake", [(302, 150), (512, 150), (512, 332), (385, 332), (345, 268)], (368, 328), 7),
    ]),
    ("yinglong", "YINGLONG", [
        ("tail", [(52, 295), (192, 305), (185, 512), (52, 512)], (182, 360), 0),
        ("__wing__", [(88, 122), (278, 148), (268, 392), (168, 385), (105, 300)], (262, 332), 2),
        ("legHL", R(162, 392, 222, 512), (195, 398), 1),
        ("legHR", R(215, 398, 282, 512), (248, 405), 5),
        ("legFL", R(348, 402, 405, 512), (375, 408), 1),
        ("legFR", R(298, 398, 355, 512), (328, 405), 5),
        ("head", [(298, 105), (512, 105), (512, 368), (332, 368), (308, 275)], (330, 305), 6),
    ]),
    ("zhuque", "ZHUQUE", [
        ("tail1", [(52, 140), (258, 165), (248, 300), (52, 300)], (248, 330), 0),
        ("tail2", [(52, 295), (252, 295), (245, 415), (52, 415)], (245, 360), 0),
        ("tail3", [(52, 410), (248, 410), (240, 512), (52, 512)], (240, 385), 0),
        ("legFL", R(262, 432, 322, 512), (292, 438), 1),
        ("legFR", R(315, 432, 378, 512), (345, 438), 5),
        ("__wing5__", [(188, 262), (358, 278), (342, 455), (212, 452)], (342, 302), 5),
        ("head", [(318, 118), (512, 118), (512, 345), (352, 345), (330, 250)], (350, 302), 6),
    ]),
    ("huodao", "HUODAO", [
        ("tail1", [(52, 102), (238, 125), (228, 285), (52, 285)], (228, 320), 0),
        ("tail2", [(52, 280), (232, 280), (222, 430), (52, 430)], (222, 345), 0),
        ("legHL", R(138, 392, 202, 512), (172, 398), 1),
        ("legHR", R(195, 392, 262, 512), (228, 398), 5),
        ("legFL", R(368, 398, 435, 512), (398, 405), 1),
        ("legFR", R(312, 392, 375, 512), (342, 398), 5),
        ("head", [(282, 142), (512, 142), (512, 405), (322, 405), (298, 300)], (325, 325), 6),
    ]),
    ("zhulong", "ZHULONG", [
        ("tail1", [(52, 182), (182, 200), (175, 360), (52, 360)], (175, 365), 0),
        ("tail2", [(52, 355), (185, 355), (178, 512), (52, 512)], (178, 385), 0),
        ("legHL", R(172, 418, 232, 512), (205, 425), 1),
        ("legHR", R(225, 425, 292, 512), (258, 432), 5),
        ("legFL", R(348, 428, 408, 512), (378, 435), 1),
        ("legFR", R(295, 425, 355, 512), (325, 432), 5),
        ("seg", [(138, 338), (292, 338), (285, 512), (138, 512)], (282, 385), 2),
        ("head", [(268, 102), (512, 102), (512, 385), (325, 385), (295, 275)], (325, 325), 6),
    ]),
    ("qilin", "QILIN", [
        ("tail1", [(52, 222), (222, 240), (212, 365), (52, 365)], (212, 345), 0),
        ("tail2", [(52, 360), (218, 360), (208, 512), (52, 512)], (208, 370), 0),
        ("tail3", [(168, 142), (335, 150), (325, 305), (225, 292), (185, 225)], (210, 300), 1),
        ("legHL", R(172, 395, 232, 512), (205, 402), 1),
        ("legHR", R(225, 395, 292, 512), (258, 402), 5),
        ("legFL", R(368, 398, 428, 512), (398, 405), 1),
        ("legFR", R(318, 395, 375, 512), (348, 402), 5),
        ("head", [(298, 35), (512, 35), (512, 418), (355, 418), (320, 318), (305, 200)], (352, 305), 6),
    ]),
]

BODY_PIVOT = (256, 372)  # body 骨枢轴（比例坐标换算在生成 Kotlin 时做）
BODY_ORDER = 3

def mask_of(poly):
    m = Image.new("L", (S, S), 0)
    ImageDraw.Draw(m).polygon(poly, fill=255)
    return m

def dilate(m, px):
    return m.filter(ImageFilter.MaxFilter(px * 2 + 1)) if px > 0 else m

def split_fox_tails(region_mask, pivot):
    """尾区按绕枢轴角度切 9 扇形：tail1 最上 … tail9 最下。"""
    px, py = pivot
    # 尾羽方向角（atan2，y 向下）：上尾约 -115°，下尾约 105°（经左方 -180/180）
    # 映射到连续区间：ang<0 时 +360 → 上 245° … 左 180° … 下 105°，单调递减
    masks = [Image.new("L", (S, S), 0) for _ in range(9)]
    draws = [ImageDraw.Draw(m) for m in masks]
    # 扇形边界角（连续坐标）：从 252° 到 98° 均分 9 份
    bounds = [252 - i * (154 / 9) for i in range(10)]
    rp = region_mask.load()
    for y in range(S):
        for x in range(S):
            if not rp[x, y]:
                continue
            ang = math.degrees(math.atan2(y - py, x - px))
            a = ang + 360 if ang < 0 else ang
            if a > 270:  # 枢轴右上方少量像素归 tail1
                a = 252
            idx = 8
            for i in range(9):
                if bounds[i + 1] <= a <= bounds[i]:
                    idx = i
                    break
            draws[idx].point((x, y), fill=255)
    out = []
    for i in range(9):
        mp = masks[i].load()
        dists = sorted(math.hypot(x - px, y - py) for y in range(S) for x in range(S) if mp[x, y])
        cut = dists[int(len(dists) * 0.5)] if dists else 0
        inner = Image.new("L", (S, S), 0); outer = Image.new("L", (S, S), 0)
        di, do = ImageDraw.Draw(inner), ImageDraw.Draw(outer)
        sx = sy = n = 0
        for y in range(S):
            for x in range(S):
                if mp[x, y]:
                    if math.hypot(x - px, y - py) <= cut:
                        di.point((x, y), fill=255)
                    else:
                        do.point((x, y), fill=255); sx += x; sy += y; n += 1
        # 外段枢轴：外段质心向臀部收 45%（落在尾身中段）
        cx, cy = (sx / n, sy / n) if n else (px, py)
        tip_pivot = (int(px + (cx - px) * 0.55), int(py + (cy - py) * 0.55))
        out.append((f"tail{i+1}", inner, pivot, 0))
        out.append((f"tailTip{i+1}", outer, tip_pivot, 0))
    return out

def split_wing(region_mask, pivot, order=2):
    """翼面按距翼根枢轴距离切 wing（内 55%）/ wingTip（外），翼尖枢轴取中段。"""
    px, py = pivot
    rp = region_mask.load()
    dists = []
    for y in range(S):
        for x in range(S):
            if rp[x, y]:
                dists.append(math.hypot(x - px, y - py))
    dists.sort()
    cut = dists[int(len(dists) * 0.45)] if dists else 0
    inner = Image.new("L", (S, S), 0); outer = Image.new("L", (S, S), 0)
    di, do = ImageDraw.Draw(inner), ImageDraw.Draw(outer)
    for y in range(S):
        for x in range(S):
            if rp[x, y]:
                (di if math.hypot(x - px, y - py) <= cut else do).point((x, y), fill=255)
    # 翼尖枢轴：外段质心向翼根方向收 40%
    bbox = outer.getbbox()
    cx, cy = (bbox[0] + bbox[2]) / 2, (bbox[1] + bbox[3]) / 2
    tip_pivot = (int(px + (cx - px) * 0.55), int(py + (cy - py) * 0.55))
    return [("wing", inner, pivot, order), ("wingTip", outer, tip_pivot, order)]

COLORS = [(255,80,80),(80,200,255),(120,255,120),(255,200,60),(220,120,255),
          (80,255,220),(255,140,40),(160,160,255),(255,255,120),(120,255,180),
          (255,100,180),(100,180,255),(200,255,80),(255,90,140),(90,255,140),
          (180,140,255),(255,180,90),(90,220,255),(240,240,240)]

def main():
    for f in OUT.glob("*.png"):
        f.unlink()
    kt = []
    overlay = Image.new("RGBA", (S * 5, S * 2), (35, 35, 45, 255))
    recompose = Image.new("RGBA", (S * 5, S * 2), (35, 35, 45, 255))
    total_bytes = 0
    for bi, (art, beast, parts) in enumerate(BEASTS):
        img = Image.open(SRC / f"beast_{art}.png").convert("RGBA")
        alpha = img.getchannel("A")
        opaque = alpha.point(lambda a: 255 if a > 8 else 0)
        # 互斥分区
        assigned = []  # (bone, mask, pivot, order)
        taken = Image.new("L", (S, S), 0)
        for bone, poly, pivot, order in parts:
            region = mask_of(poly)
            # region &= opaque & ~taken
            region = Image.composite(region, Image.new("L", (S, S), 0), opaque)
            region = Image.composite(Image.new("L", (S, S), 0), region, taken)
            taken = Image.composite(Image.new("L", (S, S), 255), taken, region)
            if bone == "__tails__":
                assigned += split_fox_tails(region, pivot)
            elif bone == "__wing__":
                assigned += split_wing(region, pivot)
            elif bone == "__wing5__":
                assigned += split_wing(region, pivot, order=5)
            else:
                assigned.append((bone, region, pivot, order))
        body_mask = Image.composite(Image.new("L", (S, S), 0), opaque, taken)
        assigned.append(("body", body_mask, BODY_PIVOT, BODY_ORDER))
        # 接缝补边：body 膨胀进邻区 9px（遮挡补边）；活动部件膨胀进整个轮廓
        # 形成重叠边，尾/翼等相邻部件反向旋转时不露黑缝（姿态模拟验证）
        body_dil = Image.composite(dilate(body_mask, 9), Image.new("L", (S, S), 0), opaque)
        final = []
        for bone, mask, pivot, order in assigned:
            if bone == "body":
                m = body_dil
            else:
                if bone.startswith("tailTip"):
                    px = 16
                elif bone.startswith("tail"):
                    px = 20
                elif bone == "jaw":
                    px = 24
                elif bone.startswith("wing"):
                    px = 14
                else:
                    px = 6
                flap = Image.composite(dilate(mask, px), Image.new("L", (S, S), 0), opaque)
                m = Image.composite(Image.new("L", (S, S), 255), mask, flap)
            final.append((bone, m, pivot, order))
        # 写部件图 + 数据
        entries = []
        ox, oy = (bi % 5) * S, (bi // 5) * S
        for ci, (bone, mask, pivot, order) in enumerate(sorted(final, key=lambda e: e[3])):
            part = Image.new("RGBA", (S, S), (0, 0, 0, 0))
            part.paste(img, (0, 0), mask)
            # 保留原 alpha：paste 用 mask 覆盖 alpha，需乘回
            pa = Image.composite(alpha, Image.new("L", (S, S), 0), mask)
            part.putalpha(pa)
            bbox = part.getchannel("A").getbbox()
            assert bbox, f"{art} {bone} empty"
            cropped = part.crop(bbox)
            path = OUT / f"{art}_{bone}.png"
            cropped.save(path, optimize=True)
            total_bytes += path.stat().st_size
            entries.append((bone, bbox, pivot, order))
            # 预览：分区着色 + 静息重组
            tint = Image.new("RGBA", (S, S), COLORS[ci % len(COLORS)] + (110,))
            overlay.alpha_composite(Image.composite(tint, Image.new("RGBA", (S, S), (0,0,0,0)), mask), (ox, oy))
            recompose.alpha_composite(part, (ox, oy))
        ImageDraw.Draw(overlay).text((ox + 8, oy + 8), art, fill=(255, 255, 0, 255))
        ImageDraw.Draw(recompose).text((ox + 8, oy + 8), art, fill=(255, 255, 0, 255))
        lines = ",\n            ".join(
            f'PartSlice("{b}", {bb[0]/S:.4f}f, {bb[1]/S:.4f}f, {bb[2]/S:.4f}f, {bb[3]/S:.4f}f, {o}, '
            f'{pv[0]/S:.4f}f, {pv[1]/S:.4f}f)'
            for b, bb, pv, o in entries)
        kt.append(f"        BeastType.{beast} to listOf(\n            {lines}\n        )")
        print(art, [(b, o) for b, _, _, o in entries])
    overlay.save("/tmp/parts_overlay.png")
    recompose.save("/tmp/parts_recompose.png")
    kotlin = """package com.shanhai.tribe.ui.animation

import com.shanhai.tribe.core.model.BeastType

/**
 * 部件切片数据（由 tools/segment_beast_parts.py 离线生成，勿手改）。
 * 每像素只归一个部件（互斥分区），部件图在 assets/art/beasts/parts/<art>_<bone>.png，
 * bbox/枢轴为相对 512 精灵的比例坐标；接缝含窄重叠边防旋转露洞。
 */
object CreaturePartData {
    val parts: Map<BeastType, List<PartSlice>> = mapOf(
""" + ",\n".join(kt) + """
    )
}
"""
    dest = ROOT / "app/src/main/java/com/shanhai/tribe/ui/animation/CreaturePartData.kt"
    dest.write_text(kotlin)
    print(f"parts total {total_bytes/1024:.0f} KiB -> {OUT}")
    print(f"kotlin -> {dest}")

if __name__ == "__main__":
    main()

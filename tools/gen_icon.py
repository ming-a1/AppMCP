#!/usr/bin/env python3
"""
AppMCP 图标生成器（PIL）— 功能向设计。
设计：纯色深灰背景 + 2×2 应用格子（bento 布局）+ 列表/大小条 + AI 星芒徽章，
表达「应用清单/大小统计 + 通过 MCP 提供给 AI 调用」。

输出：
  app/src/main/res/mipmap-*/ic_launcher.png / ic_launcher_round.png   (legacy)
  app/src/main/res/mipmap-xxxhdpi/ic_launcher_background.png          (adaptive 背景 432)
  app/src/main/res/mipmap-xxxhdpi/ic_launcher_foreground.png          (adaptive 前景 432, 透明)
  icon-preview.png (512, 圆角预览)   web/icon.png (下载页用)
"""
import os
from PIL import Image, ImageDraw, ImageFilter

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
RES = os.path.join(ROOT, "app", "src", "main", "res")
S = 1024  # 设计画布（自适应安全区半径 ~313）

WHITE = (255, 255, 255, 255)
DARK = (34, 26, 74, 255)        # 深靛紫
AMBER = (255, 201, 74, 255)     # 应用/AI 徽章


def lerp(a, b, t):
    return tuple(int(round(a[i] + (b[i] - a[i]) * t)) for i in range(3))


def make_background() -> Image.Image:
    # 纯色扁平背景（深灰炭色，无渐变、无纹理）
    return Image.new("RGBA", (S, S), (32, 33, 36, 255))


def star(d, cx, cy, s, fill):
    """四角星芒（AI sparkle）。"""
    pts = [
        (cx, cy - s), (cx + s * 0.30, cy - s * 0.30), (cx + s, cy), (cx + s * 0.30, cy + s * 0.30),
        (cx, cy + s), (cx - s * 0.30, cy + s * 0.30), (cx - s, cy), (cx - s * 0.30, cy - s * 0.30),
    ]
    d.polygon(pts, fill=fill)


def make_art() -> Image.Image:
    # 2×2 bento 应用格子：大-小 / 小-大 对角排列（整组 440px，居中）
    tiles = [
        # (x0, y0, x1, y1, fill, radius)
        (292, 292, 524, 524, WHITE, 58),   # 左上：大（应用清单）
        (560, 292, 732, 464, WHITE, 46),   # 右上：小
        (292, 560, 464, 732, WHITE, 46),   # 左下：小
        (500, 500, 732, 732, AMBER, 58),   # 右下：大（AI 星芒徽章）
    ]

    # ---- 投影
    sh = Image.new("RGBA", (S, S), (0, 0, 0, 0))
    ds = ImageDraw.Draw(sh)
    for (x0, y0, x1, y1, _, rad) in tiles:
        ds.rounded_rectangle((x0, y0 + 18, x1, y1 + 18), radius=rad, fill=(10, 10, 50, 120))
    sh = sh.filter(ImageFilter.GaussianBlur(22))
    layer = Image.alpha_composite(Image.new("RGBA", (S, S), (0, 0, 0, 0)), sh)
    d = ImageDraw.Draw(layer)

    # ---- 格子
    for (x0, y0, x1, y1, fill, rad) in tiles:
        d.rounded_rectangle((x0, y0, x1, y1), radius=rad, fill=fill)

    # ---- 左上大格：三条递减的列表/大小条
    bars = [(340, 366, 474, 388), (340, 414, 436, 436), (340, 462, 400, 484)]
    for (bx0, by0, bx1, by1) in bars:
        d.rounded_rectangle((bx0, by0, bx1, by1), radius=11, fill=(34, 26, 74, 235))

    # ---- 右下大格：AI 星芒（一大一小）
    star(d, 624, 622, 68, (34, 26, 74, 255))
    star(d, 682, 556, 22, (34, 26, 74, 255))

    return layer


def rounded_mask(size, radius):
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).rounded_rectangle((0, 0, size - 1, size - 1), radius=radius, fill=255)
    return m


def circle_mask(size):
    m = Image.new("L", (size, size), 0)
    ImageDraw.Draw(m).ellipse((0, 0, size - 1, size - 1), fill=255)
    return m


def main():
    bg = make_background()
    art = make_art()
    full = Image.alpha_composite(bg, art)

    # ---- adaptive 图层（432 = 108dp @ xxxhdpi）
    os.makedirs(os.path.join(RES, "mipmap-xxxhdpi"), exist_ok=True)
    bg.resize((432, 432), Image.Resampling.LANCZOS).save(
        os.path.join(RES, "mipmap-xxxhdpi", "ic_launcher_background.png"))
    art.resize((432, 432), Image.Resampling.LANCZOS).save(
        os.path.join(RES, "mipmap-xxxhdpi", "ic_launcher_foreground.png"))

    # ---- legacy 图标
    densities = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}
    for dname, px in densities.items():
        ddir = os.path.join(RES, f"mipmap-{dname}")
        os.makedirs(ddir, exist_ok=True)
        sq = full.resize((px, px), Image.Resampling.LANCZOS)
        sq.putalpha(rounded_mask(px, int(px * 0.22)))
        sq.save(os.path.join(ddir, "ic_launcher.png"))
        rd = full.resize((px, px), Image.Resampling.LANCZOS)
        rd.putalpha(circle_mask(px))
        rd.save(os.path.join(ddir, "ic_launcher_round.png"))

    # ---- 预览（512 圆角）
    prev = full.resize((512, 512), Image.Resampling.LANCZOS)
    prev.putalpha(rounded_mask(512, 112))
    prev.save(os.path.join(ROOT, "icon-preview.png"))
    web = os.path.join(ROOT, "web")
    os.makedirs(web, exist_ok=True)
    prev.save(os.path.join(web, "icon.png"))

    # ---- 自适应裁切预览（圆形遮罩，验证安全区）
    fg = art.resize((432, 432), Image.Resampling.LANCZOS)
    comp = Image.alpha_composite(bg.resize((432, 432), Image.Resampling.LANCZOS), fg)
    comp.putalpha(circle_mask(432))
    comp.resize((256, 256), Image.Resampling.LANCZOS).save("/tmp/icon-circle-preview.png")

    print("icon generated.")


if __name__ == "__main__":
    main()

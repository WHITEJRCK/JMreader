#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""从 tools/icon_src/source.png 生成各密度启动图标。

源图是一张带 alpha 的 PNG：中间是圆角方形图标本体，四角透明。
流程：按 alpha 裁到图标本体 -> 补成正方形 -> 按各密度缩放输出。

用法：python3 tools/make_icon.py
"""
import os
from PIL import Image

SRC = os.path.join(os.path.dirname(__file__), "icon_src", "source.png")
OUT = os.path.join(os.path.dirname(__file__), os.pardir, "res")

# 传统图标：48dp 基准
SIZES = {"mdpi": 48, "hdpi": 72, "xhdpi": 96, "xxhdpi": 144, "xxxhdpi": 192}


def load_square():
    im = Image.open(SRC).convert("RGBA")
    alpha = im.split()[-1]
    box = alpha.point(lambda v: 255 if v > 200 else 0).getbbox()
    if box is None:
        raise SystemExit("source.png has no opaque pixels")
    crop = im.crop(box)
    w, h = crop.size
    side = max(w, h)
    sq = Image.new("RGBA", (side, side), (0, 0, 0, 0))
    sq.alpha_composite(crop, ((side - w) // 2, (side - h) // 2))
    return sq


def main():
    sq = load_square()
    print("icon source square:", sq.size)

    for dpi, px in SIZES.items():
        d = os.path.join(OUT, "mipmap-" + dpi)
        os.makedirs(d, exist_ok=True)
        sq.resize((px, px), Image.LANCZOS).save(
            os.path.join(d, "ic_launcher.png"), optimize=True)
        print("  mipmap-%-7s %3dpx" % (dpi, px))

    # 自适应图标前景层（108dp 画布，内容落在中间 72dp 安全区内）
    for dpi, px in {"mdpi": 108, "hdpi": 162, "xhdpi": 216,
                    "xxhdpi": 324, "xxxhdpi": 432}.items():
        d = os.path.join(OUT, "mipmap-" + dpi)
        canvas = Image.new("RGBA", (px, px), (0, 0, 0, 0))
        inner = int(px * 72.0 / 108.0)
        canvas.alpha_composite(
            sq.resize((inner, inner), Image.LANCZOS),
            ((px - inner) // 2, (px - inner) // 2))
        canvas.save(os.path.join(d, "ic_launcher_foreground.png"), optimize=True)

    # 预览
    prev = Image.new("RGBA", (760, 300), (244, 244, 246, 255))
    x = 20
    for px in (192, 144, 96, 72, 48, 32):
        prev.alpha_composite(sq.resize((px, px), Image.LANCZOS), (x, 40))
        x += px + 18
    prev.convert("RGB").save("/tmp/icon_preview.png")
    print("preview -> /tmp/icon_preview.png")


if __name__ == "__main__":
    main()

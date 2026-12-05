#!/usr/bin/env python3
# JM 打乱还原（与 App 内 Api.scrambleStrips 一致）：条数 n 由 md5(aid + 文件名主干) 决定
import hashlib, os, sys
from PIL import Image

DEFAULT_MAP = {0: 2, 1: 4, 2: 6, 3: 8, 4: 10, 5: 12, 6: 14, 7: 16, 8: 18, 9: 20}


def strips(aid: str, stem: str) -> int:
    s = hashlib.md5((aid + stem).encode("utf-8")).hexdigest()
    last = ord(s[-1])
    aid_i = int(aid)
    if 268850 <= aid_i < 421926:
        return DEFAULT_MAP.get(last % 10, 10)
    if aid_i >= 421926:
        n = last % 8
        return (n + 1) * 2
    return 10


def unstrips(im: Image.Image, n: int) -> Image.Image:
    W, H = im.size
    u = H % n
    h = H // n
    out = Image.new("RGB", (W, H))
    for f in range(n):
        p = h * f
        g = H - h * (f + 1) - u
        hh = h
        if f == 0:
            hh += u
        else:
            p += u
        # 源自底向第 f 条 (0, g, W, g+hh) -> 目标自顶向下第 f 条 (0, p, W, p+hh)
        out.paste(im.crop((0, g, W, g + hh)), (0, p))
    return out


if __name__ == "__main__":
    aid = sys.argv[1]
    d = sys.argv[2]
    od = sys.argv[3]
    os.makedirs(od, exist_ok=True)
    for f in sorted(os.listdir(d)):
        if not f.lower().endswith((".webp", ".jpg", ".png")):
            continue
        stem = os.path.splitext(f)[0]
        # 文件名是 00001 这种；服务端内部用 00001.webp 的干算，这里按 5 位 + .webp 试
        n = strips(aid, stem + ".webp")
        im = Image.open(os.path.join(d, f)).convert("RGB")
        w, h = im.size
        n_eff = n if w % 2 == 0 else n
        out = unstrips(im, n_eff)
        op = os.path.join(od, f + ".png")
        out.save(op)
        print(f, im.size, "strips", n_eff, "->", op)

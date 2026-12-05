#!/usr/bin/env python3
# JM 协议最小实现：主机发现 -> AES 解密 -> 取最新漫画 -> comic_read 拿图 -> 下载几页
import base64, hashlib, json, os, ssl, sys, time, urllib.request, urllib.parse
from Crypto.Cipher import AES
from Crypto.Util.Padding import unpad

APP_TOKEN = "185Hcomic3PAPP7R"
VER = "2.1.14"
NEWSVR = [
    "https://rup4a04-c02.tos-cn-hongkong.bytepluses.com/newsvr-2025.txt",
    "https://rup4a04-c01.tos-ap-southeast-1.bytepluses.com/newsvr-2025.txt",
]
KEY1 = hashlib.md5(b"diosfjckwpqpdfjkvnqQjsik").hexdigest()  # 主机列表解密 key
UA = "Mozilla/5.0 (Linux; Android 12) AppleWebKit/537.36 (KHTML, like Gecko) Chrome/120 Mobile Safari/537.36"

ctx = ssl.create_default_context()
ctx.check_hostname = False
ctx.verify_mode = ssl.CERT_NONE


def get(url, headers=None, data=None):
    req = urllib.request.Request(url, data=data, headers=headers or {})
    with urllib.request.urlopen(req, timeout=40, context=ctx) as r:
        return r.read()


def aes_ecb_dec(b64, key_text):
    key = key_text.encode("utf-8")[:32]
    raw = base64.b64decode(b64)
    return unpad(AES.new(key, AES.MODE_ECB).decrypt(raw), 16)


def discover_hosts():
    for u in NEWSVR:
        try:
            raw = get(u)
            txt = base64.b64decode(raw).decode("utf-8").strip()
            hosts = json.loads(aes_ecb_dec(txt, KEY1).decode("utf-8"))["Server"]
            return [h if h.startswith("http") else "https://" + h for h in hosts]
        except Exception as e:
            print("newsvr fail", u, e, file=sys.stderr)
    return ["https://www.cdnbtd.cc", "https://www.cdnutc.cc", "https://www.cdngwc.net"]


_HOST = None


def api(path, params=None) -> dict:
    global _HOST
    hosts = [_HOST] if _HOST else discover_hosts()
    params = params or {}
    for h in hosts:
        if not h:
            continue
        ts = str(int(time.time() * 1000))
        tok = hashlib.md5((ts + APP_TOKEN).encode("utf-8")).hexdigest()
        q = urllib.parse.urlencode(params)
        url = h.rstrip("/") + "/" + path + ("?" + q if q else "")
        try:
            raw = get(url, {
                "Tokenparam": ts + "," + VER,
                "Token": tok,
                "User-Agent": UA,
                "Accept": "application/json",
            })
            obj = json.loads(raw.decode("utf-8"))
            code = obj.get("code")
            if code != 200:
                raise RuntimeError("code=%s %s" % (code, obj.get("errorMsg", "")))
            plain = aes_ecb_dec(obj["data"], tok)
            _HOST = h
            dec = json.JSONDecoder()
            txt = plain.decode("utf-8", "ignore").lstrip()
            val, _ = dec.raw_decode(txt)
            return val
        except Exception as e:
            print("api fail on", h, path, e, file=sys.stderr)
            _HOST = None
    raise RuntimeError("all hosts failed: " + path)


if __name__ == "__main__":
    mode = sys.argv[1] if len(sys.argv) > 1 else "probe"
    if mode == "probe":
        lat = api("latest", {"page": 0})
        print(json.dumps(lat, ensure_ascii=False)[:1500])
    elif mode == "pages":
        aid = sys.argv[2]
        out = sys.argv[3] if len(sys.argv) > 3 else "/root/projects/work/jmreader/tools/pages"
        n = int(sys.argv[4]) if len(sys.argv) > 4 else 4
        rd = api("comic_read", {"id": aid, "lang": "TW"})
        imgs = []
        def walk(node):
            if isinstance(node, list):
                for x in node:
                    walk(x)
            elif isinstance(node, dict):
                if node.get("image") and isinstance(node["image"], str):
                    imgs.append(node)
                for v in node.values():
                    walk(v)
        walk(rd)
        print("scramble_id", rd.get("scramble_id"), "series/others", list(rd.keys()))
        print("images", len(imgs))
        os.makedirs(out, exist_ok=True)
        for i, it in enumerate(imgs[:n]):
            u = it["image"]
            if not u.startswith("http"):
                u = "https://cdn-msp.jmapiproxy1.cc" + ("" if u.startswith("/") else "/") + u
            p = os.path.join(out, "%05d.webp" % (i + 1))
            try:
                b = get(u, {"User-Agent": UA, "Referer": "https://18comic.vip"})
                open(p, "wb").write(b)
                print("saved", p, len(b), it.get("pid", ""))
            except Exception as e:
                print("dl fail", u, e)

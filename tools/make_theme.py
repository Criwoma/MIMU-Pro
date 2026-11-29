# -*- coding: utf-8 -*-
"""
make_theme.py —— 生成 .mimu-theme 主题包（本质是 zip）。

用法：
    # 1) 只给配色（最轻量）
    python tools/make_theme.py --id sunset --name "落日" --author "你" \
        --bg "#FFEAD5" --surface "#B3FFF8F0" --primary "#F2703A" --on "#3A1F10" \
        --radius 20 -o sunset.mimu-theme

    # 2) 带背景图（图片会被压到 720 宽，避免几 MB 的大图拖慢手表）
    python tools/make_theme.py --id night --name "夜空" --bg-image bg.jpg -o night.mimu-theme

生成的包结构：
    theme.json
    bg.png            （可选）

★ 为什么单独写个脚本：主题包格式是"外部输入"，作者手搓 JSON 很容易把颜色写成
   #RRGGBBAA 或漏字段，装的时候才发现。这里在生成期就按 App 的规则校验一遍。
"""

import argparse
import json
import os
import sys
import zipfile


def norm_color(s, field):
    """#RGB / #RRGGBB / #AARRGGBB → 统一成 #AARRGGBB。"""
    if not s:
        return None
    t = s.strip().lstrip("#")
    if len(t) == 3:
        t = "".join(c * 2 for c in t)
    if len(t) == 6:
        t = "FF" + t
    if len(t) != 8:
        raise SystemExit("颜色 %s 不合法（%s）：需要 #RGB / #RRGGBB / #AARRGGBB" % (s, field))
    int(t, 16)  # 校验十六进制
    return "#" + t.upper()


def shrink_image(path, out_path, max_w=720):
    """把背景图压到 max_w 宽（手表 368px 宽，720 足够且不至于几 MB）。"""
    try:
        from PIL import Image
    except ImportError:
        raise SystemExit("需要 Pillow：python -m pip install pillow")
    im = Image.open(path).convert("RGB")
    if im.width > max_w:
        h = int(im.height * max_w / im.width)
        im = im.resize((max_w, h), Image.LANCZOS)
    im.save(out_path, "PNG", optimize=True)
    return os.path.getsize(out_path)


def main():
    ap = argparse.ArgumentParser()
    ap.add_argument("--id", required=True)
    ap.add_argument("--name", required=True)
    ap.add_argument("--author", default="")
    ap.add_argument("--version", default="1.0")
    ap.add_argument("--radius", type=int, default=18)
    ap.add_argument("--bg", default="#F2F3F5")
    ap.add_argument("--surface", default="#B3FFFFFF")
    ap.add_argument("--primary", default="#3482FF")
    ap.add_argument("--on", dest="on_surface", default="#0F0F10")
    ap.add_argument("--bg-image", default=None)
    ap.add_argument("-o", "--out", required=True)
    args = ap.parse_args()

    tid = "".join(ch for ch in args.id.lower() if ch.isalnum() or ch in "-_")[:32]
    if not tid:
        raise SystemExit("id 不能为空")

    theme = {
        "id": tid,
        "name": args.name[:24],
        "author": args.author[:24],
        "version": args.version,
        "radius": max(8, min(32, args.radius)),
        "colors": {
            "background": norm_color(args.bg, "background"),
            "surface": norm_color(args.surface, "surface"),
            "primary": norm_color(args.primary, "primary"),
            "onSurface": norm_color(args.on_surface, "onSurface"),
        },
    }

    tmp_bg = None
    if args.bg_image:
        tmp_bg = os.path.join(os.path.dirname(os.path.abspath(args.out)) or ".", "_bg_tmp.png")
        size = shrink_image(args.bg_image, tmp_bg)
        if size > 6 * 1024 * 1024:
            raise SystemExit("背景图压完还是超过 6MB，请换一张")

    os.makedirs(os.path.dirname(os.path.abspath(args.out)), exist_ok=True)
    with zipfile.ZipFile(args.out, "w", zipfile.ZIP_DEFLATED) as z:
        z.writestr("theme.json", json.dumps(theme, ensure_ascii=False, indent=2))
        if tmp_bg:
            z.write(tmp_bg, "bg.png")
            os.remove(tmp_bg)

    print("已生成 %s（%.1f KB）" % (args.out, os.path.getsize(args.out) / 1024.0))
    print(json.dumps(theme, ensure_ascii=False, indent=2))


if __name__ == "__main__":
    sys.exit(main())

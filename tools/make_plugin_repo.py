#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
make_plugin_repo.py —— 把 App 里的插件打成「在线仓库」结构。

为什么要有这个脚本：
  插件以前内置在 assets 里，加一个就得发版。现在改成在线清单，
  但**插件源文件仍然只维护一份**（app/src/main/assets/plugins/<id>/），
  由这个脚本生成仓库产物，避免"仓库里一份、assets 里一份"两边漂移。

产物（都落在仓库根目录，App 直接从 raw.githubusercontent 读）：
  plugins/index.json          清单，App 只认这一个
  plugins/pkgs/<id>.zip       每个插件一个 zip（manifest.json + 附带资源）

用法：
  python tools/make_plugin_repo.py
  python tools/make_plugin_repo.py --author Criwoma
"""

import argparse
import json
import os
import sys
import zipfile

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
SRC = os.path.join(ROOT, "app", "src", "main", "assets", "plugins")
OUT = os.path.join(ROOT, "plugins")

# 清单里额外补的字段（manifest 本身不该带"仓库信息"，作者写包时不关心这些）
EXTRA = {
    "theme_maker": {"tags": ["外观", "主题"], "official": True},
    "screen_on": {"tags": ["工具"], "official": True},
    "low_power": {"tags": ["工具", "省电"], "official": True},
}


def pack(pid: str, src_dir: str, extra: dict) -> int:
    """
    把插件目录打成 zip，返回字节数。

    extra: {包内文件名: 源文件绝对路径} —— 用来把 assets/web 下的网页
    塞进插件包。**不改源目录**（以前那种"直接往 assets 里复制"会让源树里
    多出一份副本，两边改不同步时很难查）。
    """
    pkgs = os.path.join(OUT, "pkgs")
    os.makedirs(pkgs, exist_ok=True)
    dst = os.path.join(pkgs, "%s.zip" % pid)
    with zipfile.ZipFile(dst, "w", zipfile.ZIP_DEFLATED) as z:
        for base, _dirs, files in os.walk(src_dir):
            for fn in files:
                full = os.path.join(base, fn)
                rel = os.path.relpath(full, src_dir).replace("\\", "/")
                z.write(full, rel)
        for arcname, full in extra.items():
            if os.path.isfile(full):
                z.write(full, arcname)
    return os.path.getsize(dst)


def main() -> int:
    ap = argparse.ArgumentParser()
    ap.add_argument("--author", default="Criwoma")
    args = ap.parse_args()

    if not os.path.isdir(SRC):
        print("找不到插件源目录：%s" % SRC)
        return 1

    os.makedirs(os.path.join(OUT, "pkgs"), exist_ok=True)
    items = []
    for pid in sorted(os.listdir(SRC)):
        d = os.path.join(SRC, pid)
        mf = os.path.join(d, "manifest.json")
        if not os.path.isfile(mf):
            continue
        with open(mf, encoding="utf-8") as f:
            m = json.load(f)

        # ★ 主题制作器的网页编辑页在 assets/web 下，插件目录里没有。
        #   这里只把它"塞进 zip"，不动源目录。
        extra = {}
        web = m.get("web")
        if web and not os.path.isfile(os.path.join(d, web)):
            cand = os.path.join(ROOT, "app", "src", "main", "assets", "web", web)
            if os.path.isfile(cand):
                extra[web] = cand
                print("  附带网页 %s → 插件包" % web)

        size = pack(pid, d, extra)
        entry = {
            "id": m.get("id", pid),
            "name": m.get("name", pid),
            "summary": m.get("summary", ""),
            "version": m.get("version", "1.0"),
            "author": args.author,
            "pkg": "plugins/pkgs/%s.zip" % pid,
            "size_kb": max(1, round(size / 1024)),
        }
        if m.get("screen"):
            entry["screen"] = m["screen"]
        if m.get("web"):
            entry["web"] = m["web"]
        entry.update(EXTRA.get(pid, {}))
        items.append(entry)
        print("打包 %-14s %6d bytes" % (pid, size))

    index = {
        "schema": 1,
        "updated": "2026-11-29",
        "note": "MIMU Pro 在线插件清单。加插件：在 assets/plugins/<id>/ 放 manifest.json，"
                "然后跑 tools/make_plugin_repo.py 并提交 plugins/ 目录。",
        "plugins": items,
    }
    with open(os.path.join(OUT, "index.json"), "w", encoding="utf-8") as f:
        json.dump(index, f, ensure_ascii=False, indent=2)
    print("清单已写：plugins/index.json（%d 个插件）" % len(items))
    return 0


if __name__ == "__main__":
    sys.exit(main())

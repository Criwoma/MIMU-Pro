#!/usr/bin/env python3
# ============================================================================
#  market_scan.py —— 把一个装满 APK 的文件夹扫成 MIMU 市场的清单（market.json）
#
#  为什么需要它：
#    市场的数据源就是**一份 JSON 清单**（应用名 / 版本 / 简介 / 下载地址），
#    蓝奏云只能存文件、给不了这些信息（详见 README 的「市场数据源」一节）。
#    手写 JSON 又容易写错包名和版本，所以这里直接用 aapt2 从 APK 里读真实元数据。
#
#  用法：
#    python tools/market_scan.py "D:/apk仓库" --base-url "https://example.com/apk"
#    python tools/market_scan.py "D:/apk仓库" --base-url "https://github.com/你/仓库/releases/download/v1"
#    python tools/market_scan.py "D:/apk仓库" --base-url "http://192.168.1.10:8787/apk" -o market.json
#
#  产出的 market.json 丢到任意静态托管（GitHub raw / Gitee raw / 自己的服务器 /
#  局域网 tools/market-server.sh），然后在 App 的「市场」页把地址填进去即可。
#
#  依赖：Android SDK 的 aapt2（默认去 D:/DevTools 找，找不到就用 --aapt 指定）
# ============================================================================
import argparse
import json
import os
import re
import subprocess
import sys

DEFAULT_AAPT = r"D:/DevTools/android/android-sdk/build-tools/36.0.0/aapt2.exe"


def find_aapt(explicit: str | None) -> str:
    """按「显式指定 → 常见位置 → PATH」的顺序找 aapt2。"""
    if explicit and os.path.isfile(explicit):
        return explicit
    if os.path.isfile(DEFAULT_AAPT):
        return DEFAULT_AAPT
    # 退一步：扫 SDK 里最新版本的 build-tools
    sdk = os.environ.get("ANDROID_HOME") or os.environ.get("ANDROID_SDK_ROOT") or ""
    bt = os.path.join(sdk, "build-tools") if sdk else ""
    if os.path.isdir(bt):
        for v in sorted(os.listdir(bt), reverse=True):
            p = os.path.join(bt, v, "aapt2.exe" if os.name == "nt" else "aapt2")
            if os.path.isfile(p):
                return p
    from shutil import which
    return which("aapt2") or ""


def badging(aapt: str, apk: str) -> dict:
    """读一个 APK 的包名 / 版本 / 名称 / minSdk。读不到就返回空 dict（跳过该文件）。"""
    try:
        out = subprocess.run(
            [aapt, "dump", "badging", apk],
            capture_output=True, text=True, encoding="utf-8", errors="replace", timeout=60,
        ).stdout
    except Exception as e:                       # noqa: BLE001
        print(f"  ! 读取失败 {os.path.basename(apk)}: {e}")
        return {}
    if not out:
        return {}

    def grab(pattern: str, text: str) -> str:
        m = re.search(pattern, text)
        return m.group(1) if m else ""

    pkg = grab(r"package: name='([^']+)'", out)
    if not pkg:
        return {}
    return {
        "package": pkg,
        "versionName": grab(r"versionName='([^']*)'", out),
        "versionCode": grab(r"versionCode='([^']*)'", out),
        # application-label 会带本地化后缀（-zh-CN 等），优先取第一条
        "label": grab(r"application-label:'([^']*)'", out),
        # aapt2 的字段名是 minSdkVersion（老 aapt 是 sdkVersion），两个都试
        "minSdk": grab(r"minSdkVersion:'([^']+)'", out) or grab(r"sdkVersion:'([^']+)'", out),
        "size": os.path.getsize(apk),
    }


def human(n: int) -> str:
    for unit in ("B", "KB", "MB", "GB"):
        if n < 1024 or unit == "GB":
            return f"{n:.0f} {unit}" if unit == "B" else f"{n:.1f} {unit}"
        n /= 1024.0
    return str(n)


def main() -> int:
    ap = argparse.ArgumentParser(description="把 APK 文件夹扫成 MIMU 市场清单")
    ap.add_argument("folder", help="装 APK 的文件夹")
    ap.add_argument("--base-url", default="",
                    help="APK 对外可访问的前缀（清单里的 url = 前缀 + /文件名）；留空则只生成相对文件名")
    ap.add_argument("--aapt", default=None, help="aapt2 路径（默认自动找）")
    ap.add_argument("-o", "--out", default="market.json", help="输出文件（默认 market.json）")
    ap.add_argument("--category", default="应用", help="默认分类（默认「应用」）")
    ap.add_argument("--note", default="", help="清单顶部说明文字")
    args = ap.parse_args()

    if not os.path.isdir(args.folder):
        print(f"✗ 文件夹不存在：{args.folder}")
        return 1

    aapt = find_aapt(args.aapt)
    if not aapt:
        print("✗ 找不到 aapt2，请用 --aapt 指定（Android SDK build-tools 里）")
        return 1
    print(f"  aapt2 = {aapt}")

    apks = sorted(
        os.path.join(args.folder, f)
        for f in os.listdir(args.folder)
        if f.lower().endswith(".apk")
    )
    # 同包同版本时，优先保留签名包：unsigned 排到最后（否则清单里会指向没签名的包）
    apks.sort(key=lambda p: ("unsigned" in os.path.basename(p).lower(), p))
    if not apks:
        print("✗ 这个文件夹里没有 .apk")
        return 1

    base = args.base_url.rstrip("/")
    items, seen = [], {}
    for path in apks:
        name = os.path.basename(path)
        info = badging(aapt, path)
        if not info:
            print(f"  - 跳过（不是有效 APK）：{name}")
            continue
        pkg = info["package"]
        if pkg in seen:
            # 同一个包出现多份时保留版本号更大的那份；版本号相同时保留先遇到的
            # （排序时已把 unsigned 排后面，所以先遇到的通常是签名包）
            print(f"  ! {pkg} 重复出现（{name} 与 {seen[pkg]}），保留版本号更大的")
            old = next(i for i in items if i["id"] == pkg)
            try:
                if int(info["versionCode"] or 0) <= int(old.get("versionCode") or 0):
                    continue
            except ValueError:
                continue
            items.remove(old)
        seen[pkg] = name

        label = info["label"] or pkg.split(".")[-1]
        items.append({
            "id": pkg,
            "name": label,
            "summary": f"{pkg} · {human(info['size'])} · 最低 Android {info['minSdk'] or '?'}",
            "version": info["versionName"] or info["versionCode"] or "",
            "category": args.category,
            "type": "apk",
            # 直链地址：前缀 + 文件名（文件名里有空格会坏，这里按 URL 习惯做一次替换提示）
            "url": f"{base}/{name}" if base else name,
            "author": "",
            # 清单没有图标字段的真正图片，用首字母占位（和内置清单一致）
            "icon": label[:1].upper(),
            "versionCode": info["versionCode"] or "",
        })
        print(f"  ✓ {label:<18} {info['versionName']:<12} {pkg}")

    if base and any(" " in i["url"] for i in items):
        print("  ! 有文件名带空格，下载链接可能不可用 —— 建议把文件名里的空格换成下划线")

    doc = {
        "name": "MIMU 市场",
        "note": args.note or (
            f"共 {len(items)} 项。本清单由 tools/market_scan.py 从 APK 自动生成；"
            "把 APK 与 market.json 一起放到静态托管（GitHub Release / Gitee / 自己的服务器 / "
            "局域网 tools/market-server.sh），再把 market.json 的地址填进 App 市场页。"
        ),
        "items": items,
    }
    with open(args.out, "w", encoding="utf-8") as f:
        json.dump(doc, f, ensure_ascii=False, indent=2)
    print(f"\n✓ 已写出 {args.out}（{len(items)} 项）")
    if not base:
        print("  提示：没给 --base-url，url 只是文件名，App 里下载会失败；"
              "确定托管地址后重跑一次并带上 --base-url")
    return 0


if __name__ == "__main__":
    sys.exit(main())

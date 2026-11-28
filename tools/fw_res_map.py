# -*- coding: utf-8 -*-
"""
fw_res_map.py —— 导出「本机 framework-res.apk 的资源 ID → 资源名」映射表。

为什么需要它：
  「全局IOS过度动画」模块里那些二进制 XML 中的引用（`@0x010e0001` 之类）存的是
  **作者编译时的资源 ID**。我们不知道作者用的是哪个 SDK 的资源表，但我们可以拿
  **这台设备自己的 framework-res** 反查：同一个 type/entry 位置在本机上叫什么名字。
  查到名字之后就能写出 `@android:dimen/xxx` 这种**跟机器无关**的引用，
  系统解析时用本机自己的资源 —— 这才是「改成这个系统的」。

  ⚠️ 前提：作者的资源表和本机大体同代（同一大版本 API）。本机是 8.1，
     模块标注 minMagisk 1500、面向 8.x 的机器，ID 空间对得上。
     对不上的 ID 会在合并时被统计出来（merge_official.py 会打印），
     那种就退回安全默认值，不会写进错误的引用。

用法：
    python tools/fw_res_map.py <framework-res.apk> -o fw_res.map.json
"""

import json
import re
import subprocess
import sys

AAPT2 = "D:/DevTools/android/android-sdk/build-tools/36.0.0/aapt2.exe"

# aapt2 dump resources 的条目行形如：
#   resource 0x010c0001 anim/fade_in
RES_RE = re.compile(r"^\s*resource\s+(0x[0-9a-fA-F]{8})\s+([a-z0-9_]+)/(\S+)\s*$")


def build_map(apk):
    out = subprocess.run(
        [AAPT2, "dump", "resources", apk],
        capture_output=True, text=True, encoding="utf-8", errors="replace",
    )
    if out.returncode != 0:
        raise SystemExit("aapt2 dump 失败: " + (out.stderr or "")[:400])

    table = {}
    for line in out.stdout.splitlines():
        m = RES_RE.match(line)
        if not m:
            continue
        hexid, rtype, name = m.group(1).lower(), m.group(2), m.group(3)
        table[hexid] = "%s/%s" % (rtype, name)
    return table


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 1
    apk = sys.argv[1]
    out_path = "fw_res.map.json"
    if "-o" in sys.argv:
        out_path = sys.argv[sys.argv.index("-o") + 1]

    table = build_map(apk)
    with open(out_path, "w", encoding="utf-8") as f:
        json.dump(table, f, ensure_ascii=False)

    # 统计各类型数量，方便判断表是否完整
    stat = {}
    for v in table.values():
        stat[v.split("/")[0]] = stat.get(v.split("/")[0], 0) + 1
    top = ", ".join("%s=%d" % (k, v) for k, v in sorted(stat.items(), key=lambda x: -x[1])[:8])
    print("已导出 %d 条资源映射 -> %s" % (len(table), out_path))
    print("类型分布: " + top)
    return 0


if __name__ == "__main__":
    sys.exit(main())

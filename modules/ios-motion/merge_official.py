# -*- coding: utf-8 -*-
"""
merge_official.py —— 把「全局IOS过度动画」模块里的 anim 资源并进我们自己的 RRO。

背景：
  · 那个 Magisk 模块的 res/anim/*.xml 是**编译后的二进制**，并且靠 install.sh
    用 aapt 把它们追加进 framework-res.apk（要动系统分区，风险高）。
  · 我们不需要动系统分区：同样的资源可以用 RRO（运行时资源覆盖）提供，
    删模块即恢复。缺的只是「源码 XML」。
  · 所以先用 tools/axml2xml.py 把二进制还原成源码 XML，再做两处必要修正，
    然后交给 build.py 用 aapt2 编译成 RRO。

两处必要修正（不改就会出问题）：
  1. `android:interpolator="@0x010cXXXX"` —— 这是作者编译时的资源 ID。
     我们是按 API 36 编译、设备跑 8.1，同一个 ID 在 8.1 上会指到**别的**资源，
     严重的会让系统进程在解析动画时崩掉。所以这里按「进场 / 退场」语义
     换成公开的 `@android:anim/decelerate_interpolator` / `accelerate_interpolator`。
  2. 属性里偶尔出现 `?0x...`（theme 属性引用）。RRO 里没有主题上下文，
     直接删掉这些属性，让系统用默认值。

用法：
    python modules/ios-motion/merge_official.py <解包后的 anim 目录>
"""

import json
import os
import re
import shutil
import sys

ENT_HINTS = ("enter", "_in", "open", "show", "fade_in", "grow", "zoom_in")
EXIT_HINTS = ("exit", "_out", "close", "hide", "fade_out", "shrink", "zoom_out")

# 只匹配「属性名 = 引用值」这两部分，才能按属性名决定怎么替换。
# ★ 不能无脑把所有 "@0x..." 都换成插值器：slide_in_left 里
#   `android:duration="@0x010e0001"`（指向 dimen）也会被误伤，
#   结果是 `duration="@android:anim/decelerate_interpolator"` —— 动画时长变成资源引用。
# 标准 android 动画属性白名单。
# ★ 这批资源里有厂商私有属性（`android:pivotZ`、`android:fromXDelta_Multiplier` 等），
#   公开 SDK 里根本不存在，aapt2 会直接报 "attribute not found" 编译失败。
#   它们在 8.1 上本来也不会生效（系统不认），所以直接丢掉，不影响动效骨架。
KNOWN_ATTRS = {
    "interpolator", "shareInterpolator", "duration", "startOffset",
    "repeatCount", "repeatMode", "zAdjustment",
    "fillBefore", "fillAfter", "fillEnabled",
    "fromAlpha", "toAlpha",
    "fromXScale", "toXScale", "fromYScale", "toYScale",
    "pivotX", "pivotY",
    "fromXDelta", "toXDelta", "fromYDelta", "toYDelta",
    "fromDegrees", "toDegrees",
    "alpha", "scale", "translate", "rotate",
}

# 标准 android 动画属性白名单。
# ★ 这批资源里有厂商私有属性（`android:pivotZ`、`android:fromXDelta_Multiplier` 等），
#   公开 SDK 里根本不存在，aapt2 会直接报 "attribute not found" 编译失败。
#   它们在 8.1 上本来也不会生效（系统不认），所以直接丢掉，不影响动效骨架。
KNOWN_ATTRS = {
    "interpolator", "shareInterpolator", "duration", "startOffset",
    "repeatCount", "repeatMode", "zAdjustment",
    "fillBefore", "fillAfter", "fillEnabled",
    "fromAlpha", "toAlpha",
    "fromXScale", "toXScale", "fromYScale", "toYScale",
    "pivotX", "pivotY",
    "fromXDelta", "toXDelta", "fromYDelta", "toYDelta",
    "fromDegrees", "toDegrees",
    "alpha", "scale", "translate", "rotate",
}

ATTR_REF_RE = re.compile(r'(android:[A-Za-z0-9_]+)="@0x([0-9a-fA-F]{8})"')
THEME_REF_RE = re.compile(r'\n\s*android:[A-Za-z0-9_]+="\?0x[0-9a-fA-F]{8}"')


def role_of(name):
    """按文件名判断该用减速（进场）还是加速（退场）曲线。"""
    low = name.lower()
    for h in EXIT_HINTS:
        if h in low:
            return "accelerate"
    for h in ENT_HINTS:
        if h in low:
            return "decelerate"
    return "decelerate"


def main():
    if len(sys.argv) < 2:
        print(__doc__)
        return 1
    src_dir = sys.argv[1]
    here = os.path.dirname(os.path.abspath(__file__))
    dst_dir = os.path.join(here, "overlay", "res", "anim")

    # 本机资源表（tools/fw_res_map.py 生成）。有它才能把作者编译期的资源 ID
    # 还原成「本机同名资源」，时长/位移量才不会被压成 0。
    resmap = {}
    resmap_path = None
    if "--resmap" in sys.argv:
        resmap_path = sys.argv[sys.argv.index("--resmap") + 1]
        with open(resmap_path, encoding="utf-8") as fp:
            resmap = json.load(fp)
        print("已载入本机资源表 %d 条（%s）" % (len(resmap), resmap_path))
    else:
        print("⚠️ 没有 --resmap：引用只能退回默认值，动画会比原模块「弱」")

    resolved = [0]
    unresolved = []

    # 整体重建，避免上一次生成残留（比如我早期手写的那 25 个）
    if os.path.isdir(dst_dir):
        shutil.rmtree(dst_dir)
    os.makedirs(dst_dir, exist_ok=True)
    # 早期版本在 res/interpolator 下放过自造插值器；官方模块不用它，
    # 而且全局改插值器影响面太大（上一轮整机崩过一次），这里一并清掉。
    old_interp = os.path.join(here, "overlay", "res", "interpolator")
    if os.path.isdir(old_interp):
        shutil.rmtree(old_interp)

    xml_files = sorted(f for f in os.listdir(src_dir) if f.lower().endswith(".xml"))
    ok = skipped = 0
    for f in xml_files:
        name = os.path.splitext(f)[0]
        path = os.path.join(src_dir, f)
        try:
            from tools_axml import decode_file  # 见下方 fallback
        except Exception:
            decode_file = None

        # 直接用 axml2xml.py 的函数（同仓库）
        sys.path.insert(0, os.path.abspath(os.path.join(here, "..", "..", "tools")))
        import axml2xml

        try:
            lines, root = axml2xml.parse(open(path, "rb").read())
        except Exception as e:
            print("  ! 跳过 %s: %s" % (f, e))
            skipped += 1
            continue

        body = "\n".join(lines)
        curve = role_of(name)

        def fix(m):
            attr, hexid = m.group(1), ("0x" + m.group(2)).lower()
            # ★ 先查本机资源表：能查到名字，就写成「跟机器无关」的 @android:type/name，
            #   系统解析时用**本机自己的**资源 —— 时长、位移量都能 1:1 还原。
            #   查不到才退回安全默认值（并计数，最后打印）。
            target = resmap.get(hexid)
            if target:
                rtype, rname = target.split("/", 1)
                if attr == "android:interpolator" and rtype == "anim":
                    resolved[0] += 1
                    return '%s="@android:anim/%s"' % (attr, rname)
                if rtype == "dimen":
                    # 时长 / 位移 / pivot 指向的都是 dimen，直接引用本机同名资源
                    resolved[0] += 1
                    return '%s="@android:dimen/%s"' % (attr, rname)

            unresolved.append("%s(%s->%s)" % (attr, hexid, target or "未命中"))
            if attr == "android:interpolator":
                return '%s="@android:anim/%s_interpolator"' % (attr, curve)
            if attr == "android:duration":
                # 原模块这里引用的是 @android:integer/config_*AnimTime，
                # 但这台 ROM 只保留了 config_tooltipAnimTime，其余被厂商删了，
                # 没法按名字还原 → 按进出场给一个接近 iOS 的固定值。
                return '%s="%d"' % (attr, 300 if curve == "decelerate" else 220)
            if attr == "android:startOffset":
                return '%s="0"' % attr
            if attr.startswith("android:pivot"):
                return '%s="50%%"' % attr
            return '%s="0"' % attr

        body = ATTR_REF_RE.sub(fix, body)
        body = THEME_REF_RE.sub("", body)

        # 丢掉非标准属性（含厂商私有），否则 aapt2 编译不过
        kept = []
        for line in body.splitlines():
            m = re.match(r'^\s+android:([A-Za-z0-9_]+)=', line)
            if m and m.group(1) not in KNOWN_ATTRS:
                continue
            kept.append(line)
        body = "\n".join(kept)

        # 枚举型属性：二进制里存的是整数，aapt2 只认名字。
        #   zAdjustment: bottom(-1) / normal(0) / top(1)
        #   repeatMode : restart(1) / reverse(2)
        # 不换名字就会报 "1 is incompatible with attribute zAdjustment" 这类错。
        ENUMS = {
            "zAdjustment": {"1": "top", "0": "normal", "-1": "bottom"},
            "repeatMode": {"1": "restart", "2": "reverse"},
        }
        for attr, table in ENUMS.items():
            for num, word in table.items():
                body = body.replace('android:%s="%s"' % (attr, num),
                                    'android:%s="%s"' % (attr, word))

        out = ('<?xml version="1.0" encoding="utf-8"?>\n'
               "<!-- 由 merge_official.py 从「全局IOS过度动画」模块合并而来；\n"
               "     interpolator 引用已按进/退场语义换成公开资源（原为 0x010cXXXX）。 -->\n"
               + body + "\n")
        with open(os.path.join(dst_dir, f), "w", encoding="utf-8") as fp:
            fp.write(out)
        ok += 1

    if resolved[0]:
        print("引用还原：%d 处直接指向本机资源（时长/位移/插值器 1:1）" % resolved[0])
    if unresolved:
        print("退回默认值 %d 处（前 6 条）：%s"
              % (len(unresolved), ", ".join(unresolved[:6])))

    total = sum(os.path.getsize(os.path.join(dst_dir, f)) for f in os.listdir(dst_dir))
    print("已合并 %d 个 anim（跳过 %d），总计 %.1f KB -> %s"
          % (ok, skipped, total / 1024.0, dst_dir))
    return 0


if __name__ == "__main__":
    sys.exit(main())

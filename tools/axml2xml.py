# -*- coding: utf-8 -*-
"""
axml2xml —— 把 Android 二进制 XML（AXML）还原成可读的 source XML。

为什么需要它：`全局IOS过度动画` 这个 Magisk 模块里带的 res/anim/*.xml 是
**aapt 编译后的二进制**（准备用 aapt a 塞进 framework-res.apk 的那种），
不能直接读文本、也不能直接塞进我们自己的 RRO（RRO 要源码 XML 重新编译）。

★ 特别注意：二进制里 `android:interpolator` 存的是**资源 ID**，
  而且这些 ID 是按模块作者当时的 SDK 编译的。我们按 API 36 编译、设备跑 8.1，
  ID 会指到别的资源上 —— 这也是不能直接搬二进制的原因之一。
  所以本工具把引用打印成 `@0x0103xxxx`，交给人来决定怎么替换。

用法：
    python tools/axml2xml.py <input.xml> [-o out.xml]
    python tools/axml2xml.py <dir> -o <outdir>      # 批量
"""

import math
import os
import struct
import sys

# ------------------------------------------------ 常量表

RES_STRING_POOL = 0x0001
RES_XML = 0x0003
RES_XML_START_NAMESPACE = 0x0100
RES_XML_END_NAMESPACE = 0x0101
RES_XML_START_ELEMENT = 0x0102
RES_XML_END_ELEMENT = 0x0103
RES_XML_CDATA = 0x0104
RES_XML_RESOURCE_MAP = 0x0180

TYPE_NULL = 0x00
TYPE_REFERENCE = 0x01
TYPE_ATTRIBUTE = 0x02
TYPE_STRING = 0x03
TYPE_FLOAT = 0x04
TYPE_DIMENSION = 0x05
TYPE_FRACTION = 0x06
TYPE_INT_DEC = 0x10
TYPE_INT_HEX = 0x11
TYPE_INT_BOOLEAN = 0x12

DIM_UNITS = ["px", "dip", "sp", "pt", "in", "mm"]

# Android 的 Res_value 里，dimension / fraction 是**定点数**而不是 float：
#   mantissa 占 bit8..31（24 位有符号），radix 占 bit4..5，unit 占 bit0..3。
# 早期我按 float 直接解，pivotX 会解出 200.0011% 这种带噪声的值，
# 而且分不清 200% 和 200%p（后者是「相对父容器」），动画落点会偏。
RADIX_MULTS = [1.0 / (1 << 23), 1.0 / (1 << 15), 1.0 / (1 << 7), 1.0]


def _complex(data_u32):
    """解定点数，返回 (数值, 单位)。"""
    mantissa = data_u32 >> 8
    if mantissa & 0x800000:      # 24 位有符号 → 补成负数
        mantissa -= 0x1000000
    radix = (data_u32 >> 4) & 0x3
    unit = data_u32 & 0xF
    return mantissa * RADIX_MULTS[radix] * (1 << 23) / (1 << 23) * 1.0 if False else \
        mantissa * [1.0 / (1 << 23), 1.0 / (1 << 15), 1.0 / (1 << 7), 1.0][radix], unit


class Pool:
    """字符串池。"""

    def __init__(self, data, off):
        (self.count, self.style_count, self.flags,
         self.strings_start, self.styles_start) = struct.unpack_from("<IIIII", data, off + 8)
        self.utf8 = bool(self.flags & (1 << 8))
        self.offsets = struct.unpack_from("<%dI" % self.count, data, off + 28)
        self.base = off + self.strings_start
        self.data = data

    def get(self, idx):
        if idx == 0xFFFFFFFF or idx >= self.count:
            return None
        p = self.base + self.offsets[idx]
        if self.utf8:
            # utf8：先 1 字节字符数（高位标志），再 1 字节字节数，然后数据
            n = self.data[p]
            p += 2 if not (n & 0x80) else 3
            end = self.data.index(b"\x00", p)
            return self.data[p:end].decode("utf-8", "replace")
        n = struct.unpack_from("<H", self.data, p)[0]
        p += 2
        if n & 0x8000:  # 长字符串
            n = ((n & 0x7FFF) << 16) | struct.unpack_from("<H", self.data, p)[0]
            p += 2
        return self.data[p:p + n * 2].decode("utf-16-le", "replace")


def fmt_value(dtype, data_u32):
    if dtype == TYPE_STRING:
        return None  # 调用方用 raw 字符串
    if dtype == TYPE_REFERENCE:
        return "@0x%08x" % data_u32
    if dtype == TYPE_ATTRIBUTE:
        return "?0x%08x" % data_u32
    if dtype == TYPE_FLOAT:
        return _f(struct.unpack("<f", struct.pack("<I", data_u32))[0])
    if dtype in (TYPE_DIMENSION, TYPE_FRACTION):
        # ★ 这批文件里两种编码**混着出现**（作者可能用了不同工具/版本编译）：
        #   · activity_open_enter 的 pivotX raw=0x40000030 → float 2.0000114（=200%），
        #     按 AOSP 的 24 位定点数解会得到 4194304，明显不合理；
        #   · slide_in_left 的 pivotX raw=0xffffff00 → float 是 NaN，
        #     按定点数解 = -1/2^23 ≈ 0（=0%），这才是作者的意图。
        # 所以两种都算，挑「像百分比/像素」的那个。
        f = struct.unpack("<f", struct.pack("<I", data_u32))[0]
        cx, cunit = _complex(data_u32)
        if dtype == TYPE_FRACTION:
            if math.isnan(f) or math.isinf(f) or abs(f) > 10.0:
                val = cx * 100
            else:
                val = f * 100
            return _f(round(val, 1)) + "%"
        # dimension：像素/密度无关单位，实际用到的很少
        if math.isnan(f) or math.isinf(f) or abs(f) > 10000:
            val = cx
        else:
            val = f
        return _f(round(val, 2)) + DIM_UNITS[cunit if cunit < len(DIM_UNITS) else 0]
    if dtype == TYPE_INT_BOOLEAN:
        return "true" if data_u32 else "false"
    if dtype == TYPE_INT_HEX:
        return "0x%x" % data_u32
    if dtype == TYPE_INT_DEC:
        return str(struct.unpack("<i", struct.pack("<I", data_u32))[0])
    return "0x%x" % data_u32


def _f(v):
    """去掉多余的小数位：1.0 -> 1，0.92 -> 0.92"""
    if abs(v - round(v)) < 1e-6:
        return str(int(round(v)))
    return ("%.4f" % v).rstrip("0").rstrip(".")


def parse(data):
    """返回 (xml 文本行, 根元素名)。"""
    if len(data) < 8 or struct.unpack_from("<H", data, 0)[0] != RES_XML:
        raise ValueError("不是 AXML（magic 不是 0x0003）")
    total = struct.unpack_from("<I", data, 4)[0]
    off = struct.unpack_from("<H", data, 2)[0]

    pool = None
    out = []
    depth = 0
    root = None
    pending_ns = []

    while off + 8 <= total:
        ctype, hsize, csize = struct.unpack_from("<HHI", data, off)
        if csize <= 0:
            break
        if ctype == RES_STRING_POOL:
            pool = Pool(data, off)
        elif ctype == RES_XML_START_NAMESPACE:
            prefix = pool.get(struct.unpack_from("<I", data, off + 16)[0])
            uri = pool.get(struct.unpack_from("<I", data, off + 20)[0])
            pending_ns.append((prefix, uri))
        elif ctype == RES_XML_START_ELEMENT:
            name = pool.get(struct.unpack_from("<I", data, off + 20)[0])
            attr_start, attr_size, attr_count = struct.unpack_from("<HHH", data, off + 24)
            if root is None:
                root = name
            attrs = []
            base = off + 16 + attr_start
            for i in range(attr_count):
                a = base + i * attr_size
                ns_idx, nm_idx, raw_idx = struct.unpack_from("<III", data, a)
                dtype = data[a + 15]
                dval = struct.unpack_from("<I", data, a + 16)[0]
                nm = pool.get(nm_idx) or "?"
                prefix = ""
                if ns_idx != 0xFFFFFFFF:
                    ns = pool.get(ns_idx) or ""
                    if "android" in ns:
                        prefix = "android:"
                val = None
                if raw_idx != 0xFFFFFFFF:
                    val = pool.get(raw_idx)
                if val is None:
                    val = fmt_value(dtype, dval)
                attrs.append((prefix, nm, val))
            # ★ 命名空间在 AXML 里是独立的 START_NAMESPACE chunk，不在元素的属性里。
            #   不把它输出成 xmlns 声明，aapt2 会直接报 "unbound prefix"（android: 没绑定）。
            if depth == 0:
                for (pfx, uri) in pending_ns:
                    if not pfx:
                        continue
                    attrs.insert(0, ("xmlns", pfx, uri))

            pad = "    " * depth
            if attrs:
                out.append(pad + "<" + name)
                for (pfx, nm, val) in attrs:
                    if pfx == "xmlns":
                        out.append('%s    xmlns:%s="%s"' % (pad, nm, val))
                    else:
                        out.append('%s    %s%s="%s"' % (pad, pfx, nm, val))
                out.append(pad + ">")
            else:
                out.append(pad + "<" + name + ">")
            depth += 1
        elif ctype == RES_XML_END_ELEMENT:
            depth = max(0, depth - 1)
            name = pool.get(struct.unpack_from("<I", data, off + 20)[0])
            out.append("    " * depth + "</" + name + ">")
        off += csize
    return out, root


def convert(path, out_path):
    with open(path, "rb") as f:
        data = f.read()
    lines, root = parse(data)
    body = "\n".join(lines)
    xml = ('<?xml version="1.0" encoding="utf-8"?>\n'
           '<!-- 由 tools/axml2xml.py 从二进制 AXML 还原；'
           'interpolator 以 @0x.... 形式保留原始资源 ID -->\n' + body + "\n")
    os.makedirs(os.path.dirname(out_path) or ".", exist_ok=True)
    with open(out_path, "w", encoding="utf-8") as f:
        f.write(xml)
    return root


def main():
    args = sys.argv[1:]
    if not args:
        print(__doc__)
        return 1
    src = args[0]
    out = None
    if "-o" in args:
        out = args[args.index("-o") + 1]
    if os.path.isdir(src):
        out = out or (src.rstrip("/\\") + "_xml")
        n = 0
        for f in sorted(os.listdir(src)):
            if not f.lower().endswith(".xml"):
                continue
            try:
                convert(os.path.join(src, f), os.path.join(out, f))
                n += 1
            except Exception as e:
                print("  ! %s: %s" % (f, e))
        print("已转换 %d 个文件 -> %s" % (n, out))
    else:
        out = out or (os.path.splitext(src)[0] + ".decoded.xml")
        root = convert(src, out)
        print("根元素 %s -> %s" % (root, out))
    return 0


if __name__ == "__main__":
    sys.exit(main())

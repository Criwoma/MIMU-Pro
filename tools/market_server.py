#!/usr/bin/env python3
# -*- coding: utf-8 -*-
"""
MIMU 市场本地后台
=================

零依赖（只用 Python 标准库），在你自己的电脑上跑，手机走局域网访问。

    python tools/market_server.py            # 默认 8787
    python tools/market_server.py 9000       # 换端口

提供的接口：
    GET  /market.json       App 拉取的清单（也可直接浏览器看）
    GET  /admin             浏览器管理页（增删改 + 上传 APK）
    GET  /apk/<文件名>      安装包下载
    POST /api/save          保存清单（body 是完整 JSON）
    POST /api/upload?name=x.apk   上传安装包（body 是二进制）

为什么不做数据库：市场就是一份 JSON + 一个 apk 目录，
用文件最直观——你随时可以手动改、用 Git 管、或者整个目录丢到任何静态托管上。
"""
import json
import os
import socket
import sys
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from urllib.parse import urlparse, parse_qs, unquote

ROOT = os.path.dirname(os.path.abspath(__file__))
MARKET_DIR = os.path.join(ROOT, "market")
DATA_FILE = os.path.join(MARKET_DIR, "market.json")
APK_DIR = os.path.join(MARKET_DIR, "apk")
ADMIN_FILE = os.path.join(ROOT, "market", "admin.html")

DEFAULT = {"name": "MIMU 市场", "items": []}


def ensure_dirs():
    os.makedirs(MARKET_DIR, exist_ok=True)
    os.makedirs(APK_DIR, exist_ok=True)
    if not os.path.exists(DATA_FILE):
        with open(DATA_FILE, "w", encoding="utf-8") as f:
            json.dump(DEFAULT, f, ensure_ascii=False, indent=2)


def load():
    try:
        with open(DATA_FILE, "r", encoding="utf-8") as f:
            return json.load(f)
    except Exception:
        return dict(DEFAULT)


def save(obj):
    tmp = DATA_FILE + ".tmp"
    with open(tmp, "w", encoding="utf-8") as f:
        json.dump(obj, f, ensure_ascii=False, indent=2)
    os.replace(tmp, DATA_FILE)


def local_ip():
    try:
        s = socket.socket(socket.AF_INET, socket.SOCK_DGRAM)
        s.connect(("8.8.8.8", 80))
        ip = s.getsockname()[0]
        s.close()
        return ip
    except Exception:
        return "127.0.0.1"


class Handler(BaseHTTPRequestHandler):
    server_version = "MIMUMarket/1.0"

    def log_message(self, fmt, *args):
        sys.stdout.write("  %s\n" % (fmt % args))

    def _send(self, code, body, ctype="application/json; charset=utf-8"):
        if isinstance(body, str):
            body = body.encode("utf-8")
        self.send_response(code)
        self.send_header("Content-Type", ctype)
        self.send_header("Content-Length", str(len(body)))
        self.send_header("Access-Control-Allow-Origin", "*")
        self.end_headers()
        try:
            self.wfile.write(body)
        except Exception:
            pass

    def do_OPTIONS(self):
        self.send_response(204)
        self.send_header("Access-Control-Allow-Origin", "*")
        self.send_header("Access-Control-Allow-Methods", "GET,POST,OPTIONS")
        self.send_header("Access-Control-Allow-Headers", "Content-Type")
        self.end_headers()

    def do_GET(self):
        path = unquote(urlparse(self.path).path)

        if path in ("/", "/admin", "/admin.html"):
            if os.path.exists(ADMIN_FILE):
                with open(ADMIN_FILE, "rb") as f:
                    self._send(200, f.read(), "text/html; charset=utf-8")
            else:
                self._send(404, "admin.html 不见了")
            return

        if path in ("/market.json", "/api/items"):
            self._send(200, json.dumps(load(), ensure_ascii=False, indent=2))
            return

        if path.startswith("/apk/"):
            name = os.path.basename(path[len("/apk/"):])
            full = os.path.join(APK_DIR, name)
            if os.path.isfile(full):
                size = os.path.getsize(full)
                self.send_response(200)
                self.send_header("Content-Type", "application/vnd.android.package-archive")
                self.send_header("Content-Length", str(size))
                self.send_header("Content-Disposition", 'attachment; filename="%s"' % name)
                self.end_headers()
                with open(full, "rb") as f:
                    while True:
                        chunk = f.read(64 * 1024)
                        if not chunk:
                            break
                        self.wfile.write(chunk)
            else:
                self._send(404, json.dumps({"ok": False, "msg": "没有这个文件"}))
            return

        self._send(404, json.dumps({"ok": False, "msg": "未知路径"}))

    def do_POST(self):
        parsed = urlparse(self.path)
        path = unquote(parsed.path)
        length = int(self.headers.get("Content-Length") or 0)

        if path == "/api/save":
            raw = self.rfile.read(length) if length else b"{}"
            try:
                obj = json.loads(raw.decode("utf-8"))
            except Exception as e:
                self._send(400, json.dumps({"ok": False, "msg": "JSON 解析失败: %s" % e}))
                return
            if not isinstance(obj, dict) or "items" not in obj:
                self._send(400, json.dumps({"ok": False, "msg": "需要 {items:[...]}"}))
                return
            save(obj)
            self._send(200, json.dumps({"ok": True, "count": len(obj.get("items") or [])}))
            return

        if path == "/api/upload":
            qs = parse_qs(parsed.query)
            name = (qs.get("name") or ["upload.apk"])[0]
            name = os.path.basename(name) or "upload.apk"
            if not name.lower().endswith(".apk"):
                name += ".apk"
            ensure_dirs()
            full = os.path.join(APK_DIR, name)
            remaining = length
            with open(full, "wb") as f:
                while remaining > 0:
                    chunk = self.rfile.read(min(64 * 1024, remaining))
                    if not chunk:
                        break
                    f.write(chunk)
                    remaining -= len(chunk)
            self._send(200, json.dumps({
                "ok": True,
                "name": name,
                "size": os.path.getsize(full),
                "url": "/apk/" + name
            }))
            return

        self._send(404, json.dumps({"ok": False, "msg": "未知接口"}))


def main():
    port = 8787
    if len(sys.argv) > 1:
        try:
            port = int(sys.argv[1])
        except Exception:
            pass
    ensure_dirs()
    ip = local_ip()
    print("")
    print("  MIMU 市场后台已启动")
    print("  ────────────────────────────────────────────")
    print("  管理页   http://localhost:%d/admin" % port)
    print("  清单     http://localhost:%d/market.json" % port)
    print("  手机填   http://%s:%d/market.json" % (ip, port))
    print("  ────────────────────────────────────────────")
    print("  手机和电脑要在同一个 Wi-Fi 下；改完点保存，手机点刷新即可")
    print("  Ctrl+C 停止")
    print("")
    ThreadingHTTPServer(("0.0.0.0", port), Handler).serve_forever()


if __name__ == "__main__":
    main()

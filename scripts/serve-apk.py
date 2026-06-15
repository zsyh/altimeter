#!/usr/bin/env python3.12
"""
在 0.0.0.0:<port> 提供 APK 目录的 HTTP 下载（带正确的 APK MIME，便于手机直接安装）。

用法: serve-apk.py [DIR] [PORT]
  DIR  默认 = 本工程的 app/build/outputs/apk（含 debug/ 与 release/ 子目录）
  PORT 默认 = 8002
例:  scripts/serve-apk.py                      # 直接服务构建输出
     scripts/serve-apk.py /some/dir 8002
"""
import functools
import os
import sys
from http.server import SimpleHTTPRequestHandler, ThreadingHTTPServer

PROJECT_DIR = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
DEFAULT_DIR = os.path.join(PROJECT_DIR, "app", "build", "outputs", "apk")

directory = sys.argv[1] if len(sys.argv) > 1 else DEFAULT_DIR
port = int(sys.argv[2]) if len(sys.argv) > 2 else 8002

SimpleHTTPRequestHandler.extensions_map[".apk"] = "application/vnd.android.package-archive"
handler = functools.partial(SimpleHTTPRequestHandler, directory=directory)

with ThreadingHTTPServer(("0.0.0.0", port), handler) as httpd:
    print(f"Serving {directory} on 0.0.0.0:{port}", flush=True)
    httpd.serve_forever()

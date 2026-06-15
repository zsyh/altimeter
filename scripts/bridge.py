#!/usr/bin/env python3.12
"""
HTTP-CONNECT 代理，内部转发到 SOCKS5（远程 DNS）。
用途：让 JVM(Gradle/sdkmanager) 经 HTTP 代理上网，由本桥把域名交给 SOCKS5
代理远程解析，绕开本地 DNS 污染（Java 的 socksProxyHost 走本地 DNS，对被污染的
域名会失败）。

用法: bridge.py [LISTEN_PORT=18080] [SOCKS_HOST=127.0.0.1] [SOCKS_PORT=1081]
"""
import select
import socket
import struct
import sys
from socketserver import BaseRequestHandler, TCPServer, ThreadingMixIn

LISTEN_PORT = int(sys.argv[1]) if len(sys.argv) > 1 else 18080
SOCKS_HOST = sys.argv[2] if len(sys.argv) > 2 else "127.0.0.1"
SOCKS_PORT = int(sys.argv[3]) if len(sys.argv) > 3 else 1081


def recvn(sock, n):
    buf = b""
    while len(buf) < n:
        chunk = sock.recv(n - len(buf))
        if not chunk:
            raise OSError("socks closed early")
        buf += chunk
    return buf


def socks5_connect(host, port):
    s = socket.create_connection((SOCKS_HOST, SOCKS_PORT), timeout=30)
    s.sendall(b"\x05\x01\x00")
    if recvn(s, 2) != b"\x05\x00":
        s.close(); raise OSError("socks no-auth refused")
    hb = host.encode("idna")
    s.sendall(b"\x05\x01\x00\x03" + bytes([len(hb)]) + hb + struct.pack(">H", port))
    rep = recvn(s, 4)
    if rep[1] != 0x00:
        s.close(); raise OSError("socks connect rep=%d" % rep[1])
    atyp = rep[3]
    if atyp == 1:
        recvn(s, 4 + 2)
    elif atyp == 4:
        recvn(s, 16 + 2)
    elif atyp == 3:
        recvn(s, recvn(s, 1)[0] + 2)
    return s


def pipe(a, b):
    socks = [a, b]
    while True:
        r, _, _ = select.select(socks, [], [], 300)
        if not r:
            break
        for s in r:
            other = b if s is a else a
            try:
                data = s.recv(65536)
            except OSError:
                return
            if not data:
                return
            try:
                other.sendall(data)
            except OSError:
                return


class Handler(BaseRequestHandler):
    def handle(self):
        c = self.request
        c.settimeout(60)
        try:
            data = b""
            while b"\r\n\r\n" not in data:
                chunk = c.recv(4096)
                if not chunk:
                    return
                data += chunk
                if len(data) > 65536:
                    return
            line = data.split(b"\r\n", 1)[0].decode("latin1")
            parts = line.split()
            if len(parts) < 2 or parts[0].upper() != "CONNECT":
                c.sendall(b"HTTP/1.1 405 Method Not Allowed\r\n\r\n")
                return
            host, _, port = parts[1].rpartition(":")
            try:
                up = socks5_connect(host, int(port))
            except Exception:
                c.sendall(b"HTTP/1.1 502 Bad Gateway\r\n\r\n")
                return
            c.sendall(b"HTTP/1.1 200 Connection established\r\n\r\n")
            c.settimeout(None)
            up.settimeout(None)
            try:
                pipe(c, up)
            finally:
                up.close()
        except Exception:
            pass
        finally:
            try:
                c.close()
            except OSError:
                pass


class Server(ThreadingMixIn, TCPServer):
    daemon_threads = True
    allow_reuse_address = True


if __name__ == "__main__":
    with Server(("127.0.0.1", LISTEN_PORT), Handler) as srv:
        print(f"HTTP-CONNECT -> SOCKS5h bridge: 127.0.0.1:{LISTEN_PORT} "
              f"-> {SOCKS_HOST}:{SOCKS_PORT}", flush=True)
        srv.serve_forever()

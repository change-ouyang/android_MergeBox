"""MergeBox 本地预览服务器：以工程根目录为静态根，带 no-cache 头。

启动：python analysis/preview_server.py [port]
预览：http://127.0.0.1:8766/docs/preview.html
"""
import http.server
import os
import socketserver

ROOT = os.path.normpath(os.path.join(os.path.dirname(os.path.abspath(__file__)), ".."))


class NoCacheHandler(http.server.SimpleHTTPRequestHandler):
    def __init__(self, *args, **kwargs):
        super().__init__(*args, directory=ROOT, **kwargs)

    def end_headers(self):
        self.send_header("Cache-Control", "no-store, no-cache, must-revalidate")
        super().end_headers()

    def log_message(self, fmt, *args):
        pass


if __name__ == "__main__":
    import sys
    port = int(sys.argv[1]) if len(sys.argv) > 1 else 8766
    host = "127.0.0.1"
    class Server(socketserver.ThreadingTCPServer):
        allow_reuse_address = True
        daemon_threads = True

    with Server((host, port), NoCacheHandler) as httpd:
        print(f"MergeBox preview: http://{host}:{port}/docs/preview.html", flush=True)
        httpd.serve_forever()

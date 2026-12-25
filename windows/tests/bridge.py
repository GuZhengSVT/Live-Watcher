"""Exercise the published Windows DLL in temporary data directories, without Bilibili credentials."""
import ctypes
import json
import tempfile
import threading
import unittest
from http.server import BaseHTTPRequestHandler, HTTPServer
from pathlib import Path


class Dav(BaseHTTPRequestHandler):
    def do_GET(self):
        if self.server.body is None:
            self.send_error(404)
            return
        self.send_response(200)
        self.send_header("ETag", '"v1"')
        self.end_headers()
        self.wfile.write(self.server.body)

    def do_PUT(self):
        if self.headers.get("If-None-Match") != "*" or self.server.body is not None:
            self.send_error(412)
            return
        self.server.body = self.rfile.read(int(self.headers["Content-Length"]))
        self.send_response(201)
        self.end_headers()


class Bridge(unittest.TestCase):
    @classmethod
    def setUpClass(cls):
        dll = Path(__file__).resolve().parents[1] / "dist/release/livewatcher_windows.dll"
        cls.api = ctypes.CDLL(str(dll))
        cls.api.lw_call.argtypes = [ctypes.c_char_p, ctypes.c_char_p]
        cls.api.lw_call.restype = ctypes.c_void_p
        cls.api.lw_free.argtypes = [ctypes.c_void_p]
        cls.api.lw_free.restype = None

    def setUp(self):
        tmp = tempfile.TemporaryDirectory(prefix="直播测试 ")
        self.addCleanup(tmp.cleanup)
        self.folder = tmp.name.encode()

    def call(self, action, **kwargs):
        payload = json.dumps(dict(action=action, **kwargs), ensure_ascii=False).encode()
        ptr = self.api.lw_call(self.folder, payload)
        self.assertTrue(ptr)
        try:
            return json.loads(ctypes.string_at(ptr))
        finally:
            self.api.lw_free(ptr)

    def test_configuration(self):
        self.assertIsNotNone(self.call("invalid")["error"])
        self.assertEqual(self.call("load")["station"]["channels"], [])
        self.call("interval", seconds=17)
        backup = json.loads(self.call("export")["data"])
        backup["followed"] = [{"uid": 123, "roomID": 456, "name": "测试主播"}]
        self.call("interval", seconds=90)
        result = self.call("import", backup=json.dumps(backup, ensure_ascii=False))
        self.assertIsNone(result["error"])
        self.assertEqual(result["station"]["preferences"]["interval"], 17)
        self.assertEqual(result["station"]["channels"][0]["room"]["uname"], "测试主播")
        self.assertEqual(self.call("remove", uid=123)["station"]["channels"], [])
        self.assertEqual(self.call("timeline", offset=0, zone="Asia/Shanghai")["data"]["entries"], [])

    def test_webdav_conflict(self):
        with HTTPServer(("127.0.0.1", 0), Dav) as server:
            server.body = None
            thread = threading.Thread(target=server.serve_forever, daemon=True)
            thread.start()
            account = dict(address=f"http://127.0.0.1:{server.server_port}/", username="", automatic=False)
            def sync(operation):
                return self.call("webDav", operation=operation, account=account, password="")
            try:
                self.assertIsNone(sync("Sync")["error"])
                data = json.loads(server.body)
                data["detection"]["interval"] = 41
                server.body = json.dumps(data).encode()
                self.call("interval", seconds=32)
                self.assertIn("两端", sync("Sync")["error"])
                self.assertEqual(sync("Download")["station"]["preferences"]["interval"], 41)
            finally:
                server.shutdown()
                thread.join()


if __name__ == "__main__":
    unittest.main()

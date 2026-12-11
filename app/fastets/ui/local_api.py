"""Local HTTP JSON API for the native desktop UI.

The native (Compose) desktop app talks to this process instead of the
pywebview bridge. Every public method of :class:`FastETSApi` is reachable as
``POST /call {"method": "...", "args": [...]}`` and the JSON result is
returned unchanged.
"""

from __future__ import annotations

import json
from http.server import BaseHTTPRequestHandler, ThreadingHTTPServer
from typing import Any, Dict, Optional

from .bridge import FastETSApi


class _Handler(BaseHTTPRequestHandler):
    api: FastETSApi = None  # type: ignore[assignment]

    def do_POST(self) -> None:  # noqa: N802 - http.server naming
        if self.path.rstrip("/") not in ("/call", ""):
            self.send_error(404)
            return
        length = int(self.headers.get("Content-Length") or 0)
        raw = self.rfile.read(length) if length else b"{}"
        try:
            payload = json.loads(raw or b"{}")
        except Exception:  # noqa: BLE001 - the UI shows the message
            self._send({"ok": False, "message": "请求不是合法 JSON"})
            return
        method = str(payload.get("method") or "")
        args = payload.get("args") or []
        if not isinstance(args, list):
            self._send({"ok": False, "message": "args 必须是数组"})
            return
        if not method or method.startswith("_"):
            self._send({"ok": False, "message": f"未知方法：{method}"})
            return
        fn = getattr(self.api, method, None)
        if fn is None or not callable(fn):
            self._send({"ok": False, "message": f"未知方法：{method}"})
            return
        try:
            result = fn(*args)
        except Exception as exc:  # noqa: BLE001 - the UI shows the message
            result = {"ok": False, "message": str(exc)}
        self._send(result if isinstance(result, dict) else {"ok": True, "result": result})

    def _send(self, obj: Dict[str, Any]) -> None:
        data = json.dumps(obj, ensure_ascii=False).encode("utf-8")
        self.send_response(200)
        self.send_header("Content-Type", "application/json; charset=utf-8")
        self.send_header("Content-Length", str(len(data)))
        self.end_headers()
        self.wfile.write(data)

    def log_message(self, *args: Any) -> None:  # keep the console quiet
        return


def serve(
    host: str = "127.0.0.1",
    port: int = 8765,
    api: Optional[FastETSApi] = None,
) -> ThreadingHTTPServer:
    handler = type("BoundHandler", (_Handler,), {"api": api or FastETSApi()})
    return ThreadingHTTPServer((host, port), handler)


def main() -> int:
    server = serve()
    print(f"FastETS local API: http://127.0.0.1:{server.server_address[1]}/call")
    try:
        server.serve_forever()
    except KeyboardInterrupt:
        pass
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

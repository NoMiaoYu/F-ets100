"""Reuse the login session of the official ETS client.

The official E听说 desktop client is a CEF shell.  It opens the DevTools
protocol on ``127.0.0.1:10086`` (the port is also written to the
``DevToolsActivePort`` file in its user-data directory).  Reading the page's
``localStorage`` through CDP lets FastETS reuse the account the user already
has open in the official client - no second login, no password, and no
"logged in elsewhere" kick-out.

Only the token and the selected E-card id are read.  The password that the
official client keeps in its own storage is never requested or logged.
"""

from __future__ import annotations

import asyncio
import json
import os
import subprocess
import threading
import time
import urllib.error
import urllib.request
from pathlib import Path
from typing import Any, Dict, List, Optional

DEFAULT_DEBUG_PORT = 10086

# The page is served from statics.ets100.com; the hints keep us from attaching
# to an unrelated devtools page if the client opens more than one target.
_TARGET_HINTS = ("statics.ets100.com", "ets-student-pc-web")

# The official client persists its Pinia store under localStorage.userInfo.
# `ecardInfo` is the currently selected E-card; `ecardList` holds all cards.
_STORAGE_EXPR = r"""
(async () => {
  const result = {
    token: '',
    expire: 0,
    ecard_id: '',
    parent_id: '',
    recent_account_id: '',
    source: '',
  };
  const readStore = (storage, label) => {
    try {
      const raw = storage.getItem('userInfo');
      if (!raw) { return; }
      const store = JSON.parse(raw);
      const user = (store.userInfo && typeof store.userInfo === 'object') ? store.userInfo : {};
      const ecard = (store.ecardInfo && typeof store.ecardInfo === 'object') ? store.ecardInfo : {};
      const token = String(user.token || '');
      if (token) {
        result.token = token;
        result.source = label + '.userInfo.userInfo.token';
        const expire = Number(user.expire || 0);
        result.expire = Number.isFinite(expire) ? expire : 0;
        result.ecard_id = String(ecard.id || '');
        result.parent_id = String(ecard.parent_id || '');
        result.recent_account_id = String(user.recent_account_id || '');
      }
    } catch (err) {}
  };
  readStore(localStorage, 'localStorage');
  if (!result.token) { readStore(sessionStorage, 'sessionStorage'); }

  if (!result.token && window.indexedDB) {
    try {
      const row = await new Promise((resolve) => {
        let request = null;
        try { request = indexedDB.open('ets'); } catch (err) { resolve(null); return; }
        request.onerror = () => resolve(null);
        request.onsuccess = () => {
          const db = request.result;
          if (!db.objectStoreNames.contains('login')) { db.close(); resolve(null); return; }
          try {
            const store = db.transaction('login', 'readonly').objectStore('login');
            const all = store.getAll();
            all.onsuccess = () => {
              const rows = all.result || [];
              db.close();
              resolve(rows[0] || null);
            };
            all.onerror = () => { db.close(); resolve(null); };
          } catch (err) { db.close(); resolve(null); }
        };
      });
      if (row && row.token) {
        result.token = String(row.token);
        result.source = 'indexeddb.ets.login.token';
      }
    } catch (err) {}
  }
  return JSON.stringify(result);
})()
"""


class EtsCdpError(RuntimeError):
    """The official client is not running or its debug port is unavailable."""


def _candidate_executables() -> List[Path]:
    candidates: List[Path] = []
    env_home = os.environ.get("ETS_HOME") or os.environ.get("ETS_PATH")
    if env_home:
        candidates.append(Path(env_home).expanduser())
    candidates.extend(
        [
            Path(r"D:\App-New\Education\ETS\ETSShell.exe"),
            Path(os.environ.get("LOCALAPPDATA", "")) / "Programs" / "ETS" / "ETSShell.exe",
            Path(os.environ.get("LOCALAPPDATA", "")) / "ETS" / "ETSShell.exe",
            Path(os.environ.get("PROGRAMFILES", "")) / "ETS" / "ETSShell.exe",
            Path(os.environ.get("PROGRAMFILES(X86)", "")) / "ETS" / "ETSShell.exe",
        ]
    )
    seen = set()
    found: List[Path] = []
    for item in candidates:
        try:
            if not item or not str(item):
                continue
            if item.is_dir():
                item = item / "ETSShell.exe"
            if str(item).lower() in seen:
                continue
            seen.add(str(item).lower())
            if item.is_file():
                found.append(item)
        except OSError:
            continue
    return found


def find_ets_exe(preferred: Optional[str] = None) -> Optional[Path]:
    """Locate ``ETSShell.exe``.

    ``preferred`` may be the exe itself or the installation folder.  When it
    is empty the usual installation locations are probed.
    """
    if preferred:
        item = Path(preferred).expanduser()
        try:
            if item.is_dir():
                item = item / "ETSShell.exe"
            if item.is_file():
                return item
        except OSError:
            pass
    for item in _candidate_executables():
        return item
    return None


def _fetch_targets(port: int) -> List[Dict[str, Any]]:
    errors: List[str] = []
    for route in ("json/list", "json"):
        url = f"http://127.0.0.1:{int(port)}/{route}"
        try:
            with urllib.request.urlopen(url, timeout=2.0) as response:
                payload = json.loads(response.read().decode("utf-8", "replace"))
        except (urllib.error.URLError, OSError, ValueError) as exc:
            errors.append(f"{route}: {exc}")
            continue
        if isinstance(payload, list):
            return [item for item in payload if isinstance(item, dict)]
        if isinstance(payload, dict) and isinstance(payload.get("list"), list):
            return [item for item in payload["list"] if isinstance(item, dict)]
    detail = f"（{'；'.join(errors)}）" if errors else ""
    raise EtsCdpError(
        f"无法连接 E听说 调试端口 {port}，请先启动官方客户端{detail}"
    )


def _pick_target(targets: List[Dict[str, Any]]) -> Optional[Dict[str, Any]]:
    pages = [
        item
        for item in targets
        if item.get("type", "page") == "page" and item.get("webSocketDebuggerUrl")
    ]
    if not pages:
        return None
    for hint in _TARGET_HINTS:
        for page in pages:
            if hint in str(page.get("url", "")):
                return page
    return pages[0]


def _summarise(page: Optional[Dict[str, Any]], port: int) -> Dict[str, Any]:
    return {
        "running": page is not None,
        "port": int(port),
        "page": str((page or {}).get("url", "")),
        "title": str((page or {}).get("title", "")),
    }


def client_status(port: int = DEFAULT_DEBUG_PORT) -> Dict[str, Any]:
    """Return whether the client is running and where its page is."""
    try:
        targets = _fetch_targets(port)
    except EtsCdpError as exc:
        exe = find_ets_exe()
        payload = _summarise(None, port)
        payload.update({"exe": str(exe or ""), "message": str(exc)})
        return payload
    page = _pick_target(targets)
    payload = _summarise(page, port)
    payload.update(
        {
            "exe": str(find_ets_exe() or ""),
            "message": "" if page else "E听说已启动，但还没有打开答题页面",
        }
    )
    return payload


def launch_ets(
    preferred: Optional[str] = None,
    port: int = DEFAULT_DEBUG_PORT,
    wait_seconds: float = 25.0,
) -> Dict[str, Any]:
    """Start the official client if needed and wait for its debug port."""
    try:
        page = _pick_target(_fetch_targets(port))
        if page is not None:
            payload = _summarise(page, port)
            payload.update({"launched": False, "exe": str(find_ets_exe(preferred) or "")})
            return payload
    except EtsCdpError:
        pass

    exe = find_ets_exe(preferred)
    if exe is None:
        raise EtsCdpError("找不到 ETSShell.exe，请在设置里填写 E听说 的安装路径")
    try:
        subprocess.Popen(  # noqa: S603 - a local GUI application chosen by the user
            [str(exe)],
            cwd=str(exe.parent),
            close_fds=True,
        )
    except OSError as exc:
        raise EtsCdpError(f"启动 E听说 失败：{exc}") from exc

    deadline = time.time() + max(float(wait_seconds), 3.0)
    last_error: Optional[BaseException] = None
    while time.time() < deadline:
        try:
            page = _pick_target(_fetch_targets(port))
            if page is not None:
                payload = _summarise(page, port)
                payload.update({"launched": True, "exe": str(exe)})
                return payload
        except EtsCdpError as exc:
            last_error = exc
        time.sleep(0.6)
    detail = f"：{last_error}" if last_error else ""
    raise EtsCdpError(
        f"已启动 {exe.name}，但 {int(wait_seconds)} 秒内调试端口没有就绪{detail}。"
        "请确认客户端已打开并登录。"
    )


async def _evaluate_async(expression: str, port: int, timeout: float) -> Any:
    import aiohttp

    targets = _fetch_targets(port)
    page = _pick_target(targets)
    if page is None:
        raise EtsCdpError("E听说已启动，但还没有打开答题页面，请先进入首页")
    ws_url = str(page["webSocketDebuggerUrl"])
    origin = f"http://127.0.0.1:{int(port)}"

    async def receive(ws: Any) -> Any:
        while True:
            message = await ws.receive()
            if message.type == aiohttp.WSMsgType.TEXT:
                payload = json.loads(message.data)
                if payload.get("id") != 1:
                    continue
                if "error" in payload:
                    error = payload.get("error") or {}
                    raise EtsCdpError(str(error.get("message") or error))
                result = payload.get("result") or {}
                exception = result.get("exceptionDetails")
                if exception:
                    details = exception.get("exception") or {}
                    raise EtsCdpError(
                        str(details.get("description") or exception.get("text") or "页面脚本执行失败")
                    )
                remote = result.get("result") or {}
                if remote.get("type") == "undefined":
                    return None
                return remote.get("value")
            if message.type in (aiohttp.WSMsgType.CLOSED, aiohttp.WSMsgType.ERROR):
                raise EtsCdpError("E听说调试通道已断开，请重试")

    last_error: Optional[BaseException] = None
    headers: Optional[Dict[str, str]] = {"Origin": origin}
    client_timeout = aiohttp.ClientTimeout(total=timeout)
    for candidate_headers in (headers, None):
        try:
            async with aiohttp.ClientSession(timeout=client_timeout) as session:
                kwargs: Dict[str, Any] = {}
                if candidate_headers:
                    kwargs["headers"] = candidate_headers
                async with session.ws_connect(ws_url, **kwargs) as ws:
                    await ws.send_json(
                        {
                            "id": 1,
                            "method": "Runtime.evaluate",
                            "params": {
                                "expression": expression,
                                "awaitPromise": True,
                                "returnByValue": True,
                                "userGesture": True,
                            },
                        }
                    )
                    return await asyncio.wait_for(receive(ws), timeout=timeout)
        except aiohttp.WSServerHandshakeError as exc:
            last_error = exc
            continue
        except (aiohttp.ClientError, asyncio.TimeoutError, OSError) as exc:
            last_error = exc
            break
    raise EtsCdpError(f"读取 E听说 页面失败：{last_error}")


def _run_sync(coro: Any) -> Any:
    try:
        asyncio.get_running_loop()
    except RuntimeError:
        return asyncio.run(coro)

    # pywebview may call the bridge from a thread that already owns a loop.
    result: Dict[str, Any] = {}

    def worker() -> None:
        try:
            result["value"] = asyncio.run(coro)
        except BaseException as exc:  # noqa: BLE001 - re-raised in the caller
            result["error"] = exc

    thread = threading.Thread(target=worker, daemon=True)
    thread.start()
    thread.join()
    if "error" in result:
        raise result["error"]
    return result.get("value")


def evaluate_js(
    expression: str,
    port: int = DEFAULT_DEBUG_PORT,
    timeout: float = 15.0,
) -> Any:
    """Run JavaScript in the official client's page."""
    targets = _fetch_targets(port)
    page = _pick_target(targets)
    if page is None:
        raise EtsCdpError("E听说还没有打开答题页面，请先登录并进入首页")
    return _run_sync(_evaluate_async(expression, port, timeout=timeout))


def read_client_session(
    port: int = DEFAULT_DEBUG_PORT,
    preferred: Optional[str] = None,
) -> Dict[str, Any]:
    """Read the token and the selected E-card from the official client."""
    try:
        targets = _fetch_targets(port)
    except EtsCdpError:
        exe = find_ets_exe(preferred)
        if exe is not None:
            launch_ets(preferred=preferred, port=port)
        targets = _fetch_targets(port)

    page = _pick_target(targets)
    if page is None:
        raise EtsCdpError("E听说还没有打开答题页面，请先登录并进入首页")

    raw = _run_sync(_evaluate_async(_STORAGE_EXPR, port, timeout=15.0))
    if isinstance(raw, str):
        try:
            data = json.loads(raw)
        except ValueError as exc:
            raise EtsCdpError("E听说返回的登录信息无法解析") from exc
    elif isinstance(raw, dict):
        data = raw
    else:
        data = {}
    token = str(data.get("token") or "").strip()
    if not token:
        raise EtsCdpError("已连接 E听说，但没有读到登录 token，请先在官方客户端完成登录")
    return {
        "token": token,
        "expire": int(data.get("expire") or 0),
        "ecard_id": str(data.get("ecard_id") or ""),
        "parent_id": str(data.get("parent_id") or ""),
        "recent_account_id": str(data.get("recent_account_id") or ""),
        "source": str(data.get("source") or ""),
        "page": str(page.get("url", "")),
        "title": str(page.get("title", "")),
    }

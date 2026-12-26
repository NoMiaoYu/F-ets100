"""Management of the local Coqui XTTS v2 model.

The model is never shipped with the app.  The user downloads it from inside
the app, and the same place starts, stops and deletes it.  Inference prefers
the GPU and falls back to the CPU when CUDA is missing or fails.
"""

from __future__ import annotations

import gc
import importlib
import os
import shutil
import subprocess
import sys
import threading
from pathlib import Path
from typing import Any, Callable, Dict, List, Optional

from .. import config

MODEL_NAME = "tts_models/multilingual/multi-dataset/xtts_v2"
PIP_PACKAGE = "coqui-tts"
# Rough size of XTTS v2 on disk, only used to draw a progress bar.
EXPECTED_BYTES = 1_900_000_000

_lock = threading.RLock()
_worker: Optional[threading.Thread] = None
_model: Any = None
_prefer_cpu = False
_state: Dict[str, Any] = {"busy": "", "device": "", "message": "", "error": ""}
_probe: Dict[str, Any] = {}


# -- paths -------------------------------------------------------------------


def home() -> Path:
    """Where Coqui keeps the downloaded models (``TTS_HOME``)."""
    path = config.data_dir() / "tts"
    path.mkdir(parents=True, exist_ok=True)
    return path


def pydeps_dir() -> Path:
    """Where the optional ``coqui-tts`` dependency is installed on demand."""
    path = config.data_dir() / "pydeps"
    path.mkdir(parents=True, exist_ok=True)
    return path


def model_dir() -> Path:
    return home() / "tts_models" / "multilingual" / "multi-dataset" / "xtts_v2"


def _prepare_env() -> None:
    os.environ.setdefault("TTS_HOME", str(home()))
    deps = str(pydeps_dir())
    if deps not in sys.path:
        sys.path.append(deps)


def _dir_size(path: Path) -> int:
    total = 0
    for root, _dirs, files in os.walk(path):
        for name in files:
            try:
                total += (Path(root) / name).stat().st_size
            except OSError:
                pass
    return total


# -- probes ------------------------------------------------------------------


def _probe_dependency() -> Dict[str, Any]:
    cached = _probe.get("dependency")
    if cached:
        return dict(cached)
    _prepare_env()
    try:
        import TTS
    except Exception as exc:  # noqa: BLE001 - the UI shows the message
        return {"installed": False, "version": "", "message": str(exc)}
    info = {
        "installed": True,
        "version": str(getattr(TTS, "__version__", "") or ""),
        "message": "",
    }
    _probe["dependency"] = info
    return dict(info)


def _probe_torch() -> Dict[str, Any]:
    cached = _probe.get("torch")
    if cached:
        return dict(cached)
    _prepare_env()
    try:
        import torch
    except Exception as exc:  # noqa: BLE001
        return {"available": False, "cuda": False, "gpu": "", "version": "", "message": str(exc)}
    cuda = False
    gpu = ""
    try:
        cuda = bool(torch.cuda.is_available())
        if cuda:
            gpu = str(torch.cuda.get_device_name(0))
    except Exception:  # noqa: BLE001 - a broken CUDA install means no GPU
        cuda = False
        gpu = ""
    info = {
        "available": True,
        "cuda": cuda,
        "gpu": gpu,
        "version": str(getattr(torch, "__version__", "") or ""),
        "message": "",
    }
    _probe["torch"] = info
    return dict(info)


def status() -> Dict[str, Any]:
    dependency = _probe_dependency()
    torch = _probe_torch()
    size = _dir_size(home())
    with _lock:
        state = dict(_state)
        loaded = _model is not None
    presence = (pydeps_dir() / "TTS").exists() or (pydeps_dir() / "coqui_tts").exists()
    with _lock:
        tail = list(_state.get("install_tail") or [])
    try:
        torchcodec_present = bool(
            (pydeps_dir() / "torchcodec").exists()
            or (pydeps_dir() / "torchcodec").with_suffix(".pyd").exists()
            or list(pydeps_dir().glob("torchcodec*"))
        )
    except OSError:
        torchcodec_present = False
    return {
        "dependency": dependency,
        "torchcodec_present": torchcodec_present,
        "dependency_present": presence,
        "install_tail": tail,
        "torch": torch,
        "model_present": (model_dir() / "model.pth").exists(),
        "model_bytes": size,
        "model_path": str(model_dir()),
        "expected_bytes": EXPECTED_BYTES,
        "progress": round(min(1.0, size / EXPECTED_BYTES), 4),
        "loaded": loaded,
        "device": state["device"] or ("cuda" if torch.get("cuda") else "cpu"),
        "prefer_cpu": _prefer_cpu,
        "busy": state["busy"],
        "message": state["message"],
        "error": state["error"],
    }


def current_device() -> str:
    with _lock:
        return str(_state.get("device") or "")


# -- background work ---------------------------------------------------------


def _start_worker(kind: str, job: Callable[[], str]) -> Dict[str, Any]:
    global _worker
    with _lock:
        if _worker is not None and _worker.is_alive():
            return {"ok": False, "message": "已有任务正在执行，请稍候"}
        _state["busy"] = kind
        _state["error"] = ""
        _state["message"] = ""
        if kind == "installing":
            _state["install_tail"] = []

        def run() -> None:
            global _worker
            try:
                message = job()
                with _lock:
                    _state["message"] = message
            except Exception as exc:  # noqa: BLE001 - surfaced through status()
                with _lock:
                    _state["error"] = str(exc)
                    _state["message"] = str(exc)[:180]
            finally:
                with _lock:
                    _state["busy"] = ""
                    _worker = None

        _worker = threading.Thread(target=run, name=f"xtts-{kind}", daemon=True)
        _worker.start()
    return {"ok": True, "message": "任务已开始"}


def _find_python() -> List[str]:
    """A system Python that ``coqui-tts`` can be installed into."""
    candidates: List[List[str]] = [["py", f"-3.{minor}"] for minor in (12, 11, 10, 9)]
    candidates += [["py", "-3"], ["python"], ["python3"]]
    frozen = sys.executable.lower() if getattr(sys, "frozen", False) else ""
    for command in candidates:
        exe = shutil.which(command[0])
        if not exe or (frozen and exe.lower() == frozen):
            continue
        try:
            proc = subprocess.run(
                [*command, "-c", "import sys; print('%d.%d' % sys.version_info[:2])"],
                capture_output=True,
                text=True,
                timeout=20,
            )
        except Exception:  # noqa: BLE001 - try the next candidate
            continue
        if proc.returncode != 0:
            continue
        try:
            major, minor = (int(part) for part in proc.stdout.strip().split("."))
        except Exception:  # noqa: BLE001
            continue
        if major == 3 and 9 <= minor <= 13:
            return [*command]
    return []


def _has_nvidia_gpu() -> bool:
    if os.name != "nt":
        return bool(shutil.which("nvidia-smi"))
    return bool(
        shutil.which("nvidia-smi")
        or Path(r"C:\Windows\System32\nvidia-smi.exe").exists()
    )


def _pip_stream(python: List[str], args: List[str]) -> int:
    command = [*python, "-m", "pip", "install", "--upgrade", "--target", str(pydeps_dir()), *args]
    try:
        process = subprocess.Popen(
            command,
            stdout=subprocess.PIPE,
            stderr=subprocess.STDOUT,
            text=True,
            errors="replace",
            bufsize=1,
        )
    except Exception as exc:  # noqa: BLE001
        raise RuntimeError(f"无法启动 pip：{exc}") from exc
    tail: List[str] = []
    assert process.stdout is not None
    for line in iter(process.stdout.readline, ""):
        line = line.strip()
        if not line:
            continue
        with _lock:
            _state["message"] = line[:180]
            _state["install_tail"] = (tail + [line[:180]])[-6:]
        tail.append(line[:180])
    return process.wait()


def _install_job(python: List[str]) -> str:
    # PyTorch CUDA wheels and coqui-tts live on different indexes. Install
    # them separately so a CUDA index does not make coqui-tts disappear.
    code = 1
    if _has_nvidia_gpu():
        with _lock:
            _state["message"] = "检测到 NVIDIA 显卡，安装 CUDA 版 PyTorch…"
        code = _pip_stream(
            python,
            ["--index-url", "https://download.pytorch.org/whl/cu126", "torch", "torchaudio"],
        )
    if code != 0:
        with _lock:
            _state["message"] = "安装 CPU 版 PyTorch / Torchaudio…"
        code = _pip_stream(python, ["torch", "torchaudio"])
    if code != 0:
        raise RuntimeError("PyTorch 安装失败，请查看安装日志")

    with _lock:
        _state["message"] = "安装 Coqui TTS 与音频编解码依赖…"
    # coqui-tts >=0.28 needs torchcodec on PyTorch 2.9+.  Install it together
    # with the main package instead of only printing Coqui's error message.
    code = _pip_stream(python, [f"{PIP_PACKAGE}[codec]"])
    if code != 0:
        # Older coqui releases do not define the extra; install pieces directly.
        code = _pip_stream(python, [PIP_PACKAGE, "torchcodec>=0.8.0", "torchaudio", "torch"])
    if code != 0:
        raise RuntimeError("Coqui TTS / torchcodec 安装失败，请查看安装日志")

    _probe.clear()
    importlib.invalidate_caches()
    dep = _probe_dependency()
    if dep["installed"]:
        return f"依赖安装完成（{PIP_PACKAGE}[codec] + torch + torchaudio + torchcodec）"
    return "安装完成但导入失败：" + str(dep["message"])[:180]


def _download_job() -> str:
    _prepare_env()
    try:
        from TTS.utils.manage_models import download_model
    except Exception:  # noqa: BLE001 - older/newer layouts
        download_model = None  # type: ignore[assignment]
    if download_model is not None:
        download_model(MODEL_NAME)
    else:
        from TTS.api import TTS

        TTS(MODEL_NAME, progress_bar=False)
    return "模型下载完成"


def _load_job() -> str:
    load_model()
    with _lock:
        return f"模型已加载（{_state['device']}）"


# -- public actions ----------------------------------------------------------


def install_dependency() -> Dict[str, Any]:
    if _probe_dependency()["installed"]:
        return {"ok": True, "message": "依赖已安装"}
    python = _find_python()
    if not python:
        return {
            "ok": False,
            "message": "未找到可用的系统 Python（需 3.9–3.13）。"
            "请先安装 Python 并勾选 Add python.exe to PATH",
        }
    return _start_worker("installing", lambda: _install_job(python))


def download() -> Dict[str, Any]:
    if not _probe_dependency()["installed"]:
        return {"ok": False, "message": "未安装 Coqui TTS，请先点「安装依赖」"}
    return _start_worker("downloading", _download_job)


def start() -> Dict[str, Any]:
    if not _probe_dependency()["installed"]:
        return {"ok": False, "message": "未安装 Coqui TTS，请先点「安装依赖」"}
    with _lock:
        if _model is not None:
            return {"ok": True, "message": "模型已在运行"}
        if _state["busy"]:
            return {"ok": False, "message": "已有任务正在执行，请稍候"}
    return _start_worker("loading", _load_job)


def stop() -> Dict[str, Any]:
    global _model
    with _lock:
        if _state["busy"] == "loading":
            return {"ok": False, "message": "模型正在加载，请稍候"}
        _model = None
        _state["device"] = ""
    _free()
    return {"ok": True, "message": "模型已停止"}


def delete() -> Dict[str, Any]:
    with _lock:
        if _state["busy"]:
            return {"ok": False, "message": "有任务正在执行，请稍候再删除"}
    stop()
    target = home()
    existed = (model_dir() / "model.pth").exists()
    shutil.rmtree(target, ignore_errors=True)
    target.mkdir(parents=True, exist_ok=True)
    return {"ok": True, "message": "模型已删除" if existed else "本地没有模型文件"}


def force_cpu() -> None:
    """Drop the model so the next load runs on the CPU."""
    global _model, _prefer_cpu
    with _lock:
        _model = None
        _prefer_cpu = True
        _state["device"] = "cpu"
    _free()


def load_model() -> Any:
    global _model
    with _lock:
        if _model is not None:
            return _model
    _prepare_env()
    if not _probe_dependency()["installed"]:
        raise RuntimeError("未安装 Coqui TTS，请先点「安装依赖」")
    from TTS.api import TTS

    torch = _probe_torch()
    order = ["cpu"] if _prefer_cpu or not torch.get("cuda") else ["cuda", "cpu"]
    last: Optional[Exception] = None
    for device in order:
        try:
            model = TTS(MODEL_NAME, progress_bar=False)
            _move(model, device)
        except Exception as exc:  # noqa: BLE001 - try the next device
            last = exc
            continue
        with _lock:
            _model = model
            _state["device"] = device
        return model
    raise RuntimeError(f"XTTS 模型加载失败：{last}")


def _move(model: Any, device: str) -> None:
    if device == "cpu":
        return
    try:
        model.to(device)
        return
    except Exception:  # noqa: BLE001 - older API exposes the module directly
        model.synthesizer.tts_model.to(device)


def _free() -> None:
    gc.collect()
    try:
        import torch

        if torch.cuda.is_available():
            torch.cuda.empty_cache()
    except Exception:  # noqa: BLE001 - nothing to free without torch
        pass

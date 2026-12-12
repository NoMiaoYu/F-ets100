"""Portable single-file launcher.

The whole application image is embedded in this executable.  On first start
it is extracted into ``%LOCALAPPDATA%/FastETS-Portable/<version>`` and the
real application is started from there, so nothing is installed and no
administrator rights are needed.
"""

from __future__ import annotations

import os
import shutil
import subprocess
import sys
import zipfile
from pathlib import Path

FALLBACK_VERSION = "0.0.0"


def _base() -> Path:
    return Path(getattr(sys, "_MEIPASS", Path(__file__).parent))


def _version() -> str:
    try:
        return (_base() / "version.txt").read_text(encoding="utf-8").strip() or FALLBACK_VERSION
    except OSError:
        return FALLBACK_VERSION


def _target() -> Path:
    root = (
        os.environ.get("LOCALAPPDATA")
        or os.environ.get("XDG_DATA_HOME")
        or str(Path.home())
    )
    return Path(root) / "FastETS-Portable" / _version()


def main() -> int:
    root = _target()
    launcher = root / "FastETS" / "FastETS.exe"
    if not launcher.exists():
        staging = root.with_name(root.name + ".partial")
        shutil.rmtree(staging, ignore_errors=True)
        staging.mkdir(parents=True, exist_ok=True)
        with zipfile.ZipFile(_base() / "payload.zip") as archive:
            archive.extractall(staging)
        shutil.rmtree(root, ignore_errors=True)
        staging.rename(root)
    subprocess.Popen([str(launcher)], cwd=str(launcher.parent))
    return 0


if __name__ == "__main__":
    raise SystemExit(main())

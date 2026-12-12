# -*- mode: python ; coding: utf-8 -*-
"""PyInstaller spec for the local API backend used by the native desktop UI.

    pyinstaller --noconfirm --clean packaging/FastETS-API.spec

The produced ``fastets-api`` folder is copied into the desktop application
image as ``backend/`` so the packaged app can start the service itself.
"""

import sys
from pathlib import Path

ROOT = Path(SPECPATH).parent.resolve()
sys.path.insert(0, str(ROOT))

datas = []

ICO = ROOT / "packaging" / "icon" / "FastETS.ico"
EXE_ICON = str(ICO) if sys.platform == "win32" and ICO.exists() else None

# A static ffmpeg so the app never depends on a system installation.
try:
    import imageio_ffmpeg

    ffmpeg_exe = imageio_ffmpeg.get_ffmpeg_exe()
    if Path(ffmpeg_exe).exists():
        datas.append((ffmpeg_exe, "fastets/bin"))
        print(f"[FastETS] bundling ffmpeg: {ffmpeg_exe}")
except Exception as exc:  # pragma: no cover - build environment dependent
    print(f"[FastETS] ffmpeg not bundled: {exc}")

# The Speex helper (ffmpeg 6+ has no libspeex encoder any more).
for helper_name in ("speexenc_raw", "speexenc_raw.exe"):
    helper = ROOT / "fastets" / "bin" / helper_name
    if helper.exists():
        datas.append((str(helper), "fastets/bin"))
        print(f"[FastETS] bundling speex helper: {helper}")
        break
else:
    print("[FastETS] speex helper missing - run packaging/native/build_speex.sh")

hiddenimports = [
    "webview",
    "requests",
    "urllib3",
    "pyzipper",
    "Crypto",
    "Cryptodome",
    "edge_tts",
    "aiohttp",
]

a = Analysis(
    [str(ROOT / "run_api.py")],
    pathex=[str(ROOT)],
    binaries=[],
    datas=datas,
    hiddenimports=hiddenimports,
    hookspath=[],
    hooksconfig={},
    runtime_hooks=[],
    excludes=[
        "tkinter",
        "matplotlib",
        "numpy.testing",
        "pytest",
        "IPython",
    ],
    win_no_prefer_redirects=False,
    win_private_assemblies=False,
    cipher=None,
    noarchive=False,
)

pyz = PYZ(a.pure, a.zipped_data, cipher=None)

exe = EXE(
    pyz,
    a.scripts,
    [],
    exclude_binaries=True,
    name="fastets-api",
    debug=False,
    bootloader_ignore_signals=False,
    strip=False,
    upx=False,
    console=False,
    disable_windowed_traceback=False,
    argv_emulation=False,
    target_arch=None,
    codesign_identity=None,
    entitlements_file=None,
    icon=EXE_ICON,
)

coll = COLLECT(
    exe,
    a.binaries,
    a.zipfiles,
    a.datas,
    strip=False,
    upx=False,
    upx_exclude=[],
    name="fastets-api",
)

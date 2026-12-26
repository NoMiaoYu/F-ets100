"""Free local voice cloning with Coqui XTTS v2.

XTTS clones at synthesis time from a short reference recording, so there is
no paid API and no training step.  The model is downloaded from inside the
app (about 1.8 GB) and runs on the local machine, on the GPU when one is
available.  The model license is the Coqui Public Model License
(non-commercial); this project is a study tool.
"""

from __future__ import annotations

import os
import tempfile
from pathlib import Path
from typing import Any, Dict, Optional

from .. import config
from . import xtts_manager
from .base import CloneResult, ProviderError, TTSResult, VoiceProvider


class LocalXTTSProvider(VoiceProvider):
    name = "local_xtts"
    supports_clone = True
    supports_voice_list = False

    def __init__(self, voice: str = "en", logger=None) -> None:
        super().__init__(logger=logger)
        self.voice = voice or "en"

    def _sample(self, voice_id: str) -> Path:
        voices = config.voice_dir()
        preferred = "sample_zh.mp3" if voice_id == "zh" else "sample_en.mp3"
        candidate = voices / preferred
        if candidate.exists() and candidate.stat().st_size > 0:
            return candidate
        for name in ("sample_en.mp3", "sample_zh.mp3"):
            other = voices / name
            if other.exists() and other.stat().st_size > 0:
                return other
        raise ProviderError("还没有导入声音样本，请先在「声音」页导入中文或英文样本")

    def _run(
        self, model: Any, text: str, sample: Path, voice_id: str, speed: float
    ) -> bytes:
        fd, name = tempfile.mkstemp(suffix=".wav")
        os.close(fd)
        out = Path(name)
        try:
            model.tts_to_file(
                text=text,
                speaker_wav=str(sample),
                language="zh-cn" if voice_id == "zh" else "en",
                file_path=str(out),
                speed=float(speed or 1.0),
            )
            return out.read_bytes()
        finally:
            out.unlink(missing_ok=True)

    def synthesize(
        self,
        text: str,
        voice_id: str = "",
        speed: float = 1.0,
        pitch: int = 0,
        language: str = "auto",
    ) -> TTSResult:
        if not text.strip():
            raise ProviderError("待合成文本为空")
        voice = voice_id or self.voice
        sample = self._sample(voice)
        try:
            model = xtts_manager.load_model()
        except Exception as exc:  # noqa: BLE001 - surfaced to the UI
            raise ProviderError(str(exc)) from exc
        try:
            audio = self._run(model, text, sample, voice, speed)
        except Exception as exc:  # noqa: BLE001
            if xtts_manager.current_device() != "cuda":
                raise ProviderError(f"XTTS 合成失败: {exc}") from exc
            self._info("GPU 推理失败，回退到 CPU 重试：%s", exc)
            xtts_manager.force_cpu()
            try:
                audio = self._run(xtts_manager.load_model(), text, sample, voice, speed)
            except Exception as retry:  # noqa: BLE001
                raise ProviderError(f"XTTS 合成失败（已回退 CPU）: {retry}") from retry
        if not audio:
            raise ProviderError("XTTS 返回了空音频")
        return TTSResult(
            audio=audio,
            voice_id=voice,
            provider=self.name,
            audio_format="wav",
        )

    def clone(
        self,
        sample_path: Path,
        voice_name: str,
        prompt_path: Optional[Path] = None,
        prompt_text: str = "",
    ) -> CloneResult:
        # XTTS is zero-shot: the reference is used at synthesis time.
        return CloneResult(
            voice_id=voice_name or "en",
            provider=self.name,
            detail={"mode": "zero-shot"},
        )

    def health_check(self) -> Dict[str, Any]:
        voices = config.voice_dir()
        has_sample = any(
            (voices / name).exists() and (voices / name).stat().st_size > 0
            for name in ("sample_zh.mp3", "sample_en.mp3")
        )
        if not has_sample:
            return {
                "provider": self.name,
                "ok": False,
                "message": "还没有导入声音样本，请先在「声音」页导入中文或英文样本",
            }
        info = xtts_manager.status()
        if not info["dependency"]["installed"]:
            return {
                "provider": self.name,
                "ok": False,
                "message": "未安装 Coqui TTS，可在「声音」页点「安装依赖」",
            }
        if not info["model_present"]:
            return {
                "provider": self.name,
                "ok": False,
                "message": "尚未下载 XTTS v2 模型（约 1.8 GB），可在「声音」页点「下载模型」",
            }
        device = "GPU" if info["device"] == "cuda" else "CPU"
        return {
            "provider": self.name,
            "ok": True,
            "message": f"本地 XTTS v2（{device}）",
        }

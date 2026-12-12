"""The Python side of the pywebview bridge.

Every method here is callable from JavaScript as
``window.pywebview.api.<method>(...)`` and must return JSON serialisable data.
"""

from __future__ import annotations

import base64
import binascii
import json
import os
import threading
import time
from pathlib import Path
from typing import Any, Dict, List, Optional

from .. import config
from ..core import completer as completer_mod
from ..core.completer import CancelledError
from ..core.ets_api import EtsApiError
from ..core.session import Session
from ..jobs.runner import JobRunner
from ..voice import ProviderError, build_provider, resolve_voice_id, xtts_manager

# How long the run waits for the user to pick one of the sample answers
# before it continues with the first one.
CHOICE_TIMEOUT_SECONDS = 180

# Texts the user has to read for the voice clone. The English prompt is what
# MiniMax uses as `clone_prompt.prompt_audio` so the cloned voice keeps a
# natural English timbre.
CLONE_SAMPLE_ZH = (
    "同学们好，今天我要用一段中文来录制我的声音样本。"
    "请大家把这句话完整地朗读一遍，注意发音要清晰，语速保持自然。"
    "这段录音将用于训练一个只属于我自己的声音模型。"
)
CLONE_SAMPLE_EN = (
    "Good morning everyone. Today I am going to read a short English passage "
    "so that my voice model can learn my pronunciation, rhythm and intonation. "
    "Please listen carefully and speak at a natural pace."
)

CHANGYAN_LOGIN_URL = (
    "https://pass.changyan.com/login?nextpage=aHR0cHM6Ly93d3cuZXRzMTAwLmNvbS9sb2dpbkNoZWNrLmh0bWw="
    "&customConfig=e2hpZGRlbl9tb2R1bGU6ICJoZWFkZXIsdGFpbCxsb2dpbkJ5VmVyaWZ5Q29kZSxyZWdpc3Rlcixsb2dpbkJ5VGhpcmRMb2dpbiIscHJvZHVjdF9hcHBrZXk6InFpbmdkYW9fZXRzIiwibmVlZFRpY2tldCI6InRydWUiLCJsb2dpbl9ub3RBdXRvIjoidHJ1ZSJ9"
    "&from=ew&appId=pass6port18"
)

CHANGYAN_HOOK_JS = r"""
(function () {
  if (window.__fastetsInstalled) { return true; }
  window.__fastetsInstalled = true;
  function hook() {
    if (!window.$ || !window.jQuery) { window.setTimeout(hook, 250); return; }
    $(document).ajaxComplete(function (event, xhr, settings) {
      if (!settings || !settings.url) { return; }
      if (settings.url.indexOf('/login/checkLogin') === -1) { return; }
      try {
        var body = JSON.parse(xhr.responseText);
        if (body.Code !== 0) { return; }
        var data = (typeof body.Data === 'string') ? JSON.parse(body.Data) : body.Data;
        if (data && data.uid) {
          window.__fastetsLoginResult = {
            uid: String(data.uid),
            captchaResult: String(data.captchaResult || '')
          };
        }
      } catch (err) {}
    });
  }
  hook();
  return true;
})();
"""


def _answer_overlay_payload(paper: Dict[str, Any], title: str = "") -> Dict[str, Any]:
    """Only the fields the in-client overlay needs - no token or account data."""
    sections: List[Dict[str, Any]] = []
    total = 0
    for section in (paper or {}).get("sections") or []:
        questions: List[Dict[str, Any]] = []
        for question in section.get("questions") or []:
            candidates = [
                str(item) for item in (question.get("answer_candidates") or []) if str(item).strip()
            ]
            answers = [
                str(item) for item in (question.get("answers") or []) if str(item).strip()
            ]
            sentences = [
                str(item) for item in (question.get("sentences") or []) if str(item).strip()
            ]
            if question.get("record_per_segment") and sentences:
                texts = sentences
                label = "逐段朗读"
                alternatives: List[str] = []
            elif candidates:
                texts = [candidates[0]]
                label = "答案"
                alternatives = candidates[1:]
            elif answers:
                texts = [answers[0]]
                label = "答案"
                alternatives = answers[1:]
            else:
                text = str(question.get("read_text") or "").strip()
                texts = [text] if text else []
                label = "朗读文本"
                alternatives = []
            questions.append(
                {
                    "order": question.get("order") or 0,
                    "kind": str(question.get("kind") or ""),
                    "prompt": str(question.get("question_text") or "").strip(),
                    "label": label,
                    "texts": texts,
                    "alts": alternatives[:30],
                    "alts_total": len(alternatives),
                }
            )
            total += 1
        if questions:
            sections.append(
                {
                    "group": str(section.get("group_name") or ""),
                    "type": str(section.get("structure_type") or ""),
                    "questions": questions,
                }
            )
    return {
        "title": title or str((paper or {}).get("name") or "FastETS 答案"),
        "sections": sections,
        "total": total,
    }


def _answer_overlay_js(payload: Dict[str, Any]) -> str:
    data = json.dumps(payload, ensure_ascii=True).replace("\u2028", "\\u2028").replace("\u2029", "\\u2029")
    template = r"""
(function () {
  const data = __DATA__;
  const HOST_ID = 'fastets-answer-overlay';
  const old = document.getElementById(HOST_ID);
  if (old) { old.remove(); }

  const host = document.createElement('div');
  host.id = HOST_ID;
  host.style.cssText = [
    'position:fixed', 'top:72px', 'right:18px',
    'width:min(390px, calc(100vw - 36px))', 'max-height:72vh',
    'z-index:2147483647', 'font-family:-apple-system,BlinkMacSystemFont,"Segoe UI","Microsoft YaHei",sans-serif',
    'color:#e8eefc'
  ].join(';');
  const root = host.attachShadow ? host.attachShadow({mode: 'open'}) : host;
  const css = document.createElement('style');
  css.textContent = `
    :host { all: initial; }
    * { box-sizing: border-box; }
    .panel { display:flex; flex-direction:column; max-height:72vh; overflow:hidden;
      background:rgba(16,23,38,.96); border:1px solid rgba(110,150,245,.38);
      border-radius:14px; box-shadow:0 20px 55px rgba(0,0,0,.52); }
    .head { display:flex; align-items:center; gap:7px; padding:9px 11px;
      background:linear-gradient(135deg, rgba(48,92,200,.85), rgba(25,48,100,.9));
      cursor:move; user-select:none; touch-action:none; }
    .title { flex:1; min-width:0; font-size:13px; font-weight:700; overflow:hidden;
      text-overflow:ellipsis; white-space:nowrap; }
    .badge { font-size:10.5px; padding:2px 7px; border-radius:999px;
      background:rgba(135,240,176,.16); color:#8ff0b0; border:1px solid rgba(135,240,176,.32); }
    button { font:inherit; font-size:11.5px; color:#dbe7ff; cursor:pointer;
      background:rgba(255,255,255,.10); border:1px solid rgba(255,255,255,.18);
      border-radius:7px; padding:3px 7px; white-space:nowrap; }
    button:hover { background:rgba(255,255,255,.20); }
    .status { display:none; padding:5px 11px; font-size:11.5px; color:#ffd48a;
      background:rgba(255,190,80,.10); border-bottom:1px solid rgba(255,190,80,.18); }
    .body { overflow:auto; padding:7px 10px 11px; }
    details { border-top:1px solid rgba(140,170,230,.16); padding:5px 0; }
    details:first-child { border-top:0; }
    summary { cursor:pointer; color:#cdddff; font-size:12px; font-weight:650;
      padding:3px 0; user-select:none; }
    summary:hover { color:#fff; }
    .q { padding:7px 0 8px 8px; border-left:2px solid rgba(110,150,245,.30); margin:5px 0 0 2px; }
    .qhead { font-size:10.5px; color:#93a7c8; margin-bottom:3px; }
    .qt { font-size:11.5px; color:#c2d0e6; line-height:1.5; margin:2px 0 5px;
      white-space:pre-wrap; word-break:break-word; }
    .a { font-size:13px; color:#8ff0b0; line-height:1.58; margin:2px 0;
      white-space:pre-wrap; word-break:break-word; }
    .alt { margin-top:5px; }
    .alt summary { font-size:10.5px; color:#93a7c8; }
    .alt p { font-size:11.5px; color:#bdcce2; line-height:1.5; margin:3px 0;
      white-space:pre-wrap; word-break:break-word; }
    .row { display:flex; align-items:center; gap:6px; margin-top:5px; }
    .foot { padding:7px 11px; border-top:1px solid rgba(140,170,230,.16);
      font-size:10.5px; color:#8798b5; }
  `;
  root.appendChild(css);

  const panel = document.createElement('div');
  panel.className = 'panel';
  const head = document.createElement('div');
  head.className = 'head';
  const title = document.createElement('div');
  title.className = 'title';
  title.textContent = data.title;
  const badge = document.createElement('span');
  badge.className = 'badge';
  badge.textContent = data.total + ' 题';
  head.appendChild(title);
  head.appendChild(badge);
  panel.appendChild(head);

  const status = document.createElement('div');
  status.className = 'status';
  panel.appendChild(status);
  let statusTimer = null;
  function say(text) {
    status.textContent = text;
    status.style.display = 'block';
    if (statusTimer) { clearTimeout(statusTimer); }
    statusTimer = setTimeout(function () { status.style.display = 'none'; }, 3600);
  }

  function button(label, onClick) {
    const item = document.createElement('button');
    item.type = 'button';
    item.textContent = label;
    item.addEventListener('click', function (event) {
      event.stopPropagation();
      onClick();
    });
    return item;
  }

  function fastForward() {
    const medias = Array.from(document.querySelectorAll('audio,video'));
    const active = medias.find(function (m) { return !m.paused; })
      || medias.find(function (m) { return m.currentTime > 0; })
      || medias[0];
    if (!active) { return '没有找到可快进的音频，请用客户端自己的进度条'; }
    try {
      if (Number.isFinite(active.duration) && active.duration > 0) {
        active.currentTime = Math.max(0, active.duration - 0.2);
      } else {
        active.currentTime = (active.currentTime || 0) + 15;
      }
      const playing = active.play();
      if (playing && playing.catch) { playing.catch(function () {}); }
      return '已快进当前音频';
    } catch (err) {
      return '快进失败：' + err;
    }
  }

  function trySkip() {
    const words = ['跳过', 'skip', 'Skip', '下一步', '下一题', '继续'];
    const nodes = Array.from(document.querySelectorAll('button,[role="button"]'));
    const target = nodes.find(function (el) {
      if (el.disabled || el.offsetParent === null) { return false; }
      const text = (el.textContent || '').replace(/\s+/g, ' ').trim();
      if (!text || text.length > 16) { return false; }
      return words.some(function (word) {
        return text === word || (text.indexOf(word) >= 0 && text.length <= 10);
      });
    });
    if (!target) { return '没有找到“跳过/下一步”按钮'; }
    target.click();
    return '已点击：' + (target.textContent || '').trim();
  }

  head.appendChild(button('快进', function () { say(fastForward()); }));
  head.appendChild(button('尝试跳过', function () { say(trySkip()); }));
  const collapse = button('收起', function () {
    const hidden = body.style.display === 'none';
    body.style.display = hidden ? 'block' : 'none';
    foot.style.display = hidden ? 'block' : 'none';
    collapse.textContent = hidden ? '收起' : '展开';
  });
  head.appendChild(collapse);
  head.appendChild(button('×', function () { host.remove(); }));

  const body = document.createElement('div');
  body.className = 'body';
  data.sections.forEach(function (section, index) {
    const details = document.createElement('details');
    if (index === 0) { details.open = true; }
    const summary = document.createElement('summary');
    summary.textContent = (section.group || '未命名大题') + ' · ' + (section.type || '') + ' · ' + section.questions.length + ' 题';
    details.appendChild(summary);
    section.questions.forEach(function (question) {
      const box = document.createElement('div');
      box.className = 'q';
      const qhead = document.createElement('div');
      qhead.className = 'qhead';
      qhead.textContent = '第 ' + question.order + ' 题 · ' + (question.kind || '') + ' · ' + question.label;
      box.appendChild(qhead);
      if (question.prompt) {
        const prompt = document.createElement('div');
        prompt.className = 'qt';
        prompt.textContent = question.prompt;
        box.appendChild(prompt);
      }
      question.texts.forEach(function (text, textIndex) {
        const line = document.createElement('div');
        line.className = 'a';
        line.textContent = question.texts.length > 1 ? (textIndex + 1) + '. ' + text : text;
        box.appendChild(line);
      });
      const row = document.createElement('div');
      row.className = 'row';
      row.appendChild(button('复制', function () {
        const text = question.texts.join('\n');
        if (!text) { say('这道题没有可复制的文本'); return; }
        if (navigator.clipboard && navigator.clipboard.writeText) {
          navigator.clipboard.writeText(text).then(function () { say('已复制'); }).catch(function () { say('复制失败，请手动选择'); });
        } else {
          say('当前环境不支持一键复制');
        }
      }));
      box.appendChild(row);
      if (question.alts_total > 0) {
        const alts = document.createElement('details');
        alts.className = 'alt';
        const altSummary = document.createElement('summary');
        altSummary.textContent = '全部 ' + (question.alts_total + 1) + ' 份备选答案';
        alts.appendChild(altSummary);
        question.alts.forEach(function (text) {
          const line = document.createElement('p');
          line.textContent = text;
          alts.appendChild(line);
        });
        if (question.alts_total > question.alts.length) {
          const more = document.createElement('p');
          more.textContent = '……还有 ' + (question.alts_total - question.alts.length) + ' 份，可在 FastETS 里查看';
          alts.appendChild(more);
        }
        box.appendChild(alts);
      }
      details.appendChild(box);
    });
    body.appendChild(details);
  });
  panel.appendChild(body);

  const foot = document.createElement('div');
  foot.className = 'foot';
  foot.textContent = 'FastETS · 只展示答案，不会在客户端自动提交';
  panel.appendChild(foot);

  // Drag the panel by its header.
  let drag = null;
  head.addEventListener('pointerdown', function (event) {
    if (event.target.closest('button')) { return; }
    const rect = host.getBoundingClientRect();
    drag = { x: event.clientX, y: event.clientY, left: rect.left, top: rect.top };
    host.style.right = 'auto';
    host.style.left = rect.left + 'px';
    host.style.top = rect.top + 'px';
    if (head.setPointerCapture) { head.setPointerCapture(event.pointerId); }
    event.preventDefault();
  });
  head.addEventListener('pointermove', function (event) {
    if (!drag) { return; }
    const left = Math.max(4, Math.min(window.innerWidth - 80, drag.left + event.clientX - drag.x));
    const top = Math.max(4, Math.min(window.innerHeight - 60, drag.top + event.clientY - drag.y));
    host.style.left = left + 'px';
    host.style.top = top + 'px';
  });
  head.addEventListener('pointerup', function () { drag = null; });

  root.appendChild(panel);
  document.documentElement.appendChild(host);
  return JSON.stringify({ ok: true, total: data.total });
})()
"""
    return template.replace("__DATA__", data)


def _friendly_credential_note(note: str) -> str:
    """Turn the technical credential error into something the user can act on.

    The log keeps the ASCII error code (that is what a bug report needs), the
    interface gets a sentence that says what to do.
    """
    text = (note or "").strip()
    if not text:
        return ""
    if "-25293" in text or "another build" in text:
        return "钥匙串里的密码属于旧版本程序（程序文件被替换过），请重新登录一次以重建。"
    if "timed out" in text:
        return "读取钥匙串超时，请重新登录一次。"
    if "keychain password file missing" in text:
        return "钥匙串密码文件丢失，请重新登录一次。"
    return text


class FastETSApi:
    """API object exposed to the web view."""

    def __init__(self, logger=None, window=None) -> None:
        self._log = logger
        self.session = Session(logger=logger)
        self.runner = JobRunner(logger=logger)
        self._window = window
        self._pending_accounts: List[Dict[str, Any]] = []
        self._changyan_window = None
        self._changyan_result: Optional[Dict[str, str]] = None
        self._changyan_started_at = 0.0
        self._lock = threading.Lock()
        self._choose_lock = threading.Lock()
        self._choose_request: Optional[Dict[str, Any]] = None
        self._choose_event: Optional[threading.Event] = None
        self._choose_choice: Optional[str] = None

    # -- helpers -------------------------------------------------------------

    def _completer(self, progress=None) -> completer_mod.Completer:
        return completer_mod.Completer(
            self.session,
            settings=config.load_settings(),
            logger=self._log,
            progress=progress,
            chooser=self._ask_user_choice,
            cancel_event=self.runner.cancel_event,
        )

    def _set_window(self, window) -> None:
        self._window = window

    # -- manual answer choice -------------------------------------------------

    def _ask_user_choice(self, request: Dict[str, Any]) -> str:
        """Ask the user which of the sample answers should be read.

        The run waits on a worker thread while the UI shows the options; if
        nobody answers in time the first option is used so the run keeps
        going.
        """
        key = str(request.get("key") or "")
        options = [str(item) for item in (request.get("options") or [])]
        label = str(request.get("label") or "")
        if not options:
            return ""

        with self._choose_lock:
            event = threading.Event()
            self._choose_event = event
            self._choose_request = {"key": key, "label": label, "options": options}
            self._choose_choice = None

        self.runner.progress(
            {
                "stage": "choose",
                "message": f"请选择要朗读的示例答案：{label}",
                "choose": {
                    "key": key,
                    "label": label,
                    "options": options,
                },
            }
        )
        answered = event.wait(timeout=CHOICE_TIMEOUT_SECONDS)
        with self._choose_lock:
            choice = self._choose_choice
            self._choose_event = None
            self._choose_request = None
            self._choose_choice = None
        if self.runner.cancel_event.is_set():
            # The run was stopped while we were waiting for the user.
            raise CancelledError("任务已被用户取消")
        if not answered or choice is None:
            if self._log:
                self._log.info("选择答案超时，改用第一个示例答案: %s", label)
            return options[0]
        return choice

    def choose_answer(self, key: str, index: int) -> Dict[str, Any]:
        """Called by the UI when the user picked one of the sample answers."""
        with self._choose_lock:
            request = self._choose_request or {}
            event = self._choose_event
            if not request or event is None:
                return self._fail("当前没有等待选择的问题")
            if str(request.get("key") or "") != str(key or ""):
                return self._fail("选择请求已过期")
            options = list(request.get("options") or [])
            try:
                position = int(index)
            except (TypeError, ValueError):
                position = -1
            if position < 0 or position >= len(options):
                return self._fail("选项序号无效")
            self._choose_choice = options[position]
        event.set()
        return self._ok(chosen=self._choose_choice)

    def _ok(self, **extra: Any) -> Dict[str, Any]:
        payload = {"ok": True}
        payload.update(extra)
        return payload

    def _fail(self, message: str, **extra: Any) -> Dict[str, Any]:
        payload = {"ok": False, "message": str(message)}
        payload.update(extra)
        return payload

    # -- bootstrap -----------------------------------------------------------

    def boot(self) -> Dict[str, Any]:
        """Called once when the UI loads."""
        settings = config.load_settings()
        return self._ok(
            version=__import__("fastets").__version__,
            disclaimer_required=not config.disclaimer_accepted(),
            disclaimer_text=config.DISCLAIMER_TEXT,
            disclaimer_title=config.DISCLAIMER_TITLE,
            logged_in=self.session.is_logged_in,
            phone=self.session.phone,
            account=self.session._read("selected_ecard_name", ""),
            grade=self.session._read("selected_ecard_grade", ""),
            device_code=self.session.device_code,
            settings=settings,
            provider_names={
                "minimax": "MiniMax 声音克隆 + T2A",
                "openai_compat": "OpenAI 兼容接口",
                "local_xtts": "本地 XTTS v2（免费克隆）",
                "edge": "Microsoft Edge TTS（免密钥）",
            },
        )

    def accept_disclaimer(self) -> Dict[str, Any]:
        config.accept_disclaimer()
        return self._ok()

    def reopen_disclaimer(self) -> Dict[str, Any]:
        config.reset_disclaimer()
        return self._ok()

    # -- settings ------------------------------------------------------------

    def get_settings(self) -> Dict[str, Any]:
        return self._ok(settings=config.load_settings())

    def save_settings(self, settings: Dict[str, Any]) -> Dict[str, Any]:
        saved = config.save_settings(settings or {})
        self.session.set_protocol(str(saved.get("protocol") or self.session.protocol))
        return self._ok(settings=saved)

    # -- authentication ------------------------------------------------------

    def login(
        self, phone: str, password: str, remember_password: bool = True
    ) -> Dict[str, Any]:
        """Log in. Returns the usable accounts when more than one exists."""
        try:
            result = self.session.authenticate(phone, password, remember_password)
        except EtsApiError as exc:
            return self._fail(exc)
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        usable = result.get("usable") or []
        if not usable:
            return self._fail(
                "该账号下没有可用年级/班级（E卡可能已过期），请先在官方 App 续费或激活"
            )
        if len(usable) == 1:
            activated = self.session.activate_account(usable[0])
            return self._ok(
                account=activated["account"].get("name", ""),
                grade=activated["account"].get("grade", ""),
            )
        return self._ok(need_account=True, accounts=usable)

    def select_account(self, account_id: str) -> Dict[str, Any]:
        """Activate one of the E-cards returned by :meth:`login`."""
        try:
            usable = getattr(self.session, "_usable_accounts", [])
            chosen = next(
                (a for a in usable if a.get("id") == account_id or a.get("parent_id") == account_id),
                None,
            )
            if chosen is None:
                return self._fail("账号不存在")
            activated = self.session.activate_account(chosen)
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        return self._ok(
            account=activated["account"].get("name", ""),
            grade=activated["account"].get("grade", ""),
        )

    def logout(self) -> Dict[str, Any]:
        self.session.clear()
        return self._ok()

    def credential_status(self) -> Dict[str, Any]:
        """Where the account and the password are kept."""
        try:
            store = self.session.credential_store
            stored = bool(store.load().get("password"))
            note = _friendly_credential_note(store.last_error)
            return self._ok(
                backend=store.backend_name,
                stored=stored,
                note=note,
            )
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)

    def import_token(self, token: str) -> Dict[str, Any]:
        try:
            result = self.session.import_token(token.strip())
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        return self._ok(account=result["account"].get("name", ""))

    def export_token(self) -> Dict[str, Any]:
        """Hand the current token to the local UI for the mobile app."""
        token = self.session.token
        if not token:
            return self._fail("尚未登录")
        return self._ok(token=token)

    def ets_client_status(self) -> Dict[str, Any]:
        """Check whether the official client exposes its debug port."""
        from ..core import ets_cdp

        try:
            status = ets_cdp.client_status()
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        return self._ok(**status)

    def launch_ets_client(self, path: str = "") -> Dict[str, Any]:
        """Start ETSShell.exe and wait until its page is reachable."""
        from ..core import ets_cdp

        preferred = str(path or "").strip()
        if preferred:
            config.save_settings({"ets_client_path": preferred})
        else:
            preferred = str(config.load_settings().get("ets_client_path") or "")
        try:
            status = ets_cdp.launch_ets(preferred=preferred or None)
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        return self._ok(**status)

    def import_token_from_client(self, path: str = "") -> Dict[str, Any]:
        """Reuse the already logged-in session of the official client."""
        from ..core import ets_cdp

        preferred = str(path or "").strip()
        if preferred:
            config.save_settings({"ets_client_path": preferred})
        else:
            preferred = str(config.load_settings().get("ets_client_path") or "")

        status = ets_cdp.client_status()
        if not status.get("running"):
            return self._fail(
                "没有连接上 E听说 的答题页面，请先点“启动 E听说”并登录"
            )
        try:
            info = ets_cdp.read_client_session(preferred=preferred or None)
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)

        token = str(info.get("token") or "")
        try:
            result = self.session.import_token(
                token,
                preferred_id=str(info.get("ecard_id") or ""),
                preferred_parent_id=str(info.get("parent_id") or ""),
            )
        except Exception as exc:  # noqa: BLE001
            return self._fail(f"读取到 Token，但导入失败：{exc}")

        account = result.get("account") or {}
        return self._ok(
            account=account.get("name", ""),
            grade=account.get("grade", ""),
            source=info.get("source", ""),
        )

    def inject_answers(self, paper: Dict[str, Any], title: str = "") -> Dict[str, Any]:
        """Show the parsed answers inside the official ETS page."""
        from ..core import ets_cdp

        status = ets_cdp.client_status()
        if not status.get("running"):
            return self._fail("请先启动 E听说 并进入首页，再显示答案")
        payload = _answer_overlay_payload(paper, title)
        if not payload["total"]:
            return self._fail("没有可显示的题目，请先解析作业")
        try:
            ets_cdp.evaluate_js(_answer_overlay_js(payload))
        except Exception as exc:  # noqa: BLE001
            return self._fail(f"显示到 E听说 失败：{exc}")
        return self._ok(total=payload["total"], title=payload["title"])

    # -- changyan (畅言) web login -------------------------------------------

    def changyan_login_start(self) -> Dict[str, Any]:
        try:
            import webview
        except ImportError:
            return self._fail("pywebview 未安装")
        if self._changyan_window is not None:
            try:
                self._changyan_window.destroy()
            except Exception:
                pass
        self._changyan_result = None
        self._changyan_started_at = time.time()
        try:
            window = webview.create_window(
                "畅言登录 · FastETS",
                url=CHANGYAN_LOGIN_URL,
                width=980,
                height=760,
                resizable=True,
            )
        except Exception as exc:  # noqa: BLE001
            return self._fail(f"无法打开登录窗口: {exc}")
        self._changyan_window = window

        def on_loaded() -> None:
            try:
                window.evaluate_js(CHANGYAN_HOOK_JS)
            except Exception:
                pass

        window.events.loaded += on_loaded
        return self._ok()

    def changyan_login_poll(self) -> Dict[str, Any]:
        """Check whether the passport login produced a token."""
        if self._changyan_result:
            return self._ok(result=self._changyan_result)
        window = self._changyan_window
        if window is None:
            return self._fail("登录窗口未打开")
        try:
            raw = window.evaluate_js("window.__fastetsLoginResult ? JSON.stringify(window.__fastetsLoginResult) : null")
        except Exception:
            raw = None
        if not raw:
            if time.time() - self._changyan_started_at > 300:
                return self._fail("登录超时")
            return self._ok(pending=True)
        try:
            data = json.loads(raw)
        except (TypeError, ValueError):
            return self._ok(pending=True)
        self._changyan_result = {
            "uid": str(data.get("uid", "")),
            "captchaResult": str(data.get("captchaResult", "")),
        }
        try:
            result = self.session.login_with_changyan(
                self._changyan_result["uid"],
                self._changyan_result["captchaResult"],
            )
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        try:
            window.destroy()
        except Exception:
            pass
        self._changyan_window = None
        usable = result.get("usable") or []
        if usable and not result.get("account"):
            return self._ok(result=self._changyan_result, need_account=True, accounts=usable)
        return self._ok(result=self._changyan_result, logged_in=True)

    # -- homework ------------------------------------------------------------

    def list_homework(self, status: str = "1") -> Dict[str, Any]:
        """List assignments. ``status`` may be ``all`` to merge every state."""
        try:
            completer = self._completer()
            if status == "all":
                result = completer.list_all_homework()
            elif status == "1":
                result = completer.list_all_pending()
            else:
                result = completer.list_homework(status)
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        return self._ok(result=result)

    def load_paper(self, homework: Dict[str, Any]) -> Dict[str, Any]:
        try:
            completer = self._completer()
            paper = completer.load_paper(homework)
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        return self._ok(paper=paper.to_dict())

    def start_complete(
        self,
        homeworks: List[Dict[str, Any]],
        dry_run: Optional[bool] = None,
        redo: bool = False,
    ) -> Dict[str, Any]:
        if not homeworks:
            return self._fail("请先选择要完成的作业")
        settings = config.load_settings()
        if dry_run is None:
            dry_run = bool(settings.get("dry_run", True))

        def run() -> Dict[str, Any]:
            # The completer is created inside the worker so it gets the cancel
            # flag of *this* job - the runner replaces the flag on every start.
            completer = self._completer(progress=self.runner.progress)
            reports: List[Dict[str, Any]] = []
            for homework in homeworks:
                self.runner.log(
                    f"{'重做' if redo else '开始处理'}作业：{homework.get('name', '')}"
                )
                if redo:
                    report = completer.redo_homework(homework, dry_run=dry_run)
                else:
                    report = completer.complete_homework(homework, dry_run=dry_run)
                reports.append(report)
            return {"reports": reports, "mode": "redo" if redo else "complete"}

        try:
            job = self.runner.start(
                "redo" if redo else "complete",
                "重做作业" if redo else "完成作业",
                run,
            )
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        return self._ok(job_id=job.id)

    def stop_job(self) -> Dict[str, Any]:
        stopped = self.runner.stop()
        return self._ok(stopped=stopped)

    def poll_events(self, seq: int = 0) -> Dict[str, Any]:
        return self._ok(**self.runner.events_since(int(seq or 0)))

    # -- voice ---------------------------------------------------------------

    def voice_samples(self) -> Dict[str, Any]:
        return self._ok(
            zh=CLONE_SAMPLE_ZH,
            en=CLONE_SAMPLE_EN,
            zh_path=str(config.voice_dir() / "sample_zh"),
            en_path=str(config.voice_dir() / "sample_en"),
        )

    def save_recording(self, data_b64: str, kind: str) -> Dict[str, Any]:
        """Persist an imported audio file as the voice clone sample.

        The sample is converted to a 16 kHz mono mp3 (what every voice service
        accepts) and the result is probed so that the UI can show what was
        actually imported - duration, format and loudness.
        """
        if kind not in ("zh", "en"):
            return self._fail("未知的样本类型")
        if not data_b64:
            return self._fail("没有收到音频数据，请重新导入文件")
        try:
            payload = base64.b64decode(data_b64, validate=False)
        except (binascii.Error, ValueError) as exc:
            return self._fail(f"音频数据解析失败: {exc}")
        if len(payload) < 1024:
            return self._fail(
                f"音频文件太小（{len(payload)} 字节），请导入一段完整的录音"
            )

        from ..core.audio import AudioTools

        tools = AudioTools(logger=self._log)
        raw = config.voice_dir() / f"sample_{kind}.input"
        raw.write_bytes(payload)
        try:
            info = tools.probe(raw)
        except Exception as exc:  # noqa: BLE001
            return self._fail(f"无法检查音频文件: {exc}")
        if not info.get("duration_ms"):
            return self._fail(
                "无法识别这个音频文件（ffmpeg 解码失败）。"
                "请导入 mp3 / wav / m4a / flac 等常见格式。"
            )
        if info["duration_ms"] < 300:
            return self._fail(
                f"音频太短（{info['duration_ms'] / 1000:.2f} 秒），"
                "请录制至少 1 秒以上的完整朗读"
            )

        mp3 = config.voice_dir() / f"sample_{kind}.mp3"
        try:
            tools.to_mp3(raw, mp3)
        except Exception as exc:  # noqa: BLE001
            return self._fail(f"音频转码失败: {exc}")

        volume = tools.mean_volume_db(mp3)
        info["mean_volume_db"] = volume
        info["path"] = str(mp3)
        warning = ""
        if volume is not None and volume <= -45.0:
            warning = (
                f"这段录音几乎没有声音（平均音量 {volume:.1f} dB），"
                "克隆出来的音色会是空的，请重新录制"
            )
        return self._ok(path=str(mp3), info=info, warning=warning)

    def clone_voice(self) -> Dict[str, Any]:
        zh = config.voice_dir() / "sample_zh.mp3"
        en = config.voice_dir() / "sample_en.mp3"
        if not zh.exists() or zh.stat().st_size == 0:
            return self._fail("请先导入中文样本音频文件")
        completer = self._completer(progress=self.runner.progress)

        def run() -> Dict[str, Any]:
            return completer.clone_voice(
                zh,
                en if en.exists() and en.stat().st_size else None,
                CLONE_SAMPLE_EN,
                "FastETSVoice",
            )

        try:
            job = self.runner.start("clone", "克隆声音", run)
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        return self._ok(job_id=job.id)

    def test_tts(self, text: str = "") -> Dict[str, Any]:
        """Synthesize a short sample and hand the audio back to the browser."""
        settings = config.load_settings()
        content = text or "Hello, this is a test of the FastETS speech engine."
        try:
            provider = build_provider(settings, logger=self._log)
            voice_id = resolve_voice_id(settings, provider)
            result = provider.synthesize(
                content,
                voice_id=voice_id,
                speed=float(settings.get("tts_speed", 1.0) or 1.0),
                pitch=int(settings.get("tts_pitch", 0) or 0),
            )
        except (ProviderError, Exception) as exc:  # noqa: BLE001
            return self._fail(exc)
        return self._ok(
            audio=base64.b64encode(result.audio).decode("ascii"),
            mime="audio/mpeg",
            voice_id=voice_id,
        )

    def list_voices(self) -> Dict[str, Any]:
        settings = config.load_settings()
        try:
            provider = build_provider(settings, logger=self._log)
            return self._ok(voices=provider.list_voices())
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)

    # -- local XTTS model ----------------------------------------------------

    def xtts_status(self) -> Dict[str, Any]:
        return self._ok(**xtts_manager.status())

    def xtts_install(self) -> Dict[str, Any]:
        return self._ok(**xtts_manager.install_dependency())

    def xtts_download(self) -> Dict[str, Any]:
        return self._ok(**xtts_manager.download())

    def xtts_start(self) -> Dict[str, Any]:
        return self._ok(**xtts_manager.start())

    def xtts_stop(self) -> Dict[str, Any]:
        return self._ok(**xtts_manager.stop())

    def xtts_delete(self) -> Dict[str, Any]:
        return self._ok(**xtts_manager.delete())

    def check_environment(self) -> Dict[str, Any]:
        """Verify ffmpeg, the Speex encoder and the configured voice provider."""
        from ..core.audio import AudioTools, resolve_ffmpeg

        result: Dict[str, Any] = {"ok": True, "ffmpeg": "", "provider": {}, "speex": {}}
        try:
            result["ffmpeg"] = resolve_ffmpeg(str(config.load_settings().get("ffmpeg_path") or ""))
        except Exception as exc:  # noqa: BLE001
            result["ok"] = False
            result["ffmpeg"] = str(exc)
        try:
            result["speex"] = AudioTools(logger=self._log).speex_status()
        except Exception as exc:  # noqa: BLE001
            result["speex"] = {"available": False, "method": "none", "message": str(exc)}
        try:
            provider = build_provider(config.load_settings(), logger=self._log)
            result["provider"] = provider.health_check()
        except Exception as exc:  # noqa: BLE001
            result["ok"] = False
            result["provider"] = {"ok": False, "message": str(exc)}
        return self._ok(**result)

    def open_path(self, path: str) -> Dict[str, Any]:
        target = Path(path)
        if not target.exists():
            return self._fail("路径不存在")
        try:
            if os.name == "nt":
                os.startfile(str(target))  # type: ignore[attr-defined]
            elif os.uname().sysname == "Darwin":
                os.system(f'open "{target}"')
            else:
                os.system(f'xdg-open "{target}"')
        except Exception as exc:  # noqa: BLE001
            return self._fail(exc)
        return self._ok()

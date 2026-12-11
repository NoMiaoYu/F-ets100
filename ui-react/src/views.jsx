import { useEffect, useMemo, useState } from "react";
import {
  Button,
  Checkbox,
  Glass,
  Input,
  Progress,
  SegmentedControl,
  Select,
  Slider,
  Stepper,
  Switch,
  useSidebar,
} from "glisse";
import { call, isAndroid } from "./bridge";
import {
  IconBolt,
  IconClipboard,
  IconEye,
  IconKey,
  IconPlay,
  IconRefresh,
  IconStop,
} from "./icons";

function Label({ children, hint }) {
  return (
    <div className="field-label">
      <span>{children}</span>
      {hint ? <span className="field-hint">{hint}</span> : null}
    </div>
  );
}

/* ------------------------------------------------------------------ account */
export function AccountView({
  settings,
  logged,
  account,
  deviceCode,
  providerNames,
  onLogged,
  onAccounts,
  toast,
  addLog,
}) {
  const [phone, setPhone] = useState("");
  const [password, setPassword] = useState("");
  const [remember, setRemember] = useState(true);
  const [token, setToken] = useState("");
  const [etsPath, setEtsPath] = useState(settings.ets_client_path || "");
  const [busy, setBusy] = useState("");
  const [status, setStatus] = useState("");
  const [hint, setHint] = useState("");
  const android = isAndroid();

  useEffect(() => {
    setEtsPath(settings.ets_client_path || "");
  }, [settings.ets_client_path]);

  useEffect(() => {
    let alive = true;
    (async () => {
      const result = await call("credential_status");
      if (!alive) return;
      if (!result.ok) {
        setHint("账号与密码保存在系统凭据库中。");
        return;
      }
      setHint(
        result.stored
          ? `账号与密码保存在${result.backend}，只有 FastETS 能读取。`
          : result.note
          ? `账号与密码保存在${result.backend}，但需要重新登录一次：${result.note}`
          : `账号与密码保存在${result.backend}（尚未保存密码）。`
      );
    })();
    return () => {
      alive = false;
    };
  }, [logged]);

  const finish = (result) => {
    onLogged(result);
    setPassword("");
    addLog(`登录成功：${result.grade || ""} ${result.account || ""}`.trim());
  };

  const launchClient = async () => {
    setBusy("launch");
    setStatus("正在启动 E听说…首次启动可能需要十几秒");
    const result = await call("launch_ets_client", etsPath.trim());
    setBusy("");
    if (!result.ok) {
      setStatus(result.message);
      toast(result.message);
      return;
    }
    setStatus(
      result.launched
        ? "E听说已启动，请在客户端里登录并进入首页，然后回来读取 Token。"
        : "E听说已经在运行，可以直接读取 Token。"
    );
  };

  const importClient = async () => {
    setBusy("import");
    setStatus("正在从 E听说 读取登录态…");
    const result = await call("import_token_from_client", etsPath.trim());
    setBusy("");
    if (!result.ok) {
      setStatus(result.message);
      toast(result.message);
      return;
    }
    let expire = Number(result.expire || 0);
    if (expire > 1e12) expire = Math.floor(expire / 1000);
    setStatus(
      expire > 1e9
        ? `已导入官方客户端登录态（有效期至 ${new Date(
            expire * 1000
          ).toLocaleDateString()}），没有读取密码。`
        : "已导入官方客户端登录态，没有读取密码。"
    );
    if (result.expired) {
      toast("官方客户端的有效期已过，但服务端仍然接受了这个 Token");
    }
    finish(result);
  };

  const importToken = async () => {
    if (!token.trim()) {
      toast("请先粘贴 Token");
      return;
    }
    setBusy("token");
    const result = await call("import_token", token.trim());
    setBusy("");
    if (!result.ok) {
      toast(result.message);
      return;
    }
    finish(result);
  };

  const login = async () => {
    if (!phone.trim() || !password) {
      toast("请填写手机号与密码");
      return;
    }
    setBusy("phone");
    setStatus("登录中…");
    const result = await call("login", phone.trim(), password, remember);
    setBusy("");
    if (!result.ok) {
      setStatus("未登录");
      toast(result.message);
      return;
    }
    if (result.need_account) {
      onAccounts(result.accounts || []);
      return;
    }
    finish(result);
  };

  const logout = async () => {
    await call("logout");
    onLogged({ account: "", grade: "", loggedOut: true });
    addLog("已退出登录");
  };

  const copyDevice = async () => {
    try {
      await navigator.clipboard.writeText(deviceCode || "");
      toast("机器码已复制");
    } catch {
      toast("复制失败，请手动选择复制");
    }
  };

  return (
    <div className="page-inner">
      <Glass className="glass-card hero-card">
        <div className="hero-row">
          <div>
            <h2 className="hero-title">
              {logged ? `${account || "已登录"}` : "连接你的 E 听说账号"}
            </h2>
            <p className="hero-sub">
              {logged
                ? "已复用官方登录态。Token 只保存在本机，不会上传。"
                : android
                ? "用电脑版复制的 Token，或直接输入手机号密码登录。"
                : "推荐直接从官方客户端读取 Token，不需要输入密码。"}
            </p>
          </div>
          <div className={`status-pill ${logged ? "ok" : ""}`}>
            {logged ? "已登录" : "未登录"}
          </div>
        </div>
        {logged ? (
          <div className="hero-actions">
            <Button onClick={logout}>退出登录</Button>
            <Button
              variant="filled"
              onClick={async () => {
                const result = await call("export_token");
                if (!result.ok) {
                  toast(result.message);
                  return;
                }
                try {
                  await navigator.clipboard.writeText(result.token);
                  toast(
                    android
                      ? "Token 已复制"
                      : "Token 已复制，粘贴到手机 FastETS 即可快捷登录"
                  );
                } catch {
                  toast("复制失败，请重试");
                }
              }}
            >
              {android ? "复制 Token" : "复制 Token（手机用）"}
            </Button>
            <Button
              onClick={() => {
                try {
                  navigator.clipboard.writeText(deviceCode || "");
                  toast("机器码已复制");
                } catch {
                  toast("复制失败");
                }
              }}
            >
              复制机器码
            </Button>
          </div>
        ) : null}
      </Glass>

      {!android ? (
      <Glass className="glass-card">
        <h3 className="card-title">从官方客户端读取登录态（推荐）</h3>
        <p className="card-sub">
          在 E听说 里正常登录并进入首页，然后点“读取客户端 Token”。不会读取密码。
        </p>
        <Label hint="留空自动查找">ETSShell.exe 路径</Label>
        <Input
          aria-label="ETSShell 路径"
          value={etsPath}
          onValueChange={setEtsPath}
          placeholder="D:\\App-New\\Education\\ETS\\ETSShell.exe"
          clearable
        />
        <div className="row-actions">
          <Button
            loading={busy === "launch"}
            onClick={launchClient}
            icon={<IconBolt />}
          >
            启动 E听说
          </Button>
          <Button
            variant="filled"
            loading={busy === "import"}
            onClick={importClient}
            icon={<IconKey />}
          >
            读取客户端 Token
          </Button>
        </div>
        {status ? <p className="card-hint">{status}</p> : null}
      </Glass>
      ) : null}

      <div className="two-col">
        <Glass className="glass-card">
          <h3 className="card-title">Token 登录</h3>
          <p className="card-sub">从浏览器或官方客户端调试工具里复制的 Token。</p>
          <Input
            aria-label="Token"
            type="password"
            value={token}
            onValueChange={setToken}
            placeholder="eyJ0eXAiOiJKV1Qi..."
            clearable
          />
          <div className="row-actions">
            <Button loading={busy === "token"} onClick={importToken}>
              导入 Token
            </Button>
          </div>
        </Glass>

        <Glass className="glass-card">
          <h3 className="card-title">手机号与密码</h3>
          <p className="card-sub">可能触发设备绑定，优先使用上面的 Token 方式。</p>
          <div className="field-grid">
            <div>
              <Label>手机号</Label>
              <Input
                aria-label="手机号"
                value={phone}
                onValueChange={setPhone}
                placeholder="13800138000"
              />
            </div>
            <div>
              <Label>密码</Label>
              <Input
                aria-label="密码"
                type="password"
                value={password}
                onValueChange={setPassword}
                placeholder="••••••"
              />
            </div>
          </div>
          <div className="switch-row">
            <span>记住密码（保存在系统凭据库）</span>
            <Switch
              aria-label="记住密码"
              checked={remember}
              onCheckedChange={setRemember}
            />
          </div>
          <div className="row-actions">
            <Button loading={busy === "phone"} onClick={login}>
              登录
            </Button>
          </div>
          {hint ? <p className="card-hint">{hint}</p> : null}
        </Glass>
      </div>

      <Glass className="glass-card compact-card">
        <div className="device-row">
          <div>
            <div className="field-label">机器码</div>
            <code className="device-code">{deviceCode || "（登录后生成）"}</code>
          </div>
          <Button icon={<IconClipboard />} onClick={copyDevice}>
            复制
          </Button>
        </div>
      </Glass>
    </div>
  );
}

/* ----------------------------------------------------------------- homework */
const STATUS_ITEMS = [
  { value: "1", label: "未完成" },
  { value: "2", label: "已提交" },
  { value: "3", label: "已完成" },
  { value: "all", label: "全部" },
];

export function HomeworkView({
  settings,
  homeworks,
  selected,
  toggleSelect,
  refresh,
  statusFilter,
  setStatusFilter,
  parseSelected,
  injectSelected,
  startSelected,
  stop,
  redoOne,
  progress,
  jobMessage,
  running,
  papers,
  playTts,
  toast,
}) {
  const [parsing, setParsing] = useState(false);
  const [injecting, setInjecting] = useState(false);

  const doParse = async () => {
    setParsing(true);
    try {
      await parseSelected();
      const scroller = document.querySelector(".page-scroll");
      if (scroller) scroller.scrollTo({ top: 0, behavior: "smooth" });
    } finally {
      setParsing(false);
    }
  };
  const doInject = async () => {
    setInjecting(true);
    try {
      await injectSelected();
    } finally {
      setInjecting(false);
    }
  };

  const selectedCount = selected.size;

  return (
    <div className="page-inner">
      <Glass className="glass-card toolbar-card">
        <div className="toolbar-line">
          <SegmentedControl
            aria-label="作业状态"
            items={STATUS_ITEMS}
            value={statusFilter}
            onValueChange={setStatusFilter}
            size="sm"
          />
          <div className="toolbar-spacer" />
          <Button icon={<IconRefresh />} onClick={refresh}>
            刷新
          </Button>
        </div>
        <div className="toolbar-line">
          <Button
            onClick={doParse}
            loading={parsing}
            disabled={!selectedCount}
            icon={<IconEye />}
          >
            解析选中作业
          </Button>
          <Button
            onClick={doInject}
            loading={injecting}
            disabled={!selectedCount}
            icon={<IconEye />}
          >
            显示到 E听说
          </Button>
          <Button
            variant="filled"
            onClick={startSelected}
            disabled={!selectedCount || running}
            icon={<IconPlay />}
          >
            {settings.dry_run ? "开始演练" : "完成作业"}
          </Button>
          <Button
            icon={<IconStop />}
            onClick={stop}
            disabled={!running}
            destructive
          >
            停止
          </Button>
          <div className="toolbar-spacer" />
          <span className="muted">
            已选 {selectedCount} 个 · 模式 {settings.dry_run ? "演练" : "真实提交"}
          </span>
        </div>
        {running ? (
          <div className="progress-box">
            <Progress aria-label="任务进度" value={progress} max={100} />
            <span className="muted">{jobMessage || "正在处理…"}</span>
          </div>
        ) : null}
        {isAndroid() ? (
          <p className="card-hint">
            手机端当前可解析答案和悬浮显示；词汇直提仅支持纯选择题，包含跟读的作业请用桌面版。
          </p>
        ) : null}
      </Glass>

      <PaperPreview papers={papers} playTts={playTts} toast={toast} />

      <div className="hw-list">
        {homeworks.length === 0 ? (
          <Glass className="glass-card empty-card">
            当前筛选下没有作业。可以切换到“全部”，或确认已登录后刷新。
          </Glass>
        ) : null}
        {homeworks.map((hw) => {
          const active = selected.has(hw.id);
          const groups = [...new Set((hw.contents || []).map((c) => c.group_name))].filter(
            Boolean
          );
          const statusTag =
            String(hw.status) === "3"
              ? "已完成"
              : String(hw.status) === "2"
              ? "已提交"
              : "未完成";
          const isWord =
            String((hw.raw || {}).first_column_id) === "127" ||
            String((hw.raw || {}).set_type) === "6";
          return (
            <Glass key={hw.id} className={`glass-card hw-card ${active ? "active" : ""}`}>
              <Checkbox
                aria-label={`选择 ${hw.name}`}
                checked={active}
                onCheckedChange={() => toggleSelect(hw.id)}
              />
              <div className="hw-main">
                <div className="hw-title">
                  {hw.name || "未命名作业"}
                  <span className="tag">{statusTag}</span>
                  {isWord ? <span className="tag accent">同步词汇</span> : null}
                </div>
                <div className="hw-meta">
                  {groups.map((group) => (
                    <span key={group} className="tag">
                      {group}
                    </span>
                  ))}
                  <span>{isWord ? "词汇训练" : `${(hw.contents || []).length} 个资源包`}</span>
                </div>
              </div>
              <Button size="sm" onClick={() => redoOne(hw)}>
                重做
              </Button>
            </Glass>
          );
        })}
      </div>

    </div>
  );
}

export function PaperPreview({ papers, playTts }) {
  const [collapsed, setCollapsed] = useState(() => new Set());
  const togglePaper = (id) => {
    setCollapsed((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };
  const list = Object.values(papers);
  if (!list.length) {
    return (
      <Glass className="glass-card empty-card">
        解析后，这里会显示每个大题的题型和朗读文本。
      </Glass>
    );
  }
  return (
    <div className="paper-list">
      {list.map((paper) => {
        const isCollapsed = collapsed.has(paper.id);
        const total = (paper.sections || []).reduce(
          (sum, section) => sum + (section.questions || []).length,
          0
        );
        return (
          <Glass key={paper.id} className="glass-card paper-card">
            <div className="paper-card-head">
              <h3 className="card-title">{paper.name || "作业预览"}</h3>
              <Button size="sm" onClick={() => togglePaper(paper.id)}>
                {isCollapsed ? `展开（${total} 题）` : "收起"}
              </Button>
            </div>
            {isCollapsed ? (
              <p className="muted">答案已收起，点“展开”查看。</p>
            ) : (
              (paper.sections || []).map((section, sectionIndex) => (
                <div key={`${paper.id}-${sectionIndex}`} className="paper-section">
                  <div className="paper-section-head">
                    <span>{section.group_name || "未命名大题"}</span>
                    <span className="muted">
                      {section.structure_type || ""} ·{" "}
                      {(section.questions || []).length} 题
                    </span>
                  </div>
                  {(section.questions || []).map((question) => (
                    <PaperQuestion
                      key={`${sectionIndex}-${question.order}-${question.kind}`}
                      question={question}
                      playTts={playTts}
                    />
                  ))}
                </div>
              ))
            )}
          </Glass>
        );
      })}
    </div>
  );
}

function PlayButton({ text, playTts }) {
  const [busy, setBusy] = useState(false);
  if (!text) return null;
  return (
    <Button
      size="sm"
      loading={busy}
      onClick={async () => {
        setBusy(true);
        try {
          await playTts(text);
        } finally {
          setBusy(false);
        }
      }}
    >
      试听
    </Button>
  );
}

function PaperQuestion({ question, playTts }) {
  const candidates = question.answer_candidates || [];
  const sentences = question.sentences || [];
  const options = question.options || [];
  const isChoice =
    question.structure_type === "collector.choose" ||
    (options.length > 0 && question.correct_answer);
  const single =
    (question.answers && question.answers.length ? question.answers[0] : "") ||
    question.read_text ||
    "";

  return (
    <div className="paper-q">
      <div className="paper-q-head">
        <span>
          第 {question.order} 题 · {question.kind || ""}
        </span>
        {question.max_score ? (
          <span className="muted">满分 {question.max_score}</span>
        ) : null}
      </div>
      {isChoice ? (
        <div className="choice-box">
          <div className="choice-options">
            {options.map((option) => {
              const correct =
                String(option.label) === String(question.correct_answer);
              return (
                <div
                  key={option.label}
                  className={`choice-option ${correct ? "correct" : ""}`}
                >
                  <span className="choice-label">{option.label}</span>
                  <span>{option.text}</span>
                  {correct ? <span className="tag accent">正确答案</span> : null}
                </div>
              );
            })}
          </div>
          <div className="muted">
            选择题：提交选项 {question.correct_answer}，不会生成朗读录音。
          </div>
        </div>
      ) : question.record_per_segment && sentences.length ? (
        <>
          <div className="muted">
            整篇短文，共 {sentences.length} 段，每段单独录一条录音。
          </div>
          <ol className="answer-list">
            {sentences.map((text, index) => (
              <li key={index} className="answer-item">
                <span>{text}</span>
                <PlayButton text={text} playTts={playTts} />
              </li>
            ))}
          </ol>
        </>
      ) : candidates.length ? (
        <>
          <div className="muted">
            {candidates.length > 1
              ? `共 ${candidates.length} 份备选答案，默认读第 1 份。`
              : "答案："}
          </div>
          <div className="answer-text">{candidates[0]}</div>
          <div className="paper-q-actions">
            <PlayButton text={candidates[0]} playTts={playTts} />
          </div>
          {candidates.length > 1 ? (
            <details className="answer-more">
              <summary>查看全部 {candidates.length} 份备选答案</summary>
              <ol className="answer-list">
                {candidates.map((text, index) => (
                  <li key={index}>{text}</li>
                ))}
              </ol>
            </details>
          ) : null}
        </>
      ) : (
        <>
          <div className="answer-text">{single || "（无朗读文本）"}</div>
          <div className="paper-q-actions">
            <PlayButton text={single} playTts={playTts} />
          </div>
        </>
      )}
    </div>
  );
}

/* -------------------------------------------------------------------- voice */
const PROVIDERS = [
  { value: "edge", label: "Edge TTS" },
  { value: "minimax", label: "MiniMax" },
  { value: "openai_compat", label: "OpenAI 兼容" },
];

async function fileToBase64(file) {
  const buffer = await file.arrayBuffer();
  const bytes = new Uint8Array(buffer);
  let binary = "";
  const step = 0x8000;
  for (let i = 0; i < bytes.length; i += step) {
    binary += String.fromCharCode.apply(null, bytes.subarray(i, i + step));
  }
  return btoa(binary);
}

export function VoiceView({ settings, onSave, toast, addLog }) {
  const [form, setForm] = useState({ ...settings });
  const [busy, setBusy] = useState("");
  const [voices, setVoices] = useState([]);
  const [voiceStatus, setVoiceStatus] = useState("");

  useEffect(() => setForm({ ...settings }), [settings]);
  const update = (key, value) => setForm((prev) => ({ ...prev, [key]: value }));

  const save = async () => {
    setBusy("save");
    const result = await onSave(form);
    setBusy("");
    if (result) addLog("声音设置已保存");
  };

  const importSample = async (file, kind) => {
    if (!file) return;
    if (file.size < 1024) {
      toast("音频文件太小，请换一个");
      return;
    }
    setBusy(`sample-${kind}`);
    const data = await fileToBase64(file);
    const result = await call("save_recording", data, kind);
    setBusy("");
    if (!result.ok) {
      toast(result.message);
      return;
    }
    const info = result.info || {};
    addLog(
      `已导入${kind === "zh" ? "中文" : "英文"}样本：${file.name} · ${
        info.format || "未知格式"
      }${info.duration_ms ? ` · ${(info.duration_ms / 1000).toFixed(2)}s` : ""}`
    );
    if (result.warning) toast(result.warning);
  };

  const clone = async () => {
    setBusy("clone");
    const result = await call("clone_voice");
    setBusy("");
    if (!result.ok) {
      toast(result.message);
      return;
    }
    setVoiceStatus("克隆任务已开始，进度显示在日志里");
  };

  const loadVoices = async () => {
    setBusy("voices");
    const result = await call("list_voices");
    setBusy("");
    if (!result.ok) {
      toast(result.message);
      return;
    }
    setVoices(result.voices || []);
    addLog(`已获取 ${(result.voices || []).length} 个音色`);
  };

  const testTts = async () => {
    setBusy("tts");
    const result = await call("test_tts", "");
    setBusy("");
    if (!result.ok) {
      toast(result.message);
      return;
    }
    const audio = new Audio(`data:${result.mime || "audio/mpeg"};base64,${result.audio}`);
    audio.play().catch(() => toast("播放被拦截了，请再点一次"));
    setVoiceStatus("合成测试已播放");
  };

  const provider = form.tts_provider || "edge";

  return (
    <div className="page-inner">
      <Glass className="glass-card">
        <h3 className="card-title">语音服务</h3>
        <SegmentedControl
          aria-label="语音服务"
          items={PROVIDERS}
          value={provider}
          onValueChange={(value) => update("tts_provider", value)}
        />
        {provider === "edge" ? (
          <div className="field-grid" style={{ marginTop: 16 }}>
            <div>
              <Label hint="例如 en-US-AriaNeural">Edge 音色</Label>
              <Input
                aria-label="Edge 音色"
                value={form.edge_voice || ""}
                onValueChange={(value) => update("edge_voice", value)}
              />
            </div>
            <div>
              <Label>备用服务</Label>
              <Select
                aria-label="备用服务"
                items={[
                  { value: "none", label: "不启用" },
                  { value: "edge", label: "Edge TTS" },
                  { value: "macos", label: "macOS 系统语音" },
                ]}
                value={form.tts_fallback || "none"}
                onValueChange={(value) => update("tts_fallback", value)}
              />
            </div>
          </div>
        ) : null}
        {provider === "minimax" ? (
          <div className="field-grid" style={{ marginTop: 16 }}>
            <div>
              <Label>API Key</Label>
              <Input
                aria-label="MiniMax API Key"
                type="password"
                value={form.minimax_api_key || ""}
                onValueChange={(value) => update("minimax_api_key", value)}
              />
            </div>
            <div>
              <Label>模型</Label>
              <Input
                aria-label="MiniMax 模型"
                value={form.minimax_model || ""}
                onValueChange={(value) => update("minimax_model", value)}
              />
            </div>
            <div>
              <Label>服务地址</Label>
              <Input
                aria-label="MiniMax 地址"
                value={form.minimax_base_url || ""}
                onValueChange={(value) => update("minimax_base_url", value)}
              />
            </div>
            <div>
              <Label>克隆后的音色 ID</Label>
              <Input
                aria-label="MiniMax 音色"
                value={form.minimax_voice_id || ""}
                onValueChange={(value) => update("minimax_voice_id", value)}
              />
            </div>
          </div>
        ) : null}
        {provider === "openai_compat" ? (
          <div className="field-grid" style={{ marginTop: 16 }}>
            <div>
              <Label>服务地址</Label>
              <Input
                aria-label="OpenAI 兼容地址"
                value={form.openai_base_url || ""}
                onValueChange={(value) => update("openai_base_url", value)}
              />
            </div>
            <div>
              <Label>API Key</Label>
              <Input
                aria-label="OpenAI 兼容 Key"
                type="password"
                value={form.openai_api_key || ""}
                onValueChange={(value) => update("openai_api_key", value)}
              />
            </div>
            <div>
              <Label>模型</Label>
              <Input
                aria-label="OpenAI 兼容模型"
                value={form.openai_model || ""}
                onValueChange={(value) => update("openai_model", value)}
              />
            </div>
            <div>
              <Label>音色</Label>
              <Input
                aria-label="OpenAI 兼容音色"
                value={form.openai_voice || ""}
                onValueChange={(value) => update("openai_voice", value)}
              />
            </div>
          </div>
        ) : null}

        <div className="slider-row">
          <Label>语速</Label>
          <Slider
            aria-label="语速"
            min={0.5}
            max={1.5}
            step={0.05}
            value={Number(form.tts_speed ?? 1)}
            onValueChange={(value) => update("tts_speed", value)}
          />
          <span className="value-chip">{Number(form.tts_speed ?? 1).toFixed(2)}×</span>
        </div>
        <div className="slider-row">
          <Label>音调</Label>
          <Slider
            aria-label="音调"
            min={-12}
            max={12}
            step={1}
            value={Number(form.tts_pitch ?? 0)}
            onValueChange={(value) => update("tts_pitch", value)}
          />
          <span className="value-chip">{Number(form.tts_pitch ?? 0)}</span>
        </div>
        <div className="row-actions">
          <Button loading={busy === "save"} variant="filled" onClick={save}>
            保存声音设置
          </Button>
          <Button loading={busy === "tts"} onClick={testTts}>
            合成测试
          </Button>
          <Button loading={busy === "voices"} onClick={loadVoices}>
            读取音色列表
          </Button>
        </div>
        {voiceStatus ? <p className="card-hint">{voiceStatus}</p> : null}
        {voices.length ? (
          <Select
            aria-label="选择默认音色"
            items={[
              { value: "", label: "（选择音色）" },
              ...voices.map((voice) => ({
                value: voice.voice_id,
                label: `${voice.name || voice.voice_id} · ${voice.group || ""}`,
              })),
            ]}
            value={form.default_voice || ""}
            onValueChange={(value) => {
              update("default_voice", value);
              update("voice_mode", "default");
            }}
          />
        ) : null}
      </Glass>

      <Glass className="glass-card">
        <h3 className="card-title">声音克隆</h3>
        <p className="card-sub">
          导入至少 1 秒的中文样本（英文可选），然后开始克隆。只有 MiniMax 支持克隆。
        </p>
        <div className="file-row">
          <label className="file-label">
            中文样本
            <input
              type="file"
              accept="audio/*"
              onChange={(event) => importSample(event.target.files?.[0], "zh")}
            />
          </label>
          <label className="file-label">
            英文样本
            <input
              type="file"
              accept="audio/*"
              onChange={(event) => importSample(event.target.files?.[0], "en")}
            />
          </label>
          <Button
            loading={busy === "clone"}
            onClick={clone}
            disabled={provider !== "minimax"}
          >
            开始克隆
          </Button>
        </div>
        <p className="card-hint">
          声音克隆会调用云端服务；请只克隆本人或已获授权的声音。
        </p>
      </Glass>
    </div>
  );
}

/* ----------------------------------------------------------------- settings */
const THEME_ITEMS = [
  { value: "miuix", label: "Miuix", desc: "MIUI 白色大卡片" },
  { value: "material", label: "Material", desc: "Material You 浅紫" },
];

export function SettingsView({ settings, onSave, toast, addLog }) {
  const [form, setForm] = useState({ ...settings });
  const [busy, setBusy] = useState("");

  useEffect(() => setForm({ ...settings }), [settings]);
  const update = (key, value) => setForm((prev) => ({ ...prev, [key]: value }));
  const ratio = Number(form.target_score_ratio ?? 0.95);
  const theme = form.theme === "material" ? "material" : "miuix";

  const save = async () => {
    setBusy("save");
    const result = await onSave(form);
    setBusy("");
    if (result) addLog("设置已保存");
  };

  const checkEnv = async () => {
    setBusy("env");
    const result = await call("check_environment");
    setBusy("");
    if (!result.ok) {
      toast(result.message);
      return;
    }
    addLog(`ffmpeg: ${result.ffmpeg || "未找到"}`);
    if (result.speex) addLog(`Speex 编码: ${result.speex.message || result.speex.method}`);
    addLog(`语音服务: ${(result.provider && result.provider.message) || "未知"}`);
  };

  return (
    <div className="page-inner">
      <Glass className="glass-card">
        <h3 className="card-title">外观主题</h3>
        <p className="card-sub">Miuix 和 Material 两套风格，保存后立即生效。</p>
        <div className="theme-picker">
          {THEME_ITEMS.map((item) => (
            <button
              key={item.value}
              type="button"
              className={`theme-choice ${theme === item.value ? "active" : ""}`}
              onClick={() => update("theme", item.value)}
            >
              <span className={`theme-swatch swatch-${item.value}`}>
                <i />
                <i />
              </span>
              <span className="theme-choice-text">
                <b>{item.label}</b>
                <small>{item.desc}</small>
              </span>
            </button>
          ))}
        </div>
      </Glass>

      <Glass className="glass-card">
        <h3 className="card-title">提交与控分</h3>
        <div className="switch-row">
          <div>
            <div className="field-label">演练模式</div>
            <div className="field-hint">
              开启时只生成音频，不上传、不提交；关闭后才会真实记分。
            </div>
          </div>
          <Switch
            aria-label="演练模式"
            checked={Boolean(form.dry_run)}
            onCheckedChange={(value) => update("dry_run", value)}
          />
        </div>
        <div className="field-grid">
          <div>
            <Label>评分模式</Label>
            <SegmentedControl
              aria-label="评分模式"
              items={[
                { value: "target", label: "目标比例" },
                { value: "estimate", label: "估算" },
              ]}
              value={form.score_mode || "target"}
              onValueChange={(value) => update("score_mode", value)}
            />
          </div>
          <div>
            <Label>答案选择</Label>
            <Select
              aria-label="答案选择"
              items={[
                { value: "first", label: "默认第一个" },
                { value: "random", label: "随机" },
                { value: "manual", label: "运行中手动选择" },
              ]}
              value={form.answer_pick_mode || "first"}
              onValueChange={(value) => update("answer_pick_mode", value)}
            />
          </div>
        </div>
        <div className="slider-row">
          <Label>目标得分比例</Label>
          <Slider
            aria-label="目标得分比例"
            min={0.5}
            max={1}
            step={0.01}
            value={ratio}
            onValueChange={(value) => update("target_score_ratio", value)}
          />
          <span className="value-chip">{Math.round(ratio * 100)}%</span>
        </div>
        <div className="switch-row">
          <Label hint="最后 N 题不提交">跳过最后几题</Label>
          <Stepper
            aria-label="跳过最后几题"
            min={0}
            max={5}
            value={Number(form.skip_last_n ?? 0)}
            onValueChange={(value) => update("skip_last_n", value)}
          />
        </div>
        <div className="switch-row">
          <Label>自动开始第一个未完成作业</Label>
          <Switch
            aria-label="自动开始"
            checked={Boolean(form.auto_start)}
            onCheckedChange={(value) => update("auto_start", value)}
          />
        </div>
      </Glass>

      <Glass className="glass-card">
        <h3 className="card-title">节奏与防风控</h3>
        <div className="switch-row">
          <Label>启用拟人节奏</Label>
          <Switch
            aria-label="启用拟人节奏"
            checked={Boolean(form.pace_enabled)}
            onCheckedChange={(value) => update("pace_enabled", value)}
          />
        </div>
        <div className="slider-row">
          <Label hint="毫秒">请求间隔</Label>
          <Slider
            aria-label="请求间隔"
            min={0}
            max={2000}
            step={50}
            value={Number(form.request_delay_ms ?? 400)}
            onValueChange={(value) => update("request_delay_ms", value)}
          />
          <span className="value-chip">{Number(form.request_delay_ms ?? 400)} ms</span>
        </div>
        <div className="slider-row">
          <Label>间隔抖动</Label>
          <Slider
            aria-label="间隔抖动"
            min={0}
            max={1}
            step={0.05}
            value={Number(form.request_jitter_ratio ?? 0.4)}
            onValueChange={(value) => update("request_jitter_ratio", value)}
          />
          <span className="value-chip">
            {Math.round(Number(form.request_jitter_ratio ?? 0.4) * 100)}%
          </span>
        </div>
        <div className="slider-row">
          <Label>朗读速度</Label>
          <Slider
            aria-label="朗读速度"
            min={80}
            max={220}
            step={5}
            value={Number(form.reading_wpm ?? 150)}
            onValueChange={(value) => update("reading_wpm", value)}
          />
          <span className="value-chip">{Number(form.reading_wpm ?? 150)} wpm</span>
        </div>
        <div className="slider-row">
          <Label>大题间停顿</Label>
          <Slider
            aria-label="大题间停顿"
            min={0}
            max={5000}
            step={100}
            value={Number(form.section_pause_ms ?? 1500)}
            onValueChange={(value) => update("section_pause_ms", value)}
          />
          <span className="value-chip">{Number(form.section_pause_ms ?? 1500)} ms</span>
        </div>
      </Glass>

      <Glass className="glass-card">
        <h3 className="card-title">运行时</h3>
        <div className="field-grid">
          <div>
            <Label hint="留空自动查找">ffmpeg 路径</Label>
            <Input
              aria-label="ffmpeg 路径"
              value={form.ffmpeg_path || ""}
              onValueChange={(value) => update("ffmpeg_path", value)}
              clearable
            />
          </div>
          <div>
            <Label hint="留空自动查找">ETSShell.exe 路径</Label>
            <Input
              aria-label="ETSShell 路径"
              value={form.ets_client_path || ""}
              onValueChange={(value) => update("ets_client_path", value)}
              clearable
            />
          </div>
        </div>
        <div className="switch-row">
          <Label>保留音频缓存</Label>
          <Switch
            aria-label="保留音频缓存"
            checked={Boolean(form.keep_audio_cache)}
            onCheckedChange={(value) => update("keep_audio_cache", value)}
          />
        </div>
        <div className="switch-row">
          <Label hint="仅在证书异常时开启">跳过 SSL 校验</Label>
          <Switch
            aria-label="跳过 SSL 校验"
            checked={Boolean(form.skip_ssl_verify)}
            onCheckedChange={(value) => update("skip_ssl_verify", value)}
          />
        </div>
        <div className="row-actions">
          <Button variant="filled" loading={busy === "save"} onClick={save}>
            保存设置
          </Button>
          <Button loading={busy === "env"} onClick={checkEnv}>
            检查环境
          </Button>
        </div>
      </Glass>
    </div>
  );
}

/* ------------------------------------------------------------------ log page */
export function LogView({ logs, onClear }) {
  return (
    <div className="page-inner">
      <Glass className="glass-card">
        <div className="toolbar-line">
          <h3 className="card-title">运行日志</h3>
          <div className="toolbar-spacer" />
          <Button onClick={onClear}>清空</Button>
        </div>
        <div className="log-body log-page">
          {logs.length === 0 ? (
            <div className="muted">暂无日志</div>
          ) : (
            logs.map((line) => (
              <div key={line.id} className={`log-line ${line.level}`}>
                <span className="log-time">{line.time}</span>
                <span>{line.text}</span>
              </div>
            ))
          )}
        </div>
      </Glass>
    </div>
  );
}

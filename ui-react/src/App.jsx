import { useCallback, useEffect, useRef, useState } from "react";
import {
  Button,
  Glass,
  ScrollArea,
  Sidebar,
  SidebarContent,
  SidebarFooter,
  SidebarGroup,
  SidebarGroupContent,
  SidebarGroupLabel,
  SidebarHeader,
  SidebarInset,
  SidebarMenu,
  SidebarMenuButton,
  SidebarMenuItem,
  SidebarProvider,
  Toolbar,
  ToolbarTitle,
} from "glisse";
import { AccountView, HomeworkView, LogView, SettingsView, VoiceView } from "./views";
import { AccountPicker, AnswerPicker, ConfirmDialog, DisclaimerModal } from "./dialogs";
import { call, isDesktop, whenReady } from "./bridge";
import {
  IconBook,
  IconList,
  IconRefresh,
  IconSliders,
  IconUser,
  IconWave,
} from "./icons";

const NAV = [
  { id: "homework", label: "作业", icon: <IconBook /> },
  { id: "account", label: "账号", icon: <IconUser /> },
  { id: "voice", label: "声音", icon: <IconWave /> },
  { id: "settings", label: "设置", icon: <IconSliders /> },
  { id: "logs", label: "日志", icon: <IconList /> },
];

const TITLES = {
  homework: "作业",
  account: "账号",
  voice: "声音",
  settings: "设置",
  logs: "运行日志",
};

const STAGE = {
  start: "开始",
  download: "下载",
  question: "题目",
  tts: "合成",
  upload: "上传",
  submit: "回传",
  clone: "克隆",
  done: "完成",
  error: "错误",
  choose: "选择",
  warn: "提示",
};

export default function App() {
  const [booted, setBooted] = useState(false);
  const [desktopError, setDesktopError] = useState("");
  const [settings, setSettings] = useState({});
  const [logged, setLogged] = useState(false);
  const [account, setAccount] = useState("");
  const [deviceCode, setDeviceCode] = useState("");
  const [providerNames, setProviderNames] = useState({});
  const [view, setView] = useState("homework");

  const [homeworks, setHomeworks] = useState([]);
  const [selected, setSelected] = useState(new Set());
  const [papers, setPapers] = useState({});
  const [statusFilter, setStatusFilter] = useState("all");

  const [logs, setLogs] = useState([]);
  const [progress, setProgress] = useState(0);
  const [jobMessage, setJobMessage] = useState("");
  const [running, setRunning] = useState(false);

  const [disclaimer, setDisclaimer] = useState(null);
  const [accounts, setAccounts] = useState(null);
  const [picker, setPicker] = useState(null);
  const [confirm, setConfirm] = useState(null);
  const [toast, setToast] = useState(null);
  const [busy, setBusy] = useState("");

  const seqRef = useRef(0);
  const refreshRef = useRef(null);
  const logIdRef = useRef(0);
  const toastTimer = useRef(null);

  const notify = useCallback((message, level = "info") => {
    setToast({ message, level, id: Date.now() });
    if (toastTimer.current) clearTimeout(toastTimer.current);
    toastTimer.current = setTimeout(() => setToast(null), 3600);
  }, []);

  const addLog = useCallback((message, level = "info") => {
    const text =
      typeof message === "string" ? message : JSON.stringify(message);
    const time = new Date().toLocaleTimeString("zh-CN", { hour12: false });
    logIdRef.current += 1;
    const line = { id: logIdRef.current, time, text, level };
    setLogs((prev) => [...prev.slice(-599), line]);
  }, []);

  const onLogged = useCallback((result) => {
    if (result && result.loggedOut) {
      setLogged(false);
      setAccount("");
      setHomeworks([]);
      setPapers({});
      setSelected(new Set());
      return;
    }
    setLogged(true);
    setAccount(
      [result.grade || "", result.account || ""].filter(Boolean).join(" ")
    );
    setView("homework");
  }, []);

  useEffect(() => {
    let alive = true;
    (async () => {
      await whenReady();
      if (!isDesktop()) {
        setDesktopError("请通过 FastETS 桌面程序启动这个界面。");
        return;
      }
      const boot = await call("boot");
      if (!alive) return;
      if (!boot.ok) {
        setDesktopError(boot.message || "无法连接桌面桥接");
        return;
      }
      setSettings(boot.settings || {});
      setLogged(Boolean(boot.logged_in));
      setAccount(
        [boot.grade || "", boot.account || ""].filter(Boolean).join(" ")
      );
      setDeviceCode(boot.device_code || "");
      setProviderNames(boot.provider_names || {});
      if (boot.disclaimer_required) {
        setDisclaimer({
          text: boot.disclaimer_text,
          title: boot.disclaimer_title,
        });
      }
      setBooted(true);
      addLog("FastETS 已就绪");
    })();
    return () => {
      alive = false;
    };
  }, [addLog]);

  const handleEvent = useCallback(
    (event) => {
      seqRef.current = Math.max(seqRef.current, (event.seq || 0) + 1);
      if (event.type === "progress") {
        const stage = event.stage ? `[${STAGE[event.stage] || event.stage}] ` : "";
        if (event.message) {
          setJobMessage(event.message);
          addLog(stage + event.message);
        }
        if (event.percent !== null && event.percent !== undefined) {
          setProgress(event.percent);
        }
        if (event.stage === "choose" && event.choose) {
          setPicker(event.choose);
        }
      } else if (event.type === "log") {
        addLog(event.message, event.level || "info");
      } else if (event.type === "job") {
        const job = event.job || {};
        if (job.status === "succeeded") {
          setRunning(false);
          setProgress(100);
          setJobMessage("任务完成");
          addLog(`任务完成：${job.title}`, "info");
          if (job.kind === "complete") {
            const reports = (job.result && job.result.reports) || [];
            let done = 0;
            let failed = 0;
            let unconfirmed = 0;
            reports.forEach((report) => {
              done += report.done || 0;
              failed += report.failed || 0;
              unconfirmed += report.unconfirmed || 0;
            });
            addLog(
              `作业完成：成功 ${done} 题，失败 ${failed} 题`,
              failed ? "warn" : "info"
            );
            if (unconfirmed) {
              addLog(
                `另有 ${unconfirmed} 题已提交但评分未确认，请在官方 App 里查看`,
                "warn"
              );
            }
            reports.forEach((report) => {
              const official = report.official || {};
              if (official.point || official.total_point) {
                addLog(
                  `官方记账：得分 ${official.point} / 满分 ${official.total_point}`,
                  "info"
                );
              }
              if (official.error) {
                addLog(`收尾失败：${official.error}`, "warn");
              }
            });
            refreshRef.current && refreshRef.current();
          }
        } else if (job.status === "failed") {
          setRunning(false);
          addLog(`任务失败：${job.error || "未知错误"}`, "error");
          notify(`任务失败：${job.error || "未知错误"}`, "error");
        } else if (job.status === "cancelled") {
          setRunning(false);
          addLog("任务已取消", "warn");
        }
      }
    },
    [addLog, notify]
  );

  useEffect(() => {
    if (!booted) return;
    const timer = setInterval(async () => {
      const result = await call("poll_events", seqRef.current);
      if (result.ok && result.events) {
        result.events.forEach(handleEvent);
      }
    }, 700);
    return () => clearInterval(timer);
  }, [booted, handleEvent]);

  const refreshHomeworks = useCallback(
    async (filter = statusFilter) => {
      setBusy("homework");
      const result = await call("list_homework", filter);
      setBusy("");
      if (!result.ok) {
        notify(result.message);
        return;
      }
      const list = (result.result && result.result.homeworks) || [];
      setHomeworks(list);
      setSelected(new Set());
      addLog(`拉取到 ${list.length} 个作业`);
    },
    [statusFilter, addLog, notify]
  );

  refreshRef.current = refreshHomeworks;

  useEffect(() => {
    if (booted && logged) refreshHomeworks(statusFilter);
    // eslint-disable-next-line react-hooks/exhaustive-deps
  }, [booted, logged, statusFilter]);

  const toggleSelect = (id) => {
    setSelected((prev) => {
      const next = new Set(prev);
      if (next.has(id)) next.delete(id);
      else next.add(id);
      return next;
    });
  };

  const pickedHomeworks = () =>
    homeworks.filter((homework) => selected.has(homework.id));

  const runStart = async (picked, dry, redo) => {
    const result = await call("start_complete", picked, dry, Boolean(redo));
    if (!result.ok) {
      notify(result.message);
      return;
    }
    setRunning(true);
    setProgress(0);
    setJobMessage(dry ? "演练中…" : "提交中…");
    addLog(`已开始${dry ? "演练" : redo ? "重做" : "提交"} ${picked.length} 个作业`);
  };

  const startSelected = () => {
    const picked = pickedHomeworks();
    if (!picked.length) {
      notify("请先勾选要处理的作业");
      return;
    }
    if (settings.dry_run) {
      runStart(picked, true, false);
      return;
    }
    setConfirm({
      title: "确认真实提交？",
      description: `即将向 E听说 真实提交 ${picked.length} 个作业的成绩。建议先用演练模式验证流程。`,
      confirmLabel: "确认提交",
      destructive: true,
      onConfirm: () => {
        setConfirm(null);
        runStart(picked, false, false);
      },
    });
  };

  const redoOne = (homework) => {
    const run = () => runStart([homework], settings.dry_run, true);
    if (settings.dry_run) {
      run();
      return;
    }
    setConfirm({
      title: "确认重做并提交？",
      description: `即将重做「${homework.name || "未命名作业"}」并真实提交成绩。`,
      confirmLabel: "确认重做",
      destructive: true,
      onConfirm: () => {
        setConfirm(null);
        run();
      },
    });
  };

  const parseSelected = async () => {
    const picked = pickedHomeworks();
    if (!picked.length) {
      notify("请先勾选要解析的作业");
      return;
    }
    for (const homework of picked) {
      const result = await call("load_paper", homework);
      if (!result.ok) {
        notify(`解析失败：${result.message}`);
        addLog(`解析失败：${result.message}`, "error");
        continue;
      }
      setPapers((prev) => ({ ...prev, [homework.id]: result.paper }));
      addLog(`已解析：${homework.name || homework.id}`);
    }
  };

  const injectSelected = async () => {
    const picked = pickedHomeworks();
    if (!picked.length) {
      notify("请先勾选要显示的作业");
      return;
    }
    const list = picked.map((homework) => papers[homework.id]).filter(Boolean);
    if (!list.length) {
      notify("请先点“解析选中作业”");
      return;
    }
    for (const paper of list) {
      const result = await call("inject_answers", paper, paper.name || "");
      if (!result.ok) {
        notify(result.message);
        return;
      }
    }
    addLog(`已在 E听说 窗口显示 ${list.length} 个作业的答案`);
    notify("答案已显示在 E听说 窗口里");
  };

  const stopRun = async () => {
    const result = await call("stop_job");
    if (result.ok && result.stopped) addLog("已请求停止当前任务");
  };

  const playTts = async (text) => {
    if (!text) {
      notify("这道题没有可朗读的文本");
      return;
    }
    const result = await call("test_tts", text);
    if (!result.ok) {
      notify(result.message);
      return;
    }
    const audio = new Audio(
      `data:${result.mime || "audio/mpeg"};base64,${result.audio}`
    );
    audio.play().catch(() => notify("播放被拦截了，请再点一次"));
  };

  const saveSettings = async (form) => {
    const result = await call("save_settings", form);
    if (!result.ok) {
      notify(result.message);
      return false;
    }
    setSettings(result.settings || form);
    notify("设置已保存");
    return true;
  };

  const acceptDisclaimer = async () => {
    await call("accept_disclaimer");
    setDisclaimer(null);
    addLog("已接受免责声明");
  };

  const chooseAccount = async (id) => {
    const result = await call("select_account", id);
    setAccounts(null);
    if (!result.ok) {
      notify(result.message);
      return;
    }
    onLogged(result);
  };

  const chooseAnswer = async (index) => {
    const request = picker;
    setPicker(null);
    await call("choose_answer", request?.key || "", index);
  };

  const voiceLabel =
    settings.tts_provider === "edge"
      ? settings.edge_voice || "Edge"
      : settings.tts_provider === "minimax"
      ? settings.minimax_voice_id
        ? "MiniMax 已克隆"
        : "MiniMax 未克隆"
      : "OpenAI 兼容";

  const theme = settings.theme === "material" ? "material" : "miuix";

  useEffect(() => {
    const root = document.documentElement;
    root.dataset.theme = "light";
    root.dataset.skin = theme;
    root.style.colorScheme = "light";
  }, [theme]);

  if (desktopError) {
    return (
      <div className={`app skin-${theme}`} data-theme="light">
        <div className="center-screen">
          <Glass className="glass-card center-card">
            <h2>FastETS</h2>
            <p className="muted">{desktopError}</p>
          </Glass>
        </div>
      </div>
    );
  }

  return (
    <div className={`app skin-${theme}`} data-theme="light">
      <SidebarProvider defaultOpen className="shell">
        <Sidebar collapsible="icon">
          <SidebarHeader>
            <div className="brand">
              <span className="brand-mark">F</span>
              <span className="brand-text">
                <strong>FastETS</strong>
                <span>易听说作业助手</span>
              </span>
            </div>
          </SidebarHeader>
          <SidebarContent>
            <SidebarGroup>
              <SidebarGroupLabel>工作台</SidebarGroupLabel>
              <SidebarGroupContent>
                <SidebarMenu>
                  {NAV.map((item) => (
                    <SidebarMenuItem key={item.id}>
                      <SidebarMenuButton
                        isActive={view === item.id}
                        onClick={() => setView(item.id)}
                        tooltip={item.label}
                      >
                        {item.icon}
                        <span>{item.label}</span>
                      </SidebarMenuButton>
                    </SidebarMenuItem>
                  ))}
                </SidebarMenu>
              </SidebarGroupContent>
            </SidebarGroup>
          </SidebarContent>
          <SidebarFooter>
            <div className="side-status">
              <div>
                <span>账号</span>
                <b>{logged ? account || "已登录" : "未登录"}</b>
              </div>
              <div>
                <span>模式</span>
                <b className={settings.dry_run ? "" : "warn"}>
                  {settings.dry_run ? "演练" : "真实提交"}
                </b>
              </div>
              <div>
                <span>声音</span>
                <b>{voiceLabel}</b>
              </div>
            </div>
            <Button
              icon={<IconList />}
              onClick={() => setView("logs")}
              aria-label="运行日志"
            >
              运行日志
            </Button>
          </SidebarFooter>
        </Sidebar>
        <SidebarInset className="inset">
          <div className="content-header">
            <Toolbar
              aria-label="FastETS"
              items={[
                [
                  {
                    label: "刷新",
                    icon: <IconRefresh />,
                    onSelect: () => refreshHomeworks(statusFilter),
                  },
                ],
                <ToolbarTitle
                  title={TITLES[view]}
                  subtitle={
                    logged
                      ? `${account || "已登录"} · ${
                          settings.dry_run ? "演练模式" : "真实提交"
                        }`
                      : "未登录"
                  }
                />,
                "spacer",
                [
                  {
                    label: "运行日志",
                    icon: <IconList />,
                    onSelect: () => setView("logs"),
                  },
                ],
              ]}
            />
          </div>
          <ScrollArea bar={0} className="page-scroll">
            {view === "homework" ? (
              <HomeworkView
                settings={settings}
                homeworks={homeworks}
                selected={selected}
                toggleSelect={toggleSelect}
                refresh={() => refreshHomeworks(statusFilter)}
                statusFilter={statusFilter}
                setStatusFilter={setStatusFilter}
                parseSelected={parseSelected}
                injectSelected={injectSelected}
                startSelected={startSelected}
                stop={stopRun}
                redoOne={redoOne}
                progress={progress}
                jobMessage={jobMessage}
                running={running}
                papers={papers}
                playTts={playTts}
                toast={notify}
              />
            ) : null}
            {view === "account" ? (
              <AccountView
                settings={settings}
                logged={logged}
                account={account}
                deviceCode={deviceCode}
                providerNames={providerNames}
                onLogged={onLogged}
                onAccounts={setAccounts}
                toast={notify}
                addLog={addLog}
              />
            ) : null}
            {view === "voice" ? (
              <VoiceView
                settings={settings}
                onSave={saveSettings}
                toast={notify}
                addLog={addLog}
              />
            ) : null}
            {view === "settings" ? (
              <SettingsView
                settings={settings}
                onSave={saveSettings}
                toast={notify}
                addLog={addLog}
              />
            ) : null}
            {view === "logs" ? (
              <LogView logs={logs} onClear={() => setLogs([])} />
            ) : null}
          </ScrollArea>
        </SidebarInset>
      </SidebarProvider>

      <nav className="mobile-nav" aria-label="主导航">
        {NAV.map((item) => (
          <button
            key={item.id}
            type="button"
            className={view === item.id ? "active" : ""}
            onClick={() => setView(item.id)}
          >
            {item.icon}
            <span>{item.label}</span>
          </button>
        ))}
      </nav>

      <DisclaimerModal
        data={disclaimer}
        onAccept={acceptDisclaimer}
        onReject={() => window.close()}
      />
      <AccountPicker
        accounts={accounts}
        onChoose={chooseAccount}
        onCancel={() => setAccounts(null)}
      />
      <AnswerPicker request={picker} onChoose={chooseAnswer} />
      <ConfirmDialog
        data={confirm}
        onCancel={() => setConfirm(null)}
        onConfirm={() => {
          const action = confirm?.onConfirm;
          if (action) action();
        }}
      />
      {toast ? (
        <div className={`toast ${toast.level}`}>
          <Glass style={{ borderRadius: 16, padding: "10px 14px" }}>
            {toast.message}
          </Glass>
        </div>
      ) : null}
    </div>
  );
}

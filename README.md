# FastETS · Windows + Android 易听说作业助手

一个跨平台的 E听说（ETS100）作业辅助工具：**Windows 桌面端**负责完整解析、语音合成与提交，**Android 手机端**负责登录、解析、悬浮答案，并可直接完成同步词汇作业（含单词跟读）。

本项目基于开源项目 **FastETS**（MIT License）修改与扩展，保留其协议实现与许可证。

## 功能

### Windows 桌面端

- **复用官方登录**：从正在运行的 E听说 客户端（CEF，CDP 端口 10086）读取 Token 与当前 E 卡，不需要输入密码，也不读取密码。
- **自动解析作业**：下载、解密并解析资源包（`content.json` + 官方卷面），支持模仿朗读、听选信息、听独白、角色扮演、询问信息、信息转述、短文跟读等题型。
- **同步词汇**：听音选义 + 单词跟读，答案来自 `g/homework/struct`，通过 `g/homework/score-sync` 提交。
- **语音作答**：Edge TTS 合成 → 16 kHz 单声道 MP3 → Speex → 评分 XML → OSS 上传 → `m/audio/sync-v2` 提交。
- **控分**：目标得分比例、跳过最后 N 题、按段跟读、题型评分类别自动匹配。
- **答案预览与试听**，以及把答案浮层显示在 E听说 客户端窗口内。
- **演练模式**：默认只合成音频，不上传、不提交。
- **界面**：新的原生桌面界面使用 Compose Multiplatform + **Miuix / Material** 组件（与安卓端同一套设计），支持深色模式与主题色；旧的 pywebview + Glisse 界面仍保留。
- **音色克隆（可选）**：
  - **本地 XTTS v2（免费，不付费 API）**：模型不随安装包分发，在「声音」页一键安装依赖、下载（约 1.8 GB）、启动、停止、删除；默认用 GPU 推理，GPU 不可用或推理失败时自动回退 CPU。零样本克隆，只需导入中/英文样本。模型许可为 Coqui Public Model License（仅限非商用）。
  - **MiniMax 云端克隆**（付费 API）。
  - **自建 OpenAI 兼容 TTS 服务**（GPT-SoVITS / CosyVoice / IndexTTS 等）。
- **提交音频可切换**：正常 TTS / 噪音 / 静音。噪音与静音只用于验证提交流程，不产生真实朗读。

### Android 手机端

- **原生 Compose 界面**，内置 **Miuix / Material** 两套主题，设置里可切换；支持跟随系统 / 浅色 / 深色，以及 9 种主题色。
- **手机端获取 Token 的三种方式**（都不需要电脑）：
  1. 手机号 + 密码直接登录（设备需要验证时自动尝试绑定）。
  2. **一键读取**：先在 KernelSU / Magisk 管理器里给本应用授权 root，再打开官方 E听说 登录，然后点账号页「从 E听说 读取 Token（root）」。
  3. **手动读取**：用 MT管理器 打开 `/data/data/com.ets100.secondary/shared_prefs/sys_common_setup_key.xml`，复制 `login_user_token` 的值（`eyJ` 开头）。
  - 也支持 **Shizuku**：安装 Shizuku 并**以 root 启动**、在 Shizuku 里授权本应用后，同一个按钮会自动走 Shizuku；用 ADB 启动的 Shizuku 读不到其他应用的私有数据。
  - 另有电脑端「账号 → 复制 Token」用于跨设备。
- **作业列表与解析**：词汇选择题、口语资源包都能解析并预览答案。
- **悬浮答案**：显示在其他应用上层，可拖动、收起、展开。
- **同步词汇直提**：选择题 + 单词跟读。跟读链路为 Edge 神经语音（系统 TTS 兜底）→ MP3 → OSS → 评分 XML → `g/homework/score-sync`。
- **演练模式默认开启**，真实提交前会再次确认。
- **提交音频可切换**：正常 TTS / 噪音 / 静音。
- **整卷口语作业直提**：与电脑端同一套流程——资源包解析（含官方卷面分值/分段）→ Edge TTS → 评分 XML → OSS → `m/audio/sync-v2` → 上报成绩并提交作业；支持目标得分比例、跳过最后 N 题、演练模式。
  - 与桌面端唯一的差异：本地 XTTS 模型不在手机端部署。

## 免责声明

1. **仅用于学习与研究。** 本项目用于学习客户端与云端接口的通信原理、语音合成与自动化编排方法，不得用于任何形式的正式考试作弊、替考或违反学校规定的行为。
2. **不得替代真实练习。** 使用本工具造成的任何后果（包括但不限于账号封禁、成绩异常、学校处罚、学术诚信问题、第三方索赔）均由使用者自行承担，与作者、贡献者及发布平台无关。
3. **遵守平台协议。** E听说 的用户协议可能禁止反向工程、外挂、非授权接入等行为。使用本项目可能违反相关协议，请自行判断并承担风险。
4. **账号与数据安全。** Token、录制的音频等数据仅保存在本机；请勿将 Token、密码、录音、日志上传到任何公开位置。
5. **软件按“现状”提供。** 不提供任何明示或暗示的担保；接口随时可能变更导致不可用。
6. **删除义务。** 如不同意以上条款，请立即停止使用并删除本项目及其全部副本。
7. **AI 生成与修改。** 本项目的代码、文档与结论由 AI（Qoder）生成与修改，可能包含错误，请在使用前自行审查并自行承担使用风险。

## 使用方法

### Windows

> 推荐直接使用 Release 里的安装包；源码运行需要 Windows、Python 3.13（或 3.11+）、FFmpeg（含 libspeex）。

Release 提供三种 Windows 产物，任选其一：

- `FastETS-Setup-x64.msi`：安装包，带开始菜单与桌面快捷方式。
- `FastETS-Windows-x64.zip`：免安装版，解压后运行 `FastETS/FastETS.exe`。
- `FastETS-Portable-x64.exe`：绿色便携单文件版，双击即用，无需安装、无需管理员权限（首次运行会把应用解压到 `%LOCALAPPDATA%\FastETS-Portable\<版本>`）。

三种产物都内置了 Python 后端与 FFmpeg，启动时自动拉起本地服务，不需要另装 Python。

从源码运行：

1. 安装依赖：
   ```bash
   python -m venv .venv
   .venv\Scripts\pip install -r app/requirements.txt
   ```
2. 启动桌面程序：
   ```bash
   .venv\Scripts\python app\run.py
   ```
3. 在 E听说 中正常登录，然后在 FastETS 中点击“读取客户端 Token”。
4. 刷新作业列表 → 勾选作业 → “解析选中作业”，可预览与试听答案。
5. 在设置中调整语速、目标得分比例、跳过最后 N 题。**演练模式默认开启**，确认流程无误后关闭它才会真实提交。
6. 点击“完成作业”。真实提交前会弹出确认框；提交结果以 E听说 客户端内的分数为准。

### Windows 原生界面（Miuix / Material）

安装包已内置后端，直接运行即可。下面是从源码开发时的手动启动方式：

```bash
# 1. 启动本地 API（复用现有 Python 核心）
python app/run_api.py

# 2. 启动原生桌面界面
cd desktop
gradle run
```

界面通过本地 HTTP JSON API 调用核心，作业、账号、声音、设置、日志五页与安卓端一致；「声音」页可管理本地 XTTS 模型。

### Android

> 需要 Android 12 及以上，授予“显示在其他应用上层”权限。

1. 从 Releases 下载 `FastETS-Mobile.apk` 安装。
2. 登录：手机号 + 密码，或粘贴电脑端复制的 Token。
3. 选作业 → **解析选中作业** → **显示答案**（悬浮窗）。
4. 要直接完成同步词汇作业：关闭演练模式后点“完成作业”，选择题会提交选项，跟读题会合成语音并回传。

Release 里提供四个文件：

- `FastETS-Setup-x64.msi`：Windows 安装包
- `FastETS-Windows-x64.zip`：Windows 免安装版
- `FastETS-Portable-x64.exe`：Windows 绿色便携单文件版
- `FastETS-Mobile.apk`：Android 主应用

## 目录结构

```
app/                 # Windows 桌面端（Python）
  fastets/
    core/            # 协议、解析、TTS、提交、CDP 会话
    voice/           # Edge / MiniMax / OpenAI 兼容 / 本地 XTTS v2（含模型管理）
    ui/              # pywebview 桌面界面与桥接
    jobs/            # 后台任务
  tests/             # 自检脚本
  docs/              # 协议笔记
  packaging/         # 打包脚本（PyInstaller 规格、便携版启动器）
android/             # Android 主应用（Kotlin + Compose）
  app/               # Miuix / Material 界面、协议、解析、TTS、OSS、提交
ui-react/            # 旧版 pywebview 桌面界面源码
desktop/             # 新的原生桌面界面（Compose Multiplatform，Miuix / Material）
```

本地缓存与配置默认位于 `%APPDATA%\FastETS`，不会写入仓库。

## 鸣谢与参考来源

- **FastETS**（MIT License）— 本项目的上游基础，提供了协议封装、资源包解密、评分与提交流程。原始版权归 FastETS contributors 所有，见 [LICENSE](app/LICENSE)。
- **[laststudio/Fuck_ets100](https://github.com/laststudio/Fuck_ets100)** — 提供了客户端答案提取与自动完成的思路参考。
- **ETSToolbox、HwlloETS、ETSHelper、FuckETS / ets-helper** 等社区项目 — 提供了注入、虚拟麦克风与 TTS 朗读方向的早期探索。
- **Edge TTS**、**MiniMax**、**FFmpeg / libspeex**、**pywebview**、**requests**、**aiohttp** — 本项目使用的开源组件与服务。
- **Coqui XTTS v2 / [coqui-tts](https://github.com/idiap/coqui-ai-TTS)** — 本地免费零样本音色克隆模型（Coqui Public Model License，仅限非商用）。
- **[i-am-dhruv/edge-tts-kotlin](https://github.com/i-am-dhruv/edge-tts-kotlin)**（MIT）— Android 端 Edge 神经语音与 `Sec-MS-GEC` v2。
- **[naman14/TAndroidLame](https://github.com/naman14/TAndroidLame)** — Android 原生 LAME MP3 编码。
- **[compose-miuix-ui/miuix](https://github.com/compose-miuix-ui/miuix)**（Apache-2.0）— Miuix 组件库。
- **[chenaizhang/KernelSU-Style-UI-Kit](https://github.com/chenaizhang/KernelSU-Style-UI-Kit)** — Miuix / Material 双风格的视觉参考。

感谢上述项目与作者。若本项目参考了你的工作但未列出，请通过下方邮箱告知。

## 侵权联系

本项目为学习用途的非官方项目，与 广州讯飞易听说网络科技有限公司 / 科大讯飞 无任何关联。

如本项目的内容侵犯了你的合法权益，请发送邮件至 **no.miaoyu@gmail.com**，说明具体内容与权利依据。核实后将立即删除或修改相关内容。

## License

本项目沿用上游 **MIT License**，详见 [app/LICENSE](app/LICENSE)。使用或分发时请保留原始版权声明。

# 云笺 Workspace

面向 Android 平板的本地编辑器和 Git 工作台。把仓库下载到平板，断网时也能阅读、编辑和提交。重新联网后，可以在应用里核对差异、拉取更新和推送到 GitHub。

[下载 Android 安装包 · 1.0.0 · 4.87 MiB](https://github.com/YHyy-ops/yunjian-workspace/raw/refs/heads/main/downloads/Yunjian-Workspace-1.0.0.apk) · [所有版本](https://github.com/YHyy-ops/yunjian-workspace/releases) · [编译与发布](docs/BUILD.md) · [第三方许可](THIRD_PARTY_LICENSES.txt)

![云笺首页，示例为本地随手记](docs/home.png)

## 安装

1. 在平板点上方的安装包链接，或打开 [最新版本](https://github.com/YHyy-ops/yunjian-workspace/releases/latest)，点击发布说明开头的「下载安卓安装包」。请选 `.apk` 文件，`Source code` 压缩包供开发者使用。
2. 点开下载的 APK，按 Android 系统提示确认安装。首次安装时，系统可能要求对当前浏览器或文件管理器开启「允许安装此来源的应用」。安装后可以关闭该权限。
3. 打开云笺，点「随手记」直接开始使用。无需运行电脑、服务器或终端。

支持 Android 9 及以上的平板和手机，建议使用 Android 12 及以上系统并保持系统 WebView 更新。应用只声明联网权限。导入和导出由 Android 文件选择器完成。

### 系统 WebView 暂时不可用时

云笺内置独立的安卓基础编辑器。完整界面无法加载时会尝试切换到基础编辑器。启动较久时也可以点「打开基础编辑器」。首次启动后，在支持快捷方式的桌面上长按应用图标，选择「基础编辑器」即可直接进入。

基础编辑器可以浏览已保存到这台设备的仓库，筛选、新建、编辑和导出文本。它和完整模式共用文件和保存历史。离开前请点「保存」。完整版里尚未保存到文件的草稿需要在完整版中恢复。若需 Markdown 预览、PDF 或 Git 同步，请先更新系统 WebView，再点「完整模式」。

## 从 GitHub 开始

- **公开仓库**　点「添加仓库」，填写 `owner/repo` 或 GitHub HTTPS 地址，确认克隆。云笺下载默认分支和该分支的历史，初次下载请保持应用运行。
- **私有仓库和推送**　点首页右上角「连接 GitHub」。在 [GitHub](https://github.com/settings/personal-access-tokens/new?name=Yunjian%20Workspace&contents=write&metadata=read) 创建细粒度个人访问令牌，选择需要的仓库。克隆和拉取需要 Contents 读取权限，推送需要读写权限。只在应用的原生密码框粘贴令牌。已授权的仓库可在首页刷新。
- **仅本机使用**　选择「添加仓库 → 本地新建」。本地仓库支持在设备上提交。若计划推送到 GitHub，请先在那里创建仓库，再在云笺克隆。支持空仓库的首次提交。

### 首次连接 GitHub

1. 在「连接 GitHub」中点「在 GitHub 创建令牌」。在浏览器里登录 GitHub，设置名称和到期时间。在 **Resource owner** 选择仓库所属账号。
2. 在 **Repository access** 选择 **Only select repositories**，勾选准备在平板上处理的仓库。在 **Repository permissions → Contents** 选择 **Read-only** 或 **Read and write**。无需为云笺授予账号管理权限。
3. 创建后复制令牌，回到云笺，点「输入令牌 → 验证并连接」。请勿将令牌写进仓库或发到聊天中。若组织需要审批，待授权生效后再刷新。
4. 在首页刷新清单，或点「添加仓库」输入仓库地址。初次使用可以先克隆公开项目 `YHyy-ops/yunjian-workspace`，体验离线阅读。云端服务中未提交或未推送的文件不会自动出现在平板上。

### 保存与版本管理

1. 开始工作前，点「Git 同步」检查 GitHub 更新。有新提交时核对变化，再确认拉取。
2. 在平板上保存文件。每次覆盖文本前会保留原内容，可从「更多操作 → 保存历史」找回最近 20 份。
3. 在「Git 同步」里点击文件名看差异，勾选需要的文件，填写说明并提交。这一步只写入本地 Git 仓库。
4. 点击「推送到 GitHub」，检查仓库名、分支、全部待推送提交和文件列表，然后确认。应用不做强制推送。两端均有更新时，先拉取并确认合并。合并预检发现冲突时停止，工作区保持原样。

![分栏编辑 Markdown 与公式](docs/editor.png)

<details>
<summary>查看 Git 同步示例</summary>

![只勾选 README.md，保留另一个文件在工作区](docs/git.png)

示例中的「随手记」只在本机保存。通过 GitHub 克隆的项目还会显示「拉取更新」和「推送到 GitHub」。令牌缺少写权限、已过期或分支受保护时，远端可能拒绝推送。请先保留本地提交，核对账号权限和分支规则，再刷新同步状态。

</details>

### 文件和离线数据

支持 Markdown 分栏预览、KaTeX、常见代码高亮、图片、PDF 翻页与文本提取。支持编辑不超过 2 MB 的 UTF-8 文本。可从「更多操作」导入单个文件或导出当前文件。平板连接键盘时，可用 Ctrl+S 保存、Ctrl+K 搜索文件、Ctrl+F 查找正文。

应用将仓库、历史、草稿和账号放在本机沙盒中。GitHub 凭据由 Android Keystore 保护。断开账号会清除本机凭据，已克隆的项目仍在设备上。如需撤销访问，请在 GitHub 删除对应令牌。应用不收集分析数据。确认推送后，提交内容和署名会进入目标仓库，公开仓库中的提交对所有人可见。

**清除应用数据或卸载会删除本地副本、未推送的提交、草稿和保存历史。** 请提前推送或导出重要文件。当前版本不提供分支切换、Git LFS、子模块管理或手动冲突解决。敏感文件和多数隐藏文件不会显示。请勿把本地唯一副本当作备份。

## 版本更新

点击首页的「检查更新」。应用匿名读取此仓库的 `updates/stable.json`，发现更高版本时显示版本、大小、校验值和下载入口。下载 APK 后点开并选择「更新」，保留原应用及本地数据。Android 会校验包名与签名。不要为了升级而卸载旧版本。

正式包名为 `io.github.yhyyops.yunjian`。首次安装前可核对 APK 的 SHA-256 和签名证书。正式签名证书 SHA-256 指纹如下。

```text
e163f9eefb118b03c22c3260ef214447beb8716f185fcd82922f1f635badf445
```

## 开发

Vue 3、CodeMirror、KaTeX 与 PDF.js 界面打包到 APK 中，通过 Android WebView 加载。Java 层负责文件访问、版本历史、系统文件选择器、Keystore 和 JGit。仓库内容不会作为可执行网页加载。

项目不包含个人仓库、用户配置、私钥或访问令牌。详见 [构建手册](docs/BUILD.md)。

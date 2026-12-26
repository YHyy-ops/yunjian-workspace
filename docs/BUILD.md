# 编译与发布

使用 Linux、JDK 17 或 21、Node.js 22.12+ 或 24、Python 3.10+，安装 Android SDK Platform 35 与 Build Tools 35.0.0。将 `ANDROID_HOME` 指向 SDK 根目录，确保 `javac`、`java`、`keytool` 和 `jar` 在 PATH 内。

## 编译调试包

```sh
npm ci --ignore-scripts
python3 tools/build.py
```

构建脚本使用 AAPT2、D8、zipalign 和 apksigner。Java 依赖从 Maven Central 下载，按 `tools/dependencies.lock` 中的 SHA-256 核对。前端通过 `package-lock.json` 锁定。调试版使用 `.debug` 后缀和本地调试签名，与正式版分开安装。

## 测试

```sh
python3 tools/build.py --test
npm run build
python3 -m pip install playwright reportlab
python3 -m playwright install chromium
python3 tests/ui.py
```

文件和 Git 集成测试使用临时目录、独立仓库和模拟远端，覆盖首次提交、选择性提交、旧版本拒绝、快进、非冲突合并及冲突预检。界面测试使用本地 Java 后端、合成文档和临时 Git 裸仓库。测试从界面克隆、提交、推送，再用第二个工作副本检验提交并写入新内容，最后从界面拉取，核对编辑器包含两端的修改。界面回归还会检查收藏、换封面、三种背景、文稿翻页、分栏位置、图片返回和逐段提交，并核对切换文件或刷新后跳过的片段仍在工作区。运行后可查看 `build/screens`。不会调用任何个人账号。

1.2.0 的界面回归覆盖开书中途返回、减少动态效果、平板与抽屉布局切换、文件书签、大纲跟随、长文阅读位置、窄栏格式菜单、光标和撤销历史，以及模拟账号的连接、更换与断开。原生测试使用无效占位文本，检查令牌窗口的截屏保护、禁用自动填充、失败清空和取消操作。切勿将个人令牌用于测试。

原生测试会主动重建两次 Activity。在编辑中重建时，检查未保存的正文和选区。提交后重建时，重新读取 Git 状态并检查提交历史。原生编辑器的临时状态只在进程内传递，不写入系统状态包，不保留令牌输入，也不会自动重放网络操作。

如需直接验证正式包内的界面资源，可使用 `python3 tests/ui.py --apk build/Yunjian-Workspace-1.2.0.apk`，版本变化时请替换文件名。这会从 APK 中读取界面，在 Chromium 中连接临时 Java 测试后端。Android 原生启动与触摸需另行在模拟器或设备上验证。

如需在联网环境验证公开仓库，执行 `python3 tools/build.py --github`，它只读取项目元数据、克隆和检查状态。加 `--update` 可在实际收到 Git 对象后中止另一次临时克隆、检查目录清理，并核对版本清单。随后按安卓客户端相同的 HTTPS 跳转策略匿名下载已发布的 APK，验证进度、长度和 SHA-256。

要在测试 AVD 上复测文件和 Git 核心，启动 Android 模拟器并安装 SDK Platform Tools 后执行以下命令。测试包只在模拟器的临时目录运行，不写入正式应用的数据目录。

```sh
ANDROID_SERIAL=emulator-5554 python3 tools/device_tests.py
```

原生界面测试需要 Android 10 或更高版本的独立模拟器。先编译调试包，再在没有安装云笺调试版或测试程序的模拟器上运行以下命令。测试用 Android Instrumentation 模拟上次启动中断，从主入口验证能进入原生编辑器，用合成图片和示例文字核对图片预览、编辑保存、差异、选择性提交、新建文件与仓库。测试还会在中文子目录中创建 36 个文件，滚动至列表末尾，按部分路径过滤，再打开命中的文档核对正文。它不会清空已有应用或使用发布签名。

```sh
python3 tools/build.py
ANDROID_SERIAL=emulator-5554 python3 tools/native_ui.py
```

### Word 离线预览回归测试

`LegacyWord` 按复合文档的活动文本分段表读取 Word 97–2003 主体，跳过域指令和已识别的隐藏、删除片段。`DocxReader` 只读取所需的压缩包条目，使用 SAX 解析文档、样式、编号和图片关系。它不解包到磁盘。两种格式均返回结构化数据，完整模式只渲染文本节点和本机图片，基础模式由安卓原生列表按需排版。

- `python3 tools/build.py --test` 及 `tools/device_tests.py` 运行相同的合成文档测试。覆盖中文与混合编码、普通扇区与小扇区、表格、标题、列表、图片校验、只读保护、损坏输入、外部引用、XML 声明和解压限制。
- `tests/ui.py` 验证两类文档的只读入口、跨字形查找、字号、横竖屏、插图放大、跳转、损坏文件导出和切换到 PDF。`tests/native/NativeSmoke.java` 在调试版中创建 DOCX，核对文字、表格和内嵌图片，再比较原文档字节。
- 文件最大 64 MiB。DOCX 主体 XML 最大 16 MiB，结构化正文约 3 MiB，最多 32 张嵌入式位图，合计 32 MiB，每张最大 6 MiB 和 1200 万像素。DOC 主体上限为 100 万个 UTF-16 码元，预览数据不超过 3 MiB。文档解析旨在阅读正文，不适用于精确分页、审阅全部修订或判断文件中是否包含隐藏信息。
- 请使用合成数据制作示例和截图。真实私有文档不得加入测试夹具、APK 或发布目录。

### 应用内更新和仓库清理回归测试

- `CoreTests` 在元数据读取、临时 Git 仓库初始化、展开大文件时分别取消。还会测试已完成的任务、过期任务编号、清理中断恢复、未提交改动和本地提交警告、重复克隆、删除范围及符号链接。删除只会读取本机 Git 状态。先把项目移出工作区，清空后留下空目录，完整模式按项目编号清除草稿并确认完成。
- 更新测试覆盖受限的 HTTPS 来源、文件大小、流式摘要、下载中断、重复选择或版本不符。网页层只能选择已检查的版本号。原生层在私有缓存中校验 APK，检查当前应用和候选包的签名、包名与版本，写入安卓安装会话时再校验一次。安装组件和回调接收器均不对外导出。
- 安卓 12 及以上申请 `USER_ACTION_NOT_REQUIRED`，仍需处理系统要求的交互。首次请求安装权限后从系统设置返回，按实际授权状态继续或提示重试。检查未授权、取消授权、允许来源、取消安装及升级保留文件等路径，分别测试完整模式与基础编辑器。自更新测试应使用同一调试密钥签名的低版本和高版本 APK，隔离于正式应用。严禁分发调试包或将调试更新源编入正式包。
- 在 `tests/ui.py` 中用合成仓库验证收起后取消、重试、删除确认、草稿隔离、重新克隆，及版本面板只向安卓提交选定版本号。在 `tools/native_ui.py` 中测试原生删除时先取消再确认，并核对另一仓库仍可读取。

### 安卓大文件回归测试

桌面 Java 和安卓关闭解压流的行为有差异。请使用上方的 `device_tests.py` 在安卓上测试大文件。测试会创建一个超过 2 MiB 的二进制附件，经过本地 Git 远端推送、拉取和完整克隆，再逐字节核对文件并检查工作区。测试不读取个人仓库。

云笺使用的 JGit 5.13 会在归还解压器时调用 `Inflater.reset()`。部分 Android 实现会在关闭 `InflaterInputStream` 时提前释放外部传入的解压器，导致这里抛出 `Inflater has been closed`。从 1.0.3 起，安卓构建在 `app/src/androidCompat` 中提供同一接口，每个读取器按需获取独立的解压器，用完后直接释放。大文件仍按流读取，阈值仍为 2 MiB。

`tools/build.py` 中的 `android_dex` 供 APK 和模拟器测试共用。脚本验证原始 Maven 包的 SHA-256，生成临时 D8 输入时只排除上游的 `org/eclipse/jgit/lib/InflaterCache.class`，用安卓实现替代。桌面测试继续使用原始 JGit。升级 JGit 时要复查这一接口、解压器的生命周期和 Android 回归结果，确认上游已经兼容后再移除适配。

### 启动中断恢复

首次启动完整界面前，`StartupGuard` 在 Android 的 `noBackupFilesDir` 下创建 `web-starting` 空文件。仓库首页完成首次读取并挂载后，`homeReady()` 通知安卓清除标记。若系统 WebView 在此之前连同应用进程一起退出，下次启动便直接进入基础编辑器。点「完整模式」会重试。桌面快捷方式可绕过 WebView，打开快捷方式不会清除未完成的标记。标记不含文件内容、仓库信息或账号数据。

启动画面由 Android 本地绘制，在首页首帧可见后退出。它不会延迟首页加载或改变启动保护。应用内关闭「界面动效」时，WebView 与下次启动的原生画面都会采用静态展示。验证时还应在系统开启减少动态效果，并测试启动中途旋转屏幕和切到后台。

发布前请检查普通启动、初始化中断后的二次启动、手动恢复完整模式，以及从快捷方式直接进入基础编辑器。界面测试会检查在首次加载和刷新后，首页均能发送就绪回调。实际系统 WebView 的渲染行为仍需在设备上核对。

## 正式版

`app/src/main/AndroidManifest.xml` 中的 `versionCode` 必须递增，`versionName` 与 `package.json`、`package-lock.json` 保持一致。正式签名由维护者单独保管。不可将密码、密钥库或访问令牌放入此仓库、GitHub Release 或 APK。

使用仓库外的 PKCS12 文件，别名为 `yunjian`。命令只读取环境变量中的口令，构建完成后清除它。

```sh
export YUNJIAN_STORE=/private/path/yunjian.p12
read -rs -p '签名密码 ' YUNJIAN_PASSWORD
export YUNJIAN_PASSWORD
python3 tools/build.py --check-signer && python3 tools/build.py --release
unset YUNJIAN_PASSWORD YUNJIAN_STORE
```

云端构建时也可在私密变量中设置 `YUNJIAN_STORE_B64` 和 `YUNJIAN_PASSWORD`。前者为原 PKCS12 的 Base64 内容，和 `YUNJIAN_STORE` 二选一。Base64 仍是私钥材料，禁止写入聊天、仓库、普通环境配置或构建日志。脚本在编译前移除子进程不需要的签名变量，仅在签名阶段使用私有临时目录，并对照既有证书指纹核验。

### 在另一台机器签名

可以把签名密钥留在原设备。保留本次构建的未签名文件，签名完成前不要重新编译覆盖它。下面的示例使用 Android Build Tools 中的 apksigner，按提示在本机输入密码。

```sh
python3 tools/build.py --unsigned
python3 tests/ui.py --apk build/Yunjian-Workspace-1.2.0-unsigned.apk
apksigner sign --ks /private/path/yunjian.p12 --ks-key-alias yunjian \
  --v1-signing-enabled false --v2-signing-enabled true --v3-signing-enabled true \
  --v4-signing-enabled false --out Yunjian-Workspace-1.2.0.apk \
  build/Yunjian-Workspace-1.2.0-unsigned.apk
python3 tools/verify_release.py --import-signed Yunjian-Workspace-1.2.0.apk
python3 tools/verify_release.py --manifest build/latest.json
```

跨机器只需传递 APK。导入命令验证正式签名、包信息、权限和对齐，并逐项比对原构建内容，成功后在 `build/` 生成 APK、摘要和清单。未签名包和调试包均不能发布。

### 发布核对

1. 用 `apksigner verify --verbose --print-certs` 核对签名证书，再用 `zipalign -c -P 16 4` 验证对齐。使用与之前相同的证书。用测试设备分别进行首次安装、覆盖安装和数据保留测试。
2. 创建 `v主版本.次版本.补丁号` 的 GitHub Release 草稿。优先使用附件发布 `build/Yunjian-Workspace-版本号.apk` 及同名的 `.sha256` 校验文件。若附件接口不可用，将这两个文件单独复制到仓库的 `downloads/` 目录并提交到 `main`。仅添加正式签名的文件，每个版本使用新文件名。
3. 验证公开下载的 APK 与构建产物逐字节一致后，将 `build/latest.json` 复制到 `updates/stable.json` 并提交至 `main`。若使用 `downloads/` 目录，需在清单顶层增加 `"repositoryDownload": true`。应用检查约定文件名、校验值格式与版本号。更新 README 和发布说明首行中的下载链接，将发布标签指向本次提交并发布。
4. 在旧版本中点「检查更新」，确认版本和下载内容与公开 APK 一致。1.0.3 及以前从浏览器打开下载包，1.0.4 起点「立即更新」进入原生安装流程。安装新版本后，检查项目、保存历史和设置是否保留。

安装 Android Build Tools 后可以离线复查正式包。使用当前版本对应的源码和校验文件。在发布前执行 `python3 tools/verify_release.py --manifest build/latest.json`，在本仓库的 `downloads/` 模式下发布后可直接执行 `python3 tools/verify_release.py`。也可传入已下载的 APK 路径。脚本检查尺寸、摘要、正式签名、包名、版本号、权限和必要文件。

第三方构建者应使用自己的应用 ID、签名和更新仓库。仓库位置由 `Hub.java` 和 `Workspace.vue` 中的发布链接指定。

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

文件和 Git 集成测试使用临时目录、独立仓库和模拟远端，覆盖首次提交、选择性提交、旧版本拒绝、快进、非冲突合并及冲突预检。界面测试使用本地 Java 后端和合成文档。运行后可查看 `build/screens`。不会调用任何个人账号。

如需在联网环境验证公开仓库，执行 `python3 tools/build.py --github`，它只读取项目元数据、克隆和检查状态。发布之后可加 `--update`，核对新旧版本检查结果。

要在测试 AVD 上复测文件和 Git 核心，启动 Android 模拟器并安装 SDK Platform Tools 后执行以下命令。测试包只在模拟器的临时目录运行，不写入正式应用的数据目录。

```sh
ANDROID_SERIAL=emulator-5554 python3 tools/device_tests.py
```

## 正式版

`app/src/main/AndroidManifest.xml` 中的 `versionCode` 必须递增，`versionName` 与 `package.json`、`package-lock.json` 保持一致。正式签名由维护者单独保管。不可将密码、密钥库或访问令牌放入此仓库、GitHub Release 或 APK。

使用仓库外的 PKCS12 文件，别名为 `yunjian`。命令只读取环境变量中的口令，构建完成后清除它。

```sh
export YUNJIAN_STORE=/private/path/yunjian.p12
read -rs -p '签名密码 ' YUNJIAN_PASSWORD
export YUNJIAN_PASSWORD
python3 tools/build.py --release
unset YUNJIAN_PASSWORD
```

1. 用 `apksigner verify --verbose --print-certs` 核对签名证书，再用 `zipalign -c -P 16 4` 验证对齐。使用与之前相同的证书。用测试设备分别进行首次安装、覆盖安装和数据保留测试。
2. 从对应源码提交创建 `v主版本.次版本.补丁号` 的 GitHub Release，附上 `build/Yunjian-Workspace-版本号.apk` 及同名的 `.sha256` 校验文件。
3. 验证公开下载的 APK 与构建产物逐字节一致后，将 `build/latest.json` 复制到 `updates/stable.json` 并提交至 `main`。应用仅接受约定文件名、有效校验值与更高版本号。
4. 在旧版本中点击「检查更新」，确认链接指向刚发布的 APK。安装新版本后，检查项目、保存历史和设置是否保留。

第三方构建者应使用自己的应用 ID、签名和更新仓库。仓库位置由 `Hub.java` 和 `Workspace.vue` 中的发布链接指定。

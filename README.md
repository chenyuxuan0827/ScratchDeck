# ScratchDeck

[![Android CI](https://github.com/chenyuxuan0827/ScratchDeck/actions/workflows/android.yml/badge.svg)](https://github.com/chenyuxuan0827/ScratchDeck/actions/workflows/android.yml) · [下载 APK / Releases](https://github.com/chenyuxuan0827/ScratchDeck/releases/latest) · [MIT](LICENSE) · [硬件版 ScratchDeck-HW](https://github.com/chenyuxuan0827/ScratchDeck-HW)

一台离线的 Android 双唱盘。拖动黑胶唱片可以正反向搓碟，拖动波形可以跳到下一拍。两盘各有播放、循环、变调、刹车和倒带，混音用等功率交叉推子。界面支持手机和平板横竖屏。

![ScratchDeck 横屏：粉色 A 盘和蓝色 B 盘，中间是交叉推子](docs/console.png)

## 第一次混音

1. Android 8.0 及以上设备下载 [Releases](https://github.com/chenyuxuan0827/ScratchDeck/releases) 中的 APK。**v1.2 为临时签名，后续正式版改用固定证书**。从 v1.2 切换时无法直接覆盖，先备份再卸载。卸载会删除应用数据。
2. 先不授权曲库。播放 A 盘的内置演示，按住唱片再向后拉，松手恢复播放。拖动波形可快速定位。
3. 点「曲库」给 B 盘选一首本地音乐。启动 B 盘，把推子从 A 滑向 B，再点「推子回中」。两根柱子表示增益，并非实时电平。
4. 点变调数值归零。用「刹车」让唱盘减速停下，或用「倒带」做一次回甩。

演示音乐由 `DemoTrack.java` 合成。扫描本地曲库需要媒体读取权限，也可通过系统文件选择器打开音频。应用未声明网络权限。整曲解码为 PCM，超长音频受可用内存限制；不提供后台播放服务。

## 构建与测试

Linux、Bash 4.4+、Python 3、JDK 17。设置 `JAVA_HOME` 指向 JDK，`ANDROID_HOME` 指向装有命令行工具的 Android SDK。无需 Gradle 或第三方运行库。

```bash
"$ANDROID_HOME/cmdline-tools/latest/bin/sdkmanager" 'platforms;android-34' 'build-tools;34.0.0'
bash tools/run-core-tests.sh
bash tools/test-layout.sh
bash tools/build.sh
```

输出 `dist/ScratchDeck.apk`。脚本用 `aapt2`、`javac`、`d8` 打包，再执行对齐、签名与校验。`build/` 内是本地测试密钥及口令，不要提交、分享或用于正式商店发行。保留它们可复用本地签名。

前两项只需 JDK 和 Python。核心测试覆盖重采样、推子增益、反向搓碟、循环边界和随机手势；布局测试检查旋转策略和 23 种窗口。运行核心测试后也可离线生成试听音频：

```bash
"$JAVA_HOME/bin/java" -cp build/core-classes:build/test-classes ScratchDemo build/scratch.wav
```

## 代码导航

| 路径（相对 `app/src/main/java/com/nous/scratchdeck/`） | 职责 |
| --- | --- |
| `audio/ScratchEngine.java` | 唱盘位置、速度、手势跟随与效果 |
| `audio/MixOutput.java`、`audio/MixGains.java` | 双盘混音、交叉推子与音频输出 |
| `audio/AudioDecoder.java`、`MusicLibrary.java` | 本地解码、曲库与选曲 |
| `ConsolePlan.java`、`ConsoleView.java` | 横竖屏布局 |
| `Turntable.java`、`WaveformView.java` | 绘制与触控 |

## 发版

合并到 `main` 和提交 PR 时运行 [Android 工作流](.github/workflows/android.yml)。更新清单中的 `versionCode` 和 `versionName` 后，推送匹配的 `v版本号` 标签，或在 Actions → Android → Run workflow 选择 main 并勾选发布。发布前更新 `RELEASE.md`。测试与验签通过后，工作流发布 APK 和 SHA-256 校验文件。不要重复发布同一版本。

### 签名校验

正式 APK 以 Releases 附件为准。普通 CI 产物只用测试签名。手动运行 main，取消勾选发布，可单独检查签名且不创建标签。发布任务需要仓库 Secret `SCRATCHDECK_RELEASE_BUNDLE`（Base64 编码的 DER PKCS#8 私钥和 Base64 编码的 PEM 证书，中间用一个英文句点分隔）。复刻项目请生成自己的密钥，并同步修改工作流和此处的证书指纹。不要将私钥提交到仓库。

使用 Android SDK 的 `apksigner verify --print-certs` 核对正式版证书 SHA-256：

`2d707c32163c9506f0ef015d36d57a0f4819d1f53d13a97f51fe129632e3ea41`

## English

ScratchDeck is an offline dual-deck DJ app for Android 8+. It pairs touch-driven scratching with independent waveform seeking, pitch, loops, brake and backspin. Try the synthesized track without granting music-library access. The Java audio engine and layout tests run on a desktop JVM. See [Releases](https://github.com/chenyuxuan0827/ScratchDeck/releases) for APKs. A hardware edition (ESP32-S3 turntable mainboard, enclosure and firmware pin map) lives in [ScratchDeck-HW](https://github.com/chenyuxuan0827/ScratchDeck-HW). Releases after v1.2 use a stable signing certificate. Preview builds use unrelated test keys.

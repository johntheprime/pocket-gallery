# PocketGallery

**本地优先的照片管理。在照片文字中搜索，同时发现相似的画面——一次私密的端侧搜索完成。**

PocketGallery 是一款 Android 相册管理应用，把离线 OCR、视觉相似搜索与安全压缩融为一体。无需账号、无需云端，也没有 `INTERNET` 权限——照片始终留在你的手机上。

设计决策与背景：[docs/CONTEXT.md](docs/CONTEXT.md)。
构建顺序与路线图：[PLAN.md](PLAN.md)。
英文版本：[English](README.md)。

## 功能

1. **搜照片里的文字** — 离线 OCR 识别截图、收据、笔记和文档中的文字，无需手动打标签。
2. **找相似的画面** — 端侧向量模型发现相关照片与相似画面，按“看起来像什么”探索图库。
3. **一次搜索，两种线索** — 文字匹配与视觉相似度汇聚在同一组结果中，随时可用。
4. **放心压缩** — 压缩照片的同时把原图保存在 `PocketGallery Originals`，随时恢复；只有明确确认“释放原图”后才会删除备份。
5. **隐私优先** — 没有 `INTERNET` 权限，OCR 模型与向量模型全部内置并本地运行，任何内容都不会上传。
6. **为真实图库打造** — 按月浏览、快速滚动、多选，三个清晰入口（照片 / 压缩 / 搜索），语言即时切换，浅色与深色主题。

## 状态

当前发行版本：**1.0.0**。各条目的实现、测试、构建与提交跟踪见 [docs/TODO.md](docs/TODO.md)，修复记录见 [docs/FIXES.md](docs/FIXES.md)。

## 发布

签名 APK 由 [`.github/workflows/release.yml`](.github/workflows/release.yml) 发布。推送与 `versionName` 匹配的标签（例如 `v1.0.0`）或手动运行工作流；发行说明位于 `.github/release-notes/v<version>.md`。签名密钥说明见 [secrets/README.md](secrets/README.md)。

## 构建

JDK 17（macOS 上直接运行 Gradle 需要 Android Studio 自带的 JBR）、Android SDK 34、Gradle 8.5、AGP 8.3.0、Kotlin 1.9.20。

```bash
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"  # 仅 macOS 直接运行 gradle 需要

./gradlew test assembleDebug      # 验证
./scripts/build-release.sh        # 签名发行版（需要 secrets/keystore.properties）
./scripts/build-release.sh --adb  # 构建并直接安装到已连接的 ADB 设备
./scripts/adb-wireless.sh connect # 通过 Wi-Fi 自动发现设备
./scripts/adb-wireless.sh install-debug    # 构建并通过 Wi-Fi 安装调试版
./scripts/adb-wireless.sh install-release
./scripts/adb-wireless.sh logcat  # 或者：crash
```

`local.properties` 被 git 忽略，需要填写 `sdk.dir=…`。

## 目录结构

```
app/          应用（Kotlin + Compose M3 + Room，单模块）
docs/         CONTEXT.md（所有背景与决策），PLAN.md 在根目录
scripts/      adb-wireless.sh（Wi-Fi ADB），build-release.sh（签名发行版）
secrets/      密钥材料，被 git 忽略，README 除外
```

## 约定

- Kotlin + Jetpack Compose（Material 3，Material You 动态色 + 深色主题）+ Room。
- 界面支持英文、简体中文与繁体中文（默认中文 `values/`）。
- 一次提交一个话题；每次提交前运行 `./gradlew testDebugUnitTest assembleDebug`。
- 始终离线：依赖可能联网时使用离线变体（ML Kit 用 "bundled"，不要用 "latest" 或 "thin"）。

## 多语言

界面自带英文、简体中文与繁体中文三套字符串。README 本身也是双语：本文件为中文，英文见 [README.md](README.md)。代码中的各语言字符串目录保持同步——一次提交一个话题。

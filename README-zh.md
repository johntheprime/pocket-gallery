# PocketGallery

**你的照片，可以按画面里的文字搜索，也可以按相似画面来发现。** 一款私密、本地优先的 Android 相册。

PocketGallery 能读懂截图、小票和文档里的文字，找出视觉上相似的照片，并在不丢失原图的前提下压缩大图。无需账号、无需云端，也没有 `INTERNET` 权限——OCR、向量检索与压缩全部在手机上完成。

**先体验再安装：** 用浏览器打开 [交互式 UX 原型](docs/ux-prototype.html)，用合成数据完整体验照片、压缩、搜索、看图与设置流程。

设计决策与背景：[docs/CONTEXT.md](docs/CONTEXT.md)。英文版本：[English](README.md)。

## 你能用它做什么

- **搜照片里的文字。** 离线 OCR 为截图、小票、笔记与文档建立索引，上个月的小票一句话就能找到，无需手动打标签。
- **看清由哪个引擎识别，并能对比结果。** 照片信息展示 OCR 引擎与模型；“对比 OCR 引擎”可预览其他引擎的结果并与已保存文字高亮对照，满意后再采用。
- **找长得像的照片。** 端侧图像向量把相似画面聚在一起，不依赖任何文字信息也能“找相似的”。
- **一次搜索，两种答案。** 文字匹配与语义相关照片同屏呈现，按相关度排好，点开即看。
- **顺着照片一路漫游。** 打开一张照片，按相似度分组查看相似结果，再“关联相邻照片”进入它周围的图库，并且可以继续关联下去；每一步都可以返回。
- **直接从照片上选字。** 长按照片里的文字并拖动扩展选区，“复制”拿到的就是精确字符。
- **按你的方式压缩。** 默认先压缩文字较多的推荐批次，也可以压缩全部可压缩照片，或按月、按文件夹、按最少文字量切分；每次运行都有进度，随时可以取消。
- **原图始终保留。** 压缩后的全质量原图保存在 *PocketGallery Originals*。可以按月、按年或按文件夹浏览，批量恢复；确认“释放原图”一次后才会真正腾出空间。
- **为日常使用而设计。** 按月分组的图库、快速滚动、点按或拖动多选、紧凑的悬浮底栏、把画面留给照片的看图页；语言即时切换（English / 简体中文 / 繁體中文），五种风格预设与浅色 / 深色主题。
- **隐私优先。** 没有 `INTERNET` 权限，OCR 模型与向量模型全部内置并本地运行，任何内容都不会上传。

## 状态

当前发行版本：**1.6.0**。各条目的实现、测试、构建与提交跟踪见 [docs/TODO.md](docs/TODO.md)，修复记录见 [docs/FIXES.md](docs/FIXES.md)。

## 发布

签名 APK 由 [`.github/workflows/release.yml`](.github/workflows/release.yml) 发布。推送与 `versionName` 匹配的标签（例如 `v1.4.1`）或手动运行工作流；发行说明位于 `.github/release-notes/v<version>.md`。签名密钥说明见 [secrets/README.md](secrets/README.md)。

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
docs/         背景文档、开发记录与交互式 UX 原型
scripts/      adb-wireless.sh（Wi-Fi ADB），build-release.sh（签名发行版）
secrets/      密钥材料，被 git 忽略，README 除外
```

## 约定

- Kotlin + Jetpack Compose（Material 3，风格预设 + 深色主题）+ Room。
- 界面支持英文、简体中文与繁体中文（默认中文 `values/`）。
- 一次提交一个话题；每次提交前运行 `./gradlew testDebugUnitTest assembleDebug`。
- 始终离线：依赖可能联网时使用离线变体（ML Kit 用 "bundled"，不要用 "latest" 或 "thin"）。

## 多语言

界面自带英文、简体中文与繁体中文三套字符串。README 本身也是双语：本文件为中文，英文见 [README.md](README.md)。代码中的各语言字符串目录保持同步——一次提交一个话题。

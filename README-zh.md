# PocketGallery

**你的照片，可以按画面里的文字搜索，也可以按相似画面来发现。** 一款私密、本地优先的 Android 相册。

PocketGallery 能读懂截图、小票和文档里的文字，找出视觉上相似的照片，并在不丢失原图的前提下压缩大图。无需账号、无需云端，也没有 `INTERNET` 权限——OCR、向量检索与压缩全部在手机上完成。

**先体验再安装：** 用浏览器打开 [交互式 UX 原型](docs/ux-prototype.html)——已与 **v1.41.1**（`versionCode 219`）实机界面完全对齐，基于纯合成数据离线体验照片、压缩、三分组搜索、看图（OCR 引擎对比、相似照片原位对比与滑页、底部链接）、设置（含 4 卡片高级面板）、5 套主题浅/深色及简/繁/英三语切换。

设计决策与背景：[docs/CONTEXT.md](docs/CONTEXT.md)。英文版本：[English](README.md)。

## 你能用它做什么

- **搜照片里的文字。** 离线 OCR 为截图、小票、笔记与文档建立索引，上个月的小票一句话就能找到，无需手动打标签；可用逗号组合多个条件（例如 `红色, 金属眼镜`），照片需同时满足，也能在结果页点“添加条件”继续细化。
- **看清由哪个引擎识别，并能对比结果。** 照片信息展示 OCR 引擎与模型；“对比 OCR 引擎”可预览其他引擎的结果并与已保存文字高亮对照，满意后再采用。
- **找长得像的照片。** 端侧图像向量把相似画面聚在一起，不依赖任何文字信息也能“找相似的”。
- **一次搜索，最多三组清晰结果。** 文字匹配（OCR、文件名与相册）、语义相关照片（MobileCLIP-S0）以及可选端侧物体识别结果（用户导入 YOLO 模型）分组呈现；支持在搜索缩略图与看图页显示可调字号与配色的文件名角标。
- **同屏对比并顺着照片漫游。** 打开照片找相似（按相似度分段，支持 50–99% 阈值调节），支持原位**对比原图**（竖屏上下排布、横屏左右排布，单指左右滑页与双指独立缩放），或点击底部**链接**在原图与相邻图库间像超链接一样继续跳转，每一步均可返回。
- **直接从照片上选字。** 长按照片里的文字并拖动扩展选区，“复制”拿到的就是精确字符。
- **按你的方式压缩。** 可自由组合最少文字量、月份与文件夹条件生成批次——照片需同时满足所有已选条件；也可从文字量推荐的默认批次或全部可压缩照片开始。每次运行都有进度，随时可以取消。
- **原图始终保留。** 压缩后的全质量原图保存在 *PocketGallery Originals*。可以按月、按年或按文件夹浏览，批量恢复；确认“释放原图”一次后才会真正腾出空间。
- **为日常使用而设计。** 按月分组的图库、快速滚动、点按或拖动多选、紧凑的悬浮底栏、把画面留给照片的看图页；语言即时切换（English / 简体中文 / 繁體中文），五种风格预设与浅色 / 深色主题。
- **隐私优先。** 没有 `INTERNET` 权限，OCR 模型与向量模型全部内置并本地运行，任何内容都不会上传。

## 状态

当前发行版本：**1.41.1**（`versionCode 219`）。各条目的实现、测试、构建与提交跟踪见 [docs/TODO.md](docs/TODO.md)，修复记录见 [docs/FIXES.md](docs/FIXES.md)。

## 发布

按 CPU 架构拆分的签名 APK（`arm64-v8a`、`armeabi-v7a`、`x86_64`、`x86`）由 [`.github/workflows/release.yml`](.github/workflows/release.yml) 发布。推送与 `versionName` 匹配的标签（例如 `v1.29.0`）或手动运行工作流；请选择适配你手机的 APK（大多数现代手机为 `arm64-v8a`）。发行说明位于 `.github/release-notes/v<version>.md`。签名密钥说明见 [secrets/README.md](secrets/README.md)。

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
- 始终离线：如果依赖可能联网，使用其离线变体（ML Kit 用 "bundled"，不要用 "latest" 或 "thin"）。

## 架构

PocketGallery 是单模块 Kotlin 应用：Jetpack Compose Material 3 界面 +
Room + MediaStore，所有推理均在设备端完成。

- **OCR。** 默认引擎为内置 **PaddleOCR PP-OCRv6 tiny**
  （`assets/paddleocr/`：`det.onnx`、`rec.onnx`、`dict.txt`），运行于 ONNX
  Runtime——完全离线，中英文混排最准确。备选：内置 **ML Kit 中文**
  文本识别，以及实验性 **MIUI 系统 Paddle OCR**（需 root，仅限带
  ContentExtension 的 MIUI 设备）。可在高级设置中导入自定义 PaddleOCR
  模型 `.zip`。
- **语义 / 相似照片与物体搜索。** 内置 MobileCLIP-S0 图文模型（ONNX）在设备端
  生成向量，支持“视觉相似”分组、原位对比与自然语言搜索（可在高级设置中导入自定义
  MobileCLIP 或可选 YOLO 物体检测 `.zip` 模型包）。
- **压缩。** WebP 输出，降采样 + 质量阶梯（下限 40，默认目标约 100 KB）；
  原图保存在 *PocketGallery Originals* 相册中，可随时恢复或显式释放。
- **存储。** Room（schema v12）：`photos`、`ocr_lines`（文字 + 边界框）、
  `search_doc` + `search_index`（CJK 二元分词 FTS4 全文索引）、
  `photo_embeddings`、`embedding_failures`、`photo_objects` 与
  `photo_object_scans`。扫描 / 建索引 / 压缩批次由 WorkManager 驱动，可断点续跑。

## 多语言

界面自带英文、简体中文与繁体中文三套字符串。README 本身也是双语：本文件为中文，英文见 [README.md](README.md)。代码中的各语言字符串目录保持同步——一次提交一个话题。

## 许可证

本项目采用 **MIT License** 授权——详见 [LICENSE](LICENSE)。

内置模型许可（完整声明见 [LICENSE](LICENSE)）：

- **PaddleOCR PP-OCRv6 tiny**（`det.onnx`、`rec.onnx`、`dict.txt`）—
  Apache License 2.0，Copyright (c) PaddlePaddle Authors
  （https://github.com/PaddlePaddle/PaddleOCR），按 Apache-2.0 条款内置分发。
- **MobileCLIP-S0** 向量模型 — Apple ML Research Model License
  （https://github.com/apple/ml-mobileclip/blob/main/LICENSE_MODELS）。
- **ONNX Runtime** — MIT License，Copyright (c) Microsoft Corporation。
- **ML Kit 中文文本识别** — Google ML Kit 服务条款
  （https://developers.google.com/ml-kit/terms）；bundled（离线）变体。

其他依赖（Kotlin 标准库、Jetpack Compose、Room、WorkManager、Gson、Coil、
kotlinx-coroutines）按其作者发布的 Apache License 2.0 / MIT 授权。Apache-2.0
再分发时必须保留原始许可证与归属声明
（https://www.apache.org/licenses/LICENSE-2.0）。

# PocketGallery

一款完全离线运行的 Android 相册应用，把图库管理、OCR 文字识别、基于规则的图片压缩集成在一个 App 里，无需任何网络权限，所有处理都在本地完成。

设计决策与背景：[docs/CONTEXT.md](docs/CONTEXT.md)。
构建顺序与路线图：[PLAN.md](PLAN.md)。
英文版本：[English](README.md)。

## 功能

1. **图库** — 按月分组的照片网格，支持多选、系统相簿与自定义相簿、可逆的归档（同步到系统相簿）、按文件夹屏蔽。应用内不提供删除照片功能，避免永久丢失。
2. **OCR** — 使用打包的 ML Kit 中文识别模型，完全离线。手动点击“扫描”开始识别，带激进的水印过滤，避免日期水印污染索引；单张照片的文本标签页支持点击高亮边框。
3. **压缩** — WebP 质量阶梯配合降采样，压缩到 100 KB 左右（可配置），质量下限 40，压缩前先备份原图。
4. **规则** — 构建器式规则编辑，条件包括大小、日期、风格、相簿、文件夹，动作包括 OCR、压缩、加入相簿、归档；规则累积匹配，仅支持手动“立即执行”，应用前有干运行预览。
5. **Root（可选）** — 静默操作的 `su` 回退，以及实验性的 MIUI-Paddle OCR 引擎；没有 Root 也能完整使用。

## 状态

各条目的实现、测试、构建与提交跟踪见 [docs/TODO.md](docs/TODO.md)，当前发行版本也列在其中。最近的 UI 与第 0–3 阶段修复记录在 [docs/FIXES.md](docs/FIXES.md)；待办功能请求在 [docs/FEATURES.md](docs/FEATURES.md)。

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
- 界面双语，默认中文（`values/`），英文在 `values-en/`。
- 一次提交一个话题；每次提交前运行 `./gradlew test assembleDebug`。
- 始终离线：依赖可能联网时使用离线变体（ML Kit 用 "bundled"，不要用 "latest" 或 "thin"）。

## 多语言

界面自带中文（默认）与英文两套字符串。README 本身也是双语：本文件为中文，英文见 [README.md](README.md)。代码中的两套字符串目录保持同步——一次提交一个话题。

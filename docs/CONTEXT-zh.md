# CONTEXT.md（中文版）— PocketGallery 背后的全部背景

> 本文是 [`CONTEXT.md`](CONTEXT.md) 的中文翻译，供阅读参考；**以英文原文为准**（原文是唯一的决策记录）。
> 翻译日期：2026-12-31。原文更新后本文可能滞后。

预先写清楚，让以后的会话不必重新问任何问题。与 `README.md`（它是什么）和
`PLAN.md`（构建顺序）配套。配套笔记涵盖设备实验以及本应用在端侧重新实现的
桌面流水线。

## 1. 这个应用为什么存在

目标设备是一台运行国产 ROM（Android 13，带 root 管理器）的已 root Android
手机。使用场景是一个以截图为主的照片收藏（中文技术内容），此前用一套本地
桌面流水线整理（Vision OCR → 归一化 → 规则分类 → dHash 去重 → 静态图库 +
类 FTS 搜索）。那套流水线验证了概念；本应用就是把同样的想法完全搬到手
机上运行：

1. **像图库应用一样管理照片**：归档、相册。
2. **OCR 照片** —— 检测是否存在有意义文字（日期水印不算），提取并存储
   以便日后搜索。
3. **把照片压缩到约 100 KB**，为文字密集图片腾出空间（近似目标，不是硬性
   上限）。
4. **可配置的处理** —— 处理哪些照片由规则驱动：按大小、日期（月/年/区间）
   和风格（文字密集与否）。
5. 其他值得做的事：去重、搜索、备份（见 §6）。

硬性约束：**完全离线**。国产 ROM，运行时无法保证有 Play Services；
manifest 完全不声明任何网络权限。

## 2. 已锁定的决策（来自立项时的反复拷问——不要再问）

| 主题 | 决策 |
|---|---|
| 仓库 / 标识 | 新仓库 `<project-root>`；`applicationId = com.pocketgallery`；桌面名称 "PocketGallery" |
| 项目形态 | 单一 `:app` 模块，Kotlin + Jetpack Compose Material 3 + Room，参照早期一个 Android 模板 |
| 工具链 | Gradle 8.5，AGP 8.3.0，Kotlin 1.9.20，compileSdk/targetSdk 34，**minSdk 31**（手机是 Android 13；简化 MANAGE_MEDIA 与照片选择器） |
| 主题 | Material You 动态取色 + 深色主题 |
| 字符串 | 双语，中文默认（`values/`），英文在 `values-en/`；每个用户可见字符串双语齐全 |
| 版本 | 从 `0.1.0` / versionCode 1 起步；每个可发布变更 versionCode +1 |
| Git 流程 | 直接提交 main，一个主题一个提交，每次提交前跑 `./gradlew test assembleDebug`；文档轻量（README/PLAN/CONTEXT，无 FEATURE/FIX 台账） |
| 签名 | 全新 keystore 生成到 `secrets/`（gitignore，`secrets/keystore.properties` + 相对路径 storeFile）+ `scripts/build-release.sh` |
| 视频 | 在网格中只读（角标、查看器、相册）—— 永不 OCR、永不压缩 |
| 扫描范围 | 索引 MediaStore 全部图片 + 设置里的文件夹屏蔽清单；跳过 `.nomedia` 目录，即使 root 能看到 |
| 相册 | 用户自定义相册已在 0.33.0 移除（F45）；系统 bucket 仍会为搜索文档和规则建立索引 |
| 多选 | 所有操作：归档 / 相册 / OCR / 压缩 / 应用规则 |
| 归档 | 照片被移入真实的系统图库相册（"archived"，若系统已有 "archived" 相册则用 "pg-archived"），归档照片也能在系统图库中呈现；Room 的 `archived` 标志仍用于网格过滤，且可通过取消归档 reversibly 撤销 |
| OCR 引擎 | `OcrEngine` 接口。**默认 = 内置 PaddleOCR PP-OCRv6 tiny**，跑在 ONNX Runtime 上（`assets/paddleocr/`，约 6 MB 模型）。可选替代：内置 **ML Kit 中文**（`com.google.mlkit:text-recognition-chinese:16.0.1`，约 20–40 MB）与 root 后的 **MIUI 系统 OCR**（经 ContentExtension，可用时才显示，非 MIUI 设备隐藏）。可在高级设置导入经校验的 `.zip` 自定义 PaddleOCR 模型。Tesseract 暂缓。 |
| OCR 触发 | **仅手动**：扫描按钮处理所有缺 OCR 结果的照片（可断点续跑，有进度界面）；详情页可对单张照片 OCR。绝无自动后台 OCR |
| OCR 范围 | 全部照片都 OCR，之后过滤（不做可能漏文字的廉价预筛） |
| 水印过滤 | **激进**：丢弃日期/时间模式、纯标点片段、低置信度行、角落带文字（除非其他行足够多） |
| OCR 存储 | Room 内按行存文字 + 边界框 + 置信度；行上记录 `engine_version`；详情页 "文字 tab" 支持点按高亮叠加层 |
| 压缩 | WebP 输出；质量阶梯 + 降采样；目标 **全局默认 100 KB，可按规则覆盖**；**质量下限 40**（可读性优先于体积目标）；保留 EXIF 方向/日期 |
| 压缩原图 | 默认把压缩前的字节作为真实图片发布到 `PocketGallery Originals` 系统相册；预估界面里的可选勾选"直接移除原图"可跳过该副本。无自动清理 —— 保留到用户明确恢复或丢弃为止 |
| 规则 | 构建器 UI（条件/动作选择器）；条件：大小 / 日期（月、年、区间）/ 风格标签 / 相册 / 文件夹；动作：OCR / 压缩（按规则 KB）/ 移入相册 / 归档 |
| 规则匹配 | **累积式** —— 所有匹配规则按显示顺序依次生效；一张照片可被规则 A OCR、被规则 B 压缩 |
| 规则执行 | **手动"立即运行"**，按规则或全部；明确不想要定时调度 |
| 规则安全 | 应用前先试运行预览（展示会改什么，再确认） |
| Root 使用 | **按功能 opt-in**，各有独立开关：(a) 相册操作的静默 `su` 回退；(b) 实验性 MIUI-Paddle OCR 引擎。无 root 时经 `MANAGE_MEDIA` + SAF 应用依然功能完整 |
| Root OCR 引擎 | **仅 MIUI 的可选引擎**，复用现有 `app_process` helper；PaddleOCR 是通用默认，ML Kit 仍可选择。没有 MIUI ContentExtension 的设备永远不会看到或运行 MIUI OCR。 |
| 搜索 | FTS5 schema（CJK 二元分词）在第 1 阶段建好，**搜索 UI 推迟到第 5 阶段** |
| 网络 | manifest **无 INTERNET 权限**。ML Kit 必须用 "bundled" 变体，绝不用 "latest"/"thin"（那两种会在运行时下载模型） |

## 3. OCR 引擎调研（来自设备，2026-11-13）

完整记录：配套的设备实验笔记（保存在另一个本地仓库）。摘要：

- 手机的系统 OCR 引擎**无法**被普通应用复用：
  - MIUI 图库内的 `libmiocr*.so` —— 无公开 API，无 JNI 契约。
  - `com.miui.contentextension`（传送门）内的 `libpaddle_light_api_shared.so`
    —— Paddle Lite 是有文档的 C++ API，所以 **有 root** 时可以抽取 `.so`
    （连同转换好的 PP-OCR 模型），用我们自己的薄 NDK JNI 封装驱动它。这是
    实验引擎 #3：确实是"手机自己的框架"，但无任何上游保证。
  - `/system_ext/priv-app/Settings` 里的 `libtess.so`/`liblept.so` —— 系统
    内部组件。
  - 国产 ROM 的预装系统应用里打包了 ML Kit OCR 库 —— **证明 ML Kit 在无
    Play Services 的国产 ROM 上可以离线工作**。这就是内置 ML Kit 作为
    引擎 #1 的原因。
- Termux 能跑 Tesseract，但那是独立沙箱，不是应用内引擎。
- 测试手机的 root 管理器：`ksud` 风格的 root 管理器。更早的模板曾遇到
  su 兼容问题（某银行应用因 `/system/bin/su` 泄漏而强制关闭
  `su_compat`）—— 批量 root 操作必须走**一条持久 root shell**，绝不每个
  文件 `su -c`，也绝不从本应用去动 `/system/bin/su` 的状态。

## 4. 各参考项目的贡献

- 应用内打包 PaddleOCR PP-OCRv6 tiny（F72），让中英混排截图在所有手机上
  离线可用；MIUI ContentExtension 仍只是 MIUI 上可选的 root 加速器，高级
  设置里可用自定义模型 zip 替换内置模型。
- **早期 Android 模板项目** —— Gradle 配置、macOS 上的 JBR 回退
  （`export JAVA_HOME="/Applications/Android Studio.app/…"`；裸 `./gradlew`
  在那里找不到 Java）、兼容 bash 3.2 的脚本、签名布局、Compose/Room/
  Repository 模式，以及整套 `scripts/adb-wireless.sh` Wi-Fi ADB 工作流
  （原样照抄；它也会自动回退到 Android Studio 的 JBR 来跑 gradle 安装）。
- **本地桌面截图流水线** —— 本应用重新实现的流水线：全部 OCR → 归一化 →
  **基于规则的分类**（`tools/taxonomy.yml` 关键词打分 —— 本应用规则引擎的
  设计前身）→ dHash 去重（暂缓）→ 图库/搜索。可复用其思路：以
  (size, mtime) 为键、带完成标记的增量 OCR，可续跑的批次，dHash 聚类，
  压缩后的 WebP 图库副本（约 1/10 体积）。
- **配套设备实验笔记** —— 设备事实与实验：OCR 引擎图谱（§3）、
  FLAG_SECURE 工作、adb-wireless.sh。

## 5. 架构草图

- `MainActivity` + 手写导航（像早期模板一样基于 Compose `when`；不用
  NavHost）。
- `GalleryRepository` 封装 Room DAO + MediaStore；各屏幕 ViewModel 暴露
  `StateFlow`。
- Room v1 实体：`photos`（MediaStore `_ID`、bucket、大小、拍摄/修改日期、
  mime、相对路径、风格标签、OCR 状态、归档标志）、`albums`、
  `album_members`、`ocr_lines`（照片、行号、文字、边界框、置信度、语言）、
  `rules`（有序的条件+动作 JSON）、FTS5 `search_index`（二元分词 CJK +
  ASCII 词）。
- `OcrEngine` 接口：`suspend fun recognize(input: OcrInput): OcrResult`，
  实现有 `PaddleOcrEngine`（默认）、`MlKitOcrEngine` 和 `MiuiSystemOcrEngine`
  （仅 MIUI 的选项）。默认引擎持久化在 DataStore 设置里；手动 OCR 和批量
  重跑可按动作选择引擎。自定义 PaddleOCR 模型放在
  `filesDir/paddleocr_custom/` 下。
- `WatermarkFilter`（激进）：日期/时间正则（如 `2022/10/01 12:00`、MIUI
  水印格式）、纯标点片段 + 低置信度 + 角落带启发式；所有行都被过滤掉的
  照片标记为 `WATERMARK_ONLY`。
- `Compressor`：解码 → EXIF 修正 → 降采样（最大边阶梯）→ WebP 质量阶梯
  95→40 下限 → 达到 ≤ 目标即停，否则保留 q40 结果 → 把原图以规范化的 EXIF
  拍摄日期标签发布到 `PocketGallery Originals` MediaStore 相册（除非用户
  选择直接移除）→ 经 MediaStore `ContentResolver` 原位覆盖，保留压缩行的
  `_ID`、文件夹、日期、OCR 与相册归属。应用私有副本只是短暂的暂存文件。
- `RuleEngine`：有序规则列表、累积匹配、试运行求值器 —— 执行前生成变更集
  供预览。
- 后台工作：扫描/压缩批次用 WorkManager（可续跑，经前台通知展示进度），
  带节流；只在用户触发时运行。

## 6. 设计时就已纳入的额外考量

- **破坏性规则运行前先试运行预览**（唯一不可妥协的安全特性）。
- 原图可见且可恢复：压缩后的照片链接到真实的 MediaStore 原图，可将其恢复
  覆盖或明确丢弃；对已压缩照片再次压缩是 no-op，保证无损原稿永远不会被
  有损副本替换。
- OCR 行上记录 `engine_version`，引擎或过滤器改进后可对旧索引懒惰地重跑
  OCR。
- 风格标签（`HEAVY_TEXT`、`WATERMARK_ONLY`、`PLAIN_PHOTO`、`SCREENSHOT-ish`）
  既作规则条件也作搜索分面。
- 增量索引跟踪 `MediaStore._ID` + `DATE_MODIFIED`；重新同步时检测已删除行。
- 保留边界框，未来搜索可跳转高亮（类似 MIUI 图库）。
- CJK 二元分词 FTS（原生 FTS5 无法分词中文；二元分词在零分词器依赖下保持
  高召回）。

## 7. 环境速查

```bash
# 一次性
# 创建 local.properties，内容：  sdk.dir=<android-sdk>
export JAVA_HOME="/Applications/Android Studio.app/Contents/jbr/Contents/Home"

./gradlew test assembleDebug       # 每次提交前必须的验证
./scripts/build-release.sh         # 按 ABI 签名 APK → 复制到 dist/
./scripts/build-release.sh --adb   # 按 ABI 签名 APK → adb install -r + 启动
./scripts/adb-wireless.sh connect  # Wi-Fi ADB，自动发现动态端口
./scripts/adb-wireless.sh install-debug|install-release|logcat|crash
```

Keystore：`secrets/keystore.properties`（gitignore）—— 见
`secrets/README.md`；材料缺失时 `build-release.sh` 拒绝无签名运行。

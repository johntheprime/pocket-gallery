# 多 OCR 引擎规划 — F72 之外的连带影响（中文版）

> 本文是 [`MULTI-OCR-PLAN.md`](MULTI-OCR-PLAN.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

F72 让内置 **PaddleOCR PP-OCRv6 tiny** 成为通用默认，保留 **ML Kit 中文**与
**MIUI 系统 OCR**（仅 MIUI、root 后）作为备选，并允许用户导入自定义
PaddleOCR 模型。本文记录刻意留到首船之外的全部连带影响。

## 1. 数据模型与混合引擎结果

- `ocr_lines.engine_version` 已记录引擎（`paddleocr-v6-tiny`（旧行：
  `paddleocr-v5-mobile`）、`mlkit-*`、`miui-paddle-1` 或
  `paddleocr-custom-*`）及水印过滤版本。把它当作
  `engineId + modelVersion + filterVersion`；保持格式稳定，以便无需迁移即可
  查询逐行来源。
- `photos.ocrStatus` 与 `styleTag` 与引擎无关。换引擎重 OCR 后照片的行是
  一致的，但在部分手动覆盖或切换模型后，一个库可能同时包含多个引擎的行。
- 搜索 FTS 文档在每次成功 OCR 后按照片整体替换，因此混合引擎对搜索无害；
  但基于置信度的排序应按引擎归一化：MIUI 的碎片、Paddle 的 CTC 均值与
  ML Kit 的置信度不可直接比较。
- `OcrEngineAttributionParser`（`data/ocr/OcrEngineAttribution.kt`）把
  `engine_version` 解析为引擎/模型归属（自定义 Paddle 模型、ML Kit 模型
  版本、MIUI Paddle、混合引擎照片）；照片 Info 经 `OcrInfoEngineRow` 呈现。
  未来的搜索调试界面可复用。

## 2. 搜索、过滤与排序

- `/tmp` 式诊断与未来过滤器可用 `engine_version` 展示"由 X 识别"或
  "用最新模型重跑"。
- 未来规则条件或搜索片段中的置信度阈值必须按引擎校准。阈值按引擎存储，
  而不是复用一个全局截断值。
- 若精确搜索质量重要，可考虑在默认模型变更时打一个按引擎的"脏"标记，
  让用户看到哪些照片是旧/自定义模型识别的。绝不静默自动重跑 OCR
  （电量/CPU）。

## 3. 后台工作、内存与性能

- PaddleOCR 每个 worker 加载约 21 MB 模型字节（普通设备 4 个 worker，低内存
  2 个）。在红米/MIUI 设备上测量 `OcrScanWorker` 扫描期间的 RSS，出现内存
  压力时降低 Paddle worker 数（或在池后共享 session）。
- 检测把图像缩放到最大边 960（对齐 32）；识别裁剪宽度上限 4096。保持这些
  为可调常量，并在低内存设备与大尺寸相机照片上做基准。
- ONNX Runtime session 目前各用 2 个 intra-op 线程；与并行 worker 叠加可能
  超订 CPU。可在剖析后改为每 worker 1 线程或共享 session 池。不要阻塞 UI
  线程；现有 `Dispatchers.Default`/IO 划分是有意的。
- 模型加载把 asset 字节读进每个 session 的内存。若启动开销高，可在内存中
  缓存已加载 bundle，或每个 worker 用单一长驻 session 并从 asset 路径创建
  `OrtSession`。
- ML Kit 作为快速回退仍有价值；保持其模型内置，绝不切换到可下载变体
  （无 `INTERNET`）。

## 4. 自定义 PaddleOCR 模型生命周期

- 当前契约：一个 `.zip`，含 `det.onnx`、`rec.onnx`、`dict.txt`（根目录或
  单一文件夹）、大小上限、词典解析、ORT session 校验、识别输入高度 32
  （高度 48 的旧自定义模型也接受）、类别数 = 词典 + 2（标准 3-D CTC 头；
  紧凑 ArgMax 头也接受）；在 `filesDir/paddleocr_custom/` 下原子替换；导入
  失败保留旧模型；重置回内置 PP-OCRv6 tiny。
- 未来加固：支持显式模型元数据（标签/版本/作者）、校验和清单、本地化的
  更清晰校验错误、大压缩包的进度报告，以及超大文件的后台导入 worker。把
  导出/下载模型的说明放在文档里；绝不加网络拉取。
- 模型变更必须反映在 `engine_version`（已从自定义版本 token 派生），以便
  用户日后选择性地重跑 OCR。
- 为更大的自定义模型记录内存/性能预期，并防范超出设备内存的模型（如
  session 创建失败应弹出 snackbar 并保留旧模型）。
- 未来的模型选择器可支持多个具名自定义模型、按模型存 DB 行，替代当前
  单一自定义槽位。

## 5. UX 后续

- 在设置中呈现当前引擎/模型，并让引擎面板可从搜索空态进入。（自 F81 起，
  照片 Info 已通过 `OcrInfoEngineRow` 显示保存结果的引擎/模型。）
- 按引擎的行为提示：非 MIUI 设备隐藏 MIUI 选项；通过旧偏好、导入备份或
  worker 输入请求 MIUI 时回退到 Paddle。所有新调用点都要保持该不变量。
- 在查看器菜单中明确 OCR 是否正在替换已有文字（目前是选择器提示）；考虑
  为重复使用提供一键"用默认引擎重新识别"。
- 自定义模型面板应显示模型文件大小与最近导入时间；重置目前有确认。考虑
  支持导出当前自定义模型或保留最近导入的 zip 供分享。
- 规则（`OCR_TEXT` 条件、未来 OCR 动作）目前忽略引擎选择；需要决定规则
  能否指定引擎，以及规则重跑是否覆盖手动 OCR 覆盖结果。

## 6. 测试与发布清单

- 单元测试：纯处理数学已被 `PaddleOcrProcessingTest` 覆盖；若可行，补充
  引擎选择解析测试（MIUI 隐藏/不可用回退）与用假/真 ONNX 固件的自定义
  zip 校验测试。
- 设备矩阵：非 MIUI 手机（Paddle 默认，无 MIUI 行）、无 root 或缺
  ContentExtension 的 MIUI（Paddle 默认，无 MIUI 行）、root MIUI（MIUI
  可选，不可用时回退正常）。
- 手动流程：对已有文字重 OCR、多选引擎选择器、按引擎全部重跑、自定义导入
  （有效 + 畸形 + 词典/类别不匹配）、重置为内置、旋转/EXIF 边框、Paddle
  扫描中取消与内存/logcat 检查。
- 发布检查：`aapt2 dump permissions` 仍无 `INTERNET` /
  `ACCESS_NETWORK_STATE`；R8 keep 规则保留 ONNX Runtime 与 helper 类；确认
  release APK 体积（约 208 MB）与模型 asset 均在 APK 中。

## 7. 未决问题

- 默认引擎应做成单一全局偏好，还是按规则/按工作选择？F72 已提供全局默认
  + 每次手动动作的选择器。
- 自定义模型导入是否允许改变识别高度/类别布局（超出当前 48 px /
  词典+2 契约），还是要求带版本的适配器？
- 若 PaddleOCR 在所有目标设备上都更好，是否长期保留 ML Kit，或提供不含
  它的更小 APK 构建变体？

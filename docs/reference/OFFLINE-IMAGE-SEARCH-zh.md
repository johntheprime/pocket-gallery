# 离线图像搜索 — 实现设计（中文版）

> 本文是 [`OFFLINE-IMAGE-SEARCH.md`](OFFLINE-IMAGE-SEARCH.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

**状态：已实现并发布（自 `0.25.12` 起）。决策于 2026-12-07 确认；阶段
P0–P3 与 P4 的模型版本重编码均已建成。**

本文仍是设计记录。两份补充承载了会让本文膨胀的细节，且都从属于以下决策：

- [OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE.md](OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE-zh.md)
  —— 模型契约门、预处理/embedding 验证清单，以及发布 P1–P2 时使用的调试
  流程。
- [OFFLINE_VISUAL_SEARCH_EXPANSION.md](OFFLINE_VISUAL_SEARCH_EXPANSION-zh.md)
  —— 已发布范围之外的前瞻路线图（文字查询呈现、融合/打分细节、区域重排、
  校准与评估）。
- [SEMANTIC-SEARCH-CALIBRATION.md](SEMANTIC-SEARCH-CALIBRATION-zh.md) ——
  实测分数基线、如何重测（`scripts/calibrate-similar.py`）与文字查询评估
  清单。

### 实际落地差异（2026-12-11）

代码发布时与下方计划有几处刻意差异；以此清单为准，而非示意性代码片段：

- **共享 session 并发 worker。** 单个单线程 ONNX session（ALL_OPT）服务一个
  按核数/RAM 定容的池（`EmbeddingConcurrency`，7 核测试手机上 8 个
  worker），带 `parkSurplus` 热节流；测量与 136x136 INT8 视觉模型剩余的
  10× 差距见 `docs/reference/EMBEDDING-SPEEDUP-WIP.md`。
  待处理照片仍按最新优先处理（keyset 分页）。
- **视觉契约。** 内置图吃原始 `[0,1]` RGB、136×136、NCHW（静态 INT8 QDQ，
  512 维输出），并在图内烘焙了 CLIP mean/std 归一化；存储向量在 Kotlin 侧
  做 L2 归一化。自定义 bundle 在导入时记录其输入边长。
- **存储与守卫。** 向量以 fp16 存储（1 KB/张），由
  `VectorMath.isSaneEmbedding` 检查（有限、非单一主导、有散布）外加
  0.1–10 的原始范数窗口。编码/预处理/守卫变更时 bump `MODEL_VERSION`
  （`mobileclip-s0-136-v7`），旧行随之重算。
- **相似模式 UI。** "查找相似"打开按置信度分组的网格（10% 区间，低于默认
  阈值的区间折叠且可展开），点按单元打开带分数与结果内阈值滑杆的翻页器；
  默认阈值在设置中持久化（百分比，50–99）。匹配收集低至 50%
  （`SIMILAR_EXPLORE_FLOOR`）、上限为高级结果限制（默认 200；500、1000 或
  全部），保证折叠区间有内容可展示。
- **失败处理。** 校验或解码失败的照片记录进 `embedding_failures`
  （消息、尝试次数、最后尝试）。连续失败少于 `EmbeddingRetry.MAX_ATTEMPTS`
  （3）次或照片字节变化时会重试；之后驻停，确保单个不可读文件不会让
  `pendingCount()` 永远大于零。成功编码、配方变更或手动重建会清除失败行。
- **搜索分区。** 文字搜索把词法命中（`exact`）与仅语义命中（`related`）
  分开，作为两个分区展示；混合排名分（`SEMANTIC_WEIGHT`/`FTS_WEIGHT`）
  已移除。
- **配方 fingerprint。** 索引记录由内置模型 asset 大小、输入契约与
  编码/配方修订派生的 fingerprint（`EmbeddingFingerprint`）。不匹配时自动
  清行，预处理修复不再依赖有人记得 bump `MODEL_VERSION`；缺失标签的行采纳
  当前索引。

目标：为 PocketGallery 增加两个离线搜索功能，复用应用现有的 OCR/FTS
基础设施与惯例：

1. **相似图片搜索** —— 给定一张照片，找出视觉相似的照片（同场景/语义
   相似）。
2. **自然语言图片搜索** —— 输入"海滩上的狗"、"宜家的小票"、"错误对话框
   截图"，得到匹配照片。

两者都必须在**无 `INTERNET` 权限**、无云端调用下工作：模型与索引打包进
APK 或端侧生成（与内置 ML Kit OCR 引擎相同的约束 —— 见 `docs/CONTEXT.md`
§2 与 `app/src/main/AndroidManifest.xml` 的 manifest 注释）。

## 已确认的决策

1. **模型体积 / 打包：** 完整双塔编码器（MobileCLIP-S0 图像 + 文本），打包
   进 APK。接受约 50–90 MB APK 增量（仅 arm64 split 可减小）。
2. **搜索 UX：** 总是融合 —— 一个搜索框，无模式开关；语义（embedding）
   排名与现有 OCR/文件名/相册 FTS 排名融合。
3. **索引触发：** 自动（索引后 / 作为后台任务），可取消/续跑并带进度
   chip（镜像自动 OCR 模式），有 opt-in 设置。
4. **范围：** 仅 CLIP embedding（语义相似 + 自然语言搜索）。dHash 近重复
   检测暂缓（不在范围内）。
5. **重复 / 清理：** 无自动删除；未来任何清理 UI 都是只读的。

早于本设计的调研在 `docs/IDEAS.md`（"Offline semantic photo search —
research"）。本文把那份调研转成具体的、贴合代码库的构建计划。

---

## 1. 两个功能如何关联

两个功能都是"向量空间上的最近邻"。唯一区别是查询向量从哪来：

| 功能 | 查询向量 | 索引向量 | 共享？ |
| --- | --- | --- | --- |
| 相似图片 | *查询照片*的图像 embedding | 每张照片的图像 embedding | 是 —— 同一份图像 embedding |
| 自然语言搜索 | *查询短语*的文本 embedding | 每张照片的图像 embedding | 是 —— 同一份图像 embedding |

所以单一**图像 embedding 索引**是核心资产。两个功能是它上面的薄层：

- 相似图片 = `topK(cosine(embed(queryPhoto), embed(eachPhoto)))`。
- NL 搜索 = `topK(cosine(embed(queryText), embed(eachPhoto)))`，再与现有
  OCR FTS 分数融合。

因为共享索引，它们应作为一个子系统、两个入口来建，而不是两个独立功能。

还有一种便宜得多、无需模型的技术与"相似图片"重叠：**感知哈希**
（dHash/aHash）。它检测*近重复/再编码副本*，但不检测*语义*相似（一张狗的
照片和另一张狗的照片在 dHash 下相距很远）。

**决策（范围）：** 本功能仅用 CLIP embedding。dHash 近重复检测继续暂缓
（见 `PLAN.md` §"Deferred"：*"dHash dedup (technique proven in a local
desktop pipeline)"*），不在本范围。

- **CLIP 图像 embedding** → 语义相似与自然语言搜索，一份共享索引，一个
  内置完整双塔模型（图像 + 文本）。

---

## 2. 硬性约束（来自 `docs/CONTEXT.md`、`AGENTS.md`、`PLAN.md`）

| 约束 | 对本功能的后果 |
| --- | --- |
| 无 `INTERNET`，manifest 不声明 | 模型 + tokenizer + 词表打包进 `assets/`；不用运行时下载的 "thin"/"latest" 变体 |
| 仅离线/内置依赖 | Maven 上的 ONNX Runtime / TFLite 没问题（它不回连服务器）；模型转换发生在开发 Mac 上，不在端侧 |
| `minSdk 31`（Android 12+），root 的国产 ROM Android 13 手机 | NNAPI 可用；必须保留 CPU 回退（该 ROM 上 GPU delegate 不可靠） |
| 单一 `:app` 模块，Kotlin + Compose M3 + Room，手写 service locator（`Container`） | 新代码逐字遵循 `OcrEngine`/`OcrPipeline`/`OcrScanWorker` 模式 |
| 一主题一提交；每次前跑 `./gradlew testDebugUnitTest assembleDebug` | 小阶段发布（见 §10）；纯逻辑保持框架无关、可单测（像 `ParallelBatch`、`CompressionMath`、`WatermarkFilter`） |
| 功能 → minor bump；`versionCode` 恒 +1 | 这是功能：`0.18.0/62 → 0.19.0/63`（每发布阶段 +1） |
| 双语字符串（`values/`、`values-en/`、`values-zh-rCN/`、`values-zh-rTW/`）同步 | 每个新字符串四种 locale 全覆盖 |
| Room `IN (...)` 不保序 | 结果 id 重排到调用者列表顺序（`GalleryRepository.photos` 已处理） |
| Room 1 万行 `SELECT *` 溢出 CursorWindow | 批量读取全部分页（已经 `PagedIds` 处理） |

---

## 3. 模型与运行时决策

### 3.1 候选模型

| 模型 | 图像编码器 | 文本编码器 | 联合维度 | 体积（约，量化后） | 备注 |
| --- | --- | --- | --- | --- | --- |
| **MobileCLIP-S0** | 约 11M 参数 | 约 20M 参数 | 512 | **约 50–70 MB INT8** 总计 | 为移动端而生；最强的体积/质量折中；256×256 输入 |
| OpenCLIP ViT-B/32 | 151M | 63M | 512 | 约 150 MB fp16，INT8 更大 | 零样本更好，但明显太大不宜内置 |
| MobileNet + USE（MediaPipe embedders） | — | — | — | — | **否决**：图像与文本 embedder *不*在同一空间对齐，跨模态搜索无意义 |

**推荐：MobileCLIP-S0**，导出为 ONNX、INT8 权重，打包进
`app/src/main/assets/`。最接近的可运行 Android 参考是
`shubham0204/CLIP-Android`（ONNX Runtime 上的 CLIP 图像/文本编码器 +
内置 tokenizer），本设计遵循它。

若体积不可接受，先回退为 CLIP ViT-B/32 **仅图像编码器**做相似图片，日后
再加文本塔做 NL 搜索。但 MobileCLIP-S0 整个双塔约 60 MB 已可接受（内置
ML Kit 中文 OCR 模型已花约 20–40 MB 且当时已接受）。

### 3.2 运行时：ONNX Runtime vs TFLite

| | ONNX Runtime (Android) | TensorFlow Lite |
| --- | --- | --- |
| CLIP 支持 | ✓（参考项目用它） | ✓ 但 Transformer 算子需小心 |
| NNAPI / GPU delegate | NNAPI + XNNPACK；CPU 稳固 | NNAPI + GPU；CPU 稳固 |
| 依赖体积 | 约 30–50 MB AAR（全 ABI） | 约几 MB（按 ABI 打包） |
| 文本 tokenizer | 自带（内置） | 自带 |

**推荐：ONNX Runtime**（`com.microsoft.onnxruntime:onnxruntime-android`），
因为参考实现与 MobileCLIP 导出路径都已在它上面验证过。CPU/XNNPACK 保持
为主执行 provider，NNAPI 放在特性开关后面 —— 本机 MIUI 的 NNAPI 无保证。

> 重要：ONNX Runtime AAR 附带全部四个 ABI。Release 构建可用
> `abiFilters`/splits 把 APK 限制为仅 arm64（目标手机）—— 项目已接受大
> 体积内置模型，但这仍值得做。

### 3.3 打包的模型产物（`assets/models/`）

```
assets/
  models/
    mobileclip_s0_image.onnx        # 图像编码器（索引 + 相似图查询）
    mobileclip_s0_text.onnx         # 文本编码器（仅 NL 查询）
    bpe_vocab.json                  # CLIP BPE 词表
    bpe_merges.txt                  # CLIP BPE merges
  （可选）ONNX 动态量化不够时的量化变体
```

文本编码器仅 NL 搜索需要；仅相似图片只需图像编码器。保持两个文件，未来
"仅相似图片"构建可以砍掉文本塔。

图像预处理必须匹配 MobileCLIP-S0：解码 → 缩放（短边 → 256）→ 中心裁剪
256×256 → 用模型 mean/std 归一化。这是纯函数、可测代码，放
`ImagePreprocessor`（像 `CompressionMath` 一样框架无关），输入解码后的
`Bitmap`/像素缓冲。

---

## 4. 共享子系统：embedding 索引

几乎一比一镜像 OCR 子系统。这是本设计低风险的最强论据：每个活动部件在
代码库中都有经过验证的孪生。

| OCR 子系统（现有） | Embedding 子系统（新） |
| --- | --- |
| `OcrEngine`（`data/ocr/OcrModels.kt`） | `EmbeddingEngine` —— `imageEmbed()` / `textEmbed()` |
| `OcrPipeline`（`data/ocr/OcrPipeline.kt`） | `EmbeddingPipeline` —— `scanAll()`、`pendingCount()`、逐照片编码 |
| `OcrScanWorker`（`ocr/OcrScanWorker.kt`） | `EmbeddingIndexWorker` |
| `OcrLineEntity` / `OcrLineDao` | `PhotoEmbeddingEntity` / `EmbeddingDao` |
| `ocr_lines` 行 + `engine_version` | `photo_embeddings` 行 + `modelVersion` |
| 每照片 `OcrStatus` | 每照片 `embedStatus`（或复用状态枚举） |
| ML Kit 内置依赖 | ONNX Runtime + 内置 assets |
| `ParallelBatch` | 原样复用 |

### 4.1 `EmbeddingEngine` 接口

```kotlin
// data/embedding/EmbeddingEngine.kt
interface EmbeddingEngine {
    /** 如 "mobileclip-s0-int8-256" —— 存在每个 embedding 行上，模型升级时
     *  可懒惰重编码，与 OCR engine_version 完全一致。 */
    val version: String
    val dim: Int                     // MobileCLIP-S0 为 512

    suspend fun embedImage(pixels: FloatArray, width: Int, height: Int): FloatArray
    suspend fun embedText(text: String): FloatArray

    /** 每个 batch worker 一个独立 session（原生 session 非线程安全）。 */
    fun newSession(): EmbeddingEngine = this
    fun close() = Unit
}
```

`embedImage` 接收*预处理后*的像素缓冲（不是 `Uri`），纯预处理可以脱离
运行时测试，引擎保持薄 ONNX 封装 —— 镜像 `OcrEngine` 接收归一化
`OcrInput` 的做法。

### 4.2 `PhotoEmbeddingEntity` + `EmbeddingDao`（Room schema v7）

```kotlin
@Entity(
    tableName = "photo_embeddings",
    indices = [Index("photoId"), Index("embedStatus")],
    foreignKeys = [ForeignKey(
        entity = PhotoEntity::class, parentColumns = ["id"],
        childColumns = ["photoId"], onDelete = ForeignKey.CASCADE)],
)
data class PhotoEmbeddingEntity(
    @PrimaryKey val photoId: Long,          // = MediaStore _ID（镜像 PhotoEntity）
    val vector: ByteArray,                  // fp16 或 int8，小端，dim*2 字节
    val dim: Int,
    val modelVersion: String,
    val indexedAtMs: Long,
)
```

存储体积：512 维 **fp16** = 1024 字节/张。1 万张约 10 MB；5 万张约
50 MB —— 作为 SQLite BLOB 没问题。fp32（2 KB/张）在 1 万张下也可接受，
但 fp16 减半且排序损失可忽略。**int8**（512 B/张）仅在测量后再考虑；它
需要每模型 scale 因子。

感知哈希（每照片 64 位 `Long`）用单独 `dHash` 列或表更便宜，可直接放
`PhotoEntity` 或一个极小的 `photo_hashes` 表。

```kotlin
@Dao
interface EmbeddingDao {
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(rows: List<PhotoEmbeddingEntity>)

    @Query("SELECT * FROM photo_embeddings WHERE photoId = :photoId")
    suspend fun byPhoto(photoId: Long): PhotoEmbeddingEntity?

    /** 扫描队列的分页批量读 —— 永不无界 SELECT *。 */
    @Query("SELECT * FROM photo_embeddings LIMIT :limit OFFSET :offset")
    suspend fun page(limit: Int, offset: Int): List<PhotoEmbeddingEntity>

    @Query("SELECT photoId FROM photo_embeddings WHERE modelVersion != :modelVersion")
    suspend fun stalePhotoIds(modelVersion: String): List<Long>
}
```

相似图片与 NL 搜索的查询侧需要*全部*向量在内存。首次使用时加载进一个
`FloatArray` 矩阵并缓存（1 万 × 512 × 2 字节 = 10 MB —— 可接受）。DAO
变化时使缓存失效。

### 4.3 `EmbeddingPipeline`（镜像 `OcrPipeline`）

```kotlin
// data/embedding/EmbeddingPipeline.kt
class EmbeddingPipeline(
    context: Context,
    engine: EmbeddingEngine,
    private val photoDao: PhotoDao,
    private val embeddingDao: EmbeddingDao,
    private val engineFactory: () -> EmbeddingEngine = { engine },
) {
    val engineVersion = engine.version

    suspend fun pendingCount(): Int           // 无 embedding 的照片数
    suspend fun scanAll(onProgress: (Int, Int) -> Unit, isCancelled: () -> Boolean): EmbedSummary

    // 逐照片：标记 RUNNING → 解码 → 预处理 → embedImage → upsert
    suspend fun embedPhoto(photoId: Long)
}
```

完全复用 `OcrPipeline` 的 `ParallelBatch.forEach` 与 `PagedIds.load`
（worker 按核数/RAM 定容、逐项轮询取消、session 在 `finally` 释放）。
逐照片流程：`PhotoDao.allImageIds` 分页 → 跳过视频 → `BitmapFactory` +
`inSampleSize` 解码 → `ImagePreprocessor` → `engine.embedImage` →
`EmbeddingDao.upsertAll`。

### 4.4 `EmbeddingIndexWorker`（镜像 `OcrScanWorker`）

一个 `CoroutineWorker`，带前台通知（"正在建立图片索引…" / "Indexing
photos…"），构造上可续跑（状态按照片持久化）、`setForeground`、
`isStopped` 取消。与 `OcrScanWorker` 形状相同；新 `UNIQUE_WORK =
"embed-index"`、新通知渠道。

索引是**自动**的（镜像自动 OCR：索引后启动 / 作为后台任务，顶栏进度 chip
可取消，可续跑）。在设置 → 自动化暴露 opt-in 设置（默认开），用户可关闭。

---

## 5. 排序与查询

### 5.1 余弦相似度（共享）

```kotlin
// data/embedding/VectorMath.kt  —— 纯函数，可单测
object VectorMath {
    fun dot(a: FloatArray, b: FloatArray): Float
    fun cosine(a: FloatArray, b: FloatArray): Float   // L2 归一化一次，再点积
    fun topK(query: FloatArray, matrix: List<FloatArray>, k: Int): List<Pair<Int, Float>>
}
```

**索引时**把向量归一到单位长度（存 L2 归一化值），查询 = 每张照片一次
点积。1 万张暴力约 500 万次乘加 ≈ 单线程几毫秒；用协程并行远低于一帧
卡顿。库超过约 5 万才需要 IVF/PQ ANN 索引 —— 仅记为日后选项。

### 5.2 混合排序（NL 搜索与 OCR FTS 融合）

纯 CLIP 对截图内的 OCR 文字一无所知，而现有 FTS 索引对精确词极强。融合
两者，如 `docs/IDEAS.md` 建议：

```
rank(photo) = α * cosine(textEmbed, imageEmbed[photo])
            + β * ftsScore(photo, query)          // 现有 SearchDao + BigramTokenizer
```

- `ftsScore` = 照片有 OCR/相册/文件名 FTS 命中则 1.0，否则 0（或 BM25 式
  分数）。
- α/β 可调常量（起步 `α=0.7, β=0.3`）。纯函数、可单测。

这对应用的真实内容很重要：**截图为主的中文技术照片**，OCR 词才是地面
真值，CLIP 是次要的。

---

## 6. 功能 A — 相似图片搜索

### 6.1 入口

- **详情查看器**：查看器底栏（`DetailScreen`）加"查找相似"动作，与压缩/
  归档/链接并列。它把查看器的照片列表换成 top-N 相似照片（复用
  `DetailViewModel` 现有 `enterNeighbors`/`exitNeighbors` 列表交换模式），
  或推入结果列表。
- **照片长按/多选溢出菜单**（可选，日后）。

### 6.2 基于 embedding 的相似度

给定当前照片 `p`：
1. 获取/编码 `embed(p)`（已索引，缺失则即时编码）。
2. `topK(embed(p), matrix, k=20)`，排除 `p` 本身。
3. 结果 id 重排到展示顺序（`GalleryRepository.photos` 已处理 `IN (...)`
   排序陷阱），查看器来自图库时过滤已归档，默认排除视频。

阈值：只展示余弦 ≥ `0.8`（可调）的结果，或"未找到相似照片"。精确阈值
调优在设备上进行。

### 6.3 dHash 近重复检测（暂缓，不在范围）

dHash（64 位感知哈希 + 汉明距离）是便宜的近重复技术，但按已确认决策
**不在本功能范围**（仅 CLIP embedding）。此处保留为暂缓备注：日后加入时
将是只读的"重复项"查找器（绝不自动删除，见 `docs/FEATURES.md` B25）。

---

## 7. 功能 B — 自然语言图片搜索

### 7.1 查询流程

在 `SearchViewModel` 中扩展现有搜索（一个框，无模式开关）：

1. 用户输入查询（与现在一样防抖）。
2. 跑现有 FTS（`SearchDao` / `BigramTokenizer`）取文字命中。
3. `Container.embeddingEngine.embedText(query)` → 文本向量；对图像矩阵
   `topK` → 语义命中。
4. 按 §5.2 融合（`α * cosine + β * ftsScore`），重排，发出结果。

文本编码是一次前向（约几–几十 ms），足够在每次防抖查询时运行。保持文本
编码器 session 常驻。embedding 索引未就绪/模型不可用时回退为仅 FTS 结果
（现有行为）。

### 7.2 UX（已确认：总是融合）

一个搜索框，无"文字/含义"开关。精确词命中与语义命中按混合分数（§5.2）
混在同一个排序列表。结果复用现有网格 + 查看器。语义命中可能没有可高亮的
OCR 行，因此无 OCR 行匹配时琥珀框叠加层就什么都不显示（查看器已把
`highlightQuery` 当可选）。

### 7.3 索引前提

语义结果需要 embedding 存在。索引是自动的（见 §4.4）并显示可取消的进度
chip（镜像 OCR）。索引完成前，搜索仍以仅 FTS 回退工作；embedding 就绪后
融合排序自动生效。必要时也可暴露手动"建立索引"动作。

---

## 8. 数据模型与迁移（具体）

本功能前 Room `AppDatabase` 为**版本 7**（v8 加 embedding）。本功能增加：

1. `photo_embeddings` 表。
2. 逐照片状态使索引可增量/续跑。选项：
   - `photos` 上新加 `embedStatus` 列（镜像 `ocrStatus`），**或**
   - 从 `photo_embeddings` 行的有无 + `modelVersion` 不匹配推断状态
     （`photos` 无需 schema 变更）。

   **推荐第二种**：`EmbeddingDao` 的 `stalePhotoIds(modelVersion)` 免费提供
   增量 + 模型升级重扫，且不动使用频繁的 `photos` 表。只需新表 + 迁移
   `7 → 8`：

```kotlin
private val MIGRATION_7_8 = object : Migration(7, 8) {
    override fun migrate(db: SupportSQLiteDatabase) {
        db.execSQL(
            """
            CREATE TABLE IF NOT EXISTS photo_embeddings (
                photoId INTEGER NOT NULL PRIMARY KEY,
                vector BLOB NOT NULL,
                dim INTEGER NOT NULL,
                modelVersion TEXT NOT NULL,
                indexedAtMs INTEGER NOT NULL,
                FOREIGN KEY(photoId) REFERENCES photos(id) ON DELETE CASCADE
            )
            """.trimIndent(),
        )
        db.execSQL("CREATE INDEX IF NOT EXISTS index_photo_embeddings_modelVersion ON photo_embeddings(modelVersion)")
    }
}
```

（`photo_hashes`/dHash 按已确认决策暂缓/不在范围；不属于本次迁移。）

### 8.1 依赖接线（`Container`）

```kotlin
val embeddingEngine: EmbeddingEngine by lazy {
    OnnxEmbeddingEngine(appContext)  // 加载 assets/models/*.onnx，NNAPI→CPU 回退
}
val embeddingPipeline: EmbeddingPipeline by lazy {
    EmbeddingPipeline(appContext, embeddingEngine, db.photoDao(), db.embeddingDao(),
        engineFactory = { OnnxEmbeddingEngine(appContext) })
}
```

`GalleryRepository` 增加 `searchByText(query)`、`similarPhotos(photoId)`、
`findDuplicates()`，镜像现有 `search(query)`。

### 8.2 新依赖（`app/build.gradle.kts`）

```kotlin
// ONNX Runtime Android —— 仅本地推理，无网络。
implementation("com.microsoft.onnxruntime:onnxruntime-android:1.17.x")
// （ML Kit 不变；现有 OCR 栈保持原样）
```

验证 ONNX Runtime AAR 不引入 `INTERNET`（它不引入），且 release 混淆保留
其原生库（在 `proguard-rules.pro` 加 keep 规则）。

---

## 9. 体积与性能预算

| 项 | 估计 | 备注 |
| --- | --- | --- |
| APK 增量 | 约 50–90 MB（MobileCLIP-S0 INT8 ×2 塔 + ONNX Runtime AAR） | 仅 arm64 split 可减小；ML Kit 已约 20–40 MB |
| 索引存储 | 1 KB/张 fp16（1 万张约 10 MB） | SQLite BLOB |
| 索引时间 | NNAPI/XNNPACK 约 15–40 ms/张，纯 CPU 更慢 | 1 万张 ≈ 中端手机 4–11 分钟；可取消、可续跑 |
| 查询（NL） | 文本编码约几十 ms + topK 几 ms | 每次防抖击键都运行 |
| 查询（相似） | 查询照片已索引则 topK 几 ms | 缺失则即时图像编码 |
| dHash（暂缓） | 64 位/张 + 微秒级/查询 | 不在范围 |

索引成本的缓解：按 `modelVersion` 增量、`ParallelBatch` worker 池、充电
约束的 `WorkManager`、可取消进度 chip —— 全部已被 OCR 与压缩验证。

---

## 10. 分阶段发布（一主题一提交）

每阶段以绿 `./gradlew testDebugUnitTest assembleDebug` 与一次提交收尾，
按 `AGENTS.md`。版本 bump 在*功能*边界，而不是每阶段。

| 阶段 | 范围 | 发布形态 | 版本 | 状态 |
| --- | --- | --- | --- | --- |
| P0 | 纯逻辑 + 测试：`VectorMath`（余弦/点积/topK、L2 范数）、`ImagePreprocessor`（缩放/裁剪/归一化）—— 框架无关、单测 | 无 UI | — | 已发布 |
| P1 | 模型流水线：ONNX Runtime 依赖 + 内置 MobileCLIP-S0 **完整双塔** + `EmbeddingEngine`（图像+文本）+ `photo_embeddings` schema v8 + `EmbeddingIndexWorker`（自动、可取消） | 隐藏/内部 | — | 已发布 |
| P2 | 相似图片：`similarPhotos()` + 查看器"查找相似" | 功能 | minor bump | 已发布 |
| P3 | 自然语言搜索：`embedText` 查询路径 + 融合进现有搜索的混合排序（一个框，FTS 回退） | 功能 | minor bump | 已发布 |
| P4 | 模型升级懒惰重编码（`modelVersion`）+ NNAPI 开关 + 设备端性能/阈值调优 | 打磨 | 视情况 patch/minor | modelVersion + 阈值已发布；NNAPI 未使用（CPU 是稳定路径） |

顺序重要：P1 是风险中段（ONNX/模型打包）；P3 依赖跨模态文本塔，P2 先
端到端验证 embedding 流水线。每阶段都可无愧地砍掉（`CONTEXT.md` 的
"尝试、卡住就砍"规则对 ONNX 封装同样适用，正如它曾适用于 Paddle root
引擎）。dHash 重复项暂缓（不在范围）。

---

## 11. 风险与缓解

| 风险 | 缓解 |
| --- | --- |
| ONNX Runtime 在 MIUI/NNAPI 上的原生问题 | CPU/XNNPACK 为主路径；NNAPI 放开关后；必要时回退 TFLite 导出 |
| APK 过大 | 仅 arm64 ABI split；int8 量化；P2/P3 用仅图像编码器构建 |
| 索引 1 万张太慢 | 增量 + `ParallelBatch` + 充电约束 + 可取消 chip（全是已验证模式） |
| 模型在截图/中文内容上质量令人失望 | 混合排序让文字密集照片保持 OCR FTS 主导；MobileCLIP 处理风景/物体 |
| `IN (...)` / CursorWindow 回归 | 复用 `PagedIds` + `photos()` 重排；永不无界 `SELECT *` |
| 静默下载模型的诱惑 | 无 "thin"/"latest" 运行时路径；只用 assets；manifest 保持无 INTERNET |
| 模型升级后的陈旧 embedding | 每行 `modelVersion` + `stalePhotoIds()` 懒惰重编码（镜像 OCR `engine_version`） |

---

## 12. 决策（2026-12-07 确认）

1. **模型体积折中：** 完整双塔（MobileCLIP-S0 图像 + 文本），内置。接受
   约 50–90 MB APK 增量（仅 arm64 split 可减小）。✅
2. **搜索 UX：** 总是融合（一个搜索框，语义 + FTS 混合排序；无"文字/语义"
   开关）。✅
3. **索引触发：** 自动（后台、索引后），可取消/续跑带进度 chip；opt-in
   设置（默认开），镜像自动 OCR。✅
4. **范围：** 仅 CLIP embedding（语义相似 + 自然语言搜索）。dHash 近重复
   检测暂缓/不在范围。✅
5. **重复 / 删除：** 无自动删除；任何清理 UI 只读。✅

---

## 13. 参考

- `docs/IDEAS.md` —— "Offline semantic photo search — research"（上游
  项目、模型表、初始架构草图）。
- `docs/CONTEXT.md` —— 锁定决策、OCR 引擎调研、dHash/暂缓备注、架构
  草图。
- `PLAN.md` —— "Deferred (not scheduled): … dHash dedup"。
- `docs/FEATURES.md` B25 —— 删除已移除（任何清理 UI 都不自动删除）。
- 上游：`shubham0204/CLIP-Android`（CLIP + ONNX Runtime Android）、
  `slavabarkov/tidy`（MobileCLIP 端侧搜索 UX）、`greyovo/PicQuery`
  （混合 OCR + 语义本地搜索）。

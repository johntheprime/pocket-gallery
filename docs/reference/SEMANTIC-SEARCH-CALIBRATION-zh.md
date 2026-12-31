# 语义搜索 — 校准与评估（中文版）

> 本文是 [`SEMANTIC-SEARCH-CALIBRATION.md`](SEMANTIC-SEARCH-CALIBRATION.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

**状态：** 活流程。已发布模型为 `mobileclip-s0-136-v8`，配合
`canonical-hog-v1` 形状重排（`F104`，`1.42.0`）；下方历史性的 2,000 张照片
设备分布是 2026-12-11 在参考 Android 13 设备上用 `mobileclip-s0-256-v6`
测得的（另见
[SIMILARITY-ACCURACY-STUDY.md](SIMILARITY-ACCURACY-STUDY-zh.md) 与
[SIMILARITY-ACCURACY-BENCHMARK.md](SIMILARITY-ACCURACY-BENCHMARK-zh.md)）。

本文是 [OFFLINE-IMAGE-SEARCH.md](OFFLINE-IMAGE-SEARCH-zh.md)（设计记录）的
配套。其他补充：
[OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE.md](OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE-zh.md)
（模型/预处理门）与
[OFFLINE_VISUAL_SEARCH_EXPANSION.md](OFFLINE_VISUAL_SEARCH_EXPANSION-zh.md)
（后续路线图）。

`GalleryRepository` 中的阈值与权重是**数据，不是口味**：模型、预处理、存储
编码或照片库变更时必须重新测量。本文件记录如何测量，以及上次的数字长什么样。

---

## 1. 分数的含义

- 图像与文本向量在存储/搜索前做 L2 归一化，因此分数是 `[-1, 1]` 上的
  余弦；应用不做钳制，但负值不是有用的匹配。
- 向量以 float16 存储，因此存储值对的余弦可能与 float32 相差约 1e-3
  —— 在展示的 1% 精度下无关紧要。
- "查找相似"分两阶段运行：第一阶段把活跃图库的 MobileCLIP embedding 经
  keyset 流式送入有界堆（`VectorMath.TopKCollector` + 零分配的
  `VectorMath.decodeNormalizedInto`）；第二阶段**仅**对该 top-K 池读取
  `128d` 规范化形状旁路向量（`photo_shape_features`，`canonical-hog-v1`），
  并应用前景门控混合重排（`HybridSimilarityScorer`）。场景、截图与未回填
  行会干净地回退到纯 CLIP 余弦。
- 文字搜索返回两个分区：OCR 文字/文件名/相册匹配的照片（FTS，与原搜索一样
  按日期排序），以及只有语义半区排名的照片（按原始文→图余弦排序）。不再有
  混合分数，因此 `SEMANTIC_MIN_SCORE` 是纯粹的余弦下限，候选数量受用户的
  `resultLimit` 设置封顶（默认 200）。

当前常量（事实来源：`GalleryRepository.Companion`）：

| 常量 | 值 | 含义 |
| --- | --- | --- |
| `SIMILAR_MIN_SCORE` | 0.78 | 相似照片的绝对余弦下限 |
| `SIMILAR_RELATIVE_MIN` | 0.88 | 保留最佳分数 88% 以内的结果 |
| `SIMILAR_EXPLORE_FLOOR` | 0.50 | 分组相似网格收集的最低分数 |
| `SEMANTIC_MIN_SCORE` | 0.16 | 融合前的文→图余弦下限 |
| `ResultLimit.DEFAULT` | 200 | 分组相似结果与每个搜索分区的默认上限（高级：200 / 500 / 1000 / 全部） |
| 默认相似阈值 | 78% | `SettingsStore.similarMinScorePercent`，50–99 |
| `HybridSimilarityScorer.MAX_SHAPE_WEIGHT` | 0.65 | 局部化前景物体上的最大形状权重 |
| `HybridSimilarityScorer.CLIP_GATE` / `CLIP_RAMP` | 0.55 / 0.12 | 启用形状重排前的 CLIP 邻域门 |
| `HybridSimilarityScorer.FOREGROUND_FLOOR` / `FOREGROUND_RAMP` | 0.50 / 0.25 | 对前景置信度最小值做过渡（跳过场景/截图） |
| `HybridSimilarityScorer.rerankPoolSize` | `clamp(4×limit, 64..2048)` | 第二阶段形状重排的有界第一阶段候选池 |

---

## 2. 为什么绝对下限 0.78 不是普适的

MobileCLIP-S0 是小模型。在这个库上，随机照片的最近邻大约在 0.83，近重复
截图可达 0.99，但约三分之一照片根本没有高于 0.78 的邻居。照片库各不相同；
把下面的数字当基线，不要当真理。

用 `scripts/calibrate-similar.py` 测量（2,000 张随机照片，seed 0）：

| 分位 | top-1 余弦 | top-2 余弦 | top-1 − top-2 |
| --- | --- | --- | --- |
| p1 | 0.4642 | 0.4425 | 0.0002 |
| p5 | 0.5761 | 0.5443 | 0.0007 |
| p25 | 0.7386 | 0.7143 | 0.0041 |
| p50 | 0.8327 | 0.8079 | 0.0114 |
| p75 | 0.9172 | 0.8984 | 0.0281 |
| p95 | 0.9778 | 0.9695 | 0.0787 |
| p99 | 0.9901 | 0.9865 | 0.1712 |

同一样本上的阈值扫描（`--min-score`）：

| 绝对下限 | 最佳匹配超过它的照片占比 | 无结果的照片占比 |
| --- | --- | --- |
| 0.75 | 72.5% | 27.6% |
| **0.78（已发布）** | **64.9%** | **35.1%** |
| 0.80 | 59.6% | 40.4% |
| 0.82 | 53.8% | 46.2% |
| 0.85 | 45.1% | 54.9% |

解读：

- 0.78 是刻意"精度优先"的默认值：三分之一照片在库中确实没有相似物，空
  结果好过五张无关照片。想要召回时，查看器内的结果滑杆与设置默认值允许
  用户调低（低至 50%）。
- 相对截断（`0.88`）对近重复簇很重要：没有它，50 张几乎一样的截图连拍会
  淹没结果列表。分组网格刻意再探查一段尾部（低至 0.50，默认 200 条），
  把低于用户阈值的区间折叠展示而非隐藏，让用户无需改设置即可检查尾部；
  高级设置可提高上限或选择全部。

合理性示例（`--pairs`），全部来自 2026-12 的库：

| 照片对 | 余弦 | 备注 |
| --- | --- | --- |
| 两张空白银行应用截图（2024 vs 2026） | 1.0000 | 两者的中心裁剪都是纯白 —— 模型输入完全相同 |
| 上面那张 vs 淘宝权限页 | 0.9988 | 同样被背景主导 |
| 两张 V2EX 截图，不同帖子 | 0.7139 | 同应用、不同内容 → 低于下限 |
| 两张 Twitter 截图，不同帖子 | 0.1334 | 同应用、内容差异很大 |

截图例子解释了两个库特有效应：

- 索引中的行可能**逐字节相同**（此设备上 225 行构成重复向量组）。这不是
  存储缺陷：以白色为主的截图，其 256×256 中心裁剪可能只包含背景，模型把
  相同输入映射为相同输出。
- 文字密集截图的中心几乎不含可见内容；这是 CLIP 中心裁剪的固有属性，也是
  截图仍以 OCR/FTS 为主导的原因（区域感知路线图见扩展文档 §3.3）。

---

## 3. 如何重新测量

### 3.1 导出数据库

```sh
adb shell 'su -c "cp /data/data/com.pocketgallery/databases/pocketgallery.db* /data/local/tmp/"'
adb pull /data/local/tmp/pocketgallery.db /tmp/pocketgallery.db
adb pull /data/local/tmp/pocketgallery.db-wal /tmp/pocketgallery.db-wal
```

`-wal` 文件很重要：最近的 embedding 可能只存在于其中。以只读方式打开副本
可让 SQLite 回放它。

### 3.2 运行脚本

```sh
# 最近邻分数分布（2,000 张抽样）。
./scripts/calibrate-similar.py /tmp/pocketgallery.db

# 不同下限、更大样本、可复现 seed。
./scripts/calibrate-similar.py /tmp/pocketgallery.db --sample 4000 --seed 7 --min-score 0.80

# 直接给带标注对打分（不涉及抽样）。
./scripts/calibrate-similar.py /tmp/pocketgallery.db --pairs 1001474603:1000502908,1001682683:1001682682

# 机器可读输出，用于构建间 diff。
./scripts/calibrate-similar.py /tmp/pocketgallery.db --json > /tmp/calibration.json
```

选项：`--model-version`（默认 `mobileclip-s0-136-v8`）必须与被打分的行匹配；
`--sample 0` 比较整个库（O(n²)，仅小库用）；`--min-score` / `--relative-min`
移动扫描范围。

脚本解码 float16 小端向量，丢弃非有限/零范数行，排除视频与原图备份，并在
存在 `photo_shape_features`（`canonical-hog-v1`）时自动应用
`HybridSimilarityScorer`（传 `--clip-only` 可对比纯 CLIP）。没有设备 DB 的
离线模型与重排器评估用 `scripts/benchmark-similarity.py`。

### 3.3 选阈值

1. 准备约 20–50 个带标注正样本对（连拍、编辑版本、同一主体）与约 20 个
   负样本对（不同主体、不同应用）。
2. 跑 `--pairs`，记录正/负余弦分布。
3. 在负样本分布保持在下限之下的位置选 `SIMILAR_MIN_SCORE`（精度优先）；用
   最近邻分位数看有多少照片会因此无结果。
4. 选 `SIMILAR_RELATIVE_MIN` 让紧凑簇展示整个簇而非前 20 个成员：在本库上，
   最佳分数 88–92% 以内的结果表现相似。
5. 用日期、模型版本与 fingerprint 更新 §1 的表格、本文基线以及
   `docs/FIXES.md`（或发布说明）。

---

## 4. 文字查询评估

排序没有自动指标（取决于用户的 OCR 覆盖与意图），所以用小的固定查询集
手工评估。记录每个命中落在哪个分区：精确命中绝不能被挤进仅语义分区，
仅语义命中应保持其余弦顺序：

| 查询 | 必须出现什么 | 备注 |
| --- | --- | --- |
| `purple patterned fabric` | 那些布料照片，最好前 5 | 2026-12-10 实测：5 张全在前 9 |
| `receipt` | 截图/OCR 命中在前 | FTS 主导 |
| `dog` | 狗的照片 | 仅语义，无 OCR |
| `股票行情截图` | 股票截图在前 | 译为 `stock market screenshot`；FTS 仍对原文运行 |
| 词表外的中文概念，如 `龙` | 仅 FTS | 无翻译 → 跳过语义半区 |
| 文件名片段 | 那张照片 | 融合后 FTS 的精确性必须保住 |

每个查询记录：第一张相关照片的排名、前 10 中有几张相关、OCR 高亮是否仍然
出现、结果总数。跨构建比较；某一行的回退就是一份具体的缺陷报告。

代码中已有的诊断：

- `SimilarSearch` —— 每次相似搜索的 `source`、`cached`、`candidates`、
  `top=[id to score]`、`kept`、`minScore`。
- `EmbeddingPipeline` —— 逐照片失败、清理数、驻停失败数、扫描摘要。
- 设置 → "重建语义索引" 会清空行与驻停失败。

---

## 5. 已知限制（不要围着它们校准）

- **CJK 文字查询走视觉词表。** 内置 tokenizer 没有 CJK 词表；无关中文查询
  实测余弦 0.90–0.92。`SearchQuery.semanticText` 现在把汉字查询经
  `ChineseVisualLexicon`（简繁别名，最长匹配优先）映射并嵌入英文概念。
  未识别的汉字词与假名/谚文仍只走 FTS。这在不重建索引的前提下桥接了常见
  概念，但它不是通用翻译器：真实查询缺失时就扩充表，或改用多语言图文
  编码器（扩展文档 §4.2）。
- **截图是 OCR 优先。** 中心裁剪丢失大部分 UI；对含文字照片保持 FTS 权重
  有意义。
- **白底截图之间合理地互得 ~0.999。** 不要用守卫去"修"它；预处理后输入
  确实几乎相同。
- **模型变更使索引失效。** asset 大小或配方/编码版本变更时
  `EmbeddingFingerprint` 会清行，因此这类变更后必须重新校准。
- **方向不对称。** 文→图与图→图用不同编码器；图→图分数低不代表照片无法
  通过描述找到，反之亦然。

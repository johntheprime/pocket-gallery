# 视觉相似度精度研究（中文版）（`F104`，`1.42.0`）

> 本文是 [`SIMILARITY-ACCURACY-STUDY.md`](SIMILARITY-ACCURACY-STUDY.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

**日期：** 2026-12-30
**基线：** `v1.41.1`（`versionCode 219`，commit `31594fa`，`mobileclip-s0-136-v7`，512d INT8 QDQ 中心裁剪）
**选定架构：** 两阶段离线检索 —— 未修改的 MobileCLIP-S0
（`mobileclip-s0-136-v8`）全局 embedding 负责第一阶段有界召回 + 纯 Kotlin
`128d` 规范化前景 ROI 形状旁路向量（`canonical-hog-v1`），配合前景置信度
门控的混合重排（`HybridSimilarityScorer`）。

---

## 1. 问题陈述与根因诊断

用户反馈"查找相似"把**物体形状不同但表面颜色/纹理相似**的照片（例如
玳瑁色矩形眼镜 vs. 玳瑁色圆框眼镜）排在**形状相同但颜色/材质不同**的照片
（例如圆框玳瑁色 vs. 圆框哑黑或银丝眼镜）*之上*。

对已发布流水线（`v1.41.1`）的实证检查找到了两层独立的根因：

1. **全局 MobileCLIP-S0（`136x136` INT8 QDQ）的表示偏置：**
   - 对比式网络级 CLIP embedding 编码语义类别（"眼镜"）与全局颜色/纹理
     统计量的强度远高于细粒度 2D 轮廓几何。
   - 在可复现的留出眼镜基准上（`scripts/benchmark-similarity.py`，语料
     哈希 `664751c58f8091e1`），基线 `mobileclip-s0-136-v7` 的困难对
     ROC-AUC（`same_frame_diff_tex` vs. `diff_frame_same_tex`）仅
     `0.5785`，平均分差仅 `+0.0278`（`0.7890` vs. `0.7612`），mAP
     `0.3791`，查询级困难对胜率仅 `28.1%`（71.9% 的查询把至少一个错误
     边框的同纹理干扰项排在最佳匹配边框之上！）。
2. **`v1.41.1` 的流水线与打分缺陷：**
   - **EXIF 方向与 alpha 透明：** `OnnxEmbeddingEngine` 解码位图时不归一化
     EXIF 旋转标签，`ImagePreprocessor` 忽略半透明 PNG/WebP 的 alpha 通道，
     导致旋转或透明资源产生不一致的 embedding。
   - **预处理中的非正方形边界情况：** 当 `BitmapFactory` 返回小于目标的
     图像或极端长宽比时，裁剪边界需要显式方形钳制。
   - **逐查询堆抖动与无界 `ALL` 排序：** `GalleryRepository.similarPhotos`
     与 `semanticPhotoIds` 把每行解码成两个新的 `FloatArray(512)` 分配
     （2.8 万张库上约 112 MB 临时垃圾），备份/视频行在 Kotlin 侧过滤而非
     SQL，且畸形/截断的 float16 blob 会抛异常。
   - **陈旧缓存与 fingerprint 缺口：** `PhotoEmbeddingEntity` 不跟踪源文件
     `dateModifiedMs` / `sizeBytes`；`EmbeddingFingerprint` 不含实际向量
     `dim`，存储 fingerprint 缺失时也无法处理旧行。
   - **UI 区间矛盾：** `SimilarResultsScreen` 显示 `roundToInt()` 百分比，
     而 `SimilarityBands.bandStart` 按 10% 向下取整，导致 `0.7999` 的匹配
     可在 `70–80%` 区间里显示为 `80%`。

---

## 2. 约束与设计门

任何被接受的方案必须同时满足全部项目约束：

- **100% 离线、零 `INTERNET` 权限**（无远程 API、无动态下载）。
- 索引与 2.8 万张照片查询延迟**无速度回归**，且**无内存/APK 膨胀**。
- **保留文生图语义搜索（`semanticPhotoIds`）** —— 512d MobileCLIP 图文
  联合空间必须保持完好无损。
- **一般照片类别无回归** —— 近重复连拍、风景/场景、非眼镜物体与截图
  不得退化。
- **干净的 Room 迁移与优雅回填** —— 从 DB v12（`v1.41.1`）升级时绝不能
  崩溃或阻塞搜索，旁路特征回填期间也一样。
- **严格的训练/验证 vs. 留出测试纪律** —— 超参数与模型选择只在验证集上
  进行，并在未见的留出测试集上验证一次（不相交的纹理、不相交的背景、
  4 种未见眼镜几何）。

---

## 3. 候选方案类的系统评估

四个必需的方案类全部实现，并经 `scripts/benchmark-similarity.py` 对真实
内置 `app/src/main/assets/models/vision_model.onnx`（`136x136` INT8 QDQ）
做基准。

### 第 1 类 — 仅校准与排序（不改 re-embedding 架构）

| 候选 | Val glAUC | Test glAUC | Test glMgn | Test glMAP | Test Win% | Test ScAUC | 结论 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| 基线 `mobileclip-s0-136-v7` | 0.5660 | 0.5785 | +0.0278 | 0.3791 | 28.1% | 0.9903 | 参照 |
| 均值中心化（val 均值） | 0.6007 | 0.6019 | +0.0639 | 0.3782 | 28.1% | 0.9903 | **否决** —— mAP 与 Win% 无改善；依赖随照片增加而漂移的全库统计 |
| PCA / ZCA 白化（val 上拟合） | 0.5208 | 0.5675 | +0.0367 | 0.3808 | 34.4% | 0.9879 | **否决** —— 测试 AUC 回退；放大噪声维度且随用户库漂移 |
| Alpha-QE（top-3 倒数扩展） | 0.7066 | 0.5188 | +0.0067 | 0.3160 | 25.0% | 0.8696 | **否决** —— 把查询拉向纹理匹配的干扰项，场景 AUC 受损（-0.1207） |

**第 1 类结论：** 纯后处理无法找回单个 136x136 全局 CLIP 向量已经丢弃的
几何轮廓信息。

### 第 2 类 — 预处理与输入表示变更

| 候选 | 主机 ms/张 | Val glAUC | Test glAUC | Test glMgn | Test glMAP | Test Win% | Test ScAUC | 结论 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| 基线中心裁剪（`136x136`） | 110.05 | 0.5660 | 0.5785 | +0.0278 | 0.3791 | 28.1% | 0.9903 | 参照 |
| 保持长宽比 letterbox（`136x136`） | 109.37 | 0.6059 | 0.6008 | +0.0363 | 0.3780 | 28.1% | 0.9855 | **否决为唯一修复** —— AUC 边际收益，Win% 零改善 |
| 5-crop CLIP 平均 | 558.87 | 0.5399 | 0.5521 | +0.0222 | 0.3803 | 28.1% | 0.9952 | **否决** —— 索引**慢 5.08 倍**且测试 glAUC 更差 |
| Sobel 边缘幅值 RGB → CLIP | 116.21 | 0.7465 | 0.6185 | +0.0521 | 0.3852 | 43.8% | 0.9807 | **否决** —— 若替换 CLIP 会破坏文生图对齐；若作第二编码器则 ONNX 推理成本翻倍（慢 2 倍） |

**第 2 类结论：** EXIF 方向归一化与 alpha 叠白合成是有价值的正确性修复
（保留进 `mobileclip-s0-136-v8`），但只改 CLIP 的输入裁剪无法解决
形状-vs-纹理混淆 —— 除非破坏文字搜索或成倍增加 ONNX 运行时。

### 第 3 类 — 轻量离线形状描述子 + 混合重排

| 候选 | 主机 ms/张 | 字节/张 | Val glAUC | Test glAUC | Test glMgn | Test glMAP | Test Win% | Test ScAUC | 结论 |
| --- | ---: | ---: | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| CLIP + 64d RGB 颜色直方图（消融） | 111.14 | 1,152 | 0.6146 | 0.5394 | +0.0149 | 0.3433 | 28.1% | 0.9855 | **否决** —— 证实颜色特征加剧纹理偏置 |
| 仅 64 位感知 dHash | 0.35 | 8 | 0.6094 | 0.4563 | -0.0861 | 0.1499 | 28.1% | 0.9626 | **否决** —— 对平移、旋转、亮度敏感 |
| ORB 关键点匹配（子集消融） | 12.92 ms/对 | 不定 | — | 0.5061 | — | — | — | — | **否决** —— 两两 O(N) 匹配慢，光滑细镜圈上表现差，新增 OpenCV 原生依赖 |
| CLIP + 128d Sobel 边缘幅值网格 | 111.36 | 1,280 | 0.5712 | 0.5378 | +0.0182 | 0.3607 | 31.2% | 0.9807 | **否决** —— 缺方向不变性与 ROI 居中 |
| CLIP + 朴素全局 4x4x8 HOG（128d） | 124.69 | 1,280 | 0.6319 | 0.5125 | +0.0087 | 0.3290 | 31.2% | 1.0000 | **否决** —— 背景条纹 + 逐 cell 单位范数放大空 cell |
| CLIP + 梯度裁剪 HOG（128d） | 125.88 | 1,280 | 0.5764 | 0.5534 | +0.0211 | 0.3510 | 28.1% | 0.9710 | **否决** —— 仍用逐 cell 单位范数与纯亮度梯度 |
| CLIP + 160d 金字塔 HOG | 141.62 | 1,344 | 0.6372 | 0.5227 | +0.0119 | 0.3338 | 28.1% | 1.0000 | **否决** —— 向量更大，背景/范数缺陷依旧 |
| 纯 `canonical-hog-v1`（128d，无 CLIP） | 12.71 (Py) / 0.28 (JVM) | 256 | 0.8993 | 0.7972 | +0.0962 | 0.6051 | 87.5% | 0.8478 | **诊断性** —— 形状几何强，但不能在场景/截图上替代语义相似度 |
| CLIP + `canonical-hog-v1`（无门控消融） | 122.76 | 1,280 | 0.8872 | 0.7346 | +0.0719 | 0.6028 | 71.9% | 0.8647 | **否决** —— 提升眼镜，但场景/截图 AUC 退化 -0.1256 |
| **选定：CLIP + `canonical-hog-v1`（前景门控）** | **122.76 (Py) / +0.28 ms (JVM)** | **1,280 (+256 B)** | **0.9184** | **0.7081** | **+0.0643** | **0.5698** | **65.6%** | **0.9903** | **接受** —— 留出集上最佳形状提升，且**0.0000**合成场景/连拍回归，无新增模型或原生库 |

**`canonical-hog-v1` 为何在朴素 HOG 失败之处成功：**
1. **边界模型前景 ROI 提取：** 在平滑后的 80px 长边缓冲上计算周界颜色
   均值与 MAD，估计 `borderCoherence = clamp(1 - (max(tbDrift, lrDrift)*1.8 + borderDev*2.0))`，
   定位前景显著框，并重采样居中、尺度归一化的 `64x64` 方形 ROI
   （消除偏心平移与尺度不匹配）。
2. **跨 RGB 通道取最大值的 Sobel 梯度：** 每像素取最强的 RGB 通道梯度，
   使与背景亮度相近的彩色镜框仍产生清晰轮廓。
3. **无符号 `[0, pi)` 方向角 + 自适应噪声底 + 全局 L2 范数：** 忽略颜色
   极性（暗底亮纹 vs. 亮底暗纹），丢弃低幅值背景涟漪，并对 4×4×8 直方图
   做全局 L2 归一化，使空 cell 永不被放大。
4. **前景置信度门控（`HybridSimilarityScorer`）：** 仅当两张照片都有连贯
   的局部化前景（`min(srcFg, candFg) > 0.50`，在 `[0.50, 0.75]` 平滑过渡）
   **且** CLIP 把它们放进同一语义邻域（`clipScore > 0.55`，在
   `[0.55, 0.67]` 过渡，`maxShapeWeight = 0.65`）时才混合形状相似度。
   全幅场景（前景均值 0.103）与 UI 截图（前景均值 0.000）自动跳过形状
   重排 —— 实现**逐位相同的 `0.9903` `scene_auc`**，且查询照片是场景或
   截图时完全跳过第二阶段 SQLite 查询。

### 第 4 类 — 替代端侧模型与学习的度量适配器

| 候选 | 模型 / 成本 | Val glAUC | Test glAUC | Test glMgn | Test glMAP | Test Win% | Test ScAUC | 结论 |
| --- | --- | ---: | ---: | ---: | ---: | ---: | ---: | --- |
| Val 训练的 512→64 对比线性适配器 | +128 B/张，约 0.02 ms | 1.0000 | 0.5592 | +0.0426 | 0.3618 | 37.5% | 0.9831 | **否决** —— 严重过拟合（val `1.0000` → 留出测试 `0.5592`，比基线还差！） |
| DINOv2-small INT8 旁路（架构分析） | 约 22 MB APK，+80–150 ms/张，Apache-2.0 | N/A | N/A | N/A | N/A | N/A | N/A | **否决** —— 违反无速度回归门（索引成本 2 倍）且新增约 22 MB APK 体积 |
| MobileCLIP-S2 / SigLIP 替换（架构分析） | 约 35–90 MB APK，推理慢 2–3 倍 | N/A | N/A | N/A | N/A | N/A | N/A | **否决** —— 违反速度与 APK 预算，且需重新验证文生图中英提示词 |

---

## 4. 最终架构摘要（`v1.42.0` / `versionCode 220`）

1. **单次解码双重提取（`OnnxEmbeddingEngine.embedImageWithShape`）：** 每张
   照片只解码一次（EXIF 转正、alpha 叠白），同时产出 512d MobileCLIP-S0
   embedding（`mobileclip-s0-136-v8`）与 128d `canonical-hog-v1` 形状向量 +
   `foregroundConfidence`（在 80px 降采样缓冲上 JVM 开销约 `0.28 ms`）。
2. **独立的 Room v13 旁路表（`photo_shape_features`，`MIGRATION_12_13`）：**
   存储 `photoId`（到 `photos` 的 CASCADE 外键）、256 字节 float16 向量、
   `dim`、`featureVersion`、`foregroundConfidence` 与源文件版本
   （`sourceModifiedMs`、`sourceSizeBytes`）。未修改的 `photo_embeddings`
   保证 `semanticPhotoIds()` 100% 不变。
3. **零分配两阶段搜索（`GalleryRepository.similarPhotos` + `VectorMath`）：**
   - 第一阶段：SQL keyset 分页扫描（`pageActiveByModelAfter`），在 SQL 中
     排除备份/视频，复用 `FloatArray` 暂存缓冲（`VectorMath.decodeNormalizedInto`，
     消除 2.8 万张库上每查询约 112 MB 的分配抖动），并用有界最小堆
     `TopKCollector(rerankPoolSize(limit))`（有限 limit 用 `64..2048`；
     `ResultLimit.ALL` 用全量流式重排）。
   - 第二阶段：**仅**对第一阶段的 top-K 候选取 `photo_shape_features`
     （若 `sourceFg <= 0.50f` 则完全跳过 SQL 查询），经
     `HybridSimilarityScorer` 重排，并应用现有 `minScore` / `relativeMin` /
     `ResultLimit` 规则。
4. **线程安全与一致性：** `ClipTokenizer` 缓存改用 `ConcurrentHashMap`；
   `OnnxEmbeddingEngine` 把每次运行绑定到 session 的不可变版本，在关闭/
   换 session 前等待 `activeRuns == 0`；`EmbeddingIndexWorker.cancelAndAwait()`
   在换模型/重置前排空运行中的 worker，`SettingsViewModel` 在
   `Dispatchers.IO` 上关闭引擎；`EmbeddingPipeline` 防止运行中途换模型的
   写入；`ClipModelStore` 校验 batch=1 与 77 token 文本输入形状；
   `EmbeddingFingerprint` 推进 `RECIPE_VERSION = 2` 并跟踪实际 `dim` +
   `shapeFeatureVersion` + 旧行；`SimilarResultsScreen` 改用
   `SimilarityBands.displayPercent`（向下取整）消除 `80%` 出现在
   `70–80%` 区间的错配。
5. **许可与依赖：** 零新增外部库、零新增 ONNX 模型、零 `INTERNET` 权限。
   全部新代码是 `com.pocketgallery` 内的原创纯 Kotlin。

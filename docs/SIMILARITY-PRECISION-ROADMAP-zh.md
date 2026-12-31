# 相似度精度路线图 — 下一级（中文版）（`R-1`…`R-3`）

> 本文是 [`SIMILARITY-PRECISION-ROADMAP.md`](SIMILARITY-PRECISION-ROADMAP.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

**状态：** 计划，尚未实现（2026-12-31）。
**已发布基础：** `canonical-hog-v1` 形状重排（F104，1.42.0）、ROI 颜色/纹理
旁路（`roi-color-hsv-v1`，F111，1.49.0）、前景 ROI CLIP 第二遍
（`roi-clip-v1`，F112，1.50.0）。

本文负责 F111/F112 之后剩余的质量轨道。基准记录标准仍是
`docs/reference/SIMILARITY-ACCURACY-BENCHMARK.md`；其留出集数字描述的是
**1.42.0 两通道流水线**，而非 1.50.0 四通道版本。因此以下一切工作都从
一个共同前提开始。

---

## R-0（前提）— 在基准 harness 上重新校准新通道

F111/F112 引入的级联常量（`MAX_TEXTURE_WEIGHT = 0.45`、
`MAX_ROI_WEIGHT = 0.60`、级联顺序）是启发式的 —— 按失败模式推理选出，
**不是**在校准语料上拟合的。它们刻意保守且带门控，回归风险有界，但下一个
会话应在调整其他任何东西之前先把它们变成实测数字。

实现指南：

1. **扩展 Python harness**（`scripts/benchmark-similarity.py`），加入两个
   新通道。两份 KDoc 规格都写成可移植的：
   - 纹理（`TextureDescriptor.extractFromRoi`）：KDoc 记录了精确的 HSV
     分桶公式（2x2 cell、8 个色相桶按 `s*v` 加权、3 个无彩色桶按
     `(1-s)*v` 加权、L2 归一化），采样与 Python HOG 相同的规范化 ROI。
   - ROI CLIP：对前景方形裁剪运行内置 `vision_model.onnx`（Python HOG 已
     计算等价框；把带 padding 的方形暴露为归一化矩形）。镜像 Kotlin 门
     `foregroundConfidence >= 0.50`。
2. **混合一致性：** 从 `HybridSimilarityScorer.scoreWithBreakdown` 移植
   级联（形状 → 纹理 → ROI，各经 `rampClip * rampFg` 门控），并在
   `ShapeDescriptorParityTest` / 导出固件中加入纹理向量，使 Kotlin ↔
   Python 保持数值锁定。
3. **重跑 val/test**，在 `docs/reference/` 记录新的留出表（新文档或基准
   记录中的新小节；不要重写 1.42.0 的表）。
4. **只在 `val` 上拟合常量**（网格搜索
   `MAX_SHAPE_WEIGHT ∈ [0.45..0.65]`、`MAX_TEXTURE_WEIGHT ∈ [0.25..0.60]`、
   `MAX_ROI_WEIGHT ∈ [0.35..0.80]`，外加级联顺序），在 `test` 上验证一次，
   作为修复级变更发布并把回归数字记入 `docs/FIXES.md`。
5. **设备校准：** 导出真实照片库 DB，运行 `scripts/calibrate-similar.py`，
   对照新分数分布对 78% 默认下限与区间语义做合理性检查（流程见
   `docs/reference/SEMANTIC-SEARCH-CALIBRATION.md`）。

成功标准：眼镜困难对测试 ROC-AUC 高于 0.7081 记录，且场景/连拍/截图守卫
零回归；每个常量都能追溯到实测扫描。

---

## R-1（轨道 3）— 扩充评估语料并去合成化

1.42.0 的 val→test 差距（眼镜困难对 ROC-AUC 0.92 → 0.71）说明合成语料对
真实世界变化覆盖不足：姿态、光照、运动模糊、真实相机传感器、杂乱背景。
在它上面拟合的任何常量都有同样的过拟合风险。

实现指南：

1. 保持**零私有数据规则**（`CONTEXT.md`）：语料不含用户照片。不用手绘
   几何，改为从**公有领域数据集**生成，仅以小型派生 asset 形式入库：
   - 物体类别：以多组 yaw/pitch 角度渲染公有 3D 模型（CC0，如 Poly Haven
     或精选 CC0 集合）—— 这同时填补有记录的 3D 旋转缺口
     （`canonical-hog-v1` 局限 #3）。
   - 背景：CC0 摄影裁剪作为合成底板（繁忙街道、货架、布料、大理石）
     —— 填补局限 #2（杂乱背景目前回退到纯 CLIP）。
   - 保留现有连拍/截图/场景生成器不变（它们是零回归守卫）。
2. 语料生成器变更随新的语料 SHA-256 前缀一起发布（与 `pg-sim-bench-v1`
   同一模式），保证基准运行可复现且泄漏可见。
3. 在扩充后的语料上重跑 R-0 的校准；报告按类别的增量。阈值变更只依据
   留出集决定。
4. 加一个**真实照片库代理指标**：用导出的设备 DB，在维护者人工核验的小型
   手工标注集上跑 `calibrate-similar.py --pairs`；把计数记录进校准文档
   （无照片，只有照片 ID + 标签，排除私有信息）。

成功标准：下一次常量拟合前，眼镜困难对的 val/test 差距降到约 0.10 以内。

---

## R-2（轨道 4）— 学习型轻量重排器

今天的级联是手写的门控线性混合序列。对同样特征跑一个极小的学习模型，可以
按分数区间自适应权重（低 CLIP 候选需要的加权不同于近阈值候选）。

实现指南：

1. **每个候选对的特征向量**（查询时已全部算好）：
   `[clipScore, shapeScore, textureScore, roiClipScore, sourceFg,
   candidateFg, rampClip]` → 7 个输入。
2. **训练数据：** R-1 扩充后的语料（带标注的同物体 / 困难负样本对）。
   在 Python 离线训练：
   - 模型：先逻辑回归（7 权重 + 偏置 —— 极易移植），仅当 LR 仍留有精度
     空间时才用 MLP（7→8→1，tanh）。
   - 约束：单调性健全性检查 —— 学习到的分数不得反转零回归守卫
     （连拍/截图）；把它们作为验证测试，而不是训练损失。
3. **把权重移植**成纯 Kotlin 对象（如 `LearnedSimilarityReranker.kt`）：
   `FloatArray` 常量 + 一次点积；无运行时依赖，与包内其余部分一样框架
   无关。在 KDoc 记录训练脚本哈希 + 语料 SHA。
4. **Fingerprint：** 仅当*存储的*旁路向量变化时才 bump
   `TextureDescriptor.INDEX_VERSION` 邻近的打分版本（它们不变 —— 本项
   只在查询时生效）；改为把重排器版本记录进 embedding fingerprint，
   权重变更不重建任何东西但仍有日志。
5. **测试：** `LearnedSimilarityRerankerTest` 断言 (a) 与 Python 计算分数
   固件完全一致，(b) 第 2 步的守卫不变量，(c) 重排器关闭时回退到级联
   （`SettingsStore` 开关，A/B 验证后默认开）。
6. **发布：** 藏在设置"高精度匹配"开关后（一个版本默认关），不收集任何
   数据（离线应用），维护者手动 A/B，然后翻转默认。

成功标准：重校准级联之上，留出测试上眼镜困难对 ROC-AUC ≥ +0.05，守卫
零回归。

---

## R-3（轨道 5）— 用户设置背后的更大/更强编码器

MobileCLIP-S0 在 136px 输入上是全局与 ROI 通道共同的天花板。更强的编码器
会抬升下游一切 —— 但有真实代价。

必须尊重的代价（全部是 `AGENTS.md`/`CONTEXT.md` 的硬约束）：

| 代价 | S0（当前） | S1/S2 估计 | SigLIP2-B 估计 |
| --- | --- | --- | --- |
| 单张推理 | 约 94 ms 主机 ARM64 | 约 2–3× | 约 3–5× |
| 视觉 ONNX asset | 约 40 MB | 约 60–80 MB | 约 90–110 MB |
| 每 session RAM | 低 | 约 1.5× | 约 2× |

实现指南：

1. **模型获取（离线）：** 把候选模型导出为 ONNX，烘焙预处理归一化，与
   当前 S0 图完全一致（应用不得二次归一化 —— 见 `ImagePreprocessor`
   文档）。任何应用变更前先在主机上用
   `scripts/benchmark-similarity.py --model ...` 验证。
2. **打包策略：** 不要把大模型加进默认 APK。两个选项，按偏好排序：
   - 经现有 `ClipModelStore` 自定义 bundle 导入路径（设置 → 高级已接受
     image.onnx/text.onnx/tokenizer.json zip）作为免下载的 **"高精度"
     asset 包**发布 —— 导入本身零代码变更。
   - 或拆分 APK 变体（`products`/flavor），若商店分发让导入 UX 太粗糙。
3. **按模型隔离配方：** embedding 必须带模型版本标签（已成立：
   `photo_embeddings.modelVersion` + fingerprint）。切换模型经
   `ensureIndexFingerprint` 失效并重建 —— 发布前验证 2.8 万张照片的重建
   UX 可接受（与待完成的 F104 设备清单同一道门）。
4. **热/电池门：** 在物理参考设备上带热调节器日志跑 2.8 万张回填；单
   worker 下触发持续节流的模型无论精度如何都出局。
5. **UI：** 设置 → 搜索新增"匹配引擎"行（快速 / 高精度），带诚实的体积 +
   重建时间警告；字符串覆盖四个 locale；`SettingsScreen`/`ModelRows` 模式
   已在 OCR 引擎上存在 —— 镜像它。
6. **仅在 R-0/R-1 之后：** 为新编码器重新校准阈值；78% 下限与区间语义是
   编码器专属数字。

成功标准：S1 级编码器在扩充语料上总体 mAP ≥ S0 + 0.10，才配得上这个
开关。

---

## 顺序与依赖

```
R-0 重校准  →  R-1 语料  →  R-2 重排器  →  R-3 编码器
        \______________________________________________|
                （R-3 的验收门也需要 R-1 的语料）
```

R-0 很小，应作为下一个相似度会话。R-1 解锁其余。R-2 与 R-3 相互独立，
但都消费 R-1。

## 本计划依赖的未决项

- F104/F111/F112 的物理设备门（`docs/TODO.md`）—— 设备端重建/热图景
  落地前不应开始精度工作。
- `docs/reference/OFFLINE_VISUAL_SEARCH_EXPANSION.md` §6–§8 仍是更广的
  视觉搜索前瞻路线图（扩展索引、区域感知打分）；本文只收窄到精度。

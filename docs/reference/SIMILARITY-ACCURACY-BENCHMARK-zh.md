# 视觉相似度精度与性能基准（中文版）（`F104`，`1.42.0`）

> 本文是 [`SIMILARITY-ACCURACY-BENCHMARK.md`](SIMILARITY-ACCURACY-BENCHMARK.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

**日期：** 2026-12-30
**基线：** `v1.41.1`（`versionCode 219`，commit `31594fa`，`mobileclip-s0-136-v7`）
**候选 / 已发布：** `v1.42.0`（`versionCode 220`，`mobileclip-s0-136-v8` + `canonical-hog-v1` 前景门控混合）
**基准 Harness：** `scripts/benchmark-similarity.py`（`pg-sim-bench-v1`，语料 SHA-256 前缀 `664751c58f8091e1`）

> **硬件 / 设备门状态：** **`device speed gate not run`** —— 本环境未连接物理参考
> ARM64 Android 13 设备（或 release 签名 keystore）。以下精度数字是对真实
> 已发布 `vision_model.onnx` 在主机 ARM64 CPU 上测得；查询/提取计时在主机
> ARM64 JVM/Python 代理上测得；Android Room v12→v13 真机升级验证：
> **在 ARM64 模拟器上通过**（`v1.41.1 / vc 219` → `v1.42.0 / vc 220`，
> `PRAGMA user_version: 12 → 13`，零 logcat 崩溃，Room `TableInfo` 校验通过，
> 迁移后 SQLite DB 上 `PRAGMA table_info`/`index_list`/`foreign_key_list` +
> `ON DELETE CASCADE` 均已验证）。以下全部精度与延迟指标均为**合成主机 /
> JVM 代理基准；物理 ARM64 Android 13 设备速度与真实个人照片库验证仍待
> 完成**。真机 2.8 万张索引/查询/内存验证记录在 `docs/TODO.md` 的
> `1.42.0 — F104` 下。

---

## 1. 基准语料与泄漏防护

评估语料在代码中确定性地生成，**零私有用户照片**：

- **验证集（`val`，seed 101）：** 45 张图，278 个带标注对
  - 4 种眼镜形状（`round`、`rectangular`、`cat_eye`、`aviator`）× 4 种风格
    （`matte_black`、`gold_metal`、`cobalt_blue`、`emerald_stripe`）× 3 种
    背景（`studio_white`、`warm_wood`、`linen_grid`），带随机缩放
    （`0.76–1.04`）、偏心平移、旋转（`±9°`）、阴影、镜片染色与 JPEG 压缩
    （`q=78..94`）。
  - 2 种非眼镜物体（`mug`、`bottle`）、4 个合成风景场景（各 2 种构图/曝光
    变体）、**3 组近重复连拍（每组 3 张，带裁剪/曝光/JPEG 抖动）**，以及
    2 个 UI 应用截图主题（各 3 个不同内容屏）。
- **留出测试集（`test`，seed 202）：** 77 张图，893 个带标注对
  - **8 种眼镜形状**（4 种已见 + **4 种完全未见**：`hexagonal`、
    `browline`、`oval`、`oversized_square`）× **4 种未见纹理/颜色**
    （`tortoiseshell`、`silver_wire`、`crimson_acetate`、`amber_crystal`）
    × **4 种未见背景**（`marble`、`dark_slate`、`fabric_stripes`、
    `warm_linen`）。
  - 4 种非眼镜物体（含 2 种未见：`watch`、`triangle_stand`）、6 个未见风景
    场景（各 2 变体）、**4 组未见近重复连拍（每组 3 张）**，以及 3 个 UI
    截图主题（含未见的 `feed_dark`）。

全部超参数（`MAX_SHAPE_WEIGHT = 0.65`、`CLIP_GATE = 0.55`、
`CLIP_RAMP = 0.12`、`FOREGROUND_FLOOR = 0.50`、`FOREGROUND_RAMP = 0.25`）
都在 `val` 上选定，并在留出 `test` 上验证一次。

---

## 2. 复现命令

```sh
# 1. 对内置 MobileCLIP-S0 ONNX 跑完整候选类基准
python3 scripts/benchmark-similarity.py \
    --model app/src/main/assets/models/vision_model.onnx \
    --json-out /tmp/pr1-benchmark.json

# 2. Kotlin <-> Python 跨语言数值一致性、Room v12->v13 DDL、
#    以及 28,000 张照片的 JVM 查询速度/内存回归套件
./gradlew testDebugUnitTest \
    --tests "com.pocketgallery.ShapeDescriptor*" \
    --tests "com.pocketgallery.HybridSimilarity*" \
    --tests "com.pocketgallery.SimilarityBenchmark*"

# 3. 完整 Android 构建、单元测试与 lint 门
./gradlew testDebugUnitTest assembleDebug lintDebug

# 4. 设备端真实照片库校准与混合对检查（需要导出的 DB）
./scripts/calibrate-similar.py /tmp/pocketgallery.db --model-version mobileclip-s0-136-v8
```

---

## 3. 精度结果（前后对比）

### 3.1 汇总指标 — 验证集与留出测试集

| 指标 | 数据集 | 基线（`v1.41.1`） | 已发布（`v1.42.0`） | 变化 |
| --- | --- | ---: | ---: | ---: |
| **眼镜困难对 ROC-AUC**（`same_frame_diff_tex` vs `diff_frame_same_tex`） | Val | 0.5660 | **0.9184** | **+0.3524** |
| **眼镜困难对 ROC-AUC** | **Test** | 0.5785 | **0.7081** | **+0.1296** |
| **眼镜困难对分差**（`pos_mean − hard_neg_mean`） | Val | +0.0244 | **+0.1107** | **4.54×** |
| **眼镜困难对分差** | **Test** | +0.0278 | **+0.0643** | **2.31×** |
| **眼镜同框异纹理均值**（目标 `>= 0.78`） | **Test** | 0.7890 | **0.8110** | **+0.0220** |
| **眼镜异框同纹理均值**（目标 `< 0.78`） | **Test** | 0.7612 | **0.7466** | **-0.0146** |
| **眼镜 Precision@3 / Recall@3** | **Test** | 0.2292 | **0.4479** | **相对 +95.4%** |
| **眼镜检索 mAP** | Val | 0.6133 | **0.9487** | **+0.3354** |
| **眼镜检索 mAP** | **Test** | 0.3791 | **0.5698** | **相对 +50.3%** |
| **眼镜查询困难对胜率**（最佳同框 > 最佳同纹理干扰项） | Val | 68.8% | **100.0%** | **+31.2 pp** |
| **眼镜查询困难对胜率** | **Test** | 28.1% | **65.6%** | **2.33× (+37.5 pp)** |
| **非眼镜物体困难对 ROC-AUC** | **Test** | 0.9398 | **0.9815** | **+0.0417** |
| **非眼镜物体困难对分差** | **Test** | +0.1838 | **+0.2220** | **+0.0382** |
| **场景/连拍 vs. 截图 ROC-AUC**（回归守卫） | Val | 0.9833 | **0.9833** | **0.0000** |
| **场景/连拍 vs. 截图 ROC-AUC**（回归守卫） | **Test** | 0.9903 | **0.9903** | **0.0000** |
| **近重复连拍 ROC-AUC**（回归守卫） | Val | 0.9057 | **0.9158** | **+0.0101** |
| **近重复连拍 ROC-AUC**（回归守卫） | **Test** | 0.9709 | **0.9709** | **0.0000** |
| **总体检索 mAP**（全部查询） | **Test** | 0.6792 | **0.7816** | **+0.1024（相对 +15.1%）** |
| **总体两两 ROC-AUC** | **Test** | 0.7182 | **0.7633** | **+0.0451** |

### 3.2 留出测试集分组平均相似度明细

| 对分组 | 基线（`v1.41.1`） | 已发布（`v1.42.0`） | 效果 |
| --- | ---: | ---: | --- |
| `glasses_same_frame_diff_tex`（正样本） | 0.7890 | **0.8110** | 干净地越过 78% 默认下限 |
| `glasses_diff_frame_same_tex`（困难负样本） | 0.7612 | **0.7466** | 被进一步压到 78% 默认下限之下 |
| `glasses_diff_frame_diff_tex`（简单负样本） | 0.7013 | 0.7029 | 稳定 |
| `object_same_shape_diff_tex`（正样本） | 0.7092 | **0.7361** | 改善 |
| `object_diff_shape_same_tex`（困难负样本） | 0.5253 | **0.5142** | 降低 |
| `burst_near_duplicate`（正样本） | 0.9799 | **0.9799** | 逐位相同（合成连拍零回归） |
| `burst_unrelated`（负样本） | 0.8886 | **0.8886** | 逐位相同 |
| `scene_same_or_burst`（正样本） | 0.9876 | **0.9876** | 逐位相同（合成场景零回归） |
| `scene_unrelated`（负样本） | 0.9036 | **0.9036** | 逐位相同（零回归） |
| `screenshot_same_app_diff_content`（负样本） | 0.9682 | **0.9682** | 逐位相同（零回归） |
| `screenshot_diff_app`（负样本） | 0.8607 | **0.8607** | 逐位相同（零回归） |
| `cross_category_unrelated`（负样本） | 0.3902 | 0.3892 | 稳定 |

### 3.3 前景置信度门诊断（`canonical-hog-v1`）

| 类别 | 样本数 | 最小 | 均值 | 最大 | 门行为（`floor=0.50`，`ramp=0.25`） |
| --- | ---: | ---: | ---: | ---: | --- |
| `glasses` | 48 | 0.5884 | 0.8287 | 0.9740 | 100% 样本激活 |
| `object` | 18 | 0.5566 | 0.7717 | 0.9333 | 100% 样本激活 |
| `burst` | 21 | 0.0000 | 0.1320 | 0.7396 | 大多不激活；留出连拍零回归（`0.9709`） |
| `scene` | 20 | 0.0000 | 0.1027 | 0.5093 | 不激活（权重约 0）；合成场景零回归 |
| `screenshot` | 15 | 0.0000 | 0.0000 | 0.0000 | 不激活（0.0000）；跳过第二阶段 SQL 读取 |

### 3.4 跨语言 Kotlin ↔ Python 一致性

`ShapeDescriptorParityTest` 把 Kotlin 的 `ShapeDescriptor.extractFromArgb` 与
`HybridSimilarityScorer.score` 对照 6 个导出的语料样本
（`app/src/test/resources/shape_parity_fixture.json.gz`，覆盖圆框/矩形眼镜、
马克杯、场景与截图）：
- 全部 6 个样本的 `foregroundConfidence` 与 Python 的差异 `<= 2e-3`。
- 经 float16 往返的 128d 形状向量在 Kotlin 与 Python 间的余弦相似度在全部
  6 个样本上 `>= 0.999`。

---

## 4. 速度、内存、存储与 APK 体积

主机代理运行环境：`Darwin arm64`、OpenJDK 21.0.8（JVM 测试）、
Python 3.12.13 + ONNX Runtime 1.32.0（Python 基准）。

| 测量项 | 基线（`v1.41.1`） | 已发布（`v1.42.0`） | 变化 |
| --- | ---: | ---: | --- |
| **单张 CLIP 推理**（主机 ARM64 Python ORT 单线程） | 94.35 ms | 94.35 ms | 0.00 ms（同一 ONNX 模型） |
| **单张 `ShapeDescriptor` 提取**（Kotlin JVM，80×60 工作缓冲，100 次均值） | N/A | **0.282 ms** | **+0.282 ms（约占 CLIP 的 0.26%）** |
| **28,000 张查询延迟 — JVM 基准**（`SimilarityBenchmarkRegressionTest`，`k=200`，`pool=800`） | p50 **190.69 ms** / p95 **205.40 ms** | p50 **175.08 ms** / p95 **209.26 ms** | **p50 快 8.2%**（零分配解码抵消了第二阶段重排） |
| **28,000 张查询的逐行堆抖动** | 约 112 MB（每行 `2 × FloatArray(512)`） | **0 B/行**（可复用暂存缓冲） | **每查询减少 112 MB GC 抖动** |
| **28,000 张查询代理 — Python NumPy**（`clip` vs `clip + top-256 shape`） | p50 5.897 ms / p95 13.019 ms | p50 6.235 ms / p95 11.751 ms | +0.338 ms p50 |
| **每张照片的数据库存储** | 1,024 B（`photo_embeddings`） | 1,280 B（`photo_shape_features` 中 `+256 B`） | +256 B/张（2.8 万张约 7.2 MB） |
| **Debug APK 体积**（`app-arm64-v8a-debug.apk`） | 158,490,406 字节 | 159,957,910 字节 | 仅 debug dex 差异；零新增模型或原生库 |
| **文生图语义搜索（`semanticPhotoIds`）** | 512d MobileCLIP | 512d MobileCLIP（向量空间不变 + 零分配扫描） | 保留；查询 GC 更低 |

---

## 5. 局限与诚实的注意事项

1. **物理设备门待完成（`device speed gate not run`）：** 真实 ARM64
   Android 13 的热节流、SQLite `photo_shape_features` 读取的闪存 I/O，以及
   全库回填耗时（约 2.8 万张）仍需在设备上验证（清单已加入
   `docs/TODO.md`）。
2. **杂乱背景：** 当物体处于高度不均匀的背景中（如繁忙街道或多物体货架，
   周界边缘变化剧烈）时，`borderCoherence` 会降到 `0.50` 以下，
   `HybridSimilarityScorer` 会刻意回退到纯 MobileCLIP-S0，避免错误的轮廓
   匹配。
3. **大幅面外 3D 旋转：** `canonical-hog-v1` 对缩放、平移与颜色/纹理变化
   有韧性；面内旋转最高 ±90° 现已由 `RotationTolerantMatcher`（F115，
   `1.53.0`）在查询时处理，它在已存 sidecar 上扫描多个旋转角度的查询
   描述符，无需重建索引。强烈的 3D 透视变化（如同一副眼镜正面 vs. 60°
   侧面）不是几何旋转，仍主要依赖 CLIP 的语义相似度。
4. **合成基准范围：** `pg-sim-bench-v1` 提供跨 122 张图、1,171 个对的
   确定性、无隐私风险的回归 harness；在真实个人照片库上调阈值时，还应
   针对导出的设备数据库运行 `scripts/calibrate-similar.py --pairs ...`。

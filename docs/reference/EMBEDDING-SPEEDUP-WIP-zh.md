# Embedding 索引提速 — 工作笔记（WIP，1.35.1）

> 本文是 [`EMBEDDING-SPEEDUP-WIP.md`](EMBEDDING-SPEEDUP-WIP.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

**状态：** 10 倍目标已在 1.35.2 达成（B81）：前台 50.9 张/秒（19.6 ms/张），
基线 5.0 张/秒（10.2 倍）。熄屏持续 2 分钟：5626 张 / 120 s = 46.9 张/秒
（21.3 ms/张，是熄屏基线 3.4 张/秒的 13.8 倍），热状态 0，温度 340（0.1 C）。
签名 release v1.35.2 已安装到参考手机。剩余可选项：带标注配对的相似度
校准，以及 10 倍之外的进一步提速。

## 最新测量（1.35.1，136x136 INT8 QDQ，13.68 MB）
- 前台热机 60 s：2785 张 → 46.4 张/秒（21.5 ms/张），热状态 0，单位范数
  向量，无退化行。
- 基线为前台 5.0 张/秒（200 ms/张）、熄屏 3.4 张/秒（289 ms/张），所以
  前台 10 倍 = 50 张/秒（20 ms/张），还需再省约 3.6 ms/张。
- 136 INT8 与 fp32 源模型在 136x136 下的余弦一致性：合成输入上
  0.92–0.97。在真实照片对上重跑 `scripts/calibrate-similar.py`，确认
  `SIMILAR_MIN_SCORE` 0.78 / `SIMILAR_RELATIVE_MIN` 0.88 仍然成立。

## 更早已发布的改动（1.33.10，B77）
- 共享单线程 ONNX session，池大小 = `EmbeddingConcurrency.scanWorkers`
  （核数+1，受 RAM/低内存封顶：7 核 12 GB 测试手机上为 8），`ALL_OPT` 带
  NO_OPT 回退，`embedImage` 跑在 `Dispatchers.IO`（Default 被限制在核数−1）。
- 每张照片一个 Room 事务（`EmbeddingDao.saveEmbedding`），无逐照片日志；
  一次性退化向量清理（`SettingsStore.embeddingPurgeVersionOnce`），keyset
  `pendingPhotoIdsBefore`（setup 1093 ms → 162 ms）。
- `ThermalPolicy.batchBudget` + `ThermalGovernor.awaitTurn` +
  `ParallelBatch(parkSurplus=true)`：LIGHT→池/2，MODERATE→2+250 ms，
  SEVERE→1+1.5 s，CRITICAL→暂停；降温后驻停 worker 恢复。

## 参考手机实测（Android 13，7 核 12 GB），2.8 万张照片
- 基线 1× NO_OPT/2 线程：前台约 200 ms/张（5.0/秒），熄屏约 289 ms
  （3.4/秒）；日志见早期会话。
- 最终构建（release 签名剖析，同一代码）：60 s 增量 796 张 → 13.3/秒
  （75 ms/张），前台热机；更早较凉的运行 14.9/秒（67 ms/张）；熄屏
  12.9/秒（78 ms/张）；3 分钟持续 11.35/秒，热状态 0 仍有余量。
- 纯推理 harness 上限：约 18–20/秒（共享 session，8×1 线程，spin off）。
  Harness：4 线程 63 ms；8×1 共享 50.6 ms/张；batch 4/8 无收益（约
  59–61 ms/张）；双 worker 独立 session 等于 4 线程，4+ 反而更差。
- **为何不是 10 倍：** fp32 MobileCLIP-S0 视觉塔是计算受限的：4 个大核
  100% 占满时纯推理约 50 ms → 上限约 19/秒；10 倍基线（约 50/秒）需要
  每张约 3 倍更少的计算量。
- 试过并否决：ORT QDQ INT8（`quantize_static`，opset 13 per-channel；
  49 ms vs 63 ms，cos 0.92，QLinearConv 存在 —— 收益微小）；动态量化
  （cos 0.01–0.44，有 NaN 史）；FP16（`float16.convert`，22.8 MB，
  49 ms，cos 0.999996；仅 1.2–1.3 倍且会经 fingerprint 使旧行失效）；
  XNNPACK（156 ms）；NNAPI（无加速器，CPU 回退，输出逐位相同）；
  1×1 Conv→MatMul（2.59→2.47 ms 含转置，无收益）。

## 下一步想法（未做）
1. 降低每张照片的 CPU：改用 hardware/MediaStore 缩略图源（会改变
   embedding → 需 bump `MODEL_VERSION` + 重新校验校准），或用
   `ImageDecoder` 目标尺寸（当前 12 MP 解码约 43 ms；应用内未验证）。
2. 专用的解码/IO 阶段喂给推理（可能 +10–20%，逼近约 17/秒的流水线
   上限）。
3. 批量写库（现在每张 1 个事务；小收益）。
4. 若可接受更快的模型：更小/更快的兼容图像塔（需要按
   `SEMANTIC-SEARCH-CALIBRATION.md` 重新校准、fingerprint 失效；S0 的
   int8/fp16 不值得）。
5. 若需要更多基准数据，可让装机手机保留剩余待处理照片（设备可 root；
   基准 harness `/data/local/tmp/bench` 在本会话后已移除）。

## 质量检查（1.35.1 / 1.35.2）
- 136x136 下 INT8 量化几乎无损：最新 3 张真实截图上对 fp32@136x136 的
  余弦 0.979–0.987。
- 256→136 的分辨率下降造成了 embedding 偏移：密集 UI 截图（细文字/细节）
  上旧 256 fp32 与新 136 embedding 间余弦 0.61–0.79；但库内两两 top1/top2
  区分度不变（top1-top2 p50 0.0116 vs 0.0114），top1 >= 0.78 的照片占比
  63.7% vs 基线 64.9%，因此已发布阈值仍然适用。把 0.78 当最终值之前，
  先在带标注正/负样本对上重跑 `scripts/calibrate-similar.py`。

## 下一步想法（10 倍之外）
1. 验证数分钟级熄屏持续运行 + 热行为，确认低内存设备无回归。
2. 可选：让解码专用阶段与推理 worker 重叠，和/或批量写库（目前每张一个
   事务）。
3. 若还需更多余量，裁剪/结构化 INT8 或更小的视觉塔会再次改变 embedding，
   需要重新校准。

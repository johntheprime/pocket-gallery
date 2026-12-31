# 压缩性能（中文版）

> 本文是 [`COMPRESSION-PERFORMANCE.md`](COMPRESSION-PERFORMANCE.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

为什么**压缩**动作远慢于 **OCR**，哪些开销是固有的，以及有哪些可优化点。

状态：编码/降采样阶梯**未变**。该改动增加了分阶段计时插桩以及**无损元数据
交接**（见下文）。用户在安装插桩构建后手动测试反馈该动作明显变快；开发机
上未采集到分阶段 logcat 数字，因此该提升的原因尚未归因。

## 元数据保留

压缩不能让照片丢掉元数据。`MetadataCopier` 把原 JPEG 的 EXIF TIFF 块、XMP
和 ICC profile **逐字节**复制进 WebP 的 `EXIF` / `XMP ` / `ICCP` chunk，这样
机型备注、镜头/曝光数据、GPS 海拔/时间、亚秒与时区偏移日期都能存活。只有
IFD0 的 orientation 标签被补成 NORMAL，因为旋转已烘焙进像素。非 JPEG 原稿
回退到旧的逐标签 `ExifInterface` 复制。

MediaProvider 仍可能在原位覆盖时把 `DATE_TAKEN` 重置为写入时间，因此
`PhotoEntity.originalDateTakenMs`（schema v5）保存真实拍摄日期；
`compressedEntity` 与 `MediaStoreIndexer` 都用它做展示/按月分组。附加元数据
会让文件比裸 WebP 目标略大，这是保留元数据的刻意取舍。

见 `docs/FIXES.md` §B18。

## 诊断

两个动作的工作负载根本不同，所以差距有一部分是固有的。OCR 是只读的；压缩
是一次完整的原位文件重写。

| 阶段 | OCR | 压缩 |
| --- | --- | --- |
| 源读取 | `InputImage.fromFilePath(uri)` —— ML Kit 从 URI 流式读取 | `readBytes(uri)` 把**整个 10–20 MB 原稿载入内存**（`Compressor.kt:78,359`） |
| 解码 | 一次，在 ML Kit 内部 | **每个尺寸档一次**，从头开始（`Compressor.kt:130-134`） |
| 编码 | 无 | **每张约 5 次有损 WebP 编码**：1 次下限 + 约 4 次二分搜索（`Compressor.kt:143,146,233`） |
| 磁盘写入 | 只有小的 Room 文本行 | 备份写入 + 临时文件写入 + 完整 EXIF 重写 + MediaStore 覆盖 + DB 重查（`Compressor.kt:110-115,298-337`） |
| 照片间延时 | 0 ms | **150 ms**（`GalleryViewModel.kt:380`） |
| 线程 | 串行 | `Dispatchers.Default` 上串行 |

WebP 有损编码是主要 CPU 开销，而这段代码在约 2 MP 下每张做约 5 次。100 张
的批次光 150 ms 停顿就多出约 15 s。

### 瓶颈排序

1. **重复的全分辨率编码**（`Compressor.kt:143`、`233-252`）。下限编码加
   约 4 步质量二分，意味着约 5 次全尺寸 WebP 编码。热路径是编码而非 I/O。
2. **`readBytes` 把整个原稿常驻内存**（`Compressor.kt:78,359-360`），贯穿
   整个操作，`backup.writeBytes` 又原样写出。每张约 10–20 MB 分配外加
   GC 压力。
3. **每档重新解码**（`Compressor.kt:130-134`）。如果 `firstDimensionFor`
   的 `0.045 B/px` 估计（`CompressionMath.kt:35,53-61`）偏乐观，就会试多个
   档位，每档重新 `decodeByteArray` + 下限编码。校准失准会级联成多次编码。
4. **字节写了 3 遍**（`Compressor.kt:298-321`）：临时文件 →
   `ExifInterface.saveAttributes()` 重写整个文件 → 复制到 MediaStore。
   `copyExif` 还会把原稿再解析一遍（`323-330`）。
5. **每张 150 ms 停顿**（`GalleryViewModel.kt:380`），OCR 没有。这是与串行
   设计一起加上的 UI 响应性创可贴。
6. **无并行。** 两条路径都串行；只是压缩的单项成本高得多。有限并发的并行
   压缩可约 2 倍吞吐，但与当初引入"串行 + 解码上限 + 停顿"设计的内存安全
   理由相冲突（`docs/FIXES.md` §B6）。

历史背景：当编码从完整 4624 px 原稿开始时，设备实测约 `55 s/张`
（`CompressionMath.kt:49-52`、`docs/TODO.md:91`）。`firstDimensionFor`、
4096 px 解码上限和二分搜索都是早前为约束这一成本所做的尝试。

## 插桩（已实现）

`data/compress/CompressionProfiler.kt` 接入了 `Compressor.compress()` 的每个
阶段：`read`、`bounds`、`exifRead`、`backup`、`decode`、`scale`、
`webpFloor`、`webpSearch`、`writeTemp`、`writeExif`、`writeMediaStore`、
`refresh`。它为每张照片输出**一行 logcat**，tag 为 `CompressPerf`：

```
D/CompressPerf: IMG_1234.jpg total=1187ms | read=210ms | bounds=12ms | exifRead=8ms | backup=95ms | decode=180msx2 | scale=40msx2 | webpFloor=310msx2 | webpSearch=250msx4 | writeTemp=3ms | writeExif=22ms | writeMediaStore=41ms | refresh=30ms
```

`xN` 是该阶段在一张照片内运行的次数（如 `decode=…x2` 表示试了两个尺寸档；
`webpSearch=…x4` 表示四次质量编码）。这能直接区分相互竞争的假设：

- `webpSearch` 高 → 质量二分占主导 → 放粗搜索网格。
- `decode` 高 **且** `webpFloor` 次数 > 1 → 档位校准失准 → 重新校准
  `firstDimensionFor` / 在档位间复用同一解码位图。
- `read` / `backup` 高 → 从 URI 流式读取，替代 `readBytes`。
- `writeExif` 高 → 仅在确有需保留标签时才做 EXIF 全文件重写。

### 构建接线

- `app/build.gradle.kts`：`defaultConfig` 中加
  `buildConfigField("boolean", "ENABLE_COMPRESS_PROFILING", "false")`。
- 一个 **`profiling`** 构建类型：release 签名（与已装 release 同一把钥匙）、
  `isMinifyEnabled = false`、`isShrinkResources = false`、插桩标志为
  `true`。这样可用 `adb install -r` **原位升级**；在 release 之上装 debug
  APK 会碰到签名冲突，需卸载解决（会清空索引/OCR/规则）。
- 门控：`BuildConfig.DEBUG || BuildConfig.ENABLE_COMPRESS_PROFILING`。Release
  构建标志为 false，内联计时 helper 会编译成普通调用。
- 版本 bump **0.9.0 / 32 → 0.9.1 / 33** 以允许原位升级。

在设备上采集计时：

```sh
./gradlew assembleProfiling
adb install -r app/build/outputs/apk/profiling/app-profiling.apk
adb logcat -c
adb logcat -s 'CompressPerf:*'
# 在应用里触发一次压缩批次
```

debug 构建（`./scripts/adb-wireless.sh install-debug`）也经
`BuildConfig.DEBUG` 记日志；已装应用是 release 时用 `profiling` 变体。

**设备注意（MIUI）：** 对无写权限的照片，应用先探测描述符，收到
`RecoverableSecurityException` 后打开 MediaStore 的写入授权界面。授权前
不会调用 `Compressor.compress()`，因此这类尝试不会产生 `CompressPerf` 行。

## 候选优化（未应用）

**低风险**

- 缩短或移除 150 ms 停顿。
- 原稿 URI 流式 → 备份文件，替代 `readBytes` + `writeBytes`。
- 档位间复用同一解码位图，而不是按字节重新解码。
- 无需保留的标签时跳过 `ExifInterface.saveAttributes()`。
- 放粗质量网格（减少二分编码次数）。

**更高风险 / 更大收益**

- 在 `Dispatchers.Default` 上以小并发上限（如 2）跨照片并行，接受额外的
  OOM 与 MediaStore 争用风险。
- 用 `ImageDecoder` / 描述符采样解码，避免在 4096–8192 px 区间做全分辨率
  解码。

## 备注

- 此前没有任何基准 harness 或耗时插桩；此前的性能数据都是内联注释里的
  设备实测。
- 已用 `./gradlew testDebugUnitTest assembleDebug` 与
  `./gradlew assembleProfiling` 验证；均成功。
- 仅压缩计时被插桩；未增加 OCR 测量。

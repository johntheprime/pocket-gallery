# 离线相似照片搜索 --- 实现护栏与生产验证（中文版）

> 本文是 [`OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE.md`](OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

**所属：** 离线图像搜索文档族。设计记录是
[OFFLINE-IMAGE-SEARCH.md](OFFLINE-IMAGE-SEARCH-zh.md)；本文件是发布 P0–P2
时使用的实现清单，前瞻路线图在
[OFFLINE_VISUAL_SEARCH_EXPANSION.md](OFFLINE_VISUAL_SEARCH_EXPANSION-zh.md)。

**目的：** 补充并收紧现有《离线图像搜索 --- 实现设计》。本文是实现清单与
验证指南，不取代原架构。

**范围：** 使用内置 ONNX 视觉编码器的离线图生图相似度。自然语言搜索现在
共享同一图像索引，但其查询侧的门在设计记录中；以下检查适用于图像塔与
存储向量。

**状态：** 工程附录，已对照发布产物（`mobileclip-s0-256-v6`）验证。模型
文件、预处理、存储编码或校验守卫任何一处变更时，重复执行这些门。

------------------------------------------------------------------------

## 1. 不可妥协的规则：先证明模型，再索引照片库

模型文件出现在 APK 里、ONNX session 创建成功、推理返回一个数组，都**不能**
证明功能可用。

实现必须独立证明：

1.  ONNX 产物是预期的模型且图契约符合预期。
2.  Android 预处理与模型的参考预处理一致。
3.  ONNX 推理返回预期的投影图像 embedding。
4.  Android embedding 与参考实现在实测容差内一致。
5.  embedding 能在序列化与 Room 往返后存活。
6.  相似度排序在小规模带标注测试集上返回合理结果。
7.  同样的行为在目标设备的真实 release APK 上成立。

这些检查全部通过之前，不要开始全库索引。

## 2. 先解决模型产物与契约

原设计命名了两个文件：

``` text
mobileclip_s0_image.onnx
mobileclip_s0_text.onnx
```

应用当前引用 `vision_model.onnx`。仅凭这些名字无法证明文件等价。

在写或改 Kotlin 封装之前，记录精确的产物身份：

-   文件名、字节大小与 SHA-256。
-   模型家族、变体与来源 checkpoint。
-   导出工具及版本。
-   图是 FP32、FP16、动态 INT8 还是其他量化。
-   图是否内嵌预处理，还是期望已预处理的张量。
-   图是否包含最终投影层。
-   输入/输出名称、类型、秩与维度。
-   所需 opset 与 ONNX Runtime 兼容性。
-   模型是仅图像，还是包含文本塔。

### 2.1 检查 ONNX 图

在开发机上对将要进 APK 的精确文件运行：

``` python
import hashlib
from pathlib import Path
import onnx

path = Path("vision_model.onnx")
blob = path.read_bytes()

print("file:", path)
print("bytes:", len(blob))
print("sha256:", hashlib.sha256(blob).hexdigest())

model = onnx.load(str(path))
onnx.checker.check_model(model)

def describe(value_info):
    tensor = value_info.type.tensor_type
    dims = []
    for dim in tensor.shape.dim:
        dims.append(dim.dim_value if dim.dim_value > 0 else dim.dim_param or "?")
    return {
        "name": value_info.name,
        "elem_type": tensor.elem_type,
        "shape": dims,
    }

print("inputs:", [describe(x) for x in model.graph.input])
print("outputs:", [describe(x) for x in model.graph.output])
print("opsets:", [(x.domain, x.version) for x in model.opset_import])
print("nodes:", len(model.graph.node))
```

也用 ONNX Runtime 本身检查模型。ONNX 图元数据与运行时 session 元数据应
一致。

### 2.2 定义真实的模型契约

不要把本文档的示意性维度抄进代码。根据检查到的产物与原模型实现填写这份
契约：

``` text
产物 SHA-256：
模型/checkpoint：
量化：
输入名：
输入类型：
输入形状：
输入布局：
输入值范围：
图内是否已做预处理？：
输出名：
输出类型：
输出形状：
输出含义：
是否含投影头？：
预期 embedding 维度：
图内归一化还是应用内归一化？：
```

对 MobileCLIP/CLIP 检索，图像表示必须是对比模型所用的预期投影图像
embedding —— 而非任意的视觉骨干中间特征。从导出实现与参考模型 API 确认
这一点。

仅图像编码器足以支撑图生图相似度。首个里程碑不需要文本编码器与
tokenizer。在文本编码器被证明共享同一 embedding 空间之前，不得启用
自然语言搜索。

## 3. 预处理必须精确定义

原设计写道：

> 解码 → 缩放（短边 → 256）→ 中心裁剪 256×256 → 用模型 mean/std 归一化。

把它当作临时大纲，不是完整规格。不要假设 256×256、某个特定 mean/std 或
某种特定缩放方法适用于实际产物。

记录并实现精确的参考流水线：

-   EXIF 方向处理。
-   颜色转换与通道顺序（RGB/BGR）。
-   Alpha/透明处理与背景色。
-   解码行为与源色彩空间。
-   缩放算法与插值。
-   缩放几何：短边缩放、直接缩放或其他规则。
-   裁剪尺寸与裁剪位置。
-   像素缩放（例如 0–1 还是 0–255）。
-   逐通道均值与标准差。
-   张量布局（NCHW 还是 NHWC）。
-   张量数据类型。
-   batch 维度与任何 padding 行为。

### 3.1 避免双重预处理

查明归一化、缩放或通道转换是否已嵌入 ONNX 图。每个操作只施加一次。

常见失败是把原始 0–255 像素喂给期望归一化 0–1 输入的图，或在图已内部
归一化时又在 Kotlin 里归一化。

### 3.2 构建预处理一致性测试

用一组固定的源图像，包括：

-   横图、竖图与方图。
-   EXIF 旋转的 JPEG。
-   带透明的 PNG。
-   小图与超大图。
-   不同颜色内容。

对每张图，从 Python 与 Android 各自保存/导出最终张量。比较：

-   张量形状与数据类型。
-   最小值与最大值。
-   均值与标准差。
-   逐元素绝对差。
-   最大绝对差与平均绝对差。

张量对比比只比较最终 embedding 更有诊断价值。张量不一致时先修预处理，
再排查 ONNX Runtime。

## 4. 脱离应用流水线独立验证推理

建一个小型内部诊断路径：接收一张图像，返回结构化结果。它不得依赖 Room、
WorkManager、搜索 UI 或完整索引流水线。

每次推理捕获：

``` text
artifact_sha256
runtime_version
execution_provider
input_name
input_shape
input_type
output_name
output_shape
output_type
embedding_dimension
embedding_min
embedding_max
embedding_norm_before_normalization
embedding_norm_after_normalization
nan_count
infinity_count
inference_duration_ms
```

### 4.1 校验每个 embedding

以下是"已验证契约说明输出为 `expectedDim` 维一维 embedding"模型的示例。
只有在检查实际模型后才更改维度。

``` kotlin
fun validateEmbedding(
    vector: FloatArray,
    expectedDim: Int
) {
    require(vector.size == expectedDim) {
        "Expected $expectedDim values, got ${vector.size}"
    }

    require(vector.all { it.isFinite() }) {
        "Embedding contains NaN or Infinity"
    }

    val norm = kotlin.math.sqrt(
        vector.sumOf { it.toDouble() * it.toDouble() }
    )

    require(norm.isFinite() && norm > 1e-8) {
        "Embedding has zero or invalid norm: $norm"
    }
}

fun l2Normalize(vector: FloatArray): FloatArray {
    val norm = kotlin.math.sqrt(
        vector.sumOf { it.toDouble() * it.toDouble() }
    ).toFloat()

    require(norm.isFinite() && norm > 1e-8f)

    return FloatArray(vector.size) { index ->
        vector[index] / norm
    }
}
```

不要把非法向量静默替换为零向量，也不要静默吞掉推理错误。带照片 ID 与
诊断上下文抛出类型化错误。

### 4.2 对比参考与 Android 输出

对同一张原图：

1.  以评估/推理模式运行原参考模型。
2.  在开发机上运行导出的 ONNX 模型。
3.  经 Android ONNX Runtime 运行同一 ONNX 产物。
4.  比较三路输出。

记录：

-   embedding 维度。
-   L2 范数。
-   输出间的余弦相似度。
-   逐元素最大与平均绝对误差。
-   固定图像语料上的 top-K 排名一致性。

根据实测的 FP32/量化行为与模型的数值特性设置容差。不要发明通用容差，
也不要要求不同执行 provider 之间逐位相等。

解读：

  -----------------------------------------------------------------------
  对比                                  可能的排查方向
  ----------------------------------- -----------------------------------
  参考框架 vs 桌面 ONNX 不一致          导出、模型图、预处理、输出选择

  桌面 ONNX vs Android 不一致           Android 张量构建、运行时版本、
                                        provider、输出提取

  FP32 一致但 INT8 显著不同              量化配置或未支持/被改动的算子

  所有实现一致但结果差                  模型检索适配性、数据集、排序、
                                        阈值或产品预期
  -----------------------------------------------------------------------

## 5. ONNX Runtime 与 Android 打包

### 5.1 从 CPU 开始

用默认 CPU 执行 provider 作为正确性基线。CPU 结果通过一致性测试之前，
不引入 NNAPI 或其他加速器。

然后分别对可选执行 provider 做基准：

1.  CPU 基线。
2.  XNNPACK，若显式配置且所选运行时支持。
3.  目标设备上的 NNAPI。

对每个 provider，把输出向量与 top-K 排名和 CPU 比较。记录 provider 配置
与实际运行时行为。除非代码显式实现并测试了回退，不要把 provider 选择
描述为"自动回退"。

### 5.2 Asset 加载

Android assets 不是普通文件系统路径。验证模型是从打包的 APK 用受支持的
ONNX Runtime API 读取的，例如字节数组或所选运行时支持的文件描述符/路径
策略。

测试真实的 release APK，而不只是 Android Studio 的 debug 部署。

检查：

-   Asset 路径与精确大小写。
-   运行时 asset 字节数与 SHA-256（或等效完整性检查）。
-   ABI filters/splits 与原生库打包。
-   ONNX Runtime 版本。
-   R8/ProGuard 规则。
-   Session 选项与线程数。
-   Session 关闭/释放生命周期。
-   反复推理下的内存占用。

不要假设 ONNX 文件在 APK 里就证明原生 ONNX Runtime 库打包正确。

### 5.3 Session 生命周期与并发

原设计提出每个 batch worker 一个独立 session，但包含：

``` kotlin
fun newSession(): EmbeddingEngine = this
```

该默认返回同一对象；它不创建独立 session。

把 session 所有权写明确。二者选一：

-   使用一个刻意共享的 session 加串行化访问（前提是所选运行时/模型支持
    且经验证）；或
-   每 worker 创建真正独立的 session 并确定性关闭。

不要无限制地创建原生 session。在目标手机上对内存与吞吐做基准。worker
结束或取消时确保 session 与结果被释放。

## 6. 向量存储、解码与排序

### 6.1 存储体积修正

512 维：

  表示     每张字节数    10,000 张
  ----------------- ---------------
  FP16                   1,024 字节      约 10.24 MB
  FP32                   2,048 字节      约 20.48 MB
  INT8                     512 字节       约 5.12 MB

这些是裸向量载荷估计，不含 SQLite 行、索引与数据库开销。

若向量以 FP16 `ByteArray` 存储但加载为 Kotlin `FloatArray`，内存矩阵是
FP32：10,000 个 512 维向量约 20.48 MB，不是 10.24 MB。

实现并测试显式的序列化/反序列化。明确字节序、维度、表示、量化
scale/zero point（如相关）与模型版本。不要把任意字节重解释为浮点数。

### 6.2 验证 Room 往返

对一个已知向量：

1.  归一化它。
2.  序列化为所选存储格式。
3.  插入 Room。
4.  读回。
5.  解码。
6.  与原归一化向量比较。
7.  重算余弦相似度并比较结果。

独立测试 FP16 转换误差与 INT8 反量化。存储足够的元数据以正确解码表示。

### 6.3 相似度计算

对单位归一化向量，余弦相似度就是点积：

``` kotlin
fun cosineOfNormalized(a: FloatArray, b: FloatArray): Float {
    require(a.size == b.size)
    return a.indices.sumOf { (a[it] * b[it]).toDouble() }.toFloat()
}
```

向量未归一化时，计算完整余弦公式或先归一化。比较前检查维度与有限值。

单元测试：

-   相同向量 → 余弦接近 1。
-   正交向量 → 余弦接近 0。
-   相反向量 → 余弦接近 -1。
-   维度不等 → 显式失败。
-   零向量 → 显式失败。
-   NaN/Infinity → 显式失败。

### 6.4 不要带着未校准的 0.8 阈值发布

原设计提出 `cosine >= 0.8`。这是假设，不是通用 CLIP 阈值。

初期返回不带硬相似度截断的 top-K。记录原始分数并检查带标注样本。针对
目标任务与数据集分别校准阈值。

CLIP 语义相似度不等于精确重复检测或同实例识别。若精确/近重复发现成为
需求，把感知哈希或专用检索方案作为独立功能评估。

## 7. 索引与数据库正确性

保留原设计的增量、可续跑索引方式，但把状态与失败处理写明确。

对每张照片，至少区分：

-   未索引。
-   待处理。
-   运行中。
-   索引成功。
-   失败（含原因）。
-   因模型/版本或预处理变更而过期。
-   已不存在/已删除。

仅凭缺失的 embedding 行无法区分"从未处理"与"反复失败"。持久化失败信息
或显式状态，重试才不会在暗中死循环。

验证：

-   只有合格的图像媒体被索引。
-   视频按预期被排除。
-   MediaStore ID 在解码前后仍有效。
-   解码失败被记录。
-   照片之间检查取消。
-   进程死亡不会把未完成照片标记为成功。
-   模型/预处理版本变更使旧 embedding 失效。
-   删除级联或清理移除孤儿向量。
-   首次扫描后新照片能被发现。
-   插入、更新、删除与重建索引后缓存失效。
-   分页不跳过、不重复 ID。
-   Room 迁移在已有版本 7 数据库上工作。

### 7.1 版本化的不只是模型文件名

向量只对创建它的完整 embedding 流水线有效。使用一个在以下任一变更时
改变的版本/fingerprint：

-   模型产物/checkpoint。
-   模型导出或量化。
-   预处理实现/配置。
-   输出选择/投影行为。
-   embedding 归一化或存储编码（当影响解读时）。

例如：

``` text
embeddingPipelineVersion =
    modelSha256 + preprocessingVersion + outputContractVersion
```

`vision_model.onnx` 这样的文件名不是充分的版本标识。

## 8. 构建受控的检索测试集

在索引数千张个人照片之前，建立约 20–50 张图像的小型带标注测试语料。

包含几组：

-   同一张图的再编码或缩放版本。
-   同一场景、略有不同的裁剪。
-   不同场景中的同一物体/人物（只使用恰当授权的测试图像）。
-   同一宽泛类别的不同例子。
-   视觉上无关的照片。
-   截图与文档（若对产品重要）。

对每个查询，在运行搜索之前先写下预期相关结果。评估：

-   预期匹配是否出现在 top 5 与 top 10。
-   同场景与仅同类别图像的排名。
-   误报。
-   分数分布。
-   跨应用启动的可重复性。
-   Python 与 Android 的排名一致性。

不要在单个漂亮的例子上调阈值。

## 9. 诊断状态：绝不把模型失败藏在 FTS 回退后面

原设计说索引或模型不可用时语义搜索回退到 FTS。为用户保留优雅回退，但在
诊断中暴露原因。

推荐的内部状态/错误类别：

``` text
MODEL_ASSET_MISSING
MODEL_HASH_MISMATCH
MODEL_SESSION_CREATE_FAILED
MODEL_INPUT_CONTRACT_MISMATCH
MODEL_OUTPUT_CONTRACT_MISMATCH
PREPROCESS_FAILED
INFERENCE_FAILED
INVALID_EMBEDDING
EMBEDDING_SERIALIZATION_FAILED
EMBEDDING_INDEX_NOT_READY
EMBEDDING_INDEX_STALE
NO_SIMILAR_RESULTS
```

面向用户的应用仍可显示 FTS 结果，但调试日志与内部诊断屏必须说明语义
搜索不可用及其原因。

不要把推理异常变成空结果列表。若照片在失败且无可见失败计数的情况下
结束，不要报告索引已完成。

## 10. 必需的验收门

前一门通过之前不要进入下一门。

  -----------------------------------------------------------------------
  门                                   验收条件
  ----------------------------------- -----------------------------------
  G0 --- 产物                          精确识别 ONNX 文件、记录哈希、
                                        检查图、文档化输入/输出契约

  G1 --- 参考推理                      原框架对固定测试图像产生有限、
                                        非零 embedding

  G2 --- ONNX 一致性                   桌面 ONNX 在实测容差内与参考一致
                                        并保持排名

  G3 --- Android 一致性                对同一输入张量，Android CPU ONNX
                                        与桌面 ONNX 一致

  G4 --- 预处理                        Python 与 Android 输入张量在实测
                                        容差内一致

  G5 --- 持久化                        Room 往返在存储格式容差内保留向量

  G6 --- 检索                          受控测试集产生有用的 top-K，且不
                                        依赖任意截断

  G7 --- 索引                          增量扫描、取消、重启、删除与模型
                                        版本失效都工作

  G8 --- 发布                          真实 release APK 在目标设备上工作，
                                        原生库正确、内存/性能可接受

  G9 --- 可选加速                      NNAPI/其他 provider 在可接受的数值
                                        与排名容差内匹配 CPU
  -----------------------------------------------------------------------

G3 与 G4 的顺序可按测试 harness 调整，但在把 embedding 差异归因于模型
之前，必须先确立张量一致性。

## 11. 修订后的分阶段实现计划

保留原 P0–P4 产品计划，但把有风险的模型集成阶段拆成可验证的里程碑。

  -----------------------------------------------------------------------
  阶段                    工作                    交付物
  ----------------------- ----------------------- -----------------------
  P0                      向量数学与预处理         单元测试 + 固定张量
                                                  固件

  P1.0                    检查精确模型产物与契约   模型清单与 SHA-256

  P1.1                    参考框架与桌面 ONNX      可复现的 embedding
                          推理                     对比

  P1.2                    Android 单张 CPU 推理    内部诊断动作/屏幕

  P1.3                    Python/Android 预处理    一致性报告
                          与 embedding 对齐

  P1.4                    FP32 vs INT8 评估        量化报告与选定产物

  P1.5                    Room 存储与往返          持久化测试

  P1.6                    小语料检索               top-K 评估报告

  P1.7                    WorkManager 索引         可续跑、可观测的索引

  P2                      相似照片 UI 与           图生图搜索
                          repository 集成

  P3                      文本编码器、tokenizer    自然语言搜索
                          与混合搜索

  P4                      provider 与性能优化      实测的生产配置
  -----------------------------------------------------------------------

不要让 P2/P3 的 UI 工作掩盖 P1 模型流水线的失败。

## 12. 发布清单

### 产物与模型

-   [ ] 记录精确的生产 ONNX 产物与 SHA-256。
-   [ ] 文档化模型来源/checkpoint 与导出流程。
-   [ ] 检查图输入/输出契约。
-   [ ] 验证投影输出。
-   [ ] 量化前评估 FP32 基线。
-   [ ] 若使用 INT8，与 FP32 对比。

### 预处理与推理

-   [ ] 精确文档化参考预处理。
-   [ ] 比较 Python 与 Android 张量固件。
-   [ ] 测试 EXIF、透明与图像方向。
-   [ ] CPU 推理在目标设备上工作。
-   [ ] 启用输出维度与有限值校验。
-   [ ] 保存 embedding 一致性报告。
-   [ ] 测试 session 生命周期与取消。

### 存储与检索

-   [ ] 文档化序列化格式与字节序。
-   [ ] 测试 Room 往返。
-   [ ] 测试模型/预处理版本失效。
-   [ ] 在带标注语料上测试 top-K 排名。
-   [ ] 校准阈值或不设阈值。
-   [ ] 测试缓存失效。

### Android 生产

-   [ ] Release APK 包含预期模型 asset。
-   [ ] 运行时模型哈希与预期哈希一致。
-   [ ] ONNX Runtime 原生库在目标 ABI 上加载。
-   [ ] 测试 R8/压缩的 release 构建。
-   [ ] 测量内存、电量与索引时长。
-   [ ] 失败在诊断中可见。
-   [ ] 在禁用网络的情况下验证离线运行。

------------------------------------------------------------------------

## 13. 首次调试会话：必须收集的最小证据

如果功能当前不工作，在改动架构之前先收集以下条目：

1.  精确的 `vision_model.onnx` 文件大小与 SHA-256。
2.  ONNX 输入/输出名称、类型与形状。
3.  ONNX Runtime 版本与配置的执行 provider。
4.  session 创建的 logcat。
5.  对一张固定照片推理的 logcat。
6.  输入张量形状、min/max、mean/std 与数据类型。
7.  输出向量维度、min/max、范数、NaN 计数与 Infinity 计数。
8.  同一张图的 Python 参考 embedding（若有）。
9.  Room 存储前后的 embedding。
10. 一张查询图像的 top 10 原始余弦分数。

session 创建成功只是开始。第一个决定性里程碑是：对同一张照片，Android
产生与参考实现一致的有效 embedding。

## 14. 与原设计的关系

本附录不改变原产品决策：

-   离线运行；无 `INTERNET` 权限或云端推理。
-   内置模型产物。
-   一份共享图像 embedding 索引，服务图像相似度与日后的文字搜索。
-   自动、可取消、可续跑的索引。
-   Room 持久化。
-   日后自然语言搜索的混合 OCR/FTS + 语义排序。
-   无自动删除。
-   dHash 继续暂缓，除非单独批准。

它增加验证要求并修正实现歧义。本附录使用示例维度、文件名或代码之处，以
实际 ONNX 产物及其参考实现为准。

**实现原则：** 不要因为应用能构建、asset 存在、session 加载或推理返回
向量就推断模型可用。一門一門地证明完整路径 --- 从源像素到与参考一致的
embedding 再到正确的检索。

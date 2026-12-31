# Phase 4 评审 — 压缩 + 规则（中文版）

> 本文是 [`PHASE4-REVIEW.md`](PHASE4-REVIEW.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

评审 commit：`39cc78a`（"compress+rules: WebP ladder, original backups,
rule engine + builder (phase 4)"）。
评审日期：2026-11-15
设备：已 root 的 Android 手机（Android 13 / 国产 ROM），无线 ADB。

**结论：phase 4 纸面上功能完整，但按现状不可发布。**
压缩器有一个 P0 质量缺陷（总是落在降采样阶梯最小一档），原位写入需要应用
从未申请的 `MANAGE_MEDIA` 授权，且 release 构建会因 R8 重写 Gson 序列化
模型而破坏规则持久化。Phase 2 承诺的多选动作（OCR / 压缩 / 应用规则）仍
不在图库栏里，所以今天唯一能压缩的方式就是创建规则。

release 构建与 Wi-Fi 安装脚本当时也是坏的；两者都在添加本文档的提交中
修复（见 §7）。

---

## 1. 验证了什么

```bash
./gradlew test assembleDebug          # 绿
./scripts/build-release.sh            # 应用下方 manifest 修复后绿
./scripts/adb-wireless.sh install-debug    # debug 0.4.0 安装 + 启动
./scripts/adb-wireless.sh install-release  # 签名 release 0.4.0 安装 + 启动
adb logcat -d 'AndroidRuntime:E' '*:S'      # 启动后无崩溃
```

安装后设备上确认：`versionName=0.4.0`、`versionCode=4`，启动后应用进程
存活。

以下未在设备端端到端演练（这部分评审是静态的）：实际压缩一张照片、应用
一条规则、升级后重载规则。这些正是下面发现最多问题的区域。

---

## 2. P0 — 发布阻塞 / 数据丢失级

### P0-1 压缩阶梯最小优先，每张照片都变成 ≤384 px

`CompressionMath.dimensionsFor()` 把阶梯**升序**构建：

```kotlin
DIMENSION_LADDER = intArrayOf(4000, 3000, 2048, 1600, 1200, 960, 768, 640, 512, 384)
fun dimensionsFor(maxDim: Int) = DIMENSION_LADDER.filter { it < maxDim } + listOf(maxDim)
```

对 4000 px 照片返回 `[384, 512, …, 3000, 4000]`。`Compressor.compress()`
遍历该列表并在**第一个满足目标的编码处返回**（`Compressor.kt:58–90`）。
384 px 下几乎任何质量都能满足 100 KB，于是第一档总是赢，应用给几乎每张
照片写出约 0.1 MP 的 WebP。这违背了文档注释（"original → progressively
smaller"）和"可读性优先于体积目标"的锁定决策。

单元测试只断言原图出现在最后（`CompressionMathTest.kt:38–42`），等于把
错误顺序固化了。

修复：降序构建阶梯（`listOf(maxDim) + DIMENSION_LADDER.filter { it < maxDim }`），
或迭代 `reversed()`，并加测试断言第一档是原图。

### P0-2 无目标回退忽略最佳候选

`Compressor.kt:92–115`：循环结束后 `best` 被要求存在但随后被丢弃；代码
无条件重新编码 **384 px @ quality 40**。上报的
`newBytes/quality/width/height` 因此可能既不是最小也不是阶梯实际找到的
最佳结果，输出可能比阶梯的真实最佳更差。应选定具体的 `best` 配置，重编码
*那一个*并返回其值。

### P0-3 原位覆盖需要 MANAGE_MEDIA，但应用从不申请

`AndroidManifest.xml:19` 声明了 `MANAGE_MEDIA`，注释说"经 Settings >
Special app access 授予"。应用中没有任何 UI 或 intent 把用户送去那里
（`grep MANAGE_MEDIA` 只找到注释）。`Compressor.writeThrough()` 用
`openOutputStream(uri, "wt")` 打开原 MediaStore URI；除非应用拥有该文件或
持有 app-op，MediaProvider 会抛 `RecoverableSecurityException` /
`SecurityException`。

`RuleRunner.execute()` 把压缩包进 `runCatching` 且只递增 `failed`
（`RuleRunner.kt:89–93`），用户只看到"失败 N"，没有原因也无法修复。
锁定决策明确允许经 `MANAGE_MEDIA` + SAF 的功能完整无 root 路径 —— 该路径
未实现。

修复：从设置请求 `MANAGE_MEDIA`（或用逐项 `IntentSender` 处理
`RecoverableSecurityException`），在规则运行结果中展示异常文本，并在其他
应用创建的文件上测试压缩（如 MIUI 相机）。

### P0-4 Release APK 无法持久化规则：R8 重写 Gson 模型

`proguard-rules.pro` 只保留了 ML Kit。规则载荷是 Gson 序列化的数据类，
以不透明字符串存进 `rules.conditions_json` / `actions_json`。本次评审
构建的 release `mapping.txt`：

```
com.pocketgallery.data.rules.RuleCondition -> h3.f:
    ...$Type type -> a
    java.lang.Long minKb -> b
    ...
com.pocketgallery.data.rules.RuleCondition$Type -> h3.e:
    ...$Type SIZE -> m        # DATE_MONTH / DATE_YEAR / … 被移除
com.pocketgallery.data.rules.RuleAction$Type -> h3.c:
    ...$Type COMPRESS -> m
    ...$Type ADD_TO_ALBUM -> n  # OCR / ARCHIVE / DELETE 被移除
```

在 release 构建（或 debug 创建的规则存活到 release 安装）中的后果：

- 字段名改变（`type` → `a`，`minKb` → `b`…），一个构建写的 JSON 另一个
  构建解不出来；
- 枚举常量被去箱/移除，`DATE_MONTH` 等反序列化为 `null`，
  `RuleCondition.matches()` 可能 NPE 或静默地什么都不匹配。

由于 `decodeConditions()` 失败时回退 `emptyList()`，而空条件列表匹配所有
照片（`RuleEngine.kt:22–28, 50`），解码失败会把定向规则变成**全匹配规则**
—— 当动作列表含 DELETE 时非常危险。

修复：保留规则模型与枚举（`-keep class com.pocketgallery.data.rules.** { *; }`、
`-keep enum com.pocketgallery.data.model.** { *; }`，加 Gson 自身规则），
更好的做法：给每个持久化字段加显式 `@SerializedName`，配稳定的枚举
adapter。加一个 instrumented/release 冒烟测试：保存规则、杀进程、重载。

### P0-5 Release 构建本身失败（本提交已修）

`./scripts/build-release.sh` 在 `lintVitalRelease` 失败：

```
OcrScanWorker.kt:63: Error: Missing dataSync foregroundServiceType in the
AndroidManifest.xml [SpecifyForegroundServiceType from androidx.work]
```

targetSdk 34 要求合并后的 WorkManager 服务声明前台类型。已加入
`AndroidManifest.xml`：

```xml
<service
    android:name="androidx.work.impl.foreground.SystemForegroundService"
    android:foregroundServiceType="dataSync"
    tools:node="merge" />
```

---

## 3. P1 — 缺失的承诺行为

### P1-1 多选 OCR / 压缩 / 应用规则从未落地

PLAN.md phase 2 说多选覆盖 "delete / archive / album / OCR / compress /
apply-rules"；`GalleryScreen.kt:85` 仍写着这些"在 phases 3–4 加入栏位"。
选择栏（`GalleryScreen.kt:248–288`）只有相册、归档、删除和清除。详情视图
也没有单张压缩入口。净效果：压缩的唯一入口是创建/运行规则。

修复：把三个动作加入选择栏；压缩应使用全局目标并走同一备份路径。

### P1-2 规则运行不是 WorkManager 任务

CONTEXT.md §5 / PLAN.md 说扫描与压缩批次是可续跑的 WorkManager 任务并带
前台进度。`RulesViewModel.confirmRun()` 在 `viewModelScope` 里跑完整个
批次（`RulesViewModel.kt:138–149`）；OCR 扫描用 WorkManager 而规则运行
不用。杀掉/切后台应用会杀死批次；没有续跑标记、没有进度通知、没有取消。

修复：把 `RuleRunner.execute()` 移进 `CoroutineWorker` 并带持久化计划
（或至少逐照片进度行）与前台通知。同时在 Android 13+ 上运行时请求
POST_NOTIFICATIONS（目前从未请求）。

### P1-3 备份清理只在规则运行后发生

`RuleRunner.purgeOldBackups()` 仅由 `RulesViewModel.confirmRun()` 调用
（`RulesViewModel.kt:146`）。若用户不再用规则，`filesDir/originals/` 会
无限增长，没有启动/定期清理。备份也没有恢复/列表 UI（非必需，但坏压缩的
影响面很大）。

修复：应用启动时清理和/或调度定期 worker；可选在详情 info tab 加
"恢复原图"动作。

### P1-4 `CompressionSettings.qualityFloor` 是死字段

`SettingsStore` 暴露 `qualityFloor = 40`（`SettingsStore.kt:29`），但
`Compressor` 用的是常量 `CompressionMath.QUALITY_FLOOR`，设置 UI 只在
字符串里提到 40。要么接线（与设置模型一致），要么删字段、别暗示可配置。

### P1-5 没有"已足够小"短路；输出可能变大

`Compressor.compress()` 总是重新编码，即使 `photo.sizeBytes <= target`。
40 KB 截图可能被更大的 WebP 替换，已优化的 WebP/JPEG 会被代际损失的再
压缩。原稿已在/低于目标（或新编码不更小）时跳过，并上报为"跳过"。

### P1-6 WebP 字节写进 `.jpg`/`.png` 文件

`writeThrough()` 截断原 MediaStore 流并写入 WebP 字节，但从不改
`DISPLAY_NAME` 或 `MIME_TYPE`。DB 刷新随后读到陈旧 MIME/扩展名。有些
图库/解码器信任扩展名；未来 MediaStore 重扫可能重分类文件，`.jpg` 名字
成了谎言。倾向对 `.jpg` 源写真正的 JPEG，或重命名为 `.webp` 并经
MediaStore 与 DB 更新 `DISPLAY_NAME`/`MIME_TYPE`。

### P1-7 EXIF 处理不完整

- `scaleAndRotate()` 只处理 rotate 90/180/270；镜像方向
  （`ORIENTATION_FLIP_HORIZONTAL`、`FLIP_VERTICAL`、transpose/transverse）
  被忽略，某些自拍/扫描方向会变。
- `copyExif()` 是 `runCatching { … }`，无回退无日志。目标 WebP 上
  ExifInterface 失败时，拍摄日期/GPS 静默消失，违背"EXIF 日期保留"决策。
- 压缩结果不暴露保留了哪些 EXIF 标签，备份是唯一兜底。

### P1-8 大图内存 / OOM 风险

原文件被完整读进 `ByteArray`，且阶梯可能先解码全分辨率位图（第一档
`maxDim == original`）再缩放。本机上一张 108 MP 全景可能分配数百 MB 并在
运行中崩溃进程。即使第一档也要用 `inSampleSize` 限定最大解码尺寸，和/或
用带目标尺寸的 `ImageDecoder`。

### P1-9 畸形/空条件的规则 fail-open

`RuleCondition.matches()` 在规则层用合取，但：

- 零条件的规则匹配**每张**照片（空列表上 `conditions.all { … }`）；
- 畸形 JSON 解码为 `emptyList()`，同样匹配所有照片；
- 两个字段都空的 SIZE 条件匹配所有尺寸。

DELETE + 空条件列表的规则等于一键"清空一切"（强制试运行是唯一防线）。
拒绝保存无条件的规则（或明确声明它意味着"所有照片"），并让解码失败
fail-closed（禁用规则 + 报告）。

### P1-10 试运行预览只列动作，不是变更估算

需求是"会改什么，然后确认"。`DryRunDialog` 列出照片名 + 动作摘要，但没有
当前尺寸 → 预期尺寸、节省空间、跳过/无操作原因或逐照片失败。对一个以省
磁盘为目标的压缩功能，预览至少应显示压缩前后的总 MB。它也无法展示压缩
会因权限失败（P0-3）。

---

## 4. P2 — 正确性/UX 细节

- `RuleEngine.evaluate()` 对每张照片重新解析每条规则的 JSON
  （O(photos × rules) 次 Gson 解析）。几百条规则/照片没问题；全库则可以
  避免。每次运行缓存已解码规则。
- `DATE_MONTH` 按设计忽略年份；UI 接受任意整数
  （`RuleEditDialogs.kt:100–109`），月份 0/13 永不匹配。年/区间同理
  （区间日期有校验，整数没有）。
- `ALBUM` 条件同时匹配自定义成员关系与隐式 bucket 相册；构建器没有解释
  系统相册来自 bucket 推导。
- `FOLDER` 匹配是路径段/前缀规则，不是 glob；提示未说明（用户可能输入
  `DCIM/Camera` 并期望递归）。
- 重排交换 `sortOrder` 值没问题，但新规则总取 `state.rules.size`；删除后
  可能出现间隙/并列，直到下次重排。`ORDER BY sortOrder, id` 保持确定性。
- `deleteRule` 无确认；规则多的相册一次点按就没了。
- 规则编辑器没有"放弃未保存修改？"守卫，且它和列表共用同一个
  activity 级 `RulesViewModel`；导航离开即丢编辑。
- `RuleRunner.execute()` 只报计数（`processed/ocrDone/compressed/…`）并
  吞掉逐动作异常。结果中加逐照片错误列表，运行后展示。
- 规则运行的模态进度对话框不可取消。
- `notifyTrashDone()` 从 launcher 回调调用而不检查 `resultCode`，失败/
  取消的回收站请求也报告"已移入回收站"。
- `Compressor` 每次运行都写备份；同一张照片压两次留下两个备份且 DB 无
  关联。考虑每张照片一个备份。

## 5. 文档 / 计划漂移

- `README.md:27` 仍写着 "Phase 0 (repo scaffold)"；phases 1–4 已建成。
- PLAN.md 只勾了 phase 0 的框；phases 1–4 清单虽已提交却未勾选。
- README "What it does" §5 描述 root 开关与 Paddle 引擎，好像已可用；
  它们是 phase 5 且未实现（代码中根本没有 `su` 路径，尽管 manifest/注释
  有暗示）。
- CONTEXT.md §7 的安装命令经下述脚本修复后已准确。

## 6. 测试覆盖缺口

- `CompressionMathTest` 断言阶梯成员但不断言顺序（本来能抓住 P0-1）。
- 压缩回退（P0-2）、skip-if-small（P1-5）、备份保留边界均无测试。
- `RuleEngineTest` 没有畸形 JSON、空条件、非法枚举用例（P1-9），也没有
  release/R8 往返。
- `RuleRunner.execute()` 的排序、部分失败、删除延迟无测试。

## 7. 本提交落地的修复（安装路径）

这里只修安装/发布阻塞项；上面的 phase 4 行为发现刻意留给下一个变更，
以便作为整体评审。

- `app/src/main/AndroidManifest.xml`：为 WorkManager 的
  `SystemForegroundService` 声明 `foregroundServiceType="dataSync"`
  —— release 构建（`lintVitalRelease`）此前失败。
- `scripts/adb-wireless.sh`：
  - 把仓库根解析为 `scripts/` 的父目录（此前 `cd` 进 `scripts/` 再跑
    `./gradlew`，每次安装都死于
    `./gradlew: No such file or directory`）；
  - 识别 Android 11+ 的 mDNS 序列
    （`adb-<serial>-…. _adb-tls-connect._tcp`）为 Wi-Fi 设备，而非扫端口
    / 不必要地重连；
  - 绝不缓存 mDNS 别名作为重连主机（只缓存 `ip:port`）；
  - 用 `assembleDebug`/`assembleRelease` + `adb -s <serial> install -r`
    安装，替代 Gradle 的 `installDebug`/`installRelease`，确保始终使用
    显式序列、Gradle 守护进程的设备选择不会选错传输；
  - 检测 debug↔release 签名冲突（`INSTALL_FAILED_UPDATE_INCOMPATIBLE`）
    并打印确切补救方法；`ALLOW_UNINSTALL=1` 卸载一次后重试（大声警告会
    清空索引/OCR/规则）；
  - release APK 未签名时给出明确错误；
  - 修缓存目录名（`pocketgallery-adb`，此前是早期模板的缓存名）、旧子网
    探测里的仓库根假设（`$0` → `$SELF`）、硬编码的用法行区间；
  - 安装成功后启动应用。

## 8. 建议修复顺序

1. P0-1/P0-2（阶梯顺序 + 回退）—— 最小改动，最大质量收益。
2. P0-4（R8/Gson keep 规则 + 稳定 JSON）—— 否则 release 不可用。
3. P0-3（`MANAGE_MEDIA` 授权 / 逐项 `IntentSender`）—— 否则外来媒体永远
   压不了。
4. P1-1（选择栏动作）—— 恢复承诺的 phase-2 工作流。
5. P1-2/P1-3（WorkManager + 清理）与 P1-5/P1-6（跳过 + 容器格式）。
6. P1-9（fail-closed 规则）—— 安全，在任何更广规则使用之前。
7. §6 所列测试，然后文档/计划勾选。

---

## 9. 附录 — 通用工程评审（2026-11-21）

历史快照，合并自原 `docs/ENGINEERING-REVIEW.md`（同主题合并）。当时的
优点：纯离线（无 INTERNET 权限）、内置 ML Kit、Room + Compose M3、核心
逻辑有测试、i18n 完整（zh-CN/zh-TW/en）、文档充分。

建议登记表（各项状态见 `docs/FEATURES.md` / `docs/FIXES.md`；两项此后
明确落地：#10 的 CI 跑 test/assemble/lint 门，#7 的内置 PaddleOCR 引擎
以 F72 发布）：

1. 模块化：把单一 `:app` 拆为 `:core`、`:data`、`:ui`。
2. 测试：加 Compose UI 测试 + Room 迁移测试；提高覆盖率。
3. 压缩：验证后台 dispatcher、取消、进度粒度。
4. MediaStore 写入：集中在 `MediaWriter`，带重试 + 授权流程。
5. OCR 流水线：WorkManager 自动扫描重试/退避 + 可续跑分块。
6. 搜索：FTS5 命中高亮 + 分页 + 查询清洗测试。
7. Root 附加项：实现或砍掉实验性 Paddle 引擎。
8. 性能：Coil 缓存大小、内存压力处理、滚动卡顿剖析。
9. 安全/隐私：审计 `su` shell + 备份清理保留；验证 ProGuard。
10. CI：GitHub Actions 在 PR 上跑 test + assemble + lint。
11. 文档：架构图 + 模块边界；保持 TODO/FEATURES 同步。
12. 版本：release 脚本校验 versionCode 递增。

# docs/ 索引（中文版）

> 本文是 [`README.md`](README.md) 的中文翻译，供阅读参考；**以英文原文为准**。
> 翻译日期：2026-12-31。

什么放在哪里、为什么。新材料进入所属台账文件（见 `AGENTS.md`）；当一个
计划完全发布后，把它移到 `archive/`（若仍是设计/流程的记录标准则移到
`reference/`），而不是留在顶层。

各英文文档的中文翻译以 `*-zh.md` 形式存放在原文旁（`FEATURES.md` 与
`FIXES.md` 两个追加式台账暂无中文副本）；英文原文始终是权威版本，原文
更新后翻译可能滞后。

## 活跃台账（始终最新，顶层）

| 文件 | 职责 |
| --- | --- |
| `FEATURES.md` | 功能台账（`F-xxx`、待办池、可复用组件）。 |
| `FIXES.md` | 修复台账（`B-xx`，最新在前）+ 发布/CI/签名说明。 |
| `TODO.md` | 进行中工作与待设备验证项（中文副本：`TODO-zh.md`）。 |
| `PHASE4-REVIEW.md` | 工程评审登记（发现、决策；§9 保存合并进来的 2026-11-21 通用评审，原 `ENGINEERING-REVIEW.md`）。中文副本：`PHASE4-REVIEW-zh.md`。 |

## 活的上下文与资产（顶层）

| 文件 | 保留原因 |
| --- | --- |
| `CONTEXT.md` | 已锁定的产品决策与背景；被代码注释与 README 引用。中文副本：`CONTEXT-zh.md`。 |
| `IDEAS.md` | 来自其他系统图库的开放创意池；采纳与否经 `FEATURES.md`/`TODO.md` 决定。中文副本：`IDEAS-zh.md`。 |
| `ux-prototype.html` | 持续维护的交互原型（随已发布功能同步更新，如 B98）；两份 README 都链接它作为安装前体验。 |

## 活跃计划 / 待决事项（顶层，未完全实现）

| 文件 | 状态 |
| --- | --- |
| `BRANDING-ZH.md` | 中文品牌/命名决策报告（2026-12-30）。建议（如更名、商店文案）**尚未实现** —— 等待批准；§9.8 列出后续实施 PR。保留因为它仍是活的决策输入。 |
| `MULTI-OCR-PLAN.md` | F72（多 OCR 引擎）已发布；§2–§7（按引擎校准、内存调优、自定义模型生命周期加固、UX 后续、未决问题）**尚未实现**。保留为该路线图的所属文档；被 `OcrEngineAttribution.kt` 引用。中文副本：`MULTI-OCR-PLAN-zh.md`。 |

## `reference/` — 已实现的设计与测量记录

以下功能均已**发布**；文档保留为记录标准（design of record）或复测流程。
离线图像搜索文档族内部使用相对路径互链，因此整体一起移动。

| 文件 | 发布形态 | 仍然用于 |
| --- | --- | --- |
| `OFFLINE-IMAGE-SEARCH.md` | 相似照片 + 融合文字搜索（`0.25.12`，P0–P4） | embedding 流水线的设计记录。中文副本：`-zh.md`。 |
| `OFFLINE_SIMILAR_PHOTO_IMPLEMENTATION_GUIDE.md` | P0–P2 门 | 模型/预处理变更时重复执行的验证门。中文副本：`-zh.md`。 |
| `OFFLINE_VISUAL_SEARCH_EXPANSION.md` | §4–§5 已发布 | **路线图；§3.3、§6–§8（质量边界、评估语料、扩展索引、区域感知打分）尚未实现** —— 视觉搜索仅存的后续路线图。中文副本：`-zh.md`。 |
| `SEMANTIC-SEARCH-CALIBRATION.md` | 阈值已发布（F104，1.42.0） | 活流程：模型/预处理/照片库变更时重跑 `scripts/calibrate-similar.py`。中文副本：`-zh.md`。 |
| `SIMILARITY-ACCURACY-STUDY.md` | F104（`1.42.0`） | 形状优先重排背后的根因研究。中文副本：`-zh.md`。 |
| `SIMILARITY-ACCURACY-BENCHMARK.md` | F104（`1.42.0`） | 基准语料、harness 与回归基线（`scripts/benchmark-similarity.py`）。中文副本：`-zh.md`。 |
| `EMBEDDING-SPEEDUP-WIP.md` | 10× 目标达成（`1.35.2`，B81） | 测量记录；文内注明剩余的可选校准工作。中文副本：`-zh.md`。 |
| `COMPRESSION-PERFORMANCE.md` | 计时插桩 + 元数据交接已发布 | 解释压缩为何比 OCR 慢，以及元数据保留契约（`MetadataCopier`）。中文副本：`-zh.md`。 |

## `archive/` — 已完成的计划与被取代的评审

| 文件 | 归档原因 |
| --- | --- |
| `ROUND2-PLAN.md` | 全部条目已发布（`0.6.0`–`0.6.13`）；仅为历史清单。中文副本：`-zh.md`。 |
| `ROUND3-PLAN.md` | 全部条目已发布（`0.6.16`–`0.6.1x`）；仅为历史清单。中文副本：`-zh.md`。 |
| `UX-REFACTOR-PLAN.md` | 已发布并与 `v1.41.1` 对账（`F45`–`F52`）；保留作为 Photos/Compress/Search 界面的设计历史。被 `TODO.md` 引用。中文副本：`-zh.md`。 |

## 分发资产

`pgyer/` —— 蒲公英商店文案、发布说明与中文截图（见
`pgyer/README.md`）。

## 历史说明

`FEATURES.md`/`FIXES.md` 的历史行可能提到移动前的旧路径（如
`docs/EMBEDDING-SPEEDUP-WIP.md`）；导航性指针已更新到新位置。绝不重编号
台账 ID、绝不重写已解决的历史。

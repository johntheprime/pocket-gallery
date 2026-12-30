# PocketGallery · 蒲公英（Pgyer）推广素材

本目录存放 **口袋图库（PocketGallery）1.41.1** 的蒲公英上架/更新文案与中文界面截图。所有文案可直接复制粘贴到蒲公英后台对应字段。

## 应用信息

| 项目 | 内容 |
| --- | --- |
| 应用名称 | 口袋图库（PocketGallery） |
| 包名 | `com.pocketgallery` |
| 当前版本 | `1.41.1`（versionCode `219`） |
| 系统要求 | Android 12 及以上（API 31+） |
| 安装包架构 | `arm64-v8a`（推荐，现代手机）、`armeabi-v7a`（旧款 32 位设备）、`x86_64`、`x86`（模拟器） |
| 权限与隐私 | 无账号、无云端同步、**未申请 `INTERNET` 权限**；OCR、语义向量与压缩全部在本机离线完成 |

## 文件清单

| 文件 | 用途 |
| --- | --- |
| [`app-intro-zh.md`](app-intro-zh.md) | 应用介绍：一句话简介、短介绍、完整介绍，直接粘贴到蒲公英应用介绍字段 |
| [`release-notes-1.41.1-zh.md`](release-notes-1.41.1-zh.md) | 1.41.1 版本更新说明：精简版（直接粘贴）与完整版（自 1.35.0 起所有用户可见变化的汇总） |
| [`juejin-article-zh.md`](juejin-article-zh.md) | 掘金技术文章：应用介绍、功能亮点与离线端侧实现细节（含配图位置与发布设置建议） |
| [`screenshots/`](screenshots/) | 8 张中文界面截图（2160 × 4800 4K PNG）及截图说明 [`screenshots/README.md`](screenshots/README.md) |

## 截图上传建议

截图按推荐展示顺序编号：

1. [`01-gallery.png`](screenshots/01-gallery.png) — 按月分组的图库首页
2. [`02-search-semantic.png`](screenshots/02-search-semantic.png) — OCR 文字匹配 + 语义相关搜索
3. [`03-search-hit-highlight.png`](screenshots/03-search-hit-highlight.png) — 搜索命中在照片上高亮
4. [`04-ocr-text-select.png`](screenshots/04-ocr-text-select.png) — 长按照片文字选字与复制
5. [`05-similar-photos.png`](screenshots/05-similar-photos.png) — 相似照片按置信度分组
6. [`06-compare-view.png`](screenshots/06-compare-view.png) — 原图与相似图同屏对比
7. [`07-compress-hub.png`](screenshots/07-compress-hub.png) — 条件压缩与原图保留提示
8. [`08-settings.png`](screenshots/08-settings.png) — 语言、样式、同步与索引设置

如果后台截图位有限，建议优先保留 `01`、`02`、`04`、`05`、`06`、`07`。

## 截图来源与隐私说明

- 全部截图来自 **1.41.1 调试版** 在 Android 14（API 34，arm64-v8a）模拟器上的真实界面，系统语言设为简体中文，以 2160 × 4800 4K 分辨率（840 dpi）渲染。
- 截图中所有照片均为**合成演示数据**：20 张程序生成的插画 + 12 张含虚构文字的小票、清单、便签与文档图片；**不含任何真实用户照片、人脸、真实姓名、地址、电话、账号或设备信息**。
- 状态栏为演示模式（时间固定 `09:41`，仅保留信号/电池图标，不显示运营商与通知），模拟器未登录任何真实账号。
- 截图仅用于展示界面与功能，演示数据可随时重新生成。

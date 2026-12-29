> [!IMPORTANT]
> 本仓库（NiConn_DEMO）已迁移至新仓库 **[Debugzzz/NiConn](https://github.com/Debugzzz/NiConn)**，后续开发、Issue 与 Release 均在新仓库更新。
> **v1.0.0 下载：** [NiConn v1.0.0](https://github.com/Debugzzz/NiConn/releases/tag/v1.0.0)

<p align="center">
  <img src="assets/icon.png" width="128" alt="NiConn_DEMO" />
</p>

# NiConn_DEMO

**中文** | [English](README.en.md)

尼康 Z50II 无线控制 Android 演示应用。

通过相机「连接至智能设备」+ STA 模式（相机连接手机热点），使用 PTP/IP 无线协议完成发现、配对、连接、实时取景、参数调节与相册管理。

## 功能

- **连接引导**：三步引导（手机热点 → 相机 STA 配对 → 发现连接），自动配对码确认，最近连接保存与快速重连
- **连接后相机信息**：自动显示真实相机型号、固件版本、镜头型号、快门次数、电量、SD 卡当前照片张数与已用 / 总容量；内置 EXPEED 7 系列 9 款机型官方正面图，未收录机型使用通用占位图；未插卡或读取失败时逐项降级显示
- **界面与主题**：Matte Graphite 炭灰设计系统（深色专业相机风）；可选主题「跟随系统 / 浅色 / 深色」，全应用即时切换；全新应用图标（适配自适应图标）
- **设置抽屉**：点击连接页「NiConn」标题或齿轮图标从左侧滑出，可切主题、调取景帧率（省电/均衡/流畅）、默认横屏、屏幕常亮、相册缩略图列数，应用内中英文切换（跟随系统/中文/English）；诊断区可导出/清空应用日志；「关于」内含版本信息与**检查更新**
- **检查更新**：一键比对 GitHub Releases 上的最新版本，有新版时提示并跳转发布页；读取仓库网页端点而非 GitHub API，避免移动网络下共享出口 IP 触发的 API 限流
- **实时取景**：约 10fps 无线取景；点按对焦（单点 AF 区域模式 + 相机反馈 AF 框，按 LiveView 头部 whole/image 尺寸精确换算）；快门拍摄；曝光补偿 / 白平衡 / ISO / 快门速度 / 光圈通过**滚轮选择器**在五个参数块上方内联展开（不遮挡画面、不压暗背景，横屏可用）；参数当前值、可选枚举与可写状态约每 0.8 秒与相机同步，拍摄模式导致 AUTO/只读时对应参数块自动变灰；快门速度按相机标准档位显示；横屏模式
- **相册**：缩略图网格（JPEG/NEF 角标、滚动预取），顶部 **ALL / JPG / NEF** 格式筛选（快速去除 RAW+JPG 重复照片）；大图查看跟随主题（浅色/深色），打开即显缩略图、快速预览秒级上屏（GetFhdPicture 1080p 小数据量）、放大后按需读取 NEF 内嵌全尺寸预览；EXIF 自动旋转、围绕手指中心缩放、图片边界内拖动、双击复位；照片详细信息完整读取 EXIF（文件名、格式、大小、全尺寸分辨率、ISO、快门、光圈、焦距、镜头、机型、拍摄日期，弹窗可滚动）；支持长按多选，工具栏 **全选 / 取消全选** 按当前筛选一键选中全部照片，再通过底部操作条批量**下载**或**删除**；下载显示文件数与百分比进度条并支持中途取消，大文件走 GetPartialObjectHighSpeed 流式落盘并自动回退 GetObject，不占内存；下载文件按 JPG / NEF / HEIC 正确命名并保存到系统 Download 目录，工具栏可一键**打开下载位置**
- **照片水印**：两个版式，版式设计复刻自开源项目 [photix-mark-web](https://github.com/LeoonLiang/photix-mark-web)（详见[致谢](#致谢)）
  - **经典版式**：底部水印条四角排版——左上「品牌 + 型号」（型号自带品牌时自动去重）、左下镜头（缺失时回落 `Unknown Lens`）、右上焦距 / 光圈 / 快门 / ISO、右下拍摄时间，最右为品牌 Logo 图片
  - **艺术版式**：模糊背景铺满 + 圆角阴影主图（居中略偏上）+ 底部相机与拍摄参数文字
  - 显示项（型号 / 镜头 / 焦距 / 光圈 / 快门 / ISO / 时间）逐项开关，两个版式共用
  - 选图按 **JPG / NEF** 过滤，NEF 取内嵌 JPEG 预览渲染；成品保存至应用私有目录，页内可一键打开保存文件夹

## 技术栈

- Kotlin + Jetpack Compose（Material3）
- 协程（Coroutines / Flow）
- PTP/IP over Wi-Fi：mDNS（`_ptp._tcp`）发现 + TCP 15740 私有帧协议
- 单元测试：JUnit4 + Mock 相机服务器
- minSdk 26（Android 8.0+）/ targetSdk 36

协议细节（帧格式、配对码、LiveView、相册命令等）见 [docs/PROTOCOL.md](docs/PROTOCOL.md)。

## 已编译 APK

- 文件：[release/NiConn_Demo-v0.2.2.apk](release/NiConn_Demo-v0.2.2.apk)
- 版本：**v0.2.2**（versionCode 9，debug 签名）
- 构建日期：2026-12-28
- 单元测试：151 个用例全部通过
- 安装：允许「安装未知来源应用」，或 `adb install -r release/NiConn_Demo-v0.2.2.apk`

历史版本见 [Releases](https://github.com/Debugzzz/NiConn_DEMO/releases)。

## 编译

环境要求：JDK 17+、Android SDK（compileSdk 36）、Android Studio 或命令行 Gradle。

```bash
./gradlew :app:assembleDebug
# 产物：app/build/outputs/apk/debug/app-debug.apk（文件名 = 模块名 app + 构建类型 debug）
```

执行 `./gradlew :app:assembleRelease` 会生成 `app-release.apk`（未配置签名时使用 debug 签名）。仓库提供的演示包已重命名为 `NiConn_Demo-v0.2.2.apk`。

安装到手机：

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

运行单元测试：

```bash
./gradlew :app:testDebugUnitTest
```

## 使用步骤

1. 手机开启移动热点（SSID 不要用中文）。
2. 相机：网络菜单 → 连接至智能设备 → Wi-Fi 连接 (STA 模式) → 创建配置文件并连接热点，停留在配对界面。
3. App：点击「开始发现」→ 选择相机 → 配对成功后在相机上按 OK → 点击「重新连接」。
4. 连接成功后进入「实时取景」或「相册」。

## 兼容性

- 实测：尼康 Z50II（固件 C 1.02），小米 15（HyperOS 3.0.303.0）
- 理论上兼容 Expeed 7 系列机型，未逐一验证（连接页已内置 EXPEED 7 系列 Z9 / Z8 / Zf / Z6III / Z5II / Z5IIC / Z50II / Z70 / ZR 官方正面图，其它机型使用通用占位图）

## 对焦坐标说明

- 点按对焦坐标严格按每帧 LiveView 头部的 whole/image 尺寸比例换算（Z50II：whole 5568×3712 / JPEG 640×424），AF 框位置直接取相机回传的 AF 框（Whole 坐标）。
- Z50II 单点 AF 会吸附到 AF 点网格（实测整幅坐标 X 步进约 264、Y 步进约 295），因此 AF 框落在点击位置最近的可用对焦点上（偏差不超过半个网格，约画面 1–2%），属相机本身行为。

开发状态与计划见 [docs/ROADMAP.md](docs/ROADMAP.md)。

## 致谢

本项目的**照片水印**功能在设计上借鉴了开源项目 [**photix-mark-web**](https://github.com/LeoonLiang/photix-mark-web)
（作者 [@LeoonLiang](https://github.com/LeoonLiang)，MIT License），版式与处理器管线的对应关系如下：

| 本应用 | photix-mark-web 对应实现 |
| --- | --- |
| 经典版式 | `app/lib/templates/standard1.ts` + `app/lib/processors/watermark.ts` |
| 艺术版式 | `app/lib/templates/blurBackground.ts` 的 10 步处理器管线（`rounded_corner` → `shadow` → `rich_text` ×2 → `concat` → `blur` → `resize` ×2 → `alignment` ×2） |

本应用的水印渲染为**原生 Kotlin + Android Canvas 独立重写**，未引入其源代码、模板文件或运行时依赖（不依赖 WebView）；
版式的几何公式、取整规则与处理顺序逐项对齐上游实现，以保证输出效果一致。品牌 Logo 取自该仓库 `public/logos/`。

## 贡献者

- [@Debugzzz](https://github.com/Debugzzz) — 项目发起与维护、PTP/IP 协议逆向与抓包分析、真机验证
- [@deepseek-ai](https://github.com/deepseek-ai) — 开发协作：水印版式复刻、EXIF 读取链路排查、代码审查与重构

## 法律与合规声明

- 本项目为独立实现的第三方兼容工具，与 Nikon Corporation 无隶属、合作、授权或认可关系，不包含尼康官方软件（SnapBridge / WTU 等）的任何代码或二进制文件。
- 「Nikon」「SnapBridge」等商标仅用于兼容性描述。
- 连接页机型主视觉使用的 Nikon 官方产品图版权归 Nikon Corporation 所有，仅用于对应相机型号的识别展示。

## 开源许可

本项目采用 [PolyForm Noncommercial License 1.0.0](LICENSE)。

- ✅ 允许：学习、研究、二次开发、修改，以及非商业目的的分发
- ❌ 严禁：任何形式的商业使用（包括收费分发、商业产品/服务集成等）
- 分发时必须保留本许可声明与版权声明

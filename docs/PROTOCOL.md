# 尼康 Z50II 无线控制协议说明（结论）

**中文** | [English](PROTOCOL.en.md)

## 连接模式

- 相机菜单：「连接至智能设备」+ Wi-Fi 连接 (STA 模式)，相机以客户端身份连接手机热点。
- 支持「连接到计算机」模式作为回退（Init code 不同）。

## 设备发现

- mDNS 服务类型 `_ptp._tcp.local`，实例名 `<型号>_<序列号>`（如 `Z50_2_8095684`）。
- SRV 端口：15740；TXT：`guid`（与 Init ACK 一致）、`vid`、`pid`、`apps`（`PAIR`/`$DSC`）。

## 帧格式（TCP 15740）

- 帧头 8 字节小端：`length(4) + packet_type(4)`，长度在前。
- 类型：1/2 Init Command（请求/ACK）、3/4 Init Event、6/7 命令（请求/响应）、8 事件、9/10/12 数据阶段（Start/Data/End）、13/14 保活。

## 会话建立

1. 命令通道：`type1` Init Command Request → `type2` ACK（返回 session=1、相机 GUID、型号+序列号）。
2. 事件通道：第二条 TCP 连接发 `type3` → `type4` ACK。
3. 命令通道按序发送 GetDeviceInfo（0x1001）、OpenSession（0x1002，参数 2）。

### Init Command Request 载荷

`客户端 UUID(16B) + 设备名(UTF-16) + 00 00 + bufferSize(4LE=65536)`。

- 智能设备模式：UUID 第 5-6 字节 `61 1e`，设备名 UTF-16BE（如 `Android Device`）。
- 计算机模式：UUID 第 5-6 字节 `0d cc`，设备名 UTF-16LE（如 `WTU-<主机名>`）。
- 客户端 UUID 持久化复用；命令会话号以 ACK 返回为准（恒为 1）。

## 配对

1. 会话内发送 GetPtpipPairingCode（0x952B）。
2. 响应数据 = `count(4LE) + count 个字节`，每字节十进制拼接即验证码（例：`05 00 07 07` → `5077`）。
3. 发送 CompletePairing（0x935A，参数 0x2001）完成配对。
4. 配对完成后相机会自行结束会话；已配对客户端重连时跳过配对码流程。

## 常用命令（操作码与 USB MTP 一致）

| 操作码 | 命令 | 说明 |
| --- | --- | --- |
| 0x1007 | GetObjectHandles | 参数：存储、格式、关联；响应为句柄数组 |
| 0x1008 | GetObjectInfo | ObjectInfo 数据集 |
| 0x1009 / 0x100A | GetObject / GetThumb | 下载原图 / 缩略图 |
| 0x90C4 | GetLargeThumb | 大预览（规范 6.2.3.6，优先级 MPF class1 → VIEW → class2；3:2 照片实际返回 class 1 约 640×424，1620×1080 为 class 2 档） |
| 0x920F | GetFhdPicture | 最大 1920×1080 JPEG 预览（单命令，大图默认清晰档） |
| 0x101B / 0x9431 | GetPartialObject / GetPartialObjectEx | 按偏移/长度分段读取（Ex 为 64 位偏移/大小，响应参数返回实际字节数） |
| 0x9400 | GetPartialObjectHighSpeed | 大文件高速分块下载（需先用 0x9435 开启 application mode；Terminate 参数可取消） |
| 0x9435 | ChangeApplicationMode | 开/关 application mode（HighSpeed 下载前置条件） |
| 0x100B | DeleteObject | 删除 |
| 0x1014 | GetDevicePropDesc | 属性枚举（实际可选值） |
| 0x1015 / 0x1016 | Get/SetDevicePropValue | 读写 2 字节属性码，数据为裸值字节 |
| 0x943C | SetDevicePropValueEx | 4 字节扩展属性码 |
| 0x9201 / 0x9202 | Start/EndLiveView | 远程取景开关 |
| 0x9205 | ChangeAfArea | 点按对焦坐标（见下） |
| 0x9207 | InitiateCaptureRecInMedia | 参数 `0xFFFFFFFF, 0`；完成后轮询 DeviceReady |
| 0x90C1 / 0x90C8 | AfDrive / DeviceReady | 对焦驱动 / 操作完成轮询 |
| 0x9428 | GetLiveViewImageEx | 轮询取景帧（约 10fps） |

## 数据阶段（host → camera 写数据）

`type6 请求 → type9 Start Data(session+length8) → type12 End Data(session+data) → type7 响应`。

## 连接后相机信息

- **型号 / 固件 / 序列号**：GetDeviceInfo（0x1001）的 DeviceInfo 数据集（规范 9.1）：Model（`Z50_2` 展示为 `Nikon Z50II`）、DeviceVersion、SerialNumber；纯数字序列号去掉固定补零。
- **电量**：GetDevicePropValue 0x5001（UINT8，1–100）。
- **镜头**：LensSort 0xD0E1（UINT8，0=未安装）与 LensID 0xD0E0（UINT16，Z 卡口镜头 ID，如 11 = NIKKOR Z DX 16-50mm f/3.5-6.3 VR）；LensID 未知时回退最新照片 EXIF 的 LensModel（0xA434）。
- **SD 卡**：GetVendorStorageIDs 0x9209（回退 GetStorageIDs 0x1004）→ GetStorageInfo 0x1005：MaxCapacity(8LE)、FreeSpaceInBytes(8LE)、AccessCapability（1=卡锁定）与 VolumeLabel；0x00010000 视为无卡。当前照片张数由 GetNumObjects 0x1006 获取（参数 `StorageID, 0xFFFFFFFF, 0`：所有图像格式、所有目录；结果在响应参数中，失败时回退统计 JPEG/NEF/HEIF 的 GetObjectHandles 去重并集）。界面进度条按已用容量 / 总容量显示。
- **快门次数**：MTP 无对应属性。只读取最新 JPEG/NEF 的前 256KB（GetPartialObjectEx 0x9431，失败回退 GetPartialObject 0x101B），解析 Exif IFD → Nikon MakerNote（Type 3 内嵌 TIFF）标签 0x00A7（ShutterCount；缺失回退 0x0037 MechanicalShutterCount）；卡内无照片时显示 `—`。

## 设备属性

- 电池：0x5001（UINT8，百分比）
- 镜头：0xD0E0 LensID（UINT16）、0xD0E1 LensSort（UINT8）
- ISO：0x500F（UINT16，值即 ISO）
- 快门：0x500D（UINT32，1/10000s）
- 光圈：0x5007（UINT16，光圈×100）
- 曝光补偿：0x5010（INT16，EV×1000）
- AF 区域模式：0xD05D（UINT16；单点=0x8010）
- DevicePropValue 数据为裸值字节（无 DataType 前缀）

## LiveView

- 数据：LiveViewObject（头部 1024 字节 + JPEG），JPEG 分辨率 640×424。
- 头部多字节字段为大端：Whole size 5568×3712、图像尺寸 640×424、AF 框（尺寸/中心，偏移 48-55）、对焦状态（偏移 41/42）。
- ChangeAfArea 坐标按整幅坐标发送；换算比例由每帧 LiveView 头部 whole/image 尺寸实时推导（Z50II：5568×3712 ÷ 640×424 = 8.7 / 8.7547），不使用经验系数。单点 AF 会吸附到最近 AF 点网格（实测整幅坐标步进 X 264 / Y 295），AF 框中心按回传的 Whole 坐标直接换算绘制（横屏需按 90° 旋转后的位图宽高互换换算）。
- 0x2019（Device_Busy）需退避重试；0xA00B（Not_LiveView）需重新 StartLiveView。

## 相册 / ObjectInfo

- ObjectInfo 多字节字段为小端；固定区 52 字节（AssociationDesc 占 4 字节），随后是文件名、拍摄日期等 UTF-16 字符串。
- 对象格式码：JPEG=0x3801，NEF=0x3000（MTP 支持时）/0x3800。
- 缩略图：GetThumb；原图：GetObject（大文件需流式累积，避免内存峰值）。
- 列表流程：GetObjectHandles 全量 1 次 + 按格式过滤 3 次（JPEG/NEF×2）得到角标，省去逐张 GetObjectInfo 的每张一个往返；缩略图按「内存 → 磁盘缓存（cacheDir/camera-thumbs/<相机>，句柄键）→ GetThumb」回源，刷新时用句柄集校验缓存，句柄消失即整册失效（防删除后句柄重排串图）。
- 全屏查看（三级）：先显示网格缩略图 → GetLargeThumb（约 640×424 过渡图）→ GetFhdPicture（最大 1920×1080，磁盘缓存 camera-fhd-v1）作为默认清晰档 → 放大 ≥1.5 倍后再按需加载全分辨率内嵌预览：NEF 用 GetPartialObjectEx 解析 TIFF IFD 只读取内嵌 JPEG 范围（不传整张 RAW），定位失败才流式下载临时文件兜底，结果缓存到 camera-full-v2。
- 下载：优先用 GetPartialObjectHighSpeed（ChangeApplicationMode ON → 4MB 分块顺序写入 → 完成/取消 Terminate → application mode OFF），不支持/失败自动回退 GetObject 流式写入；进度按「已完成文件数 + 当前文件已收字节 / 对象大小」计算，可中途取消。大文件不进入内存。

## 响应码

- 0x2001 OK、0x2002 General Error、0x200A 属性不支持、0x2019 Device_Busy、0xA002 Out of Focus、0xA00B Not_LiveView。

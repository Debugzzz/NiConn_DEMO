# Nikon Z50II Wireless Control Protocol Notes (Findings)

[中文](PROTOCOL.md) | **English**

## Connection Modes

- Camera menu: "Connect to Smart Device" + Wi-Fi connect (STA mode); the camera joins the phone's hotspot as a client.
- "Connect to Computer" mode is supported as a fallback (different Init code).

## Device Discovery

- mDNS service type `_ptp._tcp.local`; instance name `<model>_<serial>` (e.g. `Z50_2_8095684`).
- SRV port: 15740; TXT records: `guid` (matches the Init ACK), `vid`, `pid`, `apps` (`PAIR`/`$DSC`).

## Frame Format (TCP 15740)

- 8-byte little-endian header: `length(4) + packet_type(4)`, length first.
- Types: 1/2 Init Command (request/ACK), 3/4 Init Event, 6/7 command (request/response), 8 event, 9/10/12 data phase (Start/Data/End), 13/14 keep-alive.

## Session Establishment

1. Command channel: `type1` Init Command Request → `type2` ACK (returns session=1, camera GUID, model + serial).
2. Event channel: a second TCP connection sends `type3` → `type4` ACK.
3. On the command channel, send GetDeviceInfo (0x1001), then OpenSession (0x1002, parameter 2).

### Init Command Request Payload

`client UUID(16B) + device name(UTF-16) + 00 00 + bufferSize(4LE=65536)`.

- Smart device mode: UUID bytes 5-6 are `61 1e`, device name UTF-16BE (e.g. `Android Device`).
- Computer mode: UUID bytes 5-6 are `0d cc`, device name UTF-16LE (e.g. `WTU-<hostname>`).
- The client UUID is persisted and reused; the command session ID is whatever the ACK returns (always 1 in practice).

## Pairing

1. Inside the session send GetPtpipPairingCode (0x952B).
2. Response data = `count(4LE) + count bytes`; the decimal digits of each byte concatenated form the code (e.g. `05 00 07 07` → `5077`).
3. Send CompletePairing (0x935A, parameter 0x2001) to finish pairing.
4. The camera ends the session by itself after pairing completes; paired clients skip the pairing-code flow when reconnecting.

## Common Commands (opcodes identical to USB MTP)

| Opcode | Command | Notes |
| --- | --- | --- |
| 0x1007 | GetObjectHandles | params: storage, format, association; response is a handle array |
| 0x1008 | GetObjectInfo | ObjectInfo dataset |
| 0x1009 / 0x100A | GetObject / GetThumb | download original / thumbnail |
| 0x90C4 | GetLargeThumb | large preview (spec 6.2.3.6, priority MPF class1 → VIEW → class2; for 3:2 stills this actually returns class 1 at ~640×424, 1620×1080 is the class 2 tier) |
| 0x920F | GetFhdPicture | JPEG preview up to 1920×1080 (single command, default sharp gallery preview) |
| 0x101B / 0x9431 | GetPartialObject / GetPartialObjectEx | byte-range reads (Ex uses 64-bit offset/size and returns actual byte count in response params) |
| 0x9400 | GetPartialObjectHighSpeed | fast chunked large-file download (requires application mode via 0x9435; Terminate parameter cancels) |
| 0x9435 | ChangeApplicationMode | toggle application mode (prerequisite for HighSpeed download) |
| 0x100B | DeleteObject | delete |
| 0x1014 | GetDevicePropDesc | property enumeration (actual supported values) |
| 0x1015 / 0x1016 | Get/SetDevicePropValue | read/write of 2-byte property codes; data is the raw value bytes |
| 0x943C | SetDevicePropValueEx | 4-byte extended property codes |
| 0x9201 / 0x9202 | Start/EndLiveView | remote viewfinder on/off |
| 0x9205 | ChangeAfArea | tap-to-focus coordinates (see below) |
| 0x9207 | InitiateCaptureRecInMedia | params `0xFFFFFFFF, 0`; poll DeviceReady afterwards |
| 0x90C1 / 0x90C8 | AfDrive / DeviceReady | AF drive / operation-complete polling |
| 0x9428 | GetLiveViewImageEx | poll viewfinder frames (~10fps) |

## Data Phase (host → camera writes)

`type6 request → type9 Start Data(session+length8) → type12 End Data(session+data) → type7 response`.

## Camera Info After Connecting

- **Model / firmware / serial**: DeviceInfo dataset (spec 9.1) from GetDeviceInfo (0x1001): Model (`Z50_2` shown as `Nikon Z50II`), DeviceVersion, SerialNumber; purely numeric serials have their fixed zero padding trimmed.
- **Battery**: GetDevicePropValue 0x5001 (UINT8, 1–100).
- **Lens**: LensSort 0xD0E1 (UINT8, 0 = not mounted) and LensID 0xD0E0 (UINT16 Z-mount lens ID, e.g. 11 = NIKKOR Z DX 16-50mm f/3.5-6.3 VR); unknown IDs fall back to the latest photo's EXIF LensModel (0xA434).
- **SD card**: GetVendorStorageIDs 0x9209 (fallback GetStorageIDs 0x1004) → GetStorageInfo 0x1005: MaxCapacity(8LE), FreeSpaceInBytes(8LE), AccessCapability (1 = card locked) and VolumeLabel; 0x00010000 is treated as no card. The current photo count comes from GetNumObjects 0x1006 (params `StorageID, 0xFFFFFFFF, 0`: all image formats, all directories; result in response parameters, falling back to distinct JPEG/NEF/HEIF GetObjectHandles counts). The UI progress bar shows used capacity / total capacity.
- **Shutter count**: not exposed as an MTP property. Only the first 256 KB of the latest JPEG/NEF is read (GetPartialObjectEx 0x9431, fallback GetPartialObject 0x101B) and parsed through Exif IFD → Nikon MakerNote (Type 3 nested TIFF) tag 0x00A7 (ShutterCount, falling back to 0x0037 MechanicalShutterCount); shows `—` when the card has no photos.

## Device Properties

- Battery: 0x5001 (UINT8, percentage)
- Lens: 0xD0E0 LensID (UINT16), 0xD0E1 LensSort (UINT8)
- ISO: 0x500F (UINT16, value is the ISO)
- Shutter: 0x500D (UINT32, 1/10000s)
- Aperture: 0x5007 (UINT16, aperture×100)
- Exposure compensation: 0x5010 (INT16, EV×1000)
- AF area mode: 0xD05D (UINT16; single point = 0x8010)
- DevicePropValue data is the raw value bytes (no DataType prefix)

## Live View

- Data: LiveViewObject (1024-byte header + JPEG); JPEG resolution 640×424.
- Header multi-byte fields are big-endian: whole size 5568×3712, image size 640×424, AF box (size/center, offset 48-55), focus status (offset 41/42).
- ChangeAfArea coordinates are sent in full-sensor coordinates; the ratio is derived per frame from the LiveView header whole/image sizes (Z50II: 5568×3712 ÷ 640×424 = 8.7 / 8.7547), with no empirical factor. Single-point AF snaps to the nearest AF grid point (measured steps: X 264 / Y 295 in whole coordinates); the AF box is drawn directly from the camera-returned whole coordinates (swap axes when the bitmap is rotated 90° in landscape).
- 0x2019 (Device_Busy) needs backoff and retry; 0xA00B (Not_LiveView) needs StartLiveView again.

## Gallery / ObjectInfo

- ObjectInfo multi-byte fields are little-endian; the fixed area is 52 bytes (AssociationDesc occupies 4), followed by filename, capture date and other UTF-16 strings.
- Object format codes: JPEG=0x3801, NEF=0x3000 (when MTP-supported)/0x3800.
- Thumbnails: GetThumb; originals: GetObject (large files should be accumulated in a stream to avoid memory peaks).
- Listing flow: GetObjectHandles once unfiltered + 3 format-filtered queries (JPEG/NEF×2) to obtain the badges, saving one round trip per photo compared to per-object GetObjectInfo; thumbnails are sourced in the order "memory → disk cache (cacheDir/camera-thumbs/<camera>, keyed by handle) → GetThumb". On refresh the cache is validated against the handle set — if any cached handle disappears (a deletion happened on the card, handles may have shifted) the whole cache is invalidated.
- Full-screen viewing (three tiers): grid thumbnail → GetLargeThumb (~640×424 transitional image) → GetFhdPicture (up to 1920×1080, cached in camera-fhd-v1) as the default sharp view → once zoomed ≥1.5×, load the full-resolution embedded preview on demand: for NEF, GetPartialObjectEx reads only the embedded JPEG range after parsing the TIFF IFD (without transferring the whole RAW); if locating fails, fall back to streaming the object into a temp file; result cached in camera-full-v2.
- Downloads: prefer GetPartialObjectHighSpeed (ChangeApplicationMode ON → sequential 4MB chunks written to disk → Terminate on cancel → application mode OFF); fall back to streamed GetObject when unsupported/failed. Progress = completed files + current file bytes / object size, cancellable mid-transfer, never buffered whole in memory.

## Response Codes

- 0x2001 OK, 0x2002 General Error, 0x200A property not supported, 0x2019 Device_Busy, 0xA002 Out of Focus, 0xA00B Not_LiveView.

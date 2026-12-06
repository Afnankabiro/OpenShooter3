# Fantech Shooter III (WGP13S) — Protocol & Android Porting Specification

Derived from `Fantech Shooter III Setup 1.0.3.exe` (`resources/app.asar` -> `dist/electron/main.js`, `renderer.js`, and `resources/dfu/`).

---

## 1. Device Identification (USB HID)

| Property | Value | Notes |
|---|---|---|
| Product Name | `Shooter III WGP13S` (`IG01BJC01`) | ProductType: `T7`, UDiskProductName: `IG01BJC01_Dv` |
| Config Mode VID | `0x0284` (`644`) | |
| Config Mode PID | `0x028C` (`652`) | |
| Config HID Usage Page | `0xFFF0` (`65520`) | Used for all configuration/DFU HID commands |
| Gamepad HID Usage Page | `0xFF00` (`65280`) | Used for live gamepad input reports |
| Dongle | `JTD_6953_DG` | Dongle DFU check also references VID/PID `0x2563:0x0575` (`9571:1397`) and `0x0283:0x0001` (`643:1`) |
| JieLi DFU VID | `0x4C4A` (`19530`) | Skipped by normal config listener |

On Android, use `UsbManager` + `UsbDevice` / `UsbInterface` to claim the vendor-specific HID interface (`UsagePage 0xFFF0` / `0xFF00`) over USB-OTG.

---

## 2. HID Command Framing

### Outgoing Commands (Host → Controller, 64-byte HID reports)
All configuration commands use **Report ID `0x0F` (15)** except vibration (**Report ID `0x05`**):

| Command | Bytes (decimal / hex) | Notes |
|---|---|---|
| Enter Profile Config | `[15, 0, 0, 60, 1]` (`0F 00 00 3C 01`) | Sent when opening config session |
| Exit Profile Config | `[15, 0, 0, 60, 2, save ? 1 : 0]` (`0F 00 00 3C 02 ...`) | `save = 1` to persist |
| Write Profile Chunk | `[15, 0, 0, 60, 3, profileIdx, offHi, offLo, len, ...data(<=55)]` | Padded to 64 bytes; `off = 256*offHi + offLo` |
| Read Profile Chunk | `[15, 0, 0, 60, 4, profileIdx, offHi, offLo, len]` | `len <= 55`, reads 1117 bytes total in 21 chunks |
| Read Audio | `[15, 0, 0, 60, 4, profileIdx, 0, 40, 5]` | Offset 40, length 5 |
| Read Device Info | `[15, 0, 0, 60, 4, profileIdx, 4, 93, 7]` | Offset `0x045D` (1117), length 7 |
| Set Device ID | `[15, 0, 0, 60, 3, profileIdx, 4, 94, 6, ...ascii(6)]` | Offset `0x045E` (1118), 6-byte ASCII ID |
| Switch Profile | `[15, 0, 0, 60, 3, 1, 4, 93, 1, profileIdx]` | Offset `0x045D` (1117), length 1 |
| Read FW Version | `[15, 0, 0, 60, 7]` (`0F 00 00 3C 07`) | 8-byte ASCII pairs starting at response byte 5 |
| Read RGB | `[15, 0, 0, 60, 9]` (`0F 00 00 3C 09`) | |
| Read Current Profile | `[15, 0, 0, 60, 11]` (`0F 00 00 3C 0B`) | |
| Refresh Profile Chunk | `[15, 0, 0, 60, 12, profileIdx, offHi, offLo, len]` | Triggered on `ProfileChanged` (`0x0B`) |
| Set Light Status | `[15, 0, 0, 60, 224, on ? 1 : 0, mode]` (`... E0 ...`) | |
| Go to UDisk Mode | `[15, 0, 0, 60, 242]` (`0F 00 00 3C F2`) | Reboots controller into UDisk DFU mode |
| Enter Upgrade Mode | `[15, 0, 0, 60, 252]` (`0F 00 00 3C FC`) | Enters HID DFU mode |
| Set Calibration State | `[15, 0, 0, 60, 253, state]` (`0F 00 00 3C FD ...`) | |
| Heartbeat | `[15, 84, 52, 75, isTestMode ? 1 : 0]` (`0F 54 34 4B ...`) | `"T4K"` magic; keep-alive & test mode toggle |
| Vibration Test | `[5, 1, 0, 0, right, left]` (`05 01 00 00 ...`) | Report ID `0x05` |
| Dongle Update | `[15, 66, 84, 241]` (`0F 42 54 F1`) | `"BT\xF1"` |

### Incoming Responses (Controller → Host)
Responses begin with **`0x10` (16)**, with command type at `byte[4]`:
- `1`: `EnterProfileConfig`
- `2`: `ExitProfileConfig`
- `3`: `WriteProfile`
- `4`: `ReadProfile`
- `5`: `ReadProfileAck` (also `ReadAudioAck` if `off == 40 && len == 5`; `DeviceInfoAck` if `off == 1117 && len == 7`; `ReadProfileComplete` when `off + len == 1117`)
- `6`: `Ack`
- `7`: `SwitchProfile`
- `8`: `ReadFirmwareVersionAck` (8 bytes at `resp[5..12]`, formatted as 2-char ASCII chunks joined by `.`)
- `9`: `ReadFirmwareVersion`
- `10`: `ReadRGBAck` (`resp[26]` = ConfigIndex, `resp[5..25]` = 7× RGB triplets)
- `11`: `ProfileChanged` (`resp[5]` = profileIdx, `resp[6..7]` = offset, `resp[8]` = length)
- `12`: `RefreshProfile`
- `13`: `RefreshProfileACK`
- `254` (`0xFE`): `CalibrationResponse` (`resp[5]` = Mode, `resp[6]` bitmask: bit0=LT, bit1=RT, bit2=LS, bit3=RS, bit4=Sensor)

---

## 3. Profile Binary Layout (`1117` bytes)

Every profile is `1117` bytes (`EveryPacketLength`), serialized sequentially in `main.js`:

| Offset | Length | Section | Details |
|---|---|---|---|
| `0` | `32` | `ProfileName` | UTF-8 string, zero-padded |
| `32` | `2` | `Dplsrs` | Reserved / 2 bytes |
| `34` | `6` | `Motor` | `b[1]`=LeftVib, `b[2]`=RightVib, `b[4]`=SideLeftVib, `b[5]`=SideRightVib |
| `40` | `5` | `Audio` | `b[0]`=Enabled, `b[1]`=Volume, `b[2]`=Mixe, `b[3]`=MicMute, `b[4]`=MicSens |
| `45` | `13` | `Sensor` | Flags, switch, sensitivity, curve points, axis reverse, quick key |
| `58` | `0` | `Reserve` | 0 bytes for `T7` (`Shooter III WGP13S`) |
| `58` | `336` | `Buttons` (24 × 14 bytes) | Order: `Up, Under, Left, Right, L1, R1, L3, R3, FL1, FL2, FR1, FR2, L2, R2, CRO, CIR, SQU, TRI, LeftPedal, RightPedal, PS, Sel, Sta, Camera` |
| `394` | `32` | `Sticks` (2 × 16 bytes) | `LeftStick` (16B) at `394`, `RightStick` (16B) at `410` |
| `426` | `5` | `Wheel` | `b[2]`=Range, `b[3]`=Deadzone+4, `b[4]`=Sensitive+4 |
| `431`..`1116` | `686` | Padding/Reserved | Zero-filled to 1117 bytes |

*(Note: Total serialized size in `fromModel` is padded/sliced to 1117 bytes; `DeviceInfo` starts immediately after at offset `1117` (`0x045D`) with 1-byte `currentProfileIndex` + 6-byte `deviceId`.)*

### 14-Byte Button Mapping Packet
- `b[0]`: `1` (Index)
- `b[1]`: `key_basic_flag` bitmask: `bit0`=TurboEnabled, `bit1`=DeadEnabled, `bit2`=MappingEnabled, `bit3`=LinearEnabled
- `b[2..4]`: `turbo_index`, `turbo_speed`, `qick_turbo_en`
- `b[5..6]`: `dead_rang`, `edge_dead_rang`
- `b[7]`: `map_index` (`1` when mapped)
- `b[8]`: `map_value` (`PROFILE_INDEX_*` keycode)
- `b[9..13]`: `linear_value`, `original_data1`, `target_data1`, `original_data2`, `target_data2`

### Button Keycodes (`PROFILE_INDEX_*`)
- `1`: Up, `2`: Down, `3`: Left, `4`: Right
- `5`: L1 (LB), `6`: R1 (RB), `7`: L3 (LSB), `8`: R3 (RSB)
- `9`: CRO (A), `10`: CIR (B), `11`: SQU (X), `12`: TRI (Y)
- `13`: PS (Home), `14`: Sel (Select), `15`: Sta (Start), `16`: Camera (Capture)
- `17`: FL1 (L4), `18`: FR1 (R4), `19`: L2 (LT), `20`: R2 (RT)
- `21..24`: LStick Up/Down/Left/Right
- `25..28`: RStick Up/Down/Left/Right
- `255`: `NC` (Unmapped)

---

## 4. Live Gamepad Input Report (`GamepadUsagePage 0xFF00`)
Parsed in `vt.push(deviceId, buf)`:
- `buf[1]`, `buf[2]`: Left Stick X/Y (`(val - 128) / 127` or `/ 128` for X; `(val - 127)` for Y)
- `buf[3]`, `buf[4]`: Right Stick X/Y
- `buf[5]`: Low nibble = D-Pad hat (`0`=U, `1`=UR, `2`=R, `3`=DR, `4`=D, `5`=DL, `6`=L, `7`=UL); bits `4..7` = `SQU, CRO, CIR, TRI`
- `buf[6]`: Bits `0..7` = `L1, R1, L2, R2, Share, Options, L3, R3`
- `buf[7]`: Bit `0`=Home, `1`=Camera, `3`=FL1, `4`=FR1, `5`=M
- `buf[8]`, `buf[9]`: `LeftTrigger`, `RightTrigger` (0–255)
- `buf[43..48]`: `Wheel`, `RightPedal`, `LeftPedal` (16-bit big-endian pairs)

---

## 5. Firmware Update (DFU) Architecture

There are **two** JieLi DFU paths in `resources/dfu/`:
1. **HID DFU (`upgradWoker.js` + `JL_upgradeUtility_x86.dll`):**
   - Sends `[0x0F, 0x00, 0x00, 0x3C, 0xFC]` (`EnterUpgradeMode`), then wraps JieLi RCSP/upgrade frames inside 64-byte HID packets prefixed with `[0x0F, 0x00, 0x00, 0x3C, 0xF0, 0x00, 0x00, 0x00, ...payload]`.
   - Reads `.ufw` files from `resources/dfu/packages/` (e.g., `IG01BJC01_Dv_V213_Key.ufw`, 2.4 MB).
2. **UDisk DFU (`udiskUpgradWoker.js` + `jl_firmware_upgrade_x86.dll`):**
   - Triggered via `[0x0F, 0x00, 0x00, 0x3C, 0xF2]` (`GotoUDiskMode`). The controller re-enumerates as a USB Mass Storage device (`IG01BJC01_Dv`), and firmware is flashed via vendor SCSI/UDisk commands.

### What is still needed for Android In-App Firmware Flashing
- The `.ufw` decryption/parsing and RCSP/SCSI DFU state machine are compiled inside `JL_upgradeUtility_x86.dll` (133 KB) and `jl_firmware_upgrade_x86.dll` (339 KB).
- To implement this natively in Kotlin/C++ on Android (without Windows DLLs), we need to **reverse-engineer the exported functions** (`JL_loadFirmwareData`, `JL_upgradeDeviceByHandle`, `JL_upgradeDevice`, etc.) using an x86 disassembler/decompiler (e.g., Ghidra on desktop, or `capstone`/Python PE analyzer if no Ghidra is installed here).
- Alternatively, Android's `UsbManager` supports both **USB HID** (for HID DFU) and **USB Mass Storage Bulk-Only Transport (SCSI)** (for UDisk DFU) once the packet sequence is extracted.

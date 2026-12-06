# JieLi DFU & `.ufw` Firmware Protocol Specification

Reverse-engineered from `JL_upgradeUtility_x86.dll` (133 KB) and `jl_firmware_upgrade_x86.dll` (339 KB), and verified against `extracted/resources/dfu/packages/IG01BJC01_Dv_V213_No_Key.ufw`.

---

## 1. `.ufw` Firmware Container Format

### 1.1 LFSR Scrambler (`0x100015d0` in `JL_upgradeUtility_x86.dll`)
Both `.ufw` headers/entries and `"JSUD"` HID DFU blocks use the exact same 16-bit LFSR stream cipher:

```python
def jl_crypt(data: bytes, seed: int) -> bytes:
    out = bytearray(data)
    if not out:
        return b""
    cx = seed & 0xFFFF
    out[0] ^= (cx & 0xFF)
    for i in range(1, len(out)):
        al = (cx >> 8) & 0xFF
        cl = cx & 0xFF
        bl = ((al >> 7) ^ 0x10) & 0xFF
        dl = ((((bl & 1) << 3) ^ al) << 1) | (cl >> 7)
        dl &= 0xFF
        new_cl = (((((bl & 1) << 4) ^ cl) << 1) | (bl & 1)) & 0xFF
        out[i] ^= new_cl
        cx = (dl << 8) | new_cl
    return bytes(out)
```

- **CRC-16:** Standard **CRC-16/XMODEM** (polynomial `0x1021`, initial value `0x0000`, no final XOR).
- **Seeds:**
  - `IG01BJC01_Dv_V213_No_Key.ufw`: `seed = 0xFFFF` (verified: decrypted header CRC `0xDD25` matches `crc16(hdr[2:64]) == 0xDD25`, `PID = "AC695X"`, `file_count = 13`, `file_size = 2,419,680`).
  - `"JSUD"` HID DFU 512-byte packets: `seed = 0x1011` (from `.data` at `0x100207c0`).

### 1.2 Decrypted 64-Byte `.ufw` Header
| Offset | Size | Field | Value (in `IG01BJC01_Dv_V213_No_Key.ufw`) |
|---|---|---|---|
| `0x00` | 2 | `header_crc16` | `0xDD25` (CRC-16/XMODEM of bytes `0x02..0x3F`) |
| `0x02` | 2 | `data_crc16` | `0x1688` |
| `0x04` | 4 | `file_size` | `2419680` |
| `0x08` | 2 | `file_count` | `13` |
| `0x0A` | 2 | `version` | `4` |
| `0x10` | 16 | `pid` (ASCII, null-padded) | `"AC695X"` |
| `0x20` | 4 | `vid` | `00 00 00 00` |

Followed at offset `0x40` by `file_count` × 80-byte (`0x50`) directory entries (each decrypted independently with `jl_crypt(..., seed)`), describing each firmware section's `type`, `crc16`, `offset`, `length`, and `name`.

---

## 2. HID DFU Transport (`JL_upgradeUtility_x86.dll`)

### 2.1 Outer 64-Byte HID Wrapper (`upgradWoker.js` + `0x10002030`)
Every 512-byte `"JSUD"` DFU block is split into **10 HID output reports** of 64 bytes each:
- Bytes `0..7`: `[0x0F, 0x00, 0x00, 0x3C, 0xF0, 0x00, 0x00, 0x00]`
- Bytes `8..9`: `[0x4A, 0x0A]` (`'J'`, total chunks = 10)
- Byte `10`: `chunk_index` (`1` through `10`)
- Byte `11`: `chunk_len` (`0x34` = 52 for chunks `1..9`; `0x2C` = 44 for chunk `10`)
- Bytes `12..12+chunk_len-1`: slice of the 512-byte `"JSUD"` block (`52*9 + 44 = 512` bytes)

### 2.2 Inner 512-Byte `"JSUD"` Block Format (`0x10002660` + `0x100017b0`)
Before scrambling with `jl_crypt(block, 0x1011)`:
- `0x00..0x03`: Magic `"JSUD"` (`0x4455534A` little-endian)
- `0x04..0x05`: `crc16(block[6..15])`
- `0x06..0x07`: `0x0001`
- `0x08..0x09`: `crc16(block[16 .. 16 + payload_len])`
- `0x0A..0x0B`: `payload_len` (e.g., `0x18` = 24 for control commands)
- `0x0C..0x0F`: 32-bit timestamp/nonce
- `0x10..0x11`: **Command Opcode** (little-endian `uint16`):
  - `0x00C0`: **Handshake** (`0x14..0x17` = `sdkId`, `0x18..0x27` = 16 random bytes)
  - `0x00C1`: **Query Device/FW Info** (`0x14..0x15` = `toolId`)
  - `0x00C2`: **Verify / Get Upgrade Status**
  - `0x00C5`: **Start / Erase / Metadata** (`0x14..0x17` = CRC/address, `0x18..0x1B` = length)
  - `0x00CA`: **Reset Device** (sent after flashing completes)
  - `0x00CB`: **Finalize / Check Block** (`0x14..0x17` = CRC/address, `0x18..0x1B` = length)
  - Data blocks: `0x100` (256-byte) firmware chunks sent via `0x10006270`.

### 2.3 HID DFU Sequence (`JL_upgradeDeviceByHandle` @ `0x10007290`)
1. Host sends `[0x0F, 0x00, 0x00, 0x3C, 0xFC]` (`EnterUpgradeMode`).
2. `0x00C0` Handshake -> `0x00C1` Query Device Info -> `0x00C5` Start/Erase.
3. Stream 256-byte firmware chunks (`0x10006270`), periodically checking `0x00CB` / `0x00C5`.
4. `0x00C2` Verify Complete -> `0x00CA` Reset Device.

---

## 3. UDisk (USB Mass Storage) DFU Transport (`jl_firmware_upgrade_x86.dll`)

1. Host sends `[0x0F, 0x00, 0x00, 0x3C, 0xF2]` (`GotoUDiskMode`).
2. Device re-enumerates as a USB Mass Storage device (`IG01BJC01_Dv`).
3. On Windows, `jl_firmware_upgrade_x86.dll` sends 16-byte vendor SCSI CDBs via `IOCTL_SCSI_PASS_THROUGH_DIRECT` (`0x4D014`), scrambling the 16-byte CDB with `0x10003d80` (same LFSR family).
4. **On Android:** Claim the `USB_CLASS_MASS_STORAGE` (`0x08`) interface via `UsbManager` and wrap those 16-byte SCSI CDBs in standard **USB Mass Storage Bulk-Only Transport (BOT)** CBW/CSW packets (`USBC` `0x43425355` -> data -> `USBS` `0x53425355`) using `UsbDeviceConnection.bulkTransfer()`.

# OpenShooter3 — Unofficial Companion for Shooter III (WGP13S)

> **Disclaimer:** This is an **unofficial, independent open-source project**. It is **not** affiliated with, endorsed by, or supported by Fantech, GameSir, or JieLi. All product names and trademarks belong to their respective owners.
>
> **Firmware Flashing Warning:** Flashing firmware over USB carries inherent risk. Do not disconnect the controller during an update. This software is provided **"AS IS"** without warranty of any kind.

An original, clean-room Android application (Kotlin + Jetpack Compose) built against the documented USB HID and JieLi DFU specifications for the **Shooter III (WGP13S)** gamepad (`VID 0x0284`, `PID 0x028C`).

## Features
- **USB-OTG HID Communication:** Native `UsbManager` bridge (no root required)
- **Profile Management:** Read, edit, switch, and persist the 1117-byte on-board controller profiles (`Profile 1–4`)
- **Button & Back-Paddle Remapping:** Remap face buttons, shoulders, triggers, D-pad, and `L4`/`R4` paddles
- **Stick & Trigger Configuration:** Deadzones, response curves, axis inversion, stick swap
- **Live Controller Tester & Vibration:** Real-time input monitor (both USB HID `0xFF00` and Android `InputDevice`) plus dual-motor rumble test
- **In-App Firmware Flashing:** User-supplied `.ufw` firmware flashing over HID DFU (`"JSUD"` transport) and UDisk SCSI BOT recovery mode

## Building via GitHub Actions
Push to `main` or trigger the **Android CI** workflow manually to build the debug APK on `ubuntu-latest` without needing Android Studio or local RAM/SDK resources.

## License
MIT License — see [LICENSE](LICENSE).

<p align="center">
  <img src="docs/images/logo.png" alt="OpenShooter3 Logo" width="160" />
</p>

<h1 align="center">OpenShooter3 — Open-Source Android USB Controller Companion</h1>

> **Disclaimer:** This is an **unofficial, independent open-source project**. It is **not** affiliated with, endorsed by, or supported by Fantech, GameSir, JieLi, or any other controller manufacturer. All product names and trademarks belong to their respective owners.
>
> **Firmware Flashing Warning:** Flashing firmware over USB carries inherent risk. Do not disconnect the controller during an update. This software is provided **"AS IS"** without warranty of any kind.

An original, clean-room Android application (Kotlin + Jetpack Compose) for configuring gamepads directly over **USB-OTG** without root. OpenShooter3 uses a modular `ControllerDriver` architecture with capability-driven screens and a built-in read-only USB/HID diagnostic dumper so new controllers and brands can be added one driver at a time.

## Download
Grab the latest APK from the **[GitHub Releases](https://github.com/Afnankabiro/OpenShooter3/releases)** page.

## FAQ

#### Controller won't save settings
Please make sure you're connected via USB cable and NOT the wireless dongle. You cannot configure anything when connected via wireless dongle

## Screenshots

| Home & On-Board Profiles | Read-Only USB & HID Diagnostics |
| :---: | :---: |
| ![Home & On-Board Profiles](docs/images/screen_home_profiles.jpg) | ![Read-Only USB & HID Diagnostics](docs/images/screen_usb_diagnostics.jpg) |

| Button & Paddle Mapping | Sticks, Layout & Vibration |
| :---: | :---: |
| ![Button & Paddle Mapping](docs/images/screen_mapping.jpg) | ![Sticks, Layout & Vibration](docs/images/screen_sticks_motors.jpg) |

| Gyroscope & Motion Mapping | Live Controller Tester |
| :---: | :---: |
| ![Gyroscope & Motion Mapping](docs/images/screen_motion.jpg) | ![Live Controller Tester](docs/images/screen_tester.jpg) |

## Currently Supported Controllers
- **Fantech Shooter III (WGP13S)** — Full on-board configuration (XInput / `UsagePage 0xFFF0` mode)

> **Only the Fantech Shooter III (WGP13S) is supported right now.** Other controllers connect safely in read-only diagnostic mode so you can inspect and export their USB/HID descriptors without sending vendor write commands.

## Request Support for Your Controller
Want another controller or brand added? Reach out or open a GitHub issue with:
1. Your **controller brand and exact model name**
2. Your **USB & HID Diagnostic Dump** from the app:
   - Plug the controller into your Android device via USB-OTG
   - Open **Home → USB & Input Diagnostics → Dump USB Info → Copy Log**
   - *(If your controller has multiple wired/dongle modes such as XInput, Switch, or DirectInput, please copy a dump in each mode)*
3. *(Optional)* A link to the manufacturer's official Windows configuration/setup software for that model

## Features
- **USB-OTG HID Communication:** Native Android `UsbManager` transport (no root required)
- **Modular Driver Registry:** Matches controllers by VID/PID and HID Report Descriptor `UsagePage` (`ControllerRegistry`) with per-driver capability flags
- **Profile Management & Factory Reset:** Read, edit, switch, persist, and factory-reset the 1117-byte on-board profiles (`Profile 1–4`) on Shooter III
- **Button & Paddle Mapping:** Remap face buttons, shoulders, triggers, D-pad, and `L4`/`R4` slots
- **Sticks, Triggers & Motion/Gyro:** Deadzones, quick triggers, axis inversion, response curves, and gyro activation settings
- **Live Controller Tester & Vibration:** Real-time input visualizer (USB HID + Android `InputDevice`) and dual-motor rumble test
- **In-App Firmware Flashing (Shooter III):** User-supplied `.ufw` flashing over HID DFU (`"JSUD"`) and UDisk SCSI BOT recovery mode
- **Safe Read-Only USB & HID Descriptor Dumper:** Inspects all attached USB devices, endpoints, `UsagePage`s, `ReportID`s, and passive `IN` reports without sending vendor writes

## Building via GitHub Actions
Push to `main` or trigger the **Android CI** workflow manually to run unit tests (`gradle testDebugUnitTest`) and build the debug APK (`gradle assembleDebug`) on `ubuntu-latest`.

## License
MIT License — see [LICENSE](LICENSE).

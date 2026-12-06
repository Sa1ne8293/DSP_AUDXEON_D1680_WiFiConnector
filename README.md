# D1680 DSP

A modern, standalone native Android application (Kotlin + Jetpack Compose) for controlling the **AUDXEON D1680** 6-channel car audio DSP (`ProId = 0x14`).

Built as a reliable replacement for the legacy *Car DSP Pad v3.0.4*, **D1680 DSP** fixes Wi-Fi routing issues on Android 10–14+ so you can tune your car audio over the DSP's local Wi-Fi while keeping mobile internet active.

---

## Features

- **Simultaneous Wi-Fi + Mobile Data:** Uses `ConnectivityManager.requestNetwork()` (`TRANSPORT_WIFI`, without `NET_CAPABILITY_INTERNET`) and `Network.bindSocket()` so only DSP UDP traffic routes over the no-internet DSP Wi-Fi while cellular data stays active.
- **Safe Read-First Sync:** Automatically reads the live DSP state on connect before unlocking write controls, preventing accidental overwrites of your existing tune.
- **Master & 6-Channel Controls:** Main Volume (`-60` to `+6 dB`), Master Mute, Bass/Mid/Treble tone (`-6` to `+6 dB`), and per-channel Gain (`-60` to `+15 dB`), Mute, and Phase (`0°` / `180°`) for `CH1`–`CH6`.
- **31-Band Parametric EQ & Crossovers:** Full 31-band PEQ per channel (Frequency, Gain, Q, Bypass), HPF/LPF (`20 Hz`–`22 kHz`, Butterworth / Bessel / Linkwitz up to `48 dB/Oct`), and stereo channel linking (`CH1/2`, `CH3/4`, `CH5/6`).
- **Time Alignment & Hardware Presets:** Per-channel delay (`0.00`–`10.00 ms` with `cm` display) and 6 hardware preset slots with safe Load/Save confirmation.
- **Customizable Channel Labels:** Rename channels locally (e.g., `CH1 (FR L)`, `CH3 (TW L)`) with quick-fill speaker chips.
- **JSON Export & Import (`d1680_preset_v1`):** Export, copy, import, or paste full tunings in human- and AI-readable JSON with automatic hardware-limit clamping.
- **Phone & Car Head Unit Ready:** Responsive Material 3 Dark UI tested on Android 14 phones and `1280×720` landscape Android car head units.
- **100% Local Network:** Direct UDP communication—no cloud servers, accounts, or internet access required.

---

## Compatibility

| Requirement | Supported |
| :--- | :--- |
| **DSP Hardware** | AUDXEON D1680 (`ProId = 0x14`, 6-channel) |
| **Android Version** | Android 7.0 (API 24) – Android 14 (API 34+) |
| **Architecture** | Universal APK (`armeabi-v7a` + `arm64-v8a`) |
| **Head Units** | Landscape `1280×720` Android car players (e.g., K2501) |

---

## Installation

### On an Android Phone
1. Download the latest `app-release.apk` from the **Releases** page.
2. Open the APK file on your phone (enable **Install from Unknown Sources** if prompted).
3. Tap **Install**.

### On an Android Car Head Unit
1. Copy `app-release.apk` to a USB flash drive (or transfer it via Wi-Fi/Bluetooth).
2. Plug the USB drive into your head unit and open the built-in **File Manager**.
3. Tap `app-release.apk` and select **Install**.

*(Note: If upgrading from an earlier debug build, uninstall the debug build first. Future signed release updates install directly over v1.0.0+ without uninstalling.)*

---

## Wi-Fi Connection Instructions

1. **Power on the AUDXEON D1680** (turn your car ignition to ACC/ON).
2. **Connect to the DSP Wi-Fi** in your Android Wi-Fi settings (typically named `Car DSP`).
   - On Android 10–14, if a notification says *"Connected without internet — stay connected?"*, tap **Stay connected**.
   - **Leave Mobile Data ON**—you do not need to disable it.
3. **Open `D1680 DSP`** and tap **Connect** (or **Reconnect** in the top bar).
4. Wait ~1–2 seconds for the status pill to turn **Online**. All sliders, crossovers, delays, and 31-band EQ values will populate automatically from the DSP.

---

## Technical Protocol Overview

- **Transport:** UDP (`DatagramSocket` bound to Wi-Fi `Network`)
- **DSP IP & Port:** `192.168.10.1:1030` (App listens on local UDP port `1050`)
- **Framing:** Little-Endian binary frames starting with `0x55`, verified with a 32-bit two's complement word checksum.
- **Keep-Alive:** Automatic 6-second idle ping (`FunId = 0x02`).
- **Diagnostics:** Tap the **Log** button in the top bar at any time to view live TX/RX hex packets and network binding status.

---

## Building from Source

```bash
# Run unit tests
./gradlew :app:testDebugUnitTest

# Build release APK
./gradlew :app:assembleRelease

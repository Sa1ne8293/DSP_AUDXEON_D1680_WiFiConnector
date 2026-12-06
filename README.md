# D1680 DSP — AUDXEON D1680 Wi-Fi Controller

Unofficial native Android controller (Kotlin + Jetpack Compose, Material 3 Dark Theme) for the **AUDXEON D1680 (`ProId = 0x14` / 20, 6-channel)** Car Audio DSP.

Designed for both Android phones (Android 14+ with mobile data kept active) and Android car head units (such as 1280×720 landscape K2501 units, `minSdk = 24`, `targetSdk = 34`).

## Features

- **Dual-Network Safe Wi-Fi Binding:** Requests `TRANSPORT_WIFI` without `NET_CAPABILITY_INTERNET` and binds only the UDP `DatagramSocket` (local port `1050` → DSP `192.168.10.1:1030`) via `Network.bindSocket()` so mobile internet remains active.
- **Read-Before-Write Sync:** Runs Discovery (`FunId = 3`), verifies `ProId == 0x14`, and sequentially reads Preset Flags, Main Gain, Tone Boosters, Channel Gains, HPF/LPF Crossovers, 6×31 PEQ bands, Delays, and DelayMode before unlocking write controls.
- **Main Controls:** Master Volume (`-60..+6 dB`), Master Mute, Bass/Mid/Treble (`-6..+6 dB`), Quick Presets (`1–6`), and CH1–CH6 strip with Gain, Mute, Phase (`0°`/`180°`), and customizable channel labels (`FR L`, `TW R`, `SUB`, etc.).
- **EQ & Crossover:** Per-channel HPF & LPF (Butterworth, Bessel, Linkwitz slopes), Link Pair mirroring (`CH1/2`, `CH3/4`, `CH5/6`), and 31-band Parametric EQ (`20Hz–20kHz`, `-6..+6 dB`, `Q 0.27–15.0`).
- **Presets & Time Alignment:** Load/Save device presets (`1–6`), per-channel delay (`0.00–10.00 ms` / `cm` at `340 m/s`), and human/AI-readable **JSON Tuning Export & Import** (`d1680_preset_v1`).
- **Diagnostics Sheet:** Live UDP TX/RX Hex Log with copy/clear and idle 6s Keep-Alive (`FunId = 2`).

## Building

```bash
./gradlew :app:testDebugUnitTest :app:assembleDebug
```

For signed release builds, copy `keystore.properties.example` to `keystore.properties` (gitignored) and configure your own keystore, then run:

```bash
./gradlew :app:assembleRelease
```

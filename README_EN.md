# 🛡 NearWipe

![Version](https://img.shields.io/badge/version-2.3.0-blue) ![Platform](https://img.shields.io/badge/platform-Android%209%2B-green) ![License](https://img.shields.io/badge/license-MIT-yellow) ![Price](https://img.shields.io/badge/price-FREE-success)

**[Versión en español](README.md)** · Protocol spec: [`PROTOCOLO.md`](PROTOCOLO.md) · Changelog: [`CHANGELOG.md`](CHANGELOG.md)

**NearWipe** is an **original, 100 % free** Android app (no licenses, no registration, no servers) to **securely erase nearby devices over Bluetooth LE**, with a full audit log. It speaks two protocols:

| Profile | Devices | Protocol |
|---|---|---|
| **NearWipe** (own) | Any device running the reference firmware/simulator (`tools/reference_device.py`) | ECDH P-256 + anti-MITM PIN + HKDF-SHA256 + ChaCha20-Poly1305, counter nonces (anti-replay) |
| **NeRD** (Apple Nearby Recovery) | **iPhones/iPads** in "Nearby Recovery" mode (two overlapping phones screen) | SRP-6a 3072-bit with the on-screen 6-digit code + OPACK + `NeRDCommandEACS` |

> ⚠️ **Important**: erasing is **destructive and irreversible**. Only use it on devices **you own or are explicitly authorized to erase**. On iPhones/iPads, **Activation Lock and the Apple account remain** after the wipe. Educational/research project, not affiliated with Apple.

## Features

- 📡 **Open BLE scanning** with an animated radar: compatible devices are marked 🛡, iPhones in recovery show 🍎.
- 🔐 **Real security**: pairing PIN (MITM mitigation), counter nonces, AEAD; on NeRD the device profile is **re-audited right before** sending the erase (unlike commercial tools that ignore the device flags).
- 🧱 **BLE robustness**: GATT op queue, MTU-based fragmentation/reassembly, status-133 retry, auto-reconnect (3 attempts), clear timeouts.
- 🧭 **Guided UX**: step-by-step permission screens, protocol step timeline, two-step erase confirmation (type ERASE), built-in help (EN/ES).
- 📋 **Audit**: persistent log (Room), erase history screen, **CSV export**.
- 🔍 **Diagnostics mode**: raw GATT log (MTU, services, TX/RX frames, status codes).
- 🆓 **Free forever**: no activation, no serial, no "registration code".

## Install

Grab the APK from **[Releases](../../releases)** (`nearwipe-vX.Y.Z-release.apk`), copy it to your phone and open it (Android 9+). Emulators won't work: BLE needs a **physical** device.

## Quick start

**Reference device (NearWipe protocol):** on a Bluetooth-capable computer run
`pip install bleak cryptography && python3 tools/reference_device.py`
→ it advertises **NW-Ref** and prints a **PIN**. In the app: **Scan** → tap NW-Ref → enter the PIN → **Ready** → **ERASE DEVICE** → confirm by typing `ERASE`.

**iPhone/iPad in recovery (NeRD protocol):** put the iPhone into Nearby Recovery (lock screen **"Erase iPhone"** with Airplane Mode ON, or from the classic recovery screen press the side button ~10 times until **two overlapping phones** appear). In the app: **Scan** → tap the **🍎** device → type the **6-digit code** shown on the iPhone → **Ready** → **ERASE DEVICE** → confirm.

## Build from source

Requires **JDK 17**, **Android SDK** (platform 34, build-tools 34.0.0), **Gradle 8.9**:

```bash
gradle :app:assembleDebug        # debug APK (no keystore needed)
gradle :app:testDebugUnitTest    # 16 crypto tests
# release: create your keystore first (see README.md in Spanish for the keytool command)
```

CI: [`.github/workflows/build.yml`](.github/workflows/build.yml) builds and tests on every push and uploads the APK artifact.

## Technical docs

- **[PROTOCOLO.md](PROTOCOLO.md)** — full spec: frames, handshake, keys, commands and the NeRD annex (UUIDs, PSM, SRP, OPACK, EACS).
- **[CHANGELOG.md](CHANGELOG.md)**.

## Contributing

See [`CONTRIBUTING.md`](CONTRIBUTING.md). Wanted: more languages, testing on more iPhone/iPad models, reference-simulator improvements, F-Droid.

## Security

Report vulnerabilities per [`SECURITY.md`](SECURITY.md) (no public issues for security bugs).

## License & legal

[MIT](LICENSE) with an additional notice: this tool is meant for devices you own or are authorized to erase; authors are not liable for misuse or data loss. Not affiliated with Apple.

## Credits

- Open-source research that documented and hardware-verified the NeRD protocol: **[rhcp011235/erase-tool](https://github.com/rhcp011235/erase-tool)** — our Kotlin implementation is original, written from that public spec (the upstream repo ships no license, so no code was copied).
- SRP-6a formulas from public standard **RFC 5054**.
- Android/AOSP and Jetpack Compose communities.

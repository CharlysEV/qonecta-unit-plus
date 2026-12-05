# Qonecta Unit CORE (`v1.1.0-core`) · Illustrated User Manual

**Languages:** [Español](MANUAL.md) · **English** · [Deutsch](MANUAL.de.md) · [Italiano](MANUAL.it.md) · [Português](MANUAL.pt.md)

Step-by-step visual guide with real screenshots for **Qonecta Unit CORE** (`v1.1.0-core`), developed by **[CharlysEV](https://github.com/CharlysEV)**.

- 🌐 **Official portal & downloads:** [https://qonecta.app](https://qonecta.app)
- 🚗 **Local Vivaldi installer (`/go`):** [https://qonecta.app/go?lang=en](https://qonecta.app/go?lang=en)
- 📖 **Online illustrated manual / PDF:** [Web manual](https://qonecta.app/manual?lang=en) · [CORE PDF](docs/Manual_Qonecta_Unit_CORE_v1.1.0.pdf) · [Unit+ Extended Manual](docs/MANUAL_INSTALLATION_QONECTA_UNIT_C10.en.md)

> [!IMPORTANT]
> **CORE Edition — Pure Android Auto & Apple CarPlay:**
> Built exclusively for native **Android Auto** and **Apple CarPlay** projection with rock-solid stability. **Zero microphone permissions (`RECORD_AUDIO` removed)**, no background boot daemons, and no OEM telemetry polling.

> [!WARNING]
> Always complete initial installation and pairing **while parked in `P`**.

---

## 1. Official Download from Qonecta Hub (PC or Phone)

1. Open **[https://qonecta.app](https://qonecta.app)** on your computer or phone.
2. Under **Qonecta Unit CORE**, download the official signed `QonectaUnit_1.1.0-core.apk`.
3. Copy it to the root of a `FAT32` or `exFAT` **USB flash drive**.

![Qonecta Hub official portal](docs/capturas/opt/hub_home.jpg)

---

## 2. First-Time Car Installation (Vivaldi + `/go` + USB)

1. Plug the USB stick into your car's center-console **data USB port** (not charge-only) and wait 3–5 seconds.
2. Open **Vivaldi** on the car display and visit **`qonecta.app/go`**.
3. Tap the large **«Open File Explorer»** box to launch Android's built-in file manager (`DocumentsUI`) **100% locally**.
4. Tap **`☰`** top-left, choose your USB stick, and tap the expand **`⤢`** icon next to `QonectaUnit_1.1.0-core.apk` *(do not tap the filename text)*.
5. Enable *«Allow from this source»* if prompted and tap **Install**. On first launch, grant **Bluetooth / Nearby Devices** and **Location** (required by Android for 5 GHz Wi-Fi Direct).

![Vivaldi /go local installer page](docs/capturas/opt/hub_go_vivaldi.jpg)

---

## 3. Unified Cockpit Home · Android Auto (5 GHz, Hotspot, or USB)

- The top header displays live **`BT · Wi-Fi · USB`** status and a 1-tap **«Car Bar: ON / OFF»** button synchronized across Android Auto and CarPlay.
- **Non-DFS 5 GHz Wi-Fi Direct (recommended):** pair your phone via Bluetooth with the car, keep car Wi-Fi ON, pick **Wi-Fi Direct 5 GHz**, and tap your phone in the bottom dock. The app remembers the last clean 5 GHz channel (`UNII-1 / UNII-3`) and includes a 1-tap **«↻ Restart 5 GHz»** recovery button.
- **USB Cable:** plug a data cable into the car's data USB port for wired projection + charging.

![Unified Cockpit Home - Android Auto](docs/capturas/opt/core_01_home_aa.jpg)

> [!TIP]
> If your phone drops wireless Android Auto, disable *«Switch to mobile data automatically»* or *«Network acceleration»* in your phone's Wi-Fi settings.

---

## 4. Connect Apple CarPlay (Wireless 5 GHz or USB Cable)

1. Switch to **«Apple CarPlay»** in the top switcher (same clean layout and synced controls).
2. **Wireless:** pair your iPhone via Bluetooth with the car, keep Wi-Fi & Bluetooth ON, tap your iPhone in the dock, and accept **«Use CarPlay»**.
3. **USB Cable:** plug your iPhone into the data USB port, unlock it, tap **Trust**, and accept Android's strictly local USB VPN tunnel prompt (zero internet traffic). Swipe down with **3 fingers** inside CarPlay anytime for quick settings.

![Unified Cockpit Home - Apple CarPlay](docs/capturas/opt/core_02_home_carplay.jpg)

---

## 5. Qonecta Settings (Auto-Saving 2-Pane UI)

### Essentials & 5 GHz Connection
Control car bar visibility, automatic sunrise/sunset Day/Night mode, RHD layout, language, transport mode, and 1-tap 5 GHz restart.

![Settings - Essentials](docs/capturas/opt/core_03_settings_essentials.jpg)

![Settings - Connection](docs/capturas/opt/core_04_settings_connection.jpg)

### Display, Video & Visual DPI Picker
Tune Auto resolution, **60 FPS**, H.264/H.265 codec, Texture renderer, and live **DPI icon scaling** (`S · M · L · XL` or slider; **200 DPI** recommended on Leapmotor C10).

![Settings - Display & Video](docs/capturas/opt/core_05_settings_display.jpg)

![Visual DPI Picker](docs/capturas/opt/core_06_settings_dpi.jpg)

### Audio, Private Diagnostics & About
Manage smart audio focus without `RECORD_AUDIO`, steering-wheel keymap, redacted diagnostic log export to `Downloads/QonectaUnit/`, JSON backup, and direct support QR codes.

![Settings - Audio & Controls](docs/capturas/opt/core_07_settings_audio.jpg)

![Settings - Advanced & Diagnostics](docs/capturas/opt/core_08_settings_advanced.jpg)

![Settings - About & Support](docs/capturas/opt/core_09_settings_about.jpg)

---

## 6. Troubleshooting & Private Support

- If you previously used **Qonecta+** or **HeadQLink** on your phone, turn off its auto-connect so both apps do not compete for Android Auto.
- Export redacted diagnostic logs in *Settings → Advanced & Diagnostics* (`Downloads/QonectaUnit/`) and upload them privately on **[Qonecta Hub](https://qonecta.app)** (Forum & Bugs — visible only to you and the developer).

---

## 💙 Support the Project

- 💙 **PayPal:** [https://www.paypal.me/CharlysEV](https://www.paypal.me/CharlysEV)
- 🌐 **Official Portal:** [https://qonecta.app](https://qonecta.app)
- 🐙 **GitHub:** [https://github.com/CharlysEV/qonecta-unit-core](https://github.com/CharlysEV/qonecta-unit-core)
---

## ⚠️ Legal Disclaimer & Experimental Use

**Qonecta** (Qonecta Unit CORE, Qonecta Unit+ Extended, Qonecta Companion, and Qonecta+) is an **independent, free, open-source, experimental community project**.

- **No official affiliation:** this project is **NOT affiliated with, sponsored, authorized, or endorsed in any way by Leapmotor, Stellantis, Google, or Apple**. All trademarks belong to their respective owners.
- **Use at your own risk:** this software is provided "AS IS" without warranty of any kind. Neither the author nor contributors accept any liability for any damage, malfunction, warranty impact, or direct/indirect loss arising from its installation or use. Every user installs and uses it voluntarily at their own discretion and sole risk, always obeying traffic laws.

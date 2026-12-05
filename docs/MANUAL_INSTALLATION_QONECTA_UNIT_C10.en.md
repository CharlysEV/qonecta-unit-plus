# 🚗📱 Illustrated Step-by-Step Manual · Qonecta Unit+ Extended & Qonecta Companion

<p align="center">
  <a href="MANUAL_INSTALACION_QONECTA_UNIT_C10.md">🇪🇸 Español</a> ·
  🇬🇧 <b>English</b> ·
  <a href="INSTALLATIONSANLEITUNG_QONECTA_UNIT_C10.de.md">🇩🇪 Deutsch</a> ·
  <a href="MANUALE_INSTALLAZIONE_QONECTA_UNIT_C10.it.md">🇮🇹 Italiano</a> ·
  <a href="MANUAL_INSTALACAO_QONECTA_UNIT_C10.pt.md">🇵🇹 Português</a>
</p>

Complete visual guide with **17 real screenshots** for installing, customizing, and pairing **Qonecta Unit+ Extended** (on the **Leapmotor C10** display) and **Qonecta Companion** (on your **Android phone**), created by **[CharlysEV](https://github.com/CharlysEV)**.

- 🌐 **Official portal:** [https://qonecta.app](https://qonecta.app)
- 🚗 **Local Vivaldi installer (`/go`):** [https://qonecta.app/go?lang=en](https://qonecta.app/go?lang=en)
- 📖 **Online illustrated manual / PDF:** [Web Manual (Unit+ Extended)](https://qonecta.app/manual?lang=en&edition=extended) · [Unit+ Extended PDF](Manual_Qonecta_Unit_Plus_Extended.pdf) · [CORE v1.1.0 PDF](Manual_Qonecta_Unit_CORE_v1.1.0.pdf)

> [!WARNING]
> **Safety first:** Always perform initial installation and pairing with the vehicle parked in **`P`**.

---

## 1. Home Screen & First-Time Car Installation (Vivaldi + `/go` + USB)

1. Download the official APK from **[Qonecta Hub](https://qonecta.app)** on your PC or phone and copy it to the root of a `FAT32`/`exFAT` USB stick.
2. Plug the USB stick into the center-console **data USB port**, open **Vivaldi** in the car, and go to **`qonecta.app/go`**.
3. Tap **«Open File Explorer»** (100% local), open **`☰`** → your USB drive, and tap the expand **`⤢`** icon next to the `.APK` *(do not tap the filename text)*.
4. Enable *«Allow from this source»* if prompted and tap **Install**. Launch Android Auto, Apple CarPlay, or tap the green **«Car»** button for the full Unit+ cockpit.

![Qonecta Unit+ Extended Home](capturas/opt/ext_01_home.jpg)

![Vivaldi /go local installer](capturas/opt/hub_go_vivaldi.jpg)

---

## 2. Car › Status · 28 Read-Only Green Probes

Live battery ring (`% SoC` & real `kWh`), range, charging status, active gear, tri-zone HVAC + AC ON/OFF, humidity, and drive/regen/steering modes — 100% read-only via AutoSDK + IMU/barometer, optionally enriched via Companion's Leapmotor Cloud sync (doors, trunk, TPMS, odometer).

![Car Status with 28 read-only probes](capturas/opt/ext_02_car_status.jpg)

---

## 3. Car › Real EV Route Planner + Floating EV Pill over Android Auto

- Always opens **clean at your real GPS location** *(zero hardcoded demo routes)* and remembers recent destinations.
- Type any city, address, coordinates, or Google Maps link — or share directly from Google Maps on your phone via **Qonecta Companion**. Automatically uses mobile data through Companion if the car has no SIM.
- Calculates real C10 elevation energy, destination weather, live traffic, and optimal fast-charging stop with estimated arrival `%`. Tap **«Send to Google Maps (AA)»** while the **floating EV overlay pill** stays painted over Android Auto.

![Clean idle EV Route screen](capturas/opt/ext_03_car_route_idle.jpg)

![Calculated EV route with elevation profile and charging stop](capturas/opt/ext_04_car_route_live.jpg)

---

## 4. Drive, Trips, Charges, Instruments & Efficiency

![Car Drive live telemetry](capturas/opt/ext_05_car_drive.jpg)

![Car Trips 14-day history](capturas/opt/ext_06_car_trips.jpg)

![Car Charges real DC/AC curve](capturas/opt/ext_07_car_charges.jpg)

![Car Instruments IMU G-Force & barometer](capturas/opt/ext_08_car_instruments.jpg)

![Car Efficiency breakdown and CO2 avoided](capturas/opt/ext_09_car_efficiency.jpg)

---

## 5. Internet Radio, EV Guide (Dynamic Tariffs + Traffic) & Home Assistant

![Internet Radio multi-country](capturas/opt/ext_10_radio.jpg)

![EV Guide electricity tariffs, chargers, weather & traffic](capturas/opt/ext_11_guide_pvpc.jpg)

![Home Assistant automotive touch tiles](capturas/opt/ext_12_home_ha.jpg)

---

## 6. Customize Sidebar Tabs & Custom Rail Color

In **Settings › Sidebar**, toggle any section and choose from **10 sidebar colors** or tap **«🎨 #Hex»** for any custom hex background + active highlight accent.

![Custom sidebar rail color and highlight accent](capturas/opt/ext_13_settings_rail_color.jpg)

---

## 7. Qonecta Companion Bridge · PIN + QR Pairing, Routes, Data & OTA

1. Open **Settings › Connection** in the car, enable the opt-in **«📱 Qonecta Companion Bridge»**, and tap **«PIN / QR»**.
2. Enter the **6-digit PIN** (or scan/paste the QR) in Qonecta Companion on your Android phone for persistent **5 GHz Wi-Fi Direct (`TCP :5299`)** with automatic Bluetooth fallback.
3. Unlocks sending car routes to Google Maps (AA), sharing phone locations to the C10, internet data proxy without car SIM, couch config sync, trip/charge sync, and 1-tap safe OTA APK updates.

![Settings Connection Companion opt-in switch](capturas/opt/ext_14_settings_companion.jpg)

![Cockpit 6-digit PIN + QR pairing modal](capturas/opt/ext_15_companion_pin_qr.jpg)

---

## 8. Display & Car (Floating EV Overlay) + Services & Sensor Probe

![Settings Display & Car with Floating EV Overlay toggle](capturas/opt/ext_16_settings_display_overlay.jpg)

![Settings Services, Car Files & Read-Only Sensor Probe](capturas/opt/ext_17_settings_services.jpg)

---

## 💙 Support the Project (`by CharlysEV`)

- 💙 **PayPal:** [https://www.paypal.me/CharlysEV](https://www.paypal.me/CharlysEV)
- ☕ **Ko-fi:** [https://ko-fi.com/charlysev](https://ko-fi.com/charlysev)
- 🌐 **Official Portal:** [https://qonecta.app](https://qonecta.app)
- 🐙 **GitHub:** [https://github.com/CharlysEV](https://github.com/CharlysEV)
---

## ⚠️ Legal Disclaimer & Experimental Use

**Qonecta** (Qonecta Unit CORE, Qonecta Unit+ Extended, Qonecta Companion, and Qonecta+) is an **independent, free, open-source, experimental community project**.

- **No official affiliation:** this project is **NOT affiliated with, sponsored, authorized, or endorsed in any way by Leapmotor, Stellantis, Google, or Apple**. All trademarks belong to their respective owners.
- **Use at your own risk:** this software is provided "AS IS" without warranty of any kind. Neither the author nor contributors accept any liability for any damage, malfunction, warranty impact, or direct/indirect loss arising from its installation or use. Every user installs and uses it voluntarily at their own discretion and sole risk, always obeying traffic laws.

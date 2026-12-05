# Qonecta Unit CORE (`v1.1.0-core`) · Illustriertes Benutzerhandbuch

**Sprachen:** [Español](MANUAL.md) · [English](MANUAL.en.md) · **Deutsch** · [Italiano](MANUAL.it.md) · [Português](MANUAL.pt.md)

Schritt-für-Schritt-Anleitung mit echten Screenshots für **Qonecta Unit CORE** (`v1.1.0-core`) von **[CharlysEV](https://github.com/CharlysEV)**.

- 🌐 **Offizielles Portal & Downloads:** [https://qonecta.app](https://qonecta.app)
- 🚗 **Lokaler Vivaldi-Installer (`/go`):** [https://qonecta.app/go?lang=de](https://qonecta.app/go?lang=de)
- 📖 **Online-Handbuch / PDF:** [Web-Handbuch](https://qonecta.app/manual?lang=de) · [CORE PDF](docs/Manual_Qonecta_Unit_CORE_v1.1.0.pdf) · [Unit+ Extended Handbuch](docs/INSTALLATIONSANLEITUNG_QONECTA_UNIT_C10.de.md)

> [!IMPORTANT]
> **CORE-Edition — Nur Android Auto & Apple CarPlay:**
> Native Projektion mit maximaler Stabilität, **ohne Mikrofonberechtigung (`RECORD_AUDIO` entfernt)** und ohne Hintergrunddienste beim Systemstart.

---

## 1. Offizieller Download über Qonecta Hub & Installation via Vivaldi (`/go`)

1. Lade `QonectaUnit_1.1.0-core.apk` auf **[https://qonecta.app](https://qonecta.app)** herunter und kopiere sie auf einen `FAT32`/`exFAT`-USB-Stick.
2. Stecke den USB-Stick in den **Daten-USB-Port** der Mittelkonsole, öffne **Vivaldi** im Auto und gehe auf **`qonecta.app/go`**.
3. Tippe auf **«Dateimanager öffnen»** (100 % lokal), wähle über **`☰`** deinen USB-Stick und tippe auf das Erweitern-Symbol **`⤢`** neben der `.APK` *(nicht auf den Dateinamen)* zum Installieren.

![Qonecta Hub Portal](docs/capturas/opt/hub_home.jpg)

![Vivaldi /go Dateimanager](docs/capturas/opt/hub_go_vivaldi.jpg)

---

## 2. Android Auto & Apple CarPlay verbinden (5 GHz ohne DFS oder USB)

- **Android Auto:** Kopple dein Smartphone per Bluetooth mit dem Auto, lasse WLAN aktiv, wähle **Wi-Fi Direct 5 GHz** und tippe unten auf dein gekoppeltes Smartphone (oder schließe ein Daten-USB-Kabel an). Bei Bedarf hilft **«↻ 5 GHz neu starten»**.
- **Apple CarPlay:** Schalte oben auf **Apple CarPlay** um, tippe auf dein iPhone (kabellos) oder verbinde es per USB-Datenkabel (lokaler USB-VPN-Tunnel bestätigen; mit **3 Fingern nach unten wischen** für Schnell-Einstellungen).

![Startseite Android Auto v1.1.0-core](docs/capturas/opt/core_01_home_aa.jpg)

![Startseite Apple CarPlay v1.1.0-core](docs/capturas/opt/core_02_home_carplay.jpg)

---

## 3. Einstellungen, Visueller DPI-Regler, Audio & Diagnose

Alle Änderungen speichern automatisch: Autoleisten, Tag/Nacht-Automatik, 5-GHz-Steuerung, 60 FPS, visueller DPI-Regler (**200 DPI** empfohlen für Leapmotor C10), Audiofokus ohne Mikrofonzugriff und privater Diagnose-Export nach `Downloads/QonectaUnit/`.

![Einstellungen Basis](docs/capturas/opt/core_03_settings_essentials.jpg)

![Einstellungen Verbindung](docs/capturas/opt/core_04_settings_connection.jpg)

![Einstellungen Anzeige und Video](docs/capturas/opt/core_05_settings_display.jpg)

![Visueller DPI-Regler](docs/capturas/opt/core_06_settings_dpi.jpg)

![Audio und Steuerung](docs/capturas/opt/core_07_settings_audio.jpg)

![Erweitert und Diagnose](docs/capturas/opt/core_08_settings_advanced.jpg)

![Über und Unterstützung](docs/capturas/opt/core_09_settings_about.jpg)

---

## 💙 Projekt unterstützen

- 💙 **PayPal:** [https://www.paypal.me/CharlysEV](https://www.paypal.me/CharlysEV)
- 🌐 **Offizielles Portal:** [https://qonecta.app](https://qonecta.app)
- 🐙 **GitHub:** [https://github.com/CharlysEV/qonecta-unit-core](https://github.com/CharlysEV/qonecta-unit-core)
---

## ⚠️ Rechtlicher Hinweis & Haftungsausschluss

**Qonecta** (Qonecta Unit CORE, Qonecta Unit+ Extended, Qonecta Companion und Qonecta+) ist ein **unabhängiges, kostenloses, experimentelles Open-Source-Community-Projekt**.

- **Keine offizielle Verbindung:** Dieses Projekt steht in **keinerlei Verbindung zu Leapmotor, Stellantis, Google oder Apple** und wird von diesen weder unterstützt noch autorisiert. Alle genannten Marken gehören ihren jeweiligen Eigentümern.
- **Nutzung auf eigenes Risiko:** Die Software wird „wie besehen“ (*AS IS*) ohne jede Garantie bereitgestellt. Autor und Mitwirkende übernehmen keinerlei Haftung für Schäden, Fehlfunktionen, Garantieverluste oder sonstige Folgen durch Installation oder Nutzung. Jeder Nutzer handelt eigenverantwortlich und auf eigenes Risiko.

# 🚗📱 Manuale Illustrato Passo Passo · Qonecta Unit+ Extended & Qonecta Companion

<p align="center">
  <a href="MANUAL_INSTALACION_QONECTA_UNIT_C10.md">🇪🇸 Español</a> ·
  <a href="MANUAL_INSTALLATION_QONECTA_UNIT_C10.en.md">🇬🇧 English</a> ·
  <a href="INSTALLATIONSANLEITUNG_QONECTA_UNIT_C10.de.md">🇩🇪 Deutsch</a> ·
  🇮🇹 <b>Italiano</b> ·
  <a href="MANUAL_INSTALACAO_QONECTA_UNIT_C10.pt.md">🇵🇹 Português</a>
</p>

Guida visiva completa con **17 schermate reali** per installare, personalizzare e abbinare **Qonecta Unit+ Extended** (schermo del **Leapmotor C10**) e **Qonecta Companion** (**smartphone Android**), creata da **[CharlysEV](https://github.com/CharlysEV)**.

- 🌐 **Portale ufficiale:** [https://qonecta.app](https://qonecta.app)
- 🚗 **Installer locale Vivaldi (`/go`):** [https://qonecta.app/go?lang=it](https://qonecta.app/go?lang=it)
- 📖 **Manuale web illustrato / PDF:** [Manuale web Unit+ Extended](https://qonecta.app/manual?lang=it&edition=extended) · [PDF Unit+ Extended](Manual_Qonecta_Unit_Plus_Extended.pdf) · [PDF CORE v1.1.0](Manual_Qonecta_Unit_CORE_v1.1.0.pdf)

> [!WARNING]
> **Sicurezza prima di tutto:** Effettua sempre la prima installazione e l'abbinamento con il veicolo parcheggiato in **`P`**.

---

## 1. Schermata Home e Prima Installazione (Vivaldi + `/go` + USB)

1. Scarica l'APK ufficiale da **[Qonecta Hub](https://qonecta.app)** e copialo su una chiavetta USB `FAT32`/`exFAT`.
2. Inserisci la chiavetta nella **porta USB dati**, apri **Vivaldi** in auto e vai su **`qonecta.app/go`**.
3. Tocca **«Apri Gestore File»** (100% locale), apri **`☰`** → chiavetta USB e tocca **`⤢`** accanto all'`.APK` *(non il testo del nome)* per installare.

![Home Qonecta Unit+ Extended](capturas/opt/ext_01_home.jpg)

![Pagina /go per Vivaldi](capturas/opt/hub_go_vivaldi.jpg)

---

## 2. Auto › Stato · 28 Sonde Verdi in Sola Lettura

Batteria in tempo reale (`% SoC` e `kWh`), autonomia, ricarica, clima tri-zona + AC e modalità di guida — 100% in sola lettura tramite AutoSDK + sensori IMU/barometro.

![Stato Auto 28 sonde verdi](capturas/opt/ext_02_car_status.jpg)

---

## 3. Percorso EV Reale + Banner Flottante sopra Android Auto

- Si apre sempre pulito sulla tua posizione reale *(nessun percorso demo preimpostato)*, calcola dislivello, meteo, traffico e sosta di ricarica con `%` stimata all'arrivo.
- Tocca **«Invia a Google Maps (AA)»** mantenendo il banner EV flottante sempre visibile sopra Android Auto.

![Percorso pulito senza rotte demo](capturas/opt/ext_03_car_route_idle.jpg)

![Percorso EV calcolato con profilo altimetrico e sosta](capturas/opt/ext_04_car_route_live.jpg)

---

## 4. Guida, Viaggi, Ricariche, Strumenti ed Efficienza

![Guida live](capturas/opt/ext_05_car_drive.jpg)

![Storico Viaggi 14 giorni](capturas/opt/ext_06_car_trips.jpg)

![Curva reale di ricarica DC/AC](capturas/opt/ext_07_car_charges.jpg)

![Strumenti IMU Forze G e barometro](capturas/opt/ext_08_car_instruments.jpg)

![Efficienza energetica e CO2](capturas/opt/ext_09_car_efficiency.jpg)

---

## 5. Radio Internet, Guida EV e Casa (Home Assistant)

![Radio Internet](capturas/opt/ext_10_radio.jpg)

![Guida EV prezzi luce e traffico](capturas/opt/ext_11_guide_pvpc.jpg)

![Casa Home Assistant](capturas/opt/ext_12_home_ha.jpg)

---

## 6. Colore della Barra Laterale Personalizzabile

In **Impostazioni › Barra laterale** scegli tra **10 colori** oppure inserisci qualsiasi codice **`🎨 #Hex`** con colore di evidenziazione personalizzato.

![Personalizzazione colore barra laterale](capturas/opt/ext_13_settings_rail_color.jpg)

---

## 7. Ponte Qonecta Companion · PIN + QR, Percorsi, Dati e OTA

Attiva **«📱 Ponte Qonecta Companion»** in **Impostazioni › Connessione**, tocca **«PIN / QR»** e abbina il telefono tramite PIN a 6 cifre o QR (Wi-Fi Direct 5 GHz `TCP :5299` + fallback Bluetooth).

![Impostazioni Connessione ponte Companion](capturas/opt/ext_14_settings_companion.jpg)

![Abbinamento PIN + QR Cockpit](capturas/opt/ext_15_companion_pin_qr.jpg)

---

## 8. Schermo e Auto (Banner EV) + Servizi e Sonda Sensori

![Schermo e Auto con interruttore Banner EV](capturas/opt/ext_16_settings_display_overlay.jpg)

![Servizi e Sonda sensori](capturas/opt/ext_17_settings_services.jpg)

---

## 💙 Supporta il progetto (`di CharlysEV`)

- 💙 **PayPal:** [https://www.paypal.me/CharlysEV](https://www.paypal.me/CharlysEV)
- ☕ **Ko-fi:** [https://ko-fi.com/charlysev](https://ko-fi.com/charlysev)
- 🌐 **Portale ufficiale:** [https://qonecta.app](https://qonecta.app)
- 🐙 **GitHub:** [https://github.com/CharlysEV](https://github.com/CharlysEV)
---

## ⚠️ Avviso legale ed esclusione di responsabilità

**Qonecta** (Qonecta Unit CORE, Qonecta Unit+ Extended, Qonecta Companion e Qonecta+) è un progetto comunitario **indipendente, gratuito, open-source e sperimentale**.

- **Nessuna affiliazione ufficiale:** questo progetto **NON è affiliato, sponsorizzato, autorizzato né approvato da Leapmotor, Stellantis, Google o Apple**. Tutti i marchi appartengono ai rispettivi proprietari.
- **Uso a proprio rischio:** il software è fornito «così com'è» (*AS IS*) senza alcuna garanzia. L'autore e i collaboratori non si assumono alcuna responsabilità per danni, malfunzionamenti o perdita di garanzia derivanti dall'installazione o dall'uso. Ogni utente agisce liberamente sotto la propria esclusiva responsabilità.

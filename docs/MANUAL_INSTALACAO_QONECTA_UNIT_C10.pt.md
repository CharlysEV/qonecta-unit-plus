# 🚗📱 Manual Ilustrado Passo a Passo · Qonecta Unit+ Extended & Qonecta Companion

<p align="center">
  <a href="MANUAL_INSTALACION_QONECTA_UNIT_C10.md">🇪🇸 Español</a> ·
  <a href="MANUAL_INSTALLATION_QONECTA_UNIT_C10.en.md">🇬🇧 English</a> ·
  <a href="INSTALLATIONSANLEITUNG_QONECTA_UNIT_C10.de.md">🇩🇪 Deutsch</a> ·
  <a href="MANUALE_INSTALLAZIONE_QONECTA_UNIT_C10.it.md">🇮🇹 Italiano</a> ·
  🇵🇹 <b>Português</b>
</p>

Guia visual completo com **17 capturas reais** para instalar, personalizar e emparelhar o **Qonecta Unit+ Extended** (ecrã do **Leapmotor C10**) e o **Qonecta Companion** (**telemóvel Android**), criados por **[CharlysEV](https://github.com/CharlysEV)**.

- 🌐 **Portal oficial:** [https://qonecta.app](https://qonecta.app)
- 🚗 **Instalador local Vivaldi (`/go`):** [https://qonecta.app/go?lang=pt](https://qonecta.app/go?lang=pt)
- 📖 **Manual web ilustrado / PDF:** [Manual web Unit+ Extended](https://qonecta.app/manual?lang=pt&edition=extended) · [PDF Unit+ Extended](Manual_Qonecta_Unit_Plus_Extended.pdf) · [PDF CORE v1.1.0](Manual_Qonecta_Unit_CORE_v1.1.0.pdf)

> [!WARNING]
> **Segurança em primeiro lugar:** Faz sempre a instalação inicial e o emparelhamento com o veículo estacionado em **`P`**.

---

## 1. Ecrã Principal e Primeira Instalação (Vivaldi + `/go` + USB)

1. Transfere o `.APK` oficial em **[Qonecta Hub](https://qonecta.app)** e copia para uma pen USB `FAT32`/`exFAT`.
2. Liga a pen na **porta USB de dados**, abre o **Vivaldi** no carro e entra em **`qonecta.app/go`**.
3. Toca em **«Abrir Explorador de Ficheiros»** (100% local), abre **`☰`** → pen USB e toca no ícone **`⤢`** junto ao `.APK` *(não toques no texto do nome)* para instalar.

![Ecrã principal Qonecta Unit+ Extended](capturas/opt/ext_01_home.jpg)

![Página /go no Vivaldi](capturas/opt/hub_go_vivaldi.jpg)

---

## 2. Carro › Estado · 28 Sondas Verdes Só de Leitura

Bateria em tempo real (`% SoC` e `kWh`), autonomia, estado de carregamento, climatização tri-zona + AC e modos de condução — 100% só de leitura via AutoSDK + sensores IMU/barómetro.

![Estado do Carro com 28 sondas verdes](capturas/opt/ext_02_car_status.jpg)

---

## 3. Rota EV Real + Cartão Flutuante sobre Android Auto

- Abre sempre limpa na tua posição real *(sem rotas demo predefinidas)*, calcula desnível, clima, trânsito e paragem de carregamento rápida com `%` estimada à chegada.
- Toca em **«Enviar para Google Maps (AA)»** mantendo o cartão flutuante EV visível sobre o Android Auto.

![Rota limpa sem rotas demo](capturas/opt/ext_03_car_route_idle.jpg)

![Rota EV calculada com perfil altimétrico e paragem](capturas/opt/ext_04_car_route_live.jpg)

---

## 4. Condução, Viagens, Carregamentos, Instrumentos e Eficiência

![Condução ao vivo](capturas/opt/ext_05_car_drive.jpg)

![Histórico de Viagens 14 dias](capturas/opt/ext_06_car_trips.jpg)

![Curva real de carregamento CC/CA](capturas/opt/ext_07_car_charges.jpg)

![Instrumentos IMU Forças G e barómetro](capturas/opt/ext_08_car_instruments.jpg)

![Eficiência energética e CO2](capturas/opt/ext_09_car_efficiency.jpg)

---

## 5. Rádio Internet, Guia EV e Casa (Home Assistant)

![Rádio Internet multipaís](capturas/opt/ext_10_radio.jpg)

![Guia EV tarifas horárias, carregadores e trânsito](capturas/opt/ext_11_guide_pvpc.jpg)

![Casa Home Assistant](capturas/opt/ext_12_home_ha.jpg)

---

## 6. Cor da Barra Lateral Personalizável

Em **Definições › Barra lateral** escolhe entre **10 cores** ou introduz qualquer código **`🎨 #Hex`** personalizado com cor de destaque ajustável.

![Personalização de cor da barra lateral](capturas/opt/ext_13_settings_rail_color.jpg)

---

## 7. Ponte Qonecta Companion · PIN + QR, Rotas, Dados e OTA

Ativa **«📱 Ponte Qonecta Companion»** em **Definições › Ligação**, toca em **«PIN / QR»** e emparelha o telemóvel Android com o PIN de 6 dígitos ou código QR (Wi-Fi Direct 5 GHz `TCP :5299` + Bluetooth automático).

![Definições Ligação ponte Companion](capturas/opt/ext_14_settings_companion.jpg)

![Emparelhamento Cockpit PIN + QR](capturas/opt/ext_15_companion_pin_qr.jpg)

---

## 8. Ecrã e Carro (Cartão Flutuante EV) + Serviços e Sonda de Sensores

![Ecrã e Carro com interruptor de Cartão Flutuante EV](capturas/opt/ext_16_settings_display_overlay.jpg)

![Serviços e Sonda de sensores](capturas/opt/ext_17_settings_services.jpg)

---

## 💙 Apoiar o projeto (`por CharlysEV`)

- 💙 **PayPal:** [https://www.paypal.me/CharlysEV](https://www.paypal.me/CharlysEV)
- ☕ **Ko-fi:** [https://ko-fi.com/charlysev](https://ko-fi.com/charlysev)
- 🌐 **Portal oficial:** [https://qonecta.app](https://qonecta.app)
- 🐙 **GitHub:** [https://github.com/CharlysEV](https://github.com/CharlysEV)
---

## ⚠️ Aviso legal e isenção de responsabilidade

O **Qonecta** (Qonecta Unit CORE, Qonecta Unit+ Extended, Qonecta Companion e Qonecta+) é um projeto comunitário **independente, gratuito, de código aberto e experimental**.

- **Sem afiliação oficial:** este projeto **NÃO tem qualquer ligação, patrocínio, autorização ou aprovação da Leapmotor, Stellantis, Google ou Apple**. Todas as marcas pertencem aos respetivos proprietários.
- **Uso sob sua exclusiva responsabilidade:** o software é fornecido «tal como está» (*AS IS*), sem garantias de qualquer tipo. O autor e colaboradores não se responsabilizam por quaisquer danos, avarias ou perda de garantia resultantes da sua instalação ou utilização. Cada utilizador atua segundo o seu próprio critério e exclusiva responsabilidade.

# 🚗📱 Manual Ilustrado Paso a Paso · Qonecta Unit+ Extended `v0.6.14` & Qonecta Companion `v0.2.9`

<p align="center">
  🇪🇸 <b>Español</b> ·
  <a href="MANUAL_INSTALLATION_QONECTA_UNIT_C10.en.md">🇬🇧 English</a> ·
  <a href="INSTALLATIONSANLEITUNG_QONECTA_UNIT_C10.de.md">🇩🇪 Deutsch</a> ·
  <a href="MANUALE_INSTALLAZIONE_QONECTA_UNIT_C10.it.md">🇮🇹 Italiano</a> ·
  <a href="MANUAL_INSTALACAO_QONECTA_UNIT_C10.pt.md">🇵🇹 Português</a> ·
  <a href="https://qonecta.app/manual?lang=zh&edition=extended">🇨🇳 简体中文</a>
</p>

Guía visual completa con capturas reales para instalar, configurar y vincular **Qonecta Unit+ Extended `v0.6.14`** (pantalla **Leapmotor C10 · B10 · B05 · B03X**) y **Qonecta Companion `v0.2.9`** (**solo móvil Android**; iPhone usa Apple CarPlay directo), creadas por **[CharlysEV](https://github.com/CharlysEV)**.

- 🌐 **Portal oficial y descargas:** [https://qonecta.app](https://qonecta.app)
- 🚗 **Instalador local Vivaldi (`/go`):** [https://qonecta.app/go](https://qonecta.app/go)
- 📖 **Manual web ilustrado / PDF:** [Manual web Unit+ Extended](https://qonecta.app/manual?lang=es&edition=extended) · [PDF Unit+ Extended](Manual_Qonecta_Unit_Plus_Extended.pdf) · [PDF CORE v1.1.8](Manual_Qonecta_Unit_CORE_v1.1.8.pdf)

> [!WARNING]
> **Seguridad ante todo:** Haz siempre la primera instalación y el emparejamiento con el coche estacionado en **`P`**.

---

## 1. Portada Qonecta Unit+ Extended `v0.6.14`, Switch 3 Modos y Primera Instalación

1. Descarga el APK oficial desde **[Qonecta Hub](https://qonecta.app)** en tu PC o móvil y cópialo a la raíz de un pendrive USB en **`FAT32`** *(conectar el móvil por cable no sirve para la primera instalación; después ya podrás actualizar sin USB desde Companion)*.
2. Conecta el pendrive al **puerto USB de datos** de la consola central del coche, abre **Vivaldi** y entra en **`qonecta.app/go`**.
3. Pulsa **«Abrir Explorador de Archivos»** (100 % local), abre el menú lateral **`☰`** → tu pendrive USB y pulsa el icono de expandir **`⤢`** sobre el `.APK` *(no toques el nombre del archivo)*.
4. Acepta *«Permitir desde esta fuente»* la primera vez y pulsa **Instalar**.
5. Desde la portada de **Qonecta Unit+** y el nuevo **switch de 3 modos** puedes elegir **`AA / CarPlay + Extendido`**, **`Solo Extendido`** (arranca directo en el Cockpit Extendido sin iniciar Android Auto, CarPlay, Wi-Fi Direct ni escucha USB) o **`Solo AA / CarPlay`**, todo disponible en **6 idiomas** (`ES`, `EN`, `DE`, `IT`, `PT` y Chino Simplificado `简体中文`), con **consolas retro USB 8/16 bits** (NES, Master System / Game Gear, Mega Drive, SNES) y TV TDT Grande/M3U.

![Portada Qonecta Unit+ Extended](capturas/opt/ext_01_home.jpg)

![Página /go en Vivaldi para instalar desde USB](capturas/opt/hub_go_vivaldi.jpg)

---

## 2. Coche › Estado · Sondas Verdes + Fichas Oficiales C10, B10, B05 y B03X

- Muestra en tiempo real **batería (`% SoC` y `kWh` reales)**, autonomía WLTP, estado de carga/enchufe, marcha activa, **climatización tri-zona + estado AC ON/OFF**, humedad relativa y modos de conducción.
- **Toda la gama Leapmotor integrada:** **C10** (`Pro 69,9 kWh · 84 kW` | `ProMax 81,9 kWh · 800V · 180 kW` | `AWD 598 CV` | `REEV 28,4 kWh · 64 kW`), **B03X** (`Pro 39,8 kWh · 176 CV · 100 kW · 292 km` | `ProMax 53,0 kWh · 197 CV · 133 kW · 382 km`), **B05** (`Pro 56,2 kWh · 218 CV · 140 kW · 401 km` | `ProMax 67,1 kWh · 218 CV · 168 kW · 482 km`) y **B10** (`Pro 60,8 kWh · 218 CV · 140 kW · 400 km` | `ProMax 68,7 kWh · 218 CV · 168 kW · 450 km`), con corrección API Cloud Leap 3.5.
- **100 % seguro y de solo lectura:** auditoría forense de 18/22 sondas AutoSDK (`[QU-Probe] Audit` con `txCode`), sensores hardware (IMU/barómetro) y enriquecimiento 3D + TPMS vía Companion Cloud.

![Coche Estado con 28 sondas verdes de solo lectura](capturas/opt/ext_02_car_status.jpg)

---

## 3. Coche › Ruta EV Real + Cartel Flotante sobre Android Auto (como Qonecta+)

- Arranca siempre **limpia sobre tu posición real** *(sin ninguna ruta demo prefijada)* y guarda tus destinos recientes.
- Escribe cualquier ciudad, dirección, coordenadas o enlace de Google Maps — o **compártelo directamente desde Google Maps en tu móvil** usando Qonecta Companion.
- Si el coche no tiene tarjeta SIM ni Internet, utiliza automáticamente los datos del móvil a través del puente Companion.
- Calcula energía real del C10 según pendiente y desnivel, perfil altimétrico, clima en destino, incidencias **DGT en vivo** y parada de carga rápida óptima con **`%` de batería estimado al llegar a la parada**.
- Pulsa **«🗺️ Enviar a Google Maps (AA)»** para lanzar la navegación con la parada de carga en Android Auto mientras el **cartel flotante EV** permanece pintado encima de AA con tu `%` de llegada actualizado en vivo.

![Ruta limpia al abrir sin rutas demo](capturas/opt/ext_03_car_route_idle.jpg)

![Ruta EV calculada con perfil altimétrico, DGT, parada y envío a Google Maps](capturas/opt/ext_04_car_route_live.jpg)

---

## 4. Coche › Conducción, Viajes, Cargas, Instrumentos y Eficiencia

- **Conducción:** velocímetro central con potencia en `kW` (`+consumo` / `-regeneración`), marcha `P/R/N/D`, datos de sesión y clima.
- **Viajes:** historial de los últimos 14 días, gráfica de barras, ahorro en euros y sincronización bidireccional con Companion.
- **Cargas:** detección automática CA/CC con curva real `kW vs % SoC` superpuesta a la curva de referencia del C10.
- **Instrumentos y Eficiencia:** radar de **Fuerzas G real por IMU**, Pitch/Roll, barómetro (`hPa`), desglose físico de energía y `CO₂` evitado.

![Coche Conducción](capturas/opt/ext_05_car_drive.jpg)

![Coche Viajes historial 14 días](capturas/opt/ext_06_car_trips.jpg)

![Coche Cargas curva real CC/CA](capturas/opt/ext_07_car_charges.jpg)

![Coche Instrumentos IMU Fuerzas G y barómetro](capturas/opt/ext_08_car_instruments.jpg)

![Coche Eficiencia desglose energético y CO2](capturas/opt/ext_09_car_efficiency.jpg)

---

## 5. Radio por Internet, Guía EV (PVPC + DGT) y Casa (Home Assistant)

- **Radio por Internet:** emisoras online por país (`ES/DE/IT/PT/UK/FR`), favoritos y audio continuo en segundo plano mientras navegas en Android Auto.
- **Guía EV y Carga Barata:** precios reales **PVPC 2.0TD (REE)** hora a hora con franja óptima para cargar al 80 %, cargadores rápidos cercanos, clima y **Tráfico DGT en vivo**.
- **Casa (Home Assistant):** mosaico táctil automotriz para garaje, wallbox, luces, cerraduras (con confirmación de seguridad) y escenas sincronizables desde Companion.

![Radio por Internet multipaís](capturas/opt/ext_10_radio.jpg)

![Guía EV PVPC y DGT en vivo](capturas/opt/ext_11_guide_pvpc.jpg)

![Casa Home Assistant domótica y wallbox](capturas/opt/ext_12_home_ha.jpg)

---

## 6. Personalizar Barra Lateral (Secciones y Color al Gusto)

En **Ajustes Qonecta › Barra lateral** puedes activar o desactivar cualquier sección, la pantalla dividida 50/50 y elegir el aspecto exacto de tu barra:
- **Color de la barra lateral:** 10 acabados predefinidos (*Tema, OLED, Obsidiana, Azul Noche, Verde Jade, Índigo, Burdeos, Ámbar, Titanio, Plata*) + botón **«🎨 #Hex»** para cualquier código hexadecimal personalizado.
- **Color de resaltado:** personaliza también el resplandor y borde de la pestaña activa con contraste automático.

![Personalización del color y resaltado de la barra lateral](capturas/opt/ext_13_settings_rail_color.jpg)

---

## 7. Qonecta Companion `v0.2.9` (Solo Android) · Auto-buscar Bluetooth y Actualizar Unit sin USB

> [!NOTE]
> **Solo Android:** **Qonecta Companion** es exclusivo para teléfonos Android. Si usas **iPhone**, conéctalo directamente por **Apple CarPlay** a Qonecta Unit.

1. Instala **Qonecta Companion** en tu móvil Android y concede Bluetooth / Dispositivos cercanos y Notificaciones.
2. En el coche, abre **Ajustes Qonecta › Conexión**, activa **«📱 Puente Qonecta Companion»** y pulsa **«PIN / QR»** para vincular desde Companion (desde `v0.2.9`, escanear el QR o meter el PIN reactiva el puente automáticamente y corrige B05 / B03X / B10).
3. **Auto-buscar solo por Bluetooth (nuevo en `v0.2.9`, activo por defecto en `🔗 Conexión`):** ya no muestra notificación fija *«Buscando el coche…»* en casa; Companion arranca el escaneo solo al conectar al Bluetooth del coche y se detiene al bajar.
4. **Cómo actualizar Qonecta Unit desde Companion (sin USB ni Vivaldi):**
   - Asegúrate de que Companion muestre **`● Conectado`** (y que el coche tenga Unit `>= v0.1.17`).
   - Descarga el `.APK` nuevo en tu móvil desde **[qonecta.app](https://qonecta.app)** *(para Betas Extended; para CORE públicas basta `🌐 Buscar en qonecta.app`)*.
   - Entra en **`🔗 Conexión`** → tarjeta **«🚀 Actualizar Qonecta Unit (en el coche)»** → pulsa **«📦 Enviar APK del móvil»** y elige el `.APK`.
   - Companion lo enviará por **Wi-Fi Direct (~2 s)** (o Bluetooth), verificará **SHA-256**, lo guardará en `Descargas/QonectaUnit/` y abrirá **Archivos** en la pantalla del coche: solo pulsa el icono **`⤢`** del archivo para instalar.

![Ajustes Conexión interruptor Companion](capturas/opt/ext_14_settings_companion.jpg)

![Modal Cockpit de emparejamiento PIN + QR](capturas/opt/ext_15_companion_pin_qr.jpg)

---

## 8. Pantalla y Coche (Cartel Flotante EV) + Servicios y Sonda de Sensores

- **Pantalla y Coche:** tema Automático/Oscuro/Día, apertura automática 50/50, interruptor **«🧭 Cartel flotante de viaje EV sobre AA»**, modo Extendido, volante a la derecha, 2.ª pantalla y color 3D del C10.
- **Servicios:** AdBlock Web, Home Assistant, IPTV M3U, gestor nativo **Archivos del coche** y **«🔬 Sonda de sensores (solo lectura)»** en 1 toque.

![Ajustes Pantalla y Coche con Cartel flotante EV](capturas/opt/ext_16_settings_display_overlay.jpg)

![Ajustes Servicios y Sonda de sensores](capturas/opt/ext_17_settings_services.jpg)

---

## 💙 Apoyar el proyecto (`por CharlysEV`)

- 💙 **PayPal:** [https://www.paypal.me/CharlysEV](https://www.paypal.me/CharlysEV)
- ☕ **Ko-fi:** [https://ko-fi.com/charlysev](https://ko-fi.com/charlysev)
- 🌐 **Portal oficial:** [https://qonecta.app](https://qonecta.app)
- 🐙 **GitHub:** [https://github.com/CharlysEV](https://github.com/CharlysEV)
---

## ⚠️ Aviso legal y exención de responsabilidad

**Qonecta** (Qonecta Unit CORE, Qonecta Unit+ Extended, Qonecta Companion y Qonecta+) es un proyecto comunitario **independiente, gratuito, de código abierto y carácter experimental**.

- **Sin afiliación oficial:** este proyecto **NO tiene ninguna relación, patrocinio, autorización ni respaldo de Leapmotor, Stellantis, Google ni Apple**. Todas las marcas mencionadas pertenecen a sus respectivos propietarios.
- **Uso bajo tu exclusiva responsabilidad:** el software se proporciona «tal cual» (*AS IS*), sin garantías de ningún tipo. Ni el autor ni los colaboradores se hacen responsables de ningún desperfecto, mal funcionamiento, pérdida de garantía, sanción ni daño directo o indirecto derivado de su instalación o uso. Cada usuario decide instalarlo y utilizarlo libremente bajo su propio criterio y asumiendo las posibles consecuencias, respetando siempre las normas de circulación.

# Qonecta Unit CORE (`v1.1.8-core`) · Manual de Usuario Ilustrado

**Idiomas:** **Español** · [English](MANUAL.en.md) · [Deutsch](MANUAL.de.md) · [Italiano](MANUAL.it.md) · [Português](MANUAL.pt.md)

Guía visual paso a paso con capturas reales para conductores de **Qonecta Unit CORE** (`v1.1.8-core`), desarrollada por **[CharlysEV](https://github.com/CharlysEV)**.

- 🌐 **Portal oficial y descargas:** [https://qonecta.app](https://qonecta.app)
- 🚗 **Instalador local Vivaldi (`/go`):** [https://qonecta.app/go](https://qonecta.app/go)
- 📖 **Manual web ilustrado / PDF:** [Manual online](https://qonecta.app/manual?lang=es) · [Descargar PDF CORE](docs/Manual_Qonecta_Unit_CORE_v1.1.8.pdf) · [Manual Unit+ Extended](docs/MANUAL_INSTALACION_QONECTA_UNIT_C10.md)

> [!IMPORTANT]
> **Edición CORE — SOLO Android Auto y Apple CarPlay:**
> Diseñada exclusivamente para proyectar **Android Auto** y **Apple CarPlay** de forma nativa con máxima estabilidad y ligereza. **Cero permisos de micrófono (`RECORD_AUDIO` eliminado)**, sin procesos ocultos al arrancar y sin telemetría OEM.

> [!WARNING]
> Haz siempre la instalación y el emparejamiento inicial **con el vehículo estacionado en `P`**.

---

## 1. Descarga oficial desde Qonecta Hub (PC o móvil)

1. Entra en **[https://qonecta.app](https://qonecta.app)** desde tu ordenador o teléfono móvil.
2. En la tarjeta **Qonecta Unit CORE**, descarga el archivo oficial firmado `QonectaUnit_1.1.8-core.apk`.
3. Cópialo directamente en la raíz de un **pendrive USB** formateado en `FAT32` *(conectar el teléfono por cable no sirve como unidad para instalar el APK; tras la primera vez también podrás actualizar sin USB usando Qonecta Companion en Android)*.

| App del ecosistema | Dónde se instala | Para quién es |
|---|---|---|
| **Qonecta Unit CORE** | Pantalla del coche | Proyección pura y ligera de Android Auto + Apple CarPlay |
| **Qonecta+** | Solo en tu móvil Android | Proyección vía QDLink sin instalar nada en el coche |
| **Qonecta Unit+ Extended** | Pantalla del coche (+ Companion móvil) | Panel lateral personalizable, sondas verdes C10, Ruta EV y cartel flotante |

![Portal oficial Qonecta Hub](docs/capturas/opt/hub_home.jpg)

---

## 2. Primera instalación en el coche sin bloqueos (Vivaldi + `/go` + USB)

1. Conecta el pendrive USB al **puerto USB de datos** de la consola central del coche (no en un puerto de solo carga) y espera 3–5 segundos.
2. Abre **Vivaldi** en la pantalla del coche y escribe **`qonecta.app/go`**.
3. Pulsa el recuadro grande **«Abrir Explorador de Archivos»**: abrirá el gestor nativo de Android (`DocumentsUI`) **100 % en local** sin subir ningún archivo a internet.
4. Toca el menú lateral **`☰`** arriba a la izquierda, entra en tu pendrive USB y pulsa el icono de expandir **`⤢`** junto a `QonectaUnit_1.1.8-core.apk` *(no toques el texto del nombre)*.
5. Acepta *«Permitir desde esta fuente»* si Android lo pide la primera vez y pulsa **Instalar**.
6. Al abrir **Qonecta Unit CORE**, concede **Bluetooth / Dispositivos cercanos** y **Ubicación** (necesarios en Android para Wi-Fi Direct 5 GHz).

![Página /go optimizada para Vivaldi en el coche](docs/capturas/opt/hub_go_vivaldi.jpg)

---

## 3. Portada unificada Cockpit · Conectar Android Auto (5 GHz, Hotspot o USB)

- La cabecera superior muestra en vivo los indicadores **`BT · Wi-Fi · USB`** y el botón rápido **«Barra coche: ON / OFF»** (sincronizado en Android Auto y Apple CarPlay).
- **Wi-Fi Direct 5 GHz sin DFS (recomendado):** vincula tu móvil por Bluetooth con el coche, mantén el Wi-Fi del coche encendido, elige **Wi-Fi Direct 5 GHz** y toca tu móvil en el dock inferior (o **«Conectar Android Auto»**).
- La app recuerda automáticamente el último canal limpio 5 GHz (`UNII-1 / UNII-3`) para acelerar futuras reconexiones. Si un día no aparece la red, pulsa **«↻ Reiniciar 5 GHz»**.
- **Hotspot del coche:** alternativa útil si prefieres conectar mediante el punto de acceso configurado.
- **Cable USB:** enchufa un cable USB de datos al puerto principal del coche para proyección + carga simultánea.

![Portada unificada Android Auto v1.1.0-core](docs/capturas/opt/core_01_home_aa.jpg)

> [!TIP]
> Si tu teléfono corta el enlace inalámbrico, desactiva *«Cambiar a datos móviles automáticamente»* o *«Aceleración de red»* en los ajustes Wi-Fi de tu móvil.

---

## 4. Conectar Apple CarPlay (Inalámbrico 5 GHz o Cable USB)

1. Cambia a **«Apple CarPlay»** en el selector superior de la portada: mantiene exactamente la misma interfaz limpia y controles sincronizados.
2. **Inalámbrico (Wi-Fi Direct 5 GHz):** vincula primero tu iPhone por Bluetooth con el coche, deja Wi-Fi y Bluetooth encendidos, toca tu iPhone en la barra inferior y acepta **«Usar CarPlay»**.
3. **Cable USB:** enchufa el iPhone al puerto USB de datos, desbloquéalo, pulsa **«Confiar»** y acepta la confirmación de túnel VPN estrictamente local entre el USB y la pantalla (no envía tráfico a internet).

![Portada unificada Apple CarPlay v1.1.0-core](docs/capturas/opt/core_02_home_carplay.jpg)

> [!TIP]
> Dentro de Apple CarPlay, desliza hacia abajo con **3 dedos** en cualquier momento para abrir ajustes rápidos.

---

## 5. Ajustes Qonecta (guardado automático en 6 secciones)

Toca **`⚙ Ajustes`** en la cabecera superior. Todos los cambios se guardan al instante sin botones extra.

### Esenciales y Conexión 5 GHz
- **Esenciales (6 idiomas):** barras del coche (*Pantalla completa*, *Barra inferior* o *Todas visibles*), tema **Día/Noche automático** por amanecer/atardecer, volante a la derecha (RHD) e idioma (`Español`, `English`, `Deutsch`, `Italiano`, `Português` y `简体中文 / zh-rCN`).
- **Conexión:** modo de transporte (*Wi-Fi Direct 5 GHz*, *Hotspot* o *Solo Cable USB*), reinicio 5 GHz en 1 toque y acceso directo a ajustes Wi-Fi / Bluetooth del coche.

![Ajustes Esenciales](docs/capturas/opt/core_03_settings_essentials.jpg)

![Ajustes Conexión 5 GHz](docs/capturas/opt/core_04_settings_connection.jpg)

### Pantalla, Vídeo y Selector Visual de DPI
- **Pantalla y Vídeo:** resolución automática, límite de **60 FPS**, códec H.264/H.265, modo de renderizado (*Texture* recomendado) e interruptor **«Cuadro de instrumentos (2.ª pantalla)»**.
- **Densidad de píxeles (DPI):** vista previa interactiva en vivo (`S · M · L · XL` o deslizador manual; **200 DPI** recomendado en el Leapmotor C10).

![Ajustes Pantalla y Vídeo](docs/capturas/opt/core_05_settings_display.jpg)

![Selector visual de DPI en tiempo real](docs/capturas/opt/core_06_settings_dpi.jpg)

### Audio, Diagnóstico Privado 100 % USB y Acerca de
- **Audio y Controles:** foco de audio (*Auto / Siempre / Nunca*), música por Bluetooth del coche, **buffer anti-cortes CarPlay (`700 ms`)** y mapeo de botones del volante. **Cero permisos `RECORD_AUDIO`**.
- **Avanzado y Diagnóstico (100 % USB):** botón **«Exportar diagnóstico (USB)»** con carpeta recordada para guardar en 1 toque informes redactados (audio CarPlay AAC/Opus/LPCM, `AudioFocus` e instantánea de audio/Bluetooth) sin escribir jamás en la memoria interna del coche, más píldora flotante **«← Volver a Qonecta»**.
- **Acerca y Apoyo:** versión instalada (`v1.1.8-core`), licencias AGPL-3.0 y códigos QR directos de PayPal y Qonecta Hub.

![Ajustes Audio y Controles](docs/capturas/opt/core_07_settings_audio.jpg)

![Ajustes Avanzado y Diagnóstico](docs/capturas/opt/core_08_settings_advanced.jpg)

![Ajustes Acerca y Apoyo](docs/capturas/opt/core_09_settings_about.jpg)

---

## 6. Solución rápida de problemas y soporte privado

- **Si tenías `Qonecta+` o `HeadQLink` en el móvil:** desactiva su autoconexión de Android Auto para que no compita con Qonecta Unit.
- **Error de firma al actualizar:** descarga siempre las builds oficiales firmadas desde **[Qonecta Hub](https://qonecta.app)**.
- **Reportar fallos con logs privados:** exporta el informe desde *Ajustes → Avanzado y Diagnóstico* (`Downloads/QonectaUnit/`) y adjúntalo en la pestaña **Foro y Bugs** de **[Qonecta Hub](https://qonecta.app)**. Los logs son estrictamente privados (solo los veis tú y el desarrollador).

---

## 💙 Apoyar el proyecto

Si **Qonecta Unit CORE** mejora tus viajes diarios, puedes apoyar su desarrollo independiente:

- 💙 **PayPal:** [https://www.paypal.me/CharlysEV](https://www.paypal.me/CharlysEV)
- 🌐 **Portal oficial:** [https://qonecta.app](https://qonecta.app)
- 🐙 **GitHub:** [https://github.com/CharlysEV/qonecta-unit-core](https://github.com/CharlysEV/qonecta-unit-core)
---

## ⚠️ Aviso legal y exención de responsabilidad

**Qonecta** (Qonecta Unit CORE, Qonecta Unit+ Extended, Qonecta Companion y Qonecta+) es un proyecto comunitario **independiente, gratuito, de código abierto y carácter experimental**.

- **Sin afiliación oficial:** este proyecto **NO tiene ninguna relación, patrocinio, autorización ni respaldo de Leapmotor, Stellantis, Google ni Apple**. Todas las marcas mencionadas pertenecen a sus respectivos propietarios.
- **Uso bajo tu exclusiva responsabilidad:** el software se proporciona «tal cual» (*AS IS*), sin garantías de ningún tipo. Ni el autor ni los colaboradores se hacen responsables de ningún desperfecto, mal funcionamiento, pérdida de garantía, sanción ni daño directo o indirecto derivado de su instalación o uso. Cada usuario decide instalarlo y utilizarlo libremente bajo su propio criterio y asumiendo las posibles consecuencias, respetando siempre las normas de circulación.

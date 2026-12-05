# Guía Definitiva — Cómo sacar los Logs de las 4 Apps Qonecta

Adjuntar el archivo de registros (**log**) real nos permite localizar y corregir cualquier fallo en cuestión de minutos en lugar de adivinar.

- 🔒 **Privacidad automática:** todas las apps redactan contraseñas, tokens Bearer, correos electrónicos y VIN antes de guardar el informe.
- 🛡️ **Adjuntos 100 % privados en Qonecta Hub:** cuando subes un log o captura al foro de [Qonecta Hub](https://qonecta.app), **solo tú y el equipo administrador** podéis descargarlo (el resto de usuarios nunca los ve).
- 🌐 **Versión web ilustrada:** https://qonecta.app/manual?edition=logs
- 📄 **Descargar en PDF:** [`Guia_Exportar_Logs_Qonecta.pdf`](./Guia_Exportar_Logs_Qonecta.pdf)

---

## 1. Qonecta Unit CORE `v1.1.8` (Pantalla del coche · 100 % USB)

1. Enchufa tu pendrive USB (**FAT32**) al puerto USB de datos del coche.
2. En la portada de **Qonecta Unit CORE** pulsa **`⚙ Ajustes`** (junto al botón `☕`) → **`Avanzado y Diag.`**.
3. Pulsa **`Exportar diagnóstico (USB)`**. La primera vez eliges tu carpeta del USB y Qonecta la recuerda: desde entonces guarda en **1 toque** el informe `.txt` redactado (incluyendo negociación audio CarPlay, buffer 700 ms, `AudioFocus` e instantánea Bluetooth) sin escribir jamás en la memoria interna del coche.
4. Dispones además de la píldora flotante **`← Volver a Qonecta`** si el explorador del sistema abre sin botón Atrás.

![Qonecta Unit CORE — Avanzado y Diagnóstico](capturas/opt/core_08_settings_advanced.jpg)

> 💡 **Consejo:** saca el log justo después del problema (antes de apagar o reiniciar la pantalla del coche) para capturar los últimos eventos de Wi-Fi 5 GHz, Bluetooth, Android Auto o Apple CarPlay.

---

## 2. Qonecta+ (Teléfono móvil Android · QDLink)

1. Abre **Qonecta+** en tu móvil Android y entra en la pestaña **`⚙ Ajustes`** (abajo a la derecha).
2. Entra en **`Diagnóstico`** (o desplázate al bloque de registros).
3. Pulsa **`Exportar log`** para guardar o compartir directamente el archivo `.txt` redactado (también tienes **`Copiar`** y **`Sesiones`** para recuperar un viaje anterior).
4. **Ruta local en el teléfono** (si prefieres buscarlo manualmente): `/Android/data/com.headqlink.app/files/` (`logs/`, `car/`, `perf/`, `logcat/`, `crash/`).

| Paso 1 · Ajustes | Paso 2 · Diagnóstico → Exportar log |
|---|---|
| ![Qonecta+ Ajustes](capturas/opt/qplus_08_settings.jpg) | ![Qonecta+ Diagnóstico](capturas/opt/qplus_09_diag_logs.jpg) |

---

## 3. Qonecta Unit+ Extended (Pantalla del coche · 2 métodos)

### Método A · Sin pendrive USB (Recomendado con Qonecta Companion Android)
1. Abre **Qonecta Companion** en tu móvil Android y toca la última pestaña abajo a la derecha: **`🔗 Conexión`**.
2. En la tarjeta **`📋 Soporte, Logs y Comunidad`** pulsa **`📥 Logs del coche`**.
3. En unos segundos recibirás el informe redactado del coche por Bluetooth/Wi-Fi (incluye la **auditoría forense 18/22 sondas AutoSDK** `[QU-Probe] Audit` con `txCode` y se sincroniza offline al aparcar en `P`); pulsa **`📤 Compartir`** o **`📋 Copiar`**.

### Método B · Directo a pendrive USB en el coche
1. Abre **`Ajustes Qonecta`** → pestaña **`Servicios`** → pulsa **`⚙ Ajustes avanzados`**.
2. Entra en **`Avanzado y Diag.`** y pulsa **`Exportar diagnóstico (USB)`** para guardar directamente en tu carpeta USB recordada (cero escritura interna).

| Ajustes Qonecta → Servicios → Avanzados | Avanzado y Diag. → Exportar diagnóstico (USB) |
|---|---|
| ![Unit+ Extended Servicios](capturas/opt/ext_17_settings_services.jpg) | ![Avanzado y Diag.](capturas/opt/core_08_settings_advanced.jpg) |

---

## 4. Qonecta Companion `v0.2.9` (Solo móvil Android · Coche + Propio Companion)

> **Solo Android:** iPhone usa Apple CarPlay directo con Qonecta Unit (sin app Companion).

1. Abre **Qonecta Companion** y toca la última pestaña **`🔗 Conexión`**.
2. Desplázate a la tarjeta **`📋 Soporte, Logs y Comunidad`** (siempre visible sin activar Modo Experto).
3. Elige según tu problema:
   - **`📥 Logs del coche`** → trae el informe del coche sin pendrive USB (o usa la copia offline guardada automáticamente al aparcar en `P`).
   - **`📱 Log Companion`** → genera el informe limpio y redactado del propio Companion (desde `v0.2.9` filtra el ruido de One UI e incluye `Cloud detail`, `Car BT`, `IPs` y `Model`).

![Qonecta Companion — Diagnóstico y Logs](capturas/opt/comp_08_logs.jpg)

---

## 5. Cómo adjuntar tu log en privado en Qonecta Hub

1. Entra en **https://qonecta.app**, inicia sesión y abre la pestaña **`Foro / Fallos`**.
2. Pulsa **`+ Nuevo hilo / Reportar fallo`**, elige la categoría correspondiente e indica **versión de la app**, **modelo de coche** y **modelo de móvil**.
3. Adjunta tu archivo `.txt` / `.log` / `.zip` (y capturas si ayudan) en la zona **`Adjuntar logs privados`** y pulsa **Publicar**.

---

## ☕ Apoyar el proyecto

- 💙 **PayPal:** https://www.paypal.me/CharlysEV
- ☕ **Ko-fi:** https://ko-fi.com/charlysev

## ⚠️ Aviso legal y exención de responsabilidad

**Qonecta Unit**, **Qonecta+** y **Qonecta Companion** son proyectos comunitarios gratuitos, independientes, de código abierto y carácter **experimental**, sin relación ni autorización de Leapmotor, Stellantis, Google ni Apple. Se ofrecen **«tal cual» (AS IS)** sin garantías; los autores no asumen responsabilidad por desperfectos, fallos o pérdida de garantía. Cada usuario actúa voluntariamente bajo su propio criterio y exclusiva responsabilidad.

# Manual de Usuario — Qonecta+ v0.3.20 (Móvil Android · QDLink)

**Qonecta+** (`com.headqlink.app`) es la aplicación **100 % móvil Android** creada por **CharlysEV** para proyectar Android Auto / panel Qonecta+ en el Leapmotor C10 usando la app **QDLink** que trae el coche de fábrica, **sin instalar ni modificar absolutamente nada en la pantalla del vehículo**.

- 🌐 **Portal oficial y descargas (con cuenta gratuita):** https://qonecta.app
- 📖 **Manual online ilustrado:** https://qonecta.app/manual?edition=qonecta_plus
- 📄 **Descargar en PDF:** [`Manual_Qonecta_Plus_v0.3.20.pdf`](./Manual_Qonecta_Plus_v0.3.20.pdf)

---

## 1. Instalación y conexión inicial (solo en tu móvil Android)

1. Inicia sesión gratuita en **Qonecta Hub** y descarga `QonectaPlus_0.3.20-qdauto.apk` en tu teléfono Android.
2. Instálalo aceptando **«Instalar aplicaciones desconocidas»** cuando Android lo solicite.
3. Abre **Qonecta+** y realiza la comprobación previa (**Preflight**): concede permisos de Bluetooth / Dispositivos cercanos, Ubicación y **«Sin restricciones de batería»** para evitar cortes en segundo plano.
4. En el Leapmotor C10 abre la app de fábrica **QDLink** y conecta tu móvil por cable USB de datos o Wi-Fi Direct inalámbrico.

### ¿«Qonecta+ táctil» aparece en gris en Accesibilidad? (Android 13–16 / Samsung)

Si al intentar activar el servicio de accesibilidad **`Qonecta+ táctil`** sale atenuado o bloqueado (protección de Android 13+ / Samsung One UI para APKs instalados fuera de Play Store):

1. En **Accesibilidad → Aplicaciones instaladas**, toca una vez **`Qonecta+ táctil`** para que aparezca el aviso de *ajuste restringido* y ciérralo.
2. Abre los **Ajustes del móvil → Aplicaciones → Qonecta+**.
3. Pulsa el menú de tres puntos (**`⋮`**) arriba a la derecha, selecciona **«Permitir ajustes restringidos»** y confirma con huella o PIN.
4. Vuelve a **Ajustes → Accesibilidad → Aplicaciones instaladas**: **`Qonecta+ táctil`** ya aparecerá habilitado (en blanco) para activarlo.

| Conexión (USB / Inalámbrica) | Selector de Modo | Comprobación previa (Preflight) |
|---|---|---|
| ![Conexión Qonecta+](capturas/opt/qplus_01_conn.jpg) | ![Modo proyección Qonecta+](capturas/opt/qplus_02_mode.jpg) | ![Preflight Qonecta+](capturas/opt/qplus_03_preflight.jpg) |

---

## 2. Mi Coche (Cloud Leapmotor), Viajes y Planificador de Ruta EV

- **🚗 Coche:** vincula tu cuenta Leapmotor (certificado `.crt`/`.key` o `.p12`, correo y PIN) para consultar **% de batería**, **autonomía real**, **temperatura mínima de batería HV (`1182`) y precalentamiento (`1186`)**, **presiones TPMS**, estado de puertas y enviar órdenes remotas (abrir/cerrar, clima, maletero, precalentamiento de batería).
- **📊 Viajes:** historial real de trayectos, consumos en `kWh/100 km`, cargas y estadísticas mensuales.
- **🗺️ Ruta EV:** busca destinos, calcula paradas óptimas en cargadores rápidos CC según tu batería actual y envía la ruta a navegación.

| Coche (Cloud Leapmotor) | Viajes y estadísticas | Planificador de Ruta EV |
|---|---|---|
| ![Coche Qonecta+](capturas/opt/qplus_04_car.jpg) | ![Viajes Qonecta+](capturas/opt/qplus_05_trips.jpg) | ![Ruta EV Qonecta+](capturas/opt/qplus_06_route.jpg) |

---

## 3. Casa (Home Assistant), Ajustes y Exportar Logs Privados

- **🏠 Casa:** introduce la URL y el Token de larga duración de tu servidor **Home Assistant** para controlar la puerta del garaje, el wallbox o las luces.
- **⚙ Ajustes:** ajusta calidad de vídeo, FPS, reconexión automática, tema e idioma.
- **📋 Diagnóstico y Logs:** entra en **`⚙ Ajustes → Diagnóstico`** y pulsa **«Exportar log»** (o **«Copiar»** / **«Sesiones»**) para obtener los registros ya anonimizados y subirlos en privado al foro de Qonecta Hub.

| Casa (Home Assistant) | Ajustes | Diagnóstico y Logs |
|---|---|---|
| ![Casa Home Assistant](capturas/opt/qplus_07_casa.jpg) | ![Ajustes Qonecta+](capturas/opt/qplus_08_settings.jpg) | ![Diagnóstico y Logs](capturas/opt/qplus_09_diag_logs.jpg) |

> Para instrucciones detalladas de logs de las 4 apps del ecosistema, consulta [`GUIA_EXPORTAR_LOGS_QONECTA.md`](./GUIA_EXPORTAR_LOGS_QONECTA.md).

---

## ☕ Apoyar el proyecto

Qonecta es gratuito y de código abierto, mantenido por **CharlysEV** para la comunidad Leapmotor. Si te resulta útil, puedes apoyar voluntariamente su desarrollo:

- 💙 **PayPal:** https://www.paypal.me/CharlysEV
- ☕ **Ko-fi:** https://ko-fi.com/charlysev

---

## ⚠️ Aviso legal y exención de responsabilidad

**Qonecta+**, **Qonecta Unit** y **Qonecta Companion** son proyectos gratuitos, independientes, de código abierto y de carácter **experimental** creados por la comunidad. No tienen relación, afiliación, patrocinio ni autorización de Leapmotor, Stellantis, Google ni Apple. El software se ofrece **«tal cual» (AS IS)** sin garantías de ningún tipo; los autores y colaboradores no se hacen responsables de desperfectos, fallos de software/hardware, pérdida de datos o pérdida de garantía. Cada usuario decide instalarlo y utilizarlo voluntariamente bajo su propio criterio, conocimiento y exclusiva responsabilidad.

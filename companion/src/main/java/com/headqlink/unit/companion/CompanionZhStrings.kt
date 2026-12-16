package com.headqlink.unit.companion

/**
 * Simplified Chinese (简体中文) translation catalog and dynamic template resolver
 * for Qonecta Companion, keeping all existing tr(...) calls intact.
 */
internal object CompanionZhStrings {
    fun translate(es: String, en: String): String {
        val trimmedEs = es.trimIndent()
        exactMap[es]?.let { return it }
        exactMap[trimmedEs]?.let { return it }
        exactMap[en]?.let { return it }
        translateDynamic(es)?.let { return it }
        return en
    }

    private fun translateDoorLabel(label: String): String = when (label.trim()) {
        "Delantera Izq.", "Front Left", "Del. izq", "Front L" -> "左前"
        "Delantera Der.", "Front Right", "Del. der", "Front R" -> "右前"
        "Trasera Izq.", "Rear Left", "Tras. izq", "Rear L" -> "左后"
        "Trasera Der.", "Rear Right", "Tras. der", "Rear R" -> "右后"
        else -> label
    }

    private val exactMap: Map<String, String> = mapOf(
        "Por http solo se puede usar una dirección de casa o de Tailscale (192.168…, 10…, 100.x.y.z, .local). Fuera de casa usa https." to "http 仅可用于家庭网络或 Tailscale 地址（192.168…、10…、100.x.y.z、.local）。在家庭网络之外请使用 https。",
        "● Sin conexión con" to "● 无法连接",
        "Qonecta Unit no está conectado ahora mismo. Conecta primero con el coche arriba." to "Qonecta Unit 当前未连接。请先在上方连接车辆。",
        "El coche no respondió a tiempo o tiene una versión anterior de Qonecta Unit." to "车机超时未响应，或安装的 Qonecta Unit 版本过旧。",
        "⚠️ El coche no está conectado todavía. Espera a que arriba ponga «● Conectado»." to "⚠️ 车机尚未连接。请等待上方状态显示为「● 已连接」。",
        "⚠️ El archivo APK no se puede leer en el móvil." to "⚠️ 无法在手机上读取此 APK 文件。",
        "⚠️ El coche tiene una versión anterior a v0.1.17 (aún sin recepción Push de 1 toque). Instálala esta última vez con el Tutorial paso a paso de abajo." to "⚠️ 车机版本低于 v0.1.17（暂不支持一键推送接收）。请最后一次使用下方分步教程安装。",
        "Wi-Fi Directo" to "Wi-Fi Direct",
        "🔵 Sin Wi-Fi directa con el coche: enviando actualización por Bluetooth…" to "🔵 与车机无 Wi-Fi 直连：正在通过蓝牙发送更新…",
        "⚠️ No se pudo abrir canal de datos Wi-Fi ni Bluetooth con el coche. Verifica que el Bluetooth del coche esté elegido o Android Auto inalámbrico conectado." to "⚠️ 无法打开与车机的 Wi-Fi 或蓝牙数据通道。请检查是否已选择车机蓝牙或已连接无线 Android Auto。",
        "Conexión con el coche" to "车机连接",
        "el coche" to "车机",
        "Buscando el coche…" to "正在搜索车机…",
        "Empareja con el código que muestra el coche." to "请使用车机上显示的 6 位配对码进行配对。",
        "Marca Bluetooth o Wi-Fi en las opciones de conexión." to "请在连接选项中勾选蓝牙或 Wi-Fi。",
        "Buscando el coche solo por Bluetooth para emparejar…" to "正在仅通过蓝牙搜索车机以进行配对…",
        "Buscando el coche para emparejar…" to "正在搜索车机以进行配对…",
        "Modo Solo Bluetooth activo (sin Wi-Fi 5 GHz): buscando el coche…" to "仅蓝牙模式已启用（不使用 5 GHz Wi-Fi）：正在搜索车机…",
        "Modo Solo Wi-Fi activo: buscando la red del coche…" to "仅 Wi-Fi 模式已启用：正在搜索车机网络…",
        "Buscando el coche (Bluetooth o Wi-Fi)…" to "正在搜索车机（蓝牙或 Wi-Fi）…",
        "Emparejando con el coche…" to "正在与车机配对…",
        "Modo Solo Bluetooth: elige el Bluetooth de tu C10 en «Conexión» o abre Qonecta Unit en el coche." to "仅蓝牙模式：请在「连接」中选择您的 C10 蓝牙，或在车机上打开 Qonecta Unit。",
        "Elige el Bluetooth de tu coche arriba o conecta el Wi-Fi del coche." to "请在上方选择您的车机蓝牙或连接车机 Wi-Fi。",
        "Conectado. Rutas, telemetría y actualizaciones en 1 toque activas." to "已连接。路线同步、实时遥测与一键更新已激活。",
        "Se cortó la conexión con el coche. Reintentando…" to "与车机的连接已断开，正在重试…",
        "Código incorrecto o caducado. Pide uno nuevo en el coche." to "配对码错误或已过期，请在车机上重新获取。",
        "El coche no está esperando emparejar. Pulsa «Emparejar móvil» en el coche." to "车机未处于等待配对状态，请在车机屏幕点击「配对手机」。",
        "El coche ya no reconoce este móvil. Vuelve a emparejar." to "车机已不再识别此手机，请重新配对。",
        "Versiones distintas: actualiza Qonecta Unit y el Companion." to "版本不匹配：请同步更新 Qonecta Unit 与 Companion。",
        "Carga del coche en tiempo real" to "车辆实时充电",
        "Avisos de carga completada" to "充电完成提醒",
        "⚡ Cargando CC" to "⚡ 直流快充中",
        "⚡ Cargando CA" to "⚡ 交流慢充中",
        "🔌 Cable conectado" to "🔌 充电枪已连接",
        "En espera / sin flujo activo" to "等待中 / 暂无充电功率",
        "🔄 Actualizar" to "🔄 刷新",
        "🔌 Soltar cable" to "🔌 解锁充电枪",
        "Tu Leapmotor C10 ha finalizado la carga. Puedes desbloquear el cable directamente desde aquí." to "您的零跑 C10 已完成充电，可直接在此解锁充电枪。",
        "Cerrar el coche" to "闭锁车辆",
        "Abrir el coche" to "解锁车辆",
        "Abrir el maletero" to "开启后备箱",
        "Cerrar el maletero" to "关闭后备箱",
        "Apagar el clima" to "关闭空调",
        "Desempañar" to "前风挡除雾",
        "Localizar el coche" to "寻车定位",
        "Soltar el cable de carga" to "解锁充电枪",
        "Frío a " to "制冷至 ",
        "Calefacción a " to "制热至 ",
        "Clima a " to "空调温度设为 ",
        "Importa el certificado de cliente (.crt + .key o .p12) de Qonecta+." to "请从 Qonecta+ 导入您的客户端证书（.crt + .key 或 .p12）。",
        "Entra con tu correo y contraseña de Leapmotor." to "请使用您的零跑账号邮箱与密码登录。",
        "La sesión de Leapmotor caducó: vuelve a entrar." to "零跑登录会话已过期：请重新登录。",
        "Elige tu coche." to "请选择您的车辆。",
        "Conectado a Qonecta Unit: los datos vienen del coche. Las órdenes siguen yendo por tu cuenta." to "已连接 Qonecta Unit：实时数据来自车机，远程控制指令仍通过您的零跑账号发送。",
        "Sesión caducada: vuelve a entrar." to "会话已过期：请重新登录。",
        "sin PIN del coche" to "未设置车辆 PIN 码",
        "sin coche elegido" to "未选择车辆",
        "sin sesión" to "未登录",
        "sin certificado de cliente" to "缺少客户端证书",
        "Error de la nube de Leapmotor" to "零跑云端服务错误",
        "Sin conexión con la nube de Leapmotor" to "无法连接到零跑云端",
        "Falta la clave privada (.key). Elige el .crt y el .key a la vez." to "缺少私钥文件（.key），请同时选择 .crt 与 .key。",
        "Falta el certificado (.crt). Elige el .crt y el .key a la vez." to "缺少证书文件（.crt），请同时选择 .crt 与 .key。",
        "El certificado y la clave no son pareja." to "证书与私钥不匹配。",
        "El fichero es demasiado grande para ser un certificado." to "文件过大，不是有效的证书文件。",
        "Conecta un mando Xbox/PS\nal móvil por BT para usarlo aquí" to "请通过蓝牙将 Xbox/PS 手柄\n连接到手机以在此使用",
        "🟠 Sin enlace con el coche" to "🟠 未连接车辆",
        "👆 Mando táctil (conecta Xbox/PS por BT al móvil)" to "👆 触控手柄（可通过蓝牙连接 Xbox/PS 手柄）",
        "🚗 Qonecta Unit (Coche)" to "🚗 Qonecta Unit（车机端）",
        "📱 Qonecta Companion (Móvil)" to "📱 Qonecta Companion（手机端）",
        "Repositorio privado o sin acceso público (HTTP 404). Añade tu Token PAT de GitHub arriba." to "仓库为私有或无公开访问权限（HTTP 404）。请在上方添加 GitHub PAT Token。",
        "Sin archivos .apk publicados todavía en Releases." to "Releases 中尚无已发布的 .apk 文件。",
        "Error de red" to "网络错误",
        "⚠️ <b>Abierto desde Vivaldi Automotive:</b> Vivaldi bloquea las descargas directas de APK.<br>👉 <b>Usa el Botón 2 (Amarillo)</b> con el APK en tu Pendrive USB y pulsa el icono pequeño <b>&#x2922; (vista previa)</b> en la esquina del archivo dentro de «Archivos»." to "⚠️ <b>当前在 Vivaldi Automotive 中打开：</b>Vivaldi 会拦截直接下载 APK。<br>👉 请将 APK 放入 U 盘后点击<b>按钮 2（黄色）</b>，并在「文件」界面中点击文件角落的小图标 <b>&#x2922;（预览）</b>。",
        "Instalador Qonecta Unit · C10" to "Qonecta Unit 安装器 · C10",
        "📲 1. DESCARGAR E INSTALAR QONECTA UNIT (.APK)" to "📲 1. 下载并安装 QONECTA UNIT (.APK)",
        "📁 2. ABRIR «ARCHIVOS DEL COCHE» (INSTALAR DESDE USB)" to "📁 2. 打开「车机文件」（从 U 盘安装）",
        "Sin IP local detectada (enciende el Punto de acceso / Hotspot)" to "未检测到本机局域网 IP（请开启手机个人热点）",
        "✓ Actualización instalada correctamente" to "✓ 更新安装成功",
        "🎓 Modo Tutorial · Leapmotor C10" to "🎓 教程模式 · 零跑 C10",
        "Instalación guiada y sincronizada en vivo" to "实时同步的分步安装向导",
        "✕ Cerrar" to "✕ 关闭",
        "5. Vincular" to "5. 配对",
        "◀ Anterior" to "◀ 上一步",
        "✅ Finalizar Tutorial" to "✅ 完成教程",
        "Siguiente paso ▶" to "下一步 ▶",
        "Paso 1 de 5 · Preparar Vivaldi y la app del coche" to "第 1/5 步 · 准备 Vivaldi 与车机端应用",
        "Solo necesitas hacer este tutorial la primera vez. Cuando Qonecta Unit ya esté instalada en tu C10, ¡las siguientes actualizaciones se envían en 1 toque sin pendrive!" to "仅首次安装需要执行此教程。一旦 Qonecta Unit 安装到您的 C10 后，后续更新只需一键发送，无需 U 盘！",
        "🅰️ En la pantalla de tu Leapmotor C10:" to "🅰️ 在您的零跑 C10 车机屏幕上：",
        "Abre la tienda oficial «LeapAppStore» del coche y descarga el navegador gratuito **Vivaldi** (si ya lo tienes instalado, perfecto)." to "打开车机官方应用商店「LeapAppStore」，下载免费的 **Vivaldi** 浏览器（如已安装可直接跳过）。",
        "🟢 ¡Detectado! APK lista en tu móvil" to "🟢 已检测到！车机端 APK 已在手机就绪",
        "🟡 Falta descargar Qonecta Unit en tu móvil" to "🟡 尚需在手机上下载 Qonecta Unit",
        "Pulsa el botón de abajo para descargar automáticamente la última versión oficial." to "点击下方按钮即可自动下载最新官方版本。",
        "☁️ Comprobar si hay versión más nueva en Internet" to "☁️ 检查在线更新版本",
        "☁️ Descargar Qonecta Unit ahora" to "☁️ 立即下载 Qonecta Unit",
        "⏳ Descargando…" to "⏳ 正在下载…",
        "⏳ Buscando la última versión en GitHub…" to "⏳ 正在 GitHub 检查最新版本…",
        "✓ Ya tienes la versión lista en tu móvil." to "✓ 您的手机已备好最新版本 APK。",
        "⚠️ No se encontró el APK en línea. Revisa tu conexión a Internet." to "⚠️ 未在线找到 APK，请检查您的网络连接。",
        "Paso 2 de 5 · Guardar en Pendrive USB-C" to "第 2/5 步 · 保存至 USB-C U 盘",
        "1️⃣ Enchufa un Pendrive USB-C (o adaptador USB) en el puerto de carga de tu móvil.\n2️⃣ Pulsa el botón de abajo y elige tu Pendrive USB a la izquierda para guardar el archivo.\n3️⃣ Cuando termine, sácalo del móvil y enchúfalo en el **puerto USB de datos bajo el reposabrazos** de tu Leapmotor C10." to "1️⃣ 将 USB-C U 盘（或转接头）插入手机充电口。\n2️⃣ 点击下方按钮，在左侧选择您的 U 盘保存文件。\n3️⃣ 完成后拔出 U 盘，插入零跑 C10 **中央扶手箱下方的 USB 数据口**。",
        "🟢 ¡APK guardada en el Pendrive USB!" to "🟢 APK 已保存至 U 盘！",
        "Enchufa ahora el pendrive en el puerto USB del coche (debajo del reposabrazos central) y pasa al Paso 3." to "现在请将 U 盘插入车机 USB 数据口（中央扶手下方），然后进入第 3 步。",
        "💾 Pendiente de copiar al Pendrive USB" to "💾 待复制到 U 盘",
        "Al pulsar el botón se abrirá el selector de archivos de Android: toca las 3 rayas ☰ arriba a la izquierda, selecciona tu USB y pulsa «Guardar»." to "点击按钮后将打开 Android 文件选择器：轻点左上角 ☰ 菜单，选择您的 U 盘并点击「保存」。",
        "⚠️ Vuelve al Paso 1 para descargar el APK" to "⚠️ 请返回第 1 步下载 APK",
        "Primero descarga el APK en el Paso 1" to "请先在第 1 步下载 APK",
        "✓ Ya metí el APK en el pendrive desde mi PC → Marcar listo" to "✓ 我已通过电脑将 APK 放入 U 盘 → 标记为就绪",
        "Paso 3 de 5 · Conectar Wi-Fi del C10 a tu Hotspot" to "第 3/5 步 · 将 C10 Wi-Fi 连接到手机热点",
        "1️⃣ Pulsa abajo «📶 Abrir Punto de Acceso (Hotspot)» y enciende «Compartir conexión / Punto de acceso Wi-Fi» en tu móvil.\n\n2️⃣ En la pantalla del Leapmotor C10, abre el **Wi-Fi del coche** y conéctalo al Hotspot de tu móvil normalmente.\n\n✨ **Limpio 100%**: NO hace falta tocar Proxy ni DNS en el coche." to "1️⃣ 点击下方「📶 打开热点设置」，并在手机上开启「个人热点 / Wi-Fi 共享」。\n\n2️⃣ 在零跑 C10 屏幕上打开**车机 Wi-Fi**，正常连接到您手机的热点。\n\n✨ **100% 纯净操作**：车机端无需修改任何代理或 DNS。",
        "📡 Estado en tiempo real de tu Hotspot y Portal:" to "📡 热点与安装门户实时状态：",
        "📶 Abrir Punto de Acceso (Hotspot)" to "📶 打开热点设置",
        "Paso 4 de 5 · Abrir Portal en Vivaldi e Instalar" to "第 4/5 步 · 在 Vivaldi 中打开门户并安装",
        "Abre **Vivaldi** en la pantalla de tu Leapmotor C10 y escribe esta dirección exacta en la barra superior:" to "在零跑 C10 屏幕上打开 **Vivaldi**，在顶部地址栏输入以下完整网址：",
        "🔑 El truco clave cuando se abra «Archivos» en el coche:" to "🔑 在车机打开「文件」界面后的关键技巧：",
        "1️⃣ En la página que carga Vivaldi, toca el **Botón Amarillo «📁 ABRIR ARCHIVOS DEL COCHE»**.\n2️⃣ En «Archivos», toca tu **Unidad USB** en la columna izquierda.\n3️⃣ Verás el icono de `QonectaUnit_...apk`. **NO toques el centro del icono**; toca las **2 flechas pequeñas `⤢` de la esquina** como en este dibujo:" to "1️⃣ 在 Vivaldi 加载的页面中，点击**黄色按钮「📁 打开车机文件」**。\n2️⃣ 在「文件」窗口中，点击左侧栏中的您的 **U 盘**。\n3️⃣ 找到 `QonectaUnit_...apk` 图标。**千万不要点击图标正中央**，请点击角落上的**两个斜向小箭头 `⤢`**，如下图所示：",
        "Vista simulada del archivo en «Archivos» del C10:" to "C10「文件」界面中的文件图标示意图：",
        "❌ NO tocar centro" to "❌ 不要点中间",
        "👈 ¡TOCA EL «⤢» VERDE!" to "👈 点这里「⤢」绿色箭头！",
        "Ese botón pequeño de vista previa en la esquina abre directamente el **Instalador oficial del sistema** en el C10.\n\nPulsa «Instalar / Actualizar» y ¡listo!" to "角落的这个小预览按钮可以直接打开 C10 的**官方系统安装程序**。\n\n点击「安装 / 更新」即可完成！",
        "Paso 5 de 5 · Vincular y Sincronizar con tu C10" to "第 5/5 步 · 配对并与 C10 实时同步",
        "1️⃣ Abre **Qonecta Unit** en tu Leapmotor C10.\n2️⃣ Marca las opciones que quieras usar (por ejemplo **☑ Bluetooth** solo, sin Wi-Fi 5 GHz, para que nunca toque tu radio ni tu Wi-Fi).\n3️⃣ En la pantalla del coche pulsa **«🔑 Vincular Companion»** arriba y escribe aquí el código de 6 cifras:" to "1️⃣ 在零跑 C10 上打开 **Qonecta Unit**。\n2️⃣ 勾选您想要使用的连接方式（例如仅勾选 **☑ 蓝牙** 而不开启 5 GHz Wi-Fi，这样绝不会干扰收音机或车机 Wi-Fi）。\n3️⃣ 在车机屏幕顶部点击**「🔑 配对 Companion」**，并在下方输入 6 位配对码：",
        "🔵 Paso A · Selecciona el manos libres Bluetooth de tu C10:" to "🔵 步骤 A · 选择您 C10 的蓝牙免提设备：",
        "Cambiar BT" to "更换蓝牙",
        "1. Elegir BT del C10" to "1. 选择 C10 蓝牙",
        "Buscar cercano" to "扫描附近",
        "🔑 Paso B · Código de 6 cifras que muestra Qonecta Unit:" to "🔑 步骤 B · Qonecta Unit 显示的 6 位配对码：",
        "🔗 Vincular y sincronizar ahora" to "🔗 立即配对并同步",
        "Escribe el código de 6 cifras que aparece en Qonecta Unit" to "输入 Qonecta Unit 上显示的 6 位数字配对码",
        "Conectando con tu Leapmotor C10…" to "正在连接您的零跑 C10…",
        "⚪ Esperando APK y Punto de acceso (Hotspot)…" to "⚪ 正在等待 APK 与个人热点就绪…",
        "tu C10" to "您的 C10",
        "tu Leapmotor C10" to "您的零跑 C10",
        "🎉 ¡C10 conectado y sincronizado en vivo!" to "🎉 C10 已连接并完成实时同步！",
        "🚗 Casillas activas ahora en el coche: " to "🚗 车机当前已启用的选项：",
        "✨ A partir de hoy ya puedes actualizar Qonecta Unit en 1 toque sin pendrive ni Vivaldi." to "✨ 从现在起，您可以一键将 Qonecta Unit 更新发送至车机，无需再插 U 盘或打开 Vivaldi。",
        "Conectando con Qonecta Unit…" to "正在连接 Qonecta Unit…",
        "Esperando vinculación con Qonecta Unit en tu C10…" to "正在等待与 C10 上的 Qonecta Unit 配对…",
        "Delantera Izq." to "左前",
        "Delantera Der." to "右前",
        "Trasera Izq." to "左后",
        "Trasera Der." to "右后",
        "Gira el C10 con el dedo · Toca una puerta o botón para abrir/cerrar" to "滑动旋转 3D C10 · 轻点车门或按钮即可开关",
        "⚠️ Datos de ejemplo" to "⚠️ 示例演示数据",
        "Rápida CC" to "直流快充",
        "Mixto CA/CC" to "混合交直流",
        "Casa CA" to "家充交流",
        "TARIFAS ENERGÍA Y COMBUSTIBLE · SINCRONIZADO CON UNIT" to "电价与油价费率 · 与车机 UNIT 实时同步",
        "⛽⚡ REEV Activo" to "⛽⚡ REEV 增程模式已启用",
        "⚡ BEV 100%" to "⚡ BEV 纯电模式",
        "Modo C10 REEV (Batería + Gasolina 50 L) activado y enviado al coche" to "已开启 C10 增程 REEV 模式（电池 + 50 L 汽油）并同步至车机",
        "Modo C10 BEV 100% Eléctrico activado y enviado al coche" to "已开启 C10 BEV 纯电模式并同步至车机",
        "Configura aquí los precios y se trasladan automáticamente a Qonecta Unit en el coche (válido para BEV y REEV):" to "在此设置单价，将自动同步至车机端 Qonecta Unit（适用于纯电 BEV 与增程 REEV）：",
        "● Tarifa activa" to "● 当前生效费率",
        "🏠 LUZ EN CASA (CA)" to "🏠 家庭电价（交流 CA）",
        "Carga doméstica" to "家用充电桩",
        "⚡ CARGA RÁPIDA (CC)" to "⚡ 直流快充（CC）",
        "En ruta fuera" to "公共快充站",
        "⛽ GASOLINA 95 (REEV)" to "⛽ 95 号汽油（REEV）",
        "Motor extensor C10" to "C10 增程器用油",
        "Comparativa ahorro" to "省钱对比基准",
        "🛢️ DIÉSEL (COMPARATIVA)" to "🛢️ 柴油价格（对比）",
        "Frente a SUV diésel" to "对比柴油 SUV",
        "🏠 Usar Casa" to "🏠 使用家充",
        "⚡ Usar Rápida" to "⚡ 使用快充",
        "🔄 Mixto 70/30" to "🔄 混合 70/30",
        "✏️ Editar precios (Casa, Carga rápida, Gasolina, Diésel y REEV)" to "✏️ 编辑单价（家充、快充、汽油、柴油与 REEV）",
        "🏠 Electricidad en casa CA (€/kWh)" to "🏠 家庭交流电价（€/kWh）",
        "⚡ Carga rápida fuera CC (€/kWh)" to "⚡ 公共直流快充电价（€/kWh）",
        "⛽ Precio Gasolina 95 (€/L · REEV y comparativa)" to "⛽ 95 号汽油价格（€/L · REEV 与对比）",
        "🛢️ Precio Diésel (€/L · comparativa)" to "🛢️ 柴油价格（€/L · 对比基准）",
        "✓ Modo C10 REEV (Eléctrico + Gasolina 50 L)" to "✓ C10 增程 REEV 模式（纯电 + 50 L 汽油）",
        "Modo C10 BEV (100% Eléctrico) · Pulsa para cambiar a REEV" to "C10 纯电 BEV 模式 · 点击切换至增程 REEV",
        "Precios de Energía y Combustible" to "电价与燃油单价",
        "Se guardarán en el compañero y se trasladarán automáticamente al Qonecta Unit del coche." to "将保存在手机端，并自动同步至车机上的 Qonecta Unit。",
        "Guardar y enviar al Unit" to "保存并同步至车机",
        "✓ Tarifas guardadas y sincronizadas con Qonecta Unit" to "✓ 费率已保存并同步至 Qonecta Unit",
        "Cancelar" to "取消",
        "Viajes y Estadísticas (100 % Reales)" to "行程与统计（100% 实车数据）",
        "Trayecto en curso · Telemetría real C10" to "正在行驶 · C10 实时遥测",
        "Trayecto C10" to "C10 行程",
        "🔒 [OCULTO] " to "🔒 [已隐藏] ",
        "Conecta el móvil a Qonecta Unit en el coche para sincronizar tus viajes reales" to "连接手机与车机端 Qonecta Unit 即可同步您的真实行程记录",
        "● Sincronizado bidireccionalmente con Qonecta Unit (Móvil ↔ Coche)" to "● 已与 Qonecta Unit 双向同步（手机 ↔ 车机）",
        "ÚLTIMOS 30 DÍAS · EVOLUCIÓN Y AHORRO REAL" to "近 30 天 · 实际能耗与节省统计",
        "RECORRIDO" to "总里程",
        "MEDIA MES" to "月均电耗",
        "COSTE" to "总电费",
        "HISTORIAL DE VIAJES · PRIVACIDAD MÓVIL ↔ UNIT" to "历史行程 · 手机与车机隐私同步",
        "Si ocultas o eliminas un viaje aquí, se ocultará o eliminará automáticamente en el Qonecta Unit del coche." to "在此隐藏或删除某条行程后，车机端 Qonecta Unit 也会自动同步隐藏或删除。",
        "Aún no hay recorridos guardados (≥ 0,2 km). Al conducir tu C10 y poner P al aparcar, tus viajes reales se sincronizarán aquí." to "暂无已保存的行程（≥ 0.2 km）。驾驶您的 C10 并在驻车挂 P 挡后，真实行程将自动同步至此。",
        "👁 Mostrar en Unit y Móvil" to "👁 在车机和手机中显示",
        "👁 Ocultar por privacidad" to "👁 隐私隐藏",
        "Viaje visible de nuevo en Móvil y Unit" to "行程已在手机与车机端恢复显示",
        "Viaje oculto por privacidad en Móvil y Unit" to "已为隐私在手机与车机端隐藏该行程",
        "🗑 Eliminar" to "🗑 删除",
        "Eliminar viaje" to "删除行程",
        "¿Seguro que quieres eliminar este viaje permanentemente en el compañero y en el Qonecta Unit del coche?" to "确定要在手机 Companion 和车机 Qonecta Unit 中永久删除这条行程吗？",
        "Eliminar en ambos" to "两端同时删除",
        "Viaje eliminado en el móvil y en Qonecta Unit" to "已在手机和 Qonecta Unit 中删除该行程",
        "Casa · Home Assistant" to "家居 · Home Assistant",
        "● Domótica inteligente sincronizada con la llegada del C10" to "● 与 C10 到达自动联动的智能家居",
        "⚙️ Servidor HA" to "⚙️ HA 服务器",
        "🔄 Actualizar HA" to "🔄 刷新 HA",
        "📤 Enviar HA al C10" to "📤 同步 HA 至 C10",
        "pulsa «⚙️ Servidor HA» arriba para conectar tu Home Assistant real (y enviarlo al C10)" to "请点击上方「⚙️ HA 服务器」连接您的真实 Home Assistant（并同步至 C10）",
        "PANEL DOMÓTICO · GARAJE Y CARGADOR" to "智能家居面板 · 车库与充电桩",
        "🚪 Puerta Garaje" to "🚪 车库门",
        "Ejemplo · Home Assistant" to "示例 · Home Assistant",
        "Programado 00:00 h" to "定时 00:00",
        "💡 Luces Porche" to "💡 门廊照明",
        "Encendido automático" to "自动开启",
        "🌡️ Clima Salón" to "🌡️ 客厅空调",
        "21,5 °C · Bomba calor" to "21.5 °C · 热泵",
        "● ACTIVO / ABIERTO" to "● 运行中 / 已打开",
        "Apagar / Cerrar" to "关闭",
        "Activar ahora" to "立即触发",
        "SINCRONIZACIÓN CON QONECTA UNIT+ EXTENDED" to "与 QONECTA UNIT+ EXTENDED 同步",
        "Configura una sola vez la URL y el Token de Home Assistant en tu móvil y pulsa «📤 Enviar HA al C10». Así podrás abrir el garaje y controlar luces o wallbox directamente desde la pantalla del coche sin escribir tokens largos en el C10." to "只需在手机上配置一次 Home Assistant 的网址和访问令牌，然后点击「📤 同步 HA 至 C10」，即可直接在车机屏幕上开关车库门、灯光或充电桩，无需在车机上输入冗长密钥。",
        "Planificador de Ruta EV" to "EV 纯电路线规划",
        "ℹ️ Sin telemetría en vivo ahora mismo · Puedes enviar destinos igualmente: quedarán en cola para el planificador EV del C10 o abrirse en Google Maps." to "ℹ️ 当前暂无实时车机遥测 · 您仍可发送目的地：它们将排队等待发送至 C10 EV 规划器，或直接在 Google 地图中打开。",
        "ENVIAR DESTINO AL C10 O ABRIR EN GOOGLE MAPS" to "发送目的地至 C10 或在 Google 地图中打开",
        "🟢 Coche conectado: al pulsar «Enviar destino al C10», Qonecta Unit+ Extended calculará al instante la ruta real con relieve y paradas de carga CC." to "🟢 车机已连接：点击「发送目的地至 C10」后，Qonecta Unit+ Extended 将立即计算包含海拔坡度与直流快充站的真实纯电路线。",
        "💡 Consejo: también puedes pulsar «Compartir» desde Google Maps o WhatsApp y elegir «Qonecta Companion» para mandar el destino directamente al coche." to "💡 小技巧：您也可以在 Google 地图或聊天应用中点击「分享」，选择「Qonecta Companion」将位置直接发送至车机。",
        "Destino (ej. Madrid, Valencia, Santiago, Lisboa…)" to "目的地（例如：上海、北京、杭州、成都…）",
        "Parada de carga CC opcional (ej. Zunder, Ionity…)" to "可选直流快充途经点（例如：特来电、国家电网、星星充电…）",
        "🚗 Enviar destino al planificador del coche (C10)" to "🚗 发送目的地至车机路线规划（C10）",
        "Escribe un destino o pega un enlace de Google Maps" to "请输入目的地或粘贴地图分享链接",
        "🗺️ Abrir directamente en Google Maps / Android Auto" to "🗺️ 直接在 Google 地图 / Android Auto 中打开",
        "Escribe un destino para abrir la ruta" to "请输入目的地以开启导航",
        "RUTAS FAVORITAS CON CARGADORES ULTRARRÁPIDOS" to "常用超充路线推荐",
        "vía" to "经由",
        "Token de larga duración de Home Assistant" to "Home Assistant 长期访问令牌（Token）",
        "Conectar Home Assistant" to "连接 Home Assistant",
        "Guardar" to "保存",
        "⚡ Parada CC (18%→80%)" to "⚡ 直流快充站（18%→80%）",
        "Llegada 34%" to "到达余电 34%",
        "Escribe las 6 cifras o escanea el QR de la pantalla del coche" to "请输入 6 位数字或扫描车机屏幕上的二维码",
        "📷 QR leído · Vinculando con tu coche…" to "📷 已识别二维码 · 正在与车辆配对…",
        "🔗 Enviando PIN al coche…" to "🔗 正在向车机发送配对码…",
        "Coche" to "车辆",
        "Ruta" to "路线",
        "Viajes" to "行程",
        "Casa" to "家居",
        "Conexión" to "连接",
        "🔵 Emparejando con tu coche…" to "🔵 正在与车机配对…",
        "🟡 Buscando el coche…" to "🟡 正在搜索车机…",
        "⚪ En espera" to "⚪ 待机中",
        "🚗 Vincula tu Leapmotor C10" to "🚗 配对您的零跑 C10",
        "Conecta el móvil con la pantalla del coche para ver telemetría en vivo, viajes y enviar destinos." to "将手机与车机屏幕连接，即可查看实时遥测、历史行程并发送导航目的地。",
        "🔵 Elige el Bluetooth de tu coche" to "🔵 选择您车机的蓝牙设备",
        "Cambiar" to "更改",
        "Elegir" to "选择",
        "⚠️ Permisos recomendados:" to "⚠️ 建议授予以下权限：",
        "Bluetooth cercano" to "附近蓝牙设备",
        "Notificaciones" to "通知权限",
        "Abrir Maps automático" to "自动打开地图",
        "Sin ahorro batería" to "不限制后台电池",
        "En el coche pulsa «📱 Companion» y escanea el QR (recomendado) o escribe el PIN de 6 cifras:" to "在车机上点击「📱 Companion」并扫描二维码（推荐），或输入 6 位配对码：",
        "📷 Escanear QR del coche" to "📷 扫描车机二维码",
        "🔗 Vincular con PIN" to "🔗 使用配对码配对",
        "▶ Conectar" to "▶ 连接",
        "🔄 Reconectar" to "🔄 重新连接",
        "⏸ Pausar" to "⏸ 暂停",
        "🛋️ Configurar C10 desde el sofá" to "🛋️ 在家远程配置 C10",
        "Envía Home Assistant, tu lista IPTV y el color de barra lateral al coche sin teclear en la pantalla." to "无需在车机屏幕上打字，直接推送 Home Assistant、IPTV 直播源和侧边栏颜色。",
        "📷\nLeer QR" to "📷\n扫码配对",
        "🔑\nPIN manual" to "🔑\n手动配对码",
        "🗑\nOlvidar" to "🗑\n取消配对",
        "🚀 Actualizar Qonecta Unit (en el coche)" to "🚀 更新车机端 Qonecta Unit",
        "Envía el .apk por Wi-Fi Direct (~2 s) o Bluetooth al coche, verifica SHA-256, lo guarda en Descargas/QonectaUnit/ y abre Archivos en la pantalla para instalar con un toque." to "通过 Wi-Fi Direct（约 2 秒）或蓝牙将 .apk 发送至车机，自动校验 SHA-256 并保存至 Descargas/QonectaUnit/，随后自动在车机打开文件管理器供一键安装。",
        "📦 Enviar APK del móvil" to "📦 发送手机上的 APK",
        "📦 Enviar APK del móvil al coche (actualizar Unit)" to "📦 从手机发送 APK 到车机（更新 Unit）",
        "🌐 Buscar en qonecta.app" to "🌐 检查 qonecta.app 版本",
        "📱 Widget en tu pantalla de inicio" to "📱 手机桌面小组件",
        "Controla tu C10 sin abrir la app: botón de conexión, batería en vivo, cerrar/abrir inteligente, maletero, clima, localizar y órdenes por voz (4×3, 4×2 y 2×2)." to "无需打开应用即可控制 C10：快捷连接开关、实时电量、智能解闭锁、后备箱、空调、寻车及语音控制（支持 4×3、4×2 与 2×2 尺寸）。",
        "➕ Añadir widget a la pantalla de inicio" to "➕ 添加桌面小组件",
        "📋 Soporte, Logs y Comunidad" to "📋 支持、日志与社区",
        "Si necesitas reportar un fallo en qonecta.app, exporta los registros privados (sin contraseñas ni VIN) en un toque:" to "如需要在 qonecta.app 反馈问题，可一键导出隐私脱敏日志（不含密码和车架号 VIN）：",
        "📥 Logs del coche" to "📥 车机日志",
        "⏳ Solicitando registros en vivo a Qonecta Unit…" to "⏳ 正在向 Qonecta Unit 请求实时日志…",
        "⚠️ Sin conexión con el coche ni logs previos guardados. Conéctate una vez al C10 y se sincronizarán solos." to "⚠️ 车机未连接且暂无已保存日志。连接一次 C10 后日志将自动同步。",
        "📱 Log Companion" to "📱 Companion 日志",
        "Manuales" to "使用手册",
        "Ver aviso →" to "查看声明 →",
        "O introduce el PIN de 6 cifras mostrado en Qonecta Unit del coche:" to "或输入车机 Qonecta Unit 上显示的 6 位配对码：",
        "🔑 Re-emparejar con el coche" to "🔑 重新与车机配对",
        "Vincular" to "配对",
        "Entendido" to "知道了",
        "Elige el idioma de Qonecta Companion y del widget de pantalla de inicio:" to "选择 Qonecta Companion 与桌面小组件的显示语言：",
        "Automático (sistema)" to "自动（跟随系统）",
        "🇪🇸 Idioma configurado en Español" to "🇨🇳 语言已设为简体中文",
        "Cerrar" to "关闭",
        "Da permiso de Dispositivos cercanos y vuelve a pulsar" to "请授予「附近设备」权限后重试",
        "No hay dispositivos Bluetooth emparejados en el móvil" to "手机上未找到已配对的蓝牙设备",
        "Sin nombre" to "未命名",
        "¿Cuál es tu coche?" to "哪一台是您的车？",
        "☕ Apoyar Qonecta · por CharlysEV" to "☕ 支持 Qonecta · 作者 CharlysEV",
        "Qonecta Unit y Qonecta Companion se desarrollan de forma abierta e independiente para que disfrutes al máximo tu Leapmotor C10 sin suscripciones ni bloqueos.\n\nSi te gusta el proyecto y quieres invitar a un café o echar una mano:" to "Qonecta Unit 与 Qonecta Companion 以开放独立方式开发，只为让您无订阅、无限制地畅享零跑 C10。\n\n如果您喜欢本项目并希望请开发者喝杯咖啡或提供支持：",
        "💙 Apoyar por PayPal" to "💙 通过 PayPal 赞助",
        "☕ Invitar a un café en Ko-fi" to "☕ 在 Ko-fi 请喝杯咖啡",
        "⏳ Generando informe privado de Qonecta Companion…" to "⏳ 正在生成 Qonecta Companion 脱敏诊断报告…",
        "Ya hay una transferencia OTA en curso." to "当前已有 OTA 传输正在进行中。",
        "⚠️ Conecta primero Companion con el coche (arriba debe poner «● Conectado»)." to "⚠️ 请先将 Companion 连接到车机（上方状态须显示「● 已连接」）。",
        "No se pudo abrir el selector de archivos." to "无法打开文件选择器。",
        "🌐 Versiones en qonecta.app" to "🌐 qonecta.app 版本发布",
        "Las versiones públicas (CORE) se pueden descargar y enviar al coche en 1 toque desde aquí. Las betas privadas (Unit+ Extended) descárgalas primero en tu móvil desde qonecta.app y luego envíalas con «📦 Enviar APK del móvil»." to "公开版（CORE）可在此一键下载并发送至车机；内测版（Unit+ Extended）请先在手机上从 qonecta.app 下载，再使用「📦 发送手机上的 APK」传送。",
        "⏳ Consultando qonecta.app/api/releases…" to "⏳ 正在查询 qonecta.app/api/releases…",
        "🌐 Abrir qonecta.app (Beta Extended)" to "🌐 打开 qonecta.app（Beta 内测版）",
        "⬇ Descargar y enviar al coche" to "⬇ 下载并发送至车机",
        "⚠️ Conecta primero Companion con el coche para poder enviárselo." to "⚠️ 请先将 Companion 连接到车机，然后再发送 APK。",
        "¿Olvidar el coche?" to "取消配对当前车辆？",
        "Tendrás que volver a emparejar con un código nuevo." to "之后您需要使用新的 6 位配对码重新配对。",
        "Olvidar" to "取消配对",
        "Dar" to "授予",
        "📤 Compartir registros" to "📤 分享日志",
        "📋 Copiar" to "📋 复制",
        "Configurar C10 desde el sofá" to "远程配置 C10",
        "Enviar al coche" to "发送至车机",
        "✓ Configuración aplicada en tu Qonecta Unit del C10" to "✓ 配置已在您 C10 的 Qonecta Unit 上生效",
        "📌 Guardada en cola: se aplicará en tu C10 en cuanto conectes" to "📌 已加入队列：连接您的 C10 后将立即生效",
        "Aviso legal y uso experimental" to "法律声明与实验性使用须知",
        "Qonecta Companion y Qonecta Unit son proyectos gratuitos, independientes, de código abierto y carácter experimental creados por la comunidad. No tienen relación, patrocinio ni autorización de Leapmotor, Stellantis, Google ni Apple. El software se ofrece «tal cual» (AS IS) sin garantías; los autores no se hacen responsables de desperfectos, fallos o pérdida de garantía. Cada usuario actúa voluntariamente bajo su propio criterio y exclusiva responsabilidad." to "Qonecta Companion 与 Qonecta Unit 是社区创建的免费、独立、开源实验性项目，与零跑汽车（Leapmotor）、Stellantis、Google 或 Apple 无任何关联、赞助或授权关系。本软件按「原样」（AS IS）提供，不附带任何担保；作者不对任何损坏、故障或质保影响承担责任。每位用户均自愿自行决定安装使用并独自承担全部责任。",
        "✓ Entiendo y acepto" to "✓ 我已理解并同意",
        "Parada" to "途经站",
        "Rutas del coche" to "车机路线",
        "Rutas que manda el planificador de Qonecta Unit" to "由 Qonecta Unit 路线规划器发送的路线",
        "Ruta del coche: toca para abrir Google Maps" to "车机路线：轻点在 Google 地图中打开",
        "● Conectado a Qonecta Unit · esperando datos del coche…" to "● 已连接 Qonecta Unit · 正在等待车辆数据…",
        "vincula el coche en Conexión o entra en tu cuenta Leapmotor" to "请在「连接」中配对车辆或登录您的零跑账号",
        "🔗 Vincula con Qonecta Unit+ Extended para ver telemetría en vivo, viajes y enviar destinos" to "🔗 与 Qonecta Unit+ Extended 配对即可查看实时遥测、行程并发送导航目的地",
        "Vincular →" to "去配对 →",
        "Potencia —" to "功率 —",
        "⚡ Cargando" to "⚡ 充电中",
        "🔌 Enchufado" to "🔌 已插枪",
        " · 🔥 Acondicionando" to " · 🔥 正在预热/预冷",
        " · ❄️ Batería fría" to " · ❄️ 电池温度较低",
        "PUERTAS Y PRESIONES" to "车门与胎压",
        "Sin datos: aparecerán al configurar la cuenta Leapmotor" to "暂无数据：配置零跑账号后将自动显示",
        "CONTROL REMOTO · CUENTA LEAPMOTOR" to "远程控制 · 零跑账号",
        "⚙️ Botones" to "⚙️ 按钮显示",
        "Configura la cuenta abajo para poder abrir y cerrar el coche desde el móvil." to "请在下方配置账号，即可通过手机远程解闭锁及控制空调。",
        "Guarda el PIN del coche (abajo) para enviar órdenes." to "请在下方保存车辆 PIN 码以发送远程指令。",
        "Enviando orden al coche…" to "正在向车辆发送指令…",
        "Las órdenes van por la nube de Leapmotor, estés o no conectado a Qonecta Unit." to "无论是否连接到 Qonecta Unit，控制指令均通过零跑云端发送。",
        "Se detendrá la carga si estaba activa y se liberará el conector del cargador." to "若当前正在充电将会停止，并解锁释放充电枪插头。",
        "¿Seguro? La orden se envía al coche por la nube de Leapmotor." to "确定执行吗？该指令将通过零跑云端发送至您的车辆。",
        "Enviar" to "发送",
        "🔒 Cerrar" to "🔒 锁车",
        "🔓 Abrir" to "🔓 解锁",
        "🧳 Abrir maletero" to "🧳 开后备箱",
        "❄️ Clima 22 °C" to "❄️ 空调 22 °C",
        "⛔ Apagar clima" to "⛔ 关空调",
        "🌫️ Desempañar" to "🌫️ 除雾",
        "📍 Localizar" to "📍 寻车",
        "Has ocultado todos los botones de control remoto. Pulsa «⚙️ Botones» arriba para volver a mostrarlos." to "您已隐藏所有远程控制按钮。点击上方「⚙️ 按钮显示」可重新启用。",
        "⚡ CARGANDO CC · RÁPIDA" to "⚡ 直流快充中",
        "⚡ CARGANDO CA" to "⚡ 交流慢充中",
        "✅ CARGA COMPLETADA" to "✅ 充电已完成",
        "🔌 CABLE CONECTADO · EN ESPERA" to "🔌 充电枪已连接 · 等待中",
        "Batería lista: puedes desbloquear y retirar el cable." to "电池已就绪：您可以解锁并拔下充电枪。",
        "Sin flujo de potencia activo en este momento." to "当前暂无活跃充电功率输出。",
        "Leyendo tiempo restante desde el BMS del C10…" to "正在从 C10 BMS 读取剩余充电时间…",
        "🔌 Desbloquear cable" to "🔌 解锁充电枪",
        "Soltar cable" to "解锁拔枪",
        "✓ Carga actualizada" to "✓ 充电状态已更新",
        "Cierre y puertas: sin dato (necesita la cuenta Leapmotor)" to "门锁与车门：暂无数据（需登录零跑账号）",
        "puerta abierta" to "车门未关",
        "maletero abierto" to "后备箱未关",
        " y " to " 与 ",
        "🔒 Cerrado" to "🔒 已锁车",
        "🔓 Abierto (sin cerrar)" to "🔓 未上锁",
        "Cierre: sin dato" to "门锁：暂无数据",
        "CUENTA LEAPMOTOR" to "零跑账号",
        "Paso 1 de 3: importa el certificado de cliente" to "第 1/3 步：导入客户端证书",
        "Paso 2 de 3: entra con tu cuenta" to "第 2/3 步：登录您的账号",
        "Paso 3 de 3: elige tu coche" to "第 3/3 步：选择您的车辆",
        "Sesión caducada: vuelve a entrar" to "会话已过期：请重新登录",
        "Clave del servidor desconocida" to "未知的服务器密钥",
        "Último intento fallido" to "上次尝试失败",
        "Activa · en pausa mientras manda Qonecta Unit" to "已启用 · 当 Qonecta Unit 连接时暂停轮询",
        "Activa · leyendo…" to "已启用 · 正在读取…",
        "Es el mismo certificado que usas en Qonecta+. Elige el .crt y el .key a la vez, o un único .p12/.pfx." to "与您在 Qonecta+ 中使用的证书相同。请同时选择 .crt 与 .key，或选择单个 .p12/.pfx 文件。",
        "📄 Importar certificado" to "📄 导入证书",
        "🔑 Entrar con mi cuenta Leapmotor" to "🔑 登录我的零跑账号",
        "📄 Cambiar certificado" to "📄 更换证书",
        "🚗 Elegir coche" to "🚗 选择车辆",
        "Clave del servidor de Leapmotor" to "零跑服务器密钥",
        "Confiar" to "信任",
        "🔢 Cambiar PIN" to "🔢 修改 PIN 码",
        "🔢 Guardar PIN" to "🔢 保存 PIN 码",
        "🔄 Leer ahora" to "🔄 立即刷新",
        "Estado leído" to "状态已刷新",
        "🚗 Cambiar coche" to "🚗 切换车辆",
        "Cerrar sesión" to "退出登录",
        "¿Cerrar la sesión de Leapmotor?" to "确定退出零跑账号登录吗？",
        "El certificado se queda guardado. Tendrás que volver a poner tu contraseña." to "您的客户端证书仍会保留，下次需要重新输入账号密码。",
        "🔔 Notificación de carga en tiempo real" to "🔔 实时充电通知栏",
        "kW, % y aviso al terminar con botón para soltar cable" to "显示实时功率 kW、电量百分比及充满解锁按钮",
        "🔔 Notificación de carga activada" to "🔔 已开启实时充电通知",
        "🔕 Notificación de carga desactivada" to "🔕 已关闭实时充电通知",
        "La contraseña no se guarda. El certificado, la sesión y el PIN se guardan cifrados con el Keystore del móvil." to "系统从不保存您的登录密码；证书、会话与 PIN 码均通过手机 Keystore 加密存储。",
        "No hay selector de archivos en este móvil" to "此手机上未找到文件选择器",
        "No se pudo leer el archivo" to "无法读取文件",
        "✓ Certificado guardado" to "✓ 证书已保存",
        "Contraseña del certificado" to "证书密码",
        "Contraseña incorrecta" to "密码错误",
        "El certificado tiene contraseña" to "此证书受密码保护",
        "Probar" to "验证",
        "Correo de Leapmotor" to "零跑账号邮箱",
        "Contraseña" to "密码",
        "Entrar en Leapmotor" to "登录零跑账号",
        "Entrar" to "登录",
        "Escribe correo y contraseña" to "请输入邮箱和密码",
        "Entrando…" to "正在登录…",
        "La cuenta no tiene coches" to "该账号下未找到车辆",
        "PIN del coche (app Leapmotor)" to "车辆 PIN 码（零跑官方 App）",
        "PIN de las órdenes remotas" to "远程控制 PIN 码",
        "El mismo PIN que pide la app oficial de Leapmotor para abrir, cerrar o poner el clima. Se guarda cifrado." to "即零跑官方 App 中用于解锁、锁车或开启空调的安全 PIN 码，本应用会加密保存。",
        "✓ PIN guardado" to "✓ PIN 码已保存",
        "El PIN son de 4 a 12 cifras" to "PIN 码长度须为 4 至 12 位数字",
        "Del. izq" to "左前",
        "Del. der" to "右前",
        "Tras. izq" to "左后",
        "Tras. der" to "右后",
        "🔒 Cerrar coche" to "🔒 锁车",
        "🔓 Abrir coche" to "🔓 解锁",
        "❄️ Clima" to "❄️ 空调",
        "⚙️ Botones de control remoto" to "⚙️ 远程控制按钮设置",
        "Activa o desactiva los botones que quieras ver (se aplica a esta pantalla y al Widget). Útil para ocultar «Abrir maletero» si aparcas pegado a una pared." to "自由开启或隐藏需要显示的按钮（同时作用于本页面和桌面小组件）。靠墙停车时隐藏「开后备箱」尤为实用。",
        "Visible" to "显示",
        "Oculto" to "隐藏",
        "Guardar cambios" to "保存更改",
        "Auto" to "自动",
        "Ficha / Modelo ▾" to "车型 / 参数表 ▾",
        "🚗 Modelo Leapmotor y Ficha Técnica" to "🚗 零跑车型选择与官方参数",
        "🌐 Automático (según nube / C10 ProMax)" to "🌐 自动识别（云端车型 / 默认 C10 ProMax）",
        "Apunta al código QR que aparece en la pantalla de Qonecta Unit (coche)" to "请将镜头对准车机端 Qonecta Unit 屏幕上显示的二维码",
        "Concede permiso de cámara para escanear el QR o introduce el PIN de 6 cifras." to "请授予相机权限以扫描二维码，或直接输入 6 位配对码。",
        "QR detectado pero no es de Qonecta Unit. Apunta al QR de la pantalla del coche." to "检测到二维码，但它不是 Qonecta Unit 的配对码。请对准车机屏幕上的二维码。",
        "Abrir" to "解锁",
        "Cerrar" to "锁车",
        "Añadir widget a la pantalla de inicio" to "添加桌面小组件",
        "Mantén pulsado un hueco libre de tu pantalla de inicio → Widgets → busca «Qonecta Companion» y arrástralo (4×3 incluye los botones de control del coche, y puedes redimensionarlo a 4×2 o 2×2)." to "长按手机桌面空白处 → 小组件 → 找到「Qonecta Companion」并拖到桌面（4×3 含全部远程控车按钮，也可自由调整为 4×2 或 2×2）。",
        "Sin vincular" to "未配对",
        "Conectando…" to "连接中…",
        "Emparejando…" to "配对中…",
        "Buscando coche…" to "搜索车机…",
        "En espera" to "待机中",
        "VINCULAR" to "去配对",
        "CONECTAR" to "连接",
        "PAUSAR" to "暂停",
        "Toca para vincular" to "轻点去配对",
        "Conectado" to "已连接",
        "Esperando al C10…" to "等待 C10…",
        "Toca para conectar" to "轻点连接",
        "⚡ CC" to "⚡ 直流",
        "⚡ CA" to "⚡ 交流",
        "✅ Carga completa · 🔌 Cable" to "✅ 充电完成 · 🔌 已插枪",
        "🔌 Enchufado · en espera" to "🔌 已插枪 · 等待中",
        " · 🔥 Acond." to " · 🔥 温控中",
        " · ❄️ Fría" to " · ❄️ 低温",
        "Sesión Leapmotor caducada" to "零跑会话已过期",
        "Toca para activar cuenta y PIN" to "轻点配置账号与 PIN 码",
        "Listo" to "就绪",
        "Portón" to "后备箱",
        "Frío" to "制冷",
        "Calor" to "制热",
        "Clima" to "空调",
        "Ubicar" to "寻车",
        "Cable" to "充电枪",
        "Voz" to "语音",
        "Conexión con el coche pausada" to "车机连接已暂停",
        "Buscando tu C10…" to "正在搜索您的 C10…",
        "Actualizando estado del coche…" to "正在刷新车辆状态…",
        "✓ Estado actualizado" to "✓ 状态已更新",
        "No se pudo actualizar" to "无法刷新状态",
        "Acción oculta en Ajustes de control remoto" to "该操作已在远程控制设置中被隐藏",
        "Tu sesión de Leapmotor ha caducado. Abre «Mi coche» para volver a iniciar sesión." to "您的零跑登录会话已过期，请打开「车辆」标签页重新登录。",
        "Abrir Mi coche" to "打开车辆页面",
        "Activar control remoto" to "启用远程控制",
        "Para usar los botones del widget (cerrar, abrir, maletero, clima, localizar y voz), configura tu cuenta Leapmotor y guarda tu PIN en la pestaña «Coche»." to "要使用小组件控车按钮（锁车、解锁、后备箱、空调、寻车与语音），请在「车辆」标签页中配置您的零跑账号并保存 PIN 码。",
        "Configurar ahora" to "立即配置",
        "Último estado conocido: abierto." to "上次已知状态：未锁。",
        "Último estado conocido: cerrado." to "上次已知状态：已锁。",
        "🧳 Maletero" to "🧳 后备箱",
        "❄️ Clima del coche" to "❄️ 车内空调",
        "Encender clima" to "开启空调",
        "⛔ Apagar clima" to "⛔ 关闭空调",
        "Buscando la posición del coche…" to "正在获取车辆位置…",
        "No se pudo localizar: " to "定位失败：",
        "📍 Localizar el coche" to "📍 寻车定位",
        "El coche no ha enviado coordenadas GPS ahora mismo. Puedes hacer sonar el claxon y parpadear las luces." to "车辆暂未上传当前 GPS 坐标，您可以远程鸣笛闪灯寻车。",
        "Pitar y luces" to "鸣笛闪灯",
        "📍 Posición del coche" to "📍 车辆位置",
        "🗺️ Ver en el mapa" to "🗺️ 在地图中查看",
        "📣 Pitar y luces" to "📣 鸣笛闪灯",
        "Di: «cierra el coche», «abre el maletero», «clima a 21» o «localiza el coche»" to "可说：«cierra el coche»、«abre el maletero» 或用语音控制锁车、后备箱与空调",
        "No hay reconocimiento de voz disponible en este móvil." to "此手机暂不支持语音识别。",
        "No entendí la orden. Prueba con «cierra el coche», «abre el maletero», «clima a 21», «desempaña» o «localiza el coche»." to "未能识别指令。请重试说出锁车、开后备箱、空调或寻车指令。",
        "🎙️ Reintentar" to "🎙️ 重试",
        "La orden se enviará al coche a través de la nube de Leapmotor." to "该指令将通过零跑云端发送至您的车辆。",
        "hace un momento" to "刚刚",
        "ahora mismo" to "刚刚",
        "Aceptar" to "确定",
        "Qonecta Companion" to "Qonecta Companion",
        "En espera · Se conectará automáticamente al detectar el Bluetooth del coche." to "待命 · 检测到车辆蓝牙后将自动连接。",
        "No se encontró el coche para emparejar. Pulsa «▶ Conectar» cerca del coche." to "未找到可配对的车辆。请在车内点击「▶ 连接」。",
        "🔵 En espera del Bluetooth del coche" to "🔵 等待车辆蓝牙连接",
        "Sin notificación fija: empezará a buscar automáticamente en cuanto el móvil conecte al Bluetooth del coche." to "无常驻通知：手机连上车辆蓝牙后将自动开始搜索车机。",
        "🔋 Auto-buscar solo por Bluetooth" to "🔋 仅在车辆蓝牙连接时自动搜索",
        "Sin notificación fija en casa: arranca al subir al coche y se para al bajar." to "平时在家不显示常驻通知：上车自动连接，下车自动停止。",
    )

    private val rPrepare = Regex("""^⏳ Preparando envío de (.+) al coche…$""")
    private val rCarStage = Regex("""^Estado en el coche: (.+) \((\d+)%\)$""")
    private val rSendErr = Regex("""^⚠️ Error al enviar actualización al coche: (.+)$""")
    private val rSendingProgress = Regex("""^🚀 Enviando al coche por (.+): (\d+)% \((.+) / (.+) MB\)…$""")
    private val rServiceBlocked = Regex("""^Android no dejó arrancar el servicio: (.+)$""")
    private val rBgBlocked = Regex("""^Android no dejó arrancar la conexión en segundo plano: (.+)$""")
    private val rConnectedCarTrp = Regex("""^Conectado con (.+) por (.+) · Datos y Rutas BT activos$""")
    private val rConnectingTrp = Regex("""^Conectando por (.+)…$""")
    private val rPairedWith = Regex("""^¡Emparejado con (.+)! Ya puedes mandar rutas y actualizaciones en 1 toque\.$""")
    private val rRejected = Regex("""^El coche rechazó la conexión \((.+)\)\.$""")
    private val rDurEta = Regex("""^(.+) restantes \(~(.+)\)$""")
    private val rDurOnly = Regex("""^(.+) restantes$""")
    private val rHvBatTemp = Regex("""^🌡️ Batería HV: ([^·]+)(.*)$""")
    private val rHvBatWidget = Regex("""^Bat HV ([^·]+)(.*)$""")
    private val rActTime = Regex("""^Act\. (.+)$""")
    private val rChargeDone = Regex("""^✅ Carga completada · (.+)$""")
    private val rServerKey1 = Regex("""^El servidor de Leapmotor presenta una clave nueva \(huella (.+)\)\. Acéptala solo si te fías\.$""")
    private val rServerKey2 = Regex("""^El servidor presenta otra clave \(huella (.+)\)\. Acéptala solo si sabes que Leapmotor ha cambiado su certificado\.$""")
    private val rTrustKey = Regex("""^Confiar en la clave nueva \((.+)\)$""")
    private val rSetupReq = Regex("""^Falta configurar: (.+)$""")
    private val rInvalidCert = Regex("""^Certificado o clave no válidos \((.+)\)$""")
    private val rBadFmt = Regex("""^Formato no reconocido \((.+)\)\.$""")
    private val rGh404 = Regex("""^No encontrado \(HTTP 404\)\. Verifica el nombre (.+) o que el Token tenga permiso 'repo' / 'Contents: Read'\.$""")
    private val rGh403 = Regex("""^Acceso denegado \(HTTP (\d+)\)\. Verifica que el Token PAT de GitHub sea válido\.$""")
    private val rGhHttp = Regex("""^GitHub devolvió HTTP (\d+)$""")
    private val rDownloading = Regex("""^Descargando (.+): (\d+)%$""")
    private val rInstallerOpened = Regex("""^Instalador de Android abierto para (.+)$""")
    private val rInstallErr = Regex("""^Error al iniciar instalación: (.+)$""")
    private val rPortalOpened = Regex("""^🟢 <b>Abierto desde (.+):</b> Descarga e instalación directa habilitada\.<br>👉 Pulsa el <b>Botón 1 \(Verde\)</b> para descargar e instalar Qonecta Unit, o el <b>Botón 2 \(Amarillo\)</b> si tienes el APK en un Pendrive USB\.$""")
    private val rPortalH1 = Regex("""^🚗 Instalador Qonecta Unit · (.+)$""")
    private val rPortalSub = Regex("""^Conectado a <b>(.+)</b> · Paquete: <b>(.+)</b>$""")
    private val rPortalBtn3 = Regex("""^📦 3\. Enlace Directo Alternativo \((.+)\)$""")
    private val rPortalGuide = Regex("""(?s)1️⃣ Guarda <code>(.+?)</code> en tu pendrive USB.*""")
    private val rInstallNotDone = Regex("""^No se completó la instalación \((.+)\)$""")
    private val rReadyFile = Regex("""^Archivo preparado: (.+) \(v(.+) · (.+)\)$""")
    private val rDownloadedApk = Regex("""^✅ Descargada (.+)\. ¡Pulsa «Siguiente paso ▶»!$""")
    private val rDownloadFail = Regex("""^⚠️ Error al descargar: (.+)$""")
    private val rSaveUsbApk = Regex("""^💾 Guardar (.+) en Pendrive USB$""")
    private val rCopyPortal = Regex("""^📋 Copiar dirección \((.+)\)$""")
    private val rCopiedAddr = Regex("""^Dirección copiada: (.+)$""")
    private val rBtChosen = Regex("""^🔵 Bluetooth seleccionado: (.+)$""")
    private val rHotspotReady = Regex("""(?s)^🟢 ¡Hotspot activo detectado \((.+)\)!\nServidor :8788 listo\..*$""")
    private val rServerReady = Regex("""(?s)^🟡 Servidor :8788 listo \(IP actual: (.+)\)\.\nEnciende el «Punto de acceso / Hotspot».*$""")
    private val rRadarHit = Regex("""(?s)^🟢 ¡SINCRONIZADO EN VIVO! Tu Leapmotor C10 \((.+)\) acaba de abrir el Portal en (.+)\.\n.*$""")
    private val rRadarWait = Regex("""(?s)^📡 Radar en vivo: esperando a que escribas http://(.+):8788/portal en Vivaldi.*$""")
    private val rConnectedVia = Regex("""^Conectado con (.+) vía (.+?)( \(v.+\))?$""")
    private val rStatusMsg = Regex("""^🟡 Estado actual: (.+)$""")
    private val rDoor3D = Regex("""^Puerta (.+) (ABIERTA|CERRADA) en el modelo 3D$""")
    private val rBoot3D = Regex("""^Portón del maletero (ABIERTO|CERRADO) en el modelo 3D$""")
    private val rLiveC10Card = Regex("""^SESIÓN EN VIVO C10 \((.+)\) · BATERÍA (\d+)% \((\d+) KM\)$""")
    private val rOngoingTrip = Regex("""^(.+) km en curso · (\d+) min · (.+)°C ext\.$""")
    private val rFinishedTrip = Regex("""^(.+) km · (\d+) min · media (.+) km/h$""")
    private val rVisibleCount = Regex("""^(\d+) visibles$""")
    private val rSavedVs = Regex("""^💰 Ahorro frente a Gasolina \((.+) €/L\): \+(.+) €  ·  Frente a Diésel \((.+) €/L\): \+(.+) €$""")
    private val rHidePrivate = Regex("""^🔓 Ocultar privados \((\d+)\)$""")
    private val rShowHidden = Regex("""^🔒 Mostrar ocultos \((\d+)\)$""")
    private val rHiddenHint = Regex("""^Tienes (\d+) viaje\(s\) oculto\(s\) por privacidad\..*$""")
    private val rHaConnected = Regex("""^● Conectado a (.+)$""")
    private val rRealSoc = Regex("""^🟢 Batería real del C10: (\d+)% \((\d+) km\) · Envía cualquier destino al planificador EV del coche o ábrelo en Google Maps\.$""")
    private val rStartSoc = Regex("""^Salida (\d+)%$""")
    private val rDestSent = Regex("""^🚗 Destino «(.+)» enviado al planificador del C10$""")
    private val rDestQueued = Regex("""^📌 Destino «(.+)» guardado en cola: se enviará al C10 en cuanto conectes$""")
    private val rConnectedTitle = Regex("""^🟢 Conectado con (.+)$""")
    private val rConnectingTitle = Regex("""^🔵 Conectando con (.+)…$""")
    private val rCarVersion = Regex("""^Versión actual en el coche: v(.+)\. $""")
    private val rLastCarLog = Regex("""^✓ Último log guardado del coche \((.+) · (.+) KB\)$""")
    private val rPreparingDisplay = Regex("""^⏳ Preparando (.+) desde el móvil…$""")
    private val rNoPublicReleases = Regex("""^⚠️ No hay versiones públicas disponibles ahora mismo(.*)\. Usa «🌐 Abrir qonecta\.app» para descargar el APK\.$""")
    private val rLastChars = Regex("""(?s)^… \(mostrando últimos 6\.000 caracteres de (\d+)\)\n\n$""")
    private val rLogsCopied = Regex("""^Registros copiados al portapapeles \((.+)\)$""")
    private val rShareErr = Regex("""^No se pudo compartir: (.+)$""")
    private val rRouteWaypoints = Regex("""^(.+) · (\d+) parada\(s\) de carga$""")
    private val rRouteLeg = Regex("""^(.+) \(siguiente tramo hacia (.+)\)$""")
    private val rSrcUnit = Regex("""^● Manda Qonecta Unit · datos en vivo del coche \((.+)\)$""")
    private val rSrcAccount = Regex("""^● Manda tu cuenta Leapmotor · dato del coche (.+)$""")
    private val rSrcOffline = Regex("""^● Sin conexión con el coche · (.+)$""")
    private val rHvacKw = Regex("""^ · clima (.+) kW$""")
    private val rPowerKw = Regex("""^Potencia (.+) kW$""")
    private val rCabinTemp = Regex("""^ · interior (.+) °C$""")
    private val rAtKw = Regex("""^ a (.+)$""")
    private val rAccountRel = Regex("""^Según tu cuenta Leapmotor · (.+)$""")
    private val rChargingEta = Regex("""^⏱️ (.+) restantes · Fin aprox\. (.+)$""")
    private val rChargingRem = Regex("""^⏱️ (.+) restantes$""")
    private val rCmdOk = Regex("""^✓ (.+): confirmado por el coche$""")
    private val rCmdTimeout = Regex("""^(.+): enviada, pero el coche no la confirmó a tiempo$""")
    private val rCmdSending = Regex("""^Enviando «(.+)»…$""")
    private val rCmdNoAck = Regex("""^(.+) enviada \(sin confirmación inmediata\)$""")
    private val rAccountActive = Regex("""^Activa · (.+)$""")
    private val rSignedIn = Regex("""^✓ Sesión iniciada · (.+)$""")
    private val rSignInErr = Regex("""^No se pudo entrar: (.+)$""")
    private val rAgoS = Regex("""^hace (\d+) s$""")
    private val rAgoMin = Regex("""^hace (\d+) min$""")
    private val rAgoH = Regex("""^hace (\d+) h$""")
    private val rAgoD = Regex("""^hace (\d+) d$""")
    private val rWidgetLive = Regex("""^● En vivo desde Qonecta Unit \((.+) · (.+)\)$""")
    private val rLastLoc = Regex("""^Última posición recibida (.+)\.$""")
    private val rCmdCheck = Regex("""^✓ (.+)$""")

    private fun translateThermalTag(tag: String): String {
        var t = tag
        t = t.replace(" · 🔥 Acondicionando", " · 🔥 正在预热/预冷")
        t = t.replace(" · ❄️ Batería fría", " · ❄️ 电池温度较低")
        t = t.replace(" · 🔥 Acond.", " · 🔥 温控中")
        t = t.replace(" · ❄️ Fría", " · ❄️ 低温")
        return t
    }

    private fun translateDynamic(es: String): String? {
        rPrepare.matchEntire(es)?.let { return "⏳ 正在准备将 ${it.groupValues[1]} 发送至车机…" }
        rCarStage.matchEntire(es)?.let { return "车机状态：${it.groupValues[1]}（${it.groupValues[2]}%）" }
        rSendErr.matchEntire(es)?.let { return "⚠️ 向车机发送更新失败：${it.groupValues[1]}" }
        rSendingProgress.matchEntire(es)?.let {
            return "🚀 正在通过 ${it.groupValues[1]} 发送至车机：${it.groupValues[2]}%（${it.groupValues[3]} / ${it.groupValues[4]} MB）…"
        }
        rServiceBlocked.matchEntire(es)?.let { return "Android 阻止启动服务：${it.groupValues[1]}" }
        rBgBlocked.matchEntire(es)?.let { return "Android 阻止启动后台连接：${it.groupValues[1]}" }
        rConnectedCarTrp.matchEntire(es)?.let { return "已通过 ${it.groupValues[2]} 连接 ${it.groupValues[1]} · 数据与蓝牙路线已激活" }
        rConnectingTrp.matchEntire(es)?.let { return "正在通过 ${it.groupValues[1]} 连接…" }
        rPairedWith.matchEntire(es)?.let { return "已与 ${it.groupValues[1]} 配对！现在可一键发送路线与更新。" }
        rRejected.matchEntire(es)?.let { return "车机拒绝了连接（${it.groupValues[1]}）。" }
        rDurEta.matchEntire(es)?.let { return "剩余 ${it.groupValues[1]}（约 ${it.groupValues[2]}）" }
        rDurOnly.matchEntire(es)?.let { return "剩余 ${it.groupValues[1]}" }
        rHvBatTemp.matchEntire(es)?.let { return "🌡️ 高压电池：${it.groupValues[1]}${translateThermalTag(it.groupValues[2])}" }
        rHvBatWidget.matchEntire(es)?.let { return "高压电池 ${it.groupValues[1]}${translateThermalTag(it.groupValues[2])}" }
        rActTime.matchEntire(es)?.let { return "更新于 ${it.groupValues[1]}" }
        rChargeDone.matchEntire(es)?.let { return "✅ 充电已完成 · ${it.groupValues[1]}" }
        rServerKey1.matchEntire(es)?.let { return "零跑服务器提供了新密钥（指纹 ${it.groupValues[1]}）。仅在信任时接受。" }
        rServerKey2.matchEntire(es)?.let { return "服务器提供了不同密钥（指纹 ${it.groupValues[1]}）。仅在确认零跑轮换了证书时接受。" }
        rTrustKey.matchEntire(es)?.let { return "信任新密钥（${it.groupValues[1]}）" }
        rSetupReq.matchEntire(es)?.let { return "尚需配置：${it.groupValues[1]}" }
        rInvalidCert.matchEntire(es)?.let { return "证书或密钥无效（${it.groupValues[1]}）" }
        rBadFmt.matchEntire(es)?.let { return "无法识别的格式（${it.groupValues[1]}）。" }
        rGh404.matchEntire(es)?.let { return "未找到（HTTP 404）。请检查仓库 ${it.groupValues[1]} 或确认 Token 拥有 'repo' / 'Contents: Read' 权限。" }
        rGh403.matchEntire(es)?.let { return "拒绝访问（HTTP ${it.groupValues[1]}）。请检查 GitHub PAT Token 是否有效。" }
        rGhHttp.matchEntire(es)?.let { return "GitHub 返回 HTTP ${it.groupValues[1]}" }
        rDownloading.matchEntire(es)?.let { return "正在下载 ${it.groupValues[1]}：${it.groupValues[2]}%" }
        rInstallerOpened.matchEntire(es)?.let { return "已为 ${it.groupValues[1]} 打开 Android 安装程序" }
        rInstallErr.matchEntire(es)?.let { return "启动安装失败：${it.groupValues[1]}" }
        rPortalOpened.matchEntire(es)?.let {
            return "🟢 <b>已从 ${it.groupValues[1]} 打开：</b>已启用直接下载与安装。<br>👉 点击<b>按钮 1（绿色）</b>下载并安装 Qonecta Unit；若 APK 在 U 盘中，请点击<b>按钮 2（黄色）</b>。"
        }
        rPortalH1.matchEntire(es)?.let { return "🚗 Qonecta Unit 安装器 · ${it.groupValues[1]}" }
        rPortalSub.matchEntire(es)?.let { return "已连接至 <b>${it.groupValues[1]}</b> · 安装包：<b>${it.groupValues[2]}</b>" }
        rPortalBtn3.matchEntire(es)?.let { return "📦 3. 备用直链（${it.groupValues[1]}）" }
        rPortalGuide.matchEntire(es)?.let { m ->
            val apk = m.groupValues[1]
            return """
                <b>💡 如何使用按钮 2（黄色）从 U 盘安装：</b><br>
                1️⃣ 将 <code>$apk</code> 保存到您的 U 盘，并插入中央扶手箱下方的 USB 数据口。<br>
                2️⃣ 点击上方黄色按钮 <b>「📁 2. 打开车机文件」</b>。<br>
                3️⃣ 在车机「文件」窗口左侧栏中选择您的 <b>U 盘</b>。<br>
                4️⃣ <span class="hl">关键技巧：千万不要点击文件图标正中央。</span>请点击<b>小预览图标（APK 图标角落的双对角箭头 &#x2922;）</b>即可直接打开系统安装器。
            """.trimIndent()
        }
        rInstallNotDone.matchEntire(es)?.let { return "安装未完成（${it.groupValues[1]}）" }
        rReadyFile.matchEntire(es)?.let { return "文件已就绪：${it.groupValues[1]}（v${it.groupValues[2]} · ${it.groupValues[3]}）" }
        rDownloadedApk.matchEntire(es)?.let { return "✅ 已下载 ${it.groupValues[1]}。请点击「下一步 ▶」！" }
        rDownloadFail.matchEntire(es)?.let { return "⚠️ 下载失败：${it.groupValues[1]}" }
        rSaveUsbApk.matchEntire(es)?.let { return "💾 将 ${it.groupValues[1]} 保存至 U 盘" }
        rCopyPortal.matchEntire(es)?.let { return "📋 复制地址（${it.groupValues[1]}）" }
        rCopiedAddr.matchEntire(es)?.let { return "已复制地址：${it.groupValues[1]}" }
        rBtChosen.matchEntire(es)?.let { return "🔵 已选蓝牙：${it.groupValues[1]}" }
        rHotspotReady.matchEntire(es)?.let {
            return "🟢 已检测到活跃热点（${it.groupValues[1]}）！\n本地服务 :8788 已就绪。请将 C10 的 Wi-Fi 连上手机后点击「下一步 ▶」。"
        }
        rServerReady.matchEntire(es)?.let {
            return "🟡 本地服务 :8788 已就绪（当前 IP：${it.groupValues[1]}）。\n请开启手机「个人热点 / Hotspot」以供车机连接。"
        }
        rRadarHit.matchEntire(es)?.let {
            return "🟢 实时同步成功！您的零跑 C10（${it.groupValues[1]}）刚已在 ${it.groupValues[2]} 打开安装门户。\n现在请在 C10 屏幕上点击黄色按钮「打开车机文件」，再点击双箭头 ⤢。"
        }
        rRadarWait.matchEntire(es)?.let {
            return "📡 实时雷达：正在等待您在车机 Vivaldi 中输入 http://${it.groupValues[1]}:8788/portal…\n（一旦 C10 访问该页面，此处会自动变为绿色）。"
        }
        rConnectedVia.matchEntire(es)?.let {
            return "已通过 ${it.groupValues[2]}${it.groupValues[3]} 连接 ${it.groupValues[1]}"
        }
        rStatusMsg.matchEntire(es)?.let { return "🟡 当前状态：${it.groupValues[1]}" }
        rDoor3D.matchEntire(es)?.let {
            val door = translateDoorLabel(it.groupValues[1])
            val st = if (it.groupValues[2] == "ABIERTA") "已打开" else "已关闭"
            return "3D 模型中的${door}车门$st"
        }
        rBoot3D.matchEntire(es)?.let {
            val st = if (it.groupValues[1] == "ABIERTO") "已打开" else "已关闭"
            return "3D 模型中的后备箱尾门$st"
        }
        rLiveC10Card.matchEntire(es)?.let {
            return "C10 实时会话（${it.groupValues[1]}）· 电量 ${it.groupValues[2]}%（${it.groupValues[3]} KM）"
        }
        rOngoingTrip.matchEntire(es)?.let {
            return "当前行驶 ${it.groupValues[1]} km · ${it.groupValues[2]} 分钟 · 车外 ${it.groupValues[3]}°C"
        }
        rFinishedTrip.matchEntire(es)?.let {
            return "${it.groupValues[1]} km · ${it.groupValues[2]} 分钟 · 均速 ${it.groupValues[3]} km/h"
        }
        rVisibleCount.matchEntire(es)?.let { return "显示 ${it.groupValues[1]} 条" }
        rSavedVs.matchEntire(es)?.let {
            return "💰 对比汽油（${it.groupValues[1]} €/L）节省：+${it.groupValues[2]} €  ·  对比柴油（${it.groupValues[3]} €/L）节省：+${it.groupValues[4]} €"
        }
        rHidePrivate.matchEntire(es)?.let { return "🔓 隐藏隐私行程（${it.groupValues[1]}）" }
        rShowHidden.matchEntire(es)?.let { return "🔒 显示隐藏行程（${it.groupValues[1]}）" }
        rHiddenHint.matchEntire(es)?.let {
            return "您有 ${it.groupValues[1]} 条已隐藏的隐私行程。点击上方「🔒 显示隐藏行程」即可查看或恢复。"
        }
        rHaConnected.matchEntire(es)?.let { return "● 已连接至 ${it.groupValues[1]}" }
        rRealSoc.matchEntire(es)?.let {
            return "🟢 零跑 C10 真实电量：${it.groupValues[1]}%（${it.groupValues[2]} km）· 可发送任意目的地至车机 EV 规划器或在 Google 地图中打开。"
        }
        rStartSoc.matchEntire(es)?.let { return "出发电量 ${it.groupValues[1]}%" }
        rDestSent.matchEntire(es)?.let { return "🚗 目的地「${it.groupValues[1]}」已发送至 C10 路线规划" }
        rDestQueued.matchEntire(es)?.let { return "📌 目的地「${it.groupValues[1]}」已加入队列：连接 C10 后将立即发送" }
        rConnectedTitle.matchEntire(es)?.let { return "🟢 已连接 ${it.groupValues[1]}" }
        rConnectingTitle.matchEntire(es)?.let { return "🔵 正在连接 ${it.groupValues[1]}…" }
        rCarVersion.matchEntire(es)?.let { return "车机当前版本：v${it.groupValues[1]}。" }
        rLastCarLog.matchEntire(es)?.let { return "✓ 最近保存的车机日志（${it.groupValues[1]} · ${it.groupValues[2]} KB）" }
        rPreparingDisplay.matchEntire(es)?.let { return "⏳ 正在从手机准备 ${it.groupValues[1]}…" }
        rNoPublicReleases.matchEntire(es)?.let {
            return "⚠️ 暂无可用的公开版本${it.groupValues[1]}。请点击「🌐 打开 qonecta.app」下载 APK。"
        }
        rLastChars.matchEntire(es)?.let { return "…（显示总计 ${it.groupValues[1]} 字符的最后 6,000 个字符）\n\n" }
        rLogsCopied.matchEntire(es)?.let { return "日志已复制到剪贴板（${it.groupValues[1]}）" }
        rShareErr.matchEntire(es)?.let { return "无法分享：${it.groupValues[1]}" }
        rRouteWaypoints.matchEntire(es)?.let { return "${it.groupValues[1]} · ${it.groupValues[2]} 个充电途经站" }
        rRouteLeg.matchEntire(es)?.let { return "${it.groupValues[1]}（下一段前往 ${it.groupValues[2]}）" }
        rSrcUnit.matchEntire(es)?.let { return "● 数据源自 Qonecta Unit · 实车直连（${it.groupValues[1]}）" }
        rSrcAccount.matchEntire(es)?.let { return "● 数据源自零跑账号 · 车辆更新于 ${it.groupValues[1]}" }
        rSrcOffline.matchEntire(es)?.let { return "● 未连接车机 · ${it.groupValues[1]}" }
        rHvacKw.matchEntire(es)?.let { return " · 空调 ${it.groupValues[1]} kW" }
        rPowerKw.matchEntire(es)?.let { return "功率 ${it.groupValues[1]} kW" }
        rCabinTemp.matchEntire(es)?.let { return " · 车内 ${it.groupValues[1]} °C" }
        rAtKw.matchEntire(es)?.let { return " · ${it.groupValues[1]}" }
        rAccountRel.matchEntire(es)?.let { return "来自您的零跑账号 · ${it.groupValues[1]}" }
        rChargingEta.matchEntire(es)?.let { return "⏱️ 剩余 ${it.groupValues[1]} · 预计结束 ${it.groupValues[2]}" }
        rChargingRem.matchEntire(es)?.let { return "⏱️ 剩余 ${it.groupValues[1]}" }
        rCmdOk.matchEntire(es)?.let { return "✓ ${it.groupValues[1]}：车辆已确认执行" }
        rCmdTimeout.matchEntire(es)?.let { return "${it.groupValues[1]}：已发送，但车辆未及时回执确认" }
        rCmdSending.matchEntire(es)?.let { return "正在发送「${it.groupValues[1]}」…" }
        rCmdNoAck.matchEntire(es)?.let { return "${it.groupValues[1]} 已发送（暂未收到即时确认）" }
        rAccountActive.matchEntire(es)?.let { return "已启用 · ${it.groupValues[1]}" }
        rSignedIn.matchEntire(es)?.let { return "✓ 已登录 · ${it.groupValues[1]}" }
        rSignInErr.matchEntire(es)?.let { return "无法登录：${it.groupValues[1]}" }
        rAgoS.matchEntire(es)?.let { return "${it.groupValues[1]} 秒前" }
        rAgoMin.matchEntire(es)?.let { return "${it.groupValues[1]} 分钟前" }
        rAgoH.matchEntire(es)?.let { return "${it.groupValues[1]} 小时前" }
        rAgoD.matchEntire(es)?.let { return "${it.groupValues[1]} 天前" }
        rWidgetLive.matchEntire(es)?.let { return "● 来自 Qonecta Unit 实时数据（${it.groupValues[1]} · ${it.groupValues[2]}）" }
        rLastLoc.matchEntire(es)?.let { return "上次位置接收于 ${it.groupValues[1]}。" }
        rCmdCheck.matchEntire(es)?.let { return "✓ ${it.groupValues[1]}" }
        return null
    }
}

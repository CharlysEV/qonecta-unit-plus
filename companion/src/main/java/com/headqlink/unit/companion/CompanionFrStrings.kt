package com.headqlink.unit.companion

/**
 * French catalog of Qonecta Companion, keyed by the Spanish text each tr(...) call receives, so the existing calls stay
 * unchanged (same approach as CompanionZhStrings). A text that carries runtime values is a template: {0}, {1}…
 * stand for those values in the order they appear in the Spanish text, and {{ }} are literal braces.
 * Add a new text by hand in the same form; a text with no entry falls back to English.
 */
internal object CompanionFrStrings {

    /** The French text for [es], the Spanish text a tr(...) call received, or null when there is none. */
    fun translate(es: String): String? {
        exact[es]?.let { return it }
        for (template in templates) template.match(es)?.let { return it }
        return null
    }

    private val HOLE = Regex("""\{\{|\}\}|\{(\d+)\}""")

    /** Runtime values that are themselves Spanish words, replaced wherever they stand in a value. */
    private val VALUES = mapOf("ABIERTA" to "OUVERTE", "CERRADA" to "FERMÉE", "ABIERTO" to "OUVERT", "CERRADO" to "FERMÉ")
    private val VALUE_WORD = Regex("\\b(" + VALUES.keys.joinToString("|") + ")\\b")

    private class Template(es: String, private val fr: String) {
        private val prefix: String
        private val regex: Regex
        private val groupOf = HashMap<Int, Int>()

        init {
            val pattern = StringBuilder()
            var literal = StringBuilder()
            var start = 0
            for (m in HOLE.findAll(es)) {
                literal.append(es, start, m.range.first)
                start = m.range.last + 1
                when (m.value) {
                    "{{" -> literal.append('{')
                    "}}" -> literal.append('}')
                    else -> {
                        if (literal.isNotEmpty()) pattern.append(Regex.escape(literal.toString()))
                        literal = StringBuilder()
                        groupOf[m.groupValues[1].toInt()] = groupOf.size + 1
                        pattern.append("([\\s\\S]*?)")
                    }
                }
            }
            literal.append(es, start, es.length)
            if (literal.isNotEmpty()) pattern.append(Regex.escape(literal.toString()))
            prefix = es.substringBefore('{').replace("}}", "}")
            regex = Regex(pattern.toString())
        }

        fun match(s: String): String? {
            if (!s.startsWith(prefix)) return null
            val m = regex.matchEntire(s) ?: return null
            return HOLE.replace(fr) { h ->
                when (h.value) {
                    "{{" -> "{"
                    "}}" -> "}"
                    else -> groupOf[h.groupValues[1].toInt()]?.let { g ->
                        VALUE_WORD.replace(m.groupValues[g]) { w -> VALUES.getValue(w.value) }
                    } ?: h.value
                }
            }
        }
    }

    private val templates: List<Template> by lazy {
        listOf(
            Template("<b>💡 Cómo instalar desde Pendrive USB con el Botón 2 (Amarillo):</b><br>\r\n1️⃣ Guarda <code>{0}</code> en tu pendrive USB y conéctalo al puerto USB bajo el reposabrazos.<br>\r\n2️⃣ Pulsa el botón amarillo <b>«📁 2. ABRIR ARCHIVOS DEL COCHE»</b>.<br>\r\n3️⃣ En la ventana de Archivos del coche, entra en tu <b>Unidad USB</b> a la izquierda.<br>\r\n4️⃣ <span class=\"hl\">TRUCO CLAVE: NO toques el centro del archivo.</span> Toca el <b>icono pequeño de vista previa (dos flechas en diagonal &#x2922; en la esquina del icono del APK)</b> para abrir el Instalador del Sistema.\r", "<b>💡 Installer depuis une clé USB avec le bouton 2 (jaune) :</b><br>\r\n1️⃣ Copiez <code>{0}</code> sur votre clé USB et branchez-la au port USB sous l'accoudoir.<br>\r\n2️⃣ Appuyez sur le bouton jaune <b>« 📁 2. OUVRIR FICHIERS DE LA VOITURE »</b>.<br>\r\n3️⃣ Dans la fenêtre Fichiers de la voiture, ouvrez votre <b>lecteur USB</b> à gauche.<br>\r\n4️⃣ <span class=\"hl\">ASTUCE CLÉ : NE touchez PAS le centre du fichier.</span> Touchez la <b>petite icône d'aperçu (deux flèches en diagonale &#x2922; dans le coin de l'icône de l'APK)</b> pour ouvrir le programme d'installation du système.\r"),
            Template("🟢 <b>Abierto desde {0}:</b> Descarga e instalación directa habilitada.<br>👉 Pulsa el <b>Botón 1 (Verde)</b> para descargar e instalar Qonecta Unit, o el <b>Botón 2 (Amarillo)</b> si tienes el APK en un Pendrive USB.", "🟢 <b>Ouvert depuis {0} :</b> téléchargement et installation directs activés.<br>👉 Appuyez sur le <b>bouton 1 (vert)</b> pour télécharger et installer Qonecta Unit, ou sur le <b>bouton 2 (jaune)</b> si vous avez l'APK sur une clé USB."),
            Template("🟢 ¡SINCRONIZADO EN VIVO! Tu Leapmotor C10 ({0}) acaba de abrir el Portal en {1}.\nAhora toca el Botón Amarillo «ABRIR ARCHIVOS DEL COCHE» en la pantalla del C10 y pulsa las 2 flechas ⤢.", "🟢 SYNCHRONISÉ EN DIRECT ! Votre Leapmotor C10 ({0}) vient d'ouvrir le portail dans {1}.\nTouchez maintenant le bouton jaune « OUVRIR LES FICHIERS DE LA VOITURE » sur l'écran du C10, puis les 2 flèches ⤢."),
            Template("Para que Companion se conecte solo con Qonecta Unit al subir al coche, aunque la app esté cerrada, Android necesita que asocies «{0}» con Companion. Solo se pide una vez.", "Pour que Companion se connecte tout seul à Qonecta Unit quand vous montez dans la voiture, même app fermée, Android a besoin que vous associiez « {0} » à Companion. Demandé une seule fois."),
            Template("📡 Radar en vivo: esperando a que escribas http://{0}:8788/portal en Vivaldi del coche…\n(En cuanto el C10 entre, este recuadro se pondrá en verde automáticamente).", "📡 Radar en direct : en attente de l'ouverture de http://{0}:8788/portal dans Vivaldi sur la voiture…\n(Dès que le C10 se connecte, ce cadre passe au vert automatiquement.)"),
            Template("🟡 Servidor :8788 listo (IP actual: {0}).\nEnciende el «Punto de acceso / Hotspot» de tu móvil para crear la red Wi-Fi del coche.", "🟡 Serveur :8788 prêt (IP actuelle : {0}).\nActivez le « point d'accès » de votre téléphone pour créer le réseau Wi-Fi de la voiture."),
            Template("🟢 ¡Hotspot activo detectado ({0})!\nServidor :8788 listo. Conecta el Wi-Fi del C10 a tu móvil y pulsa «Siguiente paso ▶».", "🟢 Point d'accès actif détecté ({0}) !\nServeur :8788 prêt. Connectez le Wi-Fi du C10 à votre téléphone et appuyez sur « Étape suivante ▶ »."),
            Template("🟢 Batería real del C10: {0}% ({1}) · Envía cualquier destino al planificador EV del coche o ábrelo en Google Maps.", "🟢 Batterie réelle du C10 : {0} % ({1}) · Envoyez n'importe quelle destination au planificateur VE de la voiture ou ouvrez-la dans Google Maps."),
            Template("El servidor presenta otra clave (huella {0}). Acéptala solo si sabes que Leapmotor ha cambiado su certificado.", "Le serveur présente une autre clé (empreinte {0}). Acceptez-la uniquement si vous savez que Leapmotor a changé son certificat."),
            Template("Versión instalada: v{0} · Comprueba automáticamente en qonecta.app cada 6 h y descarga sin entrar en la web.", "Version installée : v{0} · Vérifie automatiquement qonecta.app toutes les 6 h et télécharge sans passer par le site."),
            Template("Tienes {0} viaje(s) oculto(s) por privacidad. Pulsa «🔒 Mostrar ocultos» arriba para verlos o restaurarlos.", "Vous avez {0} trajet(s) masqué(s) par confidentialité. Appuyez sur « 🔒 Afficher les masqués » ci-dessus pour les voir ou les restaurer."),
            Template("⚠️ No hay versiones públicas disponibles ahora mismo{0}. Usa «🌐 Abrir qonecta.app» para descargar el APK.", "⚠️ Aucune version publique disponible pour le moment{0}. Utilisez « 🌐 Ouvrir qonecta.app » pour télécharger l'APK."),
            Template("No encontrado (HTTP 404). Verifica el nombre {0} o que el Token tenga permiso 'repo' / 'Contents: Read'.", "Introuvable (HTTP 404). Vérifiez le nom {0} ou que le jeton a l'autorisation 'repo' / 'Contents: Read'."),
            Template("Tu Leapmotor ha alcanzado tu límite configurado del {0} %. Puedes desbloquear el cable aquí.", "Votre Leapmotor a atteint la limite que vous avez configurée ({0} %). Vous pouvez déverrouiller le câble ici."),
            Template("Tu {0} está al {1} % desenchufado. Conviene cargarlo pronto para evitar que baje más en reposo.", "Votre {0} est à {1} % de batterie et débranché. Mieux vaut le recharger bientôt pour qu'il ne baisse pas davantage à l'arrêt."),
            Template("El servidor de Leapmotor presenta una clave nueva (huella {0}). Acéptala solo si te fías.", "Le serveur Leapmotor présente une nouvelle clé (empreinte {0}). Acceptez-la seulement si vous lui faites confiance."),
            Template("Batería actual {0}cargando. Prepárate para desconectar si estás en cargador público.", "Batterie actuelle {0}en charge. Préparez-vous à débrancher si vous êtes sur une borne publique."),
            Template("El cable sigue conectado en tu {0}, pero el flujo se ha detenido antes del objetivo.", "Le câble est toujours branché sur votre {0}, mais la recharge s'est arrêtée avant l'objectif."),
            Template("Acceso denegado (HTTP {0}). Verifica que el Token PAT de GitHub sea válido.", "Accès refusé (HTTP {0}). Vérifiez que votre jeton PAT GitHub est valide."),
            Template("💰 Ahorro frente a Gasolina ({0} €/L): +{1} €  ·  Frente a Diésel ({2} €/L): +{3} €", "💰 Économie par rapport à l'essence ({0} €/L) : +{1} €  ·  par rapport au diesel ({2} €/L) : +{3} €"),
            Template("¡Emparejado con {0}! Ya puedes mandar rutas y actualizaciones en 1 toque.", "Appairé avec {0} ! Vous pouvez maintenant envoyer itinéraires et mises à jour en 1 touche."),
            Template("Si la carga CA/CC se detiene inesperadamente antes de tu objetivo ({0} %)", "Si la recharge CA/CC s'arrête de façon inattendue avant votre objectif ({0} %)"),
            Template("📌 Destino «{0}» guardado en cola: se enviará al C10 en cuanto conectes", "📌 Destination « {0} » mise en file d'attente : elle sera envoyée au C10 dès la connexion"),
            Template("Activa la climatización o desempañado de tu {0} antes de salir.", "Lancez la climatisation ou le dégivrage de votre {0} avant de partir."),
            Template("Avisa ~10 min antes y al alcanzar tu límite configurado ({0} %)", "Alerte ~10 min avant et à l'atteinte de votre limite ({0} %)"),
            Template("El servidor devolvió HTTP {0} al descargar la actualización", "Le serveur a renvoyé HTTP {0} lors du téléchargement de la mise à jour"),
            Template("Android no dejó arrancar la conexión en segundo plano: {0}", "Android a bloqué le démarrage de la connexion en arrière-plan : {0}"),
            Template("{0}: enviada, pero el coche no la confirmó a tiempo", "{0} : commande envoyée, mais non confirmée à temps par la voiture"),
            Template("Conectado con {0} por {1} · Datos y Rutas BT activos", "Connecté à {0} via {1} · Données et itinéraires BT actifs"),
            Template("🚗 Destino «{0}» enviado al planificador del C10", "🚗 Destination « {0} » envoyée au planificateur du C10"),
            Template("Aparcado hace {0} min · ⚠️ Tiempo agotado ({1} min)", "Garée depuis {0} min · ⚠️ Temps écoulé ({1} min)"),
            Template("… (mostrando últimos 6.000 caracteres de {0})\n\n", "… (affichage des 6 000 derniers caractères sur {0})\n\n"),
            Template("⚠️ Error al enviar actualización al coche: {0}", "⚠️ Erreur lors de l'envoi de la mise à jour à la voiture : {0}"),
            Template("✅ Descargada {0}. ¡Pulsa «Siguiente paso ▶»!", "✅ {0} téléchargé. Appuyez sur « Étape suivante ▶ » !"),
            Template("✓ Último log guardado del coche ({0} · {1} KB)", "✓ Dernier journal enregistré de la voiture ({0} · {1} Ko)"),
            Template("Conectado a <b>{0}:{1}</b> · Paquete: <b>{2}</b>", "Connecté à <b>{0}:{1}</b> · Paquet : <b>{2}</b>"),
            Template("🚀 Enviando al coche por {0}: {1}% ({2} / {3} MB)…", "🚀 Envoi à la voiture via {0} : {1} % ({2} / {3} Mo)…"),
            Template("Android no dejó arrancar el servicio: {0}", "Android a bloqué le démarrage du service : {0}"),
            Template("⬇ Descargando y verificando SHA-256: {0}%", "⬇ Téléchargement et vérification SHA-256 : {0} %"),
            Template("SESIÓN EN VIVO C10 ({0}) · BATERÍA {1}% ({2} {3})", "SESSION EN DIRECT C10 ({0}) · BATTERIE {1} % ({2} {3})"),
            Template("Registros copiados al portapapeles ({0})", "Journaux copiés dans le presse-papiers ({0})"),
            Template("{0} enviada (sin confirmación inmediata)", "{0} : commande envoyée (sans confirmation immédiate)"),
            Template("Portón del maletero {0} en el modelo 3D", "Hayon {0} sur le modèle 3D"),
            Template("Instalador de Android abierto para {0}", "Programme d'installation Android ouvert pour {0}"),
            Template("📦 3. Enlace Directo Alternativo ({0})", "📦 3. Lien direct alternatif ({0})"),
            Template("Aparcado hace {0} min · ⏱️ Quedan {1} min", "Garée depuis {0} min · ⏱️ Reste {1} min"),
            Template("Plena carga: Del. {0} bar · Tras. {1} bar", "Pleine charge : av. {0} bar · arr. {1} bar"),
            Template("⏰ Salida a las {0} · ¿Pre-climatizar?", "⏰ Départ à {0} · Préclimatiser ?"),
            Template("✨ Nueva versión v{0} disponible ({1} MB)", "✨ Nouvelle version v{0} disponible ({1} Mo)"),
            Template("✓ Ya tienes la última versión (v{0}).", "✓ Vous avez déjà la dernière version (v{0})."),
            Template("Sin señal del coche · último dato {0}", "Aucun signal de la voiture · dernières données {0}"),
            Template("● En vivo desde Qonecta Unit ({0} · {1})", "● En direct depuis Qonecta Unit ({0} · {1})"),
            Template("Certificado o clave no válidos ({0})", "Certificat ou clé non valide ({0})"),
            Template("⏳ Preparando envío de {0} al coche…", "⏳ Préparation de l'envoi de {0} à la voiture…"),
            Template("El coche rechazó la conexión ({0}).", "La voiture a refusé la connexion ({0})."),
            Template("No se completó la instalación ({0})", "L'installation n'a pas abouti ({0})"),
            Template("¿Confirmar «{0}» en Home Assistant?", "Confirmer « {0} » dans Home Assistant ?"),
            Template("⚠️ Presión baja de neumáticos · {0}", "⚠️ Pression des pneus basse · {0}"),
            Template("🪫 Batería baja aparcado · {0} ({1} %)", "🪫 Batterie faible à l'arrêt · {0} ({1} %)"),
            Template("Versión actual en el coche: v{0}. ", "Version actuelle dans la voiture : v{0}. "),
            Template("Error al iniciar instalación: {0}", "Échec du lancement de l'installation : {0}"),
            Template("Normal: Del. {0} bar · Tras. {1} bar", "Normale : av. {0} bar · arr. {1} bar"),
            Template("🎯 Objetivo alcanzado ({0} / {1} %)", "🎯 Objectif atteint ({0} / {1} %)"),
            Template("🚗 Instalador Qonecta Unit · {0}", "🚗 Installateur Qonecta Unit · {0}"),
            Template("⏳ Preparando {0} desde el móvil…", "⏳ Préparation de {0} depuis le téléphone…"),
            Template("📘 Ficha técnica y batería ({0})", "📘 Fiche technique et batterie ({0})"),
            Template("Confiar en la clave nueva ({0}…)", "Faire confiance à la nouvelle clé ({0}…)"),
            Template("🌐 Automático (según nube / {0})", "🌐 Automatique (selon le cloud / {0})"),
            Template("🅿️ Parquímetro · quedan {0} min", "🅿️ Horodateur · reste {0} min"),
            Template("🎯 Objetivo del {0} % alcanzado", "🎯 Objectif de {0} % atteint"),
            Template("❄️ Clima activo sin cable · {0}{1}", "❄️ Clim active sans câble · {0}{1}"),
            Template("💾 Guardar {0} en Pendrive USB", "💾 Enregistrer {0} sur clé USB"),
            Template("🔵 Bluetooth seleccionado: {0}", "🔵 Bluetooth sélectionné : {0}"),
            Template("⏱️ {0} restantes · Fin aprox. {1}", "⏱️ Encore {0} · Fin vers {1}"),
            Template("✓ {0}: confirmado por el coche", "✓ {0} : confirmé par la voiture"),
            Template("{0} {1} en curso · {2} min · {3}°C ext.", "{0} {1} en cours · {2} min · {3} °C ext."),
            Template("Archivo preparado: {0} (v{1} · {2})", "Fichier prêt : {0} (v{1} · {2})"),
            Template("{0} neumáticos por revisar ({1})", "{0} pneus à vérifier ({1})"),
            Template("Última posición recibida {0}.", "Dernière position reçue {0}."),
            Template("⏳ Faltan ~{0} min para el {1} %", "⏳ Encore ~{0} min avant {1} %"),
            Template("Formato no reconocido ({0}).", "Format non reconnu ({0})."),
            Template("{0} (siguiente tramo hacia {1})", "{0} (prochain tronçon vers {1})"),
            Template("Estado en el coche: {0} ({1}%)", "État dans la voiture : {0} ({1} %)"),
            Template("Puerta {0} {1} en el modelo 3D", "Porte {0} {1} sur le modèle 3D"),
            Template("Estaciones guardadas ({0}):", "Stations enregistrées ({0}) :"),
            Template("🔓 {0} sin cerrar o abierto", "🔓 {0} non verrouillé ou ouvert"),
            Template("⚠️ Error al descargar: {0}", "⚠️ Erreur de téléchargement : {0}"),
            Template("Normal: {0} bar (4 ruedas)", "Normale : {0} bar (4 roues)"),
            Template("📋 Copiar dirección ({0})", "📋 Copier l'adresse ({0})"),
            Template("🔓 Ocultar privados ({0})", "🔓 Masquer les privés ({0})"),
            Template("No se pudo compartir: {0}", "Partage impossible : {0}"),
            Template("{0} · {1} parada(s) de carga", "{0} · {1} étape(s) de recharge"),
            Template("⚠️ Carga {0} interrumpida{1}", "⚠️ Recharge {0} interrompue{1}"),
            Template("✅ Carga completada · {0}{1}", "✅ Recharge terminée · {0}{1}"),
            Template("GitHub devolvió HTTP {0}", "GitHub a renvoyé HTTP {0}"),
            Template("🔒 Mostrar ocultos ({0})", "🔒 Afficher les masqués ({0})"),
            Template("Ver solo los últimos {0}", "Afficher seulement les {0} derniers"),
            Template("✓ {0} cargas restauradas", "✓ {0} recharges restaurées"),
            Template("Objetivo de carga {0} %", "Objectif de recharge {0} %"),
            Template("✓ Sesión iniciada · {0}", "✓ Connecté · {0}"),
            Template("• {0}: {1} (rec. en frío {2})", "• {0} : {1} (recom. à froid {2})"),
            Template("Dirección copiada: {0}", "Adresse copiée : {0}"),
            Template("Conectado con {0} vía {1}{2}", "Connecté à {0} via {1}{2}"),
            Template("🔵 Conectando con {0}…", "🔵 Connexion à {0}…"),
            Template("No se pudo entrar: {0}", "Connexion impossible : {0}"),
            Template("Falta configurar: {0}", "À configurer : {0}"),
            Template("🟡 Estado actual: {0}", "🟡 État actuel : {0}"),
            Template("ÚLTIMA POSICIÓN ({0})", "DERNIÈRE POSITION ({0})"),
            Template("Aparcado hace {0} min", "Garée depuis {0} min"),
            Template("{0} a {1} (recomendado {2})", "{0} à {1} (recommandé {2})"),
            Template("{0} {1} · {2} min · media {3} {4}", "{0} {1} · {2} min · moy. {3} {4}"),
            Template("🟢 Conectado con {0}", "🟢 Connecté à {0}"),
            Template("✨ Nueva versión v{0}", "✨ Nouvelle version v{0}"),
            Template("🎉 Novedades en v{0}", "🎉 Nouveautés de la v{0}"),
            Template("Plena carga: {0} bar", "Pleine charge : {0} bar"),
            Template("Conectando por {0}…", "Connexion via {0}…"),
            Template("Descargando {0}: {1}%", "Téléchargement de {0} : {1} %"),
            Template("📋 Historial ({0})", "📋 Historique ({0})"),
            Template("Aparcado con: {0}.", "Voiture garée avec : {0}."),
            Template("{0} restantes (~{1})", "{0} restantes (~{1})"),
            Template("● Conectado a {0}", "● Connecté à {0}"),
            Template("{0} dispositivos", "{0} appareils"),
            Template("Salida a las {0}", "Départ à {0}"),
            Template("se pone a {0} °C", "se règle à {0} °C"),
            Template("⏱️ {0} restantes", "⏱️ Encore {0}"),
            Template("Interior {0} °C", "Habitacle {0} °C"),
            Template("Ver todos ({0})", "Tout afficher ({0})"),
            Template("⬇ Instalar v{0}", "⬇ Installer v{0}"),
            Template("Enviando «{0}»…", "Envoi de « {0} »…"),
            Template("{0} y cerrado.", "{0}, verrouillée."),
            Template("{0} restantes", "{0} restantes"),
            Template("{0} °C dentro", "{0} °C à l'intérieur"),
            Template("⚠️ Baja ({0})", "⚠️ Basse ({0})"),
            Template("⚠️ Alta ({0})", "⚠️ Haute ({0})"),
            Template("⚠️ TPMS ({0})", "⚠️ TPMS ({0})"),
            Template("{0} visibles", "{0} visibles"),
            Template("Activa · {0}", "Active · {0}"),
            Template("hace {0} min", "il y a {0} min"),
            Template("Salida {0}%", "Départ {0} %"),
            Template("Dato de {0}", "Mise à jour {0}"),
            Template("Bat HV {0}", "Batt. HT {0}"),
            Template("{0} cargas", "{0} recharges"),
            Template("{0} viajes", "{0} trajets"),
            Template("Rec. {0} ›", "Recom. {0} ›"),
            Template("✓ OK ({0})", "✓ OK ({0})"),
            Template("hace {0} s", "il y a {0} s"),
            Template("hace {0} h", "il y a {0} h"),
            Template("hace {0} d", "il y a {0} j"),
            Template("Bat HV {0}{1}", "Batt. HT {0}{1}"),
            Template("Act. {0}", "MàJ {0}"),
            Template("✓ {0}", "✓ {0}"),
        )
    }

    private val exact: Map<String, String> by lazy {
        HashMap<String, String>(1582).apply {
            part1(this)
            part2(this)
            part3(this)
            part4(this)
        }
    }

    private fun part1(m: HashMap<String, String>) {
        m["Qonecta Unit no está conectado ahora mismo. Conecta primero con el coche arriba."] = "Qonecta Unit n'est pas connecté pour le moment. Connectez-vous d'abord à la voiture ci-dessus."
        m["El coche no respondió a tiempo o tiene una versión anterior de Qonecta Unit."] = "La voiture n'a pas répondu à temps ou utilise une ancienne version de Qonecta Unit."
        m["✖ Envío cancelado. El coche no instala nada."] = "✖ Envoi annulé. La voiture n'installe rien."
        m["⚠️ El coche no está conectado todavía. Espera a que arriba ponga «● Conectado»."] = "⚠️ La voiture n'est pas encore connectée. Attendez que l'état ci-dessus indique « ● Connecté »."
        m["⚠️ El archivo APK no se puede leer en el móvil."] = "⚠️ Le fichier APK est illisible sur le téléphone."
        m["⚠️ El coche tiene una versión anterior a v0.1.17 (aún sin recepción Push de 1 toque). Instálala esta última vez con el Tutorial paso a paso de abajo."] = "⚠️ La voiture a une version antérieure à v0.1.17 (pas encore de réception Push en 1 touche). Installez-la une dernière fois avec le tutoriel pas à pas ci-dessous."
        m["Wi-Fi Directo"] = "Wi-Fi Direct"
        m["🔵 Sin Wi-Fi directa con el coche: enviando actualización por Bluetooth…"] = "🔵 Pas de Wi-Fi Direct avec la voiture : envoi de la mise à jour via Bluetooth…"
        m["⚠️ No se pudo abrir canal de datos Wi-Fi ni Bluetooth con el coche. Verifica que el Bluetooth del coche esté elegido o Android Auto inalámbrico conectado."] = "⚠️ Impossible d'ouvrir un canal de données Wi-Fi ou Bluetooth avec la voiture. Vérifiez que le Bluetooth de la voiture est sélectionné ou qu'Android Auto sans fil est connecté."
        m["Android no dejó conectar en segundo plano. Abre Companion o asocia el coche para que se conecte solo."] = "Android a bloqué la connexion en arrière-plan. Ouvrez Companion ou associez la voiture pour qu'elle se connecte toute seule."
        m["Conexión con el coche"] = "Connexion à la voiture"
        m["el coche"] = "la voiture"
        m["Buscando el coche…"] = "Recherche de la voiture…"
        m["Empareja con el código que muestra el coche."] = "Appairez avec le code affiché par la voiture."
        m["Marca Bluetooth o Wi-Fi en las opciones de conexión."] = "Cochez Bluetooth ou Wi-Fi dans les options de connexion."
        m["Buscando el coche solo por Bluetooth para emparejar…"] = "Recherche de la voiture en Bluetooth uniquement pour l'appairage…"
        m["Buscando el coche para emparejar…"] = "Recherche de la voiture pour l'appairage…"
        m["Modo Solo Bluetooth activo (sin Wi-Fi 5 GHz): buscando el coche…"] = "Mode Bluetooth seul actif (sans Wi-Fi 5 GHz) : recherche de la voiture…"
        m["Modo Solo Wi-Fi activo: buscando la red del coche…"] = "Mode Wi-Fi seul actif : recherche du réseau de la voiture…"
        m["Buscando el coche (Bluetooth o Wi-Fi)…"] = "Recherche de la voiture (Bluetooth ou Wi-Fi)…"
        m["Emparejando con el coche…"] = "Appairage avec la voiture…"
        m["Modo Solo Bluetooth: elige el Bluetooth de tu C10 en «Conexión» o abre Qonecta Unit en el coche."] = "Mode Bluetooth seul : choisissez le Bluetooth de votre C10 dans « Connexion » ou ouvrez Qonecta Unit dans la voiture."
        m["El Bluetooth del coche está conectado pero Qonecta Unit+ no contesta: ábrela en la pantalla del coche."] = "Le Bluetooth de la voiture est connecté mais Qonecta Unit+ ne répond pas : ouvrez-la sur l'écran de la voiture."
        m["Elige el Bluetooth de tu coche arriba o conecta el Wi-Fi del coche."] = "Choisissez le Bluetooth de votre voiture ci-dessus ou connectez-vous au Wi-Fi de la voiture."
        m["No se encontró el coche para emparejar. Pulsa «▶ Conectar» cerca del coche."] = "Voiture introuvable pour l'appairage. Appuyez sur « ▶ Connecter » près de la voiture."
        m["Conectado. Rutas, telemetría y actualizaciones en 1 toque activas."] = "Connecté. Itinéraires, télémétrie et mises à jour en 1 touche actifs."
        m["Se cortó la conexión con el coche. Reintentando…"] = "La connexion avec la voiture a été coupée. Nouvelle tentative…"
        m["La clave de seguridad del coche no coincide con la de este móvil. Si has reinstalado Qonecta Unit, vuelve a emparejar con el QR."] = "La clé de sécurité de la voiture ne correspond pas à celle de ce téléphone. Si vous avez réinstallé Qonecta Unit, appairez à nouveau avec le QR."
        m["El coche respondió sin cifrado. Actualiza Qonecta Unit en el coche."] = "La voiture a répondu sans chiffrement. Mettez à jour Qonecta Unit dans la voiture."
        m["Código incorrecto o caducado. Pide uno nuevo en el coche."] = "Code incorrect ou expiré. Demandez-en un nouveau dans la voiture."
        m["El coche no está esperando emparejar. Pulsa «Emparejar móvil» en el coche."] = "La voiture n'attend pas d'appairage. Appuyez sur « Appairer le téléphone » dans la voiture."
        m["El coche ya no reconoce este móvil. Vuelve a emparejar."] = "La voiture ne reconnaît plus ce téléphone. Appairez-le à nouveau."
        m["Versiones distintas: actualiza Qonecta Unit y el Companion."] = "Versions différentes : mettez à jour Qonecta Unit et Companion."
        m["En espera · Se conectará automáticamente al detectar el Bluetooth del coche."] = "En veille · Connexion automatique dès la détection du Bluetooth de la voiture."
        m["Carga del coche en tiempo real"] = "Recharge de la voiture en temps réel"
        m["Avisos de carga completada"] = "Alertes de fin de recharge"
        m["⚡ Cargando CC"] = "⚡ Recharge DC"
        m["⚡ Cargando CA"] = "⚡ Recharge AC"
        m["🔌 Cable conectado"] = "🔌 Câble branché"
        m["En espera / sin flujo activo"] = "En attente / pas de courant"
        m["🔄 Actualizar"] = "🔄 Actualiser"
        m["🔌 Soltar cable"] = "🔌 Libérer le câble"
        m["Tu Leapmotor C10 ha finalizado la carga. Puedes desbloquear el cable directamente desde aquí."] = "Votre Leapmotor C10 a terminé sa recharge. Vous pouvez déverrouiller le câble directement ici."
        m["Importa el certificado de cliente (.crt + .key o .p12) de Qonecta+."] = "Importez le certificat client (.crt + .key ou .p12) de Qonecta+."
        m["Entra con tu correo y contraseña de Leapmotor."] = "Connectez-vous avec votre e-mail et votre mot de passe Leapmotor."
        m["La sesión de Leapmotor caducó: vuelve a entrar."] = "La session Leapmotor a expiré : reconnectez-vous."
        m["Elige tu coche."] = "Choisissez votre voiture."
        m["Conectado a Qonecta Unit: los datos vienen del coche. Las órdenes siguen yendo por tu cuenta."] = "Connecté à Qonecta Unit : les données viennent de la voiture. Les commandes passent toujours par votre compte."
        m["Desbloquea el móvil (huella o código) para usar el PIN del coche."] = "Déverrouillez le téléphone (empreinte ou code) pour utiliser le PIN de la voiture."
        m["Sesión caducada: vuelve a entrar."] = "Session expirée : reconnectez-vous."
        m["Leapmotor no renueva la sesión ahora mismo; se reintenta solo. Si entraste con esta cuenta en otra app, vuelve a entrar aquí."] = "Leapmotor ne renouvelle pas la session pour le moment ; nouvelle tentative automatique. Si vous vous êtes connecté avec ce compte dans une autre appli, reconnectez-vous ici."
        m["sin PIN del coche"] = "pas de PIN de la voiture"
        m["sin coche elegido"] = "aucune voiture choisie"
        m["sin sesión"] = "non connecté"
        m["sin certificado de cliente"] = "pas de certificat client"
        m["Leapmotor rechaza el correo o la contraseña. Compruébalos en la app oficial y no repitas muchas veces: Leapmotor limita los intentos."] = "Leapmotor refuse l'e-mail ou le mot de passe. Vérifiez-les dans l'appli officielle et évitez de réessayer trop souvent : Leapmotor limite les tentatives."
        m["Leapmotor no admite ahora el inicio de sesión (suele pasar tras varios intentos seguidos). Espera un rato y prueba una sola vez."] = "Leapmotor n'accepte pas la connexion pour le moment (cela arrive souvent après plusieurs tentatives d'affilée). Patientez un peu et réessayez une seule fois."
        m["Error de la nube de Leapmotor"] = "Erreur du cloud Leapmotor"
        m["Sin conexión con la nube de Leapmotor"] = "Pas de connexion au cloud Leapmotor"
        m["Falta la clave privada (.key). Elige el .crt y el .key a la vez."] = "Clé privée (.key) manquante. Choisissez le .crt et le .key en même temps."
        m["Falta el certificado (.crt). Elige el .crt y el .key a la vez."] = "Certificat (.crt) manquant. Choisissez le .crt et le .key en même temps."
        m["El certificado y la clave no son pareja."] = "Le certificat et la clé ne correspondent pas."
        m["El fichero es demasiado grande para ser un certificado."] = "Le fichier est trop volumineux pour être un certificat."
        m["Respuesta no válida de qonecta.app"] = "Réponse non valide de qonecta.app"
        m["Error de red"] = "Erreur réseau"
        m["Verificación SHA-256 fallida: descarga corrupta. Vuelve a intentarlo."] = "Échec de la vérification SHA-256 : téléchargement corrompu. Réessayez."
        m["Conecta un mando Xbox/PS\nal móvil por BT para usarlo aquí"] = "Connectez une manette Xbox/PS\nau téléphone en BT pour l'utiliser ici"
        m["🟠 Sin enlace con el coche"] = "🟠 Pas de liaison avec la voiture"
        m["👆 Mando táctil (conecta Xbox/PS por BT al móvil)"] = "👆 Manette tactile (connectez Xbox/PS en BT au téléphone)"
        m["Claro"] = "Clair"
        m["Índigo"] = "Indigo"
        m["Lima"] = "Citron vert"
        m["Grafito"] = "Graphite"
        m["Océano"] = "Océan"
        m["Cereza"] = "Cerise"
        m["Arena"] = "Sable"
        m["Noche"] = "Nuit"
        m["Baldosas"] = "Tuiles"
        m["Mando"] = "Télécommande"
        m["Lista"] = "Liste"
        m["Clásico"] = "Classique"
        m["Pre-climatizar"] = "Préclimatiser"
        m["Seguridad y descuidos del coche"] = "Sécurité et oublis de la voiture"
        m["❄️ Clima"] = "❄️ Clim"
        m["🌫️ Desempañar"] = "🌫️ Dégivrer"
        m["🚗 Qonecta Unit (Coche)"] = "🚗 Qonecta Unit (voiture)"
        m["📱 Qonecta Companion (Móvil)"] = "📱 Qonecta Companion (téléphone)"
        m["Repositorio privado o sin acceso público (HTTP 404). Añade tu Token PAT de GitHub arriba."] = "Dépôt privé ou sans accès public (HTTP 404). Ajoutez votre jeton PAT GitHub ci-dessus."
        m["Sin archivos .apk publicados todavía en Releases."] = "Aucun fichier .apk publié dans Releases pour l'instant."
        m["⚠️ <b>Abierto desde Vivaldi Automotive:</b> Vivaldi bloquea las descargas directas de APK.<br>👉 <b>Usa el Botón 2 (Amarillo)</b> con el APK en tu Pendrive USB y pulsa el icono pequeño <b>&#x2922; (vista previa)</b> en la esquina del archivo dentro de «Archivos»."] = "⚠️ <b>Ouvert depuis Vivaldi Automotive :</b> Vivaldi bloque les téléchargements directs d'APK.<br>👉 <b>Utilisez le bouton 2 (jaune)</b> avec l'APK sur votre clé USB et touchez la petite icône <b>&#x2922; (aperçu)</b> dans le coin du fichier, dans « Fichiers »."
        m["Instalador Qonecta Unit · C10"] = "Installateur Qonecta Unit · C10"
        m["📲 1. DESCARGAR E INSTALAR QONECTA UNIT (.APK)"] = "📲 1. TÉLÉCHARGER ET INSTALLER QONECTA UNIT (.APK)"
        m["📁 2. ABRIR «ARCHIVOS DEL COCHE» (INSTALAR DESDE USB)"] = "📁 2. OUVRIR « FICHIERS DE LA VOITURE » (INSTALLER DEPUIS USB)"
        m["Sin IP local detectada (enciende el Punto de acceso / Hotspot)"] = "Aucune IP locale détectée (activez le point d'accès)"
        m["✓ Actualización instalada correctamente"] = "✓ Mise à jour installée avec succès"
        m["🎓 Modo Tutorial · Leapmotor C10"] = "🎓 Mode tutoriel · Leapmotor C10"
        m["Instalación guiada y sincronizada en vivo"] = "Installation guidée et synchronisée en direct"
        m["✕ Cerrar"] = "✕ Fermer"
        m["5. Vincular"] = "5. Appairer"
        m["◀ Anterior"] = "◀ Précédent"
        m["✅ Finalizar Tutorial"] = "✅ Terminer le tutoriel"
        m["Siguiente paso ▶"] = "Étape suivante ▶"
        m["Paso 1 de 5 · Preparar Vivaldi y la app del coche"] = "Étape 1 sur 5 · Préparer Vivaldi et l'appli de la voiture"
        m["Solo necesitas hacer este tutorial la primera vez. Cuando Qonecta Unit ya esté instalada en tu C10, ¡las siguientes actualizaciones se envían en 1 toque sin pendrive!"] = "Ce tutoriel n'est nécessaire que la première fois. Une fois Qonecta Unit installée sur votre C10, les mises à jour suivantes s'envoient en 1 touche, sans clé USB !"
        m["🅰️ En la pantalla de tu Leapmotor C10:"] = "🅰️ Sur l'écran de votre Leapmotor C10 :"
        m["Abre la tienda oficial «LeapAppStore» del coche y descarga el navegador gratuito **Vivaldi** (si ya lo tienes instalado, perfecto)."] = "Ouvrez la boutique officielle « LeapAppStore » de la voiture et téléchargez le navigateur gratuit **Vivaldi** (s'il est déjà installé, parfait)."
        m["🟢 ¡Detectado! APK lista en tu móvil"] = "🟢 Détecté ! APK prêt sur votre téléphone"
        m["🟡 Falta descargar Qonecta Unit en tu móvil"] = "🟡 Qonecta Unit reste à télécharger sur votre téléphone"
        m["Pulsa el botón de abajo para descargar automáticamente la última versión oficial."] = "Appuyez sur le bouton ci-dessous pour télécharger automatiquement la dernière version officielle."
        m["☁️ Comprobar si hay versión más nueva en Internet"] = "☁️ Rechercher une version plus récente en ligne"
        m["☁️ Descargar Qonecta Unit ahora"] = "☁️ Télécharger Qonecta Unit maintenant"
        m["⏳ Descargando…"] = "⏳ Téléchargement…"
        m["⏳ Buscando la última versión en GitHub…"] = "⏳ Recherche de la dernière version sur GitHub…"
        m["✓ Ya tienes la versión lista en tu móvil."] = "✓ La version est déjà prête sur votre téléphone."
        m["⚠️ No se encontró el APK en línea. Revisa tu conexión a Internet."] = "⚠️ APK introuvable en ligne. Vérifiez votre connexion Internet."
        m["Paso 2 de 5 · Guardar en Pendrive USB-C"] = "Étape 2 sur 5 · Enregistrer sur clé USB-C"
        m["🟢 ¡APK guardada en el Pendrive USB!"] = "🟢 APK enregistré sur la clé USB !"
        m["Enchufa ahora el pendrive en el puerto USB del coche (debajo del reposabrazos central) y pasa al Paso 3."] = "Branchez maintenant la clé dans le port USB de la voiture (sous l'accoudoir central) et passez à l'étape 3."
        m["💾 Pendiente de copiar al Pendrive USB"] = "💾 Copie sur la clé USB en attente"
        m["Al pulsar el botón se abrirá el selector de archivos de Android: toca las 3 rayas ☰ arriba a la izquierda, selecciona tu USB y pulsa «Guardar»."] = "Le bouton ouvre le sélecteur de fichiers Android : touchez les 3 traits ☰ en haut à gauche, sélectionnez votre clé USB et appuyez sur « Enregistrer »."
        m["⚠️ Vuelve al Paso 1 para descargar el APK"] = "⚠️ Revenez à l'étape 1 pour télécharger l'APK"
        m["Primero descarga el APK en el Paso 1"] = "Téléchargez d'abord l'APK à l'étape 1"
        m["✓ Ya metí el APK en el pendrive desde mi PC → Marcar listo"] = "✓ J'ai déjà copié l'APK sur la clé depuis mon PC → Marquer prêt"
        m["Paso 3 de 5 · Conectar Wi-Fi del C10 a tu Hotspot"] = "Étape 3 sur 5 · Connecter le Wi-Fi du C10 à votre point d'accès"
        m["📡 Estado en tiempo real de tu Hotspot y Portal:"] = "📡 État en direct de votre point d'accès et du portail :"
        m["📶 Abrir Punto de Acceso (Hotspot)"] = "📶 Ouvrir le point d'accès"
        m["Paso 4 de 5 · Abrir Portal en Vivaldi e Instalar"] = "Étape 4 sur 5 · Ouvrir le portail dans Vivaldi et installer"
        m["Abre **Vivaldi** en la pantalla de tu Leapmotor C10 y escribe esta dirección exacta en la barra superior:"] = "Ouvrez **Vivaldi** sur l'écran de votre Leapmotor C10 et saisissez cette adresse exacte dans la barre du haut :"
        m["🔑 El truco clave cuando se abra «Archivos» en el coche:"] = "🔑 L'astuce clé quand « Fichiers » s'ouvre dans la voiture :"
        m["Vista simulada del archivo en «Archivos» del C10:"] = "Aperçu simulé du fichier dans « Fichiers » du C10 :"
        m["❌ NO tocar centro"] = "❌ NE PAS toucher le centre"
        m["👈 ¡TOCA EL «⤢» VERDE!"] = "👈 TOUCHEZ LE « ⤢ » VERT !"
        m["Ese botón pequeño de vista previa en la esquina abre directamente el **Instalador oficial del sistema** en el C10.\n\nPulsa «Instalar / Actualizar» y ¡listo!"] = "Ce petit bouton d'aperçu dans le coin ouvre directement le **programme d'installation officiel du système** sur le C10.\n\nAppuyez sur « Installer / Mettre à jour » et c'est fait !"
        m["Paso 5 de 5 · Vincular y Sincronizar con tu C10"] = "Étape 5 sur 5 · Appairer et synchroniser avec votre C10"
        m["🔵 Paso A · Selecciona el manos libres Bluetooth de tu C10:"] = "🔵 Étape A · Sélectionnez le Bluetooth mains libres de votre C10 :"
        m["Cambiar BT"] = "Changer BT"
        m["1. Elegir BT del C10"] = "1. Choisir le BT du C10"
        m["Buscar cercano"] = "Rechercher à proximité"
        m["🔑 Paso B · Código de 6 cifras que muestra Qonecta Unit:"] = "🔑 Étape B · Code à 6 chiffres affiché par Qonecta Unit :"
        m["🔗 Vincular y sincronizar ahora"] = "🔗 Appairer et synchroniser maintenant"
        m["Escribe el código de 6 cifras que aparece en Qonecta Unit"] = "Saisissez le code à 6 chiffres affiché dans Qonecta Unit"
        m["Conectando con tu Leapmotor C10…"] = "Connexion à votre Leapmotor C10…"
        m["⚪ Esperando APK y Punto de acceso (Hotspot)…"] = "⚪ En attente de l'APK et du point d'accès…"
        m["tu C10"] = "votre C10"
        m["tu Leapmotor C10"] = "votre Leapmotor C10"
        m["🎉 ¡C10 conectado y sincronizado en vivo!"] = "🎉 C10 connecté et synchronisé en direct !"
        m["🚗 Casillas activas ahora en el coche: "] = "🚗 Cases cochées dans la voiture en ce moment : "
        m["✨ A partir de hoy ya puedes actualizar Qonecta Unit en 1 toque sin pendrive ni Vivaldi."] = "✨ Désormais, vous pouvez mettre à jour Qonecta Unit en 1 touche, sans clé USB ni Vivaldi."
        m["Conectando con Qonecta Unit…"] = "Connexion à Qonecta Unit…"
        m["Esperando vinculación con Qonecta Unit en tu C10…"] = "En attente d'appairage avec Qonecta Unit sur votre C10…"
        m["Por http solo se puede usar una dirección de casa o de Tailscale (192.168…, 10…, 100.x.y.z, .local). Fuera de casa usa https."] = "En http, seule une adresse du réseau domestique ou Tailscale est autorisée (192.168…, 10…, 100.x.y.z, .local). Hors de chez vous, utilisez https."
        m["Delantera Izq."] = "Avant gauche"
        m["Delantera Der."] = "Avant droite"
        m["Trasera Izq."] = "Arrière gauche"
        m["Trasera Der."] = "Arrière droite"
        m["Gira el C10 con el dedo · Toca una puerta o botón para abrir/cerrar"] = "Faites pivoter le C10 du doigt · Touchez une porte ou un bouton pour ouvrir/fermer"
        m["⚠️ Datos de ejemplo"] = "⚠️ Données d'exemple"
        m["Rápida CC"] = "Rapide DC"
        m["Mixto CA/CC"] = "Mixte AC/DC"
        m["Casa CA"] = "Domicile AC"
        m["TARIFAS ENERGÍA Y COMBUSTIBLE · SINCRONIZADO CON UNIT"] = "TARIFS ÉNERGIE ET CARBURANT · SYNCHRONISÉ AVEC UNIT"
        m["⛽⚡ REEV Activo"] = "⛽⚡ REEV actif"
        m["⚡ BEV 100%"] = "⚡ BEV 100 %"
        m["Modo C10 REEV (Batería + Gasolina 50 L) activado y enviado al coche"] = "Mode C10 REEV (batterie + essence 50 L) activé et envoyé à la voiture"
        m["Modo C10 BEV 100% Eléctrico activado y enviado al coche"] = "Mode C10 BEV 100 % électrique activé et envoyé à la voiture"
        m["Configura aquí los precios y se trasladan automáticamente a Qonecta Unit en el coche (válido para BEV y REEV):"] = "Définissez ici vos prix : ils sont transmis automatiquement à Qonecta Unit dans la voiture (valable pour BEV et REEV) :"
        m["● Tarifa activa"] = "● Tarif actif"
        m["🏠 LUZ EN CASA (CA)"] = "🏠 ÉLECTRICITÉ À DOMICILE (AC)"
        m["Carga doméstica"] = "Recharge à domicile"
        m["⚡ CARGA RÁPIDA (CC)"] = "⚡ RECHARGE RAPIDE (DC)"
        m["En ruta fuera"] = "Sur la route"
        m["⛽ GASOLINA 95 (REEV)"] = "⛽ ESSENCE SP95 (REEV)"
        m["Motor extensor C10"] = "Prolongateur d'autonomie C10"
        m["Comparativa ahorro"] = "Comparatif économies"
        m["🛢️ DIÉSEL (COMPARATIVA)"] = "🛢️ DIESEL (COMPARATIF)"
        m["Frente a SUV diésel"] = "Face à un SUV diesel"
        m["🏠 Usar Casa"] = "🏠 Tarif domicile"
        m["⚡ Usar Rápida"] = "⚡ Tarif rapide"
        m["🔄 Mixto 70/30"] = "🔄 Mixte 70/30"
        m["✏️ Editar precios (Casa, Carga rápida, Gasolina, Diésel y REEV)"] = "✏️ Modifier les prix (domicile, recharge rapide, essence, diesel et REEV)"
        m["Se guardarán en el compañero y se trasladarán automáticamente al Qonecta Unit del coche."] = "Ils seront enregistrés dans Companion et transmis automatiquement à Qonecta Unit dans la voiture."
        m["🏠 Electricidad en casa CA (€/kWh)"] = "🏠 Électricité à domicile AC (€/kWh)"
        m["⚡ Carga rápida fuera CC (€/kWh)"] = "⚡ Recharge rapide extérieure DC (€/kWh)"
        m["⛽ Precio Gasolina 95 (€/L · REEV y comparativa)"] = "⛽ Prix essence SP95 (€/L · REEV et comparatif)"
        m["🛢️ Precio Diésel (€/L · comparativa)"] = "🛢️ Prix diesel (€/L · comparatif)"
        m["✓ Modo C10 REEV (Eléctrico + Gasolina 50 L)"] = "✓ Mode C10 REEV (électrique + essence 50 L)"
        m["Modo C10 BEV (100% Eléctrico) · Pulsa para cambiar a REEV"] = "Mode C10 BEV (100 % électrique) · Appuyez pour passer en REEV"
        m["Precios de Energía y Combustible"] = "Prix de l'énergie et du carburant"
        m["Guardar y enviar al Unit"] = "Enregistrer et envoyer à Unit"
        m["✓ Tarifas guardadas y sincronizadas con Qonecta Unit"] = "✓ Tarifs enregistrés et synchronisés avec Qonecta Unit"
        m["Cancelar"] = "Annuler"
        m["Energía"] = "Énergie"
        m["Viajes"] = "Trajets"
        m["30 días"] = "30 jours"
        m["Trayecto en curso · Telemetría real C10"] = "Trajet en cours · Télémétrie réelle C10"
        m["Trayecto C10"] = "Trajet C10"
        m["🔒 [OCULTO] "] = "🔒 [MASQUÉ] "
        m["Conecta el móvil a Qonecta Unit en el coche para sincronizar tus viajes reales"] = "Connectez le téléphone à Qonecta Unit dans la voiture pour synchroniser vos trajets réels"
        m["● Sincronizado bidireccionalmente con Qonecta Unit (Móvil ↔ Coche)"] = "● Synchronisé dans les deux sens avec Qonecta Unit (téléphone ↔ voiture)"
        m["Sin cargas todavía"] = "Aucune recharge pour l'instant"
    }

    private fun part2(m: HashMap<String, String>) {
        m["Se guardan solas al desenchufar el coche."] = "Elles s'enregistrent toutes seules quand vous débranchez la voiture."
        m["Sin viajes todavía"] = "Aucun trajet pour l'instant"
        m["Llegan solos desde Qonecta Unit+ en el coche."] = "Ils arrivent tout seuls depuis Qonecta Unit+ dans la voiture."
        m["ÚLTIMOS 30 DÍAS · EVOLUCIÓN Y AHORRO REAL"] = "30 DERNIERS JOURS · ÉVOLUTION ET ÉCONOMIES RÉELLES"
        m["RECORRIDO"] = "DISTANCE"
        m["MEDIA MES"] = "MOY. MOIS"
        m["COSTE"] = "COÛT"
        m["HISTORIAL DE VIAJES · PRIVACIDAD MÓVIL ↔ UNIT"] = "HISTORIQUE DES TRAJETS · CONFIDENTIALITÉ TÉLÉPHONE ↔ UNIT"
        m["Si ocultas o eliminas un viaje aquí, se ocultará o eliminará automáticamente en el Qonecta Unit del coche."] = "Si vous masquez ou supprimez un trajet ici, il sera automatiquement masqué ou supprimé dans Qonecta Unit sur la voiture."
        m["Aún no hay recorridos guardados (≥ 0,2 km). Al conducir tu C10 y poner P al aparcar, tus viajes reales se sincronizarán aquí."] = "Aucun trajet enregistré pour l'instant (≥ 0,2 km). Quand vous roulerez avec votre C10 et passerez sur P pour vous garer, vos trajets réels se synchroniseront ici."
        m["👁 Mostrar"] = "👁 Afficher"
        m["👁 Ocultar"] = "👁 Masquer"
        m["Viaje visible de nuevo en Móvil y Unit"] = "Trajet de nouveau visible sur le téléphone et Unit"
        m["Viaje oculto por privacidad en Móvil y Unit"] = "Trajet masqué par confidentialité sur le téléphone et Unit"
        m["Eliminar viaje"] = "Supprimer le trajet"
        m["¿Seguro que quieres eliminar este viaje permanentemente en el compañero y en el Qonecta Unit del coche?"] = "Voulez-vous vraiment supprimer définitivement ce trajet dans Companion et dans Qonecta Unit sur la voiture ?"
        m["Eliminar en ambos"] = "Supprimer des deux côtés"
        m["Viaje eliminado en el móvil y en Qonecta Unit"] = "Trajet supprimé du téléphone et de Qonecta Unit"
        m["🗺 Mapa"] = "🗺 Carte"
        m["Eliminar"] = "Supprimer"
        m["💶 Tarifas: casa %.2f €/kWh · rápida %.2f €/kWh · gasolina %.2f €/L"] = "💶 Tarifs : domicile %.2f €/kWh · rapide %.2f €/kWh · essence %.2f €/L"
        m["⚙️ Editar"] = "⚙️ Modifier"
        m["Casa · Home Assistant"] = "Maison · Home Assistant"
        m["● Sin conexión con"] = "● Pas de connexion à"
        m["● Domótica inteligente sincronizada con la llegada del C10"] = "● Domotique synchronisée avec l'arrivée du C10"
        m["⚙️ Servidor HA"] = "⚙️ Serveur HA"
        m["Sin configurar"] = "Non configuré"
        m["Sin conexión"] = "Pas de connexion"
        m["Sin dispositivos todavía"] = "Aucun appareil pour l'instant"
        m["Tu casa responde cuando llega el coche: garaje, luces, cargador."] = "Votre maison réagit à l'arrivée de la voiture : garage, lumières, borne."
        m["Servidor"] = "Serveur"
        m["🔄 Actualizar HA"] = "🔄 Actualiser HA"
        m["📤 Enviar HA al C10"] = "📤 Envoyer HA au C10"
        m["✓ Home Assistant enviado al coche"] = "✓ Home Assistant envoyé à la voiture"
        m["📌 Guardado: se enviará al coche al conectar"] = "📌 Enregistré : sera envoyé à la voiture à la connexion"
        m["HOME ASSISTANT EN VIVO"] = "HOME ASSISTANT EN DIRECT"
        m["⏳ Conectando con"] = "⏳ Connexion à"
        m["Cerrar"] = "Fermer"
        m["Abrir"] = "Ouvrir"
        m["Bloquear"] = "Verrouiller"
        m["Ejecutar"] = "Exécuter"
        m["Apagar"] = "Éteindre"
        m["Encender"] = "Allumer"
        m["pulsa «⚙️ Servidor HA» arriba para conectar tu Home Assistant real (y enviarlo al C10)"] = "appuyez sur « ⚙️ Serveur HA » ci-dessus pour connecter votre vrai Home Assistant (et l'envoyer au C10)"
        m["ASÍ SE VERÁ · GARAJE Y CARGADOR (EJEMPLO)"] = "APERÇU · GARAGE ET BORNE (EXEMPLE)"
        m["🚪 Puerta Garaje"] = "🚪 Porte de garage"
        m["Ejemplo · Home Assistant"] = "Exemple · Home Assistant"
        m["Programado 00:00 h"] = "Programmé 00:00"
        m["💡 Luces Porche"] = "💡 Lumières du porche"
        m["Encendido automático"] = "Allumage automatique"
        m["🌡️ Clima Salón"] = "🌡️ Clim salon"
        m["21,5 °C · Bomba calor"] = "21,5 °C · Pompe à chaleur"
        m["SINCRONIZACIÓN CON QONECTA UNIT+ EXTENDED"] = "SYNCHRONISATION AVEC QONECTA UNIT+ EXTENDED"
        m["Configura una sola vez la URL y el Token de Home Assistant en tu móvil y pulsa «📤 Enviar HA al C10». Así podrás abrir el garaje y controlar luces o wallbox directamente desde la pantalla del coche sin escribir tokens largos en el C10."] = "Configurez une seule fois l'URL et le jeton de Home Assistant sur votre téléphone, puis appuyez sur « 📤 Envoyer HA au C10 ». Vous pourrez ainsi ouvrir le garage et piloter les lumières ou la wallbox directement depuis l'écran de la voiture, sans saisir de longs jetons sur le C10."
        m["Planificador de Ruta EV"] = "Planificateur d'itinéraire VE"
        m["¿A dónde vamos?"] = "Où allons-nous ?"
        m["ℹ️ Sin telemetría en vivo ahora mismo · Puedes enviar destinos igualmente: quedarán en cola para el planificador EV del C10 o abrirse en Google Maps."] = "ℹ️ Pas de télémétrie en direct pour l'instant · Vous pouvez quand même envoyer des destinations : elles seront mises en file d'attente pour le planificateur VE du C10 ou ouvertes dans Google Maps."
        m["👻 Abrir directamente en Waze / Android Auto"] = "👻 Ouvrir directement dans Waze / Android Auto"
        m["🗺️ Abrir directamente en Google Maps / Android Auto"] = "🗺️ Ouvrir directement dans Google Maps / Android Auto"
        m["NAVEGADOR Y DESTINO AL C10"] = "NAVIGATION ET DESTINATION VERS LE C10"
        m["🟢 Coche conectado: al pulsar «Enviar destino al C10», Qonecta Unit+ Extended calculará al instante la ruta real con relieve y paradas de carga CC."] = "🟢 Voiture connectée : en appuyant sur « Envoyer la destination au C10 », Qonecta Unit+ Extended calculera aussitôt l'itinéraire réel avec le relief et les étapes de recharge DC."
        m["💡 Consejo: también puedes pulsar «Compartir» desde Google Maps o WhatsApp y elegir «Qonecta Companion» para mandar el destino directamente al coche."] = "💡 Astuce : vous pouvez aussi appuyer sur « Partager » dans Google Maps ou WhatsApp et choisir « Qonecta Companion » pour envoyer la destination directement à la voiture."
        m["Destino (ej. Madrid, Valencia, Santiago, Lisboa…)"] = "Destination (ex. Paris, Lyon, Bordeaux, Lisbonne…)"
        m["Parada de carga CC opcional (ej. Zunder, Ionity…)"] = "Étape de recharge DC facultative (ex. Ionity, Electra…)"
        m["🚗 Enviar destino al planificador del coche (C10)"] = "🚗 Envoyer la destination au planificateur de la voiture (C10)"
        m["Escribe un destino o pega un enlace de Google Maps"] = "Saisissez une destination ou collez un lien Google Maps"
        m["Escribe un destino para abrir la ruta"] = "Saisissez une destination pour ouvrir l'itinéraire"
        m["⭐ Guardar esta ruta en Mis Rutas Favoritas"] = "⭐ Enregistrer cet itinéraire dans Mes itinéraires favoris"
        m["⚡ MIS REDES Y CARGADORES FAVORITOS"] = "⚡ MES RÉSEAUX ET BORNES FAVORIS"
        m["Prioridad inteligente sin bloquear rutas: el coche elige primero tus redes ⭐ y muestra su coste real €/kWh. Lo que cambies aquí se sincroniza con el C10."] = "Priorité intelligente sans bloquer d'itinéraire : la voiture choisit d'abord vos réseaux ⭐ et affiche leur coût réel en €/kWh. Ce que vous modifiez ici se synchronise avec le C10."
        m["Sin redes ⭐ configuradas todavía (usando todos los cargadores por potencia)."] = "Aucun réseau ⭐ configuré pour l'instant (toutes les bornes sont classées par puissance)."
        m["⚙ Configurar redes, tarifas y estaciones"] = "⚙ Configurer réseaux, tarifs et stations"
        m["⭐ MIS RUTAS FAVORITAS"] = "⭐ MES ITINÉRAIRES FAVORIS"
        m["Aún no has guardado ninguna ruta favorita. Añade tus viajes habituales aquí o guárdalos desde el coche (se sincronizan automáticamente)."] = "Vous n'avez encore enregistré aucun itinéraire favori. Ajoutez ici vos trajets habituels ou enregistrez-les depuis la voiture (synchronisation automatique)."
        m["vía"] = "via"
        m["🚗 Al C10"] = "🚗 Au C10"
        m["➕ Añadir ruta favorita"] = "➕ Ajouter un itinéraire favori"
        m["Token de larga duración de Home Assistant"] = "Jeton d'accès longue durée Home Assistant"
        m["Conectar Home Assistant"] = "Connecter Home Assistant"
        m["Guardar"] = "Enregistrer"
        m["Este viaje no tiene recorrido GPS. Se guarda en los viajes nuevos con Qonecta Unit 0.6.47 o posterior."] = "Ce trajet n'a pas de tracé GPS. Il est enregistré pour les nouveaux trajets avec Qonecta Unit 0.6.47 ou version ultérieure."
        m["⚡ Parada CC (18%→80%)"] = "⚡ Étape DC (18 %→80 %)"
        m["Llegada 34%"] = "Arrivée 34 %"
        m["⭐ Nueva ruta favorita"] = "⭐ Nouvel itinéraire favori"
        m["✎ Editar ruta favorita"] = "✎ Modifier l'itinéraire favori"
        m["Ponle un nombre corto y el destino (ciudad, dirección o enlace de Google Maps). Se sincronizará con Qonecta Unit en el C10."] = "Donnez-lui un nom court et une destination (ville, adresse ou lien Google Maps). Il sera synchronisé avec Qonecta Unit sur le C10."
        m["Nombre (ej. Pueblo, Playa, Oficina…)"] = "Nom (ex. Campagne, Plage, Bureau…)"
        m["Destino o enlace de Google Maps"] = "Destination ou lien Google Maps"
        m["Parada de carga opcional (ej. Zunder Motilla)"] = "Étape de recharge facultative (ex. Ionity…)"
        m["✓ Guardar"] = "✓ Enregistrer"
        m["⚡ Redes de carga y tarifas"] = "⚡ Réseaux de recharge et tarifs"
        m["Toca ⭐ (preferir), Normal o 🚫 (evitar) y el precio €/kWh de tu tarifa si quieres coste exacto en ruta."] = "Touchez ⭐ (préférer), Normal ou 🚫 (éviter) et le prix €/kWh de votre tarif pour un coût exact sur l'itinéraire."
        m["Por defecto"] = "Par défaut"
        m["✓ Guardar y enviar al C10"] = "✓ Enregistrer et envoyer au C10"
        m["⚡ DIARIO DE CARGAS Y COSTE REAL (30 DÍAS)"] = "⚡ JOURNAL DES RECHARGES ET COÛT RÉEL (30 JOURS)"
        m["CARGAS"] = "RECHARGES"
        m["ENERGÍA"] = "ÉNERGIE"
        m["COSTE REAL"] = "COÛT RÉEL"
        m["CA/CC aplicado"] = "AC/DC appliqué"
        m["Las cargas se guardarán automáticamente al desenchufar el coche (o añade una manualmente)."] = "Les recharges s'enregistrent automatiquement quand vous débranchez la voiture (ou ajoutez-en une manuellement)."
        m["+ Añadir carga manual"] = "+ Ajouter une recharge manuelle"
        m["📊 Hoja de cálculo"] = "📊 Tableur"
        m["💾 Copia de seguridad"] = "💾 Sauvegarde"
        m["📥 Restaurar"] = "📥 Restaurer"
        m["Aún no hay cargas que exportar"] = "Aucune recharge à exporter pour l'instant"
        m["Inicio"] = "Début"
        m["Fin"] = "Fin"
        m["Duración (min)"] = "Durée (min)"
        m["Tipo"] = "Type"
        m["% inicio"] = "% initial"
        m["% fin"] = "% final"
        m["Potencia máx. (kW)"] = "Puissance max. (kW)"
        m["Coste (€)"] = "Coût (€)"
        m["CA (casa)"] = "AC (domicile)"
        m["CC (rápida)"] = "DC (rapide)"
        m["Exportar cargas"] = "Exporter les recharges"
        m["Guardar copia (Drive, correo…)"] = "Enregistrer une sauvegarde (Drive, e-mail…)"
        m["Ese archivo no es una copia de cargas de Qonecta"] = "Ce fichier n'est pas une sauvegarde de recharges Qonecta"
        m["Copia leída: no había cargas nuevas"] = "Sauvegarde lue : aucune nouvelle recharge"
        m["Aún no hay cargas guardadas."] = "Aucune recharge enregistrée pour l'instant."
        m["¿Borrar esta carga del historial?"] = "Supprimer cette recharge de l'historique ?"
        m["Borrar"] = "Supprimer"
        m["⚡ Historial de cargas"] = "⚡ Historique des recharges"
        m["⚡ Registrar carga manual"] = "⚡ Saisir une recharge manuelle"
        m["🏠 Casa CA"] = "🏠 Domicile AC"
        m["⚡ Rápida CC"] = "⚡ Rapide DC"
        m["SoC inicial (%) → final (%)"] = "SoC initial (%) → final (%)"
        m["📄 INFORME DE BATERÍA, NEUMÁTICOS Y GASTOS"] = "📄 RAPPORT BATTERIE, PNEUS ET DÉPENSES"
        m["Exporta un CSV completo para Excel (batería, odómetro, TPMS, cargas y viajes) o comparte el resumen."] = "Exportez un CSV complet pour Excel (batterie, compteur kilométrique, TPMS, recharges et trajets) ou partagez le résumé."
        m["📤 Exportar CSV"] = "📤 Exporter CSV"
        m["📋 Compartir texto"] = "📋 Partager le texte"
        m["Escribe las 6 cifras o escanea el QR de la pantalla del coche"] = "Saisissez les 6 chiffres ou scannez le QR affiché sur l'écran de la voiture"
        m["📷 QR leído · Vinculando con tu coche…"] = "📷 QR lu · Appairage avec votre voiture…"
        m["🔗 Enviando PIN al coche…"] = "🔗 Envoi du PIN à la voiture…"
        m["Coche"] = "Voiture"
        m["Casa"] = "Maison"
        m["Planificar ruta"] = "Planifier un itinéraire"
        m["🔵 Emparejando con tu coche…"] = "🔵 Appairage avec votre voiture…"
        m["🟡 Buscando el coche…"] = "🟡 Recherche de la voiture…"
        m["🚗 Vincula tu Leapmotor C10"] = "🚗 Appairez votre Leapmotor C10"
        m["🔵 En espera del Bluetooth del coche"] = "🔵 En attente du Bluetooth de la voiture"
        m["⚪ En espera"] = "⚪ En veille"
        m["Conexión"] = "Connexion"
        m["Conecta el móvil con la pantalla del coche para ver telemetría en vivo, viajes y enviar destinos."] = "Connectez le téléphone à l'écran de la voiture pour voir la télémétrie en direct et les trajets, et envoyer des destinations."
        m["Sin notificación fija: empezará a buscar automáticamente en cuanto el móvil conecte al Bluetooth del coche."] = "Sans notification permanente : la recherche démarre automatiquement dès que le téléphone se connecte au Bluetooth de la voiture."
        m["🔵 Elige el Bluetooth de tu coche"] = "🔵 Choisissez le Bluetooth de votre voiture"
        m["Cambiar"] = "Changer"
        m["Elegir"] = "Choisir"
        m["🔋 Auto-buscar solo por Bluetooth"] = "🔋 Recherche auto via Bluetooth uniquement"
        m["Sin notificación fija en casa: arranca al subir al coche y se para al bajar."] = "Sans notification permanente à la maison : démarre quand vous montez en voiture et s'arrête quand vous en descendez."
        m["⚠️ Permisos recomendados:"] = "⚠️ Autorisations recommandées :"
        m["Bluetooth cercano"] = "Bluetooth à proximité"
        m["Notificaciones"] = "Notifications"
        m["Abrir Maps automático"] = "Ouverture auto de Maps"
        m["Sin ahorro batería"] = "Batterie non restreinte"
        m["En el coche pulsa «📱 Companion» y escanea el QR (recomendado) o escribe el PIN de 6 cifras:"] = "Dans la voiture, appuyez sur « 📱 Companion » et scannez le QR (recommandé) ou saisissez le PIN à 6 chiffres :"
        m["📷 Escanear QR del coche"] = "📷 Scanner le QR de la voiture"
        m["🔗 Vincular con PIN"] = "🔗 Appairer avec le PIN"
        m["▶ Conectar"] = "▶ Connecter"
        m["🔄 Reconectar"] = "🔄 Reconnecter"
        m["⏸ Pausar"] = "⏸ Pause"
        m["🛋️ Configurar C10 desde el sofá"] = "🛋️ Configurer le C10 depuis le canapé"
        m["Envía Home Assistant, tu lista IPTV y el color de barra lateral al coche sin teclear en la pantalla."] = "Envoyez Home Assistant, votre liste IPTV et la couleur de la barre latérale à la voiture sans rien taper sur son écran."
        m["📷\nLeer QR"] = "📷\nLire le QR"
        m["🔑\nPIN manual"] = "🔑\nPIN manuel"
        m["🗑\nOlvidar"] = "🗑\nOublier"
        m["🚀 Actualizar Qonecta Unit (en el coche)"] = "🚀 Mettre à jour Qonecta Unit (dans la voiture)"
        m["Envía el .apk por Wi-Fi Direct (~2 s) o Bluetooth al coche, verifica SHA-256, lo guarda en Descargas/QonectaUnit/ y abre Archivos en la pantalla para instalar con un toque."] = "Envoie le .apk à la voiture via Wi-Fi Direct (~2 s) ou Bluetooth, vérifie le SHA-256, l'enregistre dans Téléchargements/QonectaUnit/ et ouvre Fichiers à l'écran pour l'installer d'une touche."
        m["✖ Cancelar envío"] = "✖ Annuler l'envoi"
        m["📦 Enviar APK del móvil"] = "📦 Envoyer l'APK du téléphone"
        m["🌐 Buscar en qonecta.app"] = "🌐 Rechercher sur qonecta.app"
        m["📲 Actualizaciones de Qonecta Companion"] = "📲 Mises à jour de Qonecta Companion"
        m["⏳ Buscando…"] = "⏳ Recherche…"
        m["🔄 Buscar actualizaciones"] = "🔄 Rechercher des mises à jour"
        m["📱 Widget en tu pantalla de inicio"] = "📱 Widget sur votre écran d'accueil"
        m["Controla tu C10 sin abrir la app: botón de conexión, batería en vivo, cerrar/abrir inteligente, maletero, clima, localizar y órdenes por voz (4×3, 4×2 y 2×2)."] = "Contrôlez votre C10 sans ouvrir l'appli : bouton de connexion, batterie en direct, verrouillage/déverrouillage intelligent, coffre, clim, localisation et commandes vocales (4×3, 4×2 et 2×2)."
        m["➕ Añadir widget a la pantalla de inicio"] = "➕ Ajouter le widget à l'écran d'accueil"
        m["📋 Soporte, Logs y Comunidad"] = "📋 Assistance, journaux et communauté"
        m["Si necesitas reportar un fallo en qonecta.app, exporta los registros privados (sin contraseñas ni VIN) en un toque:"] = "Pour signaler un problème sur qonecta.app, exportez les journaux anonymisés (sans mots de passe ni VIN) d'une seule touche :"
        m["📥 Logs del coche"] = "📥 Journaux de la voiture"
        m["⏳ Solicitando registros en vivo a Qonecta Unit…"] = "⏳ Demande des journaux en direct à Qonecta Unit…"
        m["⚠️ Sin conexión con el coche ni logs previos guardados. Conéctate una vez al C10 y se sincronizarán solos."] = "⚠️ Voiture hors ligne et aucun journal enregistré. Connectez-vous une fois à votre C10 et ils se synchroniseront tout seuls."
        m["📱 Log Companion"] = "📱 Journal Companion"
        m["Guía Companion"] = "Guide Companion"
        m["Ver aviso →"] = "Voir l'avertissement →"
        m["O introduce el PIN de 6 cifras mostrado en Qonecta Unit del coche:"] = "Ou saisissez le PIN à 6 chiffres affiché dans Qonecta Unit sur la voiture :"
        m["🔑 Re-emparejar con el coche"] = "🔑 Réappairer avec la voiture"
        m["Vincular"] = "Appairer"
        m["Entendido"] = "Compris"
        m["Elige el idioma de Qonecta Companion y del widget de pantalla de inicio:"] = "Choisissez la langue de Qonecta Companion et du widget de l'écran d'accueil :"
        m["Automático (sistema)"] = "Automatique (système)"
        m["🇪🇸 Idioma configurado en Español"] = "🇫🇷 Langue réglée sur le français"
        m["tu coche"] = "votre voiture"
        m["🔗 Conexión automática"] = "🔗 Connexion automatique"
        m["Asociar"] = "Associer"
        m["Ahora no"] = "Pas maintenant"
        m["✅ Coche asociado: Companion se conectará solo al subir al coche"] = "✅ Voiture associée : Companion se connectera tout seul en montant dans la voiture"
        m["Da permiso de Dispositivos cercanos y vuelve a pulsar"] = "Accordez l'autorisation Appareils à proximité et appuyez à nouveau"
        m["No hay dispositivos Bluetooth emparejados en el móvil"] = "Aucun appareil Bluetooth appairé sur le téléphone"
        m["Sin nombre"] = "Sans nom"
    }

    private fun part3(m: HashMap<String, String>) {
        m["¿Cuál es tu coche?"] = "Quelle est votre voiture ?"
        m["☕ Apoyar Qonecta · por CharlysEV"] = "☕ Soutenir Qonecta · par CharlysEV"
        m["Qonecta Unit y Qonecta Companion se desarrollan de forma abierta e independiente para que disfrutes al máximo tu Leapmotor C10 sin suscripciones ni bloqueos.\n\nSi te gusta el proyecto y quieres invitar a un café o echar una mano:"] = "Qonecta Unit et Qonecta Companion sont développés de façon ouverte et indépendante pour que vous profitiez au maximum de votre Leapmotor C10, sans abonnement ni verrouillage.\n\nSi le projet vous plaît et que vous voulez offrir un café ou donner un coup de main :"
        m["💙 Apoyar por PayPal"] = "💙 Soutenir via PayPal"
        m["☕ Invitar a un café en Ko-fi"] = "☕ Offrir un café sur Ko-fi"
        m["⏳ Generando informe privado de Qonecta Companion…"] = "⏳ Génération du rapport anonymisé de Qonecta Companion…"
        m["Ya hay una transferencia OTA en curso."] = "Un transfert OTA est déjà en cours."
        m["⚠️ Conecta primero Companion con el coche (arriba debe poner «● Conectado»)."] = "⚠️ Connectez d'abord Companion à la voiture (en haut, il doit être indiqué « ● Connecté »)."
        m["No se pudo abrir el selector de archivos."] = "Impossible d'ouvrir le sélecteur de fichiers."
        m["🌐 Versiones en qonecta.app"] = "🌐 Versions sur qonecta.app"
        m["Las versiones públicas (CORE) se pueden descargar y enviar al coche en 1 toque desde aquí. Las betas privadas (Unit+ Extended) descárgalas primero en tu móvil desde qonecta.app y luego envíalas con «📦 Enviar APK del móvil»."] = "Les versions publiques (CORE) se téléchargent et s'envoient à la voiture en 1 appui d'ici. Les bêtas privées (Unit+ Extended) doivent d'abord être téléchargées sur votre téléphone depuis qonecta.app, puis envoyées via « 📦 Envoyer l'APK du téléphone »."
        m["⏳ Consultando qonecta.app/api/releases…"] = "⏳ Consultation de qonecta.app/api/releases…"
        m["🌐 Abrir qonecta.app (Beta Extended)"] = "🌐 Ouvrir qonecta.app (Bêta Extended)"
        m["⬇ Descargar y enviar al coche"] = "⬇ Télécharger et envoyer à la voiture"
        m["⚠️ Conecta primero Companion con el coche para poder enviárselo."] = "⚠️ Connectez d'abord Companion à la voiture pour pouvoir l'envoyer."
        m["¿Olvidar el coche?"] = "Oublier la voiture ?"
        m["Tendrás que volver a emparejar con un código nuevo."] = "Vous devrez appairer à nouveau avec un nouveau code."
        m["Olvidar"] = "Oublier"
        m["Dar"] = "Accorder"
        m["📤 Compartir registros"] = "📤 Partager les journaux"
        m["📋 Copiar"] = "📋 Copier"
        m["Radio: tu lista M3U (pestaña «Mi lista»)"] = "Radio : votre liste M3U (onglet « Ma liste »)"
        m["Configurar C10 desde el sofá"] = "Configurer votre C10 depuis le canapé"
        m["Enviar al coche"] = "Envoyer à la voiture"
        m["✓ Configuración aplicada en tu Qonecta Unit del C10"] = "✓ Configuration appliquée dans Qonecta Unit de votre C10"
        m["📌 Guardada en cola: se aplicará en tu C10 en cuanto conectes"] = "📌 En file d'attente : sera appliquée sur votre C10 dès la connexion"
        m["⏳ Comprobando última versión en qonecta.app…"] = "⏳ Recherche de la dernière version sur qonecta.app…"
        m["• Actualización disponible directamente desde qonecta.app sin entrar en la web."] = "• Mise à jour disponible directement depuis qonecta.app sans passer par le site."
        m["⬇ Descargar e instalar"] = "⬇ Télécharger et installer"
        m["⏳ Iniciando descarga desde qonecta.app…"] = "⏳ Démarrage du téléchargement depuis qonecta.app…"
        m["✓ Verificado (SHA-256 OK). Abriendo instalador…"] = "✓ Vérifié (SHA-256 OK). Ouverture du programme d'installation…"
        m["Permite «Instalar aplicaciones desconocidas» para Qonecta Companion y vuelve atrás"] = "Autorisez « Installer des applis inconnues » pour Qonecta Companion et revenez"
        m["Más tarde"] = "Plus tard"
        m["✓ Entendido"] = "✓ Compris"
        m["Aviso legal y uso experimental"] = "Mentions légales et usage expérimental"
        m["Qonecta Companion y Qonecta Unit son proyectos gratuitos, independientes, de código abierto y carácter experimental creados por la comunidad. No tienen relación, patrocinio ni autorización de Leapmotor, Stellantis, Google ni Apple. El software se ofrece «tal cual» (AS IS) sin garantías; los autores no se hacen responsables de desperfectos, fallos o pérdida de garantía. Cada usuario actúa voluntariamente bajo su propio criterio y exclusiva responsabilidad."] = "Qonecta Companion et Qonecta Unit sont des projets gratuits, indépendants, open source et expérimentaux créés par la communauté. Ils n'ont aucun lien avec Leapmotor, Stellantis, Google ou Apple, ni parrainage ou autorisation de leur part. Le logiciel est fourni « tel quel » (AS IS), sans garantie ; les auteurs déclinent toute responsabilité en cas de dommages, de pannes ou de perte de garantie. Chaque utilisateur agit volontairement, selon son propre jugement et sous sa seule responsabilité."
        m["✓ Entiendo y acepto"] = "✓ Je comprends et j'accepte"
        m["Parada"] = "Étape"
        m["Rutas del coche"] = "Itinéraires de la voiture"
        m["Rutas que manda el planificador de Qonecta Unit"] = "Itinéraires envoyés par le planificateur de Qonecta Unit"
        m["Ruta del coche: toca para abrir Waze"] = "Itinéraire de la voiture : appuyez pour ouvrir Waze"
        m["Ruta del coche: toca para abrir Google Maps"] = "Itinéraire de la voiture : appuyez pour ouvrir Google Maps"
        m["Apoyar"] = "Soutenir"
        m["✓ Datos actualizados"] = "✓ Données actualisées"
        m["🔗 Vincula con Qonecta Unit+ Extended para ver telemetría en vivo, viajes y enviar destinos"] = "🔗 Appairez avec Qonecta Unit+ Extended pour la télémétrie en direct, les trajets et l'envoi de destinations"
        m["Vincular →"] = "Appairer →"
        m["Ficha ▾"] = "Fiche ▾"
        m["Sin datos del coche todavía."] = "Pas encore de données de la voiture."
        m["Coche abierto."] = "Voiture déverrouillée."
        m["Puerta o maletero abierto."] = "Porte ou coffre ouvert."
        m["Ventanillas abiertas."] = "Vitres ouvertes."
        m["Revisa los neumáticos."] = "Vérifiez les pneus."
        m["Todo en orden."] = "Tout est en ordre."
        m["Cargando."] = "En recharge."
        m["Se detendrá la carga si estaba activa y se liberará el conector del cargador."] = "La recharge sera arrêtée si elle est en cours et le connecteur de la borne sera libéré."
        m["¿Seguro? La orden se envía al coche por la nube de Leapmotor."] = "Vous êtes sûr ? La commande est envoyée à la voiture via le cloud Leapmotor."
        m["Enviar"] = "Envoyer"
        m["En vivo desde el coche"] = "En direct depuis la voiture"
        m["Clima"] = "Climatisation"
        m["Encendido"] = "Allumée"
        m["Bajar temperatura"] = "Baisser la température"
        m["Subir temperatura"] = "Monter la température"
        m["Cerrado"] = "Verrouillée"
        m["Toca para abrir"] = "Appuyez pour déverrouiller"
        m["Abierto"] = "Déverrouillée"
        m["Toca para cerrar"] = "Appuyez pour verrouiller"
        m["Estado sin saber"] = "État inconnu"
        m["Cargando"] = "En recharge"
        m["Enchufado"] = "Branchée"
        m["Sin enchufar"] = "Non branchée"
        m["Cargas y tarifas"] = "Recharges et tarifs"
        m["Desempañar"] = "Dégivrer"
        m["Ventanillas"] = "Vitres"
        m["Maletero"] = "Coffre"
        m["Cable"] = "Câble"
        m["Enviando orden al coche…"] = "Envoi de la commande à la voiture…"
        m["Configura la cuenta Leapmotor abajo para enviar órdenes"] = "Configurez le compte Leapmotor ci-dessous pour envoyer des commandes"
        m["Guarda el PIN del coche en ⚙️ Ajustes para enviar órdenes"] = "Enregistrez le PIN de la voiture dans ⚙️ Réglages pour envoyer des commandes"
        m["Rutina de salida"] = "Routine de départ"
        m["Te avisa 15 min antes para preclimatizar"] = "Vous prévient 15 min avant pour préclimatiser"
        m["Activar"] = "Activer"
        m["L–V"] = "Lun–Ven"
        m["Cada día"] = "Chaque jour"
        m["cargando"] = "en recharge"
        m["enchufado"] = "branchée"
        m["Batería"] = "Batterie"
        m["Cargas"] = "Recharges"
        m["Cierre"] = "Verrouillage"
        m["Abiertas"] = "Ouvertes"
        m["Cerradas"] = "Fermées"
        m["Mover"] = "Régler"
        m["Cable de carga"] = "Câble de recharge"
        m["Soltar"] = "Libérer"
        m["cada día"] = "chaque jour"
        m["Desactivada"] = "Désactivée"
        m["Aspecto"] = "Apparence"
        m["Tema"] = "Thème"
        m["Diseño de las pestañas"] = "Disposition des onglets"
        m["Una banda de color con lo importante y los mandos en baldosas."] = "Une bande de couleur avec l'essentiel et les commandes en tuiles."
        m["El coche y sus botones lo primero."] = "La voiture et ses boutons d'abord."
        m["Una frase y cada cosa en su línea, con su botón."] = "Une phrase et chaque élément sur sa ligne, avec son bouton."
        m["Las tarjetas de siempre."] = "Les cartes habituelles."
        m["Ajustes"] = "Réglages"
        m["📦 Enviar APK del móvil al coche (actualizar Unit)"] = "📦 Envoyer l'APK du téléphone à la voiture (mettre à jour Unit)"
        m["💙 Apoyar el proyecto"] = "💙 Soutenir le projet"
        m["⚙️ Ajustes"] = "⚙️ Réglages"
        m["Nube"] = "Cloud"
        m["BATERÍA"] = "BATTERIE"
        m["AUTONOMÍA"] = "AUTONOMIE"
        m["Objetivo"] = "Objectif"
        m["En marcha"] = "En route"
        m["Aparcado"] = "Garée"
        m["ESTADO"] = "ÉTAT"
        m["VELOCIDAD"] = "VITESSE"
        m["MARCHA"] = "RAPPORT"
        m["Kilometraje"] = "Kilométrage"
        m["Interior"] = "Habitacle"
        m["Temp. batería"] = "Temp. batterie"
        m["Potencia"] = "Puissance"
        m["Desde la última carga"] = "Depuis la dernière recharge"
        m["⚠ Revisar ›"] = "⚠ Vérifier ›"
        m["Normal ›"] = "Normal ›"
        m["Presión de los neumáticos"] = "Pression des pneus"
        m["Activa"] = "Activée"
        m["Abierta"] = "Déverrouillée"
        m["🔒 Seguridad"] = "🔒 Sécurité"
        m["Listo"] = "Prête"
        m["No listo"] = "Pas prête"
        m["En vivo (Unit)"] = "En direct (Unit)"
        m["Última señal"] = "Dernier signal"
        m["🪟 Ventanillas abiertas"] = "🪟 Vitres ouvertes"
        m["🪟 Ventanillas cerradas"] = "🪟 Vitres fermées"
        m["🪟 Ventanillas —"] = "🪟 Vitres —"
        m["🛡️ Puertas —"] = "🛡️ Portes —"
        m["🔓 Puerta / maletero abierto"] = "🔓 Porte / coffre ouvert"
        m["🛡️ Puertas cerradas"] = "🛡️ Portes fermées"
        m["Mía"] = "La mienne"
        m["Actualizando foto oficial del coche…"] = "Mise à jour de la photo officielle de la voiture…"
        m["Foto: "] = "Photo : "
        m["DI"] = "AVG"
        m["DD"] = "AVD"
        m["TI"] = "ARG"
        m["TD"] = "ARD"
        m["Maletero*"] = "Coffre*"
        m["❄️ Clima 22 °C"] = "❄️ Clim 22 °C"
        m["⛔ Apagar clima"] = "⛔ Couper la clim"
        m["📍 Localizar"] = "📍 Localiser"
        m["⚙️ Botones"] = "⚙️ Boutons"
        m["Guarda el PIN del coche abajo para enviar órdenes"] = "Enregistrez le PIN de la voiture ci-dessous pour envoyer des commandes"
        m["Listo para un comando nuevo"] = "Prêt pour une nouvelle commande"
        m["ÚLTIMA POSICIÓN CONOCIDA"] = "DERNIÈRE POSITION CONNUE"
        m["Abrir Maps →"] = "Ouvrir Maps →"
        m["⏳ Consultando posición…"] = "⏳ Recherche de la position…"
        m["🔄 Actualizar posición"] = "🔄 Actualiser la position"
        m["📍 Ver última posición en el mapa"] = "📍 Voir la dernière position sur la carte"
        m["El coche no ha enviado coordenadas GPS todavía."] = "La voiture n'a pas encore envoyé de coordonnées GPS."
        m["🅿️ Guardar plaza / parquímetro"] = "🅿️ Enregistrer la place / l'horodateur"
        m["🅿️ Plaza guardada"] = "🅿️ Place enregistrée"
        m["✏️ Editar"] = "✏️ Modifier"
        m["✕ Borrar"] = "✕ Effacer"
        m["⏰ Rutina de salida"] = "⏰ Routine de départ"
        m["Te avisa 15 min antes para pre-climatizar con 1 toque."] = "Vous prévient 15 min avant pour préclimatiser en 1 appui."
        m["Activar recordatorio"] = "Activer le rappel"
        m["Lunes a Viernes"] = "Du lundi au vendredi"
        m["Todos los días"] = "Tous les jours"
        m["Ej. Planta -2 · Columna B14"] = "Ex. Niveau -2 · Place B14"
        m["🅿️ Dónde aparqué"] = "🅿️ Où je me suis garé"
        m["Planta -1"] = "Niveau -1"
        m["Planta -2"] = "Niveau -2"
        m["Planta -3"] = "Niveau -3"
        m["Exterior"] = "Extérieur"
        m["PARQUÍMETRO (aviso 10 min antes)"] = "HORODATEUR (alerte 10 min avant)"
        m["Sin aviso"] = "Pas d'alerte"
        m["🚗 Elegir vehículo"] = "🚗 Choisir le véhicule"
        m["Cargando garaje de tu cuenta…"] = "Chargement du garage de votre compte…"
        m["No hay vehículos en la cuenta."] = "Aucun véhicule sur le compte."
        m["🪟 Ventanillas"] = "🪟 Vitres"
        m["Elige cuánto bajar las ventanillas o ciérralas. El coche solo admite estos pasos."] = "Choisissez de combien baisser les vitres, ou fermez-les. La voiture n'accepte que ces positions."
        m["🌬️ Ventilar (~20 %)"] = "🌬️ Aérer (~20 %)"
        m["↕️ A la mitad (~50 %)"] = "↕️ À mi-hauteur (~50 %)"
        m["⬇️ Del todo (100 %)"] = "⬇️ Complètement (100 %)"
        m["⬆️ Cerrar ventanillas"] = "⬆️ Fermer les vitres"
        m["Delantera izq."] = "Avant gauche"
        m["Delantera der."] = "Avant droit"
        m["Trasera izq."] = "Arrière gauche"
        m["Trasera der."] = "Arrière droit"
        m["🛞 Presión de los neumáticos"] = "🛞 Pression des pneus"
        m["PRESIÓN RECOMENDADA (EN FRÍO)"] = "PRESSION RECOMMANDÉE (À FROID)"
        m["Medir en frío · Comprueba la pegatina del pilar B de tu puerta."] = "Mesurer à froid · Vérifiez l'étiquette sur le montant B de votre portière."
        m["⚡ CARGANDO CC · RÁPIDA"] = "⚡ RECHARGE CC · RAPIDE"
        m["⚡ CARGANDO CA"] = "⚡ RECHARGE CA"
        m["✅ CARGA COMPLETADA"] = "✅ RECHARGE TERMINÉE"
        m["🔌 CABLE CONECTADO · EN ESPERA"] = "🔌 CÂBLE BRANCHÉ · EN ATTENTE"
        m["Batería lista: puedes desbloquear y retirar el cable."] = "Batterie prête : vous pouvez déverrouiller et retirer le câble."
        m["Sin flujo de potencia activo en este momento."] = "Aucun flux de puissance actif pour le moment."
        m["Leyendo tiempo restante desde el BMS…"] = "Lecture du temps restant depuis le BMS…"
        m["Hasta %d %%: +%.1f kWh · ~%.2f € casa / ~%.2f € CC"] = "Jusqu'à %d %% : +%.1f kWh · ~%.2f € maison / ~%.2f € CC"
        m["🔌 Desbloquear cable"] = "🔌 Déverrouiller le câble"
        m["Soltar cable"] = "Libérer le câble"
        m["✓ Carga actualizada"] = "✓ Recharge actualisée"
    }

    private fun part4(m: HashMap<String, String>) {
        m["📏 Unidades"] = "📏 Unités"
        m["Distancias, velocidad, consumo y moneda en viajes, autonomía y cargas. Los precios no se convierten: escribe los de tu tarifa."] = "Distances, vitesse, consommation et devise dans les trajets, l'autonomie et les recharges. Les prix ne sont pas convertis : saisissez ceux de votre tarif."
        m["millas · mi/kWh"] = "miles · mi/kWh"
        m["CUENTA LEAPMOTOR"] = "COMPTE LEAPMOTOR"
        m["Paso 1 de 3: importa el certificado de cliente"] = "Étape 1 sur 3 : importez le certificat client"
        m["Paso 2 de 3: entra con tu cuenta"] = "Étape 2 sur 3 : connectez-vous à votre compte"
        m["Paso 3 de 3: elige tu coche"] = "Étape 3 sur 3 : choisissez votre voiture"
        m["Sesión caducada: vuelve a entrar"] = "Session expirée : reconnectez-vous"
        m["Clave del servidor desconocida"] = "Clé du serveur inconnue"
        m["Último intento fallido"] = "Dernière tentative échouée"
        m["Activa · en pausa mientras manda Qonecta Unit"] = "Active · en pause tant que Qonecta Unit a la main"
        m["Activa · leyendo…"] = "Active · lecture…"
        m["Es el mismo certificado que usas en Qonecta+. Elige el .crt y el .key a la vez, o un único .p12/.pfx."] = "C'est le même certificat que dans Qonecta+. Choisissez le .crt et le .key ensemble, ou un seul fichier .p12/.pfx."
        m["📄 Importar certificado"] = "📄 Importer le certificat"
        m["🔑 Entrar con mi cuenta Leapmotor"] = "🔑 Se connecter avec mon compte Leapmotor"
        m["📄 Cambiar certificado"] = "📄 Changer de certificat"
        m["🚗 Elegir coche"] = "🚗 Choisir la voiture"
        m["Clave del servidor de Leapmotor"] = "Clé du serveur Leapmotor"
        m["Confiar"] = "Faire confiance"
        m["🔑 Volver a entrar"] = "🔑 Se reconnecter"
        m["🔢 Cambiar PIN"] = "🔢 Modifier le PIN"
        m["🔢 Guardar PIN"] = "🔢 Enregistrer le PIN"
        m["🔄 Leer ahora"] = "🔄 Lire maintenant"
        m["Estado leído"] = "État lu"
        m["🚗 Cambiar coche"] = "🚗 Changer de voiture"
        m["Cerrar sesión"] = "Se déconnecter"
        m["¿Cerrar la sesión de Leapmotor?"] = "Se déconnecter de Leapmotor ?"
        m["El certificado se queda guardado. Tendrás que volver a poner tu contraseña."] = "Le certificat reste enregistré. Vous devrez saisir à nouveau votre mot de passe."
        m["🔔 Notificación de carga en tiempo real"] = "🔔 Notification de recharge en temps réel"
        m["kW, % y aviso al terminar con botón para soltar cable"] = "kW, % et alerte en fin de recharge avec bouton pour libérer le câble"
        m["🔔 Notificación de carga activada"] = "🔔 Notification de recharge activée"
        m["🔕 Notificación de carga desactivada"] = "🔕 Notification de recharge désactivée"
        m["🛞 Aviso de presión baja en neumáticos"] = "🛞 Alerte de pression basse des pneus"
        m["Notificación al móvil si alguna rueda baja de la presión recomendada"] = "Notification sur le téléphone si un pneu passe sous la pression recommandée"
        m["🔔 Aviso de neumáticos activado"] = "🔔 Alerte pneus activée"
        m["🔕 Aviso de neumáticos desactivado"] = "🔕 Alerte pneus désactivée"
        m["🔓 Aviso de coche sin cerrar / abierto"] = "🔓 Alerte voiture non verrouillée / ouverte"
        m["Aparcado con puertas, ventanillas o maletero abiertos (+ botones de cierre). Con la app cerrada el coche se lee cada 15 min."] = "Garée avec portes, vitres ou coffre ouverts (+ boutons de verrouillage). App fermée, la voiture est lue toutes les 15 min."
        m["Avisar tras…"] = "Alerter après…"
        m["Al momento"] = "Immédiatement"
        m["⚡ Aviso de carga interrumpida"] = "⚡ Alerte de recharge interrompue"
        m["❄️ Aviso de clima olvidado y batería baja"] = "❄️ Alerte clim oubliée et batterie faible"
        m["Clima encendido >15 min sin cable (botón apagar) o batería <15 % aparcado"] = "Clim allumée >15 min sans câble (bouton d'arrêt) ou batterie <15 % en stationnement"
        m["🎯 Aviso de objetivo de carga"] = "🎯 Alerte d'objectif de recharge"
        m["Desactivada ›"] = "Désactivée ›"
        m["⏰ Rutina de salida (pre-climatizar)"] = "⏰ Routine de départ (préclimatisation)"
        m["Aviso 15 min antes con botones de clima y desempañado"] = "Rappel 15 min avant avec boutons clim et dégivrage"
        m["La contraseña no se guarda. El certificado, la sesión y el PIN se guardan cifrados con el Keystore del móvil."] = "Le mot de passe n'est pas enregistré. Le certificat, la session et le PIN sont chiffrés avec le Keystore du téléphone."
        m["No hay selector de archivos en este móvil"] = "Aucun sélecteur de fichiers sur ce téléphone"
        m["No se pudo leer el archivo"] = "Impossible de lire le fichier"
        m["✓ Certificado guardado"] = "✓ Certificat enregistré"
        m["Contraseña del certificado"] = "Mot de passe du certificat"
        m["Contraseña incorrecta"] = "Mot de passe incorrect"
        m["El certificado tiene contraseña"] = "Le certificat est protégé par mot de passe"
        m["Probar"] = "Essayer"
        m["Correo de Leapmotor"] = "E-mail Leapmotor"
        m["Contraseña"] = "Mot de passe"
        m["Entrar en Leapmotor"] = "Connexion à Leapmotor"
        m["Entrar"] = "Se connecter"
        m["Escribe correo y contraseña"] = "Saisissez l'e-mail et le mot de passe"
        m["Entrando…"] = "Connexion…"
        m["La cuenta no tiene coches"] = "Le compte n'a aucune voiture"
        m["PIN del coche (app Leapmotor)"] = "PIN de la voiture (app Leapmotor)"
        m["PIN de las órdenes remotas"] = "PIN des commandes à distance"
        m["El mismo PIN que pide la app oficial de Leapmotor para abrir, cerrar o poner el clima. Se guarda cifrado en este móvil y solo se usa tras confirmar con tu huella o el código del móvil."] = "Le même PIN que celui demandé par l'app officielle Leapmotor pour déverrouiller, verrouiller ou lancer la clim. Il est enregistré chiffré sur ce téléphone et n'est utilisé qu'après confirmation par votre empreinte ou le code du téléphone."
        m["El PIN son de 4 a 12 cifras"] = "Le PIN comporte de 4 à 12 chiffres"
        m["✓ PIN guardado"] = "✓ PIN enregistré"
        m["Del. izq"] = "Av. g."
        m["Del. der"] = "Av. d."
        m["Tras. izq"] = "Arr. g."
        m["Tras. der"] = "Arr. d."
        m["🔒 Cerrar coche"] = "🔒 Verrouiller la voiture"
        m["🔓 Abrir coche"] = "🔓 Déverrouiller la voiture"
        m["🧳 Abrir maletero"] = "🧳 Ouvrir le coffre"
        m["⚙️ Botones de control remoto"] = "⚙️ Boutons de commande à distance"
        m["Activa o desactiva los botones que quieras ver (se aplica a esta pantalla y al Widget). Útil para ocultar «Abrir maletero» si aparcas pegado a una pared."] = "Activez ou désactivez les boutons à afficher (s'applique à cet écran et au widget). Pratique pour masquer « Ouvrir le coffre » si vous vous garez contre un mur."
        m["Visible"] = "Visible"
        m["Oculto"] = "Masqué"
        m["Guardar cambios"] = "Enregistrer les modifications"
        m["🚗 Modelo Leapmotor y Ficha Técnica"] = "🚗 Modèle Leapmotor et fiche technique"
        m["Solo para los cálculos y avisos de esta app. El límite de carga del coche se cambia en el coche o en la app de Leapmotor."] = "Uniquement pour les calculs et alertes de cette app. La limite de recharge de la voiture se règle dans la voiture ou dans l'app Leapmotor."
        m["📸 Hacer una foto"] = "📸 Prendre une photo"
        m["🖼️ Elegir de la galería"] = "🖼️ Choisir dans la galerie"
        m["🗑️ Quitar mi foto"] = "🗑️ Retirer ma photo"
        m["La foto de tu coche"] = "La photo de votre voiture"
        m["Mejor en horizontal y con el coche en el centro: se recorta en apaisado."] = "Idéalement à l'horizontale, voiture au centre : elle est recadrée en format paysage."
        m["No se pudo leer la foto"] = "Impossible de lire la photo"
        m["No hay ninguna app para eso en este móvil"] = "Aucune app pour cela sur ce téléphone"
        m["🅿️ Tiempo de parquímetro agotado"] = "🅿️ Temps de stationnement écoulé"
        m["Plaza guardada en Mi coche"] = "Place enregistrée dans Ma voiture"
        m["Confirma que eres tú"] = "Confirmez votre identité"
        m["Para usar el PIN del coche guardado en este móvil"] = "Pour utiliser le PIN de la voiture enregistré sur ce téléphone"
        m["Apunta al código QR que aparece en la pantalla de Qonecta Unit (coche)"] = "Visez le code QR affiché sur l'écran de Qonecta Unit (voiture)"
        m["Concede permiso de cámara para escanear el QR o introduce el PIN de 6 cifras."] = "Autorisez l'accès à la caméra pour scanner le QR ou saisissez le PIN à 6 chiffres."
        m["QR detectado pero no es de Qonecta Unit. Apunta al QR de la pantalla del coche."] = "QR détecté, mais il ne provient pas de Qonecta Unit. Visez le QR affiché sur l'écran de la voiture."
        m["Avisos de presión de neumáticos"] = "Alertes de pression des pneus"
        m["Avisa cuando alguna rueda baja de su presión recomendada en frío o el TPMS marca alerta"] = "Prévient quand un pneu passe sous sa pression recommandée à froid ou quand le TPMS signale une alerte"
        m["Del. izq."] = "Av. gauche"
        m["Del. der."] = "Av. droit"
        m["Tras. izq."] = "Arr. gauche"
        m["Tras. der."] = "Arr. droit"
        m["Revisa y ajusta en frío según la pegatina del pilar B."] = "Vérifiez et ajustez à froid selon l'étiquette du montant B."
        m["Exportar informe CSV"] = "Exporter le rapport CSV"
        m["Compartir resumen"] = "Partager le résumé"
        m["puertas sin bloquear"] = "portes non verrouillées"
        m["ventanillas bajadas"] = "vitres baissées"
        m["alguna puerta abierta"] = "une porte ouverte"
        m["maletero abierto"] = "coffre ouvert"
        m["🔒 Cerrar"] = "🔒 Verrouiller"
        m["🪟 Subir ventanillas"] = "🪟 Fermer les vitres"
        m["El climatizador está consumiendo batería desenchufado con menos del 25 %. Apágalo para conservar autonomía."] = "La climatisation vide la batterie, voiture débranchée, sous 25 %. Coupez-la pour préserver l'autonomie."
        m["El climatizador lleva encendido más de 15 minutos con el coche aparcado y desenchufado."] = "La climatisation est allumée depuis plus de 15 minutes, voiture garée et débranchée."
        m["Avisos de puertas/ventanillas abiertas, carga interrumpida, clima olvidado y batería baja"] = "Alertes portes/vitres ouvertes, recharge interrompue, clim oubliée et batterie faible"
        m["Añadir widget a la pantalla de inicio"] = "Ajouter le widget à l'écran d'accueil"
        m["Mantén pulsado un hueco libre de tu pantalla de inicio → Widgets → busca «Qonecta Companion» y arrástralo (4×3 incluye los botones de control del coche, y puedes redimensionarlo a 4×2 o 2×2)."] = "Appuyez longuement sur un espace libre de l'écran d'accueil → Widgets → cherchez « Qonecta Companion » et faites-le glisser (le 4×3 inclut les boutons de commande de la voiture, et vous pouvez le redimensionner en 4×2 ou 2×2)."
        m["Sin vincular"] = "Non appairé"
        m["Conectando…"] = "Connexion…"
        m["Emparejando…"] = "Appairage…"
        m["Buscando coche…"] = "Recherche de la voiture…"
        m["En espera"] = "En veille"
        m["VINCULAR"] = "APPAIRER"
        m["CONECTAR"] = "CONNECTER"
        m["PAUSAR"] = "PAUSE"
        m["Toca para vincular"] = "Appuyez pour appairer"
        m["Conectado"] = "Connecté"
        m["Esperando al C10…"] = "En attente du C10…"
        m["Toca para conectar"] = "Appuyez pour connecter"
        m["⚡ CC"] = "⚡ CC"
        m["⚡ CA"] = "⚡ CA"
        m["✅ Carga completa · 🔌 Cable"] = "✅ Recharge terminée · 🔌 Câble"
        m["🔌 Enchufado · en espera"] = "🔌 Branchée · en attente"
        m[" · 🔥 Acond."] = " · 🔥 Précond."
        m[" · ❄️ Fría"] = " · ❄️ Froide"
        m["Sesión Leapmotor caducada"] = "Session Leapmotor expirée"
        m["Activa cuenta y PIN"] = "Activez compte et PIN"
        m["Portón"] = "Coffre"
        m["Frío"] = "Froid"
        m["Calor"] = "Chaud"
        m["Ubicar"] = "Localiser"
        m["Voz"] = "Voix"
        m["Conexión con el coche pausada"] = "Connexion à la voiture en pause"
        m["Buscando tu C10…"] = "Recherche de votre C10…"
        m["Actualizando estado del coche…"] = "Actualisation de l'état de la voiture…"
        m["✓ Estado actualizado"] = "✓ État actualisé"
        m["No se pudo actualizar"] = "Actualisation impossible"
        m["Acción oculta en Ajustes de control remoto"] = "Action masquée dans les réglages de commande à distance"
        m["Tu sesión de Leapmotor ha caducado. Abre «Mi coche» para volver a iniciar sesión."] = "Votre session Leapmotor a expiré. Ouvrez « Ma voiture » pour vous reconnecter."
        m["Abrir Mi coche"] = "Ouvrir Ma voiture"
        m["Activar control remoto"] = "Activer la commande à distance"
        m["Para usar los botones del widget (cerrar, abrir, maletero, clima, localizar y voz), configura tu cuenta Leapmotor y guarda tu PIN en la pestaña «Coche»."] = "Pour utiliser les boutons du widget (verrouiller, déverrouiller, coffre, clim, localiser et voix), configurez votre compte Leapmotor et enregistrez votre PIN dans l'onglet « Voiture »."
        m["Configurar ahora"] = "Configurer maintenant"
        m["Último estado conocido: abierto."] = "Dernier état connu : ouvert."
        m["Último estado conocido: cerrado."] = "Dernier état connu : fermé."
        m["🧳 Maletero"] = "🧳 Coffre"
        m["❄️ Clima del coche"] = "❄️ Clim de la voiture"
        m["Encender clima"] = "Allumer la clim"
        m["Buscando la posición del coche…"] = "Recherche de la position de la voiture…"
        m["No se pudo localizar: "] = "Localisation impossible : "
        m["📍 Localizar el coche"] = "📍 Localiser la voiture"
        m["El coche no ha enviado coordenadas GPS ahora mismo. Puedes hacer sonar el claxon y parpadear las luces."] = "La voiture n'a pas envoyé de coordonnées GPS pour le moment. Vous pouvez faire klaxonner et clignoter les feux."
        m["Pitar y luces"] = "Klaxon et feux"
        m["📍 Posición del coche"] = "📍 Position de la voiture"
        m["🗺️ Ver en el mapa"] = "🗺️ Voir sur la carte"
        m["📣 Pitar y luces"] = "📣 Klaxon et feux"
        m["Di: «cierra el coche», «abre el maletero», «clima a 21» o «localiza el coche»"] = "Dites : « verrouille la voiture », « ouvre le coffre », « clim à 21 » ou « localise la voiture »"
        m["No hay reconocimiento de voz disponible en este móvil."] = "Aucune reconnaissance vocale disponible sur ce téléphone."
        m["No entendí la orden. Prueba con «cierra el coche», «abre el maletero», «clima a 21», «desempaña» o «localiza el coche»."] = "Commande non comprise. Essayez « verrouille la voiture », « ouvre le coffre », « clim à 21 », « dégivre » ou « localise la voiture »."
        m["🎙️ Reintentar"] = "🎙️ Réessayer"
        m["La orden se enviará al coche a través de la nube de Leapmotor."] = "La commande sera envoyée à la voiture via le cloud Leapmotor."
        m["hace un momento"] = "à l'instant"
        m["ahora mismo"] = "maintenant"
        m["Aceptar"] = "OK"
        m["Qonecta Companion"] = "Qonecta Companion"
        m["1️⃣ Enchufa un Pendrive USB-C (o adaptador USB) en el puerto de carga de tu móvil.\n2️⃣ Pulsa el botón de abajo y elige tu Pendrive USB a la izquierda para guardar el archivo.\n3️⃣ Cuando termine, sácalo del móvil y enchúfalo en el **puerto USB de datos bajo el reposabrazos** de tu Leapmotor C10."] = "1️⃣ Branchez une clé USB-C (ou un adaptateur USB) sur le port de charge de votre téléphone.\n2️⃣ Appuyez sur le bouton ci-dessous et choisissez votre clé USB à gauche pour enregistrer le fichier.\n3️⃣ Une fois terminé, retirez-la du téléphone et branchez-la sur le **port USB de données sous l'accoudoir** de votre Leapmotor C10."
        m["1️⃣ Pulsa abajo «📶 Abrir Punto de Acceso (Hotspot)» y enciende «Compartir conexión / Punto de acceso Wi-Fi» en tu móvil.\n\n2️⃣ En la pantalla del Leapmotor C10, abre el **Wi-Fi del coche** y conéctalo al Hotspot de tu móvil normalmente.\n\n✨ **Limpio 100%**: NO hace falta tocar Proxy ni DNS en el coche."] = "1️⃣ Appuyez ci-dessous sur « 📶 Ouvrir le point d'accès (Hotspot) » et activez « Partage de connexion / Point d'accès Wi-Fi » sur votre téléphone.\n\n2️⃣ Sur l'écran du Leapmotor C10, ouvrez le **Wi-Fi de la voiture** et connectez-le normalement au point d'accès de votre téléphone.\n\n✨ **100 % propre** : inutile de toucher au proxy ou au DNS dans la voiture."
        m["1️⃣ En la página que carga Vivaldi, toca el **Botón Amarillo «📁 ABRIR ARCHIVOS DEL COCHE»**.\n2️⃣ En «Archivos», toca tu **Unidad USB** en la columna izquierda.\n3️⃣ Verás el icono de `QonectaUnit_...apk`. **NO toques el centro del icono**; toca las **2 flechas pequeñas `⤢` de la esquina** como en este dibujo:"] = "1️⃣ Sur la page chargée dans Vivaldi, touchez le **bouton jaune « 📁 OUVRIR LES FICHIERS DE LA VOITURE »**.\n2️⃣ Dans « Fichiers », touchez votre **clé USB** dans la colonne de gauche.\n3️⃣ Vous verrez l'icône de `QonectaUnit_...apk`. **NE touchez PAS le centre de l'icône** ; touchez les **2 petites flèches `⤢` dans le coin**, comme sur ce dessin :"
        m["1️⃣ Abre **Qonecta Unit** en tu Leapmotor C10.\n2️⃣ Marca las opciones que quieras usar (por ejemplo **☑ Bluetooth** solo, sin Wi-Fi 5 GHz, para que nunca toque tu radio ni tu Wi-Fi).\n3️⃣ En la pantalla del coche pulsa **«🔑 Vincular Companion»** arriba y escribe aquí el código de 6 cifras:"] = "1️⃣ Ouvrez **Qonecta Unit** sur votre Leapmotor C10.\n2️⃣ Cochez les options que vous voulez utiliser (par exemple **☑ Bluetooth** seul, sans Wi-Fi 5 GHz, pour ne jamais toucher à votre radio ni à votre Wi-Fi).\n3️⃣ Sur l'écran de la voiture, appuyez sur **« 🔑 Associer le Companion »** en haut et saisissez ici le code à 6 chiffres :"
        m["Cerrar el coche"] = "Verrouiller la voiture"
        m["Abrir el coche"] = "Déverrouiller la voiture"
        m["Abrir el maletero"] = "Ouvrir le coffre"
        m["Cerrar el maletero"] = "Fermer le coffre"
        m["Apagar el clima"] = "Couper la climatisation"
        m["Localizar el coche"] = "Localiser la voiture"
        m["Soltar el cable de carga"] = "Déverrouiller le câble de recharge"
        m["Abrir ventanillas del todo"] = "Ouvrir les vitres en grand"
        m["Abrir ventanillas a la mitad"] = "Ouvrir les vitres à moitié"
        m["Ventilar ventanillas"] = "Entrouvrir les vitres"
        m["Cerrar ventanillas"] = "Fermer les vitres"
        m["Frío a "] = "Refroidir à "
        m["Calefacción a "] = "Chauffer à "
        m["Clima a "] = "Climatisation à "
    }
}

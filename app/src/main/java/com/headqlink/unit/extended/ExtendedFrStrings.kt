package com.headqlink.unit.extended

/**
 * French catalog of the Qonecta Unit+ Extended panels, keyed by the Spanish text each tr(...) call receives, so the existing calls stay
 * unchanged (same approach as CompanionZhStrings). A text that carries runtime values is a template: {0}, {1}…
 * stand for those values in the order they appear in the Spanish text, and {{ }} are literal braces.
 * Add a new text by hand in the same form; a text with no entry falls back to English.
 */
internal object ExtendedFrStrings {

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
            Template("⚠️ Sin cargar no llegas a «{0}». Carga antes o planifica ese tramo con «Buscar destino» para ver cargadores.", "⚠️ Sans recharger, vous n'atteindrez pas « {0} ». Rechargez avant, ou planifiez ce tronçon avec « Rechercher une destination » pour voir les bornes."),
            Template("No encontramos «{0}». Prueba con ciudad + calle o comparte la ubicación desde Google Maps.", "« {0} » introuvable. Essayez ville + rue ou partagez la position depuis Google Maps."),
            Template("● Companion conectado ({0}) · Elige Maps/Waze arriba y busca o comparte destino hacia {1}.", "● Companion connecté ({0}) · Choisissez Maps/Waze ci-dessus, puis cherchez ou partagez une destination vers {1}."),
            Template("Te avisaré en Android Auto con los cargadores más cercanos si bajas del {0} %", "Je vous indiquerai les bornes les plus proches dans Android Auto si vous passez sous {0} %"),
            Template("No hay cargadores ≥{0} kW en este corredor. Toca «Todos» para ver los demás.", "Aucune borne ≥{0} kW sur ce corridor. Appuyez sur « Tous » pour voir les autres."),
            Template("⚠️ Conecta Qonecta Companion en Ajustes › Conexión para enviar rutas a {0}", "⚠️ Connectez Qonecta Companion dans Réglages › Connexion pour envoyer des itinéraires à {0}"),
            Template("🚫 {0} cargadores ocultados por tus filtros (toca «⚙ Redes» para editar)", "🚫 {0} bornes masquées par vos filtres (appuyez sur « ⚙ Réseaux » pour modifier)"),
            Template("✓ Llegas sin parar con {0}% (toca «+ Parada» para añadir cargador)", "✓ Arrivée sans arrêt avec {0} % (appuyez sur « + Étape » pour ajouter une borne)"),
            Template("Sin paradas · llegas con {0} % · toca «+ Parada» para añadir una", "Aucune étape · arrivée avec {0} % · appuyez sur « + Étape » pour en ajouter une"),
            Template("Sin resultados para «{0}». Prueba con ciudad + calle.", "Aucun résultat pour « {0} ». Essayez ville + rue."),
            Template("📲 Toca la notificación en el móvil para abrir {0}", "📲 Appuyez sur la notification du téléphone pour ouvrir {0}"),
            Template("⭐ «{0}» guardada en rutas favoritas", "⭐ « {0} » enregistré dans les itinéraires favoris"),
            Template("✓ 1.ª parada («{0}») enviada a Waze", "✓ 1re étape (« {0} ») envoyée à Waze"),
            Template("✓ Ruta + {0} parada(s) enviada a {1}", "✓ Itinéraire + {0} étape(s) envoyé à {1}"),
            Template("⚠️ Llegas justo ({0}%) · ~{1}m → {2}%", "⚠️ Arrivée juste ({0} %) · ~{1} min → {2} %"),
            Template("ELIGE CARGADORES EN RUTA ({0})", "CHOISIR LES BORNES SUR L'ITINÉRAIRE ({0})"),
            Template("✓ «{0}» enviado a {1} en tu móvil", "✓ « {0} » envoyé à {1} sur votre téléphone"),
            Template("⭐ {0} guardada como favorita", "⭐ {0} enregistrée comme favorite"),
            Template("⚠️ Error al enviar ruta: {0}", "⚠️ Erreur d'envoi de l'itinéraire : {0}"),
            Template("● Companion conectado ({0})", "● Companion connecté ({0})"),
            Template("{0} PARADAS EN RUTA · ~{1} MIN{2}", "{0} ÉTAPES SUR L'ITINÉRAIRE · ~{1} MIN{2}"),
            Template("{0} resultados encontrados", "{0} résultats trouvés"),
            Template("🗺️ Guiar en {0} con todas", "🗺️ Guider dans {0} (toutes les étapes)"),
            Template("Llegas sin parar con {0}%", "Arrivée sans arrêt avec {0} %"),
            Template("PARADA EN RUTA · ~{0} MIN{1}", "ÉTAPE SUR L'ITINÉRAIRE · ~{0} MIN{1}"),
            Template("⚡ {0} parada(s) · ~{1}m → {2}%", "⚡ {0} étape(s) · ~{1} min → {2} %"),
            Template("🏢 Trabajo guardado: {0}", "🏢 Travail enregistré : {0}"),
            Template("Calculando ruta a «{0}»…", "Calcul de l'itinéraire vers « {0} »…"),
            Template("⭐ RUTAS FAVORITAS ({0})", "⭐ ITINÉRAIRES FAVORIS ({0})"),
            Template("✓ {0} añadida a la ruta", "✓ {0} ajoutée à l'itinéraire"),
            Template("Planificar {0} paradas", "Planifier {0} étapes"),
            Template("Calculando ruta a {0}…", "Calcul de l'itinéraire vers {0}…"),
            Template("Estimado offline · {0}", "Estimation hors ligne · {0}"),
            Template("🏠 Casa guardada: {0}", "🏠 Domicile enregistré : {0}"),
            Template("🔔 Avisar bajo {0} %", "🔔 Alerter sous {0} %"),
            Template("~%.0f km · {0} listo", "~%.0f km · {0} prêt"),
            Template("Ruta con {0} paradas", "Itinéraire avec {0} étapes"),
            Template("🚦 Tráfico DGT · {0}", "🚦 Trafic DGT · {0}"),
            Template("Llegas justo ({0}%)", "Arrivée juste ({0} %)"),
            Template("🔋 llegas con {0} %", "🔋 arrivée avec {0} %"),
            Template(" · llegas con {0} %", " · arrivée avec {0} %"),
            Template("+{0} desde el min {1}", "+{0} dès la minute {1}"),
            Template("Máximo {0} paradas", "{0} étapes maximum"),
            Template("⭐ «{0}» guardada", "⭐ « {0} » enregistré"),
            Template("Buscando «{0}»…", "Recherche de « {0} »…"),
            Template("+{0} por carga", "+{0} par recharge"),
            Template("🚫 {0} vetada", "🚫 {0} évitée"),
        )
    }

    private val exact: Map<String, String> by lazy {
        HashMap<String, String>(316).apply {
            part1(this)
        }
    }

    private fun part1(m: HashMap<String, String>) {
        m["Parada"] = "Étape"
        m["Carga"] = "Recharge"
        m["en parada"] = "à l'étape"
        m["al llegar"] = "à l'arrivée"
        m["Temp. batería"] = "Temp. batterie"
        m["Altitud"] = "Altitude"
        m["ÚLTIMO"] = "DERNIER"
        m["CO₂ EVITADO · ÚLTIMO"] = "CO₂ ÉVITÉ · DERNIER"
        m["Último viaje: %.1f km a %.1f kWh/100 km. Ahorraste %.2f € y evitaste %.1f kg de CO₂."] = "Dernier trajet : %.1f km à %.1f kWh/100 km. Vous avez économisé %.2f € et évité %.1f kg de CO₂."
        m["🔕 Aviso batería baja: no"] = "🔕 Alerte batterie faible : non"
        m["NAVEGADOR"] = "NAVIGATION"
        m["Aviso de batería baja desactivado"] = "Alerte batterie faible désactivée"
        m["🏠 Casa"] = "🏠 Domicile"
        m["🏢 Trabajo"] = "🏢 Travail"
        m["⭐ Rutas"] = "⭐ Itinéraires"
        m["🗺️ Mapa"] = "🗺️ Carte"
        m["Buscar destino"] = "Rechercher une destination"
        m["📍 DESTINO"] = "📍 DESTINATION"
        m["Buscar"] = "Rechercher"
        m["Guiar"] = "Guider"
        m["Terminar"] = "Terminer"
        m["FALTA"] = "RESTE"
        m["LLEGADA"] = "ARRIVÉE"
        m["ENERGÍA"] = "ÉNERGIE"
        m["CONSUMO"] = "CONSO"
        m["¿A dónde vas?"] = "Où allez-vous ?"
        m["Busca un destino aquí o compártelo desde Google Maps en tu móvil: verás el % de llegada y paradas de carga."] = "Cherchez une destination ici ou partagez-la depuis Google Maps sur votre téléphone : vous verrez le % de batterie à l'arrivée et les étapes de recharge."
        m["BATERÍA AL LLEGAR"] = "BATTERIE À L'ARRIVÉE"
        m["AHORA"] = "MAINTENANT"
        m["Listo para calcular"] = "Prêt pour le calcul"
        m["TIEMPO EN DESTINO"] = "MÉTÉO À DESTINATION"
        m["Elige un destino para ver la previsión"] = "Choisissez une destination pour voir les prévisions"
        m["CARGADORES EN RUTA"] = "BORNES SUR L'ITINÉRAIRE"
        m["⭐ Mis redes"] = "⭐ Mes réseaux"
        m["Todos"] = "Tous"
        m["⚙ Redes"] = "⚙ Réseaux"
        m["⤢ Ampliar"] = "⤢ Agrandir"
        m["🔄 Recalculando ruta…"] = "🔄 Recalcul de l'itinéraire…"
        m["🔄 Ruta recalculada desde tu posición actual"] = "🔄 Itinéraire recalculé depuis votre position actuelle"
        m["🛣️ Inicio"] = "🛣️ Accueil"
        m["📈 Perfil"] = "📈 Profil"
        m["👻 Guía en Waze · elige paradas"] = "👻 Guidage Waze · choisir les étapes"
        m["🗺️ Guía en Maps · elige paradas"] = "🗺️ Guidage Maps · choisir les étapes"
        m["Elige navegador y paradas"] = "Choisir la navigation et les étapes"
        m["Busca un destino para planificar tu ruta EV, paradas de carga y previsión de batería."] = "Cherchez une destination pour planifier votre itinéraire VE, vos étapes de recharge et la batterie prévue."
        m["Elige Maps o Waze arriba, busca un destino o conecta Qonecta Companion en Ajustes › Conexión."] = "Choisissez Maps ou Waze ci-dessus, cherchez une destination ou connectez Qonecta Companion dans Réglages › Connexion."
        m["Real · AutoSDK"] = "Réel · AutoSDK"
        m["Estimado (±5)"] = "Estimé (±5)"
        m["~%.0f km autonomía"] = "~%.0f km d'autonomie"
        m["Batería %.1f de %.1f kWh"] = "Batterie %.1f sur %.1f kWh"
        m["Ajusta tu % actual con −5 / +5"] = "Ajustez votre % actuel avec −5 / +5"
        m["%.1f kWh al llegar"] = "%.1f kWh à l'arrivée"
        m["⚠️ Sin paradas no llegas — elige cargador"] = "⚠️ Impossible d'arriver sans étape — choisissez une borne"
        m["Exterior actual"] = "Extérieur actuel"
        m["Elige un destino para ver el tiempo al llegar"] = "Choisissez une destination pour voir la météo à l'arrivée"
        m["Sin previsión remota en destino"] = "Pas de prévisions à distance pour la destination"
        m["Sin datos"] = "Pas de données"
        m["○ Companion sin conectar"] = "○ Companion non connecté"
        m["vía"] = "via"
        m["Ir ›"] = "Y aller ›"
        m["Pulsa «⭐ Rutas» o «Buscar destino» para guardar tus rutas habituales y ver cargadores rápidos."] = "Appuyez sur « ⭐ Itinéraires » ou « Rechercher une destination » pour enregistrer vos itinéraires habituels et voir les bornes rapides."
        m["DESTINOS RECIENTES"] = "DESTINATIONS RÉCENTES"
        m["⇄ Cambiar"] = "⇄ Changer"
        m["ℹ️ Alternativa rápida (sin tus redes ⭐ en este tramo)"] = "ℹ️ Alternative rapide (aucun de vos réseaux ⭐ sur ce tronçon)"
        m["Sin cargadores de tus redes ⭐ en este corredor. Desactiva «⭐ Mis redes» para ver alternativas."] = "Aucune borne de vos réseaux ⭐ sur ce corridor. Désactivez « ⭐ Mes réseaux » pour voir des alternatives."
        m["Sin cargadores DC catalogados en OSM en este tramo."] = "Aucune borne DC répertoriée dans OSM sur ce tronçon."
        m["💶 Precios ad hoc (pagar en el cargador, sin contrato), solo en Alemania: datos AFIR de los operadores (Mobilithek, CC0 / CC BY 4.0), reunidos por Ladekrone y puestos al día una vez al día."] = "💶 Prix ad hoc (paiement à la borne, sans contrat), Allemagne uniquement : données AFIR des opérateurs (Mobilithek, CC0 / CC BY 4.0), rassemblées par Ladekrone et mises à jour une fois par jour."
        m["Cargador DC"] = "Borne DC"
        m["🔋 no llegas"] = "🔋 hors de portée"
        m["✓ En ruta"] = "✓ Sur l'itinéraire"
        m["+ Parada"] = "+ Étape"
        m["Elige antes un destino"] = "Choisissez d'abord une destination"
        m["⚡ Cargadores en ruta"] = "⚡ Bornes sur l'itinéraire"
        m["Listo"] = "Terminé"
        m["Paradas: "] = "Étapes : "
        m["No hay cargadores con este filtro en la ruta."] = "Aucune borne avec ce filtre sur l'itinéraire."
        m["Parada quitada de la ruta"] = "Étape retirée de l'itinéraire"
        m["Máximo 5 paradas en ruta"] = "5 étapes maximum par itinéraire"
        m["Red"] = "Réseau"
        m["☆ Quitar de favoritos"] = "☆ Retirer des favoris"
        m["⭐ Marcar esta estación como favorita"] = "⭐ Marquer cette station comme favorite"
        m["Marca eliminada"] = "Repère supprimé"
        m["↩ Dejar de evitar esta estación"] = "↩ Ne plus éviter cette station"
        m["🚫 Evitar siempre esta estación"] = "🚫 Toujours éviter cette station"
        m["Estación restaurada"] = "Station rétablie"
        m["✕ Quitar parada de esta ruta"] = "✕ Retirer l'étape de cet itinéraire"
        m["⚡ Añadir parada a esta ruta"] = "⚡ Ajouter une étape à cet itinéraire"
        m["👻 Ir directo con Waze"] = "👻 Y aller directement avec Waze"
        m["🗺️ Ir directo con Google Maps"] = "🗺️ Y aller directement avec Google Maps"
        m["Cargador"] = "Borne"
        m["Cerrar"] = "Fermer"
        m["⇄ Elegir parada alternativa"] = "⇄ Choisir une autre étape"
        m["Automático (según ⭐ redes)"] = "Automatique (selon les réseaux ⭐)"
        m["⚡ Redes de carga y preferencia"] = "⚡ Réseaux de recharge et préférence"
        m["⭐ Preferida (primero en ruta) · Normal · 🚫 Evitar. Si en un tramo falta tu red ⭐, el plan usa una Normal automáticamente."] = "⭐ Préféré (en priorité sur l'itinéraire) · Normal · 🚫 Éviter. Si votre réseau ⭐ manque sur un tronçon, le plan utilise automatiquement un réseau Normal."
        m["✓ Guardar y aplicar"] = "✓ Enregistrer et appliquer"
        m["Cancelar"] = "Annuler"
        m["Ruta quitada de favoritas"] = "Itinéraire retiré des favoris"
        m["⭐ Rutas favoritas"] = "⭐ Itinéraires favoris"
        m["Configúralas aquí o en Companion (se sincronizan entre móvil y coche)."] = "Configurez-les ici ou dans Companion (synchronisés entre téléphone et voiture)."
        m["Todavía no hay rutas favoritas guardadas."] = "Aucun itinéraire favori enregistré pour l'instant."
        m["Ir"] = "Y aller"
        m["➕ Añadir ruta"] = "➕ Ajouter un itinéraire"
        m["➕ Nueva ruta favorita"] = "➕ Nouvel itinéraire favori"
        m["Nombre corto (ej. Pueblo, Trabajo…)"] = "Nom court (ex. Village, Travail…)"
        m["Ciudad, dirección o enlace Maps"] = "Ville, adresse ou lien Maps"
        m["Parada de carga opcional"] = "Étape de recharge facultative"
        m["✓ Guardar"] = "✓ Enregistrer"
        m["Escribe un destino"] = "Saisissez une destination"
        m["Dirección de Casa (o fíjala con GPS abajo)…"] = "Adresse du domicile (ou fixez-la par GPS ci-dessous)…"
        m["Dirección del Trabajo (o fíjala con GPS abajo)…"] = "Adresse du travail (ou fixez-la par GPS ci-dessous)…"
        m["Buscar ciudad, dirección o enlace de Google Maps…"] = "Rechercher une ville, une adresse ou un lien Google Maps…"
        m["Configurar 🏠 Casa"] = "Définir 🏠 Domicile"
        m["Configurar 🏢 Trabajo"] = "Définir 🏢 Travail"
        m["Esperando señal GPS del coche…"] = "En attente du signal GPS de la voiture…"
        m["Casa (GPS)"] = "Domicile (GPS)"
        m["Trabajo (GPS)"] = "Travail (GPS)"
        m["📍 Fijar donde está el coche ahora (GPS)"] = "📍 Utiliser la position actuelle de la voiture (GPS)"
        m["Guardados y recientes"] = "Enregistrés et récents"
        m["Calcular ›"] = "Calculer ›"
        m["➕ Parada"] = "➕ Étape"
        m["Planificar 1 parada"] = "Planifier 1 étape"
        m["Vaciar"] = "Vider"
        m["Calculando la ruta con tus paradas…"] = "Calcul de l'itinéraire avec vos étapes…"
        m["No he podido calcular la ruta. Inténtalo otra vez."] = "Impossible de calculer l'itinéraire. Réessayez."
        m["Ruta con 1 parada"] = "Itinéraire avec 1 étape"
        m["sales con"] = "départ avec"
        m[" (aprox.)"] = " (env.)"
        m["llegas a las"] = "arrivée à"
        m["No llegas"] = "Hors portée"
        m["Planificar hasta la 1ª"] = "Planifier jusqu'à la 1re"
        m["🏠 Fijar Casa"] = "🏠 Définir Domicile"
        m["🏢 Fijar Trabajo"] = "🏢 Définir Travail"
        m["Calculando perfil altimétrico y cargadores (puente Companion)…"] = "Calcul du profil altimétrique et des bornes (pont Companion)…"
        m["Buscando destino, relieve y cargadores rápidos…"] = "Recherche de la destination, du relief et des bornes rapides…"
        m["No se encontró el destino"] = "Destination introuvable"
        m["Calculando consumo EV, relieve, clima y cargadores rápidos…"] = "Calcul de la consommation VE, du relief, de la météo et des bornes rapides…"
        m["Subes %.0f m · bajas %.0f m"] = "Montée %.0f m · descente %.0f m"
        m["⚠️ Waze no está instalado en el móvil"] = "⚠️ Waze n'est pas installé sur le téléphone"
        m["⚠️ Google Maps no está instalado en el móvil"] = "⚠️ Google Maps n'est pas installé sur le téléphone"
        m["⚠️ Companion desconectado"] = "⚠️ Companion déconnecté"
        m["Casa"] = "Domicile"
        m["Trabajo"] = "Travail"
        m["Despejado"] = "Dégagé"
        m["Poco nuboso"] = "Peu nuageux"
        m["Nublado"] = "Nuageux"
        m["Niebla"] = "Brouillard"
        m["Llovizna"] = "Bruine"
        m["Lluvia"] = "Pluie"
        m["Nieve"] = "Neige"
        m["Tormenta"] = "Orage"
        m["Variable"] = "Variable"
        m["batería baja"] = "batterie faible"
        m["menos de"] = "sous"
        m["Sin posición GPS: no puedo buscar cargadores cercanos"] = "Pas de position GPS : impossible de chercher des bornes proches"
        m["El servidor de cargadores no responde; reintento cada minuto"] = "Le serveur des bornes ne répond pas ; nouvel essai chaque minute"
        m["Buscando cargadores rápidos cerca…"] = "Recherche de bornes rapides à proximité…"
        m["No encuentro cargadores rápidos a menos de 30 km"] = "Aucune borne rapide à moins de 30 km"
    }
}

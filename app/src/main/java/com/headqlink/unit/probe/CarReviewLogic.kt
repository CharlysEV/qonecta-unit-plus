package com.headqlink.unit.probe

import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/**
 * La parte pura de la «Revisión del coche»: sin Android, para poder probarla en el PC.
 *
 * - Qué fichero de `/…/etc` parece una lista blanca ([isWhitelistCandidate]).
 * - Qué paquetes menciona un XML o una lista de texto ([extractPackages]).
 * - La huella de una revisión, guardarla y leerla ([Fingerprint], [serialize], [parse]).
 * - Qué ha cambiado entre dos huellas ([diff], [describeDiff]).
 */
object CarReviewLogic {

    /** El id con el que Unit+ entra en la lista blanca del coche. */
    const val OUR_ID = "com.tencent.qqmusiccar"

    /** Palabras que delatan una lista blanca o de permisos, en el nombre o en el contenido. */
    val KEYWORDS = listOf("white", "whitelist", "allow", "trust", "privapp", "sysconfig", "leap")

    /**
     * En el contenido no basta con la palabra suelta («allowed» en un comentario, «trusted_time»,
     * «HandleAppName» contiene «leap»…): se buscan estas marcas, que salen de las mismas palabras.
     */
    val CONTENT_MARKERS = listOf(
        "whitelist", "white_list", "white-list", "allowlist", "allow_list", "allow-list", "<allow-",
        "allowed-app", "allowed_app", "privapp", "sysconfig", "trustlist", "trust-list", "trusted-app",
        "trusted_app", "<trust", "leapmotor",
    )

    /** Ficheros de texto que se leen si su nombre ya los delata (para sacar paquetes y SHA-256). */
    val TEXT_EXTENSIONS = setOf("xml", "json", "txt", "conf", "cfg", "prop", "list", "ini", "csv", "rc", "")

    /** Ficheros cuyo contenido se mira aunque el nombre no diga nada (no los scripts .rc ni los sin extensión). */
    val SNIFF_EXTENSIONS = setOf("xml", "json", "txt", "list", "csv", "conf", "cfg", "ini")

    /** Terminaciones que parecen paquete y no lo son (nombres de fichero). */
    private val FILE_SUFFIXES = setOf(
        "xml", "so", "jar", "apk", "txt", "prop", "json", "conf", "cfg", "bin", "rc", "ini", "csv", "png", "jpg",
        "dex", "odex", "vdex", "oat", "art", "db", "list", "html", "htm", "pem", "crt", "zip", "ko", "img", "dat",
        "arsc", "te", "sh", "py", "kt", "java", "c", "h", "cpp",
    )

    /** Prefijos de nombres que no son paquetes: permisos, «features», ajustes del sistema. */
    private val NOT_PACKAGE_PREFIXES = listOf(
        "android.permission.", "android.hardware.", "android.software.", "android.intent.",
        "android.app.", "android.provider.", "android.settings.", "android.net.", "android.os.",
        "android.media.", "android.bluetooth.", "android.content.", "android.car.permission.",
        "http.", "https.", "www.",
    )

    private val PACKAGE_TOKEN = Regex("""(?<![\w.$/-])[a-zA-Z][a-zA-Z0-9_]*(?:\.[a-zA-Z][a-zA-Z0-9_]*)+(?!\.?[\w$-])""")
    private val PACKAGE_ATTR = Regex("""\bpackage\s*=\s*["']([^"']+)["']""")
    private val XML_COMMENT = Regex("""<!--.*?-->""", RegexOption.DOT_MATCHES_ALL)

    fun extensionOf(name: String): String =
        name.substringAfterLast('/').let { n -> if ('.' in n) n.substringAfterLast('.').lowercase(Locale.ROOT) else "" }

    fun isTextFile(name: String): Boolean = extensionOf(name) in TEXT_EXTENSIONS

    /** ¿Merece la pena leer el contenido de este fichero para ver si es una lista? */
    fun isSniffable(name: String): Boolean = extensionOf(name) in SNIFF_EXTENSIONS

    /** Puro: ¿el nombre del fichero (o un trozo de su contenido) sugiere una lista blanca? */
    fun isWhitelistCandidate(name: String, content: String? = null): Boolean {
        val n = name.substringAfterLast('/').lowercase(Locale.ROOT)
        if (KEYWORDS.any { it in n }) return true
        val c = content?.lowercase(Locale.ROOT) ?: return false
        // Si nombra nuestro id, entra siempre: es justo lo que se quiere saber.
        return CONTENT_MARKERS.any { it in c } || mentionsId(content)
    }

    /**
     * Puro: los nombres de paquete que menciona un XML (o una lista de texto), ordenados y sin repetir.
     * Cuenta los `package="…"` siempre, y el resto de palabras con forma de paquete (`com.x.y`) salvo
     * permisos, «features», clases (`com.x.Clase`) y nombres de fichero. Los comentarios no cuentan.
     */
    fun extractPackages(text: String): List<String> {
        val clean = XML_COMMENT.replace(text, " ")
        val out = sortedSetOf<String>()
        PACKAGE_ATTR.findAll(clean).forEach { m ->
            val v = m.groupValues[1].trim()
            if (looksLikePackage(v, strict = false)) out += v
        }
        PACKAGE_TOKEN.findAll(clean).forEach { m ->
            val v = m.value
            if (looksLikePackage(v, strict = true)) out += v
        }
        return out.toList()
    }

    private fun looksLikePackage(v: String, strict: Boolean): Boolean {
        val parts = v.split('.')
        if (parts.size < 2 || parts.any { it.isEmpty() || !it[0].isLetter() }) return false
        // «e.g», «i.e»: abreviaturas, no paquetes.
        if (parts[0].length < 2) return false
        if (!parts.all { p -> p.all { it.isLetterOrDigit() || it == '_' } }) return false
        if (!strict) return true
        // Una clase o constante (com.x.MiClase, android.intent.action.MAIN) no es un paquete.
        if (parts.any { p -> p[0].isUpperCase() }) return false
        if (parts.last().lowercase(Locale.ROOT) in FILE_SUFFIXES) return false
        if (NOT_PACKAGE_PREFIXES.any { v.startsWith(it) }) return false
        if (".permission." in v || v.endsWith(".permission")) return false
        return true
    }

    /** Puro: qué ficheros mencionan un paquete (por defecto, el nuestro). */
    fun filesMentioning(files: Map<String, List<String>>, pkg: String = OUR_ID): List<String> =
        files.filter { (_, pkgs) -> pkg in pkgs }.keys.sorted()

    /**
     * Puro: ¿el texto nombra el paquete (por defecto, el nuestro), aunque sea como parte de un
     * componente (`com.tencent.qqmusiccar/.Main`)? No cuenta `com.tencent.qqmusiccarx` ni los comentarios.
     */
    fun mentionsId(text: String, pkg: String = OUR_ID): Boolean =
        Regex("""(?<![\w.])""" + Regex.escape(pkg) + """(?![\w])""").containsMatchIn(XML_COMMENT.replace(text, " "))

    /** Puro: ¿es un paquete de Leapmotor o de Neusoft (quien hace su sistema)? */
    fun isCarMakerPackage(pkg: String): Boolean {
        val p = pkg.lowercase(Locale.ROOT)
        return p.startsWith("com.leapmotor") || p.startsWith("com.neusoft") || ".leap" in p || "leapmotor" in p
    }

    /** Puro: ¿el nombre suena a tienda de apps? */
    fun isStorePackage(pkg: String): Boolean {
        return pkg.lowercase(Locale.ROOT).split('.', '_').any { s ->
            "appstore" in s || "appmarket" in s || s == "vending" || s.startsWith("store") || s.startsWith("market")
        }
    }

    // ------------------------------------------------------------------ huella

    /**
     * Lo que se guarda de cada revisión: versión del sistema, ficheros (ruta → SHA-256, o «ilegible»)
     * y paquetes (nombre → versión). [partial] dice si el recorrido se cortó por tiempo o por tope.
     */
    data class Fingerprint(
        val time: Long,
        val build: String,
        val files: Map<String, String>,
        val packages: Map<String, String>,
        val partial: Boolean = false,
    )

    data class Change(val name: String, val before: String, val after: String)

    data class Diff(
        val buildChange: Change?,
        val addedFiles: List<String>,
        val removedFiles: List<String>,
        val changedFiles: List<String>,
        val addedPackages: List<Pair<String, String>>,
        val removedPackages: List<Pair<String, String>>,
        val changedPackages: List<Change>,
    ) {
        val isEmpty: Boolean
            get() = buildChange == null && addedFiles.isEmpty() && removedFiles.isEmpty() && changedFiles.isEmpty() &&
                addedPackages.isEmpty() && removedPackages.isEmpty() && changedPackages.isEmpty()
    }

    /** Puro: compara la huella anterior con la nueva. */
    fun diff(old: Fingerprint, new: Fingerprint): Diff = Diff(
        buildChange = if (old.build != new.build) Change("sistema", old.build, new.build) else null,
        addedFiles = (new.files.keys - old.files.keys).sorted(),
        removedFiles = (old.files.keys - new.files.keys).sorted(),
        changedFiles = new.files.keys.intersect(old.files.keys).filter { old.files[it] != new.files[it] }.sorted(),
        addedPackages = (new.packages.keys - old.packages.keys).sorted().map { it to new.packages.getValue(it) },
        removedPackages = (old.packages.keys - new.packages.keys).sorted().map { it to old.packages.getValue(it) },
        changedPackages = new.packages.keys.intersect(old.packages.keys)
            .filter { old.packages[it] != new.packages[it] }
            .sorted()
            .map { Change(it, old.packages.getValue(it), new.packages.getValue(it)) },
    )

    fun formatTime(time: Long): String = SimpleDateFormat("yyyy-MM-dd HH:mm", Locale.US).format(Date(time))

    /** Puro: el bloque «Cambios desde la última revisión» del informe. */
    fun describeDiff(previous: Fingerprint?, current: Fingerprint): String {
        val sb = StringBuilder()
        if (previous == null) {
            sb.appendLine("== Cambios desde la última revisión")
            sb.appendLine("  Primera revisión en este coche: se guarda la huella para compararla la próxima vez.")
            return sb.toString()
        }
        val d = diff(previous, current)
        sb.appendLine("== Cambios desde la última revisión (${formatTime(previous.time)})")
        if (previous.partial || current.partial) {
            sb.appendLine("  Ojo: una de las dos revisiones se cortó (tiempo o tope de ficheros); los «quitados» pueden no serlo.")
        }
        if (d.isEmpty) {
            sb.appendLine("  SIN CAMBIOS: misma versión del sistema, mismos ficheros de listas blancas y mismos paquetes.")
            return sb.toString()
        }
        d.buildChange?.let { sb.appendLine("  ¡Versión del sistema distinta! ${it.before} → ${it.after}") }
        fun list(title: String, items: List<String>) {
            if (items.isEmpty()) return
            sb.appendLine("  $title (${items.size}):")
            items.forEach { sb.appendLine("    $it") }
        }
        list("Ficheros nuevos", d.addedFiles)
        list("Ficheros quitados", d.removedFiles)
        list("Ficheros cambiados", d.changedFiles)
        list("Paquetes nuevos", d.addedPackages.map { (p, v) -> "$p $v" })
        list("Paquetes quitados", d.removedPackages.map { (p, v) -> "$p $v" })
        list("Paquetes con otra versión", d.changedPackages.map { "${it.name}: ${it.before} → ${it.after}" })
        return sb.toString()
    }

    // ------------------------------------------------------------------ guardar y leer

    private fun clean(s: String) = s.replace('\t', ' ').replace('\n', ' ').replace('\r', ' ')

    /** Puro: la huella en texto (una línea por dato, separada por tabuladores). */
    fun serialize(fp: Fingerprint): String = buildString {
        appendLine("qonecta-car-review\t1")
        appendLine("time\t${fp.time}")
        appendLine("build\t${clean(fp.build)}")
        appendLine("partial\t${fp.partial}")
        fp.files.toSortedMap().forEach { (k, v) -> appendLine("F\t${clean(k)}\t${clean(v)}") }
        fp.packages.toSortedMap().forEach { (k, v) -> appendLine("P\t${clean(k)}\t${clean(v)}") }
    }

    /** Puro: lee una huella guardada; null si no es una huella válida. */
    fun parse(text: String): Fingerprint? {
        val lines = text.lineSequence().filter { it.isNotBlank() }.toList()
        if (lines.firstOrNull()?.startsWith("qonecta-car-review\t") != true) return null
        var time: Long? = null
        var build = ""
        var partial = false
        val files = LinkedHashMap<String, String>()
        val pkgs = LinkedHashMap<String, String>()
        for (line in lines.drop(1)) {
            val parts = line.split('\t')
            when (parts[0]) {
                "time" -> time = parts.getOrNull(1)?.toLongOrNull()
                "build" -> build = parts.getOrNull(1).orEmpty()
                "partial" -> partial = parts.getOrNull(1) == "true"
                "F" -> if (parts.size >= 3) files[parts[1]] = parts[2]
                "P" -> if (parts.size >= 3) pkgs[parts[1]] = parts[2]
            }
        }
        return Fingerprint(time ?: return null, build, files, pkgs, partial)
    }
}

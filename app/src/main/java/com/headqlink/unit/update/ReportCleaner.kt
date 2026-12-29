package com.headqlink.unit.update

/**
 * Last cleaning of a report before it leaves the car: positions, addresses, credentials and e-mails go away, whatever
 * part of the app wrote them. The hub repeats it (scrubLog in appReports.ts).
 */
internal object ReportCleaner {
    /** What the hub takes; the head (car and versions) and the end (the last minutes) are what matter. */
    const val MAX = 900_000
    private const val HEAD = 100_000
    /** No useful line is longer; an endless one would make the rules take forever. */
    private const val LINE = 4_000

    private val rules: List<Pair<Regex, String>> = listOf(
        Regex("(?i)\\b(lat|latitude|lon|lng|long|longitude)\\b([\"']?\\s*[=:]\\s*[\"']?)-?\\d{1,3}[.,]\\d+") to "$1$2[gps]",
        Regex("(?<![\\d.])-?\\d{1,3}\\.\\d{3,}\\s*[,;/ ]\\s*-?\\d{1,3}\\.\\d{3,}(?![\\d.])") to "[gps]",
        Regex("(?i)\\bqct_[0-9a-f]{16,}") to "[token]",
        Regex("(?i)\\b(Bearer|Basic)\\s+[A-Za-z0-9._~+/=-]{8,}") to "$1 [token]",
        Regex("(?i)\\b(user(?:name)?|pass(?:word)?|token|api_?key|pwd)=[^\\s&\"']+") to "$1=[hidden]",
        Regex("://[^\\s/@:]{1,200}:[^\\s/@]{1,200}@") to "://[hidden]@",
        Regex("[A-Za-z0-9._%+-]{1,64}@[A-Za-z0-9-]{1,63}(?:\\.[A-Za-z0-9-]{1,63})+") to "[email]",
        Regex("(?i)\\b(?:[0-9a-f]{2}:){5}[0-9a-f]{2}\\b") to "[address]",
        Regex("\\b(?=[0-9]{0,11}[A-HJ-NPR-Z])[A-HJ-NPR-Z0-9]{11}\\d{6}\\b") to "[vin]",
    )

    fun clean(raw: String): String {
        val fit = if (raw.length <= MAX) raw else raw.take(HEAD) + "\n[…]\n" + raw.takeLast(MAX - HEAD)
        return fit.lineSequence().joinToString("\n") { line -> rules.fold(line.take(LINE)) { l, (r, to) -> r.replace(l, to) } }
    }
}

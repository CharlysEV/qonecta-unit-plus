package com.headqlink.unit.extended

import org.json.JSONObject

/** Reads the search answers of the Ruta tab. No network or Android parts, so it can be tested on the PC. */
object GeocodeParse {
    data class Place(val lat: Double, val lon: Double, val label: String)

    /** Photon GeoJSON → places, labelled «name / street number, town, province». */
    fun photon(body: String): List<Place> {
        val feats = runCatching { JSONObject(body).optJSONArray("features") }.getOrNull() ?: return emptyList()
        val out = ArrayList<Place>(feats.length())
        for (i in 0 until feats.length()) {
            val f = feats.optJSONObject(i) ?: continue
            val c = f.optJSONObject("geometry")?.optJSONArray("coordinates") ?: continue
            val lon = c.optDouble(0, Double.NaN)
            val lat = c.optDouble(1, Double.NaN)
            if (lat.isNaN() || lon.isNaN()) continue
            val p = f.optJSONObject("properties") ?: continue
            fun s(k: String) = p.optString(k, "").trim()
            val street = listOf(s("street"), s("housenumber")).filter { it.isNotEmpty() }.joinToString(" ")
            val name = s("name")
            val head = when {
                name.isNotEmpty() && street.isNotEmpty() && !street.startsWith(name) -> "$name, $street"
                name.isNotEmpty() -> name
                else -> street
            }
            val place = listOf(s("city").ifEmpty { s("district") }, s("county").ifEmpty { s("state") }, s("country"))
                .filter { it.isNotEmpty() && !head.contains(it) }
                .distinct()
                .take(2)
            val label = (listOf(head) + place).filter { it.isNotEmpty() }.joinToString(", ")
            if (label.isNotEmpty()) out.add(Place(lat, lon, label))
        }
        return out
    }

}

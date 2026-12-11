package com.headqlink.unit.companion

import org.json.JSONArray
import org.json.JSONObject

/**
 * #162: the car asks the phone for Home Assistant's /api/states when it can't reach HA itself (Tailscale lives on
 * the phone). That list carries every attribute of every entity and can weigh megabytes, too much for the Bluetooth
 * bridge, so the phone keeps only what the car's Home tiles read: id, state, name and unit.
 */
internal object HaStatesCompactor {

    /** Request header the car adds to ask for the compact list; it's never forwarded to Home Assistant. */
    const val HEADER = "X-Qonecta-Compact"
    const val HA_STATES = "ha-states"

    /** The compact list, or [raw] unchanged when it isn't a JSON array. */
    fun compact(raw: String): String {
        val arr = runCatching { JSONArray(raw) }.getOrNull() ?: return raw
        val out = JSONArray()
        for (i in 0 until arr.length()) {
            val o = arr.optJSONObject(i) ?: continue
            val id = o.optString("entity_id")
            if (id.isBlank()) continue
            val attrs = o.optJSONObject("attributes")
            val keep = JSONObject()
            attrs?.optString("friendly_name")?.takeIf { it.isNotBlank() }?.let { keep.put("friendly_name", it) }
            attrs?.optString("unit_of_measurement")?.takeIf { it.isNotBlank() }?.let { keep.put("unit_of_measurement", it) }
            out.put(JSONObject().put("entity_id", id).put("state", o.optString("state", "unknown")).put("attributes", keep))
        }
        return out.toString()
    }
}

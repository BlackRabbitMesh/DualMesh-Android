package com.dualmesh.hub

import org.json.JSONObject

private val TRAFFIC_CSV_COLUMNS = listOf("id", "radio", "kind", "route", "rssi", "snr", "path", "decoded", "raw", "time")

private fun csvCell(value: String): String = if (value.any { it == ',' || it == '"' || it == '\n' || it == '\r' }) {
    "\"" + value.replace("\"", "\"\"") + "\""
} else value

/** Flattens the same traffic snapshot used by the UI into a portable CSV export. */
internal fun trafficCsv(snapshot: JSONObject): String {
    val rows = mutableListOf(TRAFFIC_CSV_COLUMNS.joinToString(","))
    val packets = snapshot.optJSONArray("packets") ?: org.json.JSONArray()
    for (index in 0 until packets.length()) {
        val packet = packets.optJSONObject(index) ?: continue
        rows += TRAFFIC_CSV_COLUMNS.joinToString(",") { column -> csvCell(packet.optString(column)) }
    }
    return rows.joinToString("\n")
}

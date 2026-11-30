package com.dualmesh.hub

import org.json.JSONObject

private val TRAFFIC_CSV_COLUMNS = listOf(
    "id", "radio", "kind", "route", "rssi", "snr", "path", "decoded", "raw", "time",
    "signature", "channel", "hops", "bytes", "duplicate"
)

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

/** Compact metadata chips shown beside a retained packet. */
internal fun trafficChips(packet: JSONObject): List<String> = buildList {
    packet.optString("channel").takeIf { it.isNotBlank() }?.let { add("#$it") }
    packet.optString("route").takeIf { it.isNotBlank() }?.let { add(it) }
    val hops = packet.optInt("hops")
    if (hops > 0) add("$hops hop${if (hops == 1) "" else "s"}")
    val bytes = packet.optInt("bytes")
    if (bytes > 0) add("$bytes B")
    if (packet.optBoolean("duplicate")) add("duplicate")
}

/** Short packet hash. The Pi stores the full SHA-256 signature as `signature`. */
internal fun packetHash(packet: JSONObject): String =
    packet.optString("signature").takeIf { it.isNotBlank() }?.let { it.take(12) } ?: "Unavailable"

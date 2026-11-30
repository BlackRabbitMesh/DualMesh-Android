package com.dualmesh.hub

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.foundation.selection.toggleable
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.LocalLifecycleOwner
import org.json.JSONArray
import org.json.JSONObject
import org.maplibre.android.MapLibre
import org.maplibre.android.camera.CameraUpdateFactory
import org.maplibre.android.geometry.LatLng
import org.maplibre.android.geometry.LatLngBounds
import org.maplibre.android.maps.MapLibreMap
import org.maplibre.android.maps.MapView
import org.maplibre.android.maps.Style
import org.maplibre.android.style.expressions.Expression.*
import org.maplibre.android.style.layers.CircleLayer
import org.maplibre.android.style.layers.LineLayer
import org.maplibre.android.style.layers.SymbolLayer
import org.maplibre.android.style.layers.PropertyFactory.*
import org.maplibre.android.style.sources.GeoJsonOptions
import org.maplibre.android.style.sources.GeoJsonSource
import org.maplibre.geojson.FeatureCollection

internal fun mapStyleUri(dark: Boolean): String =
    if (dark) "https://tiles.openfreemap.org/styles/dark" else "https://tiles.openfreemap.org/styles/liberty"

internal fun lightMapStyleUri(): String = "https://tiles.openfreemap.org/styles/bright"

/** Read-only satellite raster basemap. The HUB never uploads tiles or observations here. */
internal fun satelliteTileStyle(): String = JSONObject()
    .put("version", 8)
    .put("sources", JSONObject().put("satellite", JSONObject()
        .put("type", "raster")
        .put("tiles", JSONArray().put(
            "https://server.arcgisonline.com/ArcGIS/rest/services/World_Imagery/MapServer/tile/{z}/{y}/{x}"))
        .put("tileSize", 256)
        .put("attribution", "Tiles © Esri and contributors")))
    .put("layers", JSONArray().put(JSONObject()
        .put("id", "satellite")
        .put("type", "raster")
        .put("source", "satellite")))
    .toString()

internal fun emptyMapStyle(): String = JSONObject()
    .put("version", 8)
    .put("sources", JSONObject())
    .put("layers", JSONArray())
    .toString()

/** Style JSON for Pi-served raster tiles. The origin is validated before it reaches the map. */
internal fun localTileStyle(origin: String): String {
    val safe = runCatching { HubClient.origin(origin) }.getOrDefault("")
    if (safe.isEmpty()) return emptyMapStyle()
    val tile = safe.trimEnd('/') + "/tiles/{z}/{x}/{y}.png"
    return JSONObject()
        .put("version", 8)
        .put("sources", JSONObject().put("local-pi", JSONObject()
            .put("type", "raster")
            .put("tiles", JSONArray().put(tile))
            .put("tileSize", 256)))
        .put("layers", JSONArray().put(JSONObject()
            .put("id", "local-pi")
            .put("type", "raster")
            .put("source", "local-pi")))
        .toString()
}

internal fun mapStyle(origin: String, dark: Boolean, base: Int): String = when (base) {
    1 -> localTileStyle(origin)
    2 -> emptyMapStyle()
    3 -> satelliteTileStyle()
    4 -> lightMapStyleUri()
    else -> mapStyleUri(dark)
}

/** MapLibre treats URI and JSON styles differently. Local modes contain style documents. */
internal fun mapStyleBuilder(style: String): Style.Builder =
    if (style.startsWith("{")) Style.Builder().fromJson(style) else Style.Builder().fromUri(style)

private fun emptyFeatureCollection(): String =
    JSONObject().put("type", "FeatureCollection").put("features", JSONArray()).toString()

@Composable
internal fun NativeMeshMap(state: Dashboard, dark: Boolean, choose: (String) -> Unit) {
    val context = LocalContext.current
    val lifecycle = LocalLifecycleOwner.current.lifecycle
    val view = remember {
        MapLibre.getInstance(context.applicationContext)
        MapView(context).apply { onCreate(null) }
    }
    var map by remember { mutableStateOf<MapLibreMap?>(null) }
    var style by remember { mutableStateOf<Style?>(null) }
    var query by remember { mutableStateOf("") }
    var selected by remember { mutableStateOf<org.maplibre.geojson.Feature?>(null) }
    var type by remember { mutableStateOf(0) }
    var base by remember { mutableStateOf(0) }
    var coverage by remember { mutableStateOf(true) }
    val features = remember(state.map, state.network, query, type) { mapFeatures(state.map, state.network, query, type) }
    DisposableEffect(lifecycle, view) {
        val observer = LifecycleEventObserver { _, event ->
            when (event) {
                Lifecycle.Event.ON_START -> view.onStart()
                Lifecycle.Event.ON_RESUME -> view.onResume()
                Lifecycle.Event.ON_PAUSE -> view.onPause()
                Lifecycle.Event.ON_STOP -> view.onStop()
                else -> Unit
            }
        }
        lifecycle.addObserver(observer)
        view.getMapAsync { map = it }
        onDispose {
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.RESUMED)) view.onPause()
            if (lifecycle.currentState.isAtLeast(Lifecycle.State.STARTED)) view.onStop()
            lifecycle.removeObserver(observer)
            view.onDestroy()
        }
    }
    DisposableEffect(map) {
        val activeMap = map
        val click = MapLibreMap.OnMapClickListener { location ->
            selected = activeMap?.queryRenderedFeatures(activeMap.projection.toScreenLocation(location), "mesh-nodes")?.firstOrNull()
            selected != null
        }
        activeMap?.addOnMapClickListener(click)
        onDispose { activeMap?.removeOnMapClickListener(click) }
    }
    LaunchedEffect(map, dark, state.origin, base) {
        style = null
        map?.setStyle(mapStyleBuilder(mapStyle(state.origin, dark, base))) { loaded ->
            loaded.addSource(GeoJsonSource("mesh-points", GeoJsonOptions().withCluster(true).withClusterRadius(42)))
            loaded.addSource(GeoJsonSource("mesh-routes"))
            loaded.addSource(GeoJsonSource("mesh-coverage"))
            loaded.addLayer(CircleLayer("coverage-halos", "mesh-coverage").withProperties(
                circleRadius(34f), circleColor("#39AB72"), circleOpacity(0.18f),
                circleStrokeWidth(1f), circleStrokeColor("#65D99A")))
            loaded.addLayer(LineLayer("mesh-paths", "mesh-routes").withProperties(
                lineWidth(3f), lineColor(match(get("radio"), literal("#3C9CF5"),
                    stop("Philly", "#E5904B")))))
            loaded.addLayer(CircleLayer("mesh-clusters", "mesh-points").withFilter(has("point_count")).withProperties(
                circleRadius(15f), circleColor("#257E53"), circleStrokeColor("#FFFFFF"), circleStrokeWidth(2f)))
            loaded.addLayer(SymbolLayer("mesh-cluster-labels", "mesh-points").withFilter(has("point_count"))
                .withProperties(textField(get("point_count_abbreviated")), textSize(13f), textColor("#FFFFFF")))
            loaded.addLayer(CircleLayer("mesh-nodes", "mesh-points").withFilter(not(has("point_count"))).withProperties(
                circleRadius(7f), circleColor(match(get("radio"), literal("#3C9CF5"),
                    stop("Philly", "#E5904B"), stop("GPS", "#39AB72"))),
                circleStrokeWidth(2f), circleStrokeColor(match(get("age"), literal("#FFFFFF"),
                    stop("recent", "#65D99A"), stop("older", "#E4BD69")))))
            style = loaded
        }
    }
    LaunchedEffect(state.origin, state.network, query, type) { selected = null }
    LaunchedEffect(style, features, coverage) {
        style?.getSourceAs<GeoJsonSource>("mesh-points")?.setGeoJson(features.points)
        style?.getSourceAs<GeoJsonSource>("mesh-routes")?.setGeoJson(features.routes)
        style?.getSourceAs<GeoJsonSource>("mesh-coverage")?.setGeoJson(
            if (coverage) features.coverage else FeatureCollection.fromJson(emptyFeatureCollection()))
    }
    Column {
        Segments(listOf("Both", "USA", "Philly"), state.network, choose)
        Row(Modifier.fillMaxWidth().padding(horizontal = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(query, { query = it }, label = { Text("Find map node") }, singleLine = true,
                shape = MaterialTheme.shapes.large, modifier = Modifier.weight(1f))
            var layersExpanded by remember { mutableStateOf(false) }
            val roles = listOf("All types", "Companions", "Repeaters", "Rooms", "Sensors")
            val bases = listOf("Online", "Pi tiles", "Mesh only", "Satellite", "Light")
            Box {
                TextButton(onClick = { layersExpanded = true }) { Text("Layers") }
                DropdownMenu(layersExpanded, { layersExpanded = false }) {
                    Text("Node types", Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium)
                    roles.forEachIndexed { index, label ->
                        DropdownMenuItem(text = { Text(label) },
                            trailingIcon = { if (type == index) Text("✓") },
                            onClick = { type = index; layersExpanded = false })
                    }
                    HorizontalDivider()
                    Text("Base map", Modifier.padding(horizontal = 12.dp, vertical = 4.dp),
                        style = MaterialTheme.typography.labelMedium)
                    bases.forEachIndexed { index, label ->
                        DropdownMenuItem(text = { Text(label) },
                            trailingIcon = { if (base == index) Text("✓") },
                            onClick = { base = index; layersExpanded = false })
                    }
                }
            }
        }
        Row(Modifier.padding(horizontal = 8.dp).heightIn(min = 48.dp)
            .toggleable(value = coverage, role = Role.Switch, onValueChange = { coverage = it }),
            verticalAlignment = Alignment.CenterVertically) {
            Switch(coverage, onCheckedChange = null)
            Text("Coverage halos", Modifier.padding(horizontal = 8.dp))
        }
        if (base == 1) Text("Using Pi local tiles", style = MaterialTheme.typography.labelSmall,
            modifier = Modifier.padding(horizontal = 8.dp))
        if (base == 3) Text("Satellite tiles are read-only; observations are never uploaded.",
            style = MaterialTheme.typography.labelSmall, modifier = Modifier.padding(horizontal = 8.dp))
        Box(Modifier.fillMaxSize()) {
            AndroidView(factory = { view }, modifier = Modifier.fillMaxSize())
            selected?.let { feature ->
                val coordinates = feature.geometry() as? org.maplibre.geojson.Point
                Surface(Modifier.align(Alignment.BottomStart).padding(12.dp).widthIn(max = 245.dp),
                    shape = MaterialTheme.shapes.medium) {
                    Column(Modifier.padding(9.dp)) {
                        Text(feature.getStringProperty("name").ifBlank { "Mesh observation" })
                        Text(feature.getStringProperty("radio"), style = MaterialTheme.typography.labelSmall)
                        if (coordinates != null && features.gps != null) {
                            val distance = features.gps.distanceTo(LatLng(coordinates.latitude(), coordinates.longitude())) / 1000
                            Text(String.format(java.util.Locale.ROOT, "%.1f km from your GPS fix", distance))
                        }
                        TextButton(onClick = { selected = null }) { Text("Close details") }
                    }
                }
            }
            Column(Modifier.align(Alignment.BottomEnd).padding(12.dp)) {
                Button(onClick = {
                    val points = features.positions
                    if (points.size == 1) map?.animateCamera(CameraUpdateFactory.newLatLngZoom(points.first(), 12.0))
                    if (points.size > 1) map?.animateCamera(CameraUpdateFactory.newLatLngBounds(LatLngBounds.Builder().includes(points).build(), 60))
                }, enabled = features.positions.isNotEmpty()) { Text("Fit nodes") }
                Button(onClick = { features.gps?.let { map?.animateCamera(CameraUpdateFactory.newLatLngZoom(it, 15.0)) } },
                    enabled = features.gps != null) { Text("My location") }
            }
        }
    }
}

internal data class MapFeatures(val points: FeatureCollection, val routes: FeatureCollection,
    val coverage: FeatureCollection, val positions: List<LatLng>, val gps: LatLng?)

internal fun mapFeatures(data: JSONObject, network: String, query: String, type: Int): MapFeatures {
    val points = JSONArray()
    val routes = JSONArray()
    val coverage = JSONArray()
    val positions = mutableListOf<LatLng>()
    fun coordinate(value: JSONObject): LatLng? {
        val lat = value.optDouble("latitude")
        val lon = value.optDouble("longitude")
        return if (lat in -90.0..90.0 && lon in -180.0..180.0) LatLng(lat, lon) else null
    }
    fun member(radio: String) = radio in listOf("USA", "Philly") && (network == "Both" || network == radio)
    fun feature(geometry: String, coordinates: Any, radio: String, name: String = "", age: String = "") = JSONObject()
        .put("type", "Feature")
        .put("properties", JSONObject().put("radio", radio).put("name", name).put("age", age))
        .put("geometry", JSONObject().put("type", geometry).put("coordinates", coordinates))
    fun point(location: LatLng) = JSONArray().put(location.longitude).put(location.latitude)
    data.optJSONArray("nodes").objects().forEach { node ->
        val radio = node.optString("radio")
        if (member(radio) && (type == 0 || node.optInt("type") == type) &&
            (node.optString("name").contains(query, true) || node.optString("key").contains(query, true))) {
            coordinate(node)?.let {
                positions += it
                val seconds = System.currentTimeMillis() / 1000 - node.optLong("last_advert")
                points.put(feature("Point", point(it), radio, node.optString("name"),
                    if (seconds in 0..900) "recent" else "older"))
            }
        }
    }
    data.optJSONArray("receptions").objects().forEach { observation ->
        val radio = observation.optString("radio")
        if (type == 0 && query.isBlank() && member(radio)) coordinate(observation)?.let {
            val observationFeature = feature("Point", point(it), radio,
                observation.optString("name", "Observed last hop") + " · Last hop")
            points.put(observationFeature)
            coverage.put(observationFeature)
        }
    }
    data.optJSONArray("routes").objects().forEach { route ->
        val radio = route.optString("radio")
        val segments = route.optJSONArray("segments")
        if (member(radio) && segments != null) for (index in 0 until segments.length()) {
            val hops = segments.optJSONArray(index).objects()
            val known = hops.map(::coordinate)
            if (known.size >= 2 && known.all { it != null }) {
                val coordinates = JSONArray()
                known.filterNotNull().forEach { coordinates.put(point(it)) }
                routes.put(feature("LineString", coordinates, radio))
            }
        }
    }
    val fix = data.optJSONObject("gps")
    val age = System.currentTimeMillis() / 1000.0 - (fix?.optDouble("timestamp") ?: 0.0)
    val gps = fix?.takeIf { age in 0.0..30.0 }?.let(::coordinate)
    if (gps != null) points.put(feature("Point", point(gps), "GPS"))
    fun collection(array: JSONArray) = FeatureCollection.fromJson(JSONObject()
        .put("type", "FeatureCollection").put("features", array).toString())
    return MapFeatures(collection(points), collection(routes), collection(coverage), positions, gps)
}

package com.dualmesh.hub

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.selection.selectable
import androidx.compose.ui.semantics.Role
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.lifecycleScope
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.navigation.NavType
import androidx.navigation.compose.*
import androidx.navigation.navArgument
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import org.json.JSONObject
import java.text.DateFormat
import java.util.Date

class ComposeActivity : ComponentActivity() {
    override fun onResume() {
        super.onResume()
        (application as HubApplication).hotspot.foreground(true)
    }

    override fun onStop() {
        (application as HubApplication).hotspot.foreground(false)
        super.onStop()
    }


    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val initial = if (intent.getBooleanExtra("openPairing", false)) "pair" else "chats"
        setContent {
            val model: MeshViewModel = viewModel()
            val state by model.state.collectAsStateWithLifecycle()
            LaunchedEffect(model) {
                lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
                    val task = model.poll()
                    try { task.join() } finally { task.cancel() }
                }
            }
            LaunchedEffect(state.paired) {
                val preferences = getSharedPreferences("hub", MODE_PRIVATE)
                if (state.paired && preferences.getBoolean("mesh_enabled", true)) {
                    startForegroundService(Intent(this@ComposeActivity, MeshService::class.java))
                }
            }
            val dark = state.theme == "Dark" || state.theme == "System" && isSystemInDarkTheme()
            MaterialTheme(colorScheme = hubColors(dark)) {
                MeshApp(model, state, initial, dark)
            }
        }
    }
}

internal fun hubColors(dark: Boolean): ColorScheme = if (dark) darkColorScheme(
    primary = Color(0xFF81E69D), onPrimary = Color(0xFF10321C),
    primaryContainer = Color(0xFF244A2F), onPrimaryContainer = Color(0xFFDCF5E1),
    secondary = Color(0xFFB3CDB8), onSecondary = Color(0xFF20372A),
    tertiary = Color(0xFFABCDBF), onTertiary = Color(0xFF193528),
    tertiaryContainer = Color(0xFF2A4637), onTertiaryContainer = Color(0xFFCCEBDD),
    surfaceTint = Color(0xFF81E69D),
    background = Color(0xFF101211), onBackground = Color(0xFFF0F2F0),
    surface = Color(0xFF151715), onSurface = Color(0xFFF0F2F0),
    surfaceVariant = Color(0xFF212522), onSurfaceVariant = Color(0xFFB9C5BC),
    surfaceContainer = Color(0xFF1A1D1B), surfaceContainerLow = Color(0xFF141714),
    surfaceContainerHigh = Color(0xFF222622), outline = Color(0xFF77837A),
    outlineVariant = Color(0xFF333C35), secondaryContainer = Color(0xFF254A30),
    onSecondaryContainer = Color(0xFFE0F8E5)
) else lightColorScheme(
    primary = Color(0xFF236940), onPrimary = Color.White,
    primaryContainer = Color(0xFFC5EBCF), onPrimaryContainer = Color(0xFF153B23),
    secondary = Color(0xFF456250), onSecondary = Color.White,
    tertiary = Color(0xFF416655), onTertiary = Color.White,
    tertiaryContainer = Color(0xFFCEEBDD), onTertiaryContainer = Color(0xFF173E2F),
    surfaceTint = Color(0xFF236940),
    background = Color(0xFFF9FAF8), onBackground = Color(0xFF1B221D),
    surface = Color(0xFFF9FAF8), onSurface = Color(0xFF1B221D),
    surfaceVariant = Color(0xFFEAF0EA), onSurfaceVariant = Color(0xFF425247),
    surfaceContainer = Color(0xFFF0F4EF), surfaceContainerLow = Color(0xFFF2F5F1),
    surfaceContainerHigh = Color(0xFFE7EEE7), outline = Color(0xFF66766A),
    outlineVariant = Color(0xFFD3DCD4), secondaryContainer = Color(0xFFD5ECDD),
    onSecondaryContainer = Color(0xFF123D22)
)

private data class Destination(val route: String, val name: String, val icon: androidx.compose.ui.graphics.vector.ImageVector)
private val destinations = listOf(
    Destination("chats", "Chats", Icons.Default.Email), Destination("nodes", "Nodes", Icons.Default.Person),
    Destination("map", "Map", Icons.Default.LocationOn), Destination("radios", "My Nodes", Icons.Default.Info),
    Destination("settings", "Settings", Icons.Default.Settings)
)
private val networks = listOf("Both", "USA", "Philly")
private fun Dashboard.visible(radio: Radio) = network == "Both" || network == radio.label
internal fun shortTime(value: Long) = if (value > 0) DateFormat.getTimeInstance(DateFormat.SHORT).format(Date(value)) else ""
internal fun JSONObject.field(key: String, unit: String = "") = if (isNull(key)) "Unavailable" else optString(key) + unit

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun MeshApp(model: MeshViewModel, state: Dashboard, initial: String, dark: Boolean) {
    val context = LocalContext.current
    val controller = rememberNavController()
    val current by controller.currentBackStackEntryAsState()
    val route = current?.destination?.route
    val root = destinations.any { it.route == route }
    val snackbar = remember { SnackbarHostState() }
    var reception by remember { mutableStateOf<Radio?>(null) }
    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(it); model.clearError() }
    }
    Scaffold(snackbarHost = { SnackbarHost(snackbar) }, containerColor = MaterialTheme.colorScheme.background,
        topBar = {
            if (root && route != "map") {
                Row(Modifier.statusBarsPadding().padding(horizontal = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    Radio.entries.forEach { radio ->
                        val sample = state.reception.optJSONObject(radio.label)?.optJSONObject("latest")
                        val stale = state.piReachable == false
                        val name = sample?.optJSONObject("transmitter")?.field("name") ?: "No last hop"
                        val signal = if (stale) "Status unavailable" else sample?.field("snr", " dB") ?: "—"
                        Column(Modifier.weight(1f).heightIn(min = 48.dp).clipCard()
                            .clickable { reception = radio }.padding(horizontal = 10.dp, vertical = 5.dp)) {
                            Text(radio.label + "  " + signal,
                                style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                            Text(if (stale) "Last reported: $name" else name,
                                style = MaterialTheme.typography.labelSmall, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    IconButton(onClick = { controller.navigate("traffic") }) { Icon(Icons.Default.List, "Live Traffic") }
                }
            } else if (!root) {
                TopAppBar(title = { Text(when (route) {
                    "pair" -> "Pi connection"
                    "traffic" -> "Live Traffic"
                    "presets" -> "Radio presets"
                    "coverage" -> "Coverage and updates"
                    "radio-controls/{radio}" -> "Radio controls"
                    "radio/{radio}/{preset}" -> "Radio settings"
                    "discovery" -> "Discovered channels"
                    "device-settings" -> "GPS and notifications"
                    "channels/{radio}" -> "Channels"
                    "bots/{radio}" -> "Bots"
                    "radio/{radio}" -> "Radio settings"
                    "repeater/{radio}/{key}" -> "Repeater"
                    "node/{radio}/{key}" -> "Node details"
                    else -> "Conversation"
                }, style = MaterialTheme.typography.titleMedium) },
                    navigationIcon = { IconButton(onClick = { if (!controller.popBackStack()) controller.navigate("chats") }) {
                        Icon(Icons.Default.ArrowBack, "Back")
                    } })
            }
        },
        bottomBar = {
            if (root) NavigationBar {
                destinations.forEach { tab ->
                    NavigationBarItem(selected = route == tab.route, onClick = {
                        controller.navigate(tab.route) {
                            popUpTo(controller.graph.startDestinationId) { saveState = true }
                            launchSingleTop = true
                            restoreState = true
                        }
                    }, icon = { Icon(tab.icon, if (tab.route == "radios") tab.name else null) },
                        label = { Text(if (tab.route == "radios") "Radios" else tab.name,
                            maxLines = 1, style = MaterialTheme.typography.labelSmall) })
                }
            }
        }
    ) { insets ->
        NavHost(controller, initial, modifier = Modifier.padding(insets)) {
            composable("chats") { ChatDirectory(state, model, model::network, { controller.navigate("pair") }) {
                controller.navigate("chat/${it.radio.label}/${android.net.Uri.encode(it.key)}")
            } }
            composable("nodes") { NodeDirectory(state, model, model::network) {
                controller.navigate("node/${it.radio.label}/${android.net.Uri.encode(it.key)}")
            } }
            composable("map") {
                LaunchedEffect(state.origin) { while (true) { model.loadMap().join(); delay(12_000) } }
                NativeMeshMap(state, dark, model::network)
            }
            composable("radios") { LocalRadios(state, model::network) { controller.navigate("radio/$it") } }
            composable("settings") {
                LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    item { Text("Settings", Modifier.padding(horizontal = 8.dp).semantics { heading() },
                        style = MaterialTheme.typography.titleLarge) }
                    item { Group("Connection and security") {
                        SettingRow("Pi connection", if (state.paired) "Paired to ${state.origin}" else "Pair a phone", { controller.navigate("pair") })
                        SettingRow("Pi Terminal", "Saved SSH profiles and interactive sessions", {
                            context.startActivity(Intent(context, TerminalActivity::class.java)
                                .putExtra("origin", state.origin).putExtra("dark", dark).putExtra("connectDefault", true))
                        })
                    } }
                    item { Group("Appearance") { Segments(listOf("System", "Light", "Dark"), state.theme, model::theme) } }
                    item { Group("Mesh tools") {
                        Radio.entries.forEach { radio ->
                            SettingRow("${radio.label} channels", "Manage hardware slots") { controller.navigate("channels/${radio.label}") }
                        }
                        SettingRow("Discovered channels", "Passive hashtag discovery", { controller.navigate("discovery") })
                        SettingRow("Radio presets", "Regional and custom profiles", { controller.navigate("presets") })
                        Radio.entries.forEach { radio ->
                            SettingRow("${radio.label} bots", "Rules and activity") { controller.navigate("bots/${radio.label}") }
                        }
                        SettingRow("Live Traffic", "Packet history and signal", { controller.navigate("traffic") })
                        SettingRow("GPS and notifications", "Background messaging and phone tracking") { controller.navigate("device-settings") }
                        SettingRow("Coverage and updates", "Coverage feeds and verified downloads", { controller.navigate("coverage") })
                    } }
                }
            }
            composable("presets") { PresetsPage(state, model) { radio, preset ->
                controller.navigate("radio/${radio.label}/${android.net.Uri.encode(preset)}")
            } }
            composable("coverage") { CoverageAndUpdatesPage(state, model) }
            composable("pair") { PairingPage(state, model) }
            composable("traffic") { TrafficPage(state, model) }
            composable("device-settings") { DeviceSettingsPage(state, model) }
            composable("discovery") { DiscoveryPage(model, state.origin, state.network) }
            val radioArgument = listOf(navArgument("radio") { type = NavType.StringType })
            composable("channels/{radio}", radioArgument) {
                ChannelsPage(model, Radio.valueOf(it.arguments?.getString("radio") ?: "USA"))
            }
            composable("bots/{radio}", radioArgument) {
                BotsPage(model, Radio.valueOf(it.arguments?.getString("radio") ?: "USA"))
            }
            composable("radio-controls/{radio}", radioArgument) { entry ->
                RadioControlsPage(Radio.valueOf(entry.arguments?.getString("radio") ?: "USA"), state.origin, model)
            }
            listOf("radio/{radio}", "radio/{radio}/{preset}").forEach { radioRoute ->
                composable(radioRoute, if (radioRoute.endsWith("{preset}"))
                    radioArgument + navArgument("preset") { type = NavType.StringType } else radioArgument) { entry ->
                    val radio = Radio.valueOf(entry.arguments?.getString("radio") ?: "USA")
                    val reading = state.radios.optJSONObject(radio.label)?.optJSONObject("info") ?: JSONObject()
                    RadioSettingsPage(model, radio, reading, selectedPreset = entry.arguments?.getString("preset")) {
                        controller.navigate("radio-controls/${radio.label}")
                    }
                }
            }
            val arguments = listOf(navArgument("radio") { type = NavType.StringType }, navArgument("key") { type = NavType.StringType })
            composable("chat/{radio}/{key}", arguments) { entry ->
                val radio = Radio.valueOf(entry.arguments?.getString("radio") ?: "USA")
                val key = entry.arguments?.getString("key").orEmpty()
                val ref = ThreadRef(radio, key)
                val row = state.chats.firstOrNull { it.ref == ref } ?: key.takeIf { it.startsWith("direct:") }?.let {
                    val address = key.substringAfter(':')
                    val name = state.nodes.firstOrNull { it.radio == radio && it.key == address }?.name ?: Conversations.shortKey(address)
                    ChatRow(ref, Conversations.Thread(false, address, name), false, address.matches(Regex("[0-9a-f]{64}")))
                }
                if (row != null) ChatPage(row, model, state.origin, state.paired, state.piReachable) { controller.navigate("pair") } else Text("Conversation unavailable", Modifier.padding(16.dp))
            }
            composable("repeater/{radio}/{key}", arguments) { entry ->
                val radio = Radio.valueOf(entry.arguments?.getString("radio") ?: "USA")
                val key = entry.arguments?.getString("key").orEmpty()
                state.nodes.firstOrNull { it.radio == radio && it.key == key }?.let {
                    RepeaterPage(model, it, state.origin)
                }
            }
            composable("node/{radio}/{key}", arguments) { entry ->
                val radio = Radio.valueOf(entry.arguments?.getString("radio") ?: "USA")
                val key = entry.arguments?.getString("key").orEmpty()
                val node = state.nodes.firstOrNull { it.radio == radio && it.key == key }
                if (node != null) NodeDetail(node, model, state.origin,
                    { controller.navigate("chat/${radio.label}/direct%3A${node.key}") },
                    { controller.navigate("repeater/${radio.label}/${node.key}") })
            }
        }
    }
    reception?.let { radio ->
        val stations = state.reception.optJSONObject(radio.label)?.optJSONArray("stations").objects()
        ModalBottomSheet(onDismissRequest = { reception = null }) {
            Text("${radio.label} · Direct Reception", Modifier.padding(16.dp), style = MaterialTheme.typography.titleMedium)
            LazyColumn(Modifier.heightIn(max = 360.dp)) {
                items(stations) { entry ->
                    val latest = entry.optJSONObject("latest") ?: JSONObject()
                    val identity = entry.optJSONObject("identity") ?: JSONObject()
                    SettingRow(identity.field("name").takeUnless { it == "Unavailable" } ?: identity.field("identifier"),
                        "${latest.field("rssi", " dBm")} · ${latest.field("snr", " dB")} · ${entry.optInt("count")} packets")
                }
            }
            TextButton(onClick = { reception = null; model.network(radio.label); controller.navigate("traffic") }) { Text("See full live traffic") }
        }
    }
}

@Composable
private fun Modifier.clipCard(): Modifier = background(MaterialTheme.colorScheme.surfaceVariant, RoundedCornerShape(16.dp))

@Composable
internal fun Segments(options: List<String>, selected: String, choose: (String) -> Unit) {
    Row(Modifier.fillMaxWidth().padding(horizontal = 9.dp, vertical = 3.dp)
        .background(MaterialTheme.colorScheme.surfaceVariant, CircleShape).padding(horizontal = 2.dp)) {
        options.forEach { label ->
            val active = selected == label
            Box(Modifier.weight(1f).height(48.dp)
                .background(if (active) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent, CircleShape)
                .selectable(active, role = Role.Tab, onClick = { choose(label) }),
                contentAlignment = Alignment.Center) {
                val title = label.substringBeforeLast(' ')
                val count = label.substringAfterLast(' ').toIntOrNull()
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Text(if (count == null) label else title, maxLines = 1, overflow = TextOverflow.Ellipsis,
                        style = MaterialTheme.typography.labelSmall,
                        color = if (active) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.onSurfaceVariant)
                    if (count != null) Text(count.toString(), style = MaterialTheme.typography.labelSmall)
                }
            }
        }
    }
}

@Composable
internal fun Group(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column {
        Text(title, Modifier.padding(8.dp).semantics { heading() }, style = MaterialTheme.typography.labelLarge)
        Surface(color = MaterialTheme.colorScheme.surfaceVariant, shape = RoundedCornerShape(16.dp)) {
            Column(Modifier.fillMaxWidth().padding(4.dp), content = content)
        }
    }
}

@Composable
internal fun SettingRow(title: String, caption: String, action: (() -> Unit)? = null) {
    ListItem(headlineContent = { Text(title, maxLines = 2) }, supportingContent = { Text(caption) },
        trailingContent = if (action == null) null else ({ Icon(Icons.Default.KeyboardArrowRight, null) }),
        modifier = if (action == null) Modifier else Modifier.clickable(role = Role.Button, onClick = action),
        colors = ListItemDefaults.colors(containerColor = Color.Transparent))
}

@Composable
internal fun Chips(values: List<String>) {
    if (values.isNotEmpty()) Row(Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 2.dp),
        horizontalArrangement = Arrangement.spacedBy(6.dp)) {
        values.forEach { value ->
            Text(value, Modifier.background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(12.dp))
                .padding(horizontal = 8.dp, vertical = 3.dp),
                style = MaterialTheme.typography.labelSmall,
                color = MaterialTheme.colorScheme.onSecondaryContainer)
        }
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatDirectory(state: Dashboard, model: MeshViewModel, network: (String) -> Unit, pair: () -> Unit, open: (ThreadRef) -> Unit) {
    var filter by remember { mutableStateOf("All") }
    var search by remember { mutableStateOf("") }
    var showSearch by remember { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    var options by remember { mutableStateOf<ThreadRef?>(null) }
    val preferencesRevision = state.revision
    val rows = state.chats.filter { row ->
        state.visible(row.ref.radio) && when (filter) {
            "Channels" -> row.thread.channel
            "Direct" -> !row.thread.channel && !row.room
            "Rooms" -> row.room
            else -> true
        } && (row.thread.title.contains(search, true) || (row.thread.latest()?.body ?: "").contains(search, true))
    }.sortedWith(chatOrder { model.preference(it, "pin") })
    Column {
        Segments(networks, state.network, network)
        Row(verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.weight(1f)) { Segments(listOf("All", "Channels", "Direct", "Rooms"), filter) { filter = it } }
            IconButton(onClick = {
                showSearch = !showSearch
                if (!showSearch) search = ""
            }) { Icon(if (showSearch) Icons.Default.Close else Icons.Default.Search,
                if (showSearch) "Close conversation search" else "Search conversations") }
        }
        if (showSearch) {
            SearchField(search, { search = it }, "Search conversations", Modifier.focusRequester(searchFocus))
            LaunchedEffect(searchFocus) { searchFocus.requestFocus() }
        }
        if (!state.paired) TextButton(pair, modifier = Modifier.padding(horizontal = 8.dp)) { Text("Pair with the Pi to send") }
        if (rows.isEmpty()) {
            Text(if (search.isNotBlank()) "No conversations match your search." else "No conversations in this view.",
                Modifier.padding(horizontal = 16.dp, vertical = 12.dp), style = MaterialTheme.typography.bodyMedium)
        }
        LazyColumn {
            items(rows, key = { it.ref.radio.label + it.ref.key }) { row ->
                val last = row.thread.latest()
                ListItem(headlineContent = { Text(row.thread.title, maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    leadingContent = { Avatar(if (row.thread.channel) "#" else row.thread.title.take(1)) },
                    supportingContent = { Text(last?.body ?: "No messages", maxLines = 1, overflow = TextOverflow.Ellipsis) },
                    trailingContent = {
                        Column(horizontalAlignment = Alignment.End) {
                            Text(shortTime(last?.time ?: 0L), style = MaterialTheme.typography.labelSmall)
                            Text(row.ref.radio.label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
                            if (row.thread.unread.isNotEmpty()) Badge { Text(row.thread.unread.size.toString()) }
                        }
                    }, modifier = Modifier.combinedClickable(onClick = { open(row.ref) }, onLongClick = { options = row.ref }))
                HorizontalDivider(Modifier.padding(horizontal = 12.dp), color = MaterialTheme.colorScheme.surfaceVariant)
            }
        }
    }
    options?.let { ref ->
        val values = remember(ref, preferencesRevision) { model.preference(ref, "pin") to model.preference(ref, "mute") }
        AlertDialog(onDismissRequest = { options = null }, title = { Text("Conversation options") },
            text = { Column {
                SettingRow(if (values.first) "Unpin conversation" else "Pin conversation", "Conversation order") { model.toggle(ref, "pin"); options = null }
                SettingRow(if (values.second) "Unmute" else "Mute", "Message notifications") { model.toggle(ref, "mute"); options = null }
            } }, confirmButton = { TextButton(onClick = { options = null }) { Text("Done") } })
    }

}

@Composable
private fun Avatar(text: String) {
    Box(Modifier.size(36.dp).background(MaterialTheme.colorScheme.secondaryContainer, CircleShape), contentAlignment = Alignment.Center) {
        Text(text, color = MaterialTheme.colorScheme.onSecondaryContainer, style = MaterialTheme.typography.titleMedium)
    }
}

@Composable
private fun SearchField(search: String, edit: (String) -> Unit, label: String, modifier: Modifier = Modifier) {
    OutlinedTextField(search, edit, singleLine = true, label = { Text(label) },
        leadingIcon = { Icon(Icons.Default.Search, null) },
        shape = RoundedCornerShape(16.dp),
        modifier = modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 5.dp))
}

@Composable
private fun ChatPage(row: ChatRow, model: MeshViewModel, origin: String, paired: Boolean,
                     reachable: Boolean?, pair: () -> Unit) {
    var text by remember(origin, row.ref) { mutableStateOf(model.draft(row.ref)) }
    val sending by model.sending.collectAsStateWithLifecycle()
    val messages = row.thread.messages.asReversed()
    val listState = rememberLazyListState()
    val scope = rememberCoroutineScope()
    LaunchedEffect(row.ref, row.thread.unread.size) { if (row.thread.unread.isNotEmpty()) model.markRead(row) }
    Column(Modifier.fillMaxSize().imePadding()) {
        Row(Modifier.padding(horizontal = 16.dp, vertical = 8.dp), verticalAlignment = Alignment.CenterVertically) {
            Text("${row.thread.title} · ${row.ref.radio.label}", Modifier.weight(1f),
                style = MaterialTheme.typography.titleMedium)
            if (listState.firstVisibleItemIndex > 0)
                TextButton(onClick = { scope.launch { listState.animateScrollToItem(0) } }) { Text("Jump to newest") }
        }
        LazyColumn(state = listState, modifier = Modifier.weight(1f), reverseLayout = true,
            contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(9.dp, Alignment.Bottom)) {
            items(messages, key = { "${it.outgoing}:${it.id}" }) { message ->
                Column(Modifier.fillMaxWidth(), horizontalAlignment = if (message.outgoing) Alignment.End else Alignment.Start) {
                    if (message.sender.isNotBlank() || message.bot.isNotBlank()) Text(
                        if (message.bot.isBlank()) message.sender else "Bot · ${message.bot}",
                        color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelSmall)
                    Surface(shape = RoundedCornerShape(15.dp),
                        color = if (message.outgoing) MaterialTheme.colorScheme.secondaryContainer else MaterialTheme.colorScheme.surfaceVariant) {
                        Text(message.body, Modifier.widthIn(max = 320.dp).padding(horizontal = 11.dp, vertical = 6.dp))
                    }
                    Text(listOf(shortTime(message.time), message.status).filter(String::isNotBlank).joinToString(" · "),
                        style = MaterialTheme.typography.labelSmall)
                }
            }
        }
        when {
            !row.writable -> Text("This conversation is read-only", Modifier.padding(12.dp))
            !paired -> TextButton(pair, Modifier.padding(horizontal = 8.dp)) { Text("Pair with the Pi to send") }
            reachable == false -> Text("Pi connection unavailable. Your draft is saved.",
                Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.bodySmall)
        }
        if (row.writable) Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(text, { text = it; model.draft(row.ref, it) }, modifier = Modifier.weight(1f),
                label = { Text("Message") }, shape = RoundedCornerShape(22.dp), maxLines = 4, supportingText = { Text("${text.toByteArray().size}/120 bytes") })
            IconButton(onClick = { model.send(row, text) { text = "" } }, enabled = paired && reachable != false && !sending && text.isNotBlank() && text.trim().toByteArray().size <= 120) {
                Icon(Icons.Default.Send, "Send message")
            }
        }
    }
}

@Composable
private fun NodeDirectory(state: Dashboard, model: MeshViewModel, network: (String) -> Unit, open: (MeshNode) -> Unit) {
    val types = listOf("All", "Chats", "Repeaters", "Rooms", "Sensors")
    var type by remember { mutableStateOf("All") }
    var query by remember { mutableStateOf("") }
    var showOlder by remember { mutableStateOf(false) }
    val visible = state.nodes.filter { state.visible(it.radio) && (it.name.contains(query, true) || it.key.contains(query, true)) }
    val list = visible.filter { type == "All" || it.data.optInt("type") == types.indexOf(type) }
        .sortedByDescending { maxOf(it.data.optLong("last_advert"), it.data.optLong("observed_at")) }
    val now = System.currentTimeMillis() / 1000
    val groups = list.groupBy {
        val age = now - maxOf(it.data.optLong("last_advert"), it.data.optLong("observed_at"))
        when {
            model.favorite(it) -> "Favorites"
            age in 0..900 -> "Live · last 15 minutes"
            age in 0..86400 -> "Recently heard"
            else -> "Older or unknown"
        }
    }
    Column {
        Segments(networks, state.network, network)
        SearchField(query, { query = it }, "Find by name or public key")
        val withCounts = types.mapIndexed { index, label ->
            "$label ${if (index == 0) visible.size else visible.count { it.data.optInt("type") == index }}"
        }
        Segments(withCounts, withCounts[types.indexOf(type)]) { type = types[withCounts.indexOf(it)] }
        if (list.isEmpty()) {
            Box(Modifier.fillMaxSize().padding(24.dp), contentAlignment = Alignment.Center) {
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Icon(Icons.Default.Person, null, tint = MaterialTheme.colorScheme.primary)
                    Text(if (query.isNotBlank()) "No matching nodes" else if (type == "All") "No nodes heard yet" else "No ${type.lowercase()} heard yet",
                        style = MaterialTheme.typography.titleMedium)
                    Text(if (query.isNotBlank()) "Try a different name or public key." else "Nodes appear as the Pi receives their adverts.",
                        style = MaterialTheme.typography.bodySmall, textAlign = androidx.compose.ui.text.style.TextAlign.Center)
                }
            }
        } else LazyColumn {
            listOf("Favorites", "Live · last 15 minutes", "Recently heard", "Older or unknown").forEach { group ->
                val entries = groups[group].orEmpty()
                if (entries.isNotEmpty()) {
                    item { SettingRow(group, "${entries.size} nodes", if (group == "Older or unknown") ({
                        showOlder = !showOlder
                    }) else null) }
                    if (group != "Older or unknown" || showOlder || query.isNotEmpty()) items(entries, key = { it.radio.label + it.key }) { node ->
                        val observed = node.data.optInt("observed_hops", -1)
                        val route = if (observed < 0) "Path unavailable" else if (observed == 0) "Direct" else "$observed hops"
                        ListItem(headlineContent = { Text(node.name) }, leadingContent = { Avatar(node.name.take(1)) },
                            supportingContent = {
                                val signal = node.data.optDouble("observed_snr")
                                val bars = if (!signal.isFinite()) "" else if (signal >= 8) "▂▄▆ " else if (signal >= 2) "▂▄ " else "▂ "
                                Text("${node.radio.label} · $route · $bars${node.data.field("observed_snr", " dB")}${hiddenSuffix(node)}")
                            },
                            trailingContent = {
                                Column(horizontalAlignment = Alignment.End) {
                                    Text(shortTime(maxOf(node.data.optLong("last_advert"), node.data.optLong("observed_at")) * 1000),
                                        style = MaterialTheme.typography.labelSmall)
                                    IconButton(onClick = { model.toggleFavorite(node) }) {
                                        Icon(Icons.Default.Star, "Toggle favorite for ${node.name}",
                                            tint = if (model.favorite(node)) MaterialTheme.colorScheme.primary else MaterialTheme.colorScheme.outline)
                                    }
                                }
                            }, modifier = Modifier.clickable { open(node) })
                    }
                }
            }
        }
    }
}

@Composable
private fun NodeDetail(node: MeshNode, model: MeshViewModel, origin: String, message: () -> Unit, repeater: () -> Unit) {
    var editing by remember(origin, node.radio, node.key) { mutableStateOf(false) }
    if (editing) ContactSettings(node, model) { editing = false }
    LazyColumn(contentPadding = PaddingValues(12.dp)) {
        item { Group("${node.radio.label} · ${node.name}") {
            SettingRow("Public key", node.key)
            SettingRow("Last heard", shortTime(node.data.optLong("last_advert") * 1000).ifBlank { "Unavailable" })
            SettingRow("Observed signal", node.data.field("observed_snr", " dB"))
            SettingRow("Advertisement", "${node.data.field("adv_lat")} / ${node.data.field("adv_lon")}")
            if (canStartConversation(node)) SettingRow("Message", "Open a private conversation", message)
            SettingRow("Contact settings", "Edit alias and visibility") { editing = true }
            if (node.data.optInt("type") == 2) SettingRow("Repeater administration", "", repeater)
        } }
    }
}

@Composable
private fun LocalRadios(state: Dashboard, network: (String) -> Unit, configure: (String) -> Unit) {
    Column {
        Segments(networks, state.network, network)
        if (state.piReachable == false) {
            Text("Pi connection unavailable", Modifier.padding(horizontal = 16.dp, vertical = 6.dp),
                color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.titleSmall)
            if (state.radios.length() > 0) {
                Text("Showing the last reported radio readings.", Modifier.padding(horizontal = 16.dp),
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        LazyColumn(contentPadding = PaddingValues(12.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            items(Radio.entries.filter(state::visible)) { radio ->
                val status = state.radios.optJSONObject(radio.label) ?: JSONObject()
                val info = status.optJSONObject("info") ?: JSONObject()
                val device = status.optJSONObject("device") ?: JSONObject()
                val core = status.optJSONObject("core") ?: JSONObject()
                val connection = when {
                    state.piReachable != true -> "Status unavailable"
                    status.optBoolean("online") -> "Online"
                    else -> "Offline"
                }
                Group("${radio.label} · $connection") {
                    SettingRow(info.optString("name", radio.label), info.optString("public_key", "Public key unavailable"))
                    SettingRow("Firmware", device.optString("ver", device.optString("fw ver", "Unavailable")))
                    SettingRow("Battery and uptime", "${core.field("battery_mv", " mV")} · ${core.field("uptime_secs", " s")}")
                    SettingRow("Noise floor", radioNoiseFloor(state.radios, radio.label))
                    SettingRow("LoRa radio", "${info.field("radio_freq", " MHz")} · ${info.field("radio_bw", " kHz")}") { configure(radio.label) }
                }
            }
        }
    }
}

@Composable
private fun PairingPage(state: Dashboard, model: MeshViewModel) {
    var address by remember(state.origin) { mutableStateOf(state.origin) }
    var confirmForget by remember { mutableStateOf(false) }
    var discover by remember { mutableStateOf(false) }
    var servers by remember { mutableStateOf<List<String>>(emptyList()) }
    val context = LocalContext.current
    DisposableEffect(context, discover) {
        val discovery = if (discover) PiDiscovery(context, { servers = (servers + it).distinct() },
            { discover = false; model.fail("Local discovery is unavailable. Enter the Pi address.") }) else null
        discovery?.start()
        onDispose { discovery?.stop() }
    }
    LaunchedEffect(state.pairing?.id, state.pairing?.status, state.origin) {
        if (state.pairing?.status == "pending") while (true) { delay(3_000); model.pair() }
    }
    LazyColumn(contentPadding = PaddingValues(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
        item {
            OutlinedTextField(address, { address = it }, label = { Text("Pi IP address or hostname") },
                modifier = Modifier.fillMaxWidth(), singleLine = true)
            Row {
                TextButton(onClick = { model.connect(address) }) { Text("Save address") }
                TextButton(onClick = { discover = !discover }) { Text(if (discover) "Stop discovery" else "Discover Pi") }
            }
            if (discover && servers.isEmpty()) Text("Looking for advertised DualMesh servers")
            servers.forEach { server ->
                SettingRow(server, "Verify this server over HTTPS during pairing") { address = server; discover = false }
            }
        }
        item { Group("Device pairing") {
            Text(if (state.paired) "Paired. Administrative requests use the saved device credential."
                else "Connect over trusted HTTPS and approve this phone on your Raspberry Pi.",
                Modifier.padding(12.dp))
            if (state.pairing?.status == "pending") {
                Text("On the Pi, run this command from the DualMesh installation directory.", Modifier.padding(horizontal = 12.dp))
                androidx.compose.foundation.text.selection.SelectionContainer {
                    Text("./.venv/bin/python pairing.py approve ${state.pairing.id}", Modifier.padding(12.dp))
                }
            }
            if (state.pairing?.status == "revoked") Text("Device revoked. You can request a new pairing.", Modifier.padding(12.dp))
            if (!state.paired) Button(onClick = { if (model.connect(address)) model.pair() }, modifier = Modifier.padding(12.dp)) {
                Text("Request pairing")
            } else TextButton(onClick = { confirmForget = true }) { Text("Forget pairing on this phone") }
        } }
        item { HotspotSettings(state, model) }
    }
    if (confirmForget) AlertDialog(onDismissRequest = { confirmForget = false }, title = { Text("Forget this pairing?") },
        text = { Text("Revoke the device on your Pi to invalidate its credential server-side.") },
        confirmButton = { TextButton(onClick = { confirmForget = false; model.forget() }) { Text("Forget") } },
        dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Cancel") } })
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TrafficPage(state: Dashboard, model: MeshViewModel) {
    val data by model.packets.collectAsStateWithLifecycle()
    var query by remember { mutableStateOf("") }
    var paused by remember { mutableStateOf(false) }
    var detail by remember(state.origin, state.network) { mutableStateOf<JSONObject?>(null) }
    val context = LocalContext.current
    var export by remember { mutableStateOf<JSONObject?>(null) }
    var csvExport by remember { mutableStateOf<JSONObject?>(null) }
    val launcher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { target ->
        val snapshot = export
        export = null
        if (target != null && snapshot != null) model.exportJson(context.contentResolver, target, snapshot)
    }
    val csvLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("text/csv")) { target ->
        val snapshot = csvExport
        csvExport = null
        if (target != null && snapshot != null) model.exportCsv(context.contentResolver, target, snapshot)
    }
    LaunchedEffect(state.origin, state.network, query, paused) {
        if (!paused) while (true) { model.traffic(state.network, query); delay(4_000) }
    }
    Column {
        Segments(networks, state.network, model::network)
        SearchField(query, { query = it }, "Search packets")
        Row {
            TextButton(onClick = { paused = !paused }) { Text(if (paused) "Resume" else "Pause") }
            fun exportPath(): String {
                val radio = if (state.network == "Both") "All" else state.network
                val filter = java.net.URLEncoder.encode(query, "UTF-8")
                return "/api/traffic?radio=$radio&limit=5000&q=$filter"
            }
            TextButton(onClick = {
                model.load(exportPath()) {
                    export = it
                    launcher.launch("dualmesh-traffic.json")
                }
            }) { Text("Export JSON") }
            TextButton(onClick = {
                model.load(exportPath()) {
                    csvExport = it
                    csvLauncher.launch("dualmesh-traffic.csv")
                }
            }) { Text("Export CSV") }
        }
        LazyColumn(contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp)) {
            if (data.optJSONArray("packets").objects().none { state.network == "Both" || it.optString("radio") == state.network }) {
                item {
                    SettingRow("No packets in this view",
                        if (paused) "Resume to update traffic." else "Try another radio or search. Only packets received by the Pi appear here.")
                }
            }
            items(data.optJSONArray("stats").objects().filter { state.network == "Both" || it.optString("radio") == state.network }) { stats ->
                val radio = stats.optString("radio")
                val kinds = data.optJSONArray("kinds").objects().filter { it.optString("radio") == radio }
                Group("$radio · ${stats.optInt("count")} retained") {
                    Column(Modifier.padding(8.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                        Text("${stats.field("avg_rssi", " dBm")} RSSI · ${stats.field("avg_snr", " dB")} SNR · ${stats.field("recent", "/min")}",
                            style = MaterialTheme.typography.bodySmall)
                        Text("${stats.field("direct")} direct · ${stats.field("flood")} flood · ${stats.optInt("duplicates")} duplicates",
                            style = MaterialTheme.typography.bodySmall)
                        if (kinds.isNotEmpty()) Text(kinds.joinToString(" · ") { "${it.optString("kind")} ${it.optInt("count")}" },
                            style = MaterialTheme.typography.labelSmall)
                    }
                }
            }
            items(data.optJSONArray("packets").objects().filter {
                state.network == "Both" || it.optString("radio") == state.network
            }, key = { it.optLong("id") }) { packet ->
                Column {
                    SettingRow("${packet.field("radio")} · ${packet.field("kind")}",
                        "${packet.field("route")} · ${packet.field("rssi", " dBm")} · ${packet.field("snr", " dB")}") { detail = packet }
                    Chips(trafficChips(packet))
                }
            }
        }
    }
    detail?.let { packet ->
        ModalBottomSheet(onDismissRequest = { detail = null }) {
            LazyColumn(contentPadding = PaddingValues(12.dp)) {
                item { SettingRow("Packet ${packet.optLong("id")}", packet.field("kind")) }
                item { SettingRow("Packet hash", packetHash(packet)) }
                item { SettingRow("Decoded", packet.field("decoded")) }
                item { SettingRow("Channel", packet.field("channel")) }
                item { SettingRow("Hops and size", "${packet.field("hops")} · ${packet.field("bytes", " B")}") }
                item { SettingRow("Radio noise floor", radioNoiseFloor(state.radios, packet.optString("radio"))) }
                item { SettingRow("Last hop", packet.optJSONObject("transmitter")?.field("name") ?: "Unavailable") }
                item { SettingRow("Observed path", packet.field("path")) }
                item { androidx.compose.foundation.text.selection.SelectionContainer { Text(packet.field("raw"), Modifier.padding(12.dp)) } }
            }
        }
    }
}

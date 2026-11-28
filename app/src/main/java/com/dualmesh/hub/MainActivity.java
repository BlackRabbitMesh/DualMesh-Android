package com.dualmesh.hub;

import android.Manifest;
import android.app.Activity;
import android.app.AlertDialog;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.Build;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.webkit.WebView;
import android.webkit.WebResourceRequest;
import android.webkit.WebViewClient;
import android.widget.Button;
import android.widget.CheckBox;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import org.json.JSONArray;
import org.json.JSONException;
import org.json.JSONObject;

import java.nio.charset.StandardCharsets;
import java.text.DateFormat;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.Date;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

public final class MainActivity extends Activity {
    private static final int BG = 0xff10151d;
    private static final int CARD = 0xff202c3b;
    private static final int ACCENT = 0xff8cd9ff;
    private static final int MUTED = 0xffc0cdda;
    private final Handler handler = new Handler(Looper.getMainLooper());
    private final ExecutorService worker = Executors.newSingleThreadExecutor();

    private SharedPreferences prefs;
    private HubStore store;
    private LinearLayout root, panel, controls;
    private TextView radioStatus, gpsStatus;
    private WebView web;
    private String radio, screen = "Messages", kind = "channel", target = "0";
    private int historyLimit = 100;
    private boolean paging;
    private boolean registered;
    private final BroadcastReceiver changes = new BroadcastReceiver() {
        @Override public void onReceive(Context context, Intent intent) {
            updateStatus();
            if (screen.equals("Messages") || screen.equals("Contacts")) renderData(true);
        }
    };
    private final Runnable ticker = new Runnable() {
        @Override public void run() {
            updateStatus();
            handler.postDelayed(this, 2000);
        }
    };

    @Override public void onCreate(Bundle saved) {
        super.onCreate(saved);
        prefs = getSharedPreferences("hub", 0);
        store = HubStore.get(this);
        radio = prefs.getString("radio", "USA");
        if (saved != null) {
            screen = saved.getString("screen", screen);
            kind = saved.getString("kind", kind);
            target = saved.getString("target", target);
        }
        root = column();
        root.setBackgroundColor(BG);
        root.setOnApplyWindowInsetsListener((view, insets) -> {
            view.setPadding(dp(12), insets.getSystemWindowInsetTop() + dp(8), dp(12),
                    insets.getSystemWindowInsetBottom());
            return insets;
        });
        TextView title = text("DualMesh HUB", 25, ACCENT);
        title.setTypeface(null, Typeface.BOLD);
        root.addView(title);
        radioStatus = text("", 13, MUTED);
        root.addView(radioStatus);
        LinearLayout radios = new LinearLayout(this);
        for (String network : HubClient.NETWORKS) {
            radios.addView(button(network, () -> {
                if (network.equals(radio)) return;
                radio = network;
                prefs.edit().putString("radio", radio).apply();
                kind = "channel";
                target = "0";
                historyLimit = 100;
                show(screen);
                refresh();
            }), new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(radios);
        panel = column();
        root.addView(panel, new LinearLayout.LayoutParams(-1, 0, 1));
        LinearLayout nav = new LinearLayout(this);
        for (String tab : new String[]{"Messages", "Contacts", "Bots", "Map", "Settings"}) {
            Button item = button(tab, () -> show(tab));
            item.setTextSize(11);
            item.setPadding(0, 0, 0, 0);
            item.setMinWidth(0);
            item.setMinimumWidth(0);
            nav.addView(item, new LinearLayout.LayoutParams(0, -2, 1));
        }
        root.addView(nav);
        setContentView(root);
        show(screen);
        startMesh();
        if (prefs.getBoolean("mesh_enabled", true) && !prefs.getBoolean("asked_notifications", false)) {
            prefs.edit().putBoolean("asked_notifications", true).apply();
            askNotifications();
        }
    }

    @Override protected void onStart() {
        super.onStart();
        IntentFilter filter = new IntentFilter(MeshService.ACTION_SYNC);
        if (Build.VERSION.SDK_INT >= 33) registerReceiver(changes, filter, Context.RECEIVER_NOT_EXPORTED);
        else registerReceiver(changes, filter);
        registered = true;
        handler.post(ticker);
    }

    @Override protected void onStop() {
        if (registered) unregisterReceiver(changes);
        registered = false;
        handler.removeCallbacks(ticker);
        super.onStop();
    }

    @Override protected void onSaveInstanceState(Bundle state) {
        state.putString("screen", screen);
        state.putString("kind", kind);
        state.putString("target", target);
        super.onSaveInstanceState(state);
    }

    @Override protected void onDestroy() {
        destroyWeb();
        worker.shutdownNow();
        super.onDestroy();
    }

    private String origin() { return prefs.getString("url", HubClient.DEFAULT_ORIGIN); }
    private String scope() { return origin() + "|" + radio; }
    private int dp(int value) { return (int) (value * getResources().getDisplayMetrics().density + .5f); }

    private LinearLayout column() {
        LinearLayout view = new LinearLayout(this);
        view.setOrientation(LinearLayout.VERTICAL);
        return view;
    }

    private TextView text(String value, int size, int color) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        return view;
    }

    private Button button(String label, Runnable action) {
        Button result = new Button(this);
        result.setAllCaps(false);
        result.setText(label);
        result.setOnClickListener(view -> action.run());
        return result;
    }

    private void toast(String message) { Toast.makeText(this, message, Toast.LENGTH_LONG).show(); }

    private String connection(String endpoint, String network) {
        return network + (store.online(endpoint + "|" + network) ? " online" : " offline");
    }

    private void updateStatus() {
        String active = radio.equals("USA") ? "USA selected" : "Philly selected";
        radioStatus.setText(active + "  ·  " + connection(origin(), "USA") + "  ·  " + connection(origin(), "Philly"));
        if (screen.equals("Settings") && gpsStatus != null) {
            gpsStatus.setText(prefs.getString("mesh_status", "Connecting to Pi") + "\n" +
                    prefs.getString("status", "Tracking stopped"));
        }
    }

    private void startMesh() {
        if (!prefs.getBoolean("mesh_enabled", true)) return;
        startForegroundService(new Intent(this, MeshService.class));
    }

    private void show(String tab) {
        screen = tab;
        destroyWeb();
        panel.removeAllViews();
        controls = null;
        switch (tab) {
            case "Map":
            case "Dashboard":
                showWeb(tab.equals("Map") ? "/map" : "/");
                break;
            case "Settings":
                settings();
                break;
            case "Bots":
                bots();
                break;
            default:
                renderData(false);
        }
        updateStatus();
    }

    private void destroyWeb() {
        if (web != null) {
            panel.removeView(web);
            web.destroy();
            web = null;
        }
    }

    private void showWeb(String path) {
        if (web == null) {
            web = new WebView(this);
            web.getSettings().setJavaScriptEnabled(true);
            web.getSettings().setDomStorageEnabled(true);
            web.setWebViewClient(new WebViewClient() {
                @Override public boolean shouldOverrideUrlLoading(WebView view, WebResourceRequest request) {
                    if (!request.isForMainFrame()) return false;
                    android.net.Uri url = request.getUrl();
                    android.net.Uri pi = android.net.Uri.parse(origin());
                    return !"https".equals(url.getScheme()) || !pi.getAuthority().equalsIgnoreCase(url.getAuthority());
                }
            });
            panel.addView(web, new LinearLayout.LayoutParams(-1, -1));
        }
        web.loadUrl(origin() + path);
    }

    private void settings() {
        LinearLayout content = scrollContent();
        content.addView(text("Pi connection", 21, ACCENT));
        EditText endpoint = field("Pi HTTPS address", origin());
        CheckBox background = new CheckBox(this);
        background.setText("Listen for messages in the background");
        background.setChecked(prefs.getBoolean("mesh_enabled", true));
        content.addView(endpoint);
        content.addView(background);
        content.addView(button("Save connection", () -> {
            try {
                String updated = HubClient.origin(endpoint.getText().toString());
                if (!updated.equals(origin())) stopService(new Intent(this, TrackingService.class));
                prefs.edit().putString("url", updated).putBoolean("mesh_enabled", background.isChecked()).apply();
                if (background.isChecked()) {
                    askNotifications();
                    startMesh();
                } else {
                    stopService(new Intent(this, MeshService.class));
                }
                refresh();
            } catch (IllegalArgumentException error) {
                toast("Enter a valid Pi HTTPS address.");
            }
        }));
        content.addView(button("Enable message notifications", this::askNotifications));
        content.addView(text("Phone GPS", 21, ACCENT));
        gpsStatus = text("", 14, MUTED);
        content.addView(gpsStatus);
        content.addView(button("Start GPS", this::startGps));
        content.addView(button("Stop GPS", () -> stopService(new Intent(this, TrackingService.class))));
        content.addView(button("Open Pi dashboard", () -> show("Dashboard")));
    }

    private void askNotifications() {
        if (Build.VERSION.SDK_INT >= 33 && checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.POST_NOTIFICATIONS}, 2);
        }
    }

    private void startGps() {
        if (checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) != PackageManager.PERMISSION_GRANTED) {
            requestPermissions(new String[]{Manifest.permission.ACCESS_FINE_LOCATION, Manifest.permission.ACCESS_COARSE_LOCATION}, 1);
            return;
        }
        startForegroundService(new Intent(this, TrackingService.class));
    }

    @Override public void onRequestPermissionsResult(int code, String[] permissions, int[] grants) {
        super.onRequestPermissionsResult(code, permissions, grants);
        if (code == 1 && checkSelfPermission(Manifest.permission.ACCESS_FINE_LOCATION) == PackageManager.PERMISSION_GRANTED) startGps();
    }

    private LinearLayout scrollContent() {
        ScrollView scroll = new ScrollView(this);
        LinearLayout rows = column();
        scroll.addView(rows);
        panel.addView(scroll, new LinearLayout.LayoutParams(-1, 0, 1));
        return rows;
    }

    private EditText field(String hint, String value) {
        EditText input = new EditText(this);
        input.setHint(hint);
        input.setText(value);
        input.setSingleLine();
        return input;
    }

    private void renderData(boolean keepPosition) {
        int previousY = 0;
        if (keepPosition && panel.getChildCount() > 0 && panel.getChildAt(panel.getChildCount() - 1) instanceof ScrollView) {
            previousY = panel.getChildAt(panel.getChildCount() - 1).getScrollY();
        }
        panel.removeAllViews();
        controls = new LinearLayout(this);
        panel.addView(controls);
        LinearLayout rows = scrollContent();
        try {
            JSONArray contacts = store.contacts(scope());
            if (screen.equals("Contacts")) {
                controls.addView(button("Refresh", this::refresh));
                for (int i = 0; i < contacts.length(); i++) {
                    JSONObject contact = contacts.getJSONObject(i);
                    String key = contact.getString("key");
                    Button item = button(contactName(contact) + (contact.optInt("hidden") == 1 ? " · Hidden" : ""),
                            () -> contactDialog(contact));
                    item.setContentDescription(contactName(contact) + " " + key);
                    rows.addView(item);
                }
                if (contacts.length() == 0) rows.addView(text("Waiting for contacts discovered by " + radio + ".", 16, MUTED));
            } else {
                controls.addView(button("Channel / private", () -> chooseConversation(contacts)));
                controls.addView(button("Compose", this::compose));
                controls.addView(button("Refresh", this::refresh));
                rows.addView(text(kind.equals("channel") ? channelName(target) : lookupName(contacts, target), 22, ACCENT));
                List<JSONObject> incoming = store.messages(scope(), "in", 0, historyLimit);
                List<JSONObject> outgoing = store.messages(scope(), "out", 0, historyLimit);
                List<Line> lines = new ArrayList<>();
                for (JSONObject event : incoming) {
                    JSONObject body = new JSONObject(event.getString("payload"));
                    String type = event.getString("event_type");
                    boolean channel = type.startsWith("channel");
                    String key = channel ? body.optString("channel_idx") :
                            resolveKey(contacts, body.optString("public_key", body.optString("pubkey_prefix")));
                    if (kind.equals(channel ? "channel" : "direct") && target.equals(key)) {
                        long time;
                        try { time = java.time.Instant.parse(event.getString("timestamp")).toEpochMilli(); }
                        catch (java.time.format.DateTimeParseException error) { time = 0; }
                        lines.add(new Line(time, body.optString("text"), "Received", false));
                    }
                }
                for (JSONObject message : outgoing) {
                    if (kind.equals(message.optString("kind")) && target.equals(message.optString("target"))) {
                        lines.add(new Line((long) (message.getDouble("created") * 1000),
                                message.getString("body"), message.getString("status"), true));
                    }
                }
                lines.sort(Comparator.comparingLong((Line line) -> line.time).reversed());
                if (lines.isEmpty()) rows.addView(text("No messages in this conversation.", 16, MUTED));
                for (Line line : lines) addLine(rows, line);
                rows.addView(button("Load older messages", () -> older(incoming, outgoing)));
            }
            int scrollY = previousY;
            if (scrollY > 0) rows.post(() -> ((ScrollView) rows.getParent()).scrollTo(0, scrollY));
        } catch (Exception error) {
            rows.addView(text("Could not read local history: " + error.getMessage(), 15, MUTED));
        }
    }

    private void addLine(LinearLayout rows, Line line) {
        LinearLayout card = column();
        GradientDrawable background = new GradientDrawable();
        background.setCornerRadius(dp(12));
        background.setColor(line.out ? 0xff173b50 : CARD);
        card.setBackground(background);
        card.setPadding(dp(12), dp(8), dp(12), dp(8));
        card.addView(text(line.body, 16, Color.WHITE));
        card.addView(text(line.status + "  ·  " + DateFormat.getDateTimeInstance().format(new Date(line.time)), 12, MUTED));
        LinearLayout.LayoutParams spacing = new LinearLayout.LayoutParams(-1, -2);
        spacing.setMargins(dp(line.out ? 32 : 0), dp(5), dp(line.out ? 0 : 32), 0);
        rows.addView(card, spacing);
    }

    private static final class Line {
        final long time;
        final String body, status;
        final boolean out;

        Line(long time, String body, String status, boolean out) {
            this.time = time;
            this.body = body;
            this.status = status;
            this.out = out;
        }
    }

    private void older(List<JSONObject> incoming, List<JSONObject> outgoing) {
        if (paging) return;
        paging = true;
        long before = incoming.isEmpty() ? 0 : incoming.get(incoming.size() - 1).optLong("id");
        long outBefore = outgoing.isEmpty() ? 0 : outgoing.get(outgoing.size() - 1).optLong("id");
        String endpoint = origin(), network = radio, key = scope();
        submit(() -> {
            JSONObject result = HubClient.request(endpoint, "/api/sync/" + network + "?before=" + before + "&out_before=" + outBefore, "GET", null);
            store.apply(key, result, false);
            return result;
        }, result -> {
            paging = false;
            if (!scope().equals(key) || !screen.equals("Messages")) return;
            historyLimit += 100;
            renderData(true);
            if (result.optJSONArray("events").length() + result.optJSONArray("outgoing").length() == 0) toast("No older messages on the Pi.");
        }, () -> paging = false);
    }

    static String resolveKey(JSONArray contacts, String prefix) {
        if (prefix.isEmpty() || prefix.length() == 64) return prefix;
        String match = null;
        for (int i = 0; i < contacts.length(); i++) {
            String key = contacts.optJSONObject(i).optString("key");
            if (key.startsWith(prefix)) {
                if (match != null) return prefix;
                match = key;
            }
        }
        return match == null ? prefix : match;
    }

    private String contactName(JSONObject contact) {
        String alias = contact.optString("alias");
        String name = contact.optString("name");
        String key = contact.optString("key");
        return !alias.isEmpty() ? alias : !name.isEmpty() ? name : key.substring(0, Math.min(12, key.length()));
    }

    private String lookupName(JSONArray contacts, String key) {
        for (int i = 0; i < contacts.length(); i++) {
            JSONObject contact = contacts.optJSONObject(i);
            if (key.equals(contact.optString("key"))) return contactName(contact);
        }
        return key.substring(0, Math.min(12, key.length()));
    }

    private String channelName(String channel) { return channel.equals("0") ? "Public · Channel 0" : "Channel " + channel; }

    private void chooseConversation(JSONArray contacts) {
        List<String> labels = new ArrayList<>(), keys = new ArrayList<>();
        for (int channel = 0; channel < 8; channel++) {
            labels.add(channelName(Integer.toString(channel)));
            keys.add(Integer.toString(channel));
        }
        for (int i = 0; i < contacts.length(); i++) {
            JSONObject contact = contacts.optJSONObject(i);
            if (contact.optInt("hidden") != 0) continue;
            labels.add(contactName(contact));
            keys.add(contact.optString("key"));
        }
        try {
            for (JSONObject event : store.messages(scope(), "in", 0, historyLimit)) {
                if (!event.optString("event_type").startsWith("contact")) continue;
                JSONObject payload = new JSONObject(event.getString("payload"));
                String key = resolveKey(contacts, payload.optString("public_key", payload.optString("pubkey_prefix")));
                boolean hidden = false;
                for (int i = 0; i < contacts.length(); i++) {
                    JSONObject contact = contacts.optJSONObject(i);
                    if (key.equals(contact.optString("key")) && contact.optInt("hidden") != 0) hidden = true;
                }
                if (!key.isEmpty() && !keys.contains(key) && !hidden) {
                    keys.add(key);
                    labels.add(lookupName(contacts, key) + (key.length() < 64 ? " · Unresolved" : ""));
                }
            }
        } catch (JSONException error) {
            android.util.Log.w("DualMesh", "Could not list private conversations", error);
        }
        new AlertDialog.Builder(this).setTitle("Conversation · " + radio)
                .setItems(labels.toArray(new String[0]), (dialog, index) -> select(index < 8 ? "channel" : "direct", keys.get(index)))
                .setNeutralButton("Enter public key", (dialog, which) -> manualKey()).show();
    }

    private void select(String type, String key) {
        kind = type;
        target = key;
        historyLimit = 100;
        show("Messages");
    }

    private LinearLayout dialogFields() {
        LinearLayout fields = column();
        fields.setPadding(dp(20), dp(8), dp(20), dp(8));
        return fields;
    }

    private void manualKey() {
        LinearLayout fields = dialogFields();
        EditText key = field("64 hexadecimal characters", "");
        fields.addView(key);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("Private recipient").setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Open", null).create();
        dialog.setOnShowListener(ignored -> dialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(view -> {
            String value = key.getText().toString().trim().toLowerCase(java.util.Locale.ROOT);
            if (!value.matches("[0-9a-f]{64}")) {
                key.setError("Enter a full MeshCore public key.");
                return;
            }
            select("direct", value);
            dialog.dismiss();
        }));
        dialog.show();
    }

    private void compose() {
        if (kind.equals("direct") && target.length() != 64) {
            toast("A full public key is required to reply. Open Contacts or enter the key manually.");
            return;
        }
        String endpoint = origin(), network = radio, type = kind, destination = target;
        LinearLayout fields = dialogFields();
        EditText body = field("Message", "");
        body.setSingleLine(false);
        fields.addView(body);
        AlertDialog dialog = new AlertDialog.Builder(this).setTitle("New message · " + network).setView(fields)
                .setNegativeButton("Cancel", null).setPositiveButton("Send", null).create();
        String[] lastBody = {null}, requestId = {null};
        dialog.setOnShowListener(ignored -> {
            Button send = dialog.getButton(AlertDialog.BUTTON_POSITIVE);
            send.setOnClickListener(view -> {
                String message = body.getText().toString().trim();
                if (message.isEmpty() || message.getBytes(StandardCharsets.UTF_8).length > 120) {
                    body.setError("Enter a message of 1–120 UTF-8 bytes.");
                    return;
                }
                if (!message.equals(lastBody[0])) {
                    lastBody[0] = message;
                    requestId[0] = UUID.randomUUID().toString();
                }
                String id = requestId[0];
                send.setEnabled(false);
                submit(() -> HubClient.request(endpoint, "/api/messages/" + network, "POST",
                        new JSONObject().put("kind", type).put("target", destination).put("body", message).put("request_id", id)),
                        response -> { dialog.dismiss(); toast("Message " + response.optString("status")); refresh(); },
                        () -> send.setEnabled(true));
            });
        });
        dialog.show();
    }

    private void contactDialog(JSONObject contact) {
        String endpoint = origin(), network = radio, key = contact.optString("key");
        LinearLayout fields = dialogFields();
        fields.addView(text(key, 13, MUTED));
        EditText alias = field("Local alias", contact.optString("alias"));
        fields.addView(alias);
        CheckBox hidden = new CheckBox(this);
        hidden.setText("Hide from conversation picker");
        hidden.setChecked(contact.optInt("hidden") != 0);
        fields.addView(hidden);
        new AlertDialog.Builder(this).setTitle(contactName(contact)).setView(fields)
                .setNeutralButton("Message", (dialog, which) -> select("direct", key))
                .setPositiveButton("Save", (dialog, which) -> {
                    String value = alias.getText().toString();
                    boolean hide = hidden.isChecked();
                    submit(() -> HubClient.request(endpoint, "/api/contacts/" + network + "/" + key, "POST",
                            new JSONObject().put("alias", value).put("hidden", hide)),
                            result -> refresh(), null);
                }).setNegativeButton("Cancel", null).show();
    }

    private void bots() {
        String endpoint = origin(), network = radio;
        LinearLayout content = scrollContent();
        content.addView(text("Automatic replies · " + network, 21, ACCENT));
        content.addView(text("Loading rules…", 15, MUTED));
        submit(() -> HubClient.request(endpoint, "/api/rules/" + network, "GET", null), result -> {
            if (!screen.equals("Bots") || !radio.equals(network) || !origin().equals(endpoint) || content.getParent() == null) return;
            content.removeAllViews();
            content.addView(text("Automatic replies · " + network, 21, ACCENT));
            LinearLayout rules = column();
            content.addView(rules);
            JSONArray stored = result.optJSONArray("rules");
            for (int i = 0; i < stored.length(); i++) ruleEditor(rules, stored.optJSONObject(i));
            content.addView(button("Add rule", () -> {
                if (rules.getChildCount() < 30) ruleEditor(rules, new JSONObject());
            }));
            content.addView(button("Save rules", () -> saveRules(endpoint, network, rules)));
        }, () -> {
            content.removeAllViews();
            content.addView(button("Retry loading rules", () -> show("Bots")));
        });
    }

    private void ruleEditor(LinearLayout rules, JSONObject data) {
        LinearLayout row = column();
        CheckBox enabled = new CheckBox(this);
        enabled.setText("Enabled");
        enabled.setChecked(!data.has("enabled") || data.optInt("enabled") != 0);
        EditText command = field("!command", data.optString("trigger"));
        EditText reply = field("Reply", data.optString("reply"));
        EditText channel = field("Any channel (optional 0–7)", data.isNull("channel") ? "" : data.optString("channel"));
        row.addView(enabled);
        row.addView(command);
        row.addView(reply);
        row.addView(channel);
        row.addView(button("Remove rule", () -> rules.removeView(row)));
        rules.addView(row);
    }

    private void saveRules(String endpoint, String network, LinearLayout rules) {
        JSONArray payload = new JSONArray();
        try {
            for (int i = 0; i < rules.getChildCount(); i++) {
                LinearLayout row = (LinearLayout) rules.getChildAt(i);
                String channel = ((EditText) row.getChildAt(3)).getText().toString().trim();
                JSONObject rule = new JSONObject().put("enabled", ((CheckBox) row.getChildAt(0)).isChecked())
                        .put("trigger", ((EditText) row.getChildAt(1)).getText().toString())
                        .put("reply", ((EditText) row.getChildAt(2)).getText().toString())
                        .put("channel", channel.isEmpty() ? JSONObject.NULL : Integer.valueOf(channel));
                payload.put(rule);
            }
        } catch (NumberFormatException | JSONException error) {
            toast("Enter a channel from 0 to 7 or leave it empty.");
            return;
        }
        submit(() -> HubClient.request(endpoint, "/api/rules/" + network, "POST", new JSONObject().put("rules", payload)),
                result -> toast(network + " rules saved"), null);
    }

    private void refresh() {
        String endpoint = origin(), network = radio, scope = scope();
        if (prefs.getBoolean("mesh_enabled", true)) {
            // The service owns the forward cursor and notification decisions.
            startMesh();
        }
        submit(() -> {
            long cursor = store.cursor(scope);
            String path = "/api/sync/" + network;
            boolean forward = !prefs.getBoolean("mesh_enabled", true);
            if (forward && cursor >= 0) path += "?after=" + cursor;
            JSONObject data = HubClient.request(endpoint, path, "GET", null);
            if (forward) store.apply(scope, data, true);
            else store.applyPreview(scope, data);
            return data;
        }, result -> {
            updateStatus();
            if (scope().equals(scope) && (screen.equals("Messages") || screen.equals("Contacts"))) renderData(true);
        }, null);
    }

    private interface Request { JSONObject run() throws Exception; }
    private interface Success { void accept(JSONObject result); }

    private void submit(Request job, Success success, Runnable failure) {
        worker.execute(() -> {
            try {
                JSONObject result = job.run();
                handler.post(() -> { if (!isDestroyed()) success.accept(result); });
            } catch (Exception error) {
                handler.post(() -> {
                    if (isDestroyed()) return;
                    toast(error.getMessage() == null ? "Could not connect to the Pi." : error.getMessage());
                    if (failure != null) failure.run();
                });
            }
        });
    }
}
